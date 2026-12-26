package app.radiolab.core.mjs

import app.radiolab.core.I18n
import app.radiolab.core.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MjsCompletionTest {
    /** The cursor is where the bar is. */
    private fun labels(text: String): List<String> = MjsCompletion.suggest(text.replace("|", ""), text.substringBefore('|')).map { it.label }
    private fun signature(text: String) = MjsCompletion.signature(text.replace("|", ""), text.substringBefore('|'))

    @Test
    fun suggestsModulesNotLoadedYet() {
        val l = labels("let math = require(\"math\");\nlet x = require(\"|")
        assertTrue("storage" in l && "blebeacon" in l)
        assertFalse("math" in l)
    }

    @Test
    fun followsTheTypeOfAVariable() {
        assertTrue("floor" in labels("let math = require(\"math\");\nprint(math.fl|"))
        assertTrue("write" in labels("let storage = require(\"storage\");\nlet f = storage.openFile(\"/ext/a\", \"w\", \"open_always\");\nf.wr|"))
        assertTrue("slice" in labels("let s = \"abc\";\ns.|"))
        assertEquals(emptyList<String>(), labels("let q = something();\nq.|"))
    }

    @Test
    fun suggestsWhatAFunctionAccepts() {
        assertTrue("open_always" in labels("let storage = require(\"storage\");\nstorage.openFile(\"/ext/a\", \"w\", \"|"))
        assertTrue("header" in labels("let e = require(\"event_loop\"); let gui = require(\"gui\"); let dialog = require(\"gui/dialog\");\nlet v = dialog.makeWith({ |"))
    }

    @Test
    fun staysSilentInCommentsAndTexts() {
        assertEquals(emptyList<String>(), labels("// pri|"))
        assertEquals(emptyList<String>(), labels("print(\"pri|"))
        assertTrue("print" in labels("pri|"))
    }

    @Test
    fun tellsWhichArgumentIsBeingWritten() {
        val (entry, position) = signature("let storage = require(\"storage\");\nstorage.openFile(\"/ext/a\", |")!!
        assertEquals("openFile", entry.name)
        assertEquals(1, position)
        assertEquals("print", signature("print(1, 2, |")!!.first.name)
        assertNull(signature("print(1); |"))
    }

    @Test
    fun theGuideIsCompleteInBothLanguages() {
        val names = FlipperApi.modules.map { it.name }
        for (m in listOf("event_loop", "gui", "gpio", "serial", "storage", "math", "notification", "blebeacon", "subghz", "i2c", "spi", "infrared", "badusb", "flipper")) assertTrue(m, m in names)
        for (l in Language.entries) I18n.within(l) {
            for (m in FlipperApi.modules) {
                if (m.name != FlipperApi.GLOBALS) assertTrue(m.name, m.doc.isNotEmpty())
                for (e in m.entries) assertTrue("${m.name}.${e.name}", e.doc.length > 5)
                for (n in m.needs) assertTrue("${m.name} needs $n", n in names)
            }
        }
        // Every type a function returns can be looked up.
        val plain = setOf("any", "void", "number", "string", "boolean", "array", "function", "object", "Contract", "Icon")
        for (m in FlipperApi.modules) for (e in m.entries) if (e.kind != JsKind.PROPERTY && e.type.firstOrNull()?.isUpperCase() == true && e.type !in plain) assertTrue("${m.name}.${e.name}: ${e.type}", FlipperApi.type(e.type) != null)
    }
}
