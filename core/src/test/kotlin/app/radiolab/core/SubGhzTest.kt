package app.radiolab.core

import app.radiolab.core.subghz.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Random

class SubGhzTest {
    private val sample = """
        Filetype: Flipper SubGhz RAW File
        Version: 1
        Frequency: 433920000
        Preset: FuriHalSubGhzPresetOok650Async
        Protocol: RAW
        RAW_Data: 361 -1060 1052 -368 -200 350
        RAW_Data: 100 -10000 x 0 355 -1055
    """.trimIndent()

    @Test fun `reads a RAW file`() {
        val f = SubParser.parse(sample.replace("\n", "\r\n"))
        assertEquals(433_920_000L, f.frequency)
        assertEquals("RAW", f.protocol)
        assertTrue(f.isRaw)
        // Consecutive durations of the same sign are merged: −368 and −200, then 350 and 100 across two lines.
        assertEquals(listOf(361.0, 1060.0, 1052.0, 568.0, 450.0, 10000.0, 355.0, 1055.0), f.pulses.map { it.micros })
        assertTrue(f.pulses.zipWithNext().all { (a, b) -> a.high != b.high })
        assertEquals(1, f.warnings.size)
        assertFalse(f.hasLocation)
    }

    @Test fun `flags files with only a code and coordinates`() {
        val f = SubParser.parse("Filetype: Flipper SubGhz Key File\nVersion: 1\nFrequency: 433920000\nLat: 41.9\nLon: 12.5\nProtocol: Esempio\nBit: 24\n")
        assertFalse(f.isRaw); assertTrue(f.warnings.any { it.contains("Read RAW") }); assertTrue(f.hasLocation)
    }

    @Test fun `rejects other files`() {
        assertThrows(SubFormatException::class.java) { SubParser.parse("ciao") }
        assertThrows(SubFormatException::class.java) { SubParser.parse("Filetype: Flipper NFC device\nVersion: 2") }
    }

    @Test fun `every synthetic protocol decodes even with jitter and clock error`() {
        for (p in SyntheticProtocol.values()) {
            val values = p.fields.map { it.default }
            val ideal = p.transmit(values)
            assertTrue(ideal.zipWithNext().all { (a, b) -> a.high != b.high })
            val repeats = mapOf(SyntheticProtocol.WEATHER to 3, SyntheticProtocol.SOIL to 2, SyntheticProtocol.WIND to 4)[p]!!
            for (seed in 1L..20L) for (clock in listOf(-5.0, 0.0, 5.0)) {
                val rx = PulseChannel(20.0, clock, 0.0, true).apply(ideal, Random(seed))
                val got = p.receive(rx)
                assertEquals("$p seed $seed clock $clock", repeats, got.count { it.valid })
                got.filter { it.valid }.forEach { d -> d.values.zip(values).forEachIndexed { i, (a, b) -> assertEquals(p.fields[i].name, b, a, p.fields[i].scale / 2 + 1e-9) } }
            }
        }
    }

    @Test fun `all field values survive the round trip`() {
        val r = Random(3)
        for (p in SyntheticProtocol.values()) repeat(300) {
            val v = p.fields.map { it.min + r.nextDouble() * (it.max - it.min) }
            val d = p.receive(p.transmit(v)).first()
            assertTrue(d.valid)
            assertEquals(p.fields.mapIndexed { i, f -> f.toRaw(v[i]) }, d.raw)
        }
    }

    @Test fun `the check detects every single-bit error`() {
        for (p in SyntheticProtocol.values()) {
            val bits = p.packetBits(p.fields.map { it.default })
            for (i in 0 until p.payloadBits) {
                val bad = bits.copyOf(p.payloadBits).also { it[i] = 1 - it[i] }
                assertNotEquals(p.check(bits.copyOf(p.payloadBits)), p.check(bad))
            }
        }
    }

    @Test fun `corrupted packets pass the CRC only as often as expected`() {
        // An 8-bit check lets through about 1 corrupted packet in 256.
        val p = SyntheticProtocol.WEATHER
        val v = p.fields.map { it.default }
        val truth = p.fields.map { f -> f.toRaw(f.default) }
        var damaged = 0
        var undetected = 0
        for (seed in 1L..6000L) {
            for (d in p.receive(PulseChannel(30.0, 0.0, 0.05, true).apply(p.transmit(v), Random(seed)))) if (d.raw != truth) {
                damaged++
                if (d.valid) undetected++
            }
        }
        println("CRC: $undetected of $damaged")
        assertTrue(damaged > 1000)
        assertTrue("$undetected of $damaged", undetected.toDouble() / damaged < 2.5 / 256)
    }

    @Test fun `CRC-8 against catalogue values`() {
        val check = "123456789".map { it.code }.toIntArray()
        assertEquals(0xF4, Crc.crc8(check, 0x07, 0x00))
        assertEquals(0xF7, Crc.crc8(check, 0x31, 0xFF))
    }

    @Test fun `glitches, bursts, sampling`() {
        val p = listOf(Pulse(true, 400.0), Pulse(false, 30.0), Pulse(true, 370.0), Pulse(false, 800.0))
        assertEquals(listOf(800.0, 800.0), PulseAnalysis.removeGlitches(p, 50.0).map { it.micros })
        val tx = SyntheticProtocol.WEATHER.transmit(SyntheticProtocol.WEATHER.fields.map { it.default })
        assertEquals(3, PulseAnalysis.split(tx, 5000.0).size)
        val s = PulseAnalysis.sample(listOf(Pulse(true, 100.0), Pulse(false, 200.0)), 50.0)
        assertArrayEquals(doubleArrayOf(1.0, 1.0, 0.0, 0.0, 0.0, 0.0), s, 0.0)
    }

    @Test fun `the report finds the time unit`() {
        val p = SyntheticProtocol.WEATHER
        val rx = PulseChannel(15.0, 0.0, 0.0, false).apply(p.transmit(p.fields.map { it.default }), Random(1))
        val r = PulseAnalysis.report(PulseAnalysis.durations(rx, PulseFilter.HIGH))!!
        assertEquals(3, r.clusters.size)
        assertEquals(400.0, r.timeUnit!!, 8.0)
        assertTrue(r.relativeJitter in 0.01..0.06)
        assertNull(PulseAnalysis.report(DoubleArray(0)))
    }
}
