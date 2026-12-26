package app.radiolab.core

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KProperty

/** Languages of the interface and of the course. Exported data and file formats never depend on them. */
enum class Language(val code: String, val title: String, val locale: Locale) {
    ITALIAN("it", "Italiano", Locale.ITALY),
    ENGLISH("en", "English", Locale.UK);

    companion object {
        /** Italian on Italian systems, English everywhere else. */
        fun forSystem(languageCode: String) = if (languageCode == "it") ITALIAN else ENGLISH

        fun fromCode(code: String?) = entries.firstOrNull { it.code == code }
    }
}

object I18n {
    @Volatile private var chosen: Language = Language.ITALIAN
    private val override = ThreadLocal<Language>()

    /** Set once at start-up and whenever the user picks another language; the interface is then rebuilt. */
    var language: Language
        get() = override.get() ?: chosen
        set(value) { chosen = value }

    /** Runs [block] in a fixed language on this thread, for data that must not depend on the interface. */
    fun <T> within(language: Language, block: () -> T): T {
        val before = override.get()
        override.set(language)
        try {
            return block()
        } finally {
            if (before == null) override.remove() else override.set(before)
        }
    }

    val locale: Locale get() = language.locale
}

/** The text in the current language. Both versions live next to each other so that neither is forgotten. */
fun tr(it: String, en: String): String = if (I18n.language == Language.ITALIAN) it else en

/** A text decided once, for example in an enum, and read in the language in use at that moment. */
class Tr(private val it: String, private val en: String) {
    /** For names that are the same in both languages. */
    constructor(same: String) : this(same, same)

    operator fun getValue(owner: Any?, property: KProperty<*>): String = toString()

    override fun toString() = tr(it, en)
}

/** A table containing texts, built once per language the first time it is needed. */
class PerLanguage<T>(private val build: () -> T) {
    private val built = ConcurrentHashMap<Language, T & Any>()

    @Suppress("UNCHECKED_CAST")
    operator fun getValue(owner: Any?, property: KProperty<*>): T = built.getOrPut(I18n.language) { build() as (T & Any) }
}
