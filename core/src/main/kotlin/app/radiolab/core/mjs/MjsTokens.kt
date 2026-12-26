package app.radiolab.core.mjs

enum class MjsTokenKind { NAME, KEYWORD, NUMBER, STRING, SYMBOL, END }

/** [start] and [end] are positions in the text; [line] and [column] count from 1. */
class MjsToken(val kind: MjsTokenKind, val text: String, val start: Int, val end: Int, val line: Int, val column: Int, val firstOfLine: Boolean) {
    fun isSymbol(s: String) = kind == MjsTokenKind.SYMBOL && text == s
    fun isKeyword(s: String) = kind == MjsTokenKind.KEYWORD && text == s
}

/** Splits a script the way mJS does: what mJS does not know, such as a backquote, becomes a symbol of its own. */
object MjsTokens {
    val KEYWORDS = setOf(
        "break", "case", "catch", "continue", "debugger", "default", "delete", "do", "else", "false", "finally", "for", "function", "if", "in",
        "instanceof", "new", "null", "return", "switch", "this", "throw", "true", "try", "typeof", "var", "void", "while", "with", "let", "const", "undefined",
    )

    /** Longest first. The dots of `...` and the parts of `=>` stay separate, as in mJS. */
    private val SYMBOLS = listOf(">>>=", "<<=", ">>=", ">>>", "===", "!==", "&&", "||", "<<", ">>", "--", "++", "+=", "-=", "*=", "/=", "&=", "|=", "%=", "^=", "==", "!=", "<=", ">=")

    fun isNamePart(c: Char) = c == '_' || c == '$' || c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'
    fun isNameStart(c: Char) = isNamePart(c) && c !in '0'..'9'

    fun split(s: String): List<MjsToken> {
        val out = ArrayList<MjsToken>()
        var i = 0
        var line = 1
        var lineStart = 0
        var first = true
        fun add(kind: MjsTokenKind, text: String, start: Int, end: Int) {
            out += MjsToken(kind, text, start, end, line, start - lineStart + 1, first)
            first = false
        }
        fun newLine(at: Int) {
            line++
            lineStart = at + 1
            first = true
        }
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\n' -> newLine(i++)
                c == ' ' || c == '\r' || c == '\t' || c == '\u000c' || c == '\u000b' -> i++
                s.startsWith("//", i) -> while (i < s.length && s[i] != '\n') i++
                s.startsWith("/*", i) -> {
                    val end = s.indexOf("*/", i + 2).let { if (it < 0) s.length else it + 2 }
                    while (i < end) {
                        if (s[i] == '\n') newLine(i)
                        i++
                    }
                }
                c in '0'..'9' -> {
                    val end = numberEnd(s, i)
                    add(MjsTokenKind.NUMBER, s.substring(i, end), i, end)
                    i = end
                }
                c == '"' || c == '\'' -> {
                    var end = i + 1
                    while (end < s.length && s[end] != c) end += if (s[end] == '\\' && end + 1 < s.length && (s[end + 1] == c || s[end + 1] in "bfnrtv\\")) 2 else 1
                    val closed = end < s.length
                    end = (end + 1).coerceAtMost(s.length)
                    add(MjsTokenKind.STRING, s.substring(i, end), i, end)
                    for (k in i until end) if (s[k] == '\n') newLine(k)
                    first = false
                    i = end
                    if (!closed) i = s.length
                }
                isNameStart(c) -> {
                    var end = i
                    while (end < s.length && isNamePart(s[end])) end++
                    val word = s.substring(i, end)
                    add(if (word in KEYWORDS) MjsTokenKind.KEYWORD else MjsTokenKind.NAME, word, i, end)
                    i = end
                }
                else -> {
                    val symbol = SYMBOLS.firstOrNull { s.startsWith(it, i) } ?: c.toString()
                    add(MjsTokenKind.SYMBOL, symbol, i, i + symbol.length)
                    i += symbol.length
                }
            }
        }
        add(MjsTokenKind.END, "", s.length, s.length)
        return out
    }

    private fun numberEnd(s: String, from: Int): Int {
        fun digits(at: Int): Int {
            var i = at
            while (i < s.length && s[i] in '0'..'9') i++
            return i
        }
        if (s[from] == '0' && from + 1 < s.length && s[from + 1] in "xX") {
            var i = from + 2
            while (i < s.length && s[i].digitToIntOrNull(16) != null) i++
            return i
        }
        var i = digits(from)
        if (i < s.length && s[i] == '.') i = digits(i + 1)
        if (i < s.length && s[i] in "eE") {
            val sign = i + 1 < s.length && s[i + 1] in "+-"
            val end = digits(i + if (sign) 2 else 1)
            if (end > i + if (sign) 2 else 1) i = end
        }
        return i
    }

    /** The text a string stands for, as far as the checks need it. */
    fun stringValue(token: String): String {
        val body = token.drop(1).let { if (it.endsWith(token[0])) it.dropLast(1) else it }
        val out = StringBuilder()
        var i = 0
        while (i < body.length) {
            val c = body[i++]
            if (c != '\\' || i >= body.length) { out.append(c); continue }
            when (val e = body[i++]) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'r' -> out.append('\r')
                'b' -> out.append('\b')
                'f' -> out.append('\u000c')
                'v' -> out.append('\u000b')
                'x', 'u' -> {
                    val n = if (e == 'x') 2 else 4
                    val code = body.drop(i).take(n).toIntOrNull(16)
                    if (code != null) { out.append(code.toChar()); i += n } else out.append(e)
                }
                else -> out.append(e)
            }
        }
        return out.toString()
    }
}
