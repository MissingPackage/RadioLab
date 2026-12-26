package app.radiolab.core.mjs

import app.radiolab.core.I18n
import app.radiolab.core.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The verdicts on the grammar were compared, while writing the checker, with those of the mJS
 * interpreter compiled for a computer: these are the cases that say most.
 */
class MjsCheckTest {
    private fun check(text: String) = I18n.within(Language.ENGLISH) { MjsCheck.check(text) }
    private fun describe(text: String) = I18n.within(Language.ENGLISH) { MjsCheck.check(text).problems.joinToString("\n") { "${it.severity} ${it.line}:${it.column} ${it.message}" } }
    private fun accepted(text: String) = assertEquals(text, "", describe(text))
    private fun refused(text: String, about: String, line: Int = 1) {
        val errors = I18n.within(Language.ENGLISH) { MjsCheck.check(text).problems.filter { it.severity == MjsSeverity.ERROR }.map { it.line to it.message } }
        assertTrue("$text\n$errors", errors.any { it.first == line && about in it.second })
    }

    @Test
    fun acceptsWhatTheFlipperRuns() {
        accepted("let a = 1, b = 2; print(a, b);")
        accepted("while (true) { break; }")
        accepted("for (let i = 0; i < 3; i++) print(i);")
        accepted("function g(a, b) { print(a, b === undefined); } g(1, 2);")
        accepted("let g = 1; let h = function() { return g; }; print(h());")
        accepted("let o = {a: 1, \"b c\": 2}; for (let k in o) print(k, o[k]);")
        accepted("if (1) { print(1); } else if (2) { print(2); } else { print(3); }")
        accepted("let i = 0; while (i < 3) i++; print(i);")
        accepted("let s = 'it\\'s'; print(s, s[0], s.charCodeAt(0), s.slice(1));")
        accepted("print((255).toString(16), 1 === 1 ? \"yes\" : \"no\", typeof 1);")
        accepted("(function() { print(\"now\"); })();")
        accepted("let a = [1, 2]; a.push(3); print(a.length);")
    }

    @Test
    fun explainsWhatMjsDoesNotHave() {
        for ((text, about) in listOf(
            "let f = (a) => a;" to "arrow", "let s = `a`;" to "backquotes", "for (;;) { break; }" to "while (true)", "switch (1) { }" to "switch", "class A { }" to "class", "let a = new Object();" to "new",
            "try { } catch (e) { }" to "catch", "throw \"x\";" to "die(", "do { } while (false);" to "do", "let o = {a: 1}; delete o.a;" to "delete",
            "let r = /ab/;" to "", "let a = [1, 2]; for (let x of a) print(x);" to "of", "let f = function(a, b = 1) { };" to "", "import x from \"y\";" to "import",
            "let a = 1; if (a == 1) print(a);" to "===", "print(1 != 2);" to "!==",
        )) refused(text, about)
        refused("print(Math.abs(1));", "math")
        refused("print(JSON.stringify({}));", "JSON")
        refused("let a = [1, 2]; print(a.map(print));", "for loop")
    }

    @Test
    fun findsMistakesOfNamesAndTypes() {
        refused("print(1);\nprint(x);", "x is not defined", 2)
        refused("print(late);\nlet late = 1;", "line 2")
        refused("print(\"a\" + 1);", "")
        refused("let a = 3;\na();", "not a function", 2)
        refused("let x\nlet y = 2", "")
        refused("print(\"unterminated);", "")
        // The outer function has ended by the time the inner one runs.
        assertTrue("does not keep" in describe("let make = function(n) { return function() { return n; }; }; print(make(3)());"))
    }

    @Test
    fun knowsTheModulesOfTheFlipper() {
        refused("let gpio = require(\"gpio\");", "event_loop")
        refused("let m = require(\"math\");\nlet n = require(\"math\");", "line 1", 2)
        refused("let math = require(\"math\"); print(math.flor(1.5));", "floor")
        refused("let math = require(\"math\"); print(math.floor());", "needs")
        refused("let s = require(\"storage\"); let f = s.openFile(\"/ext/a\", \"write\", \"open_always\");", "can be")
        refused("let b = require(\"blebeacon\"); b.setConfig(Uint8Array([1, 2, 3, 4, 5, 6]), 0x20, 100, 200);", "0x1F")
        refused("let b = require(\"blebeacon\"); b.setConfig(Uint8Array([1, 2, 3, 4, 5, 6]), 0x19, 100, 1000);", "255")
        refused("let b = require(\"blebeacon\"); b.setConfig(Uint8Array([1, 2, 3]), 0x19, 100, 200);", "6 bytes")
        assertEquals(listOf("event_loop", "gui"), check("let e = require(\"event_loop\"); let g = require(\"gui\");").modules)
        assertTrue("does not know" in describe("let x = require(\"teleport\");"))
    }

    @Test
    fun templatesHaveNoProblemsInEitherLanguage() {
        for (l in Language.entries) for (t in ScriptTemplate.entries) {
            val text = I18n.within(l) { t.program }
            assertEquals("$t $l", "", describe(text))
            assertTrue(text.length > 200)
        }
    }

    @Test
    fun neverFailsOnBrokenText() {
        val r = kotlin.random.Random(7)
        val text = ScriptTemplate.entries.joinToString("\n") { it.program }
        repeat(400) {
            val from = r.nextInt(text.length)
            val piece = StringBuilder(text.substring(from, minOf(text.length, from + r.nextInt(1, 400))))
            repeat(r.nextInt(4)) { piece.setCharAt(r.nextInt(piece.length), "{}()[];,.\"'=/*\n"[r.nextInt(15)]) }
            MjsCheck.check(piece.toString()).problems.forEach { p -> assertTrue(p.line in 1..piece.count { it == '\n' } + 1) }
            MjsCompletion.suggest(piece.toString(), piece.toString())
            MjsCompletion.signature(piece.toString(), piece.toString())
        }
    }
}
