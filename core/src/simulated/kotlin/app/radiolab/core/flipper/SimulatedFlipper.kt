package app.radiolab.core.flipper

import app.radiolab.core.ble.BleConnection
import app.radiolab.core.ble.LinkException
import app.radiolab.core.ble.RemoteCharacteristic
import app.radiolab.core.ble.Uuids
import java.util.TreeMap
import java.util.concurrent.Executors

/**
 * A simulation of the serial service and of the RPC of a Flipper, for the tests only. It follows
 * what the sources of the firmware do; nothing here was recorded from a real device, except the
 * values of the information service.
 */
class SimulatedFlipper(override val mtu: Int = 517, private val mute: Set<Int> = emptySet()) : BleConnection {
    override val address = "80:E1:26:00:00:01"

    /** Path to content; null for a folder. */
    val files = TreeMap<String, ByteArray?>().apply {
        put("/ext", null)
        put("/ext/apps", null)
        put("/ext/apps/Scripts", null)
        put("/ext/apps/Scripts/hello.js", "print(\"hello\");".toByteArray())
    }
    /** The app that is open, with its arguments. */
    val started = ArrayList<Pair<String, String>>()

    /** Every app opened so far. */
    val history = ArrayList<Pair<String, String>>()

    /** Name or path under which the firmware lets the script runner be opened; null if it does not. */
    var runner: String? = "JS Runner"
    val pressed = ArrayList<FlipperKey>()

    /** What an app does once started, given its arguments: nothing unless a test says otherwise. */
    var onStart: (String) -> Unit = {}
    private var showing = false
    var damageWrites = false

    /** Largest number of bytes that were in the buffer at the same time. */
    var deepest = 0
    var overflowed = false

    private val device = Executors.newSingleThreadExecutor { Thread(it, "simulated-flipper").apply { isDaemon = true } }
    private val listeners = HashMap<Int, (ByteArray, Long) -> Unit>()
    private val assembler = RpcAssembler()
    private var credit = 1024
    private var held = 0
    private val closing = java.util.concurrent.CopyOnWriteArrayList<(String) -> Unit>()
    @Volatile override var open = true
    private var writing: Pair<String, ByteArray>? = null
    private var writingId = 0L

    override val characteristics = listOf(
        RemoteCharacteristic(0, SerialServicePort.SERVICE, SerialServicePort.TX, read = true, indicate = true),
        RemoteCharacteristic(1, SerialServicePort.SERVICE, SerialServicePort.RX, read = true, write = true, writeWithoutResponse = true),
        RemoteCharacteristic(2, SerialServicePort.SERVICE, SerialServicePort.FLOW, read = true, notify = true),
        RemoteCharacteristic(3, Uuids.full("180F"), Uuids.full("2A19"), read = true, notify = true),
        RemoteCharacteristic(4, Uuids.full("180A"), Uuids.full("2A29"), read = true),
        RemoteCharacteristic(5, Uuids.full("180A"), Uuids.full("2A28"), read = true),
    )

    override fun read(id: Int): ByteArray = when (id) {
        2 -> creditBytes()
        3 -> byteArrayOf(87)
        4 -> "Flipper Devices Inc.".toByteArray()
        5 -> "8b29aaa1 420 0 28-11-2026".toByteArray()
        else -> ByteArray(0)
    }

    private fun creditBytes() = byteArrayOf(0, 0, (credit shr 8).toByte(), credit.toByte())

    override fun write(id: Int, data: ByteArray, response: Boolean) {
        if (!open) throw LinkException("closed", LinkException.LOST)
        require(data.size <= mtu - 3)
        synchronized(this) {
            // Like the firmware: more bytes than announced are lost.
            if (data.size > credit) { overflowed = true; return }
            credit -= data.size
            held += data.size
            deepest = maxOf(deepest, held)
        }
        device.execute {
            assembler.feed(data).forEach(::process)
            val renewed = synchronized(this) {
                held -= data.size
                (credit == 0 && held == 0).also { if (it) credit = 1024 }
            }
            if (renewed) listeners[2]?.invoke(creditBytes(), 0)
        }
    }

    override fun subscribe(id: Int, listener: ((data: ByteArray, timeMillis: Long) -> Unit)?) {
        if (listener == null) listeners -= id else listeners[id] = listener
    }

    override fun rssi(): Int? = -48
    override fun onClosed(listener: (String) -> Unit) { closing += listener }
    override fun close() = drop("closed")

    fun drop(reason: String) {
        if (!open) return
        open = false
        closing.forEach { it(reason) }
        closing.clear()
    }

    /** Changes the files as a script on the Flipper would, between one request and the next. */
    fun <T> onDevice(action: () -> T): T = device.submit(action).get()

    fun appClosed() = device.execute { send(RpcMessage(0, 0, false, RpcTag.APP_STATE, ByteArray(0))) }

    /** A frame around the screen and, when an app is open, a filled square in the middle. */
    private fun show() {
        val data = ByteArray(1024)
        fun dark(x: Int, y: Int) { data[y / 8 * 128 + x] = (data[y / 8 * 128 + x].toInt() or (1 shl y % 8)).toByte() }
        for (x in 0 until 128) { dark(x, 0); dark(x, 63) }
        for (y in 0 until 64) { dark(0, y); dark(127, y) }
        if (started.isNotEmpty()) for (x in 56 until 72) for (y in 24 until 40) dark(x, y)
        send(RpcMessage(0, 0, false, RpcTag.SCREEN_FRAME, ProtoWriter().bytes(1, data).toByteArray()))
    }

    private fun send(m: RpcMessage) = m.encode().toList().chunked(mtu - 3).forEach { listeners[0]?.invoke(it.toByteArray(), 0) }
    private fun answer(q: RpcMessage, tag: Int, body: ProtoWriter = ProtoWriter(), more: Boolean = false) = send(RpcMessage(q.id, 0, more, tag, body.toByteArray()))
    private fun refuse(q: RpcMessage, problem: RpcProblem) = send(RpcMessage(q.id, problem.number, false, RpcTag.EMPTY, ByteArray(0)))
    private fun done(q: RpcMessage) = answer(q, RpcTag.EMPTY)

    private fun entry(path: String, md: Boolean = false): ByteArray {
        val c = files[path]
        return ProtoWriter().flag(1, c == null).text(2, path.substringAfterLast('/')).number(3, c?.size ?: 0).apply { if (md && c != null) text(5, FlipperClient.md5(c)) }.toByteArray()
    }

    private fun pairs(q: RpcMessage, tag: Int, values: List<Pair<String, String>>) =
        values.forEachIndexed { i, (k, v) -> answer(q, tag, ProtoWriter().text(1, k).text(2, v), more = i < values.lastIndex) }

    private fun process(q: RpcMessage) {
        if (q.tag in mute) return
        if (writing != null && q.id != writingId) {
            // Another request ends a file left halfway.
            send(RpcMessage(writingId, RpcProblem.INTERRUPTED.number, false, RpcTag.EMPTY, ByteArray(0)))
            writing?.let { (path, data) -> files[path] = data }
            writing = null
        }
        if (q.tag == RpcTag.WRITE) writingId = q.id
        val f = q.fields
        val path = f.text(1)
        when (q.tag) {
            RpcTag.PING -> answer(q, RpcTag.PONG, ProtoWriter().apply { f.bytes(1)?.let { bytes(1, it) } })
            RpcTag.VERSION -> answer(q, RpcTag.VERSION_ANSWER, ProtoWriter().number(1, 0).number(2, 26))
            RpcTag.DEVICE_INFO -> pairs(q, RpcTag.DEVICE_INFO_ANSWER, listOf("hardware_model" to "Flipper Zero", "hardware_target" to "7", "firmware_commit" to "8b29aaa1", "firmware_version" to "420", "protobuf_version_minor" to "26"))
            RpcTag.POWER -> pairs(q, RpcTag.POWER_ANSWER, listOf("charge_level" to "87", "charge_state" to "discharging", "battery_voltage" to "4085", "battery_temp" to "24"))
            RpcTag.ALERT -> done(q)
            RpcTag.STORAGE_INFO -> if (path == "/ext" || path == "/int") answer(q, RpcTag.STORAGE_INFO_ANSWER, ProtoWriter().number(1, 15_900_000_000).number(2, 15_100_000_000)) else refuse(q, RpcProblem.BAD_NAME)
            RpcTag.LIST -> if (path !in files) refuse(q, RpcProblem.MISSING) else {
                val inside = files.keys.filter { it.startsWith("$path/") && '/' !in it.substring(path.length + 1) }.chunked(8)
                if (inside.isEmpty()) answer(q, RpcTag.LIST_ANSWER)
                inside.forEachIndexed { i, part -> answer(q, RpcTag.LIST_ANSWER, ProtoWriter().apply { part.forEach { bytes(1, entry(it)) } }, more = i < inside.lastIndex) }
            }
            RpcTag.STAT -> if (path in files) answer(q, RpcTag.STAT_ANSWER, ProtoWriter().bytes(1, ProtoWriter().flag(1, files[path] == null).number(3, files[path]?.size ?: 0).toByteArray())) else refuse(q, RpcProblem.MISSING)
            RpcTag.MD5 -> files[path]?.let { answer(q, RpcTag.MD5_ANSWER, ProtoWriter().text(1, FlipperClient.md5(it))) } ?: refuse(q, RpcProblem.MISSING)
            RpcTag.READ -> files[path]?.let { data ->
                val parts = data.toList().chunked(512).ifEmpty { listOf(emptyList()) }
                parts.forEachIndexed { i, p -> answer(q, RpcTag.READ_ANSWER, ProtoWriter().bytes(1, ProtoWriter().bytes(4, p.toByteArray()).toByteArray()), more = i < parts.lastIndex) }
            } ?: refuse(q, RpcProblem.MISSING)
            RpcTag.WRITE -> {
                val parent = path.substringBeforeLast('/')
                if (parent !in files) {
                    if (writing == null) refuse(q, RpcProblem.MISSING)
                    writing = if (q.hasNext) path to ByteArray(0) else null
                    return
                }
                val data = (writing?.second ?: ByteArray(0)) + (f.message(2)?.bytes(4) ?: ByteArray(0))
                writing = if (q.hasNext) path to data else null
                if (!q.hasNext) {
                    files[path] = if (damageWrites && data.isNotEmpty()) data.copyOf().also { it[0] = (it[0] + 1).toByte() } else data
                    done(q)
                }
            }
            RpcTag.MAKE_FOLDER -> if (path in files) refuse(q, RpcProblem.EXISTS) else if (path.substringBeforeLast('/') !in files) refuse(q, RpcProblem.MISSING) else { files[path] = null; done(q) }
            RpcTag.DELETE -> {
                val inside = files.keys.filter { it.startsWith("$path/") }
                if (inside.isNotEmpty() && !f.flag(2)) refuse(q, RpcProblem.NOT_EMPTY) else { files.keys.removeAll(inside.toSet() + path); done(q) }
            }
            RpcTag.RENAME -> if (path !in files) refuse(q, RpcProblem.MISSING) else { files[f.text(2)] = files.remove(path); done(q) }
            RpcTag.APP_LOCK -> answer(q, RpcTag.APP_LOCK_ANSWER, ProtoWriter().flag(1, started.isNotEmpty()))
            RpcTag.APP_START -> when {
                started.isNotEmpty() -> refuse(q, RpcProblem.APP_RUNNING)
                "js" in path.lowercase() && path != runner -> refuse(q, RpcProblem.BAD_PARAMETERS)
                else -> {
                    started += path to f.text(2)
                    history += path to f.text(2)
                    done(q)
                    // Every change of the display is sent, as the firmware does.
                    if (showing) show()
                    onStart(f.text(2))
                }
            }
            RpcTag.SCREEN_START -> if (showing) refuse(q, RpcProblem.SCREEN_BUSY) else {
                showing = true
                done(q)
                show()
            }
            RpcTag.SCREEN_STOP -> { showing = false; done(q) }
            RpcTag.INPUT -> {
                val key = FlipperKey.entries[f.int(1)]
                if (f.int(2) == 2) {
                    pressed += key
                    // Back closes the app that is open, as the console of the script runner does.
                    if (key == FlipperKey.BACK) started.clear()
                }
                done(q)
                if (showing) show()
            }
            else -> refuse(q, RpcProblem.NOT_IMPLEMENTED)
        }
    }
}
