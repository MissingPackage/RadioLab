package app.radiolab.core.flipper

import app.radiolab.core.ble.LinkException
import app.radiolab.core.ble.Uuids
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Everything here talks to a simulated Flipper: see [SimulatedFlipper]. */
class FlipperClientTest {
    private val device = SimulatedFlipper()
    private fun client(d: SimulatedFlipper = device, patience: Long = 5) = FlipperClient(SerialServicePort(d, 3), patience)

    private fun hex(s: String) = s.split(' ').map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun messagesAreWrittenAsTheOfficialEncoderDoes() {
        // Checked by hand against the wire format: length, then field 1 (id) and field 5 (ping), empty but present.
        assertArrayEquals(hex("04 08 01 2a 00"), RpcMessage(1, 0, false, RpcTag.PING, ByteArray(0)).encode())
        // Id 300 takes two bytes; field 7 (list) holds the path in its field 1.
        assertArrayEquals(hex("0b 08 ac 02 3a 06 0a 04 2f 65 78 74"), RpcMessage(300, 0, false, RpcTag.LIST, ProtoWriter().text(1, "/ext").toByteArray()).encode())
        // Status 17 and has_next.
        assertArrayEquals(hex("08 08 01 10 11 18 01 22 00"), RpcMessage(1, 17, true, RpcTag.EMPTY, ByteArray(0)).encode())
    }

    @Test
    fun messagesSurviveAnySplitting() {
        val list = List(40) { RpcMessage(it.toLong(), it % 20, it % 3 == 0, RpcTag.READ_ANSWER, Random(it).nextBytes(it * 13)) }
        val stream = list.fold(ByteArray(0)) { a, m -> a + m.encode() }
        for (seed in 0..20) {
            val r = Random(seed)
            val a = RpcAssembler()
            val out = ArrayList<RpcMessage>()
            var at = 0
            while (at < stream.size) {
                val n = minOf(r.nextInt(1, if (seed == 0) 2 else 600), stream.size - at)
                out += a.feed(stream.copyOfRange(at, at + n))
                at += n
            }
            assertEquals(list.size, out.size)
            for ((x, y) in list.zip(out)) {
                assertEquals(listOf(x.id, x.status, x.hasNext, x.tag), listOf(y.id, y.status, y.hasNext, y.tag))
                assertArrayEquals(x.body, y.body)
            }
        }
    }

    @Test
    fun brokenStreamsAreRefused() {
        assertThrows(ProtoException::class.java) { RpcAssembler().feed(hex("ff ff ff ff ff 01")) }
        assertThrows(ProtoException::class.java) { RpcAssembler().feed(hex("ff ff ff 7f")) }
        assertThrows(ProtoException::class.java) { ProtoFields.read(hex("0a 05 01")) }
        assertThrows(ProtoException::class.java) { ProtoFields.read(hex("08 80")) }
        assertThrows(ProtoException::class.java) { ProtoFields.read(hex("0b")) }
    }

    @Test
    fun numbersOfAnySizeAreKept() {
        for (n in listOf(1L, 127, 128, 16_383, 16_384, 15_900_000_000, Long.MAX_VALUE, -1)) assertEquals(n, ProtoFields.read(ProtoWriter().number(3, n).toByteArray()).number(3))
    }

    @Test
    fun theCreditIsBigEndian() {
        assertEquals(1024, SerialServicePort.credit(hex("00 00 04 00")))
        assertNull(SerialServicePort.credit(hex("04 00")))
    }

    @Test
    fun uuidsAreCompletedFromTheShortForm() {
        assertEquals("0000180f-0000-1000-8000-00805f9b34fb", Uuids.full("180F"))
        assertEquals("0000180f-0000-1000-8000-00805f9b34fb", Uuids.full("0x180f"))
        assertEquals(SerialServicePort.RX, Uuids.full(SerialServicePort.RX.uppercase()))
    }

    @Test
    fun theDeviceDescribesItself() {
        val c = client()
        assertArrayEquals(byteArrayOf(1, 2, 3), c.ping(byteArrayOf(1, 2, 3)))
        assertEquals(0 to 26, c.version())
        assertEquals("Flipper Zero", c.info()["hardware_model"])
        assertEquals("87", c.power()["charge_level"])
        assertEquals(15_100_000_000, c.space("/ext").free)
        assertFalse(c.appIsRunning())
    }

    @Test
    fun foldersAreListedAcrossSeveralMessages() {
        for (i in 0 until 30) device.files["/ext/apps/f%02d.txt".format(i)] = ByteArray(i)
        val list = client().list("/ext/apps")
        assertEquals(31, list.size)
        assertTrue(list.first { it.name == "Scripts" }.folder)
        assertEquals(29, list.first { it.name == "f29.txt" }.size)
        device.files["/ext/empty"] = null
        assertEquals(0, client().list("/ext/empty").size)
    }

    @Test
    fun filesGoBackAndForthWithoutOverflowingTheBuffer() {
        for (mtu in listOf(23, 185, 247, 517)) {
            val d = SimulatedFlipper(mtu)
            val c = client(d)
            for (size in listOf(0, 1, 511, 512, 513, 1024, 20_011)) {
                val data = Random(size).nextBytes(size)
                val seen = ArrayList<Long>()
                c.write("/ext/data.bin", data) { done, _ -> seen.add(done) }
                assertArrayEquals(data, d.files["/ext/data.bin"])
                assertEquals(size.toLong(), seen.last())
                assertEquals(seen.sorted(), seen)
                assertArrayEquals(data, c.read("/ext/data.bin"))
            }
            assertFalse(d.overflowed)
            assertTrue(d.deepest <= 1024)
            assertFalse("/ext/data.bin.part" in d.files)
        }
    }

    @Test
    fun aDamagedOrCancelledWriteLeavesTheOldFile() {
        val old = "old".toByteArray()
        device.files["/ext/a.txt"] = old
        val c = client()
        device.damageWrites = true
        assertEquals("damaged", assertThrows(FlipperException::class.java) { c.write("/ext/a.txt", ByteArray(3000)) }.code)
        device.damageWrites = false
        assertEquals("cancelled", assertThrows(FlipperException::class.java) { c.write("/ext/a.txt", ByteArray(30_000)) { done, _ -> done < 5000 } }.code)
        assertArrayEquals(old, device.files["/ext/a.txt"])
        assertFalse("/ext/a.txt.part" in device.files)
        // The link still works.
        c.write("/ext/a.txt", byteArrayOf(9))
        assertArrayEquals(byteArrayOf(9), device.files["/ext/a.txt"])
    }

    @Test
    fun aCancelledReadDoesNotDisturbTheNextRequest() {
        device.files["/ext/big"] = ByteArray(50_000)
        val c = client()
        assertEquals("cancelled", assertThrows(FlipperException::class.java) { c.read("/ext/big") { done, _ -> done < 2000 } }.code)
        assertEquals(0 to 26, c.version())
    }

    @Test
    fun problemsHaveACode() {
        val c = client()
        assertEquals("not_found", assertThrows(FlipperException::class.java) { c.read("/ext/none") }.code)
        assertEquals("not_found", assertThrows(FlipperException::class.java) { c.write("/ext/none/a.txt", ByteArray(20_000)) }.code)
        assertEquals("bad_name", assertThrows(FlipperException::class.java) { c.write("/ext/perché.txt", ByteArray(1)) }.code)
        assertEquals("not_empty", assertThrows(FlipperException::class.java) { c.delete("/ext/apps") }.code)
        assertNull(c.stat("/ext/none"))
        c.startApp("JS Runner", "/ext/apps/Scripts/hello.js")
        assertEquals(listOf("JS Runner" to "/ext/apps/Scripts/hello.js"), device.started)
        assertEquals("busy", assertThrows(FlipperException::class.java) { c.startApp("Snake") }.code)
    }

    @Test
    fun foldersAreCreatedWithTheirParents() {
        val c = client()
        c.makeFolders("/ext/apps_data/radiolab/results")
        c.makeFolders("/ext/apps_data/radiolab/results")
        assertTrue("/ext/apps_data/radiolab/results" in device.files)
        c.delete("/ext/apps_data", recursive = true)
        assertFalse("/ext/apps_data/radiolab" in device.files)
        c.rename("/ext/apps/Scripts/hello.js", "/ext/hi.js")
        assertTrue(c.stat("/ext/hi.js")!!.size > 0)
    }

    @Test
    fun silenceAndDisconnectionEndTheWait() {
        val quiet = setOf(RpcTag.PING)
        assertEquals("timeout", assertThrows(FlipperException::class.java) { client(SimulatedFlipper(mute = quiet), patience = 1).ping() }.code)
        val d = SimulatedFlipper(mute = quiet)
        val c = client(d, patience = 10)
        Thread { Thread.sleep(100); d.drop("Connection lost") }.start()
        assertEquals(LinkException.LOST, assertThrows(LinkException::class.java) { c.ping() }.code)
        assertThrows(LinkException::class.java) { c.version() }
        assertFalse(c.open)
    }

    @Test
    fun aDeviceThatStopsReceivingIsNoticed() {
        val d = object : app.radiolab.core.ble.BleConnection by SimulatedFlipper() {
            override fun write(id: Int, data: ByteArray, response: Boolean) = Unit
        }
        assertEquals(LinkException.TIMEOUT, assertThrows(LinkException::class.java) { SerialServicePort(d, 1).apply { listen({}, {}) }.send(ByteArray(2000)) }.code)
    }

    @Test
    fun otherDevicesAreRecognised() {
        val d = object : app.radiolab.core.ble.BleConnection by SimulatedFlipper() {
            override val characteristics = emptyList<app.radiolab.core.ble.RemoteCharacteristic>()
            override fun find(service: String, characteristic: String) = null
        }
        assertEquals("not_a_flipper", assertThrows(FlipperException::class.java) { SerialServicePort(d) }.code)
    }
}
