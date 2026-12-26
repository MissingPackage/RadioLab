package app.radiolab.core.notebook

/**
 * A notebook as an ordinary Python program, with cells marked by `# %%` as in Spyder and VS Code.
 * Text cells become comments; results are left out.
 */
object PercentFile {
    private val MARK = Regex("#\\s*%%\\s*(\\[(markdown|md|raw)])?.*")

    fun write(n: Notebook): String = n.cells.joinToString("\n") { c ->
        when (c.kind) {
            CellKind.CODE -> "# %%\n" + c.source.trimEnd('\n') + "\n"
            else -> "# %% [${if (c.kind == CellKind.RAW) "raw" else "markdown"}]\n" + c.source.trimEnd('\n').lines().joinToString("") { if (it.isEmpty()) "#\n" else "# $it\n" }
        }
    }

    fun read(text: String): Notebook {
        val cells = ArrayList<NotebookCell>()
        val body = ArrayList<String>()
        var kind = CellKind.CODE
        fun flush() {
            val source = body.dropWhile { it.isBlank() }.joinToString("\n").trimEnd()
            body.clear()
            if (source.isNotEmpty()) cells += NotebookCell(NotebookCell.newId(), kind, if (kind == CellKind.CODE) source else source.lines().joinToString("\n") { it.removePrefix("#").removePrefix(" ") })
        }
        for (line in text.replace("\r\n", "\n").lines()) {
            val m = MARK.matchEntire(line)
            if (m == null) { body += line; continue }
            flush()
            kind = when (m.groupValues[2]) { "markdown", "md" -> CellKind.MARKDOWN; "raw" -> CellKind.RAW; else -> CellKind.CODE }
        }
        flush()
        return Notebook(cells)
    }
}
