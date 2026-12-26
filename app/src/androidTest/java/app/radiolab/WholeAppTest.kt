package app.radiolab

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.radiolab.core.ble.RssiSample
import app.radiolab.core.subghz.PulseChannel
import app.radiolab.core.subghz.SyntheticProtocol
import app.radiolab.ui.SessionRecord
import app.radiolab.ui.ble.BleTool
import app.radiolab.ui.course.Lessons
import app.radiolab.ui.signals.LinkView
import app.radiolab.ui.signals.SignalTool
import app.radiolab.ui.stats.StatsTool
import app.radiolab.ui.subghz.SubTool
import java.io.File
import java.util.Random
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Walks through the real app one screen at a time and saves a picture of each. */
@RunWith(AndroidJUnit4::class)
class WholeAppTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = compose.activity.application as RadioLabApplication

    private fun button(text: String): SemanticsMatcher = hasText(text) and hasClickAction()
    private fun tap(text: String) { compose.onAllNodes(button(text)).onFirst().performClick(); compose.waitForIdle() }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(600) // The frame reaches the display after Compose has finished.
        val dir = File(compose.activity.getExternalFilesDir(null), "shots").apply { mkdirs() }
        instrumentation.uiAutomation.takeScreenshot()?.let { b -> File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    }

    @Test fun everyLessonOpensAndCanBeCompleted() {
        compose.runOnIdle { Lessons.all.forEach { app.services.experiments.setLessonCompleted(it.id, false) } }
        compose.waitUntil(5000) { app.services.experiments.completedLessons.value.isEmpty() }
        shot("course")
        tap("Comincia")
        for ((i, l) in Lessons.all.withIndex()) {
            compose.onAllNodesWithText(l.title).onFirst().assertIsDisplayed()
            compose.onAllNodesWithText("Mostra la soluzione").onFirst().performScrollTo().performClick()
            if (i % 4 == 1) shot("lesson-${l.id}")
            val button = if (i == Lessons.all.lastIndex) "Ho finito il corso" else "Fatta, vai alla prossima"
            compose.onNode(button(button)).performScrollTo().performClick()
            compose.waitForIdle()
        }
        compose.waitUntil(5000) { app.services.experiments.completedLessons.value.size == Lessons.all.size }
        compose.onNodeWithText("${Lessons.all.size} di ${Lessons.all.size}").assertIsDisplayed()
    }

    @Test fun everyToolOpens() {
        tap("BLE")
        for (t in BleTool.entries) { compose.onAllNodes(button(t.label)).onFirst().performScrollTo(); tap(t.label); shot("ble-${t.name.lowercase()}") }
        tap("Segnali")
        for (t in SignalTool.entries) { compose.onAllNodes(button(t.label)).onFirst().performScrollTo(); tap(t.label); shot("signals-${t.name.lowercase()}") }
        compose.onAllNodes(button(SignalTool.LINK.label)).onFirst().performScrollTo(); tap(SignalTool.LINK.label)
        for (v in LinkView.entries) { compose.onAllNodes(button(v.label)).onFirst().performScrollTo(); tap(v.label); shot("link-${v.name.lowercase()}") }
        tap("Sub-GHz")
        for (t in SubTool.entries) { compose.onAllNodes(button(t.label)).onFirst().performScrollTo(); tap(t.label); shot("subghz-${t.name.lowercase()}") }
        tap("Statistica")
        for (t in StatsTool.entries) { compose.onAllNodes(button(t.label)).onFirst().performScrollTo(); tap(t.label); shot("stats-${t.name.lowercase()}") }
    }

    @Test fun berSimulationIsSavedInTheArchive() {
        val before = app.services.experiments.all.value.size
        tap("Segnali")
        compose.onAllNodes(button("BER e SNR")).onFirst().performScrollTo(); tap("BER e SNR")
        compose.onNode(button("Avvia")).performScrollTo().performClick()
        compose.waitUntil(120_000) { compose.onAllNodes(button("Salva in archivio")).fetchSemanticsNodes().isNotEmpty() }
        shot("ber-simulated")
        compose.onNode(button("Salva in archivio")).performScrollTo().performClick()
        compose.waitUntil(5000) { app.services.experiments.all.value.size == before + 1 }
        compose.onAllNodes(hasClickAction() and (hasText("Archivio") or hasContentDescription("Archivio degli esperimenti"))).onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("BER di", substring = true).onFirst().assertIsDisplayed()
        shot("archive")
        compose.runOnIdle { app.services.experiments.delete(app.services.experiments.all.value.first().id) }
        compose.waitUntil(5000) { app.services.experiments.all.value.size == before }
    }

    /** The emulator has no radio, so the sessions are written directly; everything after that is the real app. */
    @Test fun twoModesOfARegisteredDeviceAreCompared() {
        val registry = app.services.registry
        val sessions = app.services.sessions
        compose.runOnIdle { registry.devices.value.forEach { registry.forget(it.id) }; registry.register("Lab Flipper", true, "C0:00:00:00:00:01") }
        compose.waitUntil(5000) { registry.devices.value.singleOrNull()?.addresses?.size == 1 }
        val id = registry.devices.value.single().id
        compose.runOnIdle { registry.link(id, "C0:00:00:00:00:02") }
        val random = Random(4)
        for ((label, mean) in listOf("BLE Beacon" to -55, "Bluetooth normale" to -65)) {
            val samples = List(100) { RssiSample(1_000L * it, (mean + 2 * random.nextGaussian()).toInt()) }
            compose.runOnIdle { sessions.save(SessionRecord(0, 1_000, id, label, "C0:00:00:00:00:01", 1.0, samples, null, null, true)) }
        }
        compose.waitUntil(5000) { sessions.all.value.size == 2 && registry.devices.value.single().addresses.size == 2 }

        tap("BLE")
        tap("I miei Flipper")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasAnyDescendant(hasText("C0:00:00:00:00:02")) or hasText("C0:00:00:00:00:02"))
        compose.onNodeWithText("C0:00:00:00:00:02").performScrollTo().assertIsDisplayed()
        shot("ble-my-flippers")
        compose.onNode(button("Esperimenti")).performScrollTo(); tap("Esperimenti")
        // Newest first: the ordinary mode is the first row.
        compose.onAllNodes(button("A"))[1].performScrollTo().performClick()
        compose.onAllNodes(button("B"))[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("A arriva più forte di B", substring = true).onFirst().performScrollTo().assertIsDisplayed()
        shot("ble-comparison")
        compose.onNodeWithText("Distribuzione dell'RSSI").performScrollTo()
        shot("ble-comparison-distribution")
        compose.runOnIdle { registry.forget(id) }
        compose.waitUntil(5000) { registry.devices.value.isEmpty() && sessions.all.value.isEmpty() }
    }

    /** A .sub file shared by another app must open straight in the analysis. */
    @Test fun sharedSubFileIsAnalysed() {
        val p = SyntheticProtocol.METEO
        val pulses = PulseChannel(idleNoise = false).apply(p.transmit(p.fields.map { it.default }), Random(3))
        val raw = pulses.joinToString(" ") { (if (it.high) "" else "-") + it.micros.toInt() }
        val text = "Filetype: Flipper SubGhz RAW File\nVersion: 1\nFrequency: 433920000\nPreset: FuriHalSubGhzPresetOok650Async\nProtocol: RAW\nRAW_Data: $raw\n"
        val resolver = instrumentation.targetContext.contentResolver
        val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "sensore-prova.sub"); put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream") }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
        resolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
        try {
            compose.runOnUiThread {
                compose.activity.startActivity(Intent(Intent.ACTION_SEND, null, compose.activity, MainActivity::class.java).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri))
            }
            compose.waitUntil(10_000) { compose.onAllNodesWithText("sensore-prova", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("433,920 MHz").assertExists()
            shot("subghz-file")
            Thread.sleep(5000) // Right after boot the emulator can lag a few seconds behind.
            shot("subghz-file-later")
        } finally { resolver.delete(uri, null, null) }
    }
}
