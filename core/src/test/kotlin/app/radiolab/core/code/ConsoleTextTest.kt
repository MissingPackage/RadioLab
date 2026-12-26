package app.radiolab.core.code

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsoleTextTest {
    @Test fun piecesBecomeLines() {
        val c = ConsoleText()
        c.write(ConsoleKind.OUTPUT, "ab")
        c.write(ConsoleKind.OUTPUT, "c\nd")
        assertEquals(listOf("abc", "d"), c.lines().map { it.text })
        c.write(ConsoleKind.ERROR, "wrong\n\n")
        assertEquals(listOf("abc", "d", "wrong", ""), c.lines().map { it.text })
        c.line(ConsoleKind.NOTE, "one\ntwo")
        assertEquals(6, c.lines().map { it.number }.distinct().size)
    }

    @Test fun progressBarsStayOnOneLine() {
        val c = ConsoleText()
        for (i in 0..100) c.write(ConsoleKind.OUTPUT, "\r$i%")
        c.write(ConsoleKind.OUTPUT, "\r\nend")
        assertEquals(listOf("100%", "end"), c.lines().map { it.text })
    }

    @Test fun memoryIsBounded() {
        val c = ConsoleText(capacity = 100, width = 50)
        repeat(1000) { c.write(ConsoleKind.OUTPUT, "$it\n") }
        c.write(ConsoleKind.OUTPUT, "x".repeat(10_000))
        assertEquals(101, c.lines().size)
        assertEquals(900, c.dropped)
        assertTrue(c.lines().last().text.length < 60)
    }
}
