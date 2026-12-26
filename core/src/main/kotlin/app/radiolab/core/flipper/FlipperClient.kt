package app.radiolab.core.flipper

import app.radiolab.core.ble.LinkException
import app.radiolab.core.tr
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class FlipperFile(val name: String, val folder: Boolean, val size: Long)

class StorageSpace(val total: Long, val free: Long)

/** Follows a transfer and may end it by returning false. */
fun interface Progress {
    fun moved(done: Long, total: Long): Boolean

    companion object { val NONE = Progress { _, _ -> true } }
}

/** Keys of the Flipper, in the order of the protocol. */
enum class FlipperKey { UP, DOWN, RIGHT, LEFT, OK, BACK }

/** What the Flipper shows, 128 by 64 points: 8 rows of 128 bytes, each byte a column of 8 points with the first at the top. */
class ScreenFrame(private val data: ByteArray, private val orientation: Int) {
    val upright: Boolean get() = orientation >= 2
    val width: Int get() = if (upright) HEIGHT else WIDTH
    val height: Int get() = if (upright) WIDTH else HEIGHT

    private fun raw(x: Int, y: Int) = data.getOrElse(y / 8 * WIDTH + x) { 0 }.toInt() shr (y % 8) and 1 == 1

    /** true if the point is dark, seen in the direction in which the Flipper is being held. */
    fun dark(x: Int, y: Int): Boolean = when (orientation) {
        1 -> raw(WIDTH - 1 - x, HEIGHT - 1 - y)
        2 -> raw(y, HEIGHT - 1 - x)
        3 -> raw(WIDTH - 1 - y, x)
        else -> raw(x, y)
    }

    companion object {
        const val WIDTH = 128
        const val HEIGHT = 64
    }
}

/**
 * Remote control of a Flipper Zero through its official RPC. Requests are carried out one at a
 * time and wait for their answer: never call them from the main thread.
 */
class FlipperClient(private val port: FlipperPort, private val patienceSeconds: Long = 20) {
    private val answers = LinkedBlockingQueue<Any>()
    private val assembler = RpcAssembler()
    private var next = 0L

    /** Messages leave from a thread of their own: a caller that gives up halfway must not leave a cut message in the stream. */
    private val sender = Executors.newSingleThreadExecutor { r -> Thread(r, "flipper-sender").apply { isDaemon = true } }
    @Volatile private var ended: String? = null

    /** true while an app started from here is running, as far as the Flipper has reported. */
    @Volatile var appRunning = false
        private set
    @Volatile var onAppState: (Boolean) -> Unit = {}

    /** Somebody follows the display, and not only for one picture. */
    @Volatile private var live = false
    @Volatile private var last: ScreenFrame? = null
    @Volatile private var picture = CompletableFuture<ScreenFrame>()

    /** Told about every new picture between [showScreen] and [hideScreen]. */
    @Volatile var onScreen: (ScreenFrame) -> Unit = {}
    @Volatile var onClosed: (String) -> Unit = {}

    val open: Boolean get() = ended == null

    init {
        port.listen(::receive) { reason ->
            ended = reason
            sender.shutdown()
            answers += LinkException(reason, LinkException.LOST)
            onClosed(reason)
        }
    }

    private fun receive(piece: ByteArray) {
        val messages = try {
            assembler.feed(piece)
        } catch (e: ProtoException) {
            // The next message cannot be found any more.
            answers += FlipperException(tr("La risposta del Flipper non si legge: ${e.message}", "The answer of the Flipper cannot be read: ${e.message}"), "protocol")
            return port.close()
        }
        for (m in messages) when {
            m.id == 0L && m.tag == RpcTag.APP_STATE -> {
                appRunning = m.fields.int(1) == 1
                onAppState(appRunning)
            }
            m.tag == RpcTag.SCREEN_FRAME -> {
                val frame = ScreenFrame(m.fields.bytes(1) ?: ByteArray(0), m.fields.int(2))
                last = frame
                picture.complete(frame)
                if (live) onScreen(frame)
            }
            else -> answers += m
        }
    }

    private fun send(message: ByteArray) {
        ended?.let { throw LinkException(it, LinkException.LOST) }
        try {
            sender.submit { port.send(message) }.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } catch (_: RejectedExecutionException) {
            throw LinkException(ended ?: tr("Il collegamento è chiuso", "The connection is closed"), LinkException.LOST)
        }
    }

    private fun message(id: Long, tag: Int, body: ProtoWriter, hasNext: Boolean = false) = RpcMessage(id, 0, hasNext, tag, body.toByteArray()).encode()

    /** Next message for [id]; what is left of an earlier request that was given up is thrown away. */
    private fun await(id: Long, seconds: Long): RpcMessage {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (true) {
            when (val a = answers.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                null -> throw FlipperException(tr("Il Flipper non risponde", "The Flipper does not answer"), "timeout")
                is Exception -> {
                    if (ended != null) answers += a
                    throw a
                }
                is RpcMessage -> if (a.id == id || a.id == 0L && a.status != 0) return checked(a)
            }
        }
    }

    private fun checked(m: RpcMessage): RpcMessage {
        if (m.status == 0) return m
        val p = RpcProblem.of(m.status)
        throw FlipperException(p?.message ?: tr("Il Flipper risponde con l'errore ${m.status}", "The Flipper answers with error ${m.status}"), p?.code ?: "error", p)
    }

    /** Sends a request and gives every message of the answer to [each], until the last one. */
    @Synchronized
    private fun request(tag: Int, body: ProtoWriter = ProtoWriter(), seconds: Long = patienceSeconds, each: (RpcMessage) -> Unit) {
        val id = ++next
        send(message(id, tag, body))
        do {
            val m = await(id, seconds)
            each(m)
        } while (m.hasNext)
    }

    private fun single(tag: Int, answer: Int, body: ProtoWriter = ProtoWriter(), seconds: Long = patienceSeconds): ProtoFields {
        var found: ProtoFields? = null
        request(tag, body, seconds) { if (it.tag == answer) found = it.fields }
        return found ?: throw FlipperException(tr("Il Flipper ha dato una risposta di altro tipo", "The Flipper gave an answer of another kind"), "protocol")
    }

    private fun command(tag: Int, body: ProtoWriter = ProtoWriter()) = request(tag, body) {}

    private fun pairs(tag: Int, answer: Int): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        request(tag) { if (it.tag == answer) out[it.fields.text(1)] = it.fields.text(2) }
        return out
    }

    // Device

    fun ping(data: ByteArray = ByteArray(0)): ByteArray = single(RpcTag.PING, RpcTag.PONG, ProtoWriter().apply { if (data.isNotEmpty()) bytes(1, data) }).bytes(1) ?: ByteArray(0)
    fun version(): Pair<Int, Int> = single(RpcTag.VERSION, RpcTag.VERSION_ANSWER).let { it.int(1) to it.int(2) }

    /** Hardware and firmware, with the names chosen by the firmware. */
    fun info(): Map<String, String> = pairs(RpcTag.DEVICE_INFO, RpcTag.DEVICE_INFO_ANSWER)

    /** Battery and charger, with the names chosen by the firmware. */
    fun power(): Map<String, String> = pairs(RpcTag.POWER, RpcTag.POWER_ANSWER)

    /** Light, sound and vibration, to find out which Flipper is connected. */
    fun alert() = command(RpcTag.ALERT)

    // Storage

    fun space(path: String): StorageSpace = single(RpcTag.STORAGE_INFO, RpcTag.STORAGE_INFO_ANSWER, path(path)).let { StorageSpace(it.number(1), it.number(2)) }

    fun list(path: String): List<FlipperFile> {
        val out = ArrayList<FlipperFile>()
        request(RpcTag.LIST, path(path)) { m -> m.fields.messages(1).mapTo(out, ::file) }
        return out
    }

    /** null if there is nothing at that path. */
    fun stat(path: String): FlipperFile? = try {
        val f = single(RpcTag.STAT, RpcTag.STAT_ANSWER, path(path)).message(1)
        FlipperFile(path.substringAfterLast('/'), f?.int(1) == 1, f?.number(3) ?: 0)
    } catch (e: FlipperException) {
        if (e.problem == RpcProblem.MISSING) null else throw e
    }

    fun md5(path: String): String = single(RpcTag.MD5, RpcTag.MD5_ANSWER, path(path), seconds = 120).text(1)

    /** A read cannot be interrupted: ending it through [progress] throws away what still arrives. */
    fun read(path: String, limit: Long = 64L shl 20, progress: Progress = Progress.NONE): ByteArray {
        val total = stat(path)?.size ?: throw problem(RpcProblem.MISSING)
        if (total > limit) throw FlipperException(tr("Il file supera ${limit shr 20} MB", "The file is larger than ${limit shr 20} MB"), "too_large")
        val out = java.io.ByteArrayOutputStream(total.toInt())
        request(RpcTag.READ, path(path)) { m ->
            m.fields.message(1)?.bytes(4)?.let { out.write(it, 0, it.size) }
            if (!progress.moved(out.size().toLong(), total)) throw cancelled()
        }
        if (out.size().toLong() != total) throw FlipperException(tr("Sono arrivati solo ${out.size()} byte su $total", "Only ${out.size()} of $total bytes arrived"), "damaged")
        return out.toByteArray()
    }

    /**
     * Writes a whole file. The data goes to a temporary file next to it, whose checksum is compared
     * before it takes the place of the old one: a lost connection never leaves half a file behind
     * under the right name.
     */
    fun write(path: String, data: ByteArray, progress: Progress = Progress.NONE) {
        checkName(path)
        val part = "$path.part"
        try {
            send(part, data, progress)
            val found = md5(part)
            if (!found.equals(md5(data), true)) throw FlipperException(tr("Il file è arrivato danneggiato: scrivilo di nuovo", "The file arrived damaged: write it again"), "damaged")
            if (stat(path) != null) delete(path)
            rename(part, path)
        } catch (e: Exception) {
            if (open) try { delete(part) } catch (_: Exception) { }
            throw e
        }
    }

    @Synchronized
    private fun send(path: String, data: ByteArray, progress: Progress) {
        val id = ++next
        var at = 0
        while (true) {
            // The Flipper stops at the first piece it cannot write and says so: no need to send the rest.
            if (answers.any { it is Exception || it is RpcMessage && (it.id == id || it.id == 0L && it.status != 0) }) await(id, 1)
            val n = minOf(PIECE, data.size - at)
            val last = at + n == data.size
            val go = progress.moved(at.toLong(), data.size.toLong())
            val piece = ProtoWriter().number(3, n).bytes(4, if (go) data.copyOfRange(at, at + n) else ByteArray(0)).toByteArray()
            send(message(id, RpcTag.WRITE, path(path).bytes(2, piece), hasNext = !last && go))
            at += n
            if (!go) {
                await(id, patienceSeconds)
                throw cancelled()
            }
            if (last) break
        }
        await(id, patienceSeconds)
        progress.moved(data.size.toLong(), data.size.toLong())
    }

    fun makeFolder(path: String) {
        checkName(path)
        command(RpcTag.MAKE_FOLDER, path(path))
    }

    /** Creates also the folders above it. */
    fun makeFolders(path: String) {
        val parts = path.trim('/').split('/')
        // The first part is the name of the storage.
        for (n in 2..parts.size) {
            val p = "/" + parts.take(n).joinToString("/")
            try {
                makeFolder(p)
            } catch (e: FlipperException) {
                if (e.problem != RpcProblem.EXISTS) throw e
            }
        }
    }

    fun delete(path: String, recursive: Boolean = false) = command(RpcTag.DELETE, path(path).flag(2, recursive))

    fun rename(from: String, to: String) {
        checkName(to)
        command(RpcTag.RENAME, path(from).text(2, to))
    }

    // Apps

    /** Starts an app by name, or the one at a path of the card. */
    fun startApp(name: String, arguments: String = "") = command(RpcTag.APP_START, ProtoWriter().text(1, name).text(2, arguments))
    fun appIsRunning(): Boolean = single(RpcTag.APP_LOCK, RpcTag.APP_LOCK_ANSWER).flag(1)

    /** Only for apps that listen to the RPC. */
    fun exitApp() = command(RpcTag.APP_EXIT)

    /** Asks for the pictures of the screen, which arrive at every change. */
    @Synchronized
    fun showScreen() {
        live = true
        startScreen()
    }

    private fun startScreen() {
        try {
            command(RpcTag.SCREEN_START)
        } catch (e: FlipperException) {
            // This connection had already asked for them.
            if (e.problem != RpcProblem.SCREEN_BUSY) throw e
        }
    }

    @Synchronized
    fun hideScreen() {
        live = false
        stopScreen()
    }

    private fun stopScreen() {
        last = null
        command(RpcTag.SCREEN_STOP)
    }

    /** One picture of the display, as it is now. */
    @Synchronized
    fun screen(): ScreenFrame {
        if (live) last?.let { return it }
        picture = CompletableFuture()
        startScreen()
        try {
            return picture.get(5, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            throw FlipperException(tr("Il Flipper non manda lo schermo", "The Flipper does not send its display"), "timeout")
        } finally {
            if (open && !live) stopScreen()
        }
    }

    /** Presses and releases a key, as a finger would. */
    fun press(key: FlipperKey, long: Boolean = false) {
        for (type in intArrayOf(PRESSED, if (long) LONG else SHORT, RELEASED)) command(RpcTag.INPUT, ProtoWriter().number(1, key.ordinal).number(2, type))
    }

    fun close() = port.close()

    private fun path(path: String) = ProtoWriter().text(1, path)
    private fun file(f: ProtoFields) = FlipperFile(f.text(2), f.int(1) == 1, f.number(3))
    private fun problem(p: RpcProblem) = FlipperException(p.message, p.code, p)
    private fun cancelled() = FlipperException(tr("Trasferimento annullato", "The transfer was cancelled"), "cancelled")

    private fun checkName(path: String) {
        if (!path.startsWith("/") || path.any { it.code !in 32..126 }) throw problem(RpcProblem.BAD_NAME)
    }

    companion object {
        /** Largest piece of a file in one message. */
        private const val PIECE = 512
        private const val PRESSED = 0
        private const val RELEASED = 1
        private const val SHORT = 2
        private const val LONG = 3

        fun md5(data: ByteArray): String = MessageDigest.getInstance("MD5").digest(data).joinToString("") { "%02x".format(it) }
    }
}
