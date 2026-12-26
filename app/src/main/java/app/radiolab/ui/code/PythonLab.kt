package app.radiolab.ui.code

import app.radiolab.core.I18n
import app.radiolab.core.code.ConsoleKind
import app.radiolab.core.code.ConsoleLine
import app.radiolab.core.code.ConsoleText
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

/**
 * What the interpreter is doing, for the screens. It lives as long as the app, so a program goes
 * on when the user looks at another section or unfolds the phone.
 */
class PythonLab(connector: PythonConnector, private val scope: CoroutineScope) {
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

    private val session = PythonSession(connector, onStatus = { status.value = it }, onEvent = ::handle)

    val busy: Boolean get() = status.value.phase.let { it == PythonPhase.RUNNING || it == PythonPhase.STOPPING || it == PythonPhase.STARTING }

    /** [folder] is the project, [path] the file inside it. See [RunRequest] for the rest. */
    fun run(mode: RunMode, code: String, folder: File, path: String, timeoutSeconds: Int?, numbered: Boolean = false) {
        if (busy) return
        synchronized(text) {
            project = folder
            title = if (mode == RunMode.CONSOLE) tr("console", "console") else path
            current.value = title
            when (mode) {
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
        synchronized(text) { text.write(ConsoleKind.INPUT, "$line\n") }
        publish()
        session.answer(line)
    }

    fun clearConsole() {
        synchronized(text) { text.clear() }
        publish()
    }

    fun clearOutputs() = synchronized(text) { show(emptyList()) }

    fun resetVariables() = session.reset()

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
        when (event) {
            is PythonEvent.Started -> prompt.value = null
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
        val time = String.format(I18n.locale, if (e.seconds < 10) "%.2f s" else "%.1f s", e.seconds)
        val lost = if (e.processEnded) tr(" Il processo Python è stato chiuso: le variabili sono perse, il prossimo avvio ricomincia da zero.", " The Python process was ended: the variables are lost and the next run starts afresh.") else ""
        val message = when (e.outcome) {
            RunOutcome.DONE -> tr("Finito in $time", "Finished in $time")
            RunOutcome.FAILED -> tr("Terminato con un errore dopo $time", "Ended with an error after $time")
            RunOutcome.STOPPED -> tr("Fermato dopo $time", "Stopped after $time")
            RunOutcome.TIMED_OUT -> tr("Limite di tempo raggiunto dopo $time.", "Time limit reached after $time.") + lost
            RunOutcome.KILLED -> tr("Fermato dopo $time.", "Stopped after $time.") + lost
            RunOutcome.CRASHED -> tr("Python si è interrotto da solo dopo $time, per esempio perché la memoria non bastava.", "Python ended by itself after $time, for example because memory ran out.") + lost
        }
        val good = e.outcome == RunOutcome.DONE || e.outcome == RunOutcome.STOPPED || e.outcome == RunOutcome.FAILED
        synchronized(text) { text.line(if (good) ConsoleKind.NOTE else ConsoleKind.ERROR, message) }
    }

    private companion object {
        const val MAX_OUTPUTS = 60
    }
}
