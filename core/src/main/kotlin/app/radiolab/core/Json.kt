package app.radiolab.core

/** Reader for the JSON written by [Export.json] and by Python: maps, lists, strings, Long, Double, Boolean and null. */
object Json {
    class ParseException(message: String, val position: Int) : IllegalArgumentException("$message at position $position")

    fun parse(text: String): Any? = Reader(text).document()

    @Suppress("UNCHECKED_CAST")
    fun parseObject(text: String): Map<String, Any?> =
        parse(text) as? Map<String, Any?> ?: throw ParseException("An object was expected", 0)

    private class Reader(private val s: String) {
        private var i = 0

        fun document(): Any? {
            val v = value(0)
            space()
            if (i < s.length) fail("Unexpected text")
            return v
        }

        private fun fail(message: String): Nothing = throw ParseException(message, i)

        private fun space() { while (i < s.length && s[i] in " \t\r\n") i++ }

        private fun expect(c: Char) {
            if (i >= s.length || s[i] != c) fail("'$c' was expected")
            i++
        }

        private fun value(depth: Int): Any? {
            if (depth > 200) fail("Too many nested levels")
            space()
            if (i >= s.length) fail("The text ends too soon")
            return when (s[i]) {
                '{' -> obj(depth)
                '[' -> list(depth)
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> number()
            }
        }

        private fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) fail("Unknown word")
            i += w.length
            return v
        }

        private fun obj(depth: Int): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++
            space()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                space()
                if (i >= s.length || s[i] != '"') fail("A name in quotes was expected")
                val key = string()
                space()
                expect(':')
                out[key] = value(depth + 1)
                space()
                if (i < s.length && s[i] == ',') { i++; continue }
                expect('}')
                return out
            }
        }

        private fun list(depth: Int): List<Any?> {
            val out = ArrayList<Any?>()
            i++
            space()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                out += value(depth + 1)
                space()
                if (i < s.length && s[i] == ',') { i++; continue }
                expect(']')
                return out
            }
        }

        private fun string(): String {
            i++
            val from = i
            while (i < s.length && s[i] != '"' && s[i] != '\\') i++
            if (i < s.length && s[i] == '"') return s.substring(from, i++)
            val b = StringBuilder(s.substring(from, i))
            while (i < s.length) {
                val c = s[i++]
                if (c == '"') return b.toString()
                if (c != '\\') { b.append(c); continue }
                if (i >= s.length) break
                when (val e = s[i++]) {
                    '"', '\\', '/' -> b.append(e)
                    'n' -> b.append('\n')
                    'r' -> b.append('\r')
                    't' -> b.append('\t')
                    'b' -> b.append('\b')
                    'f' -> b.append('\u000C')
                    'u' -> {
                        val code = if (i + 4 <= s.length) s.substring(i, i + 4).toIntOrNull(16) else null
                        b.append((code ?: fail("Wrong character code")).toChar())
                        i += 4
                    }
                    else -> fail("Unknown escape")
                }
            }
            fail("The string does not end")
        }

        private fun number(): Any {
            val from = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            val t = s.substring(from, i)
            return t.toLongOrNull() ?: t.toDoubleOrNull() ?: run { i = from; fail("Unexpected character") }
        }
    }
}
