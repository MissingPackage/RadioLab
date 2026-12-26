package app.radiolab.core.devices

import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.code.Example
import app.radiolab.core.flipper.FlipperKey
import app.radiolab.core.flipper.SimulatedScript
import app.radiolab.core.mjs.MjsCheck
import app.radiolab.core.mjs.ScriptLibrary
import app.radiolab.core.notebook.CellKind
import app.radiolab.core.notebook.NotebookFile
import app.radiolab.core.python.PythonEvent
import app.radiolab.core.python.PythonSession
import app.radiolab.core.python.RunMode
import app.radiolab.core.python.RunOutcome
import app.radiolab.core.python.RunRequest
import app.radiolab.core.python.computerPython
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Python programs that guide a script, whose effects on the files of the Flipper are simulated. */
class ExperimentTest {
    @get:Rule val folder = TemporaryFolder()

    private val python: String? = System.getenv("RADIOLAB_PYTHON")
    private val radio = SimulatedRadio()
    private val flipper = radio.flipper
    private val script = SimulatedScript(radio)
    private val user = ScriptedUser()
    private val archive = MemoryArchive()
    private val events = LinkedBlockingQueue<PythonEvent>()
    private lateinit var session: PythonSession

    @Before fun start() {
        assumeTrue(python != null)
        File(folder.root, "logger.js").writeText(LOGGER)
        session = PythonSession(computerPython(python!!), DeviceFunctions(radio, user, archive), graceMillis = 1500) { events += it }
    }

    @After fun end() { if (python != null) session.shutdown() }

    private fun run(code: String): String {
        session.run(RunRequest(RunMode.FILE, "from radiolab import experiment, flipper, propagation\ndevice = flipper.connect('My Flipper')\n" + code.trimIndent(), folder.root.path, folder.root.path + "/main.py", null, cell = "a", count = 1))
        val out = StringBuilder()
        while (true) when (val e = events.poll(60, TimeUnit.SECONDS) ?: error("Nothing after: $out")) {
            is PythonEvent.Output -> out.append(e.text)
            is PythonEvent.Failure -> out.append(e.text)
            is PythonEvent.Finished -> {
                assertEquals(out.toString(), RunOutcome.DONE, e.outcome)
                return out.toString().trim()
            }
            else -> Unit
        }
    }

    @Test fun theScriptsOfTheAppHaveNoProblems() {
        for (s in ScriptLibrary.entries) assertEquals(s.file, emptyList<String>(), MjsCheck.check(s.program).problems.map { "${it.line}: ${it.message}" })
    }

    @Test fun theExamplesWork() {
        for (language in Language.entries) {
            val files = I18n.within(language) { Example.EXPERIMENT.files("Noise") }
            assertEquals(emptyList<String>(), MjsCheck.check(files.getValue("noise_logger.js")).problems.map { "${it.line}: ${it.message}" })
            for ((name, text) in files) File(folder.root, name).writeText(text)
            var out = run(files.getValue("main.py").replace("DURATION = 30", "DURATION = 1"))
            assertTrue(out, "COMPLETED" in File(folder.root, "results").walk().first { it.name == "experiment.json" }.readText())

            val notebook = I18n.within(language) { Example.PROPAGATION.files("Beacon") }.getValue(Example.NOTEBOOK_FILE)
            val cells = NotebookFile.read(notebook).cells.filter { it.kind == CellKind.CODE }.map { it.source }
            assertTrue(cells.size > 6)
            val quick = cells.joinToString("\n") { it.replace(Regex("SECONDS = 10 +#"), "SECONDS = 1 #").replace("-16.5, -40", "-16.5").replace("@widgets", "propagation._PROBE_TIME = propagation._PAUSE = 0.3\n@widgets") }
            out = run(quick)
            if (System.getenv("SHOW_EXAMPLES") != null) println(out)
            assertTrue(out, "n = 2." in out && "1.00" !in out.substringBefore("n = 2.").takeLast(5))
            File(folder.root, "results").deleteRecursively()
        }
        assertEquals("no device outside the user's own", emptyList<String>(), user.asked.filter { it.startsWith("CONNECT") })
    }

    @Test fun aScriptIsConfiguredUploadedRunAndRead() {
        val out = run(
            """
            s = device.script("logger.js")
            s.configure(duration=0.5, interval=0.1, label='a "b"')
            print(s.state)
            print(s.upload().state)
            print(s.run())
            r = s.results()
            print(s.state, r.complete, r.time_s, r.value)
            folder = s.save()
            import os, json
            print(sorted(os.listdir(folder)))
            d = json.load(open(folder + "/experiment.json"))
            print([h["state"] for h in d["history"]], d["flipper"]["firmware_commit"], d["parameters"]["duration"], d["id"] == s.id)
            print(experiment.runs(device) == [s.id], experiment.recover(device).value[1])
            s.clean()
            print(experiment.runs(device))
            """,
        ).lines()
        assertEquals(listOf("CREATED", "READY", "RUNNING", "COMPLETED True [0.  0.1 0.2 0.3 0.4] [0.  0.2 nan 0.6 0.8]"), out.take(4))
        assertEquals("['config.js', 'experiment.json', 'logger.js', 'radiolab.js', 'results.csv']", out[4])
        assertEquals("['CREATED', 'UPLOADING', 'READY', 'RUNNING', 'COMPLETED'] 8b29aaa1 0.5 True", out[5])
        assertEquals("True 0.2", out[6])
        assertEquals("[]", out[7])
        assertEquals(listOf("CREATE", "START JS Runner: logger.js"), user.asked.map { if (it.startsWith("CREATE")) "CREATE" else it })
        assertEquals(listOf(FlipperKey.BACK), flipper.pressed)
    }

    @Test fun failuresAreToldApart() {
        val code = """
            s = device.script("logger.js").configure(duration=1, interval=0.1)
            s.silence = 1
            s.upload(); s.run()
            try:
                s.results()
            except experiment.ExperimentError as e:
                print(e.code, s.state, s.history[-1][2])
            r = s.results(wait=False)
            print(len(r) > 3, r.state, s.display is not None)
            """
        script.ending = SimulatedScript.Ending.ERROR
        assertEquals("failed FAILED No sensor\nTrue FAILED False", run(code))
        script.ending = SimulatedScript.Ending.CLOSED
        assertEquals("failed FAILED The script was closed before its end\nTrue FAILED True", run(code))
        script.ending = SimulatedScript.Ending.SILENT
        assertTrue(run(code).startsWith("failed FAILED No news from the script for 1 s"))
    }

    @Test fun aRunCanBeCancelledAndEndsAtItsLimit() {
        val out = run(
            """
            import time
            s = device.script("logger.js").configure(duration=60, interval=0.1)
            s.upload(); s.run()
            time.sleep(1)
            print(s.cancel(), len(s.results()) > 3)
            s.configure(duration=50).upload()
            s.run(timeout=1.5)
            print(s.wait(), s.history[-1][2], len(s.results(wait=False)) > 3)
            """,
        )
        assertEquals("CANCELLED True\nFAILED The time limit has passed True", out)
    }

    @Test fun aLostConnectionIsOpenedAgain() {
        Thread { while (script.rowsWritten < 5) Thread.sleep(20); flipper.drop("too far") }.apply { isDaemon = true }.start()
        val out = run(
            """
            s = device.script("logger.js").configure(duration=3, interval=0.1)
            s.upload(); s.run()
            print(len(s.results()), s.state)
            s.clean()
            """,
        )
        assertEquals("30 COMPLETED", out)
        assertEquals(2, radio.connections.size)
        assertEquals("cleaning asks nothing, the files are of this program", 2, user.asked.size)
    }

    @Test fun startingByHandIsExplained() {
        flipper.runner = null
        val out = run(
            """
            s = device.script("logger.js").configure(duration=0.3, interval=0.1)
            s.upload()
            print(s.run())
            print(s.status())
            """,
        )
        assertTrue(out, Regex("On the Flipper open Apps, Scripts, RadioLab, runs, \\S+ and then logger.js\nMANUAL_ACTION_REQUIRED\nMANUAL_ACTION_REQUIRED").matches(out))
        val path = flipper.files.keys.first { it.endsWith("logger.js") }
        // Now the user opens it.
        flipper.onDevice { flipper.started += "JS Runner" to path }
        flipper.onStart(path)
        Thread.sleep(600)
        assertEquals("COMPLETED 3", run("r = s.results()\nprint(s.state, len(r))".let { "s = None\n$it" }.let { "s = experiment.recover(device)\nprint(s.state, len(s))" }))
    }

    @Test fun mistakesAreFoundBeforeUploading() {
        File(folder.root, "wrong.js").writeText("let lab = load(__dirname + \"/radiolab.js\", {});\nif (lab == 3) print(1);\n")
        File(folder.root, "alone.js").writeText("print(1);\n")
        val out = run(
            """
            for f in (lambda: device.script("wrong.js").upload(), lambda: device.script("alone.js").upload(), lambda: device.script("logger.js").results(), lambda: device.script("logger.js").run()):
                try:
                    f()
                except experiment.ExperimentError as e:
                    print(e.code, e)
            """,
        ).lines()
        assertEquals(listOf("script", "no_library", "state", "state"), out.map { it.substringBefore(' ') })
        assertTrue(out[0], "line 2" in out[0])
        assertEquals(emptyList<String>(), user.asked)
    }

    @Test fun thePropagationExperimentWorks() {
        val out = run(
            """
            propagation._PROBE_TIME = propagation._PAUSE = 0.4
            t = propagation.measure(device, [6, 0, -5], seconds=1, repeats=2, distance=0.3, live=False)
            print(t.details["mode"], [s.power_dbm for s in t.steps()] == [0.0, -4.95, 6.0, 0.0, 6.0, -4.95] or sorted(s.power_dbm for s in t.steps()))
            f = t.fit_power()
            print(all(s.n > 5 for s in t.steps()), all(s.updates_heard == 1 for s in t.steps()), f.slope > 0.3)
            t.save("trial")
            u = propagation.load("trial")
            print(u.distance, u.measured, u.summary() == t.summary())
            """,
        ).lines()
        assertTrue(out[0], out[0].startsWith("together"))
        assertEquals("True True True", out[1])
        assertEquals("0.3 True True", out[2])
        assertEquals(true, archive.all.single().measured)
        assertTrue("distance_m,time_s,rssi_dbm,step,power_dbm,update" in archive.all.single().csv)
    }

    @Test fun withoutHearingWhileConnectedThePhoneListensDisconnected() {
        script.shy = true
        val out = run(
            """
            propagation._PROBE_TIME = propagation._PAUSE = propagation._PATIENCE = 0.4
            t = propagation.measure(device, [0, -10.9], seconds=1, live=False)
            print(t.details["mode"], len(t.steps()), all(s.n for s in t.steps()), t.script.state)
            """,
        )
        assertEquals("separate 2 True COMPLETED", out)
    }

    private companion object {
        const val LOGGER = "let lab = load(__dirname + \"/radiolab.js\", {});\nlet config = lab.begin({ duration: 5, interval: 1 }, [\"time_s\", \"value\"]);\nwhile (lab.running()) {\n    lab.record([lab.time, 1]);\n    lab.wait(config.interval);\n}\nlab.end();\n"
    }
}
