package app.radiolab.core.code

import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.devices.DeviceFunctions
import app.radiolab.core.devices.MemoryArchive
import app.radiolab.core.devices.ScriptedUser
import app.radiolab.core.devices.SimulatedRadio
import app.radiolab.core.flipper.SimulatedScript
import app.radiolab.core.mjs.MjsCheck
import app.radiolab.core.notebook.CellKind
import app.radiolab.core.notebook.NotebookFile
import app.radiolab.core.python.Control
import app.radiolab.core.python.ControlKind
import app.radiolab.core.python.PythonEvent
import app.radiolab.core.python.PythonSession
import app.radiolab.core.python.RunMode
import app.radiolab.core.python.RunOutcome
import app.radiolab.core.python.RunRequest
import app.radiolab.core.python.computerPython
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LearningNotebookTest {
    @get:Rule val folder = TemporaryFolder()

    private val python: String? = System.getenv("RADIOLAB_PYTHON")
    private val radio = SimulatedRadio()
    private val user = ScriptedUser()
    private val events = LinkedBlockingQueue<PythonEvent>()
    private var session: PythonSession? = null
    private var count = 0

    @Before fun start() {
        SimulatedScript(radio)
    }

    @After fun end() {
        session?.shutdown()
    }

    private fun project(notebook: LearningNotebook, language: Language, change: (String) -> String = { it }): List<String> {
        val here = File(folder.root, "${notebook.name}-${language.code}").apply { mkdirs() }
        val files = I18n.within(language) { notebook.files() }
        for ((name, text) in files) File(here, name).writeText(text)
        session?.shutdown()
        session = PythonSession(computerPython(python!!), DeviceFunctions(radio, user, MemoryArchive()), graceMillis = 1500) { events += it }
        session!!.configure(language.code)
        count = 0
        return NotebookFile.read(files.getValue(Example.NOTEBOOK_FILE)).cells.filter { it.kind == CellKind.CODE }.map { change(it.source) }
    }

    /** What a run gave, which must have ended well and with nothing among the errors. */
    private fun done(what: String): List<PythonEvent> {
        val seen = ArrayList<PythonEvent>()
        while (true) {
            val e = events.poll(120, TimeUnit.SECONDS) ?: error("$what: no answer")
            seen += e
            if (e is PythonEvent.InputRequested) session!!.answer("")
            if (e !is PythonEvent.Finished) continue
            // The error of a function called by a control is shown in its place, and the cell ends well.
            val failure = seen.filterIsInstance<PythonEvent.Failure>().firstOrNull()
            assertEquals(what, "", failure?.text.orEmpty())
            assertEquals(what, RunOutcome.DONE, e.outcome)
            assertEquals(what, "", seen.filterIsInstance<PythonEvent.Output>().filter { it.error }.joinToString("") { it.text })
            if (System.getenv("SHOW_EXAMPLES") != null) println("== $what, ${"%.2f".format(e.seconds)} s, ${seen.count { it is PythonEvent.Plot }} plots\n" + seen.filterIsInstance<PythonEvent.Output>().joinToString("") { it.text }.take(1500))
            return seen
        }
    }

    private fun run(notebook: LearningNotebook, language: Language, cell: String): List<PythonEvent> {
        val here = File(folder.root, "${notebook.name}-${language.code}").path
        session!!.run(RunRequest(RunMode.CELL, cell, here, "$here/main.ipynb", cell = "c${++count}", count = count))
        return done("${notebook.name} ${language.code} cell $count")
    }

    /** The farthest positions of a control. */
    private fun ends(c: Control): List<Any?> = when (c.kind) {
        ControlKind.SLIDER -> listOf(c.min, c.max)
        ControlKind.MENU -> c.options.indices.map { it.toDouble() }
        ControlKind.CHECK -> listOf(true, false)
        ControlKind.NUMBER -> listOf(0.0, c.max ?: 1000.0)
        ControlKind.TEXT -> listOf("", "A b?")
        else -> emptyList()
    }

    @Test fun theTextIsCompleteInBothLanguages() {
        for (n in LearningNotebook.entries) {
            val versions = Language.entries.map { l -> NotebookFile.read(I18n.within(l) { n.files() }.getValue(Example.NOTEBOOK_FILE)).cells }
            assertEquals(n.name, versions[0].map { it.kind }, versions[1].map { it.kind })
            assertTrue(n.name, versions[0].size >= 7)
            for ((l, cells) in Language.entries.zip(versions)) {
                assertFalse("${n.name} ${l.code}", cells.any { c -> c.source.any { it in "«»" && c.kind == CellKind.CODE } || "# %%" in c.source })
                assertTrue(cells.first().source.startsWith("# " + I18n.within(l) { n.title }))
                assertTrue("${n.name} ${l.code} says nothing about its limits", cells.any { it.kind == CellKind.MARKDOWN && "limit" in it.source.lowercase() })
                assertTrue(n.name, Workspace(folder.root).let { w -> I18n.within(l) { w.create(n.project, n.files()) } }.isNotBlank())
            }
        }
    }

    @Test fun theScriptsHaveNoProblems() {
        for (l in Language.entries) for (n in LearningNotebook.entries) for ((name, text) in I18n.within(l) { n.files() }) if (name.endsWith(".js"))
            assertEquals(name, emptyList<String>(), MjsCheck.check(text).problems.map { "${it.line}: ${it.message}" })
    }

    @Test fun everyNotebookRunsOnThePhoneAlone() {
        assumeTrue(python != null)
        val slow = ArrayList<String>()
        val wrong = ArrayList<String>()
        for (n in LearningNotebook.entries) for (l in Language.entries) try {
            val cells = project(n, l)
            var plots = 0
            var groups = 0
            for (cell in cells) {
                val shown = run(n, l, cell)
                plots += shown.count { it is PythonEvent.Plot }
                val controls = shown.filterIsInstance<PythonEvent.Controls>().firstOrNull() ?: continue
                groups++
                // Each control at its ends, with the others where they were.
                val start = controls.controls.associate { it.name to it.value }
                for (c in controls.controls) for (value in ends(c)) {
                    session!!.interact(controls.group, File(folder.root, "${n.name}-${l.code}").path, start + (c.name to value))
                    val end = done("${n.name} ${l.code} cell $count, ${c.name} = $value").last() as PythonEvent.Finished
                    if (end.seconds > 0.5) slow += "${n.name} ${l.code} cell $count ${c.name}=$value: ${"%.2f".format(end.seconds)} s"
                }
            }
            assertTrue("${n.name} ${l.code}: $plots plots, $groups groups of controls", plots > 0 && groups > 0)
        } catch (e: AssertionError) {
            wrong += e.message.orEmpty()
        }
        assertEquals("", wrong.joinToString("\n\n"))
        assertEquals("Moving a control must be quick", emptyList<String>(), slow)
        assertEquals("nothing is asked and nobody is contacted", emptyList<String>(), user.asked.toList())
        assertTrue(radio.connections.isEmpty())
    }

    @Test fun theOptionalPartsWorkWithSimulatedDevices() {
        assumeTrue(python != null)
        user.pick = "4C:FF:12:00:00:01"
        val real = listOf(LearningNotebook.FIRST_PROGRAM, LearningNotebook.BTHOME, LearningNotebook.MULTIPATH, LearningNotebook.DISTANCE)
        val connected = listOf(LearningNotebook.FLIPPER, LearningNotebook.BATTERY, LearningNotebook.NOTIFICATIONS, LearningNotebook.BOTH)
        for (l in Language.entries) for (n in real + connected) {
            if (n in connected) user.pick = radio.flipper.address
            val cells = project(n, l) {
                it.replace(Regex("(?m)^(REAL|FLIPPER) = False"), "$1 = True").replace(Regex("(?m)^(SECONDS|LISTEN|DURATION) = \\d+"), "$1 = 1").replace("ble.stream(duration=10)", "ble.stream(duration=1)")
            }
            assertTrue(n.name, cells.any { Regex("(?m)^(REAL|FLIPPER) = True").containsMatchIn(it) })
            for (cell in cells) run(n, l, cell)
            if (n == LearningNotebook.BOTH) {
                val saved = File(folder.root, "${n.name}-${l.code}/results").walk().filter { it.name == "experiment.json" }.map { it.readText() }.toList()
                assertEquals(2, saved.size)
                assertTrue(saved.any { "\"origin\": \"measured\"" in it && "firmware" in it } && saved.none { "hardware_name" in it })
            }
        }
        assertEquals("one's own device needs no permission", emptyList<String>(), user.asked.filter { it.startsWith("CONNECT") })
    }
}
