package app.radiolab

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.font.FontFamily
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.radiolab.core.code.Example
import app.radiolab.core.devices.SimulatedRadio
import app.radiolab.core.flipper.FlipperHub
import app.radiolab.core.flipper.FlipperKey
import app.radiolab.core.flipper.FlipperScripts
import app.radiolab.core.tr
import app.radiolab.ui.AppState
import app.radiolab.ui.Place
import app.radiolab.ui.Preferences
import app.radiolab.ui.RadioLabApp
import app.radiolab.ui.Services
import app.radiolab.ui.ble.BleTool
import app.radiolab.ui.code.CodeView
import app.radiolab.ui.devices.ProgramGate
import app.radiolab.ui.flipper.FlipperDesk
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.RadioLabTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The whole interface with a simulated Flipper in place of the radio: an emulator has none to talk to. */
@RunWith(AndroidJUnit4::class)
class FlipperToolTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val radio = SimulatedRadio()
    private val flipper = radio.flipper
    private val gate = ProgramGate()
    private val preferences = object : Preferences {
        val memory = HashMap<String, String?>()
        override fun get(key: String) = memory[key]
        override fun set(key: String, value: String?) { memory[key] = value }
    }
    private val desk = FlipperDesk(radio, FlipperHub(radio), gate, preferences)
    private val state = AppState()
    private lateinit var services: Services

    @Before fun show() {
        val s = (compose.activity.application as RadioLabApplication).services
        services = Services(s.scanner, s.gatt, s.peripheral, s.experiments, s.files, s.registry, s.sessions, preferences, s.code, gate, desk)
        compose.setContent {
            RadioLabTheme(FontFamily.Monospace) {
                Box(Modifier.fillMaxSize().background(Lab.Background).safeDrawingPadding()) { RadioLabApp(state, services, "test") { _, _ -> } }
            }
        }
    }

    @After fun clean() {
        compose.runOnUiThread { state.code.closeProject(services.code, preferences) }
        compose.waitForIdle()
        for (p in services.code.workspace.projects()) services.code.workspace.delete(p.name)
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(700)
        val dir = File(compose.activity.getExternalFilesDir(null), "shots").apply { mkdirs() }
        instrumentation.uiAutomation.takeScreenshot()?.let { b -> File(dir, "flipper-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    }

    private val scrolls = SemanticsMatcher("can scroll into view") { n -> generateSequence(n.parent) { it.parent }.any { SemanticsActions.ScrollBy in it.config } }

    private fun tap(what: SemanticsMatcher) {
        val node = compose.onAllNodes(what and hasClickAction()).onFirst()
        if (scrolls.matches(node.fetchSemanticsNode())) node.performScrollTo()
        node.performClick()
        compose.waitForIdle()
    }

    private fun tap(text: String) = tap(hasText(text))
    private fun idle() = compose.waitUntil(15_000) { desk.task.value == null }

    private fun openScript() {
        compose.runOnUiThread {
            state.place = Place.CODE
            state.code.create(services.code, preferences, "Lab", Example.SCRIPT)
        }
        compose.waitUntil(5000) { state.code.active?.handle != null }
    }

    @Test fun aScriptIsUploadedThenRunThenClosed() {
        openScript()
        compose.waitUntil(5000) { compose.onAllNodesWithText(tr("Controllo mJS: nessun problema trovato", "mJS check: no problems found")).fetchSemanticsNodes().isNotEmpty() }
        shot("editor")
        compose.runOnUiThread { state.code.view = CodeView.FLIPPER }
        val path = FlipperScripts.path("Lab", "main.js")
        tap(tr("Carica sul Flipper", "Upload to the Flipper"))
        compose.waitUntil(15_000) { desk.task.value == null && path in flipper.files }
        assertArrayEquals(state.code.active!!.text.toByteArray(), flipper.files[path])
        assertTrue("Uploading must not start anything", flipper.started.isEmpty())
        shot("uploaded")
        tap(tr("Esegui sul Flipper", "Run on the Flipper"))
        compose.waitUntil(15_000) { desk.launch.value?.open == true }
        idle()
        assertEquals(listOf("JS Runner" to path), flipper.started)
        compose.waitUntil(5000) { desk.frame.value?.dark(64, 32) == true }
        shot("running")
        tap(hasContentDescription(tr("Indietro sul Flipper", "Back on the Flipper")))
        compose.waitUntil(15_000) { desk.launch.value?.open == false }
        assertEquals(listOf(FlipperKey.BACK), flipper.pressed)
    }

    @Test fun problemsLeadToTheirLine() {
        openScript()
        compose.runOnUiThread { state.code.active!!.replace("let x = 3;\nprint(x);\nif (x == 3) print(\"three\");\n") }
        val problem = tr("1 errore. Riga 3: ", "1 error. Line 3: ")
        compose.waitUntil(5000) { compose.onAllNodesWithText(problem, substring = true).fetchSemanticsNodes().isNotEmpty() }
        tap(hasText(problem, substring = true))
        shot("problems")
        tap(hasText("===", substring = true) and hasText(tr("Errore", "Error")))
        compose.waitUntil(5000) { state.code.active!!.handle!!.cursorLine() == 2 }
    }

    @Test fun filesOfTheFlipperAreListed() {
        compose.runOnUiThread { state.place = Place.BLE; state.ble.tool = BleTool.FLIPPER }
        tap(tr("Collega", "Connect"))
        compose.waitUntil(15_000) { desk.link.value.open && desk.frame.value != null }
        idle()
        shot("screen")
        // On a wide screen the files are already there, next to the display.
        if (desk.folder.value.entries == null) tap(tr("File", "Files"))
        compose.waitUntil(15_000) { desk.task.value == null && desk.folder.value.entries != null }
        for (folder in listOf("apps", "Scripts")) {
            tap(folder)
            compose.waitUntil(15_000) { desk.task.value == null && desk.folder.value.path.endsWith(folder) }
        }
        compose.onAllNodesWithText("hello.js").onFirst().assertExists()
        shot("files")
    }
}
