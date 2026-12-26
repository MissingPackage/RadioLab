package app.radiolab.core.devices

import app.radiolab.core.ble.BleConnection
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.LinkException
import app.radiolab.core.flipper.SimulatedFlipper
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Devices that exist only in the tests, transmitting every 20 ms while someone listens. */
class SimulatedRadio(val flipper: SimulatedFlipper = SimulatedFlipper()) : LabRadio {
    private class Source(val address: String, val name: String?, val raw: ByteArray, val rssi: (Int) -> Int?)

    private val sources = listOf(
        // The advertisement of the BLE Beacon app that was captured from a real Flipper.
        Source("4C:FF:12:00:00:01", "FZ BTH2", Bytes.parseHex("020106 1216D2FC4001620CBC0E431800020C08023606 0809465A2042544832")!!) { if (it % 5 == 4) null else -50 - it % 3 },
        Source(flipper.address, "Flipper Test", Bytes.parseHex("020106 03028230 0D09466C69707065722054657374")!!) { -48 },
        Source("11:22:33:44:55:66", "Twin", Bytes.parseHex("020106")!!) { -80 },
        Source("11:22:33:44:55:77", "Twin", Bytes.parseHex("020106")!!) { -81 },
    )
    /** An advertisement more, if this gives one: what a script of the Flipper transmits. */
    @Volatile var beacon: () -> Advertisement? = { null }
    val latest = java.util.concurrent.ConcurrentHashMap<String, Advertisement>()
    override val heard get() = latest.values.toList()
    override var own = listOf(OwnDevice("My Flipper", true, listOf(flipper.address)))
    val listeners = AtomicInteger()
    val connections = CopyOnWriteArrayList<Pair<String, Boolean>>()
    @Volatile var ready = true
    @Volatile var stopAfter: Int? = null

    override fun listen(onPacket: (Advertisement) -> Unit, onStopped: (String) -> Unit): AutoCloseable {
        if (!ready) throw LinkException("Bluetooth is off", LinkException.NOT_READY)
        listeners.incrementAndGet()
        val t = Thread {
            try {
                var i = 0
                while (true) {
                    for (s in sources) {
                        val p = Advertisement(s.address, s.name, s.rssi(i), System.currentTimeMillis(), true, s.raw)
                        // Of the devices heard, the app keeps the last power that was measured.
                        latest[s.address] = if (p.rssi != null) p else Advertisement(p.address, p.name, latest[s.address]?.rssi, p.timeMillis, true, p.raw)
                        onPacket(p)
                    }
                    beacon()?.let(onPacket)
                    if (i++ == stopAfter) return@Thread onStopped("Bluetooth was turned off")
                    Thread.sleep(20)
                }
            } catch (_: InterruptedException) { }
        }.apply { isDaemon = true; start() }
        return AutoCloseable { listeners.decrementAndGet(); t.interrupt() }
    }

    override fun connect(address: String, pair: Boolean, timeoutSeconds: Int): BleConnection {
        connections += address to pair
        flipper.open = true
        return flipper
    }
}

/** A user who answers at once, and remembers the questions. */
class ScriptedUser(var answer: (AccessRequest) -> Boolean = { true }) : UserGate {
    val asked = CopyOnWriteArrayList<String>()
    override fun allow(request: AccessRequest): Boolean {
        asked += "${request.kind} ${request.detail}".trim()
        return answer(request)
    }

    var pick: String? = null
    override fun choose(flippersOnly: Boolean) = pick
}

class MemoryArchive : LabArchive {
    override val all = CopyOnWriteArrayList<SavedData>()
    override fun save(title: String, summary: String, measured: Boolean, parameters: Map<String, Any?>, csv: String) {
        all += SavedData("experiment-${all.size + 1}", "Python", title, summary, 1000L + all.size, measured, app.radiolab.core.Export.json(parameters), csv)
    }
}
