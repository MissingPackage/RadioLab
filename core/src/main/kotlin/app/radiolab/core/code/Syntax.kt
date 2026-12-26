package app.radiolab.core.code

enum class TokenKind { PLAIN, KEYWORD, BUILTIN, STRING, NUMBER, COMMENT, DEFINITION, DECORATOR, OPERATOR, BRACKET }

class Token(val start: Int, val end: Int, val kind: TokenKind)

/**
 * Splits a line into coloured pieces. What is still open at the end of a line, such as a string
 * in triple quotes, is carried to the next one by a small number: 0 means nothing.
 */
abstract class Syntax {
    abstract val keywords: Set<String>
    abstract val builtins: Set<String>

    /** Adds the tokens of [line] to [out], in order and without gaps, and returns the state for the next line. */
    abstract fun line(line: String, state: Int, out: MutableList<Token>): Int

    /** Indentation of the line that follows [before], the text on the left of the cursor. */
    abstract fun indentAfter(before: String): String

    protected fun MutableList<Token>.put(start: Int, end: Int, kind: TokenKind) {
        if (end <= start) return
        val last = lastOrNull()
        if (last != null && last.kind == kind && last.end == start && kind != TokenKind.BRACKET) this[size - 1] = Token(last.start, end, kind)
        else add(Token(start, end, kind))
    }

    protected fun wordEnd(s: String, from: Int): Int {
        var i = from
        while (i < s.length && isWord(s[i])) i++
        return i
    }

    protected fun numberEnd(s: String, from: Int): Int {
        var i = from
        val prefixed = s[i] == '0' && i + 1 < s.length && s[i + 1] in "xXbBoO"
        while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == '.' || (!prefixed && s[i] in "+-" && s[i - 1] in "eE"))) i++
        return i
    }

    companion object {
        const val INDENT = "    "

        fun isWord(c: Char) = c == '_' || c == '$' || c.isLetterOrDigit()

        /** The colouring for a file, or null for plain text. */
        fun forFile(name: String): Syntax? = when (name.substringAfterLast('.', "").lowercase()) {
            "py" -> PythonSyntax
            "js" -> JavaScriptSyntax
            "json" -> JsonSyntax
            else -> null
        }
    }
}

object PythonSyntax : Syntax() {
    override val keywords = setOf(
        "False", "None", "True", "and", "as", "assert", "async", "await", "break", "class", "continue", "def", "del", "elif", "else", "except",
        "finally", "for", "from", "global", "if", "import", "in", "is", "lambda", "nonlocal", "not", "or", "pass", "raise", "return", "try",
        "while", "with", "yield", "match", "case",
    )
    override val builtins = setOf(
        "abs", "all", "any", "bin", "bool", "bytearray", "bytes", "callable", "chr", "complex", "dict", "dir", "divmod", "enumerate", "eval",
        "exec", "filter", "float", "format", "frozenset", "getattr", "hasattr", "hash", "help", "hex", "id", "input", "int", "isinstance",
        "issubclass", "iter", "len", "list", "map", "max", "min", "next", "object", "oct", "open", "ord", "pow", "print", "property", "range",
        "repr", "reversed", "round", "set", "setattr", "slice", "sorted", "staticmethod", "classmethod", "str", "sum", "super", "tuple", "type",
        "vars", "zip", "Exception", "ValueError", "TypeError", "KeyError", "IndexError", "RuntimeError", "StopIteration", "OSError",
        "ZeroDivisionError", "KeyboardInterrupt", "NotImplementedError", "self",
    )
    // Words that are keywords only at the start of a statement.
    private val SOFT = setOf("match", "case")
    private val ENDS_BLOCK = Regex("""\s*(return|pass|break|continue|raise)\b.*""")
    private const val APOSTROPHES = 1
    private const val QUOTES = 2

    override fun line(line: String, state: Int, out: MutableList<Token>): Int {
        var i = 0
        if (state != 0) {
            val end = closing(line, 0, if (state == APOSTROPHES) "'''" else "\"\"\"")
            if (end < 0) {
                out.put(0, line.length, TokenKind.STRING)
                return state
            }
            out.put(0, end, TokenKind.STRING)
            i = end
        }
        var previous = ""
        while (i < line.length) {
            val c = line[i]
            when {
                c == '#' -> {
                    out.put(i, line.length, TokenKind.COMMENT)
                    return 0
                }
                c == '"' || c == '\'' -> {
                    val triple = line.startsWith("$c$c$c", i)
                    val end = if (triple) closing(line, i + 3, "$c$c$c") else closing(line, i + 1, c.toString())
                    out.put(i, if (end < 0) line.length else end, TokenKind.STRING)
                    if (end < 0) return if (!triple) 0 else if (c == '\'') APOSTROPHES else QUOTES
                    i = end
                    previous = "\""
                }
                c.isDigit() || (c == '.' && line.getOrNull(i + 1)?.isDigit() == true && !isWord(line.getOrElse(i - 1) { ' ' })) -> {
                    val end = numberEnd(line, i)
                    out.put(i, end, TokenKind.NUMBER)
                    i = end
                    previous = "0"
                }
                isWord(c) -> {
                    val end = wordEnd(line, i)
                    val word = line.substring(i, end)
                    val quote = line.getOrNull(end)
                    if ((quote == '"' || quote == '\'') && word.length <= 2 && word.all { it in "rRbBfFuU" }) {
                        // Prefix of a string such as f"…": coloured with it.
                        out.put(i, end, TokenKind.STRING)
                        i = end
                        continue
                    }
                    val attribute = previous == "."
                    val kind = when {
                        previous == "def" || previous == "class" -> TokenKind.DEFINITION
                        attribute -> TokenKind.PLAIN
                        word in SOFT && (line.substring(0, i).isNotBlank() || !line.trimEnd().endsWith(":")) -> TokenKind.PLAIN
                        word in keywords -> TokenKind.KEYWORD
                        word in builtins -> TokenKind.BUILTIN
                        else -> TokenKind.PLAIN
                    }
                    out.put(i, end, kind)
                    i = end
                    previous = word
                }
                c == '@' && line.substring(0, i).isBlank() -> {
                    var end = i + 1
                    while (end < line.length && (isWord(line[end]) || line[end] == '.')) end++
                    out.put(i, end, TokenKind.DECORATOR)
                    i = end
                }
                else -> {
                    out.put(i, i + 1, if (c in "()[]{}") TokenKind.BRACKET else if (c in "+-*/%=<>!&|^~@:") TokenKind.OPERATOR else TokenKind.PLAIN)
                    if (!c.isWhitespace()) previous = c.toString()
                    i++
                }
            }
        }
        return 0
    }

    private fun closing(s: String, from: Int, quote: String): Int {
        var i = from
        while (i < s.length) {
            if (s[i] == '\\') i += 2
            else if (s.startsWith(quote, i)) return i + quote.length
            else i++
        }
        return -1
    }

    override fun indentAfter(before: String): String {
        val tokens = ArrayList<Token>()
        line(before, 0, tokens)
        val indent = before.takeWhile { it == ' ' || it == '\t' }
        val end = tokens.lastOrNull { it.kind != TokenKind.COMMENT && before.substring(it.start, it.end).isNotBlank() } ?: return indent
        val code = before.substring(0, end.end).trimEnd()
        val open = tokens.filter { it.kind == TokenKind.BRACKET }.sumOf { t -> (if (before[t.start] in "([{") 1 else -1).toInt() }
        return when {
            (code.endsWith(":") && open <= 0) || code.last() in "([{" -> indent + INDENT
            ENDS_BLOCK.matches(code) && open <= 0 -> indent.removeSuffix(INDENT)
            else -> indent
        }
    }
}

object JavaScriptSyntax : Syntax() {
    override val keywords = setOf(
        "break", "case", "catch", "const", "continue", "default", "delete", "do", "else", "false", "finally", "for", "function", "if", "in",
        "instanceof", "let", "new", "null", "of", "return", "switch", "this", "throw", "true", "try", "typeof", "undefined", "var", "void", "while",
    )
    override val builtins = setOf("print", "require", "delay", "die", "load", "ffi", "chr", "parseInt", "toString", "console", "Math", "JSON", "Object", "Uint8Array")
    private const val COMMENT = 1
    private const val TEMPLATE = 2

    override fun line(line: String, state: Int, out: MutableList<Token>): Int {
        var i = 0
        if (state == COMMENT) {
            val end = line.indexOf("*/")
            out.put(0, if (end < 0) line.length else end + 2, TokenKind.COMMENT)
            if (end < 0) return COMMENT
            i = end + 2
        } else if (state == TEMPLATE) {
            val end = closing(line, 0, '`')
            out.put(0, if (end < 0) line.length else end, TokenKind.STRING)
            if (end < 0) return TEMPLATE
            i = end
        }
        var previous = ""
        while (i < line.length) {
            val c = line[i]
            when {
                line.startsWith("//", i) -> {
                    out.put(i, line.length, TokenKind.COMMENT)
                    return 0
                }
                line.startsWith("/*", i) -> {
                    val end = line.indexOf("*/", i + 2)
                    out.put(i, if (end < 0) line.length else end + 2, TokenKind.COMMENT)
                    if (end < 0) return COMMENT
                    i = end + 2
                }
                c == '"' || c == '\'' || c == '`' -> {
                    val end = closing(line, i + 1, c)
                    out.put(i, if (end < 0) line.length else end, TokenKind.STRING)
                    if (end < 0) return if (c == '`') TEMPLATE else 0
                    i = end
                }
                c.isDigit() -> {
                    val end = numberEnd(line, i)
                    out.put(i, end, TokenKind.NUMBER)
                    i = end
                }
                isWord(c) -> {
                    val end = wordEnd(line, i)
                    val word = line.substring(i, end)
                    out.put(
                        i, end,
                        when {
                            previous == "function" -> TokenKind.DEFINITION
                            previous == "." -> TokenKind.PLAIN
                            word in keywords -> TokenKind.KEYWORD
                            word in builtins -> TokenKind.BUILTIN
                            else -> TokenKind.PLAIN
                        },
                    )
                    i = end
                    previous = word
                }
                else -> {
                    out.put(i, i + 1, if (c in "()[]{}") TokenKind.BRACKET else if (c in "+-*/%=<>!&|^~?:") TokenKind.OPERATOR else TokenKind.PLAIN)
                    if (!c.isWhitespace()) previous = c.toString()
                    i++
                }
            }
        }
        return 0
    }

    private fun closing(s: String, from: Int, quote: Char): Int {
        var i = from
        while (i < s.length) {
            if (s[i] == '\\') i += 2
            else if (s[i++] == quote) return i
        }
        return -1
    }

    override fun indentAfter(before: String): String {
        val indent = before.takeWhile { it == ' ' || it == '\t' }
        return if (before.trimEnd().lastOrNull()?.let { it in "([{" } == true) indent + INDENT else indent
    }
}

object JsonSyntax : Syntax() {
    override val keywords = setOf("true", "false", "null")
    override val builtins = emptySet<String>()
    override fun line(line: String, state: Int, out: MutableList<Token>) = JavaScriptSyntax.line(line, 0, out).let { 0 }
    override fun indentAfter(before: String) = JavaScriptSyntax.indentAfter(before)
}
