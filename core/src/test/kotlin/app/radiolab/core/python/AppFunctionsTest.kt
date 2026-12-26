package app.radiolab.core.python

import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.ble.Bytes
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("UNCHECKED_CAST")
class AppFunctionsTest {
    @After fun restore() { I18n.language = Language.ITALIAN }

    private fun call(name: String, vararg args: Pair<String, Any?>, blob: ByteArray = Frame.EMPTY) = AppFunctions.call(name, mapOf(*args), blob)

    @Test fun repeatedTemperaturesKeepOrderAndEnglishNames() {
        val data = Bytes.parseHex("1216D2FC4001620CBC0E431800020C08023606")!!
        data[0] = (data.size - 1).toByte()
        val info = call("ble.parse", blob = data).value as Map<String, Any?>
        assertEquals("BTHome V2", info["format"])
        val m = info["measurements"] as List<Map<String, Any?>>
        assertEquals(listOf(20.6, 15.9), m.filter { (it["name"] as String).startsWith("Temperature") }.map { (it["value"] as Double) })
        // The interface is in Italian here, and stays so.
        assertEquals(Language.ITALIAN, I18n.language)
    }

    @Test fun recordingsBecomeSignedDurations() {
        val a = call("subghz.parse", "text" to "Filetype: Flipper SubGhz RAW File\nVersion: 1\nFrequency: 433920000\nPreset: FuriHalSubGhzPresetOok650Async\nProtocol: RAW\nRAW_Data: 500 -1000 500 -9000\n")
        assertArrayEquals(doubleArrayOf(500.0, -1000.0, 500.0, -9000.0), Frames.doubles(a.blob), 0.0)
        assertEquals(433920000L, (a.value as Map<String, Any?>)["frequency"])
        assertEquals("not_raw", assertThrows(RefusedException::class.java) { call("subghz.parse", "text" to "hello") }.code)
    }

    @Test fun everyTeachingProtocolComesBack() {
        for (p in call("subghz.protocols").value as List<Map<String, Any?>>) {
            val key = p["key"] as String
            val pulses = call("subghz.synthesize", "protocol" to key, "noise" to true, "seed" to 4L)
            val found = call("subghz.decode", "protocol" to key, blob = pulses.blob).value as List<Map<String, Any?>>
            assertTrue("$key: ${found.size}", found.count { it["valid"] == true } >= 2)
            val fields = p["fields"] as List<Map<String, Any?>>
            assertEquals(fields.associate { it["name"] to it["default"] }.mapValues { "%.3f".format(it.value) }, (found.first { it["valid"] == true }["values"] as Map<String, Double>).mapValues { "%.3f".format(it.value) })
        }
    }

    @Test fun mistakesAreExplained() {
        assertEquals("unknown_function", assertThrows(RefusedException::class.java) { call("nothing") }.code)
        assertTrue(assertThrows(RefusedException::class.java) { call("subghz.synthesize", "protocol" to "weather", "values" to mapOf("Wind" to 1.0)) }.message!!.contains("Temperature"))
        assertThrows(RefusedException::class.java) { call("subghz.cluster", blob = Frames.bytes(doubleArrayOf(1.0))) }
    }

    @Test fun clustersOfDurations() {
        val d = DoubleArray(60) { if (it % 2 == 0) 400.0 + it % 5 else 1200.0 - it % 7 }
        val c = call("subghz.cluster", "groups" to null, blob = Frames.bytes(d)).value as List<Map<String, Any?>>
        assertEquals(listOf(30, 30), c.map { it["count"] })
    }
}
