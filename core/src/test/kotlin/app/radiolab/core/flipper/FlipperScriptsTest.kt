package app.radiolab.core.flipper

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sending and starting scripts, and the remote screen, on a simulated Flipper. */
class FlipperScriptsTest {
    private val device = SimulatedFlipper()
    private val client = FlipperClient(SerialServicePort(device, 3), 5)
    private val script = "print(\"hello\");\n".toByteArray()

    @Test
    fun pathsUseOnlyWhatTheStorageAccepts() {
        assertEquals("/ext/apps/Scripts/RadioLab/Perche_no_/misura.js", FlipperScripts.path("Perché no?", "misura.js"))
        assertEquals("/ext/apps/Scripts/RadioLab/A/lib/x_y.js", FlipperScripts.path("A", "lib/x y.js"))
        assertEquals("/ext/apps/Scripts/RadioLab/_/_", FlipperScripts.path("..", ".."))
    }

    @Test
    fun findsTheFilesAScriptLoads() {
        assertEquals(listOf("lib/filter.js", "b.js"), FlipperScripts.loads("load(__dirname + \"/lib/filter.js\");\nlet x = load( __dirname+'/b.js', x); load(__dirname + \"/b.js\"); load(\"/ext/other.js\");"))
    }

    @Test
    fun sendingIsNotRunning() {
        val path = FlipperScripts.path("Test", "a.js")
        assertEquals(Delivery.ABSENT, FlipperScripts.compare(client, path, script))
        FlipperScripts.send(client, path, script)
        assertEquals(Delivery.SAME, FlipperScripts.compare(client, path, script))
        assertEquals(Delivery.DIFFERENT, FlipperScripts.compare(client, path, "print(1);".toByteArray()))
        assertTrue(device.started.isEmpty())
        assertEquals(Launch.OPENED, FlipperScripts.run(client, path))
        assertEquals(listOf("JS Runner" to path), device.started)
    }

    @Test
    fun triesTheFileOfTheRunnerThenAsksForAHand() {
        val path = FlipperScripts.path("Test", "a.js")
        FlipperScripts.send(client, path, script)
        device.files["/ext/apps/Main"] = null
        device.files["/ext/apps/Main/js_app.fap"] = ByteArray(4)
        device.runner = "/ext/apps/Main/js_app.fap"
        assertEquals(Launch.OPENED, FlipperScripts.run(client, path))
        assertTrue(FlipperScripts.close(client))
        device.runner = null
        assertEquals(Launch.BY_HAND, FlipperScripts.run(client, path))
        assertTrue(device.started.isEmpty())
    }

    @Test
    fun refusesToRunOverAnotherAppOrWithoutTheFile() {
        val path = FlipperScripts.path("Test", "a.js")
        assertEquals(RpcProblem.MISSING, assertThrows(FlipperException::class.java) { FlipperScripts.run(client, path) }.problem)
        FlipperScripts.send(client, path, script)
        client.startApp("Snake")
        assertEquals(RpcProblem.APP_RUNNING, assertThrows(FlipperException::class.java) { FlipperScripts.run(client, path) }.problem)
        assertTrue(FlipperScripts.close(client))
        assertEquals(listOf(FlipperKey.BACK), device.pressed)
    }

    @Test
    fun picturesOfTheScreenArriveWhileOtherRequestsGoOn() {
        val frames = LinkedBlockingQueue<ScreenFrame>()
        client.onScreen = { frames += it }
        client.showScreen()
        val f = frames.poll(5, TimeUnit.SECONDS)!!
        assertTrue(f.dark(0, 0) && f.dark(127, 63) && f.dark(40, 0))
        assertFalse(f.dark(64, 32))
        client.startApp("Snake")
        client.press(FlipperKey.OK)
        assertTrue(generateSequence { frames.poll(5, TimeUnit.SECONDS) }.first { it.dark(64, 32) }.width == 128)
        // Asking twice on the same connection is harmless.
        client.showScreen()
        client.hideScreen()
        assertEquals(listOf(FlipperKey.OK), device.pressed)
    }

    @Test
    fun framesTurnWithTheFlipper() {
        // One dark point at column 10, row 3.
        val data = ByteArray(1024).also { it[10] = 8 }
        assertTrue(ScreenFrame(data, 0).dark(10, 3))
        assertTrue(ScreenFrame(data, 1).dark(117, 60))
        for (o in 2..3) {
            val f = ScreenFrame(data, o)
            assertEquals(64 to 128, f.width to f.height)
            assertEquals(1, (0 until 64).sumOf { x -> (0 until 128).count { y -> f.dark(x, y) } })
        }
    }
}
