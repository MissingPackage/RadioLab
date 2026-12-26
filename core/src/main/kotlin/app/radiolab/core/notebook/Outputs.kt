package app.radiolab.core.notebook

import app.radiolab.core.python.ControlKind
import app.radiolab.core.python.PythonEvent

/**
 * Collects what a cell shows while it runs. Printed text is joined, a figure shown again takes the
 * place of the earlier one, and the results of a group of controls stay below those controls.
 * Not thread-safe.
 */
class Outputs(start: List<CellOutput> = emptyList()) {
    private class Part {
        val list = ArrayList<CellOutput>()
        var characters = 0

        /** What is shown belongs to the previous call: it goes away when something new arrives, so that nothing flickers. */
        var stale = false
    }

    private val top = Part()
    private val groups = LinkedHashMap<Int, Pair<CellOutput.Controls, Part>>()
    private var part = top

    init {
        for (o in start) {
            top.list += o
            if (o is CellOutput.Controls && o.group != null) groups[o.group] = o to Part().also { it.list += o.outputs }
        }
    }

    fun list(): List<CellOutput> = top.list.map { o -> if (o is CellOutput.Controls && o.group != null) groups[o.group]?.let { (c, p) -> c.with(p.list.toList()) } ?: o else o }

    /** Returns false if the event is not something to show. */
    fun add(e: PythonEvent): Boolean {
        when (e) {
            is PythonEvent.Output -> print(e.text, e.error)
            is PythonEvent.Value -> put(CellOutput.Value(e.text, e.table, e.latex))
            is PythonEvent.Failure -> put(CellOutput.Failure(e.kind, e.message, trace(e), e.frames.lastOrNull { it.own }?.let { it.file.removeSurrounding("<", ">") to it.line }))
            is PythonEvent.Plot -> {
                val same = fresh().list.indexOfFirst { it is CellOutput.Plot && it.spec.figure == e.spec.figure }
                if (same >= 0) part.list[same] = CellOutput.Plot(e.spec) else put(CellOutput.Plot(e.spec))
            }
            is PythonEvent.Image -> put(CellOutput.Picture(e.png, e.title, e.aspect))
            is PythonEvent.Controls -> {
                val c = CellOutput.Controls(e.controls, emptyList(), e.group)
                groups[e.group] = c to Part()
                put(c)
            }
            is PythonEvent.Area -> {
                // After a stop the old results stay, since there are no new ones.
                if (e.group == null && part.stale && e.whole) fresh()
                part.stale = false
                part = groups[e.group]?.second ?: top
                part.stale = e.group != null
            }
            else -> return false
        }
        return true
    }

    /** Remembers the position of the controls, for when the notebook is opened again. */
    fun moved(group: Int, values: Map<String, Any?>) {
        val (c, p) = groups[group] ?: return
        groups[group] = c.with(controls = c.controls.map { if (it.name in values && it.kind != ControlKind.BUTTON) it.with(values[it.name]) else it }) to p
    }

    private fun fresh(): Part {
        if (part.stale) {
            part.list.clear()
            part.characters = 0
            part.stale = false
        }
        return part
    }

    private fun put(o: CellOutput) {
        if (fresh().list.size < MAX_OUTPUTS) part.list += o
    }

    private fun print(text: String, error: Boolean) {
        val p = fresh()
        if (p.characters >= MAX_CHARACTERS) return
        var piece = text
        p.characters += piece.length
        if (p.characters >= MAX_CHARACTERS) piece = piece.dropLast(p.characters - MAX_CHARACTERS) + "\n…"
        val last = p.list.lastOrNull()
        if (last is CellOutput.Stream && last.error == error) p.list[p.list.size - 1] = CellOutput.Stream(join(last.text, piece), error)
        else put(CellOutput.Stream(join("", piece), error))
    }

    /** `\r` starts the line again, as progress bars do. */
    private fun join(before: String, piece: String): String {
        if ('\r' !in piece && !before.endsWith('\r')) return before + piece
        val out = StringBuilder(before)
        for (c in piece) {
            if (c != '\n' && out.isNotEmpty() && out.last() == '\r') out.setLength(out.lastIndexOf("\n") + 1)
            out.append(c)
            if (c == '\n' && out.length > 1 && out[out.length - 2] == '\r') out.deleteCharAt(out.length - 2)
        }
        return out.toString()
    }

    private fun trace(e: PythonEvent.Failure): List<String> = buildList {
        for (f in e.frames) {
            add("  ${f.file.removeSurrounding("<", ">")}, line ${f.line}" + if (f.function.isEmpty() || f.function == "<module>") "" else ", in ${f.function}")
            if (f.source.isNotEmpty()) add("    ${f.source}")
        }
        add(if (e.message.isEmpty()) e.kind else "${e.kind}: ${e.message}")
        e.cause?.let { add("Caused by $it") }
    }

    private companion object {
        const val MAX_OUTPUTS = 200
        const val MAX_CHARACTERS = 200_000
    }
}
