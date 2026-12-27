package app.radiolab.ui.code

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import app.radiolab.core.Export
import app.radiolab.core.Json
import app.radiolab.core.Tr
import app.radiolab.core.code.Cells
import app.radiolab.core.code.Example
import app.radiolab.core.code.LearningNotebook
import app.radiolab.core.code.Syntax
import app.radiolab.core.code.Workspace
import app.radiolab.core.code.WorkspaceException
import app.radiolab.core.mjs.MjsReport
import app.radiolab.core.mjs.ScriptTemplate
import app.radiolab.core.notebook.NotebookFormatException
import app.radiolab.core.python.RunMode
import app.radiolab.core.tr
import app.radiolab.ui.Preferences
import app.radiolab.ui.notebook.NotebookState
import java.io.InputStream
import java.io.OutputStream

/** True while the on-screen keyboard takes part of the screen. */
val LocalKeyboardVisible = compositionLocalOf { false }

enum class Shortcut { RUN, STOP, SAVE, FIND }

class EditorOptions(
    val fontSize: Int,
    val wrap: Boolean,
    val localModules: () -> List<String>,
    /** As tall as its text, for a cell of a notebook: the page scrolls, not the editor. */
    val fit: Boolean = false,
    /** Program that comes before this text, whose names can be suggested. */
    val before: () -> String = { "" },
    val onShortcut: (Shortcut) -> Unit,
)

/** Commands of the editor on the screen. */
interface EditorHandle {
    fun text(): String

    /** Replaces everything, as one step that can be undone. */
    fun replaceAll(text: String)
    fun insert(text: String)

    /** Puts the selection, or the cursor, between the two parts. */
    fun surround(before: String, after: String)
    fun selection(): String
    fun cursorLine(): Int
    fun cursorColumn(): Int

    /** Top and bottom of the line of the cursor inside the editor, in pixels. */
    fun caret(): Pair<Float, Float>
    fun focus()
    fun goTo(line: Int)
    fun moveCursor(columns: Int)
    fun indent()
    fun unindent()
    fun undo()
    fun redo()

    /** Highlights the matches and moves to the next one; an empty query ends the search. */
    fun find(query: String, matchCase: Boolean)
    fun findNext()
    fun findPrevious()
    fun replaceMatch(with: String)
    fun replaceMatches(with: String)
    fun hideKeyboard()
}

/** The editor itself is an Android view: screens only know this function. */
interface EditorSlot {
    @Composable fun Editor(document: Document, options: EditorOptions, modifier: Modifier)
}

/** Reading and writing files outside the app, through the system picker. */
interface FileTransfer {
    fun pick(onPicked: (name: String, content: InputStream) -> Unit)
    fun save(name: String, mime: String, write: (OutputStream) -> Unit)
    fun say(message: String)
}

class CodeServices(
    val workspace: Workspace,
    val python: PythonLab,
    val transfer: FileTransfer,
    val editor: EditorSlot,
    val decodeImage: (ByteArray) -> ImageBitmap?,
    /** To PNG. */
    val encodeImage: suspend (ImageBitmap) -> ByteArray,
)

/** A file open in the editor. */
@Stable
class Document(val project: String, path: String, text: String, private val onEdited: () -> Unit = {}) {
    var path by mutableStateOf(path)

    /** The cells, if the file is a notebook that could be read. */
    var notebook: NotebookState? = null
    private var held = text
    private var edits by mutableStateOf(0)
    private var saved by mutableStateOf(0)
    var hasSelection by mutableStateOf(false)
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)

    /** Position to go back to when the editor is shown again. */
    var line by mutableStateOf(0)
    var column by mutableStateOf(0)

    /** What the check of a script for the Flipper has found, once it has run. */
    var report by mutableStateOf<MjsReport?>(null)

    /** Whatever the editor wants to keep while the file is not on the screen, such as the undo history. */
    var kept: Any? = null

    var handle by mutableStateOf<EditorHandle?>(null)
        private set

    val name: String get() = path.substringAfterLast('/')
    val syntax: Syntax? get() = Syntax.forFile(path)
    val isPython: Boolean get() = path.endsWith(".py")

    /** A program for the Flipper, not for this phone. */
    val isScript: Boolean get() = path.endsWith(".js")
    val unsaved: Boolean get() = edits != saved
    val revision: Int get() = edits
    val text: String get() = notebook?.write() ?: handle?.text() ?: held

    fun attach(h: EditorHandle) { handle = h }

    fun detach(h: EditorHandle) {
        if (handle !== h) return
        held = h.text()
        handle = null
    }

    fun edited() {
        edits++
        onEdited()
    }

    fun markSaved(revision: Int) { saved = revision }

    /** Takes a text from the disk or from the history. */
    fun replace(text: String) {
        notebook?.let { return it.load(text) }
        val h = handle
        if (h != null) h.replaceAll(text) else {
            held = text
            kept = null
            edited()
        }
    }
}

enum class CodeView(label: Tr) {
    FILES(Tr("File", "Files")), EDITOR(Tr("Editor")), OUTPUT(Tr("Uscita", "Output")), PLOTS(Tr("Grafici", "Plots")),
    VARIABLES(Tr("Variabili", "Variables")), FLIPPER(Tr("Flipper")), GUIDE(Tr("Guida", "Guide"));

    val label: String by label

    companion object {
        /** The cells of a notebook show their own output: the views of the programs would stay empty. */
        private val ofNotebook = listOf(FILES, EDITOR, VARIABLES, GUIDE)

        /** A script runs elsewhere: nothing it does reaches the output of the programs. */
        private val ofScript = listOf(FILES, EDITOR, FLIPPER, GUIDE)
        private val ofProgram = entries - FLIPPER

        fun of(d: Document?): List<CodeView> = when {
            d?.notebook != null -> ofNotebook
            d?.isScript == true -> ofScript
            else -> ofProgram
        }
    }
}

/** A question on top of the screen. */
sealed interface CodeDialog {
    object NewProject : CodeDialog
    class RenameProject(val project: String) : CodeDialog
    class DeleteProject(val project: String) : CodeDialog
    class NewFile(val folder: String) : CodeDialog
    object NewScript : CodeDialog
    class RenameFile(val path: String) : CodeDialog
    class DeleteFile(val path: String, val directory: Boolean) : CodeDialog
    class History(val document: Document) : CodeDialog
    object Settings : CodeDialog
}

@Stable
class CodeState {
    var project by mutableStateOf<String?>(null)
        private set
    val tabs = mutableStateListOf<Document>()
    var active by mutableStateOf<Document?>(null)

    /** View in use when only one fits, and the one next to the editor when there is room for two. */
    var view by mutableStateOf(CodeView.EDITOR)
    var side by mutableStateOf(CodeView.OUTPUT)
    var explorer by mutableStateOf(false)
    var split by mutableStateOf(0.55f)
    var dialog by mutableStateOf<CodeDialog?>(null)
    var searching by mutableStateOf(false)
    var enlarged by mutableStateOf<RunOutput?>(null)

    /** Changes when files are added or removed, so that the lists are read again. */
    var filesVersion by mutableStateOf(0)
    var consoleLine by mutableStateOf("")
    var guideModule by mutableStateOf<String?>(null)
    var scriptModule by mutableStateOf<String?>(null)
    var scriptView by mutableStateOf(ScriptView.SCRIPT)
    var guideQuery by mutableStateOf("")

    var fontSize by mutableStateOf(14)
    var wrap by mutableStateOf(false)

    /** Seconds, 0 for no limit. */
    var timeLimit by mutableStateOf(0)
    private var restored = false

    /** The list of the learning notebooks takes the place of that of the projects. */
    var learning by mutableStateOf(false)
    internal val learningPosition = LazyGridState()

    val canGoBack: Boolean get() = enlarged != null || project != null || learning

    fun back(services: CodeServices, preferences: Preferences) {
        when {
            enlarged != null -> enlarged = null
            project == null -> learning = false
            searching -> endSearch()
            view != CodeView.EDITOR && project != null && active != null -> view = CodeView.EDITOR
            else -> closeProject(services, preferences)
        }
    }

    fun endSearch() {
        active?.handle?.find("", false)
        searching = false
    }

    // Projects

    /** Runs an operation on the files and shows what went wrong, if anything. */
    inline fun <T> attempt(services: CodeServices, block: () -> T): T? = try {
        block()
    } catch (e: WorkspaceException) {
        services.transfer.say(e.problem.message)
        null
    }

    fun create(services: CodeServices, preferences: Preferences, name: String, example: Example): Boolean {
        val made = attempt(services) { services.workspace.create(name, example.files(name.trim())) } ?: return false
        open(services, preferences, made)
        return true
    }

    /** Opens the user's copy of a learning notebook, or makes it. */
    fun openLearning(services: CodeServices, preferences: Preferences, notebook: LearningNotebook) {
        val name = notebook.project
        if (services.workspace.projects().none { it.name == name }) attempt(services) { services.workspace.create(name, notebook.files()) } ?: return
        open(services, preferences, name)
    }

    fun open(services: CodeServices, preferences: Preferences, name: String) {
        closeProject(services, preferences)
        project = name
        filesVersion++
        val files = attempt(services) { services.workspace.files(name) }.orEmpty().filter { !it.directory }
        (files.firstOrNull { it.path == "main.py" } ?: files.firstOrNull { it.path == Example.NOTEBOOK_FILE } ?: files.firstOrNull { it.extension == "py" } ?: files.firstOrNull { it.extension == "js" })?.let { openFile(services, it.path) }
        view = if (active == null) CodeView.FILES else CodeView.EDITOR
        remember(preferences)
    }

    fun closeProject(services: CodeServices, preferences: Preferences) {
        saveAll(services)
        for (d in tabs) d.handle?.hideKeyboard()
        tabs.clear()
        active = null
        project = null
        searching = false
        remember(preferences)
    }

    // Files

    fun openFile(services: CodeServices, path: String, line: Int? = null) {
        val p = project ?: return
        val d = tabs.firstOrNull { it.path == path } ?: attempt(services) { document(services, p, path) }?.also { tabs += it } ?: return
        if (line != null) {
            d.line = (line - 1).coerceAtLeast(0)
            d.column = 0
            d.handle?.goTo(d.line)
        }
        if (active !== d) endSearch()
        active = d
        view = CodeView.EDITOR
    }

    /** Creates a notebook with a free name and opens it. */
    fun newNotebook(services: CodeServices) {
        val p = project ?: return
        val base = tr("appunti", "notes")
        val path = generateSequence(1) { it + 1 }.map { if (it == 1) "$base.ipynb" else "$base-$it.ipynb" }.first { !services.workspace.file(p, it).exists() }
        attempt(services) { services.workspace.createFile(p, path, NotebookState.empty(p).toByteArray()) } ?: return
        filesVersion++
        openFile(services, path)
    }

    /** Adds a script that starts from [template] and opens it. */
    fun newScript(services: CodeServices, name: String, template: ScriptTemplate): Boolean {
        val p = project ?: return false
        val path = attempt(services) { services.workspace.createFile(p, if (name.endsWith(".js")) name else "$name.js", template.program.toByteArray()) } ?: return false
        filesVersion++
        openFile(services, path)
        return true
    }

    private fun document(services: CodeServices, project: String, path: String): Document {
        val text = services.workspace.readText(project, path)
        if (!path.endsWith(".ipynb")) return Document(project, path, text)
        return try {
            NotebookState.open(services, project, path, text)
        } catch (e: NotebookFormatException) {
            services.transfer.say(tr("Non è un notebook leggibile (${e.message}): si apre come testo.", "This notebook cannot be read (${e.message}): it opens as text."))
            Document(project, path, text)
        }
    }

    fun close(services: CodeServices, d: Document) {
        save(services, d, snapshot = true)
        val i = tabs.indexOf(d)
        tabs.remove(d)
        if (active === d) active = tabs.getOrNull(i.coerceAtMost(tabs.size - 1))
    }

    /** Files deleted or renamed elsewhere must not come back when their tab is saved. */
    fun forget(path: String) {
        val gone = tabs.filter { it.path == path || it.path.startsWith("$path/") }
        tabs.removeAll(gone)
        if (active in gone) active = tabs.lastOrNull()
    }

    fun renamed(from: String, to: String) {
        for (d in tabs) if (d.path == from || d.path.startsWith("$from/")) d.path = to + d.path.removePrefix(from)
    }

    /** With [snapshot] the text also enters the history of the file. */
    fun save(services: CodeServices, d: Document, snapshot: Boolean): Boolean = attempt(services) {
        val revision = d.revision
        val text = d.text
        if (d.unsaved) services.workspace.writeText(d.project, d.path, text)
        d.markSaved(revision)
        // The history of a notebook keeps the cells without their results, which can be large.
        if (snapshot) services.workspace.snapshot(d.project, d.path, d.notebook?.write(results = false) ?: text)
    } != null

    fun saveAll(services: CodeServices) { for (d in tabs) if (d.unsaved) save(services, d, snapshot = false) }

    /** A program may have rewritten files that are open: those without changes of their own are read again. */
    fun reload(services: CodeServices) {
        filesVersion++
        for (d in tabs) if (!d.unsaved && d.notebook == null) try {
            val text = services.workspace.readText(d.project, d.path)
            if (text != d.text) {
                d.replace(text)
                d.markSaved(d.revision)
            }
        } catch (_: WorkspaceException) {
            // Deleted by the program: the tab keeps the text until it is closed.
        }
    }

    // Running

    enum class Part { FILE, SELECTION, CELL }

    /** The file that Run executes: the open one if it is a program, otherwise main.py. */
    fun target(services: CodeServices): String? = active?.takeIf { it.isPython || it.notebook != null }?.path ?: project?.let { p -> "main.py".takeIf { services.workspace.file(p, it).isFile } }

    fun run(services: CodeServices, part: Part = Part.FILE) {
        val p = project ?: return
        for (d in tabs) save(services, d, snapshot = d.unsaved || d === active)
        active?.notebook?.let { return it.runSelected() }
        // Uploading and starting on the Flipper are separate actions, each with its button.
        if (active?.isScript == true) {
            view = CodeView.FLIPPER
            side = CodeView.FLIPPER
            scriptView = ScriptView.SCRIPT
            return
        }
        val path = target(services) ?: return services.transfer.say(tr("Apri un file .py da eseguire", "Open a .py file to run"))
        val open = tabs.firstOrNull { it.path == path }
        val code = when (part) {
            Part.FILE -> open?.text ?: attempt(services) { services.workspace.readText(p, path) } ?: return
            Part.SELECTION -> open?.handle?.selection()?.trimIndent()?.takeIf { it.isNotBlank() } ?: return
            Part.CELL -> open?.let { Cells.around(it.text, it.handle?.cursorLine() ?: it.line) } ?: return
        }
        services.python.run(if (part == Part.FILE) RunMode.FILE else RunMode.SELECTION, code, services.workspace.directory(p), path, timeLimit.takeIf { it > 0 }, numbered = part == Part.CELL)
        view = CodeView.OUTPUT
    }

    fun runLine(services: CodeServices) {
        val p = project ?: return
        val line = consoleLine
        if (services.python.prompt.value != null) {
            consoleLine = ""
            services.python.answer(line)
            return
        }
        if (line.isBlank() || services.python.busy) return
        consoleLine = ""
        services.python.run(RunMode.CONSOLE, line, services.workspace.directory(p), "console", timeLimit.takeIf { it > 0 })
    }

    // Between one start of the app and the next

    fun remember(preferences: Preferences) {
        if (!restored && project == null) return
        for (d in tabs) d.handle?.let { d.line = it.cursorLine() }
        preferences.set(
            SESSION,
            Export.json(mapOf("project" to project, "tabs" to tabs.map { mapOf("path" to it.path, "line" to it.line) }, "active" to active?.path, "explorer" to explorer, "split" to split.toDouble())),
        )
    }

    fun restore(services: CodeServices, preferences: Preferences) {
        if (restored) return
        restored = true
        fontSize = preferences.get(FONT)?.toIntOrNull()?.coerceIn(FONT_SIZES) ?: fontSize
        wrap = preferences.get(WRAP) == "true"
        timeLimit = preferences.get(TIME_LIMIT)?.toIntOrNull() ?: 0
        if (project != null || learning) return // Another section of the app has already chosen what to show.
        val s = try {
            Json.parseObject(preferences.get(SESSION) ?: return)
        } catch (_: IllegalArgumentException) {
            return
        }
        explorer = s["explorer"] as? Boolean ?: false
        split = (s["split"] as? Number)?.toFloat()?.coerceIn(MIN_SPLIT, MAX_SPLIT) ?: split
        val p = (s["project"] as? String)?.takeIf(services.workspace::exists) ?: return
        project = p
        for (t in (s["tabs"] as? List<*>).orEmpty()) {
            val path = (t as? Map<*, *>)?.get("path") as? String ?: continue
            try {
                tabs += document(services, p, path).also { it.line = (t["line"] as? Number)?.toInt() ?: 0 }
            } catch (_: WorkspaceException) {
                // The file no longer exists: its tab is not reopened.
            }
        }
        active = tabs.firstOrNull { it.path == s["active"] } ?: tabs.firstOrNull()
        view = if (active == null) CodeView.FILES else CodeView.EDITOR
    }

    companion object {
        private const val SESSION = "code.session"
        const val FONT = "code.font"
        const val WRAP = "code.wrap"
        const val TIME_LIMIT = "code.limit"
        val FONT_SIZES = 9..28
        const val MIN_SPLIT = 0.25f
        const val MAX_SPLIT = 0.8f
    }
}
