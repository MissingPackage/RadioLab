package app.radiolab.core.python

import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.code.Example
import app.radiolab.core.code.Workspace
import app.radiolab.core.python.PythonEvent.Failure
import app.radiolab.core.python.PythonEvent.Finished
import app.radiolab.core.python.PythonEvent.InputRequested
import app.radiolab.core.python.PythonEvent.Output
import app.radiolab.core.python.PythonEvent.Plot
import app.radiolab.core.python.PythonEvent.StartFailed
import app.radiolab.core.python.PythonEvent.Value
import app.radiolab.core.python.PythonEvent.Variables
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The client against the real interpreter host, run by the computer's Python.
 * Set RADIOLAB_PYTHON to an interpreter with NumPy and SciPy; without it these tests are skipped.
 */
class PythonSessionTest {
    @get:Rule val folder = TemporaryFolder()

    private val python: String? = System.getenv("RADIOLAB_PYTHON")
    private val source = File(System.getenv("RADIOLAB_PYTHON_SOURCE") ?: "../python/src").absolutePath
    private val events = LinkedBlockingQueue<PythonEvent>()
    private lateinit var session: PythonSession
    private var processes = 0

    @Before fun start() {
        assumeTrue(python != null)
        session = PythonSession(connector(python!!), graceMillis = 700) { events += it }
    }

    @After fun end() { if (python != null) session.shutdown() }

    private fun connector(program: String) = PythonConnector {
        val p = ProcessBuilder(program, "-m", "radiolab_host").redirectError(ProcessBuilder.Redirect.INHERIT).apply { environment()["PYTHONPATH"] = source }.start()
        processes++
        object : PythonProcess {
            override val input = p.inputStream
            override val output = p.outputStream
            override fun kill() { p.destroyForcibly() }
        }
    }

    private fun begin(code: String, mode: RunMode = RunMode.FILE, timeout: Int? = null) =
        session.run(RunRequest(mode, code, folder.root.path, folder.root.path + "/main.py", timeout))

    private inline fun <reified T : PythonEvent> until(): List<PythonEvent> {
        val seen = ArrayList<PythonEvent>()
        while (true) {
            val e = events.poll(30, TimeUnit.SECONDS) ?: error("No ${T::class.simpleName} after ${seen.map { it::class.simpleName }}")
            seen += e
            if (e is T) return seen
        }
    }

    private fun run(code: String, mode: RunMode = RunMode.FILE, timeout: Int? = null): List<PythonEvent> {
        begin(code, mode, timeout)
        return until<Finished>()
    }

    private val List<PythonEvent>.outcome get() = (last() as Finished).outcome
    private val List<PythonEvent>.output get() = filterIsInstance<Output>().joinToString("") { it.text }

    @Test fun runsAndShowsAPlot() {
        val r = run("import numpy as np\nfrom radiolab import plot\nx = np.arange(5.0)\nprint('hi')\nplot.line(x, x ** 2, title='Square', xlabel='Time (s)')\n")
        assertEquals(RunOutcome.DONE, r.outcome)
        assertEquals("hi\n", r.output)
        val p = r.filterIsInstance<Plot>().single().spec
        assertEquals("Square", p.title)
        assertEquals("s", p.x.unit)
        assertEquals(16.0, p.series.single().y[4], 0.0)
        assertEquals(listOf("x"), r.filterIsInstance<Variables>().last().list.map { it.name })
        assertEquals("42", run("int(x[4]) + 38", RunMode.CONSOLE).filterIsInstance<Value>().single().text)
        assertEquals(1, processes)
    }

    @Test fun errorsHaveALine() {
        val r = run("a = 1\nb = a / 0\n")
        assertEquals(RunOutcome.FAILED, r.outcome)
        val e = r.filterIsInstance<Failure>().single()
        assertEquals("ZeroDivisionError", e.kind)
        assertEquals(2, e.frames.last().line)
        assertTrue(e.frames.last().own)
    }

    @Test fun stopEndsALoopAndKeepsTheProcess() {
        begin("print('go')\nwhile True: pass\n")
        until<Output>()
        session.stop()
        assertEquals(RunOutcome.STOPPED, until<Finished>().outcome)
        assertEquals(RunOutcome.DONE, run("pass").outcome)
        assertEquals(1, processes)
    }

    @Test fun aProgramThatIgnoresStopIsEndedWithItsProcess() {
        begin("print('go')\nwhile True:\n    try:\n        while True: pass\n    except KeyboardInterrupt: pass\n")
        until<Output>()
        session.stop()
        val f = until<Finished>().last() as Finished
        assertEquals(RunOutcome.KILLED, f.outcome)
        assertTrue(f.processEnded)
        assertEquals("1\n", run("print(1)").output)
        assertEquals(2, processes)
    }

    @Test fun anEndlessPrintCanBeStopped() {
        begin("while True: print('x' * 1000)\n")
        until<Output>()
        session.stop()
        assertTrue(until<Finished>().outcome in setOf(RunOutcome.STOPPED, RunOutcome.KILLED))
    }

    @Test fun theTimeLimitDoesNotCountTheUser() {
        assertEquals(RunOutcome.TIMED_OUT, run("while True: pass", timeout = 1).outcome)
        begin("print(input('? '))", timeout = 1)
        until<InputRequested>()
        Thread.sleep(1500)
        session.answer("late")
        val r = until<Finished>()
        assertEquals(RunOutcome.DONE, r.outcome)
        assertEquals("late\n", r.output)
    }

    @Test fun aCrashIsReportedAndRecovered() {
        val r = run("import os\nos._exit(7)")
        assertEquals(RunOutcome.CRASHED, r.outcome)
        assertEquals(RunOutcome.DONE, run("pass").outcome)
    }

    @Test fun appFunctionsAnswerWhileAProgramRuns() {
        val r = run(
            """
            from radiolab import protocols, subghz
            p = protocols.parse_service_data("FCD2", "4001620CBC0E431800020C08023606")
            print(p.values("Temperature"))
            r = subghz.synthesize("weather", {"Temperature": 12.5}, seed=3)
            print([m.values["Temperature"] for m in subghz.decode(r, "weather") if m.valid][0])
            try:
                subghz.synthesize("nothing")
            except RuntimeError as e:
                print(e.code)
            """.trimIndent(),
        )
        assertEquals("[20.6, 15.9]\n12.5\nbad_argument\n", r.output.replace("12.500000000000000", "12.5"))
    }

    @Test fun everyExampleRunsInBothLanguages() {
        val workspace = Workspace(folder.root)
        for (language in Language.entries) for (example in Example.entries) {
            val name = "${example.name} ${language.code}"
            val files = I18n.within(language) { example.files(name) }
            workspace.create(name, files)
            session.run(RunRequest(RunMode.FILE, files.getValue("main.py"), workspace.directory(name).path, workspace.directory(name).path + "/main.py"))
            val r = until<Finished>()
            assertEquals("$name: ${r.filterIsInstance<Failure>().firstOrNull()?.text}", RunOutcome.DONE, r.outcome)
            assertEquals(name, "", r.filterIsInstance<Output>().filter { it.error }.joinToString("") { it.text })
            assertTrue(name, r.output.isNotBlank())
            assertEquals(name, example != Example.BTHOME, r.any { it is Plot })
            if (System.getenv("SHOW_EXAMPLES") != null) println("== $name\n${r.output}")
        }
    }

    @Test fun aMissingInterpreterIsExplained() {
        val other = PythonSession(connector("/nonexistent/python")) { events += it }
        other.run(RunRequest(RunMode.FILE, "", folder.root.path, "main.py"))
        assertFalse((until<StartFailed>().last() as StartFailed).reason.isBlank())
        val silent = PythonSession(connector("/bin/true")) { events += it }
        silent.start()
        until<StartFailed>()
    }
}
