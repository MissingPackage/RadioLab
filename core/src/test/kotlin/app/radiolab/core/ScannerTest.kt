package app.radiolab.core

import app.radiolab.core.ble.*
import java.util.Random
import org.junit.Assert.*
import org.junit.Test

class ScannerTest {
    private fun hex(s: String) = Bytes.parseHex(s)!!
    private fun structure(type: Int, data: ByteArray) = byteArrayOf((data.size + 1).toByte(), type.toByte()) + data

    @Test fun `name falls back from advertised to cached to alias`() {
        assertEquals(ResolvedName("Full", NameSource.COMPLETE), NameResolver.resolve("Full", "Fu", "Old", "Mine"))
        assertEquals(ResolvedName("Fu", NameSource.SHORTENED), NameResolver.resolve(null, "Fu", "Old", "Mine"))
        assertEquals(ResolvedName("Old", NameSource.CACHED), NameResolver.resolve("", " ", "Old", "Mine"))
        assertEquals(ResolvedName("Mine", NameSource.ALIAS), NameResolver.resolve(null, null, null, " Mine "))
        assertEquals(NameSource.UNKNOWN, NameResolver.resolve(null, null, null, "").source)
    }

    @Test fun `complete and shortened names stay distinct`() {
        val both = AdParser.parse(structure(0x08, "Lab".toByteArray()) + structure(0x09, "Lab sensor".toByteArray()))
        assertEquals("Lab", both.shortName)
        assertEquals("Lab sensor", both.completeName)
        assertEquals("Lab sensor", both.name)
        val short = AdParser.parse(structure(0x08, "Lab".toByteArray()))
        assertNull(short.completeName)
        assertEquals("Lab", short.name)
        assertNull(AdParser.parse(structure(0x09, ByteArray(0))).name)
    }

    @Test fun `metadata of a rich packet`() {
        val p = AdParser.parse(
            hex("020106") + structure(0x0A, byteArrayOf(-12)) + structure(0x03, hex("0F180A18")) + structure(0x16, hex("D2FC40")) +
                structure(0x14, hex("1218")) + structure(0x05, hex("78563412")) + structure(0xFF, hex("4C000215AA")),
        )
        assertNull(p.error)
        assertEquals(6, p.flags)
        assertEquals(listOf("LE General Discoverable", "BR/EDR non supportato"), AdTypes.flagNames(p.flags!!))
        assertEquals(-12, p.txPower)
        assertEquals(
            listOf("0x180F" to ServiceRole.OFFERED, "0x180A" to ServiceRole.OFFERED, "0xFCD2" to ServiceRole.DATA, "0x1812" to ServiceRole.REQUESTED, "0x12345678" to ServiceRole.OFFERED),
            p.services.map { KnownUuids.compact(it.uuid) to it.role },
        )
        assertEquals(listOf(0x004C), p.manufacturers.map { it.companyId })
        assertEquals("Apple", p.manufacturers[0].company)
        assertArrayEquals(hex("0215AA"), p.manufacturers[0].data)
    }

    @Test fun `packets without metadata report nothing instead of defaults`() {
        val p = AdParser.parse(hex("0416D2FC40"))
        assertNull(p.flags); assertNull(p.txPower); assertNull(p.name)
        assertTrue(p.manufacturers.isEmpty())
        // Structures too short to hold their identifier.
        val bad = AdParser.parse(hex("02FF4C 0216D2 0101 010A"))
        assertTrue(bad.manufacturers.isEmpty() && bad.services.isEmpty())
        assertNull(bad.flags); assertNull(bad.txPower)
    }

    @Test fun `identifier tables cover assigned numbers`() {
        assertEquals("Ericsson AB", KnownUuids.company(0x0000))
        assertEquals("Ruuvi Innovations Ltd.", KnownUuids.company(0x0499))
        assertNull(KnownUuids.company(0xFFF0))
        assertEquals("Immediate Alert", KnownUuids.short(0x1802))
        assertEquals("BTHome V2", KnownUuids.short(0xFCD2))
        assertEquals("52000100-5261-4469-6f4c-61622d656475", KnownUuids.compact("52000100-5261-4469-6f4c-61622d656475"))
    }

    @Test fun `address kind follows the two top bits only when the address is random`() {
        assertEquals(AddressKind.STATIC, AddressKind.of("C0:00:00:00:00:01", true))
        assertEquals(AddressKind.RESOLVABLE, AddressKind.of("5A:00:00:00:00:01", true))
        assertEquals(AddressKind.NON_RESOLVABLE, AddressKind.of("1A:00:00:00:00:01", true))
        assertEquals(AddressKind.UNKNOWN, AddressKind.of("80:00:00:00:00:01", true))
        assertEquals(AddressKind.PUBLIC, AddressKind.of("C0:00:00:00:00:01", false))
        assertEquals(AddressKind.UNKNOWN, AddressKind.of("C0:00:00:00:00:01", null))
    }

    @Test fun `ordinary Flipper mode is recognised by its firmware service`() {
        assertTrue(FlipperFirmware.advertisedBy(AdParser.parse(hex("0303 8230"))))
        assertFalse(FlipperFirmware.advertisedBy(AdParser.parse(hex("0303 8430"))))
        // Data for the same number is not an offered service.
        assertFalse(FlipperFirmware.advertisedBy(AdParser.parse(hex("0316 8230"))))
    }

    @Test fun `session samples survive storage`() {
        val s = listOf(RssiSample(1_798_290_000_000, -61), RssiSample(1_798_290_000_105, null), RssiSample(1_798_290_000_210, -127))
        assertEquals(s.map { it.timeMillis to it.rssi }, RssiSample.decode(RssiSample.encode(s)).map { it.timeMillis to it.rssi })
        assertTrue(RssiSample.decode("").isEmpty())
    }

    @Test fun `session collects only new packets and stops at the wanted count`() {
        val all = ArrayList<RssiSample>()
        fun receive(vararg rssi: Int?) { for (r in rssi) all += RssiSample(all.size.toLong(), r) }
        val c = SessionCollector(4)
        fun update() = c.update(all.size) { n -> all.takeLast(n) }.map { it.rssi }
        receive(-50, -51)
        assertEquals("packets before the start", emptyList<Int?>(), update())
        receive(-60, null)
        assertEquals(listOf(-60, null), update())
        assertEquals(emptyList<Int?>(), update())
        // Scanner emptied by the user: the count starts again from zero.
        all.clear(); assertEquals(emptyList<Int?>(), update())
        receive(-61); assertEquals(listOf(-61), update())
        assertFalse(c.complete)
        receive(-62, -63, -64)
        assertEquals("missing RSSI does not count", listOf(-62, -63), update())
        assertTrue(c.complete)
    }

    @Test fun `search by name and service`() {
        val names = listOf(null, "Lab Sensor")
        val services = listOf(KnownUuids.full(0xFCD2), KnownUuids.full(0x180F), "52000100-5261-4469-6f4c-61622d656475")
        for (q in listOf("", "  ", "sensor", "LAB", "fcd2", "0xFCD2", "battery", "52000100", "52000100-5261-4469-6f4c-61622d656475", KnownUuids.full(0x180F))) assertTrue(q, DeviceQuery(q).matches(names, services))
        for (q in listOf("lamp", "0x181A", "fc")) assertFalse(q, DeviceQuery(q).matches(names, services))
    }

    /** Arrival times with the random delay the standard prescribes and a share of lost packets. */
    private fun arrivals(interval: Double, loss: Double, n: Int, seed: Long): LongArray {
        val r = Random(seed)
        var t = 1_000_000.0
        val out = ArrayList<Long>()
        repeat(n) { t += interval + 10 * r.nextDouble(); if (r.nextDouble() >= loss) out += t.toLong() }
        return out.toLongArray()
    }

    @Test fun `advertising interval is recovered despite lost packets`() {
        for (interval in listOf(100.0, 250.0, 1000.0, 2000.0)) for (loss in listOf(0.0, 0.3, 0.6)) for (seed in 1L..10L) {
            val t = arrivals(interval, loss, 300, seed)
            val r = Reception.of(t, List(t.size) { -60 })
            // The random delay averages 5 ms and is part of the period.
            assertEquals("$interval loss $loss seed $seed", interval + 5, r.intervalMillis!!, 0.02 * interval + 1)
            assertEquals(1 - loss, r.receivedShare!!, 0.12)
        }
    }

    @Test fun `interval is not invented for irregular or few arrivals`() {
        val r = Random(5)
        var t = 0.0
        val poisson = LongArray(300) { t += -400 * Math.log(1 - r.nextDouble()) + 20; t.toLong() }
        assertNull(Reception.of(poisson, List(300) { -60 }).intervalMillis)
        assertNull(Reception.of(arrivals(100.0, 0.0, 6, 1), List(6) { -60 }).intervalMillis)
        val empty = Reception.of(LongArray(0), emptyList())
        assertNull(empty.rate); assertNull(empty.rssi); assertNull(empty.intervalMillis)
    }

    @Test fun `packet and scan response of the same event count once for the interval`() {
        val t = arrivals(200.0, 0.0, 100, 3).flatMap { listOf(it, it + 2) }.toLongArray()
        val r = Reception.of(t, List(t.size) { -60 })
        assertEquals(205.0, r.intervalMillis!!, 4.0)
        assertEquals(200, r.count)
    }

    @Test fun `RSSI statistics skip unavailable values`() {
        val r = Reception.of(longArrayOf(0, 1000, 2000, 3000), listOf(-60, null, -70, -62))
        assertEquals(1.0, r.rate!!, 1e-9)
        assertEquals(1, r.missingRssi)
        with(r.rssi!!) { assertEquals(3, n); assertEquals(-70.0, min, 0.0); assertEquals(-60.0, max, 0.0); assertEquals(-64.0, mean, 1e-9); assertEquals(-62.0, median, 0.0); assertEquals(Math.sqrt(28.0), sd, 1e-9) }
        assertEquals(0.2, Reception.recentRate(longArrayOf(0, 1000, 11_000, 12_000), 12_000), 1e-9)
    }
}
