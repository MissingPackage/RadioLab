package app.radiolab.ui.notebook

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.radiolab.core.notebook.CellKind
import app.radiolab.core.notebook.CellOutput
import app.radiolab.core.notebook.Notebook
import app.radiolab.core.notebook.NotebookCell
import app.radiolab.core.notebook.NotebookFile
import app.radiolab.core.notebook.Outputs
import app.radiolab.core.python.PythonEvent
import app.radiolab.core.python.RunOutcome
import app.radiolab.ui.code.CellListener
import app.radiolab.ui.code.CodeServices
import app.radiolab.ui.code.Document
import app.radiolab.ui.code.PythonLab
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class CellPhase { IDLE, QUEUED, RUNNING }

@Stable
class CellState internal constructor(private val notebook: NotebookState, cell: NotebookCell) : CellListener {
    val id = cell.id
    var kind by mutableStateOf(cell.kind)
        internal set
    val document = Document(notebook.project, fileName(cell.kind), cell.source) { notebook.edited() }
    var outputs by mutableStateOf(cell.outputs)
        private set
    var count by mutableStateOf(cell.count)
        internal set
    var seconds by mutableStateOf(cell.seconds)
        internal set
    var phase by mutableStateOf(CellPhase.IDLE)
        internal set
    var collapsed by mutableStateOf(cell.collapsed)
        internal set
    internal var metadata = cell.metadata

    // Shared with the thread of the interpreter.
    private val lock = Any()
    private var collected = Outputs(cell.outputs)
    private val publishing = AtomicBoolean(false)

    val blank: Boolean get() = document.text.isBlank()

    internal fun frozen(results: Boolean) = NotebookCell(id, kind, document.text, if (results) outputs else emptyList(), if (results) count else null, if (results) seconds else null, collapsed, metadata)

    internal fun change(to: CellKind) {
        kind = to
        document.path = fileName(to)
        clear()
    }

    internal fun clear() {
        synchronized(lock) { collected = Outputs() }
        outputs = emptyList()
        count = null
        seconds = null
    }

    /** The results of the previous run stay in sight until the first new one arrives. */
    internal fun begin() {
        synchronized(lock) { collected = Outputs() }
        seconds = null
    }

    override fun show(event: PythonEvent) {
        val shown = synchronized(lock) { collected.add(event) }
        if (shown) refresh()
    }

    override fun note(message: String) = show(PythonEvent.Output(message + "\n", error = true))

    /** At most one refresh every few hundredths of a second, however fast the program prints. */
    private fun refresh() {
        if (!publishing.compareAndSet(false, true)) return
        notebook.lab.scope.launch {
            delay(40)
            publishing.set(false)
            publish()
        }
    }

    internal fun publish() {
        outputs = synchronized(lock) { collected.list() }
    }

    override fun finished(event: PythonEvent.Finished) {
        // Plots are prepared for the file here, so that saving does not slow the screen down.
        for (o in synchronized(lock) { collected.list() }) {
            NotebookFile.prepare(o)
            if (o is CellOutput.Controls) o.outputs.forEach(NotebookFile::prepare)
        }
        notebook.lab.scope.launch { notebook.finished(this@CellState, event) }
    }

    /** A control was moved: its function runs again. [pressed] is the button that was touched, if any. */
    fun move(group: Int, name: String, value: Any?) {
        synchronized(lock) { collected.moved(group, mapOf(name to value)) }
        publish()
        val controls = outputs.firstNotNullOfOrNull { o -> (o as? CellOutput.Controls)?.takeIf { it.group == group } }?.controls ?: return
        notebook.lab.move(group, controls.associate { it.name to if (it.name == name) value else it.value }, notebook.folder, notebook.timeLimit())
    }

    private companion object {
        fun fileName(kind: CellKind) = when (kind) {
            CellKind.CODE -> "cell.py"
            CellKind.MARKDOWN -> "cell.md"
            CellKind.RAW -> "cell.txt"
        }
    }
}

/** An open notebook: its cells, the one in use and the queue of those to run. */
@Stable
class NotebookState private constructor(internal val lab: PythonLab, val project: String, internal val folder: File, private val file: File, private var metadata: Map<String, Any?>) {
    val cells = mutableStateListOf<CellState>()
    private lateinit var document: Document

    var selected by mutableStateOf<String?>(null)
        private set

    /** The selected cell shows its editor. Text cells show their result otherwise. */
    var editing by mutableStateOf(false)
        private set
    private var removed by mutableStateOf<Pair<Int, NotebookCell>?>(null)
    val canRestore: Boolean get() = removed != null
    private val queue = ArrayDeque<CellState>()

    /** Set by the screen: seconds, null for no limit. */
    var timeLimit: () -> Int? = { null }

    val current: CellState? get() = cells.firstOrNull { it.id == selected }
    val running: Boolean get() = cells.any { it.phase != CellPhase.IDLE }

    internal fun edited() = document.edited()

    fun contents(results: Boolean = true) = Notebook(cells.map { it.frozen(results) }, metadata)
    fun write(results: Boolean = true): String = NotebookFile.write(contents(results))

    /** Replaces everything with a notebook read from [text]. */
    fun load(text: String) {
        val n = NotebookFile.read(text)
        stopQueue()
        metadata = n.metadata
        cells.clear()
        cells += n.cells.map { CellState(this, it) }
        if (cells.isEmpty()) cells += CellState(this, NotebookCell(NotebookCell.newId(), CellKind.CODE, ""))
        selected = cells.first().id
        editing = false
        edited()
    }

    // Cells

    fun select(cell: CellState, edit: Boolean = cell.kind == CellKind.CODE) {
        selected = cell.id
        editing = edit
    }

    fun stopEditing() { editing = false }

    /** Set when a new cell should receive what is typed as soon as it is on the screen. */
    internal var wantsKeyboard = false

    /** Adds a cell below the selected one, or at the end. */
    fun add(kind: CellKind, source: String = "", below: CellState? = current) {
        val c = CellState(this, NotebookCell(NotebookCell.newId(), kind, source))
        cells.add(below?.let { cells.indexOf(it) + 1 } ?: cells.size, c)
        select(c, edit = true)
        wantsKeyboard = true
        edited()
    }

    fun delete(cell: CellState) {
        val i = cells.indexOf(cell)
        if (i < 0 || cell.phase == CellPhase.RUNNING) return
        queue.remove(cell)
        removed = i to cell.frozen(results = true)
        cells.removeAt(i)
        if (cells.isEmpty()) cells += CellState(this, NotebookCell(NotebookCell.newId(), CellKind.CODE, ""))
        select(cells[i.coerceAtMost(cells.size - 1)], edit = false)
        edited()
    }

    fun restore() {
        val (i, c) = removed ?: return
        removed = null
        val back = CellState(this, c)
        cells.add(i.coerceAtMost(cells.size), back)
        select(back, edit = false)
        edited()
    }

    fun move(cell: CellState, by: Int) {
        val from = cells.indexOf(cell)
        val to = from + by
        if (from < 0 || to !in cells.indices) return
        cells.add(to, cells.removeAt(from))
        edited()
    }

    fun duplicate(cell: CellState) = add(cell.kind, cell.document.text, cell)

    fun change(cell: CellState, kind: CellKind) {
        if (cell.phase != CellPhase.IDLE) return
        cell.change(kind)
        select(cell, edit = true)
        edited()
    }

    fun collapse(cell: CellState) {
        cell.collapsed = !cell.collapsed
        if (cell.collapsed && selected == cell.id) editing = false
        edited()
    }

    /** Divides the cell at the cursor. */
    fun split(cell: CellState) {
        val h = cell.document.handle ?: return
        val lines = cell.document.text.split('\n')
        val row = h.cursorLine().coerceIn(lines.indices)
        val column = h.cursorColumn().coerceIn(0, lines[row].length)
        val first = (lines.take(row) + lines[row].take(column)).joinToString("\n")
        val second = (listOf(lines[row].drop(column)) + lines.drop(row + 1)).joinToString("\n")
        h.replaceAll(first.trimEnd('\n'))
        add(cell.kind, second.trimStart('\n'), cell)
    }

    fun mergeBelow(cell: CellState) {
        val next = cells.getOrNull(cells.indexOf(cell) + 1) ?: return
        if (next.kind != cell.kind || cell.phase != CellPhase.IDLE || next.phase != CellPhase.IDLE) return
        cell.document.replace(cell.document.text.trimEnd('\n') + (if (cell.kind == CellKind.CODE) "\n" else "\n\n") + next.document.text)
        cells.remove(next)
        edited()
    }

    fun clearResults(cell: CellState? = null) {
        for (c in cells) if (c.phase == CellPhase.IDLE && (cell == null || c === cell)) c.clear()
        edited()
    }

    // Running

    /** Runs the selected cell and selects the next one; a text cell only shows its result. */
    fun runSelected(advance: Boolean = false) {
        val c = current ?: cells.first()
        if (c.kind == CellKind.CODE) run(listOf(c))
        val next = cells.getOrNull(cells.indexOf(c) + 1)
        if ((advance || c.kind != CellKind.CODE) && next != null) select(next, edit = false) else editing = c.kind == CellKind.CODE && editing
    }

    fun runAll() = run(cells.toList())
    fun runFrom(cell: CellState) = run(cells.drop(cells.indexOf(cell).coerceAtLeast(0)))

    /** Forgets the variables, so that the results come only from the cells as they are now. */
    fun restart() {
        lab.resetNotebook(file, cells)
        for (c in cells) c.count = null
    }

    fun restartAndRunAll() {
        restart()
        runAll()
    }

    fun run(wanted: List<CellState>) {
        // Something else is using the interpreter.
        if (lab.busy && !running) return
        for (c in wanted) if (c.kind == CellKind.CODE && c.phase == CellPhase.IDLE && !c.blank) {
            c.phase = CellPhase.QUEUED
            queue += c
        }
        if (cells.none { it.phase == CellPhase.RUNNING }) next()
    }

    private fun next() {
        val c = queue.removeFirstOrNull() ?: return
        c.phase = CellPhase.RUNNING
        c.begin()
        c.metadata = c.metadata + ("execution" to mapOf("started" to Instant.now().toString()))
        c.count = lab.runCell(c, c.id, c.document.text, folder, file, timeLimit())
    }

    private fun stopQueue() {
        for (c in queue) c.phase = CellPhase.IDLE
        queue.clear()
    }

    internal fun finished(cell: CellState, e: PythonEvent.Finished) {
        cell.publish()
        edited()
        // The end of a function called by a control: the cell itself was not running.
        if (cell.phase != CellPhase.RUNNING) return
        cell.phase = CellPhase.IDLE
        cell.seconds = e.seconds
        if (e.outcome == RunOutcome.DONE) next() else stopQueue()
    }

    fun stop() {
        stopQueue()
        lab.stop()
    }

    companion object {
        /** The document of a notebook file. Throws NotebookFormatException if the text is not one. */
        fun open(services: CodeServices, project: String, path: String, text: String): Document {
            val folder = services.workspace.directory(project)
            val d = Document(project, path, "")
            val n = NotebookState(services.python, project, folder, File(folder, path), emptyMap())
            n.document = d
            n.load(text)
            d.notebook = n
            d.markSaved(d.revision)
            return d
        }

        /** A new file with a line of text and an empty cell. */
        fun empty(title: String): String = NotebookFile.write(Notebook(listOf(NotebookCell(NotebookCell.newId(), CellKind.MARKDOWN, "# $title"), NotebookCell(NotebookCell.newId(), CellKind.CODE, ""))))
    }
}
