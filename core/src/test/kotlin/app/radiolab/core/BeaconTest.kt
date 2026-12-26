package app.radiolab.core

import app.radiolab.core.ble.*
import org.junit.Assert.*
import org.junit.Test

class BeaconTest {
    private fun hex(s: String) = Bytes.parseHex(s)!!
    private fun DecodedBeacon.value(name: String) = measurements.first { it.name == name }

    private fun assertCovers(raw: ByteArray, fields: List<ByteField>) {
        for (f in fields) assertTrue("${f.name} runs past the packet", f.offset >= 0 && f.offset + f.length <= raw.size)
        fields.sortedBy { it.offset }.zipWithNext().forEach { (a, b) -> assertTrue("${a.name} and ${b.name} overlap", a.offset + a.length <= b.offset) }
    }

    /** Packet as the scanner sees it: flags, service data and name, in the order used by the Flipper app. */
    private fun flipperV2(service: String): ByteArray {
        val d = hex(service)
        val name = "FZ BTH2".toByteArray()
        return hex("02 01 06") + byteArrayOf((d.size + 3).toByte(), 0x16, 0xD2.toByte(), 0xFC.toByte()) + d + byteArrayOf((name.size + 1).toByte(), 0x09) + name
    }

    @Test fun `real capture from a Flipper Zero running BLE Beacon`() {
        val raw = flipperV2("4001620CBC0E431800020C08023606")
        assertEquals(31, raw.size)
        val p = AdParser.parse(raw)
        assertEquals("FZ BTH2", p.name)
        val b = BeaconDecoder.decode(p)!!
        assertEquals(BeaconFormat.BTHOME_V2, b.format)
        assertTrue(b.fromFlipper)
        // Measurements stay in the order received and the two 0x02 fields do not overwrite each other.
        assertEquals(listOf("Batteria", "Tensione", "Corrente", "Temperatura 1", "Temperatura 2"), b.measurements.map { it.name })
        b.measurements.map { it.value }.zip(listOf(98.0, 3.772, 0.024, 20.60, 15.90)).forEach { (a, e) -> assertEquals(e, a, 1e-9) }
        assertEquals(listOf("%", "V", "A", "°C", "°C"), b.measurements.map { it.unit })
        assertTrue(b.measurements.all { it.origin == Origin.MEASURED })
        assertTrue(b.fields.all { it.explanation.isNotBlank() })
        // The current is an absolute value: the Flipper app drops the sign, so charging and discharging look the same.
        assertTrue(b.notes.any { it.contains("valore assoluto") })
    }

    @Test fun `diff of two consecutive real captures`() {
        val d = PacketDiff.between(flipperV2("4001620CBC0E431800020208023606"), flipperV2("4001620CBC0E431800020C08023606"))
        assertTrue(d.sameLayout)
        assertEquals(1, d.changedOffsets.size)
        val c = d.changes.single()
        assertEquals("Temperatura 1", c.name)
        assertEquals("20,50 °C", c.before)
        assertEquals("20,60 °C", c.after)
        // The changed byte is the least significant one of the first temperature field.
        assertEquals(d.after.first { it.name == "Temperatura 1" }.offset, d.changedOffsets.single())
        assertTrue(PacketDiff.between(flipperV2("400162"), flipperV2("400162")).changes.isEmpty())
    }

    @Test fun `advertised service UUIDs`() {
        val p = AdParser.parse(hex("02 01 06 05 03 1A 18 0F 18"))
        assertEquals(listOf(KnownUuids.full(0x181A), KnownUuids.full(0x180F)), p.serviceUuids)
        val long = "52000100-5261-4469-6f4c-61622d656475"
        val bytes = Bytes.parseHex(long.replace("-", ""))!!.reversedArray()
        assertEquals(listOf(long), AdParser.parse(byteArrayOf(17, 0x07) + bytes).serviceUuids)
    }

    @Test fun `diff of packets with different structures`() {
        val d = PacketDiff.between(FlipperPackets.bthome(true), FlipperPackets.eddystone())
        assertFalse(d.sameLayout)
        assertTrue(d.changedOffsets.isNotEmpty())
        val r = java.util.Random(5)
        repeat(3000) { PacketDiff.between(ByteArray(r.nextInt(32)).also { r.nextBytes(it) }, ByteArray(r.nextInt(32)).also { r.nextBytes(it) }) }
    }

    @Test fun `RSSI 127 means missing data`() {
        assertNull(Rssi.orNull(127))
        assertEquals(-61, Rssi.orNull(-61))
        assertEquals(0, Rssi.orNull(0))
    }

    @Test fun `AD structure, name and padding`() {
        val p = AdParser.parse(hex("02 01 06 05 09 54 65 73 74 00 00 00"))
        assertNull(p.error)
        assertEquals(listOf(0x01, 0x09), p.structures.map { it.type })
        assertEquals("Test", p.name)
        assertEquals(3, p.structures[1].offset)
        assertCovers(p.raw, AdParser.describe(p))
    }

    @Test fun `malformed packets do not throw`() {
        assertNotNull(AdParser.parse(hex("02 01 06 1F 09 54")).error)
        assertNotNull(AdParser.parse(hex("05")).error)
        assertEquals(0, AdParser.parse(ByteArray(0)).structures.size)
        val r = java.util.Random(1)
        repeat(20_000) {
            val raw = ByteArray(r.nextInt(40)).also { b -> r.nextBytes(b) }
            val p = AdParser.parse(raw)
            AdParser.describe(p); BeaconDecoder.decode(p)
        }
        // Valid packets that are truncated or altered at one point must not break anything either.
        for ((_, raw) in FlipperPackets.all()) for (i in raw.indices) {
            BeaconDecoder.decode(raw.copyOf(i))
            for (v in listOf(0, 1, 0x7F, 0xFF)) BeaconDecoder.decode(raw.copyOf().also { it[i] = v.toByte() })
        }
    }

    @Test fun `official BTHome V2 example`() {
        // bthome.io/format: temperature 25.06 °C and humidity 50.55 %.
        val b = BeaconDecoder.decode(hex("02 01 06 0A 16 D2 FC 40 02 CA 09 03 BF 13"))!!
        assertEquals(BeaconFormat.BTHOME_V2, b.format)
        assertEquals(25.06, b.value("Temperatura").value, 1e-9)
        assertEquals(50.55, b.value("Umidità").value, 1e-9)
        assertEquals("25,06 °C", b.value("Temperatura").formatted)
        assertTrue(b.notes.isEmpty()); assertFalse(b.fromFlipper)
    }

    @Test fun `BTHome V2 - negatives, states, unknown objects and encryption`() {
        val b = BeaconDecoder.decode(hex("0C 16 D2 FC 40 02 0C FE 21 01 2D 00 F9"))!!
        assertEquals(-5.0, b.value("Temperatura").value, 1e-9)
        assertEquals(1.0, b.value("Movimento").value, 0.0)
        assertTrue(b.notes.any { it.contains("0xF9") })
        val c = BeaconDecoder.decode(hex("08 16 D2 FC 41 A4 72 66 C9"))!!
        assertTrue(c.measurements.isEmpty()); assertTrue(c.notes.single().contains("cifrato"))
    }

    @Test fun `strict BTHome V1`() {
        val b = BeaconDecoder.decode(hex("02 01 06 0B 16 1C 18 23 02 C4 09 03 03 BF 13"))!!
        assertEquals(BeaconFormat.BTHOME_V1, b.format)
        assertEquals(25.0, b.value("Temperatura").value, 1e-9)
        assertEquals(50.55, b.value("Umidità").value, 1e-9)
        assertTrue(b.notes.isEmpty())
    }

    @Test fun `Eddystone TLM as specified`() {
        val b = BeaconDecoder.decode(hex("03 03 AA FE 11 16 AA FE 20 00 0B B8 15 80 00 00 01 00 00 00 03 E8"))!!
        assertEquals(3.0, b.value("Tensione batteria").value, 1e-9)
        assertEquals(21.5, b.value("Temperatura").value, 1e-9)
        assertEquals(256.0, b.value("Advertising inviati").value, 0.0)
        assertEquals(100.0, b.value("Tempo di attività").value, 1e-9)
        assertFalse(b.fromFlipper)
    }

    @Test fun `iBeacon as specified`() {
        val b = BeaconDecoder.decode(hex("02 01 06 1A FF 4C 00 02 15 E2 C5 6D B5 DF FB 48 D2 B0 60 D0 F5 A7 10 96 E0 00 01 00 02 C5"))!!
        assertEquals("E2C56DB5-DFFB-48D2-B060-D0F5A71096E0", b.fields.first { it.name == "UUID" }.value)
        assertTrue(b.fields.first { it.name == "Major" }.value.startsWith("1 "))
        assertTrue(b.fields.first { it.name == "Minor" }.value.startsWith("2 "))
        assertEquals(-59.0, b.measurements.single().value, 0.0)
    }

    @Test fun `original and pvvx ATC1441`() {
        val a = BeaconDecoder.decode(hex("10 16 1A 18 A4 C1 38 01 02 03 00 E7 2D 5A 0B 9F 07"))!!
        assertEquals(BeaconFormat.ATC1441, a.format)
        assertEquals(23.1, a.value("Temperatura").value, 1e-9)
        assertEquals(45.0, a.value("Umidità").value, 0.0)
        assertEquals(Origin.MEASURED, a.value("Umidità").origin)
        assertEquals(2.975, a.value("Tensione batteria").value, 1e-9)
        val p = BeaconDecoder.decode(hex("12 16 1A 18 03 02 01 38 C1 A4 06 09 94 11 9F 0B 5A 07 04"))!!
        assertEquals(BeaconFormat.PVVX, p.format)
        assertEquals(23.10, p.value("Temperatura").value, 1e-9)
        assertEquals(45.0, p.value("Umidità").value, 1e-9)
    }

    @Test fun `all Flipper app packets fit in 31 bytes and are recognised`() {
        for ((name, raw) in FlipperPackets.all()) {
            assertTrue("$name: ${raw.size} bytes", raw.size <= 31)
            val p = AdParser.parse(raw)
            assertNull(name, p.error)
            val b = BeaconDecoder.decode(p)
            assertNotNull(name, b)
            assertTrue(name, b!!.fromFlipper)
            assertCovers(raw, b.fields)
        }
    }

    @Test fun `Flipper app measurements are read with the right byte order`() {
        for (raw in listOf(FlipperPackets.bthome(true), FlipperPackets.bthome(false))) {
            val b = BeaconDecoder.decode(raw)!!
            assertEquals(87.0, b.value("Batteria").value, 0.0)
            assertEquals(4.102, b.value("Tensione").value, 1e-9)
            assertEquals(0.023, b.value("Corrente").value, 1e-9)
            assertEquals(27.43, b.value("Temperatura 1").value, 1e-9)
            assertEquals(29.0, b.value("Temperatura 2").value, 1e-9)
            assertTrue(b.measurements.all { it.origin == Origin.MEASURED })
            assertTrue(b.notes.isNotEmpty())
        }
        val e = BeaconDecoder.decode(FlipperPackets.eddystone())!!
        assertEquals(4.102, e.value("Tensione batteria").value, 1e-9)
        assertEquals(27.0, e.value("Temperatura").value, 1e-9)
        assertEquals(84.0, e.value("Tempo di attività").value, 0.0)
        assertEquals(Origin.SIMULATED, e.value("Tempo di attività").origin)
        val a = BeaconDecoder.decode(FlipperPackets.atc())!!
        assertEquals(27.4, a.value("Temperatura").value, 1e-9)
        assertEquals(4.102, a.value("Tensione batteria").value, 1e-9)
        assertEquals(Origin.SIMULATED, a.value("Umidità").origin)
        assertEquals(Origin.MEASURED, a.value("Batteria").origin)
        val m = BeaconDecoder.decode(FlipperPackets.miBeacon())!!
        assertEquals(27.0, m.value("Temperatura").value, 0.0)
        assertEquals(Origin.SIMULATED, m.value("Umidità").origin)
        val i = BeaconDecoder.decode(FlipperPackets.iBeacon(true))!!
        assertTrue(i.fields.first { it.name == "Major" }.value.contains("CAFA"))
        assertTrue(i.measurements.all { it.origin == Origin.SIMULATED })
        assertEquals(4.102, BeaconDecoder.decode(FlipperPackets.oepl())!!.value("Tensione batteria").value, 1e-9)
    }

    @Test fun `what the phone transmits is read back unchanged`() {
        val v = BeaconValues(-3.25, 61.5, 77, 2950, 9, 12.5)
        for (f in BeaconEncoder.SUPPORTED) {
            val raw = BeaconEncoder.encode(f, v).toAdvertisement()
            assertTrue(f.label, raw.size <= 31)
            val b = BeaconDecoder.decode(raw)!!
            assertEquals(f, b.format)
            assertTrue("${f.label}: ${b.notes}", b.notes.isEmpty())
            b.measurements.firstOrNull { it.name == "Temperatura" }?.let { assertEquals(f.label, -3.25, it.value, 0.051) }
        }
    }

    @Test fun `distance from the model`() {
        assertEquals(1.0, BeaconDecoder.estimateDistance(-59.0, -59.0), 1e-12)
        assertEquals(10.0, BeaconDecoder.estimateDistance(-79.0, -59.0), 1e-9)
    }

    @Test fun `byte conversions`() {
        assertEquals(-2, Bytes.s16le(hex("FE FF"), 0))
        assertEquals(-1L, Bytes.signedLe(hex("FF FF FF"), 0, 3))
        assertEquals(4294967295L, Bytes.u32be(hex("FF FF FF FF"), 0))
        assertEquals("00000110", Bytes.binary(0x06.toByte()))
        assertNull(Bytes.parseHex("ABC")); assertNull(Bytes.parseHex("GG"))
        assertArrayEquals(byteArrayOf(0x0A, 0x0B), Bytes.parseHex("0x0A:0b"))
        assertEquals("Battery Level", KnownUuids.describe("00002a19-0000-1000-8000-00805f9b34fb"))
    }
}
