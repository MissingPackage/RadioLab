package app.radiolab.core.notebook

/** The Markdown of the notebooks: what Jupyter shows, without raw HTML. */
sealed interface Block {
    class Heading(val level: Int, val text: List<Inline>) : Block
    class Paragraph(val text: List<Inline>) : Block
    class Code(val language: String, val text: String) : Block

    /** [marker] is a bullet or a number with its dot; [depth] starts from 0. */
    class Item(val marker: String, val depth: Int, val text: List<Inline>) : Block
    class Quote(val blocks: List<Block>) : Block

    /** [align] has one letter per column: l, c or r. */
    class Table(val header: List<List<Inline>>, val align: String, val rows: List<List<List<Inline>>>) : Block
    class Formula(val source: String) : Block
    class Image(val description: String, val path: String) : Block
    object Rule : Block
}

sealed interface Inline {
    class Text(val text: String, val bold: Boolean = false, val italic: Boolean = false, val link: String? = null) : Inline
    class Code(val text: String) : Inline
    class Formula(val source: String) : Inline
    object Break : Inline
}

object Markdown {
    private val HEADING = Regex("(#{1,6})\\s+(.*?)\\s*#*")
    private val ITEM = Regex("(\\s*)([-*+]|\\d{1,9}[.)])\\s+(.*)")
    private val RULE = Regex("\\s{0,3}([-*_])(\\s*\\1){2,}\\s*")
    private val IMAGE = Regex("\\s*!\\[([^\\]]*)]\\(([^)\\s]+)[^)]*\\)\\s*")
    private val SEPARATOR = Regex("\\s*\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*")
    // Android refuses a closing brace without a backslash, which Java accepts.
    private val ENVIRONMENT = Regex("\\s*\\\\begin\\{(equation|align|gather)\\*?\\}")

    fun parse(source: String): List<Block> = blocks(source.replace("\t", "    ").lines())

    private fun blocks(lines: List<String>): List<Block> {
        val out = ArrayList<Block>()
        val paragraph = ArrayList<String>()
        fun flush() {
            if (paragraph.isNotEmpty()) out += Block.Paragraph(inline(paragraph.joinToString("\n") { it.trimStart() }))
            paragraph.clear()
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val t = line.trim()
            when {
                t.isEmpty() -> { flush(); i++ }
                t.startsWith("```") || t.startsWith("~~~") -> {
                    flush()
                    val fence = t.take(3)
                    val from = ++i
                    while (i < lines.size && !lines[i].trim().startsWith(fence)) i++
                    out += Block.Code(t.drop(3).trim(), lines.subList(from, i).joinToString("\n"))
                    i++
                }
                t.startsWith("$$") -> {
                    flush()
                    val body = StringBuilder(t.drop(2))
                    while (!body.contains("$$") && i + 1 < lines.size) body.append('\n').append(lines[++i])
                    out += Block.Formula(body.toString().substringBefore("$$").trim())
                    body.toString().substringAfter("$$", "").trim().takeIf { it.isNotEmpty() }?.let(paragraph::add)
                    i++
                }
                ENVIRONMENT.containsMatchIn(line) && t.startsWith("\\begin") -> {
                    flush()
                    val body = StringBuilder(t)
                    while ("\\end{" !in body && i + 1 < lines.size) body.append('\n').append(lines[++i])
                    out += Block.Formula(body.toString().replace(Regex("\\\\(begin|end)\\{equation\\*?\\}"), "").trim())
                    i++
                }
                RULE.matches(line) -> { flush(); out += Block.Rule; i++ }
                HEADING.matches(t) -> {
                    flush()
                    val m = HEADING.matchEntire(t)!!
                    out += Block.Heading(m.groupValues[1].length, inline(m.groupValues[2]))
                    i++
                }
                IMAGE.matches(line) -> { flush(); IMAGE.matchEntire(line)!!.let { out += Block.Image(it.groupValues[1], it.groupValues[2]) }; i++ }
                t.startsWith(">") -> {
                    flush()
                    val inside = ArrayList<String>()
                    while (i < lines.size && lines[i].trim().startsWith(">")) inside += lines[i++].trim().drop(1).removePrefix(" ")
                    out += Block.Quote(blocks(inside))
                }
                ITEM.matches(line) -> {
                    flush()
                    i = items(lines, i, out)
                }
                '|' in line && i + 1 < lines.size && '-' in lines[i + 1] && SEPARATOR.matches(lines[i + 1]) -> {
                    flush()
                    val header = cells(line)
                    val align = cells(lines[i + 1]).joinToString("") { if (it.startsWith(":") && it.endsWith(":")) "c" else if (it.endsWith(":")) "r" else "l" }
                    i += 2
                    val rows = ArrayList<List<List<Inline>>>()
                    while (i < lines.size && '|' in lines[i]) {
                        val r = cells(lines[i++])
                        rows += List(header.size) { inline(r.getOrElse(it) { "" }) }
                    }
                    out += Block.Table(header.map(::inline), align.padEnd(header.size, 'l'), rows)
                }
                else -> { paragraph += line; i++ }
            }
        }
        flush()
        return out
    }

    private fun items(lines: List<String>, from: Int, out: MutableList<Block>): Int {
        var i = from
        // Column where each open level starts.
        val levels = ArrayList<Int>()
        while (i < lines.size) {
            val m = ITEM.matchEntire(lines[i]) ?: break
            val column = m.groupValues[1].length
            while (levels.isNotEmpty() && column < levels.last()) levels.removeAt(levels.size - 1)
            if (levels.isEmpty() || column >= levels.last() + 2) levels += column
            val text = StringBuilder(m.groupValues[3])
            i++
            // The item goes on until an empty line or something that starts on its own.
            while (i < lines.size && lines[i].isNotBlank() && !ITEM.matches(lines[i]) && !lines[i].trim().let { it.startsWith("```") || it.startsWith("$$") || it.startsWith("#") || it.startsWith(">") }) text.append('\n').append(lines[i++].trim())
            val marker = m.groupValues[2]
            out += Block.Item(if (marker[0].isDigit()) marker.dropLast(1) + "." else "•", levels.size - 1, inline(text.toString()))
            var next = i
            while (next < lines.size && lines[next].isBlank()) next++
            if (next < lines.size && ITEM.matches(lines[next])) i = next else break
        }
        return i
    }

    /** Cells of a table row; a bar inside code or after a backslash does not separate. */
    private fun cells(line: String): List<String> {
        val out = ArrayList<String>()
        val b = StringBuilder()
        var code = false
        var i = 0
        val t = line.trim().removePrefix("|")
        while (i < t.length) {
            val c = t[i]
            if (c == '\\' && i + 1 < t.length && t[i + 1] == '|') { b.append('|'); i += 2; continue }
            if (c == '`') code = !code
            if (c == '|' && !code) { out += b.toString().trim(); b.clear() } else b.append(c)
            i++
        }
        if (b.isNotBlank()) out += b.toString().trim()
        return out
    }

    fun inline(s: String): List<Inline> {
        val out = ArrayList<Inline>()
        text(s, bold = false, italic = false, link = null, out)
        return out
    }

    private fun text(s: String, bold: Boolean, italic: Boolean, link: String?, out: MutableList<Inline>) {
        val b = StringBuilder()
        fun flush() {
            if (b.isNotEmpty()) out += Inline.Text(b.toString(), bold, italic, link)
            b.clear()
        }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                if (s[i + 1] == '\n') { flush(); out += Inline.Break; i += 2; continue }
                if (s[i + 1] in "\\`*_{}[]()#+-.!|$~<>") { b.append(s[i + 1]); i += 2; continue }
            }
            if (c == '\n') {
                if (b.endsWith("  ")) { b.setLength(b.trimEnd().length); flush(); out += Inline.Break } else b.append(' ')
                i++
                continue
            }
            if (c == '`') {
                var n = 1
                while (i + n < s.length && s[i + n] == '`') n++
                val end = s.indexOf("`".repeat(n), i + n)
                if (end > 0) {
                    flush()
                    out += Inline.Code(s.substring(i + n, end).let { if (it.startsWith(" ") && it.endsWith(" ") && it.isNotBlank()) it.substring(1, it.length - 1) else it })
                    i = end + n
                    continue
                }
            }
            if (c == '$') {
                val end = formulaEnd(s, i)
                if (end > 0) { flush(); out += Inline.Formula(s.substring(i + 1, end)); i = end + 1; continue }
            }
            if (c == '[') {
                val m = LINK.matchAt(s, i)
                if (m != null) { flush(); text(m.groupValues[1], bold, italic, m.groupValues[2], out); i = m.range.last + 1; continue }
            }
            if (c == '*' || c == '_') {
                val double = s.startsWith("$c$c", i)
                val mark = if (double) "$c$c" else "$c"
                // An underscore inside a word, as in a name of a variable, is only an underscore.
                val opens = s.getOrNull(i + mark.length)?.isWhitespace() == false && (c == '*' || s.getOrNull(i - 1)?.isLetterOrDigit() != true)
                val end = if (opens) closing(s, i + mark.length, mark) else -1
                if (end > 0) {
                    flush()
                    text(s.substring(i + mark.length, end), bold || double, italic || !double, link, out)
                    i = end + mark.length
                    continue
                }
                if (double) { b.append(mark); i += 2; continue }
            }
            b.append(c)
            i++
        }
        flush()
    }

    private val LINK = Regex("\\[([^\\]]+)]\\(([^)\\s]+)[^)]*\\)")

    /** As in Jupyter: no space just inside the signs and no digit after the last, so that prices stay prices. */
    private fun formulaEnd(s: String, from: Int): Int {
        if (s.getOrNull(from + 1)?.isWhitespace() != false || s[from + 1] == '$') return -1
        var i = from + 1
        while (i < s.length) {
            if (s[i] == '\\') i++ else if (s[i] == '$') return if (!s[i - 1].isWhitespace() && s.getOrNull(i + 1)?.isDigit() != true) i else -1
            i++
        }
        return -1
    }

    private fun closing(s: String, from: Int, mark: String): Int {
        var i = from
        while (i < s.length) {
            when {
                s[i] == '\\' -> i++
                s[i] == '`' -> s.indexOf('`', i + 1).let { if (it > 0) i = it }
                s[i] == '$' -> formulaEnd(s, i).let { if (it > 0) i = it }
                s.startsWith(mark, i) && !s[i - 1].isWhitespace() && i > from && (mark[0] == '*' || s.getOrNull(i + mark.length)?.isLetterOrDigit() != true) -> {
                    // A single mark does not close on the first half of a double one.
                    if (mark.length == 1 && s.getOrNull(i + 1) != mark[0]) return i
                    if (mark.length == 2) {
                        // In "**a *b***" the first star of the three closes the inner part.
                        while (s.getOrNull(i + 2) == mark[0]) i++
                        return i
                    }
                    i++
                }
            }
            i++
        }
        return -1
    }
}
