package app.radiolab.core.mjs

import app.radiolab.core.code.Suggestion
import app.radiolab.core.code.SuggestionKind

/**
 * Suggestions while a script is being written. The text is incomplete by nature, so types are
 * followed through single lines such as `let f = storage.openFile(…);` and not through the grammar.
 */
object MjsCompletion {
    private const val LIMIT = 60
    private val KEYWORDS = listOf("let", "function", "return", "if", "else", "for", "while", "break", "continue", "true", "false", "undefined", "null", "typeof", "this", "in", "const", "var")

    /** [before] is the text up to the cursor, [text] the whole script. */
    fun suggest(text: String, before: String): List<Suggestion> {
        val line = before.substringAfterLast('\n')
        if (insideComment(before)) return emptyList()
        val typed = line.takeLastWhile { MjsTokens.isNamePart(it) }
        val head = MjsTokens.split(before.dropLast(typed.length)).dropLast(1)
        val last = head.lastOrNull()
        if (last != null && last.kind == MjsTokenKind.STRING && !closed(last.text)) return inString(text, head.dropLast(1), last.text.drop(1) + typed)
        if (typed.isNotEmpty() && typed[0].isDigit()) return emptyList()
        val types = types(text)
        if (last?.isSymbol(".") == true) {
            val owner = typeBefore(head, head.size - 2, types)?.first ?: return emptyList()
            return members(owner).filter { it.name.starts(typed) }.map { of(it, typed.length) }.ordered(typed)
        }
        val place = call(head)
        if (place != null && place.inObject && place.expectsName) {
            val f = function(head, place.open, types)
            if (f != null && f.second.name == "makeWith" && place.argument == 0) {
                return FlipperApi.properties(f.second.type).filter { it.name.starts(typed) }.map { Suggestion(it.name, it.type + ", " + it.doc, SuggestionKind.VALUE, it.name + ": ", typed.length) }.ordered(typed)
            }
        }
        if (typed.isEmpty()) return emptyList()
        val out = ArrayList<Suggestion>()
        for ((name, type) in types) if (name.starts(typed)) out += Suggestion(name, type.substringAfter("module:"), SuggestionKind.VALUE, name, typed.length)
        for (e in FlipperApi.globals.entries) if (e.name.starts(typed)) out += of(e, typed.length)
        for (k in KEYWORDS) if (k.starts(typed)) out += Suggestion(k, "", SuggestionKind.KEYWORD, k, typed.length)
        val seen = out.mapTo(HashSet()) { it.label }
        val words = MjsTokens.split(text).filter { it.kind == MjsTokenKind.NAME && it.text.length > 2 && it.text != typed && it.text.starts(typed) }.groupingBy { it.text }.eachCount()
        for ((w, _) in words.entries.sortedByDescending { it.value }) if (seen.add(w)) out += Suggestion(w, "", SuggestionKind.WORD, w, typed.length)
        return out.ordered(typed)
    }

    /** The function whose arguments surround the cursor, with the position of the argument being written. */
    fun signature(text: String, before: String): Pair<JsEntry, Int>? {
        if (insideComment(before)) return null
        val head = MjsTokens.split(before).dropLast(1)
        val place = call(head) ?: return null
        return function(head, place.open, types(text))?.let { it.second to place.argument }
    }

    private fun String.starts(typed: String) = startsWith(typed, ignoreCase = true)
    private fun List<Suggestion>.ordered(typed: String) = filter { it.label != typed || it.insert != typed }.sortedBy { !it.label.startsWith(typed) }.take(LIMIT)
    private fun closed(string: String) = string.length > 1 && string.last() == string[0] && string.dropLast(1).takeLastWhile { it == '\\' }.length % 2 == 0

    private fun of(e: JsEntry, replaced: Int) =
        if (e.kind == JsKind.FUNCTION) Suggestion(e.name, e.signature.substring(e.name.length), SuggestionKind.FUNCTION, e.name + "(", replaced) else Suggestion(e.name, e.type, SuggestionKind.VALUE, e.name, replaced)

    /** Whether the text ends inside a comment. */
    private fun insideComment(s: String): Boolean {
        var i = 0
        while (i < s.length) when {
            s.startsWith("//", i) -> i = s.indexOf('\n', i).let { if (it < 0) return true else it }
            s.startsWith("/*", i) -> i = s.indexOf("*/", i + 2).let { if (it < 0) return true else it + 2 }
            s[i] == '"' || s[i] == '\'' -> {
                val quote = s[i++]
                while (i < s.length && s[i] != quote) i += if (s[i] == '\\') 2 else 1
                i++
            }
            else -> i++
        }
        return false
    }

    private fun inString(text: String, head: List<MjsToken>, typed: String): List<Suggestion> {
        val place = call(head) ?: return emptyList()
        val f = function(head, place.open, types(text)) ?: return emptyList()
        val entry = f.second
        val values = when {
            entry.name == "require" -> {
                val loaded = Regex("""require\s*\(\s*["']([\w/]+)["']""").findAll(text).map { it.groupValues[1] }.toSet()
                return FlipperApi.modules.filter { it.name != FlipperApi.GLOBALS && it.name.starts(typed) && it.name !in loaded }.map { Suggestion(it.name, it.doc.substringBefore(". "), SuggestionKind.MODULE, it.name, typed.length) }.take(LIMIT)
            }
            entry.name == "set" && place.argument == 0 -> FlipperApi.properties(f.first.orEmpty()).map { it.name }
            place.inObject -> emptyList()
            else -> entry.parameter(place.argument)?.choices.orEmpty()
        }
        return values.filter { it.starts(typed) && it != typed }.map { Suggestion(it, "", SuggestionKind.VALUE, it, typed.length) }
    }

    // Where the cursor is

    /** [open] is the position of the parenthesis among the tokens. */
    private class Place(val open: Int, val argument: Int, val inObject: Boolean, val expectsName: Boolean)

    private fun call(head: List<MjsToken>): Place? {
        var depth = 0
        var commas = 0
        var inObject = false
        var i = head.size - 1
        while (i >= 0) {
            val t = head[i]
            when {
                t.kind != MjsTokenKind.SYMBOL -> Unit
                t.text == ")" || t.text == "]" || t.text == "}" -> depth++
                depth > 0 -> if (t.text == "(" || t.text == "[" || t.text == "{") depth--
                t.text == "," -> commas++
                t.text == ";" -> return null
                t.text == "[" -> commas = 0
                t.text == "{" -> {
                    // The body of a function, not the fields of an object.
                    if (inObject || head.getOrNull(i - 1)?.isSymbol(")") == true) return null
                    inObject = true
                    commas = 0
                }
                t.text == "(" -> return Place(i, commas, inObject, head.last().let { it.isSymbol("{") || it.isSymbol(",") })
            }
            i--
        }
        return null
    }

    /** Type of the owner and description of the function called at [open]. */
    private fun function(head: List<MjsToken>, open: Int, types: Map<String, String>): Pair<String?, JsEntry>? {
        val name = head.getOrNull(open - 1)?.takeIf { it.kind == MjsTokenKind.NAME } ?: return null
        if (head.getOrNull(open - 2)?.isSymbol(".") != true) return if (name.text in types) null else FlipperApi.globals.entries.firstOrNull { it.name == name.text && it.kind == JsKind.FUNCTION }?.let { null to it }
        val owner = typeBefore(head, open - 3, types)?.first ?: return null
        return members(owner).firstOrNull { it.name == name.text && it.kind == JsKind.FUNCTION }?.let { owner to it }
    }

    // Types

    private fun members(type: String): List<JsEntry> = if (type.startsWith("module:")) FlipperApi.module(type.removePrefix("module:"))?.entries.orEmpty() else FlipperApi.members(type)

    /** Type of the expression that ends with the token at [end], and where it begins. */
    private fun typeBefore(tokens: List<MjsToken>, end: Int, types: Map<String, String>): Pair<String?, Int>? {
        val t = tokens.getOrNull(end) ?: return null
        if (t.kind == MjsTokenKind.STRING) return "string" to end
        if (t.isSymbol("]")) return null
        if (t.isSymbol(")")) {
            var depth = 0
            var i = end
            while (i >= 0) {
                if (tokens[i].isSymbol(")")) depth++
                if (tokens[i].isSymbol("(") && --depth == 0) break
                i--
            }
            val f = tokens.getOrNull(i - 1)?.takeIf { it.kind == MjsTokenKind.NAME } ?: return null
            if (f.text == "require" && tokens.getOrNull(i - 2)?.isSymbol(".") != true) {
                val module = tokens.getOrNull(i + 1)?.takeIf { it.kind == MjsTokenKind.STRING }?.let { MjsTokens.stringValue(it.text) } ?: return null
                return FlipperApi.module(module)?.let { "module:" + it.name } to i - 1
            }
            val (_, entry) = function(tokens, i, types) ?: return null
            return known(entry.type) to start(tokens, i - 1)
        }
        if (t.kind != MjsTokenKind.NAME) return null
        if (tokens.getOrNull(end - 1)?.isSymbol(".") != true) return (types[t.text] ?: FlipperApi.globals.entries.firstOrNull { it.name == t.text && it.kind == JsKind.VALUE }?.type) to end
        val owner = typeBefore(tokens, end - 2, types) ?: return null
        return members(owner.first ?: return null).firstOrNull { it.name == t.text && it.kind == JsKind.VALUE }?.let { known(it.type) } to owner.second
    }

    private fun start(tokens: List<MjsToken>, name: Int): Int = if (tokens.getOrNull(name - 1)?.isSymbol(".") == true) -1 else name

    private fun known(type: String): String? = type.takeIf { it != "any" && it != "void" && it != "object" }

    /** Variables whose first value tells their type. */
    private fun types(text: String): Map<String, String> {
        val tokens = MjsTokens.split(text)
        val out = LinkedHashMap<String, String>()
        for (i in 0 until tokens.size - 3) {
            if (!(tokens[i].isKeyword("let") || tokens[i].isKeyword("var") || tokens[i].isKeyword("const")) || tokens[i + 1].kind != MjsTokenKind.NAME || !tokens[i + 2].isSymbol("=")) continue
            var end = i + 3
            var depth = 0
            while (end < tokens.size && tokens[end].kind != MjsTokenKind.END && !(depth <= 0 && (tokens[end].isSymbol(";") || tokens[end].isSymbol(",")))) {
                if (tokens[end].kind == MjsTokenKind.SYMBOL) if (tokens[end].text in "([{") depth++ else if (tokens[end].text in ")]}") depth--
                end++
            }
            val value = tokens.subList(i + 3, end)
            val type = when {
                value.isEmpty() -> null
                value.any { it.kind == MjsTokenKind.SYMBOL && it.text !in "().[]{},:" } -> null
                value[0].isSymbol("[") -> "array"
                value.size == 1 && value[0].kind == MjsTokenKind.NUMBER -> "number"
                else -> typeBefore(value, value.size - 1, out)?.first
            }
            if (type != null) out[tokens[i + 1].text] = type
        }
        return out
    }
}
