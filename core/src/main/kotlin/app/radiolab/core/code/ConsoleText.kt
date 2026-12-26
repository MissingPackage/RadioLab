package app.radiolab.core.code

enum class ConsoleKind { OUTPUT, ERROR, VALUE, COMMAND, INPUT, NOTE }

/** A line of the console. [file] and [row] say where in the program an error occurred. */
class ConsoleLine(val number: Long, val kind: ConsoleKind, val text: String, val file: String? = null, val row: Int = 0)

/**
 * Output of the programs, limited to the latest [capacity] lines so that a program printing
 * without end cannot exhaust the memory. Not thread-safe: use it from one thread and publish [lines].
 */
class ConsoleText(private val capacity: Int = 5000, private val width: Int = 4000) {
    private val kept = ArrayDeque<ConsoleLine>()
    private var next = 0L
    private var open: StringBuilder? = null
    private var openKind = ConsoleKind.OUTPUT
    private var carriage = false

    /** Lines discarded because too many. */
    var dropped = 0L
        private set

    fun lines(): List<ConsoleLine> = open?.let { kept + ConsoleLine(next, openKind, it.toString()) } ?: kept.toList()

    /** Text as a terminal receives it: a new line only at `\n`, and `\r` starts the line again, as progress bars do. */
    fun write(kind: ConsoleKind, text: String) {
        if (open != null && openKind != kind) endLine()
        openKind = kind
        for (c in text) {
            if (c == '\n') {
                carriage = false
                if (open == null) open = StringBuilder()
                endLine()
                continue
            }
            if (c == '\r') {
                carriage = true
                continue
            }
            val b = open ?: StringBuilder().also { open = it }
            if (carriage) {
                b.setLength(0)
                carriage = false
            }
            if (b.length < width) b.append(c) else if (b.length == width) b.append(" …")
        }
    }

    /** One or more whole lines. */
    fun line(kind: ConsoleKind, text: String, file: String? = null, row: Int = 0) {
        endLine()
        for (t in text.trimEnd('\n').split('\n')) add(ConsoleLine(next++, kind, if (t.length > width) t.take(width) + " …" else t, file, row))
    }

    fun clear() {
        kept.clear()
        open = null
        dropped = 0
        carriage = false
    }

    private fun endLine() {
        val b = open ?: return
        open = null
        add(ConsoleLine(next++, openKind, b.toString()))
    }

    private fun add(l: ConsoleLine) {
        kept.addLast(l)
        while (kept.size > capacity) {
            kept.removeFirst()
            dropped++
        }
    }
}
