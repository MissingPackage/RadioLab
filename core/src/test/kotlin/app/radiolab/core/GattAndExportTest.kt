package app.radiolab.core

import app.radiolab.core.ble.Bytes
import app.radiolab.core.gatt.*
import org.junit.Assert.*
import org.junit.Test

class GattAndExportTest {
    @Test fun `known GATT encodings`() {
        assertEquals("66 08", Bytes.hex(ValueCodec.SINT16_CENTI.encode(21.5)))
        assertEquals("0C FE", Bytes.hex(ValueCodec.SINT16_CENTI.encode(-5.0)))
        assertEquals("64", Bytes.hex(ValueCodec.PERCENT.encode(140.0)))
        assertEquals("02 76 0F 00", Bytes.hex(ValueCodec.UINT32_DECI.encode(101325.0)))
        assertEquals(101325.0, ValueCodec.UINT32_DECI.decode(Bytes.parseHex("02760F00")!!)!!, 1e-6)
        assertNull(ValueCodec.UINT16.decode(byteArrayOf(1)))
        assertEquals("21,50 °C", ValueCodec.SINT16_CENTI.describe(Bytes.parseHex("6608")!!, "°C"))
        assertEquals("#FFB000", ValueCodec.RGB.describe(Bytes.parseHex("FFB000")!!, ""))
    }

    @Test fun `virtual devices are valid`() {
        for (d in VirtualDevices.ALL) {
            assertTrue(d.title, d.validate().isEmpty())
            assertEquals(d.characteristics.size, d.characteristics.map { it.key }.distinct().size)
            d.characteristics.forEach { assertTrue(it.initialBytes().size <= 20) }
        }
        val bad = VirtualDevices.CUSTOM.copy(services = VirtualDevices.CUSTOM.services.map { s -> s.copy(uuid = "zz", characteristics = s.characteristics.map { it.copy(uuid = "2A19", read = false, write = false, notify = false) }) })
        assertEquals(4, bad.validate().size)
    }

    @Test fun `short and full UUIDs`() {
        assertEquals("00002a19-0000-1000-8000-00805f9b34fb", Uuids.normalize("0x2A19"))
        assertTrue(Uuids.isValid(Uuids.radioLab(0x101)))
        assertFalse(Uuids.isValid("2A1"))
        assertEquals("52000101-5261-4469-6f4c-61622d656475", Uuids.radioLab(0x101))
    }

    @Test fun `series are reproducible and within bounds`() {
        for (k in SeriesKind.values()) {
            val a = SeriesGenerator(k, 20.0, 5.0, 30, 10.0, 24.0, 5)
            val b = SeriesGenerator(k, 20.0, 5.0, 30, 10.0, 24.0, 5)
            repeat(500) { val v = a.next(); assertEquals(v, b.next(), 0.0); assertTrue(v in 10.0..24.0) }
        }
    }

    @Test fun `CSV and JSON`() {
        assertEquals("a,\"b,c\"\r\n1,\"di\"\"x\"\"\"\r\n0.5,\r\n", Export.csv(listOf("a", "b,c"), listOf(listOf(1.0, "di\"x\""), listOf(0.5, null))))
        assertEquals("{\n  \"k\": [1, 2.5],\n  \"t\": \"a\\nb\\\"\\u0001\",\n  \"n\": null\n}", Export.json(mapOf("k" to listOf(1, 2.5), "t" to "a\nb\"\u0001", "n" to null)))
        assertEquals("null", Export.json(Double.NaN))
    }
}
