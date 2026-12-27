package app.radiolab.ui.code

import app.radiolab.core.I18n
import app.radiolab.core.code.ConsoleKind
import app.radiolab.core.code.ConsoleLine
import app.radiolab.core.code.ConsoleText
import app.radiolab.core.python.AppLibrary
import app.radiolab.core.python.PackageInfo
import app.radiolab.core.python.PlotSpec
import app.radiolab.core.python.PythonConnector
import app.radiolab.core.python.PythonEvent
import app.radiolab.core.python.PythonPhase
import app.radiolab.core.python.PythonSession
import app.radiolab.core.python.PythonStatus
import app.radiolab.core.python.RunMode
import app.radiolab.core.python.RunOutcome
import app.radiolab.core.python.RunRequest
import app.radiolab.core.python.VariableInfo
import app.radiolab.core.tr
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** A plot, or a picture made by Matplotlib, shown by a program. */
class RunOutput(val number: Long, val title: String, val plot: PlotSpec?, val png: ByteArray?, val aspect: Double)

class ConsoleView(val lines: List<ConsoleLine>, val dropped: Long)

class RunSummary(val title: String, val outcome: RunOutcome, val seconds: Double, val memoryBytes: Long?)

/** Receives what a cell of a notebook shows. Called on a thread of the interpreter. */
interface CellListener {
    fun show(event: PythonEvent)
    fun finished(event: PythonEvent.Finished)

    /** Something to say that does not come from the program. */
    fun note(message: String)
}

/**
 * What the interpreter is doing, for the screens. It lives as long as the app, so a program goes
 * on when the user looks at another section or unfolds the phone.
 */
class PythonLab(
    connector: PythonConnector,
    library: AppLibrary,
    internal val scope: CoroutineScope,
    /** App and phone, for the experiments that are saved. */
    internal val about: Map<String, String> = emptyMap(),
) {
    private val text = ConsoleText()
    private val publishing = AtomicBoolean(false)
    private var outputs0 = emptyList<RunOutput>()
    private var nextOutput = 0L
    private var project: File? = null
    private var title = ""

    val status = MutableStateFlow(PythonStatus())
    val console = MutableStateFlow(ConsoleView(emptyList(), 0))
    val outputs = MutableStateFlow(emptyList<RunOutput>())
    val variables = MutableStateFlow(emptyList<VariableInfo>())
    val packages = MutableStateFlow<List<PackageInfo>?>(null)

    /** Text of the question when the program waits in `input()`. */
    val prompt = MutableStateFlow<String?>(null)
    val last = MutableStateFlow<RunSummary?>(null)

    /** Name of what is running or ran last. */
    val current = MutableStateFlow("")

    // The cell that is running, null for a program or a line of the console, and the one about to start.
    private var cell: CellListener? = null
    private var nextCell: CellListener? = null
    private val groups = ConcurrentHashMap<Int, CellListener>()

    /** Groups of controls that still have their function in memory. */
    val live = MutableStateFlow(emptySet<Int>())

    /** Executions of each notebook since its variables were created. */
    private val counts = ConcurrentHashMap<String, Int>()
    @Volatile private var latest = PythonStatus()

    private val session = PythonSession(connector, library, about = about, onStatus = ::publish, onEvent = ::handle)

    private fun publish(s: PythonStatus) {
        latest = s
        if (s.phase == PythonPhase.OFF) forget { true }
        // Most answers to a control take a few milliseconds: buttons must not blink at each of them.
        if (s.interactive && s.phase == PythonPhase.RUNNING) scope.launch {
            delay(400)
            if (latest === s) status.value = s
        } else status.value = s
    }

    private fun forget(which: (CellListener) -> Boolean) {
        groups.values.removeAll { which(it) }
        live.value = groups.keys.toSet()
        if (latest.phase == PythonPhase.OFF) counts.clear()
    }

    /** Runs a cell on the variables of the notebook at [path]. Returns the number of the execution. */
    fun runCell(listener: CellListener, id: String, code: String, folder: File, path: File, timeoutSeconds: Int?): Int {
        forget { it === listener }
        val count = counts.merge(path.path, 1, Int::plus)!!
        synchronized(text) {
            nextCell = listener
            project = folder
            title = path.name
            current.value = title
        }
        session.configure(I18n.language.code)
        session.run(RunRequest(RunMode.CELL, code, folder.absolutePath, path.absolutePath, timeoutSeconds, cell = id, count = count))
        return count
    }

    fun move(group: Int, values: Map<String, Any?>, folder: File, timeoutSeconds: Int?) = session.interact(group, folder.absolutePath, values, timeoutSeconds)

    /** Forgets the variables of a notebook. */
    fun resetNotebook(path: File, cells: List<CellListener>) {
        counts.remove(path.path)
        forget { it in cells }
        session.reset(path.absolutePath)
    }

    val busy: Boolean get() = status.value.phase.let { it == PythonPhase.RUNNING || it == PythonPhase.STOPPING || it == PythonPhase.STARTING }

    /** [folder] is the project, [path] the file inside it. See [RunRequest] for the rest. */
    fun run(mode: RunMode, code: String, folder: File, path: String, timeoutSeconds: Int?, numbered: Boolean = false) {
        if (busy) return
        synchronized(text) {
            nextCell = null
            project = folder
            title = if (mode == RunMode.CONSOLE) "console" else path
            current.value = title
            when (mode) {
                RunMode.CELL -> Unit
                RunMode.FILE -> {
                    show(emptyList())
                    text.line(ConsoleKind.COMMAND, "▶ $path")
                }
                RunMode.SELECTION -> text.line(ConsoleKind.COMMAND, tr("▶ parte di $path", "▶ part of $path"))
                RunMode.CONSOLE -> code.trimEnd().split('\n').forEachIndexed { i, l -> text.line(ConsoleKind.COMMAND, (if (i == 0) ">>> " else "... ") + l) }
            }
        }
        publish()
        session.configure(I18n.language.code)
        session.run(RunRequest(mode, code, folder.absolutePath, File(folder, path).absolutePath, timeoutSeconds, numbered))
    }

    fun stop() = session.stop()

    fun answer(line: String) {
        prompt.value = null
        val c = cell
        if (c != null) c.show(PythonEvent.Output("$line\n", false)) else synchronized(text) { text.write(ConsoleKind.INPUT, "$line\n") }
        publish()
        session.answer(line)
    }

    fun clearConsole() {
        synchronized(text) { text.clear() }
        publish()
    }

    fun clearOutputs() = synchronized(text) { show(emptyList()) }

    fun resetVariables() = session.reset()

    /** Ends the process, as Android may do when it needs the memory. The next run starts a new one. */
    fun shutdown() = session.shutdown()

    fun restart() {
        note(tr("Python riparte da zero: variabili e librerie caricate vengono dimenticate.", "Python starts afresh: variables and loaded libraries are forgotten."))
        session.restart()
    }

    fun loadPackages() = session.requestPackages()

    private fun note(message: String, kind: ConsoleKind = ConsoleKind.NOTE) {
        synchronized(text) { text.line(kind, message) }
        publish()
    }

    private fun show(list: List<RunOutput>) {
        outputs0 = list
        outputs.value = list
    }

    /** At most one refresh of the screen every few hundredths of a second, however fast the program prints. */
    private fun publish() {
        if (!publishing.compareAndSet(false, true)) return
        scope.launch {
            delay(40)
            publishing.set(false)
            synchronized(text) { console.value = ConsoleView(text.lines(), text.dropped) }
        }
    }

    private fun handle(event: PythonEvent) {
        if (event is PythonEvent.Started) {
            prompt.value = null
            cell = if (event.group != null) groups[event.group] else synchronized(text) { nextCell }
        }
        val c = if (event is PythonEvent.StartFailed) synchronized(text) { nextCell } else cell
        if (c != null) return handle(event, c)
        when (event) {
            is PythonEvent.Started -> Unit
            // Only cells have them.
            is PythonEvent.Controls, is PythonEvent.Area -> Unit
            is PythonEvent.Output -> synchronized(text) { text.write(if (event.error) ConsoleKind.ERROR else ConsoleKind.OUTPUT, event.text) }
            is PythonEvent.Value -> synchronized(text) { text.line(ConsoleKind.VALUE, event.text) }
            is PythonEvent.Failure -> failure(event)
            is PythonEvent.InputRequested -> {
                if (event.prompt.isNotEmpty()) synchronized(text) { text.write(ConsoleKind.OUTPUT, event.prompt) }
                prompt.value = event.prompt
            }
            is PythonEvent.Plot -> add(RunOutput(0, event.spec.title, event.spec, null, 1.0))
            is PythonEvent.Image -> add(RunOutput(0, event.title, null, event.png, event.aspect))
            is PythonEvent.Variables -> variables.value = event.list
            is PythonEvent.Packages -> packages.value = event.list
            is PythonEvent.Finished -> finished(event)
            is PythonEvent.StartFailed -> synchronized(text) { text.line(ConsoleKind.ERROR, tr("Python non è partito: ", "Python did not start: ") + event.reason) }
        }
        publish()
    }

    private fun handle(event: PythonEvent, c: CellListener) {
        when (event) {
            is PythonEvent.Started -> Unit
            is PythonEvent.Variables -> variables.value = event.list
            is PythonEvent.Packages -> packages.value = event.list
            is PythonEvent.InputRequested -> {
                if (event.prompt.isNotEmpty()) c.show(PythonEvent.Output(event.prompt, false))
                prompt.value = event.prompt
            }
            is PythonEvent.Controls -> {
                groups[event.group] = c
                live.value = groups.keys.toSet()
                c.show(event)
            }
            is PythonEvent.StartFailed -> {
                c.note(tr("Python non è partito: ", "Python did not start: ") + event.reason)
                c.finished(PythonEvent.Finished(0, RunOutcome.CRASHED, 0.0, null, processEnded = true))
            }
            is PythonEvent.Finished -> {
                prompt.value = null
                last.value = RunSummary(title, event.outcome, event.seconds, event.memoryBytes)
                if (event.processEnded || event.outcome == RunOutcome.TIMED_OUT) c.note(outcome(event))
                c.finished(event)
                cell = null
            }
            else -> c.show(event)
        }
    }

    private fun add(output: RunOutput) = synchronized(text) {
        val same = outputs0.indexOfFirst { it.plot != null && it.plot.figure == output.plot?.figure }
        // Showing a figure again updates it in place: this is how a program animates a plot.
        val numbered = RunOutput(if (same >= 0) outputs0[same].number else nextOutput++, output.title, output.plot, output.png, output.aspect)
        show(if (same >= 0) outputs0.toMutableList().also { it[same] = numbered } else (outputs0 + numbered).takeLast(MAX_OUTPUTS))
    }

    private fun failure(e: PythonEvent.Failure) = synchronized(text) {
        val root = project?.absolutePath.orEmpty() + File.separator
        e.cause?.let { text.line(ConsoleKind.ERROR, tr("Causato da ", "Caused by ") + it) }
        for (f in e.frames) {
            val inside = f.file.startsWith(root)
            // Paths of the libraries are long and say little: the last two parts are enough.
            val name = if (inside) f.file.removePrefix(root) else f.file.split('/').takeLast(2).joinToString("/")
            val where = name + tr(", riga ", ", line ") + f.line + if (f.function.isEmpty() || f.function == "<module>") "" else tr(", in ", ", in ") + f.function
            text.line(ConsoleKind.ERROR, where, if (inside) name else null, f.line)
            if (f.source.isNotEmpty()) text.line(ConsoleKind.ERROR, "    " + f.source)
        }
        text.line(ConsoleKind.ERROR, if (e.message.isEmpty()) e.kind else "${e.kind}: ${e.message}")
    }

    private fun finished(e: PythonEvent.Finished) {
        prompt.value = null
        last.value = RunSummary(title, e.outcome, e.seconds, e.memoryBytes)
        val good = e.outcome == RunOutcome.DONE || e.outcome == RunOutcome.STOPPED || e.outcome == RunOutcome.FAILED
        synchronized(text) { text.line(if (good) ConsoleKind.NOTE else ConsoleKind.ERROR, outcome(e)) }
    }

    private fun outcome(e: PythonEvent.Finished): String {
        val time = String.format(I18n.locale, if (e.seconds < 10) "%.2f s" else "%.1f s", e.seconds)
        val lost = if (e.processEnded) tr(" Il processo Python è stato chiuso: le variabili sono perse, il prossimo avvio ricomincia da zero.", " The Python process was ended: the variables are lost and the next run starts afresh.") else ""
        return when (e.outcome) {
            RunOutcome.DONE -> tr("Finito in $time", "Finished in $time")
            RunOutcome.FAILED -> tr("Terminato con un errore dopo $time", "Ended with an error after $time")
            RunOutcome.STOPPED -> tr("Fermato dopo $time", "Stopped after $time")
            RunOutcome.TIMED_OUT -> tr("Limite di tempo raggiunto dopo $time.", "Time limit reached after $time.") + lost
            RunOutcome.KILLED -> tr("Fermato dopo $time.", "Stopped after $time.") + lost
            RunOutcome.CRASHED -> tr("Python si è interrotto da solo dopo $time, per esempio perché la memoria non bastava.", "Python ended by itself after $time, for example because memory ran out.") + lost
        }
    }

    private companion object {
        const val MAX_OUTPUTS = 60
    }
}
