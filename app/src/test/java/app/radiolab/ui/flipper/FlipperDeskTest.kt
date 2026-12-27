package app.radiolab.ui.flipper

import app.radiolab.core.devices.AccessRequest
import app.radiolab.core.devices.SimulatedRadio
import app.radiolab.core.devices.UserGate
import app.radiolab.core.flipper.Delivery
import app.radiolab.core.flipper.FlipperHub
import app.radiolab.core.flipper.FlipperKey
import app.radiolab.core.flipper.FlipperScripts
import app.radiolab.core.flipper.Launch
import app.radiolab.ui.Preferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the screens do with a Flipper, on a simulated one. */
class FlipperDeskTest {
    private val radio = SimulatedRadio()
    private val flipper = radio.flipper
    private val hub = FlipperHub(radio)
    private val memory = HashMap<String, String?>()
    private val preferences = object : Preferences {
        override fun get(key: String) = memory[key]
        override fun set(key: String, value: String?) { memory[key] = value }
    }
    private var asked = 0
    private val gate = object : UserGate {
        override fun allow(request: AccessRequest) = false
        override fun choose(flippersOnly: Boolean): String? {
            asked++
            // A person chooses among the names on the screen: the Flipper must have been heard.
            while (radio.heard.none { it.address == flipper.address }) Thread.sleep(5)
            return flipper.address
        }
    }
    private val desk = FlipperDesk(radio, hub, gate, preferences)

    private fun until(what: String, condition: () -> Boolean) {
        val limit = System.nanoTime() + 15_000_000_000
        while (!condition()) {
            assertTrue("$what: ${desk.error.value?.text}", System.nanoTime() < limit)
            Thread.sleep(10)
        }
    }

    private fun done() = until("end of the task") { desk.task.value == null }
    private val path = FlipperScripts.path("Test", "main.js")
    private fun script(text: String) = listOf(OutgoingFile(path, text.toByteArray()))

    @Test
    fun uploadingAndRunningAreSeparate() {
        desk.upload(script("print(1);"))
        done()
        assertNull(desk.error.value)
        assertTrue(desk.link.value.open)
        assertEquals("My Flipper", desk.link.value.name)
        // The Flipper is registered: nobody has to choose it.
        assertEquals(0, asked)
        assertArrayEquals("print(1);".toByteArray(), flipper.files[path])
        assertEquals(Delivery.SAME, desk.delivery(desk.copies.value, script("print(1);")[0]))
        assertEquals(Delivery.DIFFERENT, desk.delivery(desk.copies.value, script("print(2);")[0]))
        assertTrue(flipper.started.isEmpty())
        assertNull(desk.launch.value)

        desk.run(script("print(2);"))
        done()
        assertEquals("different", desk.error.value?.code)
        assertTrue(flipper.started.isEmpty())

        desk.run(script("print(1);"))
        done()
        assertEquals(Launch.OPENED, desk.launch.value?.outcome)
        assertEquals(listOf("JS Runner" to path), flipper.started)
        desk.press(FlipperKey.BACK)
        until("the script is seen to be closed") { desk.launch.value?.open == false }
    }

    @Test
    fun asksBeforeReplacingWhatWasChangedOnTheFlipper() {
        desk.upload(script("print(1);"))
        done()
        // The last version sent from here can be replaced without asking.
        desk.upload(script("print(2);"))
        done()
        assertNull(desk.question.value)
        flipper.files[path] = "print(\"mine\");".toByteArray()
        desk.upload(script("print(3);"))
        done()
        assertEquals(path, desk.question.value?.path)
        assertEquals("print(\"mine\");", flipper.files[path]!!.decodeToString())
        desk.answer(false)
        assertNull(desk.question.value)
        desk.upload(script("print(3);"))
        done()
        desk.answer(true)
        done()
        assertEquals("print(3);", flipper.files[path]!!.decodeToString())
    }

    @Test
    fun aFirmwareThatRefusesLeavesItToTheUser() {
        flipper.runner = null
        desk.upload(script("print(1);"))
        done()
        desk.run(script("print(1);"))
        done()
        assertEquals(Launch.BY_HAND, desk.launch.value?.outcome)
        assertEquals(false, desk.launch.value?.open)
        assertNull(desk.error.value)
    }

    @Test
    fun filesAreReadWrittenAndDeleted() {
        desk.open("/ext/apps/Scripts")
        done()
        assertEquals(listOf("hello.js"), desk.folder.value.entries!!.map { it.name })
        val data = ByteArray(5000) { (it * 7).toByte() }
        desk.write("data.bin", data)
        done()
        desk.makeFolder("Lab")
        done()
        // Folders first.
        assertEquals(listOf("Lab", "data.bin", "hello.js"), desk.folder.value.entries!!.map { it.name })
        desk.write("data.bin", ByteArray(3))
        done()
        assertNotNull(desk.question.value)
        desk.answer(false)
        var copy: ByteArray? = null
        desk.read(desk.folder.value.entries!![1]) { copy = it }
        done()
        assertArrayEquals(data, copy)
        desk.rename("data.bin", "hello.js")
        done()
        assertEquals("exists", desk.error.value?.code)
        desk.delete(desk.folder.value.entries!![1])
        done()
        assertFalse("/ext/apps/Scripts/data.bin" in flipper.files)
    }

    @Test
    fun aLostConnectionIsShownAndCanBeReopened() {
        desk.watch(true)
        desk.connect()
        until("a picture") { desk.frame.value != null }
        done()
        flipper.drop("out of range")
        until("the loss") { !desk.link.value.open }
        assertNull(desk.frame.value)
        desk.connect()
        done()
        assertTrue(desk.link.value.open)
        desk.disconnect()
        done()
        assertFalse(desk.link.value.open || flipper.open)
    }

    @Test
    fun remembersTheFlipperThatWasChosen() {
        radio.own = emptyList()
        desk.connect()
        done()
        assertEquals(1, asked)
        assertEquals("Flipper Test", desk.link.value.name)
        desk.disconnect()
        done()
        desk.connect()
        done()
        assertEquals(1, asked)
        assertTrue(desk.link.value.open)
    }

    @Test
    fun tellsWhyItCannotConnect() {
        radio.ready = false
        desk.connect()
        done()
        assertEquals("not_ready", desk.error.value?.code)
        assertFalse(desk.link.value.open)
    }
}
