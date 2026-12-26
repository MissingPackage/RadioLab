package app.radiolab.radio

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.ble.AdParser
import app.radiolab.core.ble.BeaconDecoder
import app.radiolab.core.ble.DecodedBeacon
import app.radiolab.core.ble.LinkException
import app.radiolab.core.ble.Rssi
import app.radiolab.core.devices.Advertisement
import app.radiolab.core.tr
import app.radiolab.ui.LinkInfo
import app.radiolab.ui.RadioReadiness
import app.radiolab.ui.ReceivedPacket
import app.radiolab.ui.ScanState
import app.radiolab.ui.ScannerService
import app.radiolab.ui.SeenDevice
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import kotlinx.coroutines.flow.MutableStateFlow

private const val HISTORY = 600
private const val MAX_DEVICES = 200
private const val PUBLISH_MILLIS = 250L
private const val CACHE_MILLIS = 10_000L
private const val REST_MILLIS = 8_000L

/** Real BLE scan. All state lives on the main thread; the UI is updated at most 4 times per second. */
@SuppressLint("MissingPermission") // Every access goes through Radio.readiness.
class AndroidScanner(private val radio: Radio) : ScannerService {
    override val state = MutableStateFlow(ScanState(radio.readiness(true), false))
    override val devices = MutableStateFlow<List<SeenDevice>>(emptyList())

    private class Entry(val address: String) {
        /** Knows the type of the address, which cannot be told from the address itself. */
        var device: BluetoothDevice? = null
        var completeName: String? = null
        var shortName: String? = null
        var cachedName: String? = null
        var cacheReadAt: Long? = null
        var first = 0L
        var link = LinkInfo()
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

    private class Listener(val onPacket: (Advertisement) -> Unit, val onStopped: (String) -> Unit, val language: Language)
    private val listeners = ArrayList<Listener>()
    /** The scan was started by a program, not by the user. */
    private var borrowed = false
    private val giveBack = Runnable { if (borrowed && listeners.isEmpty()) stop() }

    /** true while a program is listening. */
    val serving = MutableStateFlow(false)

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
                SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> tr("Android non ha accettato la scansione. Spegni e riaccendi il Bluetooth.", "Android did not accept the scan. Turn Bluetooth off and on.")
                SCAN_FAILED_SCANNING_TOO_FREQUENTLY -> tr("Troppe scansioni ravvicinate: aspetta 30 secondi e riprova.", "Too many scans in a short time: wait 30 seconds and try again.")
                SCAN_FAILED_FEATURE_UNSUPPORTED -> tr("Questo tipo di scansione non è disponibile sul telefono.", "This type of scan is not available on this phone.")
                else -> tr("La scansione non è partita (codice $errorCode).", "The scan did not start (code $errorCode).")
            }
            stop()
            state.value = ScanState(radio.readiness(true), false, text)
        }
    }

    private fun receive(r: ScanResult) {
        val record = r.scanRecord ?: return
        val address = r.device.address
        if (address !in seen && seen.size >= MAX_DEVICES) seen.remove(seen.values.minByOrNull { it.last }!!.address)
        val e = seen.getOrPut(address) { Entry(address) }
        e.device = r.device
        // Android pads the packet with zeros up to the maximum length: keep only the transmitted bytes.
        val packet = AdParser.parse(record.bytes)
        val used = packet.structures.lastOrNull()?.let { it.offset + 2 + it.data.size } ?: 0
        // A malformed packet is kept as is, minus the padding: seeing the error is instructive.
        val raw = record.bytes.copyOf(if (packet.error == null) used else record.bytes.indexOfLast { it.toInt() != 0 } + 1)
        val now = System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - r.timestampNanos).coerceAtLeast(0) / 1_000_000
        val rssi = Rssi.orNull(r.rssi)
        if (!raw.contentEquals(e.raw)) { e.raw = raw; e.beacon = BeaconDecoder.decode(raw) }
        // Names and data may travel in different packets: keep the last value of each.
        packet.completeName?.let { e.completeName = it }
        packet.shortName?.let { e.shortName = it }
        if (e.completeName == null && e.shortName == null) readCachedName(e, r)
        e.link = linkInfo(r)
        if (e.count == 0) e.first = now
        if (rssi != null) e.rssi = rssi
        e.last = now
        e.count++
        e.connectable = r.isConnectable
        e.history.addLast(ReceivedPacket(now, rssi, raw))
        while (e.history.size > HISTORY) e.history.removeFirst()
        if (listeners.isNotEmpty()) {
            val p = Advertisement(address, e.completeName ?: e.shortName ?: e.cachedName, rssi, now, e.connectable, raw)
            for (l in listeners) l.onPacket(p)
        }
        if (!publishing) {
            publishing = true
            handler.postDelayed({ publishing = false; publish() }, PUBLISH_MILLIS)
        }
    }

    /** Asking the system costs a call to another process: once every 10 seconds per device is enough. */
    private fun readCachedName(e: Entry, r: ScanResult) {
        val now = SystemClock.elapsedRealtime()
        if (e.cacheReadAt?.let { now - it < CACHE_MILLIS } == true) return
        e.cacheReadAt = now
        // Needs BLUETOOTH_CONNECT from Android 12: without it the name simply stays unknown.
        e.cachedName = try { r.device.name } catch (_: SecurityException) { null }
    }

    private fun linkInfo(r: ScanResult) = LinkInfo(
        legacy = r.isLegacy,
        primaryPhy = phy(r.primaryPhy),
        secondaryPhy = phy(r.secondaryPhy),
        setId = r.advertisingSid.takeIf { it != ScanResult.SID_NOT_PRESENT },
        headerTxPower = r.txPower.takeIf { it != ScanResult.TX_POWER_NOT_PRESENT },
        periodicIntervalMillis = r.periodicAdvertisingInterval.takeIf { it != ScanResult.PERIODIC_INTERVAL_NOT_PRESENT }?.let { it * 1.25 },
        truncated = r.dataStatus == ScanResult.DATA_TRUNCATED,
        randomAddress = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) null else when (r.device.addressType) {
            BluetoothDevice.ADDRESS_TYPE_PUBLIC -> false
            BluetoothDevice.ADDRESS_TYPE_RANDOM -> true
            else -> null
        },
    )

    private fun phy(value: Int): String? = when (value) {
        BluetoothDevice.PHY_LE_1M -> "LE 1M"
        BluetoothDevice.PHY_LE_2M -> "LE 2M"
        BluetoothDevice.PHY_LE_CODED -> "LE Coded"
        else -> null
    }

    private fun publish() {
        devices.value = seen.values.map {
            SeenDevice(it.address, it.completeName, it.shortName, it.cachedName, it.rssi, it.first, it.last, it.count, it.connectable, it.raw, it.beacon, it.history.toList(), it.link)
        }
    }

    override fun start() {
        val ready = radio.readiness(true)
        borrowed = false
        if (ready != RadioReadiness.READY || state.value.scanning) { state.value = ScanState(ready, state.value.scanning); return }
        // Since Android 7 the system silently throttles apps that start more than 5 scans in 30 seconds: better to say so.
        val now = SystemClock.elapsedRealtime()
        while (starts.isNotEmpty() && now - starts.first() > 30_000) starts.removeFirst()
        if (starts.size >= 4) {
            state.value = ScanState(ready, false, tr("Troppe scansioni ravvicinate. Riprova fra ${(30_000 - (now - starts.first())) / 1000 + 1} secondi.", "Too many scans in a short time. Try again in ${(30_000 - (now - starts.first())) / 1000 + 1} seconds."))
            return
        }
        starts.addLast(now)
        val scanner = radio.adapter?.bluetoothLeScanner ?: return
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setReportDelay(0).setLegacy(false).build()
        try {
            scanner.startScan(null, settings, callback)
            state.value = ScanState(ready, true)
        } catch (e: SecurityException) {
            state.value = ScanState(radio.readiness(true), false, tr("Android ha negato il permesso di scansione.", "Android denied the scan permission."))
        }
    }

    override fun stop() {
        try {
            if (radio.adapter?.isEnabled == true) radio.adapter?.bluetoothLeScanner?.stopScan(callback)
        } catch (_: SecurityException) { }
        state.value = ScanState(radio.readiness(true), false)
        publish()
        borrowed = false
        val abandoned = listeners.toList()
        listeners.clear()
        serving.value = false
        for (l in abandoned) l.onStopped(I18n.within(l.language) { tr("la scansione è stata fermata", "the scan was stopped") })
    }

    // For programs, from any thread

    private fun <T> onMain(action: () -> T): T {
        val work = FutureTask(action)
        handler.post(work)
        return try { work.get() } catch (e: ExecutionException) { throw e.cause ?: e }
    }

    fun device(address: String): BluetoothDevice? = onMain { seen[address]?.device }
    fun askWhatIsMissing() { handler.post { resolve() } }

    /** Joins the scan of the user, or starts one that ends by itself shortly after the last program has finished. */
    fun listen(onPacket: (Advertisement) -> Unit, onStopped: (String) -> Unit): AutoCloseable {
        val l = Listener(onPacket, onStopped, I18n.language)
        val leave = AutoCloseable {
            handler.post {
                listeners -= l
                serving.value = listeners.isNotEmpty()
                // Android accepts only a few starts every 30 seconds: the next program may need the scan at once.
                if (listeners.isEmpty() && borrowed) handler.postDelayed(giveBack, REST_MILLIS)
            }
        }
        val listening = try {
            onMain {
                handler.removeCallbacks(giveBack)
                if (!state.value.scanning) {
                    start()
                    borrowed = true
                }
                state.value.scanning.also { if (it) { listeners += l; serving.value = true } }
            }
        } catch (e: InterruptedException) {
            leave.close()
            throw e
        }
        if (!listening) throw LinkException(tr("La scansione non è partita: aspetta 30 secondi e riprova.", "The scan did not start: wait 30 seconds and try again."), LinkException.NOT_READY)
        return leave
    }

    override fun clear() { seen.clear(); publish() }
    override fun resolve() = radio.resolve(true)
}
