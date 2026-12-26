package app.radiolab.core.devices

import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.code.Example
import app.radiolab.core.python.PythonEvent
import app.radiolab.core.python.PythonSession
import app.radiolab.core.python.RunMode
import app.radiolab.core.python.RunOutcome
import app.radiolab.core.python.RunRequest
import app.radiolab.core.python.computerPython
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Real Python programs that use `ble`, `flipper`, `devices` and `archive`, with a simulated radio and Flipper. */
class DeviceProgramsTest {
    @get:Rule val folder = TemporaryFolder()

    private val python: String? = System.getenv("RADIOLAB_PYTHON")
    private val radio = SimulatedRadio()
    private val user = ScriptedUser()
    private val archive = MemoryArchive()
    private val functions = DeviceFunctions(radio, user, archive)
    private val events = LinkedBlockingQueue<PythonEvent>()
    private lateinit var session: PythonSession

    @Before fun start() {
        assumeTrue(python != null)
        session = PythonSession(computerPython(python!!), functions, graceMillis = 1500) { events += it }
    }

    @After fun end() { if (python != null) session.shutdown() }

    private fun begin(code: String, mode: RunMode = RunMode.FILE, timeout: Int? = null) =
        session.run(RunRequest(mode, code.trimIndent(), folder.root.path, folder.root.path + "/main.py", timeout, cell = "a", count = 1))

    private fun finish(): Pair<String, PythonEvent.Finished> {
        val out = StringBuilder()
        while (true) when (val e = events.poll(30, TimeUnit.SECONDS) ?: error("Nothing after: $out")) {
            is PythonEvent.Output -> out.append(e.text)
            is PythonEvent.Value -> out.append(e.text).append('\n')
            is PythonEvent.Failure -> out.append(e.text)
            is PythonEvent.Finished -> return out.toString().trim() to e
            else -> Unit
        }
    }

    private fun run(code: String, mode: RunMode = RunMode.FILE): String {
        begin(code, mode)
        val (out, end) = finish()
        assertEquals(out, RunOutcome.DONE, end.outcome)
        return out
    }

    private fun quiet() {
        val limit = System.nanoTime() + 3_000_000_000
        while (radio.listeners.get() > 0 && System.nanoTime() < limit) Thread.sleep(10)
        assertEquals("somebody is still listening", 0, radio.listeners.get())
    }

    @Test fun theExampleOfTheRequestWorks() {
        val out = run(
            """
            import numpy as np
            from radiolab import ble, plot
            rssi = ble.record_rssi(device="FZ BTH2", duration=1)
            print(np.mean(rssi) < -49, np.std(rssi) < 2, rssi.missing > 0, len(rssi) > 20, rssi.time[-1] < 1.2, np.isnan(rssi.rssi).any())
            plot.histogram(rssi)
            plot.line(rssi)
            d = ble.device("fz bth2")
            print(d.name, d.rssi, d.services, d.parse().format)
            with ble.connect("My Flipper") as c:
                battery = c.read(service="180F", characteristic="2A19")
                print(battery[0], c.read("2A28").decode(), c.mtu, c.rssi())
            """,
        )
        val lines = out.lines()
        assertEquals("True True True True True False", lines[0])
        assertTrue(lines[1], lines[1].startsWith("FZ BTH2 -5") && lines[1].endsWith("BTHome V2"))
        assertEquals("87 8b29aaa1 420 0 28-11-2026 517 -48.0", lines[2])
        // Listening and connecting to one's own device ask nothing.
        assertEquals(emptyList<String>(), user.asked)
        quiet()
    }

    @Test fun unknownDevicesNeedTheUser() {
        user.answer = { it.kind != AccessKind.CONNECT }
        val out = run(
            """
            from radiolab import ble
            from radiolab_host.bridge import BridgeError
            for name in ("FZ BTH2", "Twin", "Nobody"):
                try:
                    ble.connect(name, timeout=1)
                except BridgeError as e:
                    print(e.code, e)
            """,
        )
        assertEquals(listOf("not_allowed", "ambiguous", "not_found"), out.lines().map { it.substringBefore(' ') })
        assertEquals(listOf("CONNECT"), user.asked)
        assertTrue(radio.connections.isEmpty())
    }

    @Test fun aYesLastsUntilTheProgramEnds() {
        val code = """
            from radiolab import ble
            c = ble.connect("My Flipper")
            c.write("19ed82ae-ed21-4c9d-4145-228e62fe0000", b"\x04\x08\x01\x2a\x00")
            c.write("19ed82ae-ed21-4c9d-4145-228e62fe0000", "04 08 01 2a 00", response=False)
            """
        run(code)
        assertEquals(1, user.asked.size)
        // Cells and console lines go on using what the program left open.
        assertEquals("87", run("c.read('2A19')[0]", RunMode.CONSOLE))
        run(code)
        assertEquals(2, user.asked.size)
        user.answer = { false }
        begin(code)
        assertTrue(finish().first.contains("The user did not allow it"))
    }

    @Test fun streamsWorkWithForAndAsyncFor() {
        val out = run(
            """
            import asyncio
            from radiolab import ble
            seen = [p.address for _, p in zip(range(30), ble.stream("FZ BTH2"))]
            print(set(seen), len(seen))

            async def listen(name):
                n = 0
                async for p in ble.aio.stream(name, duration=0.5):
                    n += 1
                return n

            async def main():
                a, b, r = await asyncio.gather(listen("FZ BTH2"), listen(None), ble.aio.record_rssi("My Flipper", 0.5))
                print(a > 10, b > 2 * a, r.rssi.mean())
                async with await ble.aio.connect("My Flipper") as c:
                    print((await c.read("2A19"))[0])
            asyncio.run(main())
            print(len(ble.scan(0.3)), ble.scan(0.3)[0].name)
            """,
        )
        assertEquals("{'4C:FF:12:00:00:01'} 30\nTrue True -48.0\n87\n4 My Flipper", out)
        quiet()
    }

    @Test fun cellsMayAwaitWithoutAFunction() {
        assertEquals("87\n3", run("from radiolab import ble\nc = await ble.aio.connect('My Flipper')\nprint((await c.read('2A19'))[0])\n1 + 2", RunMode.CELL))
        assertEquals("[-48.0]", run("[p.rssi async for p in ble.stream('My Flipper', 0.3)][:1]", RunMode.CELL))
    }

    @Test fun stopFreesTheRadioWhereverTheProgramIs() {
        val waits = listOf(
            "print('go')\nfor p in ble.stream():\n    pass",
            "print('go')\nble.record_rssi('FZ BTH2', 60)",
            "print('go')\nble.device('Nobody', timeout=60)",
            "import asyncio\nprint('go')\nasync def f():\n    async for p in ble.stream():\n        pass\nasyncio.run(f())",
            "import asyncio\nprint('go')\nasyncio.run(ble.aio.device('Nobody', 60))",
            "import asyncio\nprint('go')\nasyncio.run(asyncio.sleep(60))",
        )
        for (w in waits) {
            begin("from radiolab import ble\n$w")
            while (events.poll(20, TimeUnit.SECONDS) !is PythonEvent.Output) Unit
            Thread.sleep(200)
            session.stop()
            val (out, end) = finish()
            assertEquals("$w\n$out after ${end.seconds} s", RunOutcome.STOPPED, end.outcome)
            assertFalse(w, end.processEnded)
        }
        // What a program leaves open is closed when the next one starts.
        run("print(1)")
        quiet()
    }

    @Test fun aRadioThatIsOffIsExplained() {
        radio.ready = false
        begin("from radiolab import ble\nble.scan(1)")
        assertTrue(finish().first.contains("Bluetooth is off"))
        radio.ready = true
        radio.stopAfter = 5
        assertEquals("Bluetooth was turned off True", run("from radiolab import ble\nr = ble.record_rssi('FZ BTH2', 20)\nprint(r.ended, len(r) > 0)"))
    }

    @Test fun waitingForTheUserDoesNotCount() {
        user.answer = { Thread.sleep(1500); true }
        begin("from radiolab import ble\nble.connect('FZ BTH2')\nprint('ok')", timeout = 1)
        assertEquals("ok" to RunOutcome.DONE, finish().let { it.first to it.second.outcome })
    }

    @Test fun theFlipperIsReadAndWritten() {
        val out = run(
            """
            from radiolab import flipper
            with flipper.connect() as d:
                print(d.name, d.info()["firmware_version"], d.rpc_version(), d.battery().level, d.battery().voltage, d.battery().charging)
                print(d.storage.info().free, [(f.name, f.size) for f in d.storage.list("/ext/apps/Scripts")])
                print(d.ping(b"abc"), d.storage.read_text("/ext/apps/Scripts/hello.js"))
                steps = []
                d.storage.write("/ext/new.bin", bytes(5000), progress=lambda done, total: steps.append(done))
                print(steps[-1], d.storage.stat("/ext/new.bin").size)
                d.storage.write("/ext/new.bin", "again")
                d.storage.delete("/ext/new.bin")
                print(d.storage.exists("/ext/new.bin"))
                d.start_app("JS Runner", "/ext/apps/Scripts/hello.js")
                print(d.app_running())
                try:
                    d.storage.write("/ext/apps/Scripts/hello.js", "x")
                except flipper.FlipperError as e:
                    print(e.code)
                d.storage.write("/ext/apps/Scripts/hello.js", "x", overwrite=True)
                d.storage.delete("/ext/apps/Scripts/hello.js")
            """,
        )
        assertEquals(
            listOf(
                "My Flipper 420 (0, 26) 87.0 4.085 False", "15100000000 [('hello.js', 15)]", "b'abc' print(\"hello\");",
                "5000 5000", "False", "True", "exists",
            ),
            out.lines(),
        )
        // The program's own file needed one yes; the user's file one for each change.
        assertEquals(
            listOf("CREATE /ext/new.bin", "START JS Runner /ext/apps/Scripts/hello.js", "REPLACE /ext/apps/Scripts/hello.js", "DELETE /ext/apps/Scripts/hello.js"),
            user.asked,
        )
        assertFalse(radio.flipper.open)
        assertEquals(listOf(radio.flipper.address to true), radio.connections)
    }

    @Test fun stopInterruptsATransferAndLeavesNoPieces() {
        radio.flipper.files["/ext/big"] = ByteArray(3_000_000)
        begin("from radiolab import flipper\nd = flipper.connect()\nprint('go')\nwhile True:\n    d.storage.write('/ext/copy', bytes(400_000))")
        while (events.poll(20, TimeUnit.SECONDS) !is PythonEvent.Output) Unit
        Thread.sleep(150)
        session.stop()
        assertEquals(RunOutcome.STOPPED, finish().second.outcome)
        Thread.sleep(500)
        assertFalse("/ext/copy.part" in radio.flipper.files)
        assertEquals("(0, 26)", run("d.rpc_version()", RunMode.CONSOLE))
    }

    @Test fun theArchiveGoesBothWays() {
        archive.all += SavedData("session-1", "RSSI", "Beacon", "", 5, true, "{\"distance_m\": 2.0}", "time_s,rssi_dbm\n0,-50\n0.1,\n0.2,-52\n")
        val out = run(
            """
            import numpy as np
            from radiolab import archive, stats, widgets
            a = archive.load("session-1")
            print(a.rssi, a.distance[0], a.measured)
            archive.save("Model", measured=False, parameters={"n": 2}, distance_m=[1, 2, 4], rssi_dbm=[-50.0, -56, np.nan])
            b = archive.load("Model")
            print(b.rssi, b.parameters, b.measured, len(archive.items()))
            j = archive.join(a, b)
            print(len(j), list(j.columns), round(stats.fit_path_loss(j.distance, j.rssi).exponent, 1))
            print(widgets.Device(flipper=True).names)
            """,
        )
        assertEquals("[-50.  nan -52.] 2.0 True\n[-50. -56.  nan] {'n': 2} False 2\n6 ['rssi_dbm', 'distance_m'] 0.9\n['My Flipper']", out)
    }

    @Test fun theAppFindsAFlipperAlreadyInUse() {
        val hub = app.radiolab.core.flipper.FlipperHub(radio)
        val a = hub.acquire(radio.flipper.address, "screen")
        val b = hub.acquire(radio.flipper.address, "program")
        assertTrue(a === b)
        assertEquals(1, radio.connections.size)
        hub.release(radio.flipper.address, "program")
        assertArrayEquals(byteArrayOf(1), a.ping(byteArrayOf(1)))
        hub.release(radio.flipper.address, "screen")
        assertFalse(a.open)
    }

    @Test fun theExamplesWithDevicesRunInBothLanguages() {
        user.pick = "4C:FF:12:00:00:01"
        for (language in Language.entries) for (example in Example.entries.filter { it.needsDevice }) {
            val out = run(I18n.within(language) { example.program }.replace("DURATION = 30", "DURATION = 1"))
            if (System.getenv("SHOW_EXAMPLES") != null) println("== $example ${language.code}\n$out")
            assertTrue(out, out.isNotBlank())
        }
        assertEquals(2, archive.all.size)
        assertTrue(archive.all.all { it.measured })
        assertEquals("nothing is written on the devices", emptyList<String>(), user.asked.toList())
        quiet()
    }
}
