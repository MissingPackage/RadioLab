package app.radiolab.core.mjs

import app.radiolab.core.Tr

/** [type] is `any` when every value is accepted. [choices] are the only texts accepted, if they are known. */
class JsParameter(val name: String, val type: String, val optional: Boolean, val repeated: Boolean, val choices: List<String>, private val text: Tr?) {
    val doc: String get() = text?.toString().orEmpty()
}

enum class JsKind { FUNCTION, VALUE, PROPERTY }

/** A function, a value or, for a view, an option. [type] is what the function returns. */
class JsEntry(val name: String, val kind: JsKind, val signature: String, val type: String, val parameters: List<JsParameter>, private val text: Tr) {
    val doc: String get() = text.toString()
    val required: Int get() = parameters.count { !it.optional && !it.repeated }
    val most: Int get() = if (parameters.any { it.repeated }) Int.MAX_VALUE else parameters.size

    fun parameter(position: Int): JsParameter? = parameters.getOrNull(position) ?: parameters.lastOrNull()?.takeIf { it.repeated }
}

/** What `require()` returns, or the values of a type. [feature] is the name to ask the firmware for, if not all have it. */
class JsGroup(val name: String, val needs: List<String>, val feature: String?, val parent: String?, private val text: Tr?, val entries: List<JsEntry>) {
    val doc: String get() = text?.toString().orEmpty()
}

/** The JavaScript functions of the Flipper, for the guide, the suggestions and the checks. */
object FlipperApi {
    const val GLOBALS = "(globals)"

    /** Version of the JavaScript SDK the descriptions follow. */
    const val SDK = "1.0"
    private const val PREFIX = "@flipperdevices/fz-sdk/"
    private val HEAD = Regex("""(module|type) (\S+)(?: needs (.+?))?(?: feature (\S+))?(?: extends (\S+))?""")
    private val FUNCTION = Regex("""(\w+)\((.*)\): (.+)""")
    private val PARAMETER = Regex("""(\.\.\.)?(\w+)(\?)?: (.+)""")

    private val groups: List<Pair<Boolean, JsGroup>> by lazy {
        parse(FlipperApi::class.java.getResourceAsStream("/app/radiolab/core/mjs/flipper_api.txt")!!.use { it.reader().readLines() })
    }
    val modules: List<JsGroup> by lazy { groups.filter { it.first }.map { it.second } }
    private val types by lazy { groups.filter { !it.first }.associate { it.second.name to it.second } }
    private val byName by lazy { modules.associateBy { it.name } }
    val globals: JsGroup get() = byName.getValue(GLOBALS)

    fun module(name: String): JsGroup? = byName[name.removePrefix(PREFIX)]?.takeIf { it.name != GLOBALS }
    fun type(name: String): JsGroup? = types[name]

    /** Everything a value of this type has, with what it takes from its parent. */
    fun members(type: String): List<JsEntry> {
        val t = types[type] ?: return emptyList()
        return t.entries.filter { it.kind != JsKind.PROPERTY } + (t.parent?.let(::members).orEmpty())
    }

    fun properties(type: String): List<JsEntry> = types[type]?.entries.orEmpty().filter { it.kind == JsKind.PROPERTY }

    /** Names of the types that [type] is made from, itself included. */
    fun lineage(type: String): List<String> = generateSequence(type) { types[it]?.parent }.toList()

    private fun parse(lines: List<String>): List<Pair<Boolean, JsGroup>> {
        val out = ArrayList<Pair<Boolean, JsGroup>>()
        var i = 0
        fun skip() { while (i < lines.size && (lines[i].isBlank() || lines[i].startsWith("#"))) i++ }
        fun both(s: String): Tr = s.split(" | ").let { if (it.size == 2) Tr(it[1], it[0]) else error("Line $i needs two languages: $s") }
        skip()
        while (i < lines.size) {
            val (kind, name, needs, feature, parent) = (HEAD.matchEntire(lines[i]) ?: error("Line ${i + 1}: ${lines[i]}")).destructured
            i++
            var doc: Tr? = null
            if (lines[i].startsWith("- ")) doc = both(lines[i++].drop(2))
            val entries = ArrayList<JsEntry>()
            while (i < lines.size && lines[i].isNotBlank()) {
                val line = lines[i++]
                val text = both(lines[i++].removePrefix("- "))
                val notes = HashMap<String, Tr>()
                while (i < lines.size && lines[i].startsWith("  ")) lines[i++].trim().let { notes[it.substringBefore(':')] = both(it.substringAfter(": ")) }
                entries += entry(line.substringBefore(' '), line.substringAfter(' '), text, notes)
            }
            out += (kind == "module") to JsGroup(name, needs.split(", ").filter { it.isNotEmpty() }, feature.ifEmpty { null }, parent.ifEmpty { null }, doc, entries)
            skip()
        }
        return out
    }

    private fun entry(kind: String, signature: String, text: Tr, notes: Map<String, Tr>): JsEntry {
        if (kind != "fn") return JsEntry(signature.substringBefore(':'), if (kind == "prop") JsKind.PROPERTY else JsKind.VALUE, signature, signature.substringAfter(": "), emptyList(), text)
        val (name, parameters, type) = FUNCTION.matchEntire(signature)!!.destructured
        val list = parameters.split(", ").filter { it.isNotEmpty() }.map {
            val (dots, p, optional, t) = PARAMETER.matchEntire(it)!!.destructured
            val choices = if (t.startsWith("\"")) t.split('|').map { c -> c.trim('"') } else emptyList()
            JsParameter(p, if (choices.isEmpty()) t else "string", optional.isNotEmpty(), dots.isNotEmpty(), choices, notes[p])
        }
        val unknown = notes.keys - list.map { it.name }.toSet()
        require(unknown.isEmpty()) { "$name has no parameter ${unknown.first()}" }
        return JsEntry(name, JsKind.FUNCTION, signature, type, list, text)
    }
}
