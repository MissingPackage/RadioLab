package app.radiolab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class JsonTest {
    @Test fun readsWhatExportWrites() {
        val value = mapOf(
            "text" to "a \"b\" \\ \n\t é € 😀 \u0001", "whole" to 9007199254740993L, "real" to -1.5e-7, "yes" to true, "nothing" to null,
            "list" to listOf(1L, 2L, listOf<Any>(), mapOf<String, Any>()), "empty" to "",
        )
        assertEquals(value, Json.parse(Export.json(value)))
    }

    @Test fun readsCompactTextAndEscapes() {
        assertEquals(mapOf("a" to listOf(1L, 2.0, "é/")), Json.parse("""{"a":[1,2.0,"\u00e9\/"]}"""))
    }

    @Test fun refusesWrongText() {
        for (t in listOf("", "{", "[1,]", "{\"a\" 1}", "\"abc", "tru", "1 2", "{a:1}", "\"\\x\"", "[".repeat(500), "NaN"))
            assertThrows(t.take(10), Json.ParseException::class.java) { Json.parse(t) }
    }
}
