package app.radiolab.core.code

import app.radiolab.core.I18n
import app.radiolab.core.Json
import app.radiolab.core.Language

enum class ApiKind { FUNCTION, CLASS, VALUE }

class ApiEntry(val name: String, val kind: ApiKind, val signature: String, private val english: String, private val italian: String?, val members: List<ApiEntry>) {
    val doc: String get() = if (I18n.language == Language.ITALIAN) italian ?: english else english
}

class ApiModule(val name: String, private val english: String, private val italian: String?, val entries: List<ApiEntry>) {
    val shortName: String get() = name.substringAfterLast('.')
    val doc: String get() = if (I18n.language == Language.ITALIAN) italian ?: english else english

    /** True for the modules written for this app, which are fully documented. */
    val own: Boolean get() = name.startsWith("radiolab.")
}

/** Functions of the Python libraries, for the guide and for completion. Written by `python/tools/describe_api.py`. */
object ApiGuide {
    val modules: List<ApiModule> by lazy {
        val text = ApiGuide::class.java.getResourceAsStream("/app/radiolab/core/code/python_api.json")!!.use { it.reader().readText() }
        objects(Json.parseObject(text)["modules"]).map { ApiModule(it["name"] as String, it["doc"] as String, it["doc_it"] as String?, entries(it["entries"])) }
    }
    private val byName by lazy { modules.associateBy { it.name } }

    fun module(name: String): ApiModule? = byName[name]

    /** Modules and names inside [name], such as `fft` in `numpy`. */
    fun submodules(name: String): List<String> = modules.map { it.name }.filter { it.startsWith("$name.") }.map { it.removePrefix("$name.") }

    private fun entries(value: Any?): List<ApiEntry> = objects(value).map {
        ApiEntry(it["name"] as String, ApiKind.valueOf((it["kind"] as String).uppercase()), it["signature"] as String, it["doc"] as String, it["doc_it"] as String?, entries(it["members"]))
    }

    @Suppress("UNCHECKED_CAST")
    private fun objects(value: Any?) = (value as? List<*>).orEmpty() as List<Map<String, Any?>>
}
