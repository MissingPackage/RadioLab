package app.radiolab.radio

import android.annotation.SuppressLint
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.radiolab.core.ble.AdParser
import app.radiolab.core.ble.BeaconDecoder
import app.radiolab.core.ble.DecodedBeacon
import app.radiolab.core.ble.Rssi
import app.radiolab.ui.RadioReadiness
import app.radiolab.ui.ReceivedPacket
import app.radiolab.ui.ScanState
import app.radiolab.ui.ScannerService
import app.radiolab.ui.SeenDevice
import kotlinx.coroutines.flow.MutableStateFlow

private const val HISTORY = 600
private const val MAX_DEVICES = 200
private const val PUBLISH_MILLIS = 250L

/** Real BLE scan. All state lives on the main thread; the UI is updated at most 4 times per second. */
@SuppressLint("MissingPermission") // Every access goes through Radio.readiness.
class AndroidScanner(private val radio: Radio) : ScannerService {
    override val state = MutableStateFlow(ScanState(radio.readiness(true), false))
    override val devices = MutableStateFlow<List<SeenDevice>>(emptyList())

    private class Entry(val address: String) {
        var name: String? = null
        var rssi: Int? = null
        var last = 0L
        var count = 0
        var connectable = false
        var raw = ByteArray(0)
        var beacon: DecodedBeacon? = null
        val history = ArrayDeque<ReceivedPacket>()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val seen = LinkedHashMap<String, Entry>()
    private val starts = ArrayDeque<Long>()
    private var publishing = false

    init { radio.onChange(::refresh) }

    private fun refresh() {
        val r = radio.readiness(true)
        val scanning = state.value.scanning && r == RadioReadiness.READY
        if (state.value.scanning && !scanning) stop()
        state.value = ScanState(r, scanning, state.value.error)
    }

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = receive(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::receive)
        override fun onScanFailed(errorCode: Int) {
            val text = when (errorCode) {
                SCAN_FAILED_ALREADY_STARTED -> return
                SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "Android non ha accettato la scansione. Spegni e riaccendi il Bluetooth."
                SCAN_FAILED_SCANNING_TOO_FREQUENTLY -> "Troppe scansioni ravvicinate: aspetta 30 secondi e riprova."
                SCAN_FAILED_FEATURE_UNSUPPORTED -> "Questo tipo di scansione non è disponibile sul telefono."
                else -> "La scansione non è partita (codice $errorCode)."
            }
            state.value = ScanState(radio.readiness(true), false, text)
        }
    }

    private fun receive(r: ScanResult) {
        val record = r.scanRecord ?: return
        val address = r.device.address
        if (address !in seen && seen.size >= MAX_DEVICES) seen.remove(seen.values.minByOrNull { it.last }!!.address)
        val e = seen.getOrPut(address) { Entry(address) }
        // Android pads the packet with zeros up to the maximum length: keep only the transmitted bytes.
        val packet = AdParser.parse(record.bytes)
        val used = packet.structures.lastOrNull()?.let { it.offset + 2 + it.data.size } ?: 0
        // A malformed packet is kept as is, minus the padding: seeing the error is instructive.
        val raw = record.bytes.copyOf(if (packet.error == null) used else record.bytes.indexOfLast { it.toInt() != 0 } + 1)
        val now = System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - r.timestampNanos).coerceAtLeast(0) / 1_000_000
        val rssi = Rssi.orNull(r.rssi)
        if (!raw.contentEquals(e.raw)) { e.raw = raw; e.beacon = BeaconDecoder.decode(raw) }
        (record.deviceName ?: packet.name)?.let { e.name = it }
        if (rssi != null) e.rssi = rssi
        e.last = now
        e.count++
        e.connectable = r.isConnectable
        e.history.addLast(ReceivedPacket(now, rssi, raw))
        while (e.history.size > HISTORY) e.history.removeFirst()
        if (!publishing) {
            publishing = true
            handler.postDelayed({ publishing = false; publish() }, PUBLISH_MILLIS)
        }
    }

    private fun publish() {
        devices.value = seen.values.map { SeenDevice(it.address, it.name, it.rssi, it.last, it.count, it.connectable, it.raw, it.beacon, it.history.toList()) }
    }

    override fun start() {
        val ready = radio.readiness(true)
        if (ready != RadioReadiness.READY || state.value.scanning) { state.value = ScanState(ready, state.value.scanning); return }
        // Since Android 7 the system silently throttles apps that start more than 5 scans in 30 seconds: better to say so.
        val now = SystemClock.elapsedRealtime()
        while (starts.isNotEmpty() && now - starts.first() > 30_000) starts.removeFirst()
        if (starts.size >= 4) {
            state.value = ScanState(ready, false, "Troppe scansioni ravvicinate. Riprova fra ${(30_000 - (now - starts.first())) / 1000 + 1} secondi.")
            return
        }
        starts.addLast(now)
        val scanner = radio.adapter?.bluetoothLeScanner ?: return
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setReportDelay(0).setLegacy(false).build()
        try {
            scanner.startScan(null, settings, callback)
            state.value = ScanState(ready, true)
        } catch (e: SecurityException) {
            state.value = ScanState(radio.readiness(true), false, "Android ha negato il permesso di scansione.")
        }
    }

    override fun stop() {
        try {
            if (radio.adapter?.isEnabled == true) radio.adapter?.bluetoothLeScanner?.stopScan(callback)
        } catch (_: SecurityException) { }
        state.value = ScanState(radio.readiness(true), false)
        publish()
    }

    override fun clear() { seen.clear(); publish() }
    override fun resolve() = radio.resolve(true)
}
