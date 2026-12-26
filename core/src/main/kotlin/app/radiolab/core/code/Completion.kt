package app.radiolab.core.code

enum class SuggestionKind { KEYWORD, FUNCTION, CLASS, VALUE, MODULE, WORD }

/** [insert] replaces the [replaced] characters on the left of the cursor. */
class Suggestion(val label: String, val detail: String, val kind: SuggestionKind, val insert: String, val replaced: Int)

/**
 * Suggestions for Python without running anything: names of the libraries, reached through the
 * imports of the file, then words already used in it. Values and their types are not known.
 */
object Completion {
    private val IMPORT = Regex("""^\s*import\s+(.+)$""")
    private val FROM = Regex("""^\s*from\s+([\w.]+)\s+import\s+\(?(.+?)\)?\s*$""")
    private val WORD = Regex("""[A-Za-z_]\w*""")
    private val DOTTED = Regex("""((?:[A-Za-z_]\w*\.)*)([A-Za-z_]\w*)?$""")
    private const val LIMIT = 60

    /** What each name of the file stands for: `np` → `numpy`, `sine` → `radiolab.signals.sine`. */
    fun imports(text: String): Map<String, String> {
        val out = HashMap<String, String>()
        fun each(list: String, use: (name: String, alias: String?) -> Unit) {
            for (part in list.substringBefore('#').split(',')) {
                val words = part.trim().split(Regex("\\s+"))
                if (words[0].isNotEmpty()) use(words[0], words.getOrNull(2)?.takeIf { words.getOrNull(1) == "as" })
            }
        }
        for (line in text.lineSequence()) {
            FROM.find(line)?.let { m -> each(m.groupValues[2]) { name, alias -> out[alias ?: name] = "${m.groupValues[1]}.$name" } }
                ?: IMPORT.find(line)?.let { m -> each(m.groupValues[1]) { name, alias -> if (alias != null) out[alias] = name else out[name.substringBefore('.')] = name.substringBefore('.') } }
        }
        return out
    }

    /** [before] is the text of the line on the left of the cursor. */
    fun suggest(text: String, before: String, localModules: List<String> = emptyList()): List<Suggestion> {
        val tokens = ArrayList<Token>()
        PythonSyntax.line(before, 0, tokens)
        if (tokens.lastOrNull()?.kind.let { it == TokenKind.COMMENT || it == TokenKind.STRING || it == TokenKind.NUMBER }) return emptyList()

        val statement = before.trimStart()
        if (statement.startsWith("from ") && " import" in statement) {
            val typed = before.takeLastWhile { Syntax.isWord(it) }
            return members(statement.removePrefix("from ").substringBefore(" import").trim(), typed, call = false)
        }
        if (statement.startsWith("import ") || statement.startsWith("from ")) {
            val typed = before.takeLastWhile { Syntax.isWord(it) || it == '.' }
            val names = (ApiGuide.modules.map { it.name } + "radiolab" + "scipy" + "pandas" + "sympy" + localModules).distinct()
            return names.filter { it.startsWith(typed) && it != typed }.sorted().map { Suggestion(it, "", SuggestionKind.MODULE, it, typed.length) }
        }

        val match = DOTTED.find(before) ?: return emptyList()
        val path = match.groupValues[1].trimEnd('.')
        val typed = match.groupValues[2]
        val known = imports(text)
        if (path.isNotEmpty()) {
            val first = path.substringBefore('.')
            val target = (known[first] ?: return emptyList()) + path.removePrefix(first)
            return members(target, typed, call = true)
        }
        if (typed.isEmpty()) return emptyList()
        val out = ArrayList<Suggestion>()
        for ((name, target) in known) {
            val entry = entry(target)
            if (name.matches(typed)) out += if (entry == null) Suggestion(name, target, SuggestionKind.MODULE, name, typed.length) else of(entry, name, typed.length, true)
        }
        for (k in PythonSyntax.builtins) if (k.matches(typed)) out += Suggestion(k, "", SuggestionKind.FUNCTION, k, typed.length)
        for (k in PythonSyntax.keywords) if (k.matches(typed)) out += Suggestion(k, "", SuggestionKind.KEYWORD, k, typed.length)
        val seen = out.mapTo(HashSet()) { it.label }
        val words = WORD.findAll(text).map { it.value }.filter { it.length > 2 && it.matches(typed) && it != typed }.groupingBy { it }.eachCount()
        for ((w, _) in words.entries.sortedByDescending { it.value }) if (seen.add(w)) out += Suggestion(w, "", SuggestionKind.WORD, w, typed.length)
        return out.filter { it.label != typed }.sortedBy { !it.label.startsWith(typed) }.take(LIMIT)
    }

    private fun String.matches(typed: String) = startsWith(typed, ignoreCase = true)

    private fun entry(target: String): ApiEntry? {
        val name = target.substringAfterLast('.')
        return ApiGuide.module(target.substringBeforeLast('.', ""))?.entries?.firstOrNull { it.name == name }
    }

    private fun members(target: String, typed: String, call: Boolean): List<Suggestion> {
        if (target == "radiolab") return ApiGuide.modules.filter { it.own && it.shortName.matches(typed) }.map { Suggestion(it.shortName, it.doc.substringBefore('\n'), SuggestionKind.MODULE, it.shortName, typed.length) }
        val modules = ApiGuide.submodules(target).filter { it.matches(typed) }.map { Suggestion(it, "", SuggestionKind.MODULE, it, typed.length) }
        val entries = ApiGuide.module(target)?.entries ?: entry(target)?.members ?: return modules
        return (modules + entries.filter { it.name.matches(typed) }.map { of(it, it.name, typed.length, call) }).sortedBy { !it.label.startsWith(typed) }.take(LIMIT)
    }

    private fun of(e: ApiEntry, name: String, replaced: Int, call: Boolean): Suggestion {
        val kind = when (e.kind) {
            ApiKind.FUNCTION -> SuggestionKind.FUNCTION
            ApiKind.CLASS -> SuggestionKind.CLASS
            ApiKind.VALUE -> SuggestionKind.VALUE
        }
        return Suggestion(name, e.signature.ifEmpty { e.doc.substringBefore('\n') }, kind, if (call && kind == SuggestionKind.FUNCTION) "$name(" else name, replaced)
    }
}

/** Parts of a file separated by lines beginning with `# %%`, as many editors do. */
object Cells {
    private val MARK = Regex("""^# ?%%.*""")

    fun present(text: String) = text.lineSequence().any(MARK::matches)

    /** The part around [line], counted from 0. Empty lines come first so that errors keep the line numbers of the file. */
    fun around(text: String, line: Int): String {
        val lines = text.split('\n')
        val at = line.coerceIn(0, lines.size - 1)
        val start = (at downTo 0).firstOrNull { MARK.matches(lines[it]) } ?: 0
        val end = (at + 1 until lines.size).firstOrNull { MARK.matches(lines[it]) } ?: lines.size
        return "\n".repeat(start) + lines.subList(start, end).joinToString("\n")
    }
}
