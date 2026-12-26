package app.radiolab.core.devices

/**
 * Records waiting for a program that reads them in groups. The radio never waits: if the program is
 * too slow the oldest records are dropped and counted.
 */
class RecordStream(private val capacity: Int = 20_000, private val patienceMillis: Long = 60_000) {
    class Batch(val records: List<Any?>, val lost: Long, /** Reason why nothing else will come, null while it goes on. */ val ended: String?)

    private val held = ArrayDeque<Any?>()
    private var lost = 0L
    private var ended: String? = null
    private var read = System.nanoTime()
    private var closer: AutoCloseable? = null
    private val lock = Object()

    /** What to close when the stream ends: at once if it has already ended. */
    fun owns(source: AutoCloseable) {
        val late = synchronized(lock) {
            if (ended == null) closer = source
            ended != null
        }
        if (late) source.close()
    }

    fun offer(record: Any?) {
        val forgotten = synchronized(lock) {
            if (ended != null) return
            if (held.size >= capacity) {
                held.removeFirst()
                lost++
            }
            held.addLast(record)
            lock.notifyAll()
            (System.nanoTime() - read) / 1_000_000 > patienceMillis
        }
        // A program that ended without closing the stream must not keep the radio busy.
        if (forgotten) end("nobody was reading")
    }

    fun end(reason: String) {
        val c = synchronized(lock) {
            if (ended != null) return
            ended = reason
            lock.notifyAll()
            closer.also { closer = null }
        }
        c?.close()
    }

    /** Waits for the first record, but not for more than [waitMillis]. What was already received is delivered also after the end. */
    fun next(max: Int, waitMillis: Long): Batch = synchronized(lock) {
        val limit = System.nanoTime() + waitMillis * 1_000_000
        while (held.isEmpty() && ended == null) {
            val left = (limit - System.nanoTime()) / 1_000_000
            if (left <= 0) break
            lock.wait(left)
        }
        read = System.nanoTime()
        val out = ArrayList<Any?>(minOf(max, held.size))
        while (out.size < max && held.isNotEmpty()) out += held.removeFirst()
        Batch(out, lost, if (held.isEmpty()) ended else null)
    }
}
