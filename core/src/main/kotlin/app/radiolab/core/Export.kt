package app.radiolab.core

import java.util.Locale

/** JSON already written, to be copied as it is. */
class RawJson(val text: String)

/** Minimal, dependency-free export to CSV (RFC 4180) and JSON. */
object Export {
    fun csv(header: List<String>, rows: List<List<Any?>>): String = buildString {
        append(header.joinToString(",") { cell(it) }).append("\r\n")
        for (r in rows) append(r.joinToString(",") { cell(it) }).append("\r\n")
    }

    private fun cell(v: Any?): String {
        val s = when (v) {
            null -> ""
            is Double -> number(v)
            else -> v.toString()
        }
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    private fun number(v: Double): String =
        if (v.isNaN() || v.isInfinite()) "" else if (v == Math.rint(v) && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString()

    /** Serialises maps, lists, numbers, booleans, strings and null. */
    fun json(value: Any?, indent: Int = 0): String {
        val pad = "  ".repeat(indent + 1)
        val end = "  ".repeat(indent)
        return when (value) {
            null -> "null"
            is String -> quote(value)
            is RawJson -> value.text
            is Boolean, is Int, is Long -> value.toString()
            is Double -> number(value).ifEmpty { "null" }
            is DoubleArray -> json(value.toList(), indent)
            is IntArray -> json(value.toList(), indent)
            is Map<*, *> -> if (value.isEmpty()) "{}" else value.entries.joinToString(",\n", "{\n", "\n$end}") { (k, v) -> "$pad${quote(k.toString())}: ${json(v, indent + 1)}" }
            is List<*> -> when {
                value.isEmpty() -> "[]"
                value.all { it is Number || it is Boolean } -> value.joinToString(", ", "[", "]") { json(it) }
                else -> value.joinToString(",\n", "[\n", "\n$end]") { pad + json(it, indent + 1) }
            }
            else -> quote(value.toString())
        }
    }

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append(String.format(Locale.ROOT, "\\u%04x", c.code))
            else -> append(c)
        }
        append('"')
    }
}
