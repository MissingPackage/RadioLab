package app.radiolab.core.python

import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** The process where the interpreter runs, already started. */
interface PythonProcess {
    val input: InputStream
    val output: OutputStream

    /** Ends the process at once, whatever it is doing. */
    fun kill()
}

/** Starts the process: on the phone it is an Android service, in the tests a program of the computer. */
fun interface PythonConnector {
    /** Blocks until the channel is open. Throws if the interpreter cannot start. */
    fun open(): PythonProcess
}

enum class PythonPhase {
    /** No process: it starts at the first run. */
    OFF,
    STARTING,
    READY,
    RUNNING,

    /** A stop was requested and the program has not ended yet. */
    STOPPING,
}

class PythonInfo(val version: String, val machine: String, val pid: Int, val pageSize: Int)

/** With [interactive] the current run was started by moving a control. */
data class PythonStatus(val phase: PythonPhase = PythonPhase.OFF, val info: PythonInfo? = null, val run: Int = 0, val interactive: Boolean = false)

enum class RunMode(val key: String) {
    /** The whole file, in a clean namespace. */
    FILE("file"),

    /** Part of a file, on the variables left by the last run. */
    SELECTION("selection"),

    /** A line typed in the console, on the same variables. */
    CONSOLE("console"),

    /** A cell of a notebook, on the variables of that notebook. */
    CELL("cell"),
}

class RunRequest(
    val mode: RunMode,
    val code: String,
    /** Folder of the project: working directory and place of its modules. */
    val project: String,
    val path: String,
    /** Limit in seconds, null for none. Time spent waiting for the user does not count. */
    val timeoutSeconds: Int? = null,
    /** True if the lines of a selection have the same numbers as in the file at [path]. */
    val numbered: Boolean = false,
    /** Identifies the cell: its controls stop working when it runs again. */
    val cell: String? = null,
    /** Number of the execution, which names the cell in the errors. */
    val count: Int = 0,
)

class ErrorFrame(val file: String, val line: Int, val function: String, val source: String, val own: Boolean, val column: Int)

class VariableInfo(val name: String, val type: String, val summary: String)

class PackageInfo(val name: String, val version: String)

enum class RunOutcome {
    DONE,
    FAILED,
    STOPPED,

    /** Stopped by the time limit. */
    TIMED_OUT,

    /** It did not react to Stop, so the whole process was ended: the variables are lost. */
    KILLED,

    /** The process ended by itself, for example because the phone ran out of memory. */
    CRASHED,
}

sealed interface PythonEvent {
    /** [group] is the one of the controls that have been moved, null for an ordinary run. */
    class Started(val run: Int, val group: Int?) : PythonEvent
    class Output(val text: String, val error: Boolean) : PythonEvent

    /** Value of the last line, also as a table or as a LaTeX formula when it is one. */
    class Value(val text: String, val table: TableData?, val latex: String?) : PythonEvent
    class Controls(val group: Int, val controls: List<Control>) : PythonEvent

    /**
     * What follows belongs to the controls of [group] and replaces what they showed before; null
     * closes the part. If not [whole] the function was stopped halfway.
     */
    class Area(val group: Int?, val whole: Boolean) : PythonEvent
    class Failure(val kind: String, val message: String, val frames: List<ErrorFrame>, val text: String, val cause: String?) : PythonEvent
    class InputRequested(val prompt: String) : PythonEvent
    class Plot(val spec: PlotSpec) : PythonEvent
    class Image(val png: ByteArray, val title: String, val aspect: Double) : PythonEvent
    class Variables(val list: List<VariableInfo>) : PythonEvent
    class Packages(val list: List<PackageInfo>) : PythonEvent

    /**
     * [memoryBytes] is what the process occupies, null if unknown.
     * With [processEnded] the variables are lost and the next run starts a new process.
     */
    class Finished(val run: Int, val outcome: RunOutcome, val seconds: Double, val memoryBytes: Long?, val processEnded: Boolean) : PythonEvent

    /** The interpreter could not start: [reason] comes from the system. */
    class StartFailed(val reason: String) : PythonEvent
}

/**
 * One interpreter, started when needed and restarted when it dies.
 *
 * Everything happens on threads of its own: functions return at once, events arrive in order on
 * one thread at a time. A program that ignores Stop for [graceMillis] is ended with its process.
 *
 * Keeping the interpreter in another process protects the app from crashes and endless loops. It
 * is not a security barrier: programs run with the same permissions and files as the app.
 */
class PythonSession(
    private val connector: PythonConnector,
    private val library: AppLibrary = AppFunctions,
    private val graceMillis: Long = 2500,
    /** A computation started by a control goes on for this long after a newer value has arrived. */
    private val patienceMillis: Long = 300,
    /** App and phone, for the experiments that programs save. */
    private val about: Map<String, String> = emptyMap(),
    private val onStatus: (PythonStatus) -> Unit = {},
    private val onEvent: (PythonEvent) -> Unit,
) {
    private class Link(val process: PythonProcess, val frames: Frames)

    private val control = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "python-control").apply { isDaemon = true } }
    private val calls = Executors.newCachedThreadPool { r -> Thread(r, "python-calls").apply { isDaemon = true } }

    /** Calls of the program still to be answered, by their number. */
    private val pending = ConcurrentHashMap<Any, Future<*>>()

    // Everything below is touched only by the control thread.
    private var link: Link? = null
    private var status = PythonStatus()
    private var run = 0
    private var finished = true
    private var timedOut = false
    private var waitingForInput = false
    private var startNanos = 0L
    private var spentMillis = 0L
    private var ticker: ScheduledFuture<*>? = null
    private var killer: ScheduledFuture<*>? = null
    private var settings: Map<String, Any?> = emptyMap()

    private class Move(val group: Int, val project: String, val values: Map<String, Any?>, val timeoutSeconds: Int?)

    /** Latest values of the controls, by group, still to be sent. */
    private val moves = LinkedHashMap<Int, Move>()
    private var moving: Int? = null
    private var superseded = false
    private var waiting: RunRequest? = null

    /** Ignored while a program is running; it waits only for a function called by a control. */
    fun run(request: RunRequest) = control.execute {
        if (finished) launch(request) else if (moving != null) waiting = request
    }

    private fun launch(request: RunRequest) {
        val l = link ?: open() ?: return
        // A program starts from a clean state; cells and console lines go on using what is open.
        if (request.mode == RunMode.FILE) library.release()
        begin(null, request.timeoutSeconds)
        send(
            l,
            mapOf(
                "type" to "run", "run" to run, "mode" to request.mode.key, "code" to request.code, "project" to request.project, "path" to request.path,
                "numbered" to request.numbered, "cell" to request.cell, "count" to request.count,
            ),
        )
    }

    /**
     * Calls again the function of a group of controls. While something else is running only the
     * latest values of each group are kept, and a computation they make useless is stopped.
     */
    fun interact(group: Int, project: String, values: Map<String, Any?>, timeoutSeconds: Int? = null) = control.execute {
        if (link == null) return@execute
        moves[group] = Move(group, project, values, timeoutSeconds)
        if (finished) next()
        else if (moving == group && !superseded) {
            superseded = true
            val number = run
            val left = patienceMillis - (System.nanoTime() - startNanos) / 1_000_000
            // Without the time limit of a real stop: a long library call must not cost the variables.
            control.schedule({ if (!finished && run == number && group in moves) link?.let { send(it, mapOf("type" to "stop", "run" to number)) } }, left.coerceAtLeast(0), TimeUnit.MILLISECONDS)
        }
    }

    private fun next() {
        waiting?.let {
            waiting = null
            return launch(it)
        }
        val l = link ?: return moves.clear()
        val m = moves.values.firstOrNull() ?: return
        moves.remove(m.group)
        begin(m.group, m.timeoutSeconds)
        send(l, mapOf("type" to "run", "run" to run, "mode" to "widget", "group" to m.group, "values" to m.values, "project" to m.project))
    }

    private fun begin(group: Int?, timeoutSeconds: Int?) {
        run++
        finished = false
        timedOut = false
        waitingForInput = false
        moving = group
        superseded = false
        startNanos = System.nanoTime()
        spentMillis = 0
        change(PythonPhase.RUNNING)
        onEvent(PythonEvent.Started(run, group))
        timeoutSeconds?.let { limit ->
            ticker = control.scheduleAtFixedRate({
                if (!waitingForInput && !library.waitingForUser) spentMillis += TICK
                if (spentMillis >= limit * 1000L && status.phase == PythonPhase.RUNNING) {
                    timedOut = true
                    interrupt()
                }
            }, TICK, TICK, TimeUnit.MILLISECONDS)
        }
    }

    fun stop() = control.execute {
        moves.clear()
        waiting = null
        interrupt()
    }

    /** Answers `input()`. */
    fun answer(text: String) = control.execute {
        val l = link ?: return@execute
        waitingForInput = false
        send(l, mapOf("type" to "input", "text" to text))
    }

    /** Forgets the variables, or only those of the [notebook] at that path. A running program is not touched. */
    fun reset(notebook: String? = null) = control.execute { if (finished) link?.let { send(it, mapOf("type" to "reset", "notebook" to notebook)) } }

    /** Ends the process and starts a new one: it also forgets the imported libraries. */
    fun restart() = control.execute {
        close(RunOutcome.KILLED)
        open()
    }

    /** Ends the process: the next run starts a new one. */
    fun shutdown() = control.execute { close(RunOutcome.KILLED) }

    /** Starts the interpreter without running anything. */
    fun start() = control.execute { if (link == null) open() }

    fun requestPackages() = control.execute { (link ?: open())?.let { send(it, mapOf("type" to "packages")) } }

    fun configure(language: String) = control.execute {
        settings = mapOf("language" to language, "phone" to about)
        link?.let { send(it, mapOf("type" to "configure", "settings" to settings)) }
    }

    private fun change(phase: PythonPhase, info: PythonInfo? = status.info) {
        status = PythonStatus(phase, info, run, moving != null && !finished)
        onStatus(status)
    }

    private fun open(): Link? {
        change(PythonPhase.STARTING, null)
        try {
            val process = connector.open()
            val frames = Frames(process.input, process.output)
            val l = Link(process, frames)
            // Loading the interpreter can fail inside native libraries: then the channel closes before the greeting.
            val hello = try {
                frames.receive()
            } catch (e: Exception) {
                process.kill()
                throw e
            }
            if (hello == null || hello.type != "hello") {
                process.kill()
                throw IllegalStateException(hello?.header?.text("message") ?: "the interpreter ended while starting")
            }
            link = l
            val h = hello.header
            Thread({ read(l) }, "python-reader").apply { isDaemon = true }.start()
            send(l, mapOf("type" to "configure", "settings" to settings))
            change(PythonPhase.READY, PythonInfo(h.text("python").orEmpty(), h.text("machine").orEmpty(), h.int("pid") ?: 0, h.int("page_size") ?: 0))
            return l
        } catch (e: Exception) {
            link = null
            change(PythonPhase.OFF, null)
            onEvent(PythonEvent.StartFailed(e.message ?: e.javaClass.simpleName))
            return null
        }
    }

    private fun send(l: Link, header: Map<String, Any?>, blob: ByteArray = Frame.EMPTY) {
        try {
            l.frames.send(header, blob)
        } catch (_: java.io.IOException) {
            // The process has died: the reader thread notices it and reports it.
        }
    }

    private fun interrupt() {
        val l = link ?: return
        if (finished || status.phase == PythonPhase.STOPPING) return
        change(PythonPhase.STOPPING)
        val number = run
        send(l, mapOf("type" to "stop", "run" to number))
        cancelCalls()
        killer = control.schedule({
            if (!finished && run == number) close(RunOutcome.KILLED)
        }, graceMillis, TimeUnit.MILLISECONDS)
    }

    private fun cancelCalls() = pending.values.forEach { it.cancel(true) }

    /** Ends the process. A program that was running is reported with [outcome]. */
    private fun close(outcome: RunOutcome) {
        val l = link ?: return
        link = null
        moves.clear()
        waiting = null
        l.process.kill()
        cancelCalls()
        library.release()
        if (!finished) finish(if (outcome == RunOutcome.KILLED && timedOut) RunOutcome.TIMED_OUT else outcome, (System.nanoTime() - startNanos) / 1e9, null, processEnded = true)
        onEvent(PythonEvent.Variables(emptyList()))
        change(PythonPhase.OFF, null)
    }

    private fun finish(outcome: RunOutcome, seconds: Double, memory: Long?, processEnded: Boolean) {
        finished = true
        waitingForInput = false
        ticker?.cancel(false)
        killer?.cancel(false)
        onEvent(PythonEvent.Finished(run, outcome, seconds, memory, processEnded))
    }

    private fun read(l: Link) {
        while (true) {
            val frame = try {
                l.frames.receive()
            } catch (_: Exception) {
                null
            }
            if (frame == null) {
                control.execute { if (link === l) close(RunOutcome.CRASHED) }
                return
            }
            if (frame.type == "call") {
                val id = frame.header["id"] ?: continue
                val work = FutureTask({ reply(l, id, frame) }, null)
                pending[id] = work
                calls.execute(work)
                continue
            }
            if (frame.type == "cancel") {
                pending[frame.header["id"] ?: continue]?.cancel(true)
                continue
            }
            // Waiting for each event keeps memory bounded: a program that prints without end is slowed down by the pipe.
            control.submit {
                if (link === l) try {
                    handle(frame)
                } catch (e: IllegalArgumentException) {
                    onEvent(PythonEvent.Output("${e.message}\n", error = true))
                }
            }.get()
        }
    }

    private fun reply(l: Link, id: Any, frame: Frame) {
        var reported = 0L
        try {
            val a = library.call(frame.header.text("name").orEmpty(), frame.header.obj("args").orEmpty(), frame.blob) { done, total ->
                val now = System.nanoTime()
                if (done == total || now - reported > PROGRESS_NANOS) {
                    reported = now
                    send(l, mapOf("type" to "progress", "id" to id, "done" to done, "total" to total))
                }
            }
            send(l, mapOf("type" to "reply", "id" to id, "value" to a.value), a.blob)
        } catch (e: Exception) {
            // Writing to the channel with the thread interrupted could close it.
            Thread.interrupted()
            val code = if (e is InterruptedException) "cancelled" else (e as? RefusedException)?.code ?: "failed"
            send(l, mapOf("type" to "reply", "id" to id, "error" to if (e is InterruptedException) "Cancelled" else e.message ?: e.javaClass.simpleName, "code" to code))
        } finally {
            pending.remove(id)
        }
    }

    private fun handle(f: Frame) {
        val h = f.header
        when (f.type) {
            "stdout" -> onEvent(PythonEvent.Output(h.text("text").orEmpty(), error = false))
            "stderr" -> onEvent(PythonEvent.Output(h.text("text").orEmpty(), error = true))
            "value" -> onEvent(PythonEvent.Value(h.text("text").orEmpty(), TableData.read(h.obj("table")), h.text("latex")))
            "controls" -> onEvent(PythonEvent.Controls(h.int("group") ?: 0, h.objects("controls").mapNotNull(Control::read)))
            "area" -> onEvent(PythonEvent.Area(h.int("group"), h["whole"] != false))
            "plot" -> onEvent(PythonEvent.Plot(PlotSpec.read(f.header, f.blob)))
            "image" -> onEvent(PythonEvent.Image(f.blob, h.text("title").orEmpty(), h.number("aspect") ?: 1.0))
            "input" -> {
                waitingForInput = true
                onEvent(PythonEvent.InputRequested(h.text("prompt").orEmpty()))
            }
            "error" -> onEvent(
                PythonEvent.Failure(
                    h.text("kind").orEmpty(), h.text("message").orEmpty(),
                    h.objects("frames").map { ErrorFrame(it.text("file").orEmpty(), it.int("line") ?: 0, it.text("function").orEmpty(), it.text("source").orEmpty(), it.flag("own"), it.int("column") ?: 0) },
                    h.text("text").orEmpty(), h.text("cause"),
                ),
            )
            "variables" -> onEvent(PythonEvent.Variables(h.objects("variables").map { VariableInfo(it.text("name").orEmpty(), it.text("kind").orEmpty(), it.text("summary").orEmpty()) }))
            "packages" -> onEvent(PythonEvent.Packages(h.objects("packages").map { PackageInfo(it.text("name").orEmpty(), it.text("version").orEmpty()) }))
            "finished" -> if (!finished && h.int("run") == run) {
                val outcome = when (h.text("status")) {
                    "ok" -> RunOutcome.DONE
                    "stopped" -> if (timedOut) RunOutcome.TIMED_OUT else RunOutcome.STOPPED
                    else -> RunOutcome.FAILED
                }
                finish(outcome, h.number("seconds") ?: 0.0, (h.obj("memory")?.get("now") as? Number)?.toLong()?.takeIf { it > 0 }, processEnded = false)
                if (waiting == null && moves.isEmpty()) change(PythonPhase.READY) else next()
            }
        }
    }

    private companion object {
        const val TICK = 100L
        const val PROGRESS_NANOS = 100_000_000L
    }
}
