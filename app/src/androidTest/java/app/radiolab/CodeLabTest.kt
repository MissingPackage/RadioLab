package app.radiolab

import android.graphics.Bitmap
import android.view.KeyEvent
import android.view.View
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.radiolab.core.code.Example
import app.radiolab.core.code.LearningNotebook
import app.radiolab.core.devices.AccessKind
import app.radiolab.core.devices.AccessRequest
import app.radiolab.core.notebook.CellKind
import app.radiolab.core.notebook.CellOutput
import app.radiolab.core.notebook.NotebookFile
import app.radiolab.core.python.PlotSeries
import app.radiolab.core.python.PythonPhase
import app.radiolab.core.python.RunOutcome
import app.radiolab.core.tr
import app.radiolab.ui.Place
import app.radiolab.ui.code.CodeState
import app.radiolab.ui.code.CodeView
import app.radiolab.ui.code.Document
import app.radiolab.ui.code.RunSummary
import app.radiolab.ui.notebook.CellState
import app.radiolab.ui.notebook.NotebookState
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Code section with the real editor and the real interpreter in its own process. */
@RunWith(AndroidJUnit4::class)
class CodeLabTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = compose.activity.application as RadioLabApplication
    private val services get() = app.services.code
    private val lab get() = services.python
    private val ui get() = ViewModelProvider(compose.activity)[UiViewModel::class.java].state
    private val state: CodeState get() = ui.code

    @Before fun openSection() {
        compose.runOnUiThread { state.closeProject(services, app.services.preferences); state.learning = false; ui.place = Place.CODE }
        compose.waitForIdle()
    }

    @After fun clean() {
        compose.runOnUiThread { state.closeProject(services, app.services.preferences) }
        // An error while the editors leave the screen must show up here, and not later when the activity ends.
        compose.waitForIdle()
        for (p in services.workspace.projects()) services.workspace.delete(p.name)
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(700)
        val dir = File(compose.activity.getExternalFilesDir(null), "shots").apply { mkdirs() }
        instrumentation.uiAutomation.takeScreenshot()?.let { b -> File(dir, "code-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    }

    private fun tap(text: String) {
        compose.onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()
        compose.waitForIdle()
    }

    private val document: Document get() = state.active!!

    /** A project whose main.py holds [program], open in the editor. */
    private fun project(program: String) {
        compose.runOnUiThread {
            state.create(services, app.services.preferences, "Test", Example.NEW)
            state.active!!.replace(program.trimIndent() + "\n")
        }
        compose.waitUntil(5000) { state.active?.handle != null }
    }

    private fun waitForEnd(from: RunSummary?): RunSummary {
        // The first start unpacks the libraries, and the emulator is slow.
        compose.waitUntil(180_000) { lab.last.value.let { it != null && it !== from } && !lab.busy }
        Thread.sleep(200) // The console is refreshed a few hundredths of a second later.
        return lab.last.value!!
    }

    private fun run(): RunSummary {
        val before = lab.last.value
        tap(tr("Esegui", "Run"))
        return waitForEnd(before)
    }

    private fun succeed() {
        val outcome = run().outcome
        assertEquals(console(), RunOutcome.DONE, outcome)
    }

    private fun console() = lab.console.value.lines.joinToString("\n") { it.text }

    private fun peaks(s: PlotSeries, above: Double) = s.x.indices.filter { s.y[it] > above }.map { Math.round(s.x[it]).toInt() }

    @Test fun aSpectrumIsComputedChangedAndFoundAgain() {
        shot("projects")
        tap(tr("Nuovo progetto", "New project"))
        compose.onAllNodes(hasText(Example.SPECTRUM.title)).onFirst().performScrollTo().performClick()
        shot("new-project")
        tap(tr("Crea", "Create"))
        compose.waitUntil(5000) { state.active?.handle != null }
        shot("editor")

        succeed()
        shot("output")
        assertEquals(2, lab.outputs.value.size)
        assertEquals(listOf(100, 350, 800), peaks(lab.outputs.value[1].plot!!.series.first(), 0.15))
        tap(tr("Grafici 2", "Plots 2"))
        shot("plots")

        // Another frequency, written in the real editor.
        compose.runOnUiThread { state.view = CodeView.EDITOR }
        compose.waitUntil(5000) { document.handle != null }
        compose.runOnUiThread { document.handle!!.replaceAll(document.text.replace("350 * t", "420 * t")) }
        succeed()
        assertEquals(listOf(100, 420, 800), peaks(lab.outputs.value[1].plot!!.series.first(), 0.15))

        // What a new start of the app would find.
        val project = state.project!!
        assertTrue("420 * t" in services.workspace.readText(project, "main.py"))
        assertTrue(services.workspace.history(project, "main.py").isNotEmpty())
        compose.runOnUiThread { state.remember(app.services.preferences) }
        val again = CodeState()
        compose.runOnUiThread { again.restore(services, app.services.preferences) }
        assertEquals(project, again.project)
        assertTrue("420 * t" in again.active!!.text)

        // A new activity keeps the text and the interpreter with its variables.
        val pid = lab.status.value.info!!.pid
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000) { state.active != null }
        assertEquals(pid, lab.status.value.info!!.pid)
        assertTrue(lab.variables.value.any { it.name == "spectrum" })
    }

    @Test fun programsAreStoppedAlsoWhenTheyResist() {
        project("print('begin')\nwhile True:\n    pass")
        var before = lab.last.value
        tap(tr("Esegui", "Run"))
        compose.waitUntil(180_000) { "begin" in console() }
        val pid = lab.status.value.info!!.pid
        tap(tr("Ferma", "Stop"))
        assertEquals(RunOutcome.STOPPED, waitForEnd(before).outcome)
        assertEquals("the interpreter must survive an ordinary stop", pid, lab.status.value.info!!.pid)

        compose.runOnUiThread { document.replace("print('again')\nwhile True:\n    try:\n        while True:\n            pass\n    except BaseException:\n        pass\n") }
        before = lab.last.value
        tap(tr("Esegui", "Run"))
        compose.waitUntil(30_000) { "again" in console() }
        tap(tr("Ferma", "Stop"))
        assertEquals(RunOutcome.KILLED, waitForEnd(before).outcome)
        shot("killed")

        compose.runOnUiThread { document.replace("print(6 * 7)\n") }
        succeed()
        assertTrue("42" in console())
        assertFalse(pid == lab.status.value.info!!.pid)
    }

    @Test fun aCrashOfTheInterpreterDoesNotTouchTheApp() {
        project("import ctypes\nctypes.string_at(0)")
        val pid = android.os.Process.myPid()
        assertEquals(RunOutcome.CRASHED, run().outcome)
        assertEquals(PythonPhase.OFF, lab.status.value.phase)
        compose.runOnUiThread { document.replace("import os\nprint('alive', os.getpid())\n") }
        succeed()
        assertTrue("alive" in console())
        assertFalse("alive $pid" in console())
    }

    @Test fun theScientificLibrariesWork() {
        project(
            """
            import sys, platform
            import numpy as np
            import scipy.signal, scipy.optimize, scipy.stats
            import pandas as pd
            import sympy
            import matplotlib.pyplot as plt

            print(platform.python_version(), platform.machine())
            b, a = scipy.signal.butter(4, 0.2)
            print("butter", np.round(b, 5).tolist())
            print("root", round(scipy.optimize.brentq(lambda x: x * x - 2, 0, 2), 6))
            print("mean", pd.DataFrame({"mode": ["a", "b", "a"], "rssi": [-60, -70, -64]}).groupby("mode").rssi.mean().to_dict())
            x = sympy.symbols("x")
            print("integral", sympy.integrate(sympy.sin(x) ** 2, (x, 0, sympy.pi)))
            plt.plot([1, 2, 3], [1, 4, 9])
            plt.title("Matplotlib")
            plt.show()
            """,
        )
        succeed()
        val out = console()
        assertTrue(out, "root 1.414214" in out)
        assertTrue(out, "'a': -62.0" in out)
        assertTrue(out, "integral pi/2" in out)
        val picture = lab.outputs.value.single()
        assertEquals("Matplotlib", picture.title)
        assertNotNull(services.decodeImage(picture.png!!))
        compose.runOnUiThread { state.view = CodeView.PLOTS; state.side = CodeView.PLOTS }
        shot("matplotlib")
        compose.runOnUiThread { lab.loadPackages() }
        compose.waitUntil(20_000) { lab.packages.value != null }
        val names = lab.packages.value!!.associate { it.name.lowercase() to it.version }
        for (n in listOf("numpy", "scipy", "pandas", "matplotlib", "sympy")) assertNotNull("$n in $names", names[n])
        compose.runOnUiThread { state.guideModule = "environment"; state.view = CodeView.GUIDE; state.side = CodeView.GUIDE }
        shot("environment")
    }

    @Test fun errorsLeadToTheirLine() {
        project("def ratio(a, b):\n    return a / b\n\nprint(ratio(1, 0))")
        assertEquals(RunOutcome.FAILED, run().outcome)
        assertTrue(console(), "ZeroDivisionError" in console())
        shot("error")
        val line = lab.console.value.lines.last { it.file == "main.py" }
        assertEquals(2, line.row)
        compose.onAllNodes(hasText(line.text)).onFirst().performClick()
        compose.waitUntil(5000) { state.view == CodeView.EDITOR && document.handle?.cursorLine() == 1 }
    }

    @Test fun theEditorKeepsItsHistoryAndAnswersToTheKeyboard() {
        project("import numpy as np\n")
        val main = document
        compose.runOnUiThread {
            main.handle!!.goTo(1)
            (main.handle as View).requestFocus()
        }
        instrumentation.waitForIdleSync()
        instrumentation.sendStringSync("x = np.arr")
        // Suggestions are looked for in the background, a moment after the last letter.
        val suggestions = (main.handle as CodeEditor).getComponent(EditorAutoCompletion::class.java)
        // On a small screen the keyboard that comes up in the meantime closes them: the next letter brings them back.
        var shown = false
        for (attempt in 1..5) {
            val end = System.currentTimeMillis() + 1500
            while (!suggestions.isShowing && System.currentTimeMillis() < end) Thread.sleep(30)
            if (suggestions.isShowing) {
                if (!shown) shot("completion")
                shown = true
                // The list may close or be filled again between the two instructions: Enter then goes to a new line.
                if (suggestions.isShowing) instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
                compose.waitForIdle()
                if ("np.array" in main.text) break
                compose.runOnUiThread { main.handle!!.replaceAll("import numpy as np\n"); main.handle!!.goTo(1) }
                instrumentation.sendStringSync("x = np.ar")
            } else instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DEL)
            instrumentation.sendStringSync("r")
        }
        assertTrue(main.text, "np.array" in main.text)

        compose.runOnUiThread { main.handle!!.replaceAll("a = 1\nb = a + a\n") }
        compose.waitUntil(5000) { main.canUndo }
        // Another file takes the place of the editor, then the first one comes back with its history.
        compose.runOnUiThread { state.openFile(services, "README.md") }
        compose.waitUntil(5000) { main.handle == null && document.handle != null }
        compose.runOnUiThread { state.openFile(services, "main.py") }
        compose.waitUntil(5000) { main.handle != null }
        compose.runOnUiThread { main.handle!!.undo() }
        assertTrue(main.text, "np.array" in main.text)
        compose.runOnUiThread { main.handle!!.redo() }
        assertEquals("a = 1\nb = a + a\n", main.text)

        compose.runOnUiThread { main.handle!!.goTo(0); main.handle!!.find("a", true) }
        compose.waitUntil(5000) { main.handle!!.selection() == "a" }
        compose.runOnUiThread { main.handle!!.replaceMatches("cc") }
        compose.waitUntil(5000) { main.text == "cc = 1\nb = cc + cc\n" }
        compose.runOnUiThread { main.handle!!.find("", true); main.handle!!.goTo(0) }

        // Tab, bracket pairs and indentation after a colon.
        compose.runOnUiThread { main.handle!!.replaceAll(""); (main.handle as View).requestFocus() }
        instrumentation.sendStringSync("for i in range(")
        compose.runOnUiThread { main.handle!!.moveCursor(1); main.handle!!.insert(":") }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ESCAPE)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
        instrumentation.sendStringSync("7")
        compose.waitForIdle()
        assertEquals("for i in range():\n    7", main.text)

        // Ctrl + Enter runs the file.
        compose.runOnUiThread { main.handle!!.replaceAll("print('from the keyboard')\n"); (main.handle as View).requestFocus() }
        val before = lab.last.value
        val now = android.os.SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON))
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON))
        assertEquals(RunOutcome.DONE, waitForEnd(before).outcome)
        assertTrue("from the keyboard" in console())
    }

    @Test fun aProgramAsksAndTheUserAnswers() {
        project("name = input('Name? ')\nprint('Hello', name)")
        val before = lab.last.value
        tap(tr("Esegui", "Run"))
        compose.waitUntil(180_000) { lab.prompt.value != null }
        compose.runOnUiThread { state.consoleLine = "Ada"; state.runLine(services) }
        assertEquals(RunOutcome.DONE, waitForEnd(before).outcome)
        assertTrue("Hello Ada" in console())
        assertNull(lab.prompt.value)
    }

    @Test fun aLearningNotebookIsOpenedFromTheCourseAndFoundAgain() {
        val notebook = LearningNotebook.MODULATIONS
        compose.runOnUiThread { ui.go(Place.COURSE) }
        tap(tr("Notebook didattici", "Learning notebooks"))
        assertEquals(Place.CODE, ui.place)
        shot("learning-list")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(notebook.title))
        tap(notebook.title)
        assertEquals(notebook.project, state.project)
        val cells = document.notebook!!.cells.size
        compose.runOnUiThread { document.notebook!!.add(CellKind.CODE); state.back(services, app.services.preferences) }
        compose.waitForIdle()
        assertTrue("the list comes back", state.learning && state.project == null)
        tap(notebook.title)
        assertEquals("the copy with its changes is opened again", cells + 1, document.notebook!!.cells.size)
        assertEquals(1, services.workspace.projects().size)
        compose.runOnUiThread { state.back(services, app.services.preferences); state.back(services, app.services.preferences) }
        assertFalse(state.learning)
    }

    /** The versions of Python and of its libraries are those of the phone: what runs on a computer may not run here. */
    @Test fun everyLearningNotebookRuns() {
        for (n in LearningNotebook.entries) {
            compose.runOnUiThread { state.openLearning(services, app.services.preferences, n) }
            val notebook = document.notebook!!
            val code = notebook.cells.filter { it.kind == CellKind.CODE }
            compose.runOnUiThread { notebook.runAll() }
            compose.waitUntil(180_000) { !notebook.running && !lab.busy && code.all { it.count != null } }
            Thread.sleep(200)
            fun failures(o: List<CellOutput>): List<String> = o.flatMap { if (it is CellOutput.Controls) failures(it.outputs) else listOf(it) }.mapNotNull {
                when {
                    it is CellOutput.Failure -> it.trace.joinToString("\n")
                    it is CellOutput.Stream && it.error -> it.text
                    else -> null
                }
            }
            for (c in code) assertTrue("${n.name}\n${c.document.text}\n${failures(c.outputs)}", failures(c.outputs).isEmpty())
            if (n == LearningNotebook.MULTIPATH) shot("learning")
        }
        // Read by ci/screens.sh, with Python and its libraries in memory.
        val dir = File(compose.activity.getExternalFilesDir(null), "shots").apply { mkdirs() }
        for (process in listOf("app.radiolab.edu", "app.radiolab.edu:python")) {
            val report = android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("dumpsys meminfo $process")).use { it.readBytes() }
            File(dir, "memory-${process.substringAfter("edu").trim(':').ifEmpty { "app" }}.txt").writeBytes(report)
        }
    }

    @Test fun everyExampleRuns() {
        for (e in Example.entries.filter { it != Example.NOTEBOOK && it != Example.SCRIPT && !it.needsDevice }) {
            compose.runOnUiThread { state.create(services, app.services.preferences, services.workspace.freeName(e.title), e) }
            compose.waitUntil(5000) { state.active?.handle != null }
            val r = run()
            assertEquals("${e.name}\n${console()}", RunOutcome.DONE, r.outcome)
            compose.runOnUiThread { state.view = CodeView.PLOTS; state.side = CodeView.PLOTS }
            shot("example-${e.name.lowercase()}")
        }
    }

    private val notebook: NotebookState get() = document.notebook!!

    private fun waitForCells() {
        compose.waitUntil(180_000) { !notebook.running }
        compose.waitForIdle()
    }

    private fun openNotebook(name: String) {
        compose.runOnUiThread { state.create(services, app.services.preferences, name, Example.NOTEBOOK) }
        compose.waitUntil(5000) { state.active?.notebook != null }
    }

    private fun plots(c: CellState) = c.outputs.filterIsInstance<CellOutput.Controls>().single().outputs.filterIsInstance<CellOutput.Plot>().map { it.spec }

    @Test fun aNotebookRunsAndItsControlsRedrawThePlots() {
        openNotebook("Notebook")
        tap(tr("Esegui tutto", "Run all"))
        waitForCells()
        shot("notebook")
        val interactive = notebook.cells.first { c -> c.outputs.any { it is CellOutput.Controls } }
        assertEquals(listOf(12), peaks(plots(interactive)[1].series.first(), 0.5))
        assertNotNull(notebook.cells.last().outputs.filterIsInstance<CellOutput.Value>().single().table)

        val slider = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)
        compose.onNodeWithTag("cells").performScrollToIndex(notebook.cells.indexOf(interactive))
        compose.onAllNodes(slider).onFirst().performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(39 / 99f) }
        compose.waitUntil(20_000) { plots(interactive).getOrNull(1)?.let { peaks(it.series.first(), 0.5) } == listOf(40) }
        compose.waitForIdle()
        shot("notebook-control")

        // A new activity finds the cells, their results and the interpreter as they were.
        val pid = lab.status.value.info!!.pid
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000) { state.active?.notebook != null }
        assertEquals(pid, lab.status.value.info!!.pid)
        assertEquals(listOf(40), peaks(plots(notebook.cells.first { it.id == interactive.id })[1].series.first(), 0.5))

        // The file holds everything, in the format of Jupyter.
        compose.runOnUiThread { state.save(services, document, snapshot = true) }
        val saved = NotebookFile.read(services.workspace.readText(state.project!!, Example.NOTEBOOK_FILE))
        assertEquals(notebook.cells.size, saved.cells.size)
        assertTrue(saved.cells.flatMap { it.outputs }.any { it is CellOutput.Controls })
    }

    @Test fun cellsAreWrittenInTheRealEditor() {
        project("")
        compose.runOnUiThread { state.newNotebook(services) }
        compose.waitUntil(5000) { state.active?.notebook != null }
        compose.runOnUiThread { notebook.select(notebook.cells.last()) }
        val first = notebook.cells.last()
        compose.waitUntil(5000) { first.document.handle != null }
        val editor = first.document.handle as CodeEditor
        compose.runOnUiThread { editor.requestFocus() }
        instrumentation.sendStringSync("a = 20")
        compose.waitForIdle()
        assertEquals("a = 20", first.document.text)
        val oneLine = editor.height
        assertTrue("$oneLine", oneLine >= editor.rowHeight)
        compose.runOnUiThread { first.document.handle!!.replaceAll("a = 20\n\ndef half(x):\n    return x / 2") }
        compose.waitUntil(5000) { editor.height == editor.rowHeight * 4 }
        tap(tr("Esegui", "Run"))
        waitForCells()

        // The second cell sees the names of the first, and its error leads to the line.
        tap(tr("+ Codice", "+ Code"))
        val second = notebook.current!!
        compose.waitUntil(5000) { second.document.handle != null }
        compose.runOnUiThread { second.document.handle!!.replaceAll("print(half(a))\n1 / 0") }
        tap(tr("Esegui", "Run"))
        waitForCells()
        assertEquals("10.0\n", (second.outputs[0] as CellOutput.Stream).text)
        assertEquals("ZeroDivisionError", (second.outputs[1] as CellOutput.Failure).kind)
        shot("notebook-error")
        tap(tr("Riga 2", "Line 2"))
        compose.waitUntil(5000) { notebook.current === second && second.document.handle?.cursorLine() == 1 }

        // Dividing, deleting and restoring.
        val cells = notebook.cells.size
        compose.runOnUiThread { notebook.split(second) }
        assertEquals(listOf("print(half(a))", "1 / 0"), notebook.cells.takeLast(2).map { it.document.text })
        compose.runOnUiThread { notebook.delete(notebook.cells.last()) }
        assertEquals(cells, notebook.cells.size)
        compose.runOnUiThread { notebook.restore() }
        assertEquals("1 / 0", notebook.cells.last().document.text)
        compose.waitForIdle()
    }

    @Test fun programsUseTheArchiveAndTheRegistryOfTheApp() {
        project(
            """
            import numpy as np
            from radiolab import archive, devices
            print(len(devices.own()), "devices")
            archive.save("From a program", measured=False, summary="test", time_s=[0, 1, 2], rssi_dbm=[-50, np.nan, -52])
            data = archive.load("From a program")
            print(data.columns, data.rssi_dbm, data.measured)
            """,
        )
        assertEquals(RunOutcome.DONE, run().outcome)
        assertTrue(console(), "[-50.  nan -52.] False" in console())
        compose.runOnUiThread { app.services.experiments.all.value.filter { it.title == "From a program" }.forEach { app.services.experiments.delete(it.id) } }
    }

    @Test fun aProgramWaitsForTheAnswerOfTheUser() {
        val gate = app.services.gate
        val request = AccessRequest(AccessKind.DELETE, "Flipper Test", "80:E1:26:00:00:01", "/ext/apps_data/radiolab/old.json")
        fun answer(tapping: String): Boolean {
            val answer = java.util.concurrent.FutureTask { gate.allow(request) }
            Thread(answer).start()
            compose.waitUntil(5000) { gate.question.value != null }
            compose.onNodeWithText(request.detail).assertExists()
            if (tapping == tr("Consenti", "Allow")) shot("question")
            tap(tapping)
            return answer.get(5, java.util.concurrent.TimeUnit.SECONDS)
        }
        assertTrue(answer(tr("Consenti", "Allow")))
        assertFalse(answer(tr("Non consentire", "Do not allow")))

        // Stopping the program takes its question off the screen.
        val stopped = Thread { try { gate.allow(request) } catch (_: InterruptedException) { } }.apply { start() }
        compose.waitUntil(5000) { gate.question.value != null }
        stopped.interrupt()
        compose.waitUntil(5000) { gate.question.value == null }
        compose.waitForIdle()
        compose.onNodeWithText(request.detail).assertDoesNotExist()
    }
}
