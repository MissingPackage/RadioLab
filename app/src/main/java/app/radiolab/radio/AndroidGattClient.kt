package app.radiolab.radio

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.KnownUuids
import app.radiolab.core.gatt.VirtualDevices
import app.radiolab.core.tr
import app.radiolab.ui.ConnectionPhase
import app.radiolab.ui.GattCharacteristic
import app.radiolab.ui.GattClientService
import app.radiolab.ui.GattService
import app.radiolab.ui.GattState
import app.radiolab.ui.LogKind
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow

internal val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
private const val TIMEOUT = 12_000L

/**
 * GATT client. Android runs one operation at a time and silently drops the others,
 * so they all go through a queue here. State is only touched on the main thread.
 */
@SuppressLint("MissingPermission") // A connection only starts from a device already found, so permissions are granted.
class AndroidGattClient(private val context: Context, private val radio: Radio) : GattClientService {
    override val state = MutableStateFlow(GattState())
    private val events = EventLog()
    override val log = events.entries

    private val handler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var phase = ConnectionPhase.IDLE
    private var address: String? = null
    private var mtu = 23
    private var rssi: Int? = null
    private var error: String? = null
    private var list: List<BluetoothGattCharacteristic> = emptyList()
    private val values = HashMap<Int, ByteArray>()
    private val notifying = HashSet<Int>()
    /** Subscription requested and not confirmed yet. */
    private var requested: Pair<Int, Boolean>? = null

    private class Operation(val name: String, val run: (BluetoothGatt) -> Boolean)
    private val queue = ArrayDeque<Operation>()
    private var current: Operation? = null
    private val timeout = Runnable {
        events.add(LogKind.ERROR, tr("${current?.name ?: "Connessione"}: nessuna risposta", "${current?.name ?: "Connection"}: no answer"))
        if (phase == ConnectionPhase.CONNECTED) next() else fail(tr("Il dispositivo non risponde. Potrebbe essere lontano o già collegato ad altri.", "The device does not answer. It may be too far away or already connected to something else."))
    }

    private fun name(c: BluetoothGattCharacteristic): String {
        val uuid = c.uuid.toString()
        return VirtualDevices.ALL.flatMap { it.characteristics }.firstOrNull { it.uuid == uuid }?.name ?: KnownUuids.describe(uuid) ?: uuid.take(8)
    }

    private fun publish() {
        val services = gatt?.services.orEmpty()
        state.value = GattState(
            phase, address,
            if (phase != ConnectionPhase.CONNECTED) emptyList() else services.map { s ->
                GattService(s.uuid.toString(), s.characteristics.map { c ->
                    val id = list.indexOf(c)
                    val p = c.properties
                    GattCharacteristic(
                        id, c.uuid.toString(),
                        p and BluetoothGattCharacteristic.PROPERTY_READ != 0,
                        p and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0,
                        p and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0,
                        values[id], id in notifying,
                    )
                })
            },
            mtu, rssi, error,
        )
    }

    private fun enqueue(name: String, run: (BluetoothGatt) -> Boolean) {
        queue.addLast(Operation(name, run))
        if (current == null) next()
    }

    private fun next() {
        handler.removeCallbacks(timeout)
        current = null
        val g = gatt ?: return
        while (queue.isNotEmpty()) {
            val op = queue.removeFirst()
            val started = try { op.run(g) } catch (_: SecurityException) { false }
            if (started) {
                current = op
                handler.postDelayed(timeout, TIMEOUT)
                return
            }
            events.add(LogKind.ERROR, tr("${op.name}: Android ha rifiutato l'operazione", "${op.name}: Android refused the operation"))
        }
    }

    private fun fail(text: String) { error = text; close() }

    private fun close() {
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(poll)
        gatt?.close()
        gatt = null
        queue.clear(); current = null
        list = emptyList(); values.clear(); notifying.clear()
        phase = ConnectionPhase.IDLE
        mtu = 23; rssi = null
        publish()
    }

    private val poll = object : Runnable {
        override fun run() {
            if (phase != ConnectionPhase.CONNECTED) return
            enqueue("RSSI") { it.readRemoteRssi() }
            handler.postDelayed(this, 3000)
        }
    }

    override fun connect(address: String) {
        if (gatt != null) close()
        this.address = address
        error = null
        events.clear()
        events.add(LogKind.OUT, tr("Richiesta di connessione", "Connection request"))
        phase = ConnectionPhase.CONNECTING
        publish()
        try {
            val device = radio.adapter?.getRemoteDevice(address) ?: return fail(tr("Bluetooth non disponibile.", "Bluetooth is not available."))
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            handler.postDelayed(timeout, 20_000)
        } catch (_: SecurityException) {
            fail(tr("Manca il permesso di connettersi ai dispositivi vicini.", "Permission to connect to nearby devices is missing."))
        }
    }

    override fun disconnect() {
        val g = gatt ?: return
        if (phase == ConnectionPhase.CONNECTED || phase == ConnectionPhase.DISCOVERING) {
            phase = ConnectionPhase.DISCONNECTING
            publish()
            g.disconnect()
            // If the confirmation never arrives, close anyway.
            handler.postDelayed({ if (gatt === g) close() }, 3000)
        } else close()
    }

    override fun read(id: Int) {
        val c = list.getOrNull(id) ?: return
        enqueue(tr("Lettura ${name(c)}", "Read ${name(c)}")) { it.readCharacteristic(c) }
    }

    override fun write(id: Int, data: ByteArray) {
        val c = list.getOrNull(id) ?: return
        val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        enqueue(tr("Scrittura ${name(c)}", "Write ${name(c)}")) { g ->
            events.add(LogKind.OUT, tr("Scrivo ${name(c)}: ${Bytes.hex(data)}", "Writing ${name(c)}: ${Bytes.hex(data)}"))
            if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, data, type) == BluetoothStatusCodes.SUCCESS
            else @Suppress("DEPRECATION") { c.writeType = type; c.value = data; g.writeCharacteristic(c) }
        }
        // Read back to show what the device actually accepted.
        if (c.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0) read(id)
    }

    override fun setNotify(id: Int, enabled: Boolean) {
        val c = list.getOrNull(id) ?: return
        val d = c.getDescriptor(CCCD)
        if (d == null) { events.add(LogKind.ERROR, tr("${name(c)}: manca il descrittore 0x2902", "${name(c)}: descriptor 0x2902 is missing")); return }
        val value = when {
            !enabled -> BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 -> BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            else -> BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        enqueue(tr("Iscrizione ${name(c)}", "Subscribe ${name(c)}")) { g ->
            events.add(LogKind.OUT, tr("${name(c)}: scrivo ${Bytes.hex(value)} su 0x2902", "${name(c)}: writing ${Bytes.hex(value)} to 0x2902"))
            requested = id to enabled
            g.setCharacteristicNotification(c, enabled) &&
                if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, value) == BluetoothStatusCodes.SUCCESS
                else @Suppress("DEPRECATION") { d.value = value; g.writeDescriptor(d) }
        }
    }

    private fun value(c: BluetoothGattCharacteristic, data: ByteArray, how: String) {
        val id = list.indexOf(c)
        if (id >= 0) values[id] = data
        events.add(LogKind.IN, "$how ${name(c)}: ${Bytes.hex(data)}")
        publish()
    }

    private val callback = object : BluetoothGattCallback() {
        /** Replies arrive on Bluetooth threads: always hop to the main one and ignore those of closed connections. */
        private fun main(g: BluetoothGatt, action: () -> Unit) { handler.post { if (gatt === g) action() } }

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) = main(g) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                events.add(LogKind.INFO, tr("Collegato", "Connected"))
                phase = ConnectionPhase.DISCOVERING
                publish()
                handler.removeCallbacks(timeout)
                enqueue("MTU") { it.requestMtu(247) }
                enqueue(tr("Ricerca dei servizi", "Service discovery")) { it.discoverServices() }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val wanted = phase == ConnectionPhase.DISCONNECTING
                events.add(if (wanted) LogKind.INFO else LogKind.ERROR, tr("Scollegato", "Disconnected") + if (status != 0) tr(" (codice $status)", " (code $status)") else "")
                if (!wanted) error = when (status) {
                    8 -> tr("Connessione persa: il dispositivo è troppo lontano o si è spento.", "Connection lost: the device is too far away or was switched off.")
                    19 -> tr("Il dispositivo ha chiuso la connessione.", "The device closed the connection.")
                    133 -> tr("Connessione non riuscita (codice 133). Avvicinati e riprova; se insiste, spegni e riaccendi il Bluetooth.", "Connection failed (code 133). Move closer and try again; if it persists, turn Bluetooth off and on.")
                    else -> tr("Connessione interrotta (codice $status).", "Connection interrupted (code $status).")
                }
                close()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, value: Int, status: Int) = main(g) {
            if (status == BluetoothGatt.GATT_SUCCESS) { mtu = value; events.add(LogKind.INFO, tr("MTU $value byte", "MTU $value bytes")) }
            publish(); next()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = main(g) {
            if (status != BluetoothGatt.GATT_SUCCESS) { fail(tr("Il dispositivo non ha elencato i suoi servizi (codice $status).", "The device did not list its services (code $status).")); return@main }
            list = g.services.flatMap { it.characteristics }
            phase = ConnectionPhase.CONNECTED
            events.add(LogKind.INFO, tr("${g.services.size} servizi, ${list.size} caratteristiche", "${g.services.size} services, ${list.size} characteristics"))
            publish(); next()
            handler.postDelayed(poll, 500)
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, value: Int, status: Int) = main(g) {
            if (status == BluetoothGatt.GATT_SUCCESS) rssi = app.radiolab.core.ble.Rssi.orNull(value)
            publish(); next()
        }

        private fun read(g: BluetoothGatt, c: BluetoothGattCharacteristic, data: ByteArray, status: Int) = main(g) {
            if (status == BluetoothGatt.GATT_SUCCESS) value(c, data, tr("Letto", "Read")) else events.add(LogKind.ERROR, tr("Lettura ${name(c)}: ${reason(status)}", "Read ${name(c)}: ${reason(status)}"))
            next()
        }

        // Up to Android 12L the old overload is called, from Android 13 the one with the bytes: never both.
        @Deprecated("Fino ad Android 12L")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { if (Build.VERSION.SDK_INT < 33) read(g, c, c.value ?: ByteArray(0), status) }
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) { read(g, c, value, status) }

        @Deprecated("Fino ad Android 12L")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) { if (Build.VERSION.SDK_INT < 33) { val v = c.value ?: ByteArray(0); main(g) { value(c, v, tr("Notifica", "Notification")) } } }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = main(g) { value(c, value, tr("Notifica", "Notification")) }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = main(g) {
            events.add(if (status == 0) LogKind.INFO else LogKind.ERROR, tr("Scrittura ${name(c)}: ${if (status == 0) "accettata" else reason(status)}", "Write ${name(c)}: ${if (status == 0) "accepted" else reason(status)}"))
            next()
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = main(g) {
            val c = d.characteristic
            val id = list.indexOf(c)
            if (status == BluetoothGatt.GATT_SUCCESS) {
                requested?.takeIf { it.first == id }?.let { if (it.second) notifying += id else notifying -= id }
                events.add(LogKind.INFO, tr("${name(c)}: notifiche ${if (id in notifying) "attive" else "spente"}", "${name(c)}: notifications ${if (id in notifying) "on" else "off"}"))
            } else events.add(LogKind.ERROR, tr("Iscrizione ${name(c)}: ${reason(status)}", "Subscribe ${name(c)}: ${reason(status)}"))
            publish(); next()
        }
    }

    private fun reason(status: Int) = when (status) {
        BluetoothGatt.GATT_READ_NOT_PERMITTED -> tr("lettura non permessa", "reading not permitted")
        BluetoothGatt.GATT_WRITE_NOT_PERMITTED -> tr("scrittura non permessa", "writing not permitted")
        BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION, BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION -> tr("serve prima abbinare il dispositivo", "the device must be paired first")
        BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH -> tr("numero di byte sbagliato", "wrong number of bytes")
        else -> tr("errore $status", "error $status")
    }
}
