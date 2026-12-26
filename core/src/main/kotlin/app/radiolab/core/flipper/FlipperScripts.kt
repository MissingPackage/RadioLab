package app.radiolab.core.flipper

import app.radiolab.core.tr
import java.text.Normalizer

/** How the script on the Flipper compares with the one on the phone. */
enum class Delivery {
    /** The Flipper has no file at that path. */
    ABSENT,
    SAME,
    DIFFERENT,
}

/** What is known after asking the Flipper to run a script. */
enum class Launch {
    /** The Flipper opened its script runner on the file. It does not tell whether the script then works. */
    OPENED,

    /** The firmware does not let the phone open the script runner: the user has to start the script by hand. */
    BY_HAND,
}

/**
 * Scripts written on the phone and run by the JS Runner of the Flipper. Sending and running are
 * separate steps, and neither tells how the script ended: only the files it writes, or its
 * screen, can.
 */
object FlipperScripts {
    /** Folder that the Scripts app of the Flipper shows. */
    const val FOLDER = "/ext/apps/Scripts/RadioLab"

    /** Folder for what the scripts write. */
    const val DATA = "/ext/apps_data/radiolab"

    /**
     * Names under which the runner can be opened: its name where the firmware lists it among the
     * apps, otherwise its file, which RogueMaster and the official firmware keep in different places.
     */
    private const val RUNNER = "JS Runner"
    private val RUNNER_FILES = listOf("/ext/apps/Main/js_app.fap", "/ext/apps/assets/js_app.fap", "/ext/apps/Scripts/js_app.fap", "/ext/apps/Tools/js_app.fap")

    /** Path on the Flipper for a file of a project: the storage accepts only plain characters. */
    fun path(project: String, file: String): String = "$FOLDER/${plain(project)}/" + file.split('/').joinToString("/", transform = ::plain)

    private fun plain(name: String): String {
        val letters = Normalizer.normalize(name, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val clean = letters.map { if (it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "._-") it else '_' }.joinToString("").trim('.')
        return clean.take(60).ifEmpty { "_" }
    }

    private val LOADED = Regex("""\bload\s*\(\s*__dirname\s*\+\s*["']/([^"']+)["']""")

    /** Files that a script loads from its own folder: they have to be sent with it. */
    fun loads(script: String): List<String> = LOADED.findAll(script).map { it.groupValues[1] }.distinct().toList()

    fun compare(client: FlipperClient, path: String, content: ByteArray): Delivery {
        val there = client.stat(path) ?: return Delivery.ABSENT
        return if (!there.folder && there.size == content.size.toLong() && client.md5(path) == FlipperClient.md5(content)) Delivery.SAME else Delivery.DIFFERENT
    }

    /** Writes the script and checks that it arrived whole. */
    fun send(client: FlipperClient, path: String, content: ByteArray, progress: Progress = Progress.NONE) {
        client.makeFolders(path.substringBeforeLast('/'))
        client.write(path, content, progress)
    }

    /** Opens the script with the runner of the Flipper. Nothing else may be open there. */
    fun run(client: FlipperClient, path: String): Launch {
        if (client.stat(path) == null) throw FlipperException(tr("Sul Flipper non c'è $path", "$path is not on the Flipper"), "not_found", RpcProblem.MISSING)
        if (client.appIsRunning()) throw FlipperException(RpcProblem.APP_RUNNING.message, "busy", RpcProblem.APP_RUNNING)
        if (opens(client, RUNNER, path)) return Launch.OPENED
        for (f in RUNNER_FILES) if (client.stat(f) != null && opens(client, f, path)) return Launch.OPENED
        return Launch.BY_HAND
    }

    private fun opens(client: FlipperClient, app: String, path: String): Boolean = try {
        client.startApp(app, path)
        // The answer "done" may arrive before an app that then closes at once.
        Thread.sleep(SETTLE_MILLIS)
        client.appIsRunning()
    } catch (e: FlipperException) {
        if (e.problem == RpcProblem.APP_RUNNING || e.problem == null) throw e
        false
    }

    /**
     * Leaves the app that is open by pressing Back, as the runner does not listen to requests to
     * close. Returns false if it is still open after [presses].
     */
    fun close(client: FlipperClient, presses: Int = 4): Boolean {
        repeat(presses) {
            if (!client.appIsRunning()) return true
            client.press(FlipperKey.BACK)
            Thread.sleep(SETTLE_MILLIS)
        }
        return !client.appIsRunning()
    }

    private const val SETTLE_MILLIS = 400L
}
