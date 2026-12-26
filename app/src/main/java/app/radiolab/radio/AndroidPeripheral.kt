package app.radiolab.radio

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import app.radiolab.core.ble.BeaconEncoder
import app.radiolab.core.ble.BeaconFormat
import app.radiolab.core.ble.BeaconPayload
import app.radiolab.core.ble.BeaconValues
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.KnownUuids
import app.radiolab.core.gatt.CharacteristicSpec
import app.radiolab.core.gatt.DeviceSpec
import app.radiolab.core.gatt.ServiceSpec
import app.radiolab.core.gatt.Uuids
import app.radiolab.core.tr
import app.radiolab.ui.AdvertiseOptions
import app.radiolab.ui.AdvertisePower
import app.radiolab.ui.LogKind
import app.radiolab.ui.PeripheralService
import app.radiolab.ui.PeripheralState
import app.radiolab.ui.RadioReadiness
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow

/** Real BLE peripheral: the phone's advertising and GATT server. State lives on the main thread. */
@SuppressLint("MissingPermission") // Every start goes through readiness().
class AndroidPeripheral(private val context: Context, private val radio: Radio) : PeripheralService {
    private val events = EventLog()
    override val log = events.entries
    private val handler = Handler(Looper.getMainLooper())

    private var running = false
    private var title: String? = null
    private var error: String? = null
    private var spec: DeviceSpec? = null
    private var options = AdvertiseOptions()
    private var server: BluetoothGattServer? = null
    private var advertising: AdvertisingSet? = null
    private var callback: AdvertisingSetCallback? = null
    private var beaconRunning = false
    private val pendingServices = ArrayDeque<ServiceSpec>()

    private val values = HashMap<String, ByteArray>()
    private val local = HashMap<String, BluetoothGattCharacteristic>()
    private val centrals = LinkedHashMap<String, BluetoothDevice>()
    /** Devices already connected to the phone (watches, earbuds): not our centrals until they ask for something. */
    private var foreign: Set<String> = emptySet()
    /** Central address → characteristics it is subscribed to. */
    private val subscriptions = HashMap<String, MutableSet<String>>()
    /** Pending notifications: Android accepts one at a time per central. */
    private val outbox = HashMap<String, LinkedHashMap<String, ByteArray>>()
    private val sending = HashSet<String>()
    private val prepared = HashMap<String, Pair<String, ByteArray>>()

    override val state = MutableStateFlow(PeripheralState(readiness()))

    init {
        radio.onChange {
            if (running && readiness() != RadioReadiness.READY) { events.add(LogKind.ERROR, tr("Bluetooth spento: trasmissione interrotta", "Bluetooth is off: transmission stopped")); stop() }
            publish()
        }
    }

    private fun readiness(): RadioReadiness = radio.readiness(false).let {
        if (it == RadioReadiness.READY && radio.adapter?.bluetoothLeAdvertiser == null) RadioReadiness.UNSUPPORTED else it
    }

    private fun publish() {
        state.value = PeripheralState(
            readiness(), running, title, centrals.values.map { it.tag() }, values.toMap(),
            local.keys.associateWith { k -> subscriptions.values.count { k in it } }, error,
        )
    }

    override fun resolve() = radio.resolve(false)

    override fun start(spec: DeviceSpec, options: AdvertiseOptions) {
        stop()
        error = null
        events.clear()
        if (readiness() != RadioReadiness.READY) { publish(); return }
        this.spec = spec
        this.options = options
        title = spec.title
        for (c in spec.characteristics) values[c.key] = c.initialBytes()
        try {
            foreign = radio.manager?.getConnectedDevices(BluetoothProfile.GATT).orEmpty().map { it.address }.toSet()
            server = radio.manager?.openGattServer(context, serverCallback) ?: return fail(tr("Android non ha aperto il server GATT. Spegni e riaccendi il Bluetooth.", "Android did not open the GATT server. Turn Bluetooth off and on."))
            running = true
            events.add(LogKind.INFO, tr("Avvio di ${spec.title}", "Starting ${spec.title}"))
            pendingServices.addAll(spec.services)
            addNextService()
        } catch (_: SecurityException) { fail(tr("Manca il permesso Bluetooth.", "The Bluetooth permission is missing.")) }
        publish()
    }

    /** Services are added one at a time, waiting for each confirmation; advertising starts once they are all there. */
    private fun addNextService() {
        val s = pendingServices.removeFirstOrNull()
        if (s == null) { advertiseDevice(); return }
        val service = BluetoothGattService(UUID.fromString(Uuids.normalize(s.uuid)), BluetoothGattService.SERVICE_TYPE_PRIMARY)
        for (c in s.characteristics) service.addCharacteristic(characteristic(c))
        if (server?.addService(service) != true) fail(tr("Android non ha accettato il servizio ${s.name}.", "Android did not accept the service ${s.name}."))
    }

    private fun characteristic(c: CharacteristicSpec): BluetoothGattCharacteristic {
        var properties = 0
        var permissions = 0
        if (c.read) { properties = properties or BluetoothGattCharacteristic.PROPERTY_READ; permissions = permissions or BluetoothGattCharacteristic.PERMISSION_READ }
        if (c.write) { properties = properties or BluetoothGattCharacteristic.PROPERTY_WRITE; permissions = permissions or BluetoothGattCharacteristic.PERMISSION_WRITE }
        if (c.notify) properties = properties or BluetoothGattCharacteristic.PROPERTY_NOTIFY
        val out = BluetoothGattCharacteristic(UUID.fromString(Uuids.normalize(c.uuid)), properties, permissions)
        if (c.notify) out.addDescriptor(BluetoothGattDescriptor(CCCD, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
        local[c.key] = out
        return out
    }

    private fun advertiseDevice() {
        val s = spec ?: return
        val data = AdvertiseData.Builder()
        // A 128-bit UUID takes 18 of the 31 bytes: advertise only the first one; short ones all fit.
        val uuids = s.services.map { Uuids.normalize(it.uuid) }
        val short = uuids.filter { it.endsWith("-0000-1000-8000-00805f9b34fb") }
        for (u in if (short.size == uuids.size) short.take(6) else uuids.take(1)) data.addServiceUuid(ParcelUuid.fromString(u))
        val response = AdvertiseData.Builder().setIncludeDeviceName(options.includeName).build()
        advertise(data.build(), response, connectable = true)
    }

    private fun advertise(data: AdvertiseData, response: AdvertiseData?, connectable: Boolean) {
        val parameters = AdvertisingSetParameters.Builder()
            .setLegacyMode(true).setConnectable(connectable).setScannable(connectable)
            // The unit is 0.625 ms.
            .setInterval((options.intervalMillis / 0.625).toInt().coerceIn(AdvertisingSetParameters.INTERVAL_MIN, AdvertisingSetParameters.INTERVAL_MAX))
            .setTxPowerLevel(when (options.power) {
                AdvertisePower.LOW -> AdvertisingSetParameters.TX_POWER_LOW
                AdvertisePower.MEDIUM -> AdvertisingSetParameters.TX_POWER_MEDIUM
                AdvertisePower.HIGH -> AdvertisingSetParameters.TX_POWER_HIGH
            }).build()
        val cb = object : AdvertisingSetCallback() {
            override fun onAdvertisingSetStarted(set: AdvertisingSet?, txPower: Int, status: Int) = here {
                if (status == ADVERTISE_SUCCESS) {
                    advertising = set
                    events.add(LogKind.INFO, tr("Annunci attivi ogni ${options.intervalMillis} ms, potenza $txPower dBm", "Advertising every ${options.intervalMillis} ms, power $txPower dBm"))
                    publish()
                } else fail(when (status) {
                    ADVERTISE_FAILED_DATA_TOO_LARGE -> tr("Il contenuto supera i 31 byte. Togli il nome del telefono.", "The content exceeds 31 bytes. Remove the phone name.")
                    ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> tr("Troppi annunci attivi: chiudi le altre app che usano il Bluetooth.", "Too many active advertisements: close the other apps that use Bluetooth.")
                    ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> tr("Questo telefono non può trasmettere annunci BLE.", "This phone cannot transmit BLE advertisements.")
                    else -> tr("Gli annunci non sono partiti (codice $status).", "Advertising did not start (code $status).")
                })
            }

            override fun onAdvertisingEnabled(set: AdvertisingSet?, enable: Boolean, status: Int) = here {
                events.add(LogKind.INFO, if (enable) tr("Annunci ripresi", "Advertising resumed") else tr("Annunci sospesi", "Advertising paused"))
            }

            override fun onAdvertisingDataSet(set: AdvertisingSet?, status: Int) = here {
                if (status != ADVERTISE_SUCCESS) events.add(LogKind.ERROR, tr("Aggiornamento del pacchetto rifiutato (codice $status)", "Packet update refused (code $status)"))
            }

            private fun here(action: () -> Unit) { handler.post { if (callback === this) action() } }
        }
        callback = cb
        val advertiser = radio.adapter?.bluetoothLeAdvertiser ?: return fail(tr("Questo telefono non può trasmettere annunci BLE.", "This phone cannot transmit BLE advertisements."))
        try {
            advertiser.startAdvertisingSet(parameters, data, response, null, null, cb, handler)
        } catch (_: SecurityException) { fail(tr("Manca il permesso di trasmettere annunci.", "Permission to transmit advertisements is missing.")) }
        catch (e: IllegalArgumentException) { fail(tr("Contenuto non valido: ${e.message}", "Invalid content: ${e.message}")) }
    }

    override fun startBeacon(format: BeaconFormat, values: BeaconValues, options: AdvertiseOptions) {
        val payload = BeaconEncoder.encode(format, values)
        if (running && beaconRunning) {
            // Already on air: change only the content, without stopping.
            title = "Beacon ${format.label}"
            try { advertising?.setAdvertisingData(payload.toData()) } catch (_: SecurityException) { fail(tr("Manca il permesso di trasmettere annunci.", "Permission to transmit advertisements is missing.")) }
            events.add(LogKind.OUT, "${format.label}: ${Bytes.hex(payload.data, "")}")
            publish()
            return
        }
        stop()
        error = null
        events.clear()
        if (readiness() != RadioReadiness.READY) { publish(); return }
        this.options = options
        running = true
        beaconRunning = true
        title = "Beacon ${format.label}"
        events.add(LogKind.OUT, "${format.label}: ${Bytes.hex(payload.data, "")}")
        advertise(payload.toData(), null, connectable = false)
        publish()
    }

    private fun BeaconPayload.toData(): AdvertiseData = AdvertiseData.Builder().also { b ->
        serviceUuid?.let { b.addServiceData(ParcelUuid.fromString(KnownUuids.full(it)), data) }
        companyId?.let { b.addManufacturerData(it, data) }
    }.build()

    private fun fail(text: String) {
        events.add(LogKind.ERROR, text)
        stop()
        error = text
        publish()
    }

    override fun stop() {
        val wasRunning = running
        running = false
        beaconRunning = false
        val cb = callback
        callback = null
        advertising = null
        try {
            if (radio.adapter?.isEnabled == true) {
                cb?.let { radio.adapter?.bluetoothLeAdvertiser?.stopAdvertisingSet(it) }
                centrals.values.forEach { server?.cancelConnection(it) }
            }
            server?.close()
        } catch (_: SecurityException) { }
        server = null
        spec = null
        title = null
        pendingServices.clear(); values.clear(); local.clear(); centrals.clear(); subscriptions.clear(); outbox.clear(); sending.clear(); prepared.clear()
        if (wasRunning) events.add(LogKind.INFO, tr("Trasmissione fermata", "Transmission stopped"))
        publish()
    }

    override fun setValue(key: String, data: ByteArray) {
        val c = local[key] ?: return
        values[key] = data
        if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) for ((address, keys) in subscriptions) if (key in keys) {
            // If the radio is slow, only the latest value of each characteristic is kept.
            outbox.getOrPut(address) { LinkedHashMap() }[key] = data
            pump(address)
        }
        publish()
    }

    private fun pump(address: String) {
        if (address in sending) return
        val device = centrals[address] ?: return
        val box = outbox[address] ?: return
        val (key, data) = box.entries.firstOrNull()?.toPair() ?: return
        box.remove(key)
        val c = local[key] ?: return
        val ok = try {
            if (Build.VERSION.SDK_INT >= 33) server?.notifyCharacteristicChanged(device, c, false, data) == BluetoothStatusCodes.SUCCESS
            else @Suppress("DEPRECATION") { c.value = data; server?.notifyCharacteristicChanged(device, c, false) == true }
        } catch (_: SecurityException) { false }
        if (ok) {
            sending += address
            events.add(LogKind.OUT, tr("Notifica ${label(key)} a ${device.tag()}: ${Bytes.hex(data)}", "Notification ${label(key)} to ${device.tag()}: ${Bytes.hex(data)}"))
        } else events.add(LogKind.ERROR, tr("Notifica ${label(key)} non inviata", "Notification ${label(key)} not sent"))
    }

    private fun label(key: String) = spec?.characteristics?.firstOrNull { it.key == key }?.name ?: key

    private fun seen(d: BluetoothDevice) {
        if (d.address !in centrals) { centrals[d.address] = d; events.add(LogKind.INFO, tr("Central collegato: ${d.tag()}", "Central connected: ${d.tag()}")); publish() }
    }

    private val serverCallback = object : BluetoothGattServerCallback() {
        private fun main(action: () -> Unit) { handler.post { if (server != null) action() } }
        private fun key(c: BluetoothGattCharacteristic) = local.entries.firstOrNull { it.value.uuid == c.uuid && it.value.service?.uuid == c.service?.uuid }?.key
        private fun respond(d: BluetoothDevice, id: Int, status: Int, offset: Int, data: ByteArray?) {
            try { server?.sendResponse(d, id, status, offset, data) } catch (_: SecurityException) { }
        }

        override fun onServiceAdded(status: Int, service: BluetoothGattService) = main {
            if (status == BluetoothGatt.GATT_SUCCESS) addNextService() else fail(tr("Servizio non accettato (codice $status).", "Service not accepted (code $status)."))
        }

        override fun onConnectionStateChange(d: BluetoothDevice, status: Int, newState: Int) = main {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (d.address !in foreign) seen(d)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                foreign = foreign - d.address
                subscriptions.remove(d.address); outbox.remove(d.address); sending.remove(d.address); prepared.remove(d.address)
                if (centrals.remove(d.address) != null) events.add(LogKind.INFO, tr("Central scollegato: ${d.tag()}", "Central disconnected: ${d.tag()}"))
                publish()
            }
        }

        override fun onMtuChanged(d: BluetoothDevice, mtu: Int) = main { events.add(LogKind.INFO, tr("MTU con ${d.tag()}: $mtu byte", "MTU with ${d.tag()}: $mtu bytes")) }

        override fun onCharacteristicReadRequest(d: BluetoothDevice, id: Int, offset: Int, c: BluetoothGattCharacteristic) = main {
            seen(d)
            val k = key(c)
            val v = k?.let { values[it] }
            if (v == null || offset > v.size) respond(d, id, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
            else {
                respond(d, id, BluetoothGatt.GATT_SUCCESS, offset, v.copyOfRange(offset, v.size))
                if (offset == 0) events.add(LogKind.IN, tr("${d.tag()} legge ${label(k)}: ${Bytes.hex(v)}", "${d.tag()} reads ${label(k)}: ${Bytes.hex(v)}"))
            }
        }

        override fun onCharacteristicWriteRequest(d: BluetoothDevice, id: Int, c: BluetoothGattCharacteristic, preparedWrite: Boolean, needsResponse: Boolean, offset: Int, value: ByteArray?) = main {
            seen(d)
            val k = key(c)
            val data = value ?: ByteArray(0)
            if (preparedWrite) {
                // Long write: it arrives in pieces and only counts once the central confirms it.
                val before = prepared[d.address]?.takeIf { it.first == k }?.second ?: ByteArray(0)
                val ok = k != null && offset == before.size && offset + data.size <= 512
                if (ok) prepared[d.address] = k to before + data
                if (needsResponse) respond(d, id, if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_INVALID_OFFSET, offset, data)
            } else {
                val status = if (k == null || offset != 0) BluetoothGatt.GATT_INVALID_OFFSET else accept(d, k, data)
                if (needsResponse) respond(d, id, status, offset, data)
            }
        }

        override fun onExecuteWrite(d: BluetoothDevice, id: Int, execute: Boolean) = main {
            val p = prepared.remove(d.address)
            respond(d, id, if (execute && p != null) accept(d, p.first, p.second) else BluetoothGatt.GATT_SUCCESS, 0, null)
        }

        private fun accept(d: BluetoothDevice, k: String, data: ByteArray): Int {
            val c = spec?.characteristics?.firstOrNull { it.key == k } ?: return BluetoothGatt.GATT_FAILURE
            if (c.codec.size > 0 && data.size != c.codec.size) {
                events.add(LogKind.ERROR, tr("${d.tag()} scrive ${c.name} con ${data.size} byte invece di ${c.codec.size}: rifiutato", "${d.tag()} writes ${c.name} with ${data.size} bytes instead of ${c.codec.size}: rejected"))
                return BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH
            }
            events.add(LogKind.IN, tr("${d.tag()} scrive ${c.name}: ${Bytes.hex(data)}", "${d.tag()} writes ${c.name}: ${Bytes.hex(data)}"))
            setValue(k, data)
            return BluetoothGatt.GATT_SUCCESS
        }

        override fun onDescriptorReadRequest(d: BluetoothDevice, id: Int, offset: Int, descriptor: BluetoothGattDescriptor) = main {
            seen(d)
            val on = key(descriptor.characteristic) in subscriptions[d.address].orEmpty()
            respond(d, id, BluetoothGatt.GATT_SUCCESS, offset, if (on) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
        }

        override fun onDescriptorWriteRequest(d: BluetoothDevice, id: Int, descriptor: BluetoothGattDescriptor, preparedWrite: Boolean, needsResponse: Boolean, offset: Int, value: ByteArray?) = main {
            seen(d)
            val k = key(descriptor.characteristic)
            if (descriptor.uuid == CCCD && k != null && value?.size == 2) {
                val on = value[0].toInt() and 3 != 0
                subscriptions.getOrPut(d.address) { HashSet() }.let { if (on) it += k else it -= k }
                events.add(LogKind.IN, tr("${d.tag()} ${if (on) "si iscrive a" else "annulla l'iscrizione a"} ${label(k)}", "${d.tag()} ${if (on) "subscribes to" else "unsubscribes from"} ${label(k)}"))
                if (needsResponse) respond(d, id, BluetoothGatt.GATT_SUCCESS, offset, value)
                publish()
            } else if (needsResponse) respond(d, id, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, offset, null)
        }

        override fun onNotificationSent(d: BluetoothDevice, status: Int) = main {
            sending -= d.address
            if (status != BluetoothGatt.GATT_SUCCESS) events.add(LogKind.ERROR, tr("Notifica a ${d.tag()} non consegnata (codice $status)", "Notification to ${d.tag()} not delivered (code $status)"))
            pump(d.address)
        }
    }
}
