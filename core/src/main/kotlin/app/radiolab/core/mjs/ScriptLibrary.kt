package app.radiolab.core.mjs

/** Scripts that the app sends along with those of the user. The `library` resources hold them. */
enum class ScriptLibrary(val file: String) {
    /** Reads the parameters of an experiment and writes its state and its results. */
    EXPERIMENT("radiolab.js"),

    /** Beacon with several nominal powers. */
    PROPAGATION("propagation.js");

    val program: String get() = ScriptLibrary::class.java.getResourceAsStream("/app/radiolab/core/mjs/library/$file")!!.use { it.reader().readText() }

    companion object {
        fun of(file: String): ScriptLibrary? = entries.firstOrNull { it.file == file }
    }
}
