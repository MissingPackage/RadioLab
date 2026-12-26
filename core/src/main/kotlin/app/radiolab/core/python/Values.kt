package app.radiolab.core.python

import app.radiolab.core.Export
import app.radiolab.core.RawJson

/** The first rows of a table: each cell is a Double, a Long or a String. */
class TableData(val columns: List<String>, val index: List<String>, val rows: List<List<Any?>>, val totalRows: Int, val totalColumns: Int) {
    val whole: Boolean get() = rows.size == totalRows && columns.size == totalColumns

    companion object {
        /** null if the description is not a table. */
        fun read(m: Map<*, *>?): TableData? {
            val columns = (m?.get("columns") as? List<*>)?.map { it.toString() } ?: return null
            val rows = (m["rows"] as? List<*>)?.map { r -> (r as? List<*>).orEmpty().map(::cell) } ?: return null
            val index = (m["index"] as? List<*>).orEmpty().map { it.toString() }
            if (index.size != rows.size || rows.any { it.size != columns.size }) return null
            val total = (m["total"] as? List<*>).orEmpty().map { (it as? Number)?.toInt() }
            return TableData(columns, index, rows, total.getOrNull(0) ?: rows.size, total.getOrNull(1) ?: columns.size)
        }

        private fun cell(v: Any?): Any? = when (v) {
            is Double -> v
            is Number -> v.toLong()
            else -> v?.toString()
        }
    }

    fun describe(): Map<String, Any?> = mapOf("columns" to columns, "index" to index, "rows" to rows.map(::row), "total" to listOf(totalRows, totalColumns))

    /** On one line. A fractional number stays one also when it is whole: 1.0 does not come back as 1. */
    private fun row(r: List<Any?>) = RawJson(r.joinToString(", ", "[", "]") { if (it is Double && it.isFinite()) it.toString() else Export.json(it) })
}

enum class ControlKind(val key: String) {
    SLIDER("slider"), RANGE("range"), MENU("menu"), CHECK("check"), BUTTON("button"), NUMBER("number"), TEXT("text"), FILE("file")
}

/**
 * A control made by `radiolab.widgets`. Its [value] depends on the kind: a Double, a list of two for
 * a range, the position in [options] for a menu or a file, a Boolean, a String.
 */
class Control(
    val name: String,
    val label: String,
    val kind: ControlKind,
    val value: Any?,
    val min: Double?,
    val max: Double?,
    val step: Double?,
    val whole: Boolean,
    val unit: String,
    val options: List<String>,
) {
    fun with(value: Any?) = Control(name, label, kind, value, min, max, step, whole, unit, options)

    fun describe(): Map<String, Any?> = mapOf(
        "name" to name, "label" to label, "kind" to kind.key, "value" to value, "min" to min, "max" to max, "step" to step, "whole" to whole, "unit" to unit, "options" to options,
    )

    companion object {
        /** null for a kind that this version does not know or a value that does not fit it. */
        fun read(m: Map<*, *>): Control? {
            val kind = ControlKind.entries.firstOrNull { it.key == m["kind"] } ?: return null
            val name = m["name"] as? String ?: return null
            val options = (m["options"] as? List<*>).orEmpty().map { it.toString() }
            fun number(key: String) = (m[key] as? Number)?.toDouble()
            val low = number("min")
            val high = number("max")
            if ((kind == ControlKind.SLIDER || kind == ControlKind.RANGE) && (low == null || high == null || low >= high)) return null
            val v = m["value"]
            val value: Any = when (kind) {
                ControlKind.SLIDER, ControlKind.NUMBER -> (v as? Number)?.toDouble()
                ControlKind.RANGE -> (v as? List<*>)?.mapNotNull { (it as? Number)?.toDouble() }?.takeIf { it.size == 2 }
                ControlKind.MENU -> (v as? Number)?.toInt()?.takeIf { it in options.indices }
                ControlKind.FILE -> (v as? Number)?.toInt()?.takeIf { it < options.size }
                ControlKind.CHECK, ControlKind.BUTTON -> v == true
                ControlKind.TEXT -> v as? String
            } ?: return null
            return Control(name, m["label"] as? String ?: name, kind, value, low, high, number("step"), m["whole"] == true, m["unit"] as? String ?: "", options)
        }
    }
}
