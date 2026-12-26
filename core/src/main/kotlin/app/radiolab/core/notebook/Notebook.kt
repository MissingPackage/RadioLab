package app.radiolab.core.notebook

import app.radiolab.core.Export
import app.radiolab.core.Json
import app.radiolab.core.plot.PlotSvg
import app.radiolab.core.python.PlotSpec
import java.util.Base64
import java.util.UUID

enum class CellKind { CODE, MARKDOWN, RAW }

/** What a cell has produced. Numbers and pictures stay in the file, so a notebook can be read without running it. */
sealed interface CellOutput {
    class Stream(val text: String, val error: Boolean) : CellOutput

    /** Value of the last expression. */
    class Value(val text: String) : CellOutput
    class Failure(val kind: String, val message: String, val trace: List<String>) : CellOutput
    class Plot(val spec: PlotSpec) : CellOutput
    class Picture(val png: ByteArray, val title: String, val aspect: Double) : CellOutput

    /** Made by another program: kept as it is, shown through its [text]. */
    class Other(val raw: Map<String, Any?>, val text: String) : CellOutput
}

class NotebookCell(
    val id: String,
    val kind: CellKind,
    val source: String,
    val outputs: List<CellOutput> = emptyList(),
    /** Position in the order of execution, null if never run in this session. */
    val count: Int? = null,
    val seconds: Double? = null,
    val collapsed: Boolean = false,
    /** Whatever other programs have written about the cell. */
    val metadata: Map<String, Any?> = emptyMap(),
) {
    companion object {
        fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)
    }
}

class Notebook(val cells: List<NotebookCell>, val metadata: Map<String, Any?> = emptyMap())

class NotebookFormatException(message: String) : IllegalArgumentException(message)

/**
 * The `.ipynb` format of Jupyter, version 4.5, which is also the only one used on the phone:
 * exporting a notebook means copying the file. Interactive plots are written twice, with their
 * numbers for this app and as an SVG picture for all the others.
 */
object NotebookFile {
    const val EXTENSION = "ipynb"
    private const val PLOT = "application/vnd.radiolab.plot+json"

    fun write(n: Notebook): String = Export.json(
        mapOf(
            "cells" to n.cells.map(::cell),
            "metadata" to (mapOf("kernelspec" to mapOf("display_name" to "Python 3", "language" to "python", "name" to "python3"), "language_info" to mapOf("name" to "python", "file_extension" to ".py")) + n.metadata),
            "nbformat" to 4,
            "nbformat_minor" to 5,
        ),
    ) + "\n"

    private fun cell(c: NotebookCell): Map<String, Any?> = buildMap {
        put("cell_type", c.kind.name.lowercase())
        put("id", c.id)
        val own = buildMap {
            c.seconds?.let { put("seconds", it) }
        }
        val jupyter = (c.metadata["jupyter"] as? Map<*, *>).orEmpty().filterKeys { it != "source_hidden" } + if (c.collapsed) mapOf("source_hidden" to true) else emptyMap()
        put("metadata", c.metadata - "radiolab" - "jupyter" + (if (own.isEmpty()) emptyMap() else mapOf("radiolab" to own)) + if (jupyter.isEmpty()) emptyMap() else mapOf("jupyter" to jupyter))
        put("source", lines(c.source))
        if (c.kind == CellKind.CODE) {
            put("execution_count", c.count)
            put("outputs", c.outputs.map { output(it, c.count) })
        }
    }

    private fun output(o: CellOutput, count: Int?): Map<String, Any?> = when (o) {
        is CellOutput.Stream -> mapOf("output_type" to "stream", "name" to if (o.error) "stderr" else "stdout", "text" to lines(o.text))
        is CellOutput.Value -> mapOf("output_type" to "execute_result", "execution_count" to count, "metadata" to emptyMap<String, Any>(), "data" to mapOf("text/plain" to lines(o.text)))
        is CellOutput.Failure -> mapOf("output_type" to "error", "ename" to o.kind, "evalue" to o.message, "traceback" to o.trace)
        is CellOutput.Plot -> display(mapOf(PLOT to PlotJson.write(o.spec), "image/svg+xml" to lines(PlotSvg.draw(o.spec)), "text/plain" to listOf(o.spec.title.ifEmpty { "plot" })))
        is CellOutput.Picture -> display(
            mapOf("image/png" to Base64.getEncoder().encodeToString(o.png) + "\n", "text/plain" to listOf(o.title.ifEmpty { "picture" })),
            mapOf("radiolab" to mapOf("title" to o.title, "aspect" to o.aspect)),
        )
        is CellOutput.Other -> o.raw
    }

    private fun display(data: Map<String, Any?>, metadata: Map<String, Any?> = emptyMap()) = mapOf("output_type" to "display_data", "metadata" to metadata, "data" to data)

    /** Lines with their final newline, as Jupyter writes them. */
    private fun lines(text: String): List<String> {
        val out = ArrayList<String>()
        var from = 0
        while (from < text.length) {
            val end = text.indexOf('\n', from).let { if (it < 0) text.length else it + 1 }
            out += text.substring(from, end)
            from = end
        }
        return out
    }

    fun read(text: String): Notebook {
        val root = try {
            Json.parseObject(text)
        } catch (e: IllegalArgumentException) {
            throw NotebookFormatException(e.message.orEmpty())
        }
        val version = (root["nbformat"] as? Number)?.toInt()
        if (version != 4) throw NotebookFormatException("nbformat ${version ?: "?"}")
        val taken = HashSet<String>()
        val cells = (root["cells"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map { c ->
            var id = c["id"] as? String ?: NotebookCell.newId()
            while (!taken.add(id)) id = NotebookCell.newId()
            val metadata = map(c["metadata"])
            val kind = when (c["cell_type"]) {
                "code" -> CellKind.CODE
                "markdown" -> CellKind.MARKDOWN
                else -> CellKind.RAW
            }
            NotebookCell(
                id, kind, joined(c["source"]).replace("\r\n", "\n"),
                (c["outputs"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map { output(map(it)) },
                (c["execution_count"] as? Number)?.toInt(),
                (map(metadata["radiolab"])["seconds"] as? Number)?.toDouble(),
                map(metadata["jupyter"])["source_hidden"] == true, metadata,
            )
        }
        return Notebook(cells, map(root["metadata"]))
    }

    private fun output(o: Map<String, Any?>): CellOutput {
        val data = map(o["data"])
        fun other() = CellOutput.Other(o, joined(data["text/plain"]).ifEmpty { (o["output_type"] as? String).orEmpty() })
        return when (o["output_type"]) {
            "stream" -> CellOutput.Stream(joined(o["text"]), o["name"] == "stderr")
            "error" -> CellOutput.Failure(joined(o["ename"]), joined(o["evalue"]), (o["traceback"] as? List<*>).orEmpty().map { plain(it.toString()) })
            "display_data", "execute_result" -> {
                val plot = data[PLOT] as? Map<*, *>
                val png = data["image/png"]
                try {
                    when {
                        plot != null -> CellOutput.Plot(PlotJson.read(plot))
                        png != null -> {
                            val own = map(map(o["metadata"])["radiolab"])
                            CellOutput.Picture(Base64.getMimeDecoder().decode(joined(png)), own["title"] as? String ?: "", (own["aspect"] as? Number)?.toDouble() ?: 0.0)
                        }
                        // A value with richer forms than its text belongs to another program.
                        o["output_type"] == "execute_result" && data.keys == setOf("text/plain") -> CellOutput.Value(joined(data["text/plain"]))
                        else -> other()
                    }
                } catch (_: IllegalArgumentException) {
                    other()
                }
            }
            else -> other()
        }
    }

    /** Jupyter colours the errors with terminal codes. */
    private fun plain(s: String) = s.replace(Regex("\u001B\\[[0-9;]*m"), "")

    private fun joined(v: Any?): String = when (v) {
        is String -> v
        is List<*> -> v.joinToString("")
        else -> ""
    }

    @Suppress("UNCHECKED_CAST")
    private fun map(v: Any?): Map<String, Any?> = v as? Map<String, Any?> ?: emptyMap()
}
