package app.radiolab.radio

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import app.radiolab.core.I18n
import app.radiolab.core.ble.BleConnection
import app.radiolab.core.ble.LinkException
import app.radiolab.core.ble.RemoteCharacteristic
import app.radiolab.core.ble.Rssi
import app.radiolab.core.tr
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

internal val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

/**
 * A GATT connection of Android with functions that wait for their result. Android carries out one
 * operation at a time and silently drops the others: here each waits for its turn.
 *
 * Texts are in the language of the thread that opened the connection.
 */
@SuppressLint("MissingPermission") // The caller has checked the permissions; without them Android throws a SecurityException, handled in open().
class AndroidBleConnection private constructor(private val context: Context, private val device: BluetoothDevice) : BleConnection {
    private enum class Kind { CONNECTED, CLOSED, READ, WRITE, DESCRIPTOR, MTU, SERVICES, RSSI }
    private enum class Start { STARTED, BUSY, REFUSED }
    private class Reply(val kind: Kind, val target: Any?, val status: Int, val value: Any? = null)

    private val language = I18n.language
    private val turn = ReentrantLock()
    private val replies = LinkedBlockingQueue<Reply>()
    private val values = ConcurrentHashMap<BluetoothGattCharacteristic, (ByteArray, Long) -> Unit>()
    private var remote: List<BluetoothGattCharacteristic> = emptyList()
    @Volatile private var gatt: BluetoothGatt? = null

    private val ending = Any()
    private val onEnd = ArrayList<(String) -> Unit>()
    @Volatile private var ended: String? = null

    override val address: String get() = device.address
    override var characteristics: List<RemoteCharacteristic> = emptyList()
        private set
    @Volatile override var mtu = 23
        private set
    override val open: Boolean get() = ended == null

    private fun text(it: String, en: String) = I18n.within(language) { tr(it, en) }
    private fun lost(reason: String) = LinkException(reason, LinkException.LOST)

    /** Called by Android on its own threads. Each attempt to connect has its own, so that late calls of a failed one are ignored. */
    private inner class Callback : BluetoothGattCallback() {
        private fun put(r: Reply) { if (this === callback) replies += r }

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (this !== callback) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) put(Reply(Kind.CONNECTED, null, 0))
            else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                put(Reply(Kind.CLOSED, null, status))
                if (ready) end(reason(status))
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, value: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = value
            put(Reply(Kind.MTU, null, status))
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = put(Reply(Kind.SERVICES, null, status))
        override fun onReadRemoteRssi(g: BluetoothGatt, value: Int, status: Int) = put(Reply(Kind.RSSI, null, status, value))

        // Up to Android 12L the overloads without the bytes are called, from Android 13 those with them: never both.
        @Deprecated("Up to Android 12L")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { if (Build.VERSION.SDK_INT < 33) put(Reply(Kind.READ, c, status, c.value?.copyOf())) }
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) = put(Reply(Kind.READ, c, status, value))

        @Deprecated("Up to Android 12L")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) { if (Build.VERSION.SDK_INT < 33) received(c, c.value?.copyOf() ?: ByteArray(0)) }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = received(c, value)
        private fun received(c: BluetoothGattCharacteristic, value: ByteArray) { values[c]?.invoke(value, System.currentTimeMillis()) }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = put(Reply(Kind.WRITE, c, status))
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = put(Reply(Kind.DESCRIPTOR, d.characteristic, status))
    }

    @Volatile private var callback: Callback? = null
    @Volatile private var ready = false

    private fun connect(pair: Boolean, timeoutSeconds: Int) {
        val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds.toLong())
        var attempt = 0
        while (true) {
            replies.clear()
            val c = Callback()
            callback = c
            val g = device.connectGatt(context, false, c, BluetoothDevice.TRANSPORT_LE) ?: throw LinkException(text("Android non ha avviato la connessione.", "Android did not start the connection."), LinkException.REFUSED)
            gatt = g
            val r = replies.poll(limit - System.nanoTime(), TimeUnit.NANOSECONDS)
                ?: throw LinkException(text("Il dispositivo non risponde. Potrebbe essere lontano o già collegato ad altri.", "The device does not answer. It may be too far away or already connected to something else."), LinkException.TIMEOUT)
            if (r.kind == Kind.CONNECTED) break
            g.close()
            // Error 133 is generic and often goes away by trying again.
            if (++attempt >= 3 || limit - System.nanoTime() < 2_000_000_000) throw lost(reason(r.status))
            Thread.sleep(400L * attempt)
        }
        if (pair) pair(limit)
        gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
        try {
            operate(Kind.MTU, null, "MTU") { started(it.requestMtu(517)) }
        } catch (e: LinkException) {
            // Not every device answers: the connection works with the smallest packets too.
            if (e.code == LinkException.LOST) throw e
        }
        operate(Kind.SERVICES, null, text("Ricerca dei servizi", "Service discovery"), 20) { started(it.discoverServices()) }
        remote = gatt?.services.orEmpty().flatMap { it.characteristics }
        characteristics = remote.mapIndexed { i, c ->
            fun has(property: Int) = c.properties and property != 0
            RemoteCharacteristic(
                i, c.service.uuid.toString(), c.uuid.toString(), has(BluetoothGattCharacteristic.PROPERTY_READ), has(BluetoothGattCharacteristic.PROPERTY_WRITE),
                has(BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE), has(BluetoothGattCharacteristic.PROPERTY_NOTIFY), has(BluetoothGattCharacteristic.PROPERTY_INDICATE),
            )
        }
        ready = true
        replies.firstOrNull { it.kind == Kind.CLOSED }?.let { throw lost(reason(it.status)) }
    }

    /** Android asks the user for the code shown by the device. */
    private fun pair(limit: Long) {
        if (device.bondState == BluetoothDevice.BOND_BONDED) return
        val states = LinkedBlockingQueue<Int>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (IntentCompat.getParcelableExtra(i, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)?.address == address) states += i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
            }
        }
        // Sent by the system Bluetooth app, which counts as another app.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        try {
            if (device.bondState == BluetoothDevice.BOND_NONE && !device.createBond()) throw LinkException(text("Android non ha avviato l'abbinamento.", "Android did not start the pairing."), NOT_PAIRED)
            while (device.bondState != BluetoothDevice.BOND_BONDED) {
                if (states.poll(500, TimeUnit.MILLISECONDS) == BluetoothDevice.BOND_NONE) {
                    throw LinkException(text("Abbinamento non riuscito: sul telefono va scritto il codice mostrato dal dispositivo. Se era già abbinato, dimenticalo nelle impostazioni Bluetooth di entrambi e riprova.", "Pairing failed: the code shown by the device has to be typed on the phone. If it was already paired, forget it in the Bluetooth settings of both and try again."), NOT_PAIRED)
                }
                replies.firstOrNull { it.kind == Kind.CLOSED }?.let { throw lost(reason(it.status)) }
                if (System.nanoTime() > limit) throw LinkException(text("Abbinamento non completato in tempo.", "The pairing was not completed in time."), NOT_PAIRED)
            }
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    private fun started(ok: Boolean) = if (ok) Start.STARTED else Start.BUSY

    private fun operate(kind: Kind, target: Any?, what: String, seconds: Long = 12, start: (BluetoothGatt) -> Start): Any? {
        turn.lockInterruptibly()
        try {
            val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
            replies.removeAll { it.kind != Kind.CLOSED }
            while (true) {
                ended?.let { throw lost(it) }
                val g = gatt ?: throw lost(text("Scollegato", "Disconnected"))
                when (start(g)) {
                    Start.STARTED -> break
                    // An operation that was given up can keep Android busy until the device answers.
                    Start.BUSY -> if (System.nanoTime() < limit) Thread.sleep(15) else throw LinkException(text("$what: Android ha rifiutato l'operazione", "$what: Android refused the operation"), LinkException.REFUSED)
                    Start.REFUSED -> throw LinkException(text("$what: Android ha rifiutato l'operazione", "$what: Android refused the operation"), LinkException.REFUSED)
                }
            }
            while (true) {
                val r = replies.poll(limit - System.nanoTime(), TimeUnit.NANOSECONDS) ?: throw LinkException(text("$what: nessuna risposta", "$what: no answer"), LinkException.TIMEOUT)
                if (r.kind == Kind.CLOSED) {
                    replies += r
                    throw lost(ended ?: reason(r.status))
                }
                if (r.kind != kind || r.target !== target) continue
                if (r.status != BluetoothGatt.GATT_SUCCESS) throw refusal(what, r.status)
                return r.value
            }
        } finally {
            turn.unlock()
        }
    }

    private fun name(c: BluetoothGattCharacteristic) = app.radiolab.core.ble.KnownUuids.describe(c.uuid.toString()) ?: c.uuid.toString().take(8)
    private fun at(id: Int) = remote.getOrNull(id) ?: throw LinkException(text("Il dispositivo non ha questa caratteristica", "The device has no such characteristic"), LinkException.NOT_FOUND)

    override fun read(id: Int): ByteArray {
        val c = at(id)
        return operate(Kind.READ, c, text("Lettura ${name(c)}", "Read ${name(c)}")) { started(it.readCharacteristic(c)) } as? ByteArray ?: ByteArray(0)
    }

    private fun start(code: Int) = when (code) {
        BluetoothStatusCodes.SUCCESS -> Start.STARTED
        BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY -> Start.BUSY
        else -> Start.REFUSED
    }

    override fun write(id: Int, data: ByteArray, response: Boolean) {
        val c = at(id)
        val type = if (response) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        operate(Kind.WRITE, c, text("Scrittura ${name(c)}", "Write ${name(c)}")) { g ->
            if (Build.VERSION.SDK_INT >= 33) start(g.writeCharacteristic(c, data, type))
            else @Suppress("DEPRECATION") { c.writeType = type; c.value = data; started(g.writeCharacteristic(c)) }
        }
    }

    override fun subscribe(id: Int, listener: ((data: ByteArray, timeMillis: Long) -> Unit)?) {
        val c = at(id)
        val d = c.getDescriptor(CCCD) ?: throw LinkException(text("${name(c)}: manca il descrittore 0x2902", "${name(c)}: descriptor 0x2902 is missing"), LinkException.REFUSED)
        val value = when {
            listener == null -> BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 -> BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            else -> BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        if (listener != null) values[c] = listener else values.remove(c)
        operate(Kind.DESCRIPTOR, c, text("Iscrizione ${name(c)}", "Subscribe ${name(c)}")) { g ->
            if (!g.setCharacteristicNotification(c, listener != null)) Start.REFUSED
            else if (Build.VERSION.SDK_INT >= 33) start(g.writeDescriptor(d, value))
            else @Suppress("DEPRECATION") { d.value = value; started(g.writeDescriptor(d)) }
        }
    }

    override fun rssi(): Int? = Rssi.orNull(operate(Kind.RSSI, null, "RSSI") { started(it.readRemoteRssi()) } as Int)

    override fun onClosed(listener: (String) -> Unit) {
        val already = synchronized(ending) {
            if (ended == null) onEnd += listener
            ended
        }
        if (already != null) listener(already)
    }

    private fun end(reason: String) {
        val told = synchronized(ending) {
            if (ended != null) return
            ended = reason
            onEnd.toList().also { onEnd.clear() }
        }
        replies += Reply(Kind.CLOSED, null, 0)
        values.clear()
        gatt?.let {
            it.disconnect()
            it.close()
        }
        told.forEach { it(reason) }
    }

    override fun close() = end(text("Scollegato", "Disconnected"))

    private fun reason(status: Int) = when (status) {
        8 -> text("Connessione persa: il dispositivo è troppo lontano o si è spento.", "Connection lost: the device is too far away or was switched off.")
        19 -> text("Il dispositivo ha chiuso la connessione.", "The device closed the connection.")
        133 -> text("Connessione non riuscita (codice 133). Avvicinati e riprova; se insiste, spegni e riaccendi il Bluetooth.", "Connection failed (code 133). Move closer and try again; if it persists, turn Bluetooth off and on.")
        else -> text("Connessione interrotta (codice $status).", "Connection interrupted (code $status).")
    }

    private fun refusal(what: String, status: Int): LinkException = when (status) {
        BluetoothGatt.GATT_READ_NOT_PERMITTED -> LinkException("$what: " + text("lettura non permessa", "reading not permitted"), LinkException.REFUSED)
        BluetoothGatt.GATT_WRITE_NOT_PERMITTED -> LinkException("$what: " + text("scrittura non permessa", "writing not permitted"), LinkException.REFUSED)
        BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION, BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION, 137 -> LinkException("$what: " + text("serve prima abbinare il dispositivo", "the device must be paired first"), NOT_PAIRED)
        BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH -> LinkException("$what: " + text("numero di byte sbagliato", "wrong number of bytes"), LinkException.REFUSED)
        else -> LinkException("$what: " + text("errore $status", "error $status"), LinkException.REFUSED)
    }

    companion object {
        const val NOT_PAIRED = "not_paired"

        /** Connects and reads the list of services. If it fails nothing stays open. */
        fun open(context: Context, device: BluetoothDevice, pair: Boolean, timeoutSeconds: Int): BleConnection {
            val c = AndroidBleConnection(context, device)
            try {
                c.connect(pair, timeoutSeconds)
                return c
            } catch (e: SecurityException) {
                c.close()
                throw LinkException(tr("Manca il permesso di connettersi ai dispositivi vicini.", "Permission to connect to nearby devices is missing."), LinkException.NOT_READY)
            } catch (e: Exception) {
                c.close()
                throw e
            }
        }
    }
}
