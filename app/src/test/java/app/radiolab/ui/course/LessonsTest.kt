package app.radiolab.ui.course

import app.radiolab.core.I18n
import app.radiolab.core.Language
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonsTest {
    @After fun restore() { I18n.language = Language.ITALIAN }

    @Test fun bothLanguagesHoldTheSameCourse() {
        I18n.language = Language.ITALIAN
        val italian = Lessons.all
        I18n.language = Language.ENGLISH
        val english = Lessons.all
        assertEquals(italian.map { it.id }, english.map { it.id })
        for ((a, b) in italian zip english) {
            assertEquals(a.exercises.map { it.answer }, b.exercises.map { it.answer })
            assertNotEquals("${a.id}: explanation", a.intuition, b.intuition)
            for ((x, y) in a.exercises zip b.exercises) assertNotEquals("${a.id}: question", x.question, y.question)
        }
        assertEquals(173568.0, parseNumber("173,568")!!, 0.0)
        assertEquals(0.675, parseNumber("0,675")!!, 0.0)
    }

    @Test fun everyLessonHasAllSevenParts() {
        assertEquals(Lessons.all.size, Lessons.all.map { it.id }.distinct().size)
        for (l in Lessons.all) {
            assertTrue("${l.id}: explanation", l.intuition.isNotEmpty())
            assertTrue("${l.id}: formulas", l.formulas.isNotEmpty())
            assertTrue("${l.id}: plot", l.visualHint.isNotBlank())
            assertTrue("${l.id}: experiment", l.experiment.isNotEmpty())
            assertTrue("${l.id}: observations", l.observations.isNotEmpty())
            assertTrue("${l.id}: exercises", l.exercises.isNotEmpty())
            for (e in l.exercises) assertTrue("${l.id}: solution", e.solution.isNotBlank())
        }
    }

    @Test fun numericAnswersAcceptThemselvesAndRejectOthers() {
        for (l in Lessons.all) for (e in l.exercises) {
            val a = e.answer ?: continue
            assertTrue("${l.id}: ${e.question}", e.accepts(a.toString()))
            assertTrue("${l.id}: ${e.question}", e.accepts(a.toString().replace('.', ',')))
            assertFalse("${l.id}: ${e.question}", e.accepts((a * 1.5 + 0.1 * kotlin.math.abs(a)).toString()))
        }
    }

    @Test fun roundedAnswersFromTheSolutionsAreAccepted() {
        fun ex(lesson: String, i: Int) = Lessons.find(lesson)!!.exercises[i]
        assertTrue(ex("carrier", 0).accepts("69,1"))
        assertTrue(ex("carrier", 1).accepts("173568"))
        assertTrue(ex("decibel", 0).accepts("1e-9"))
        assertTrue(ex("decibel", 1).accepts("-111"))
        assertTrue(ex("iq", 1).accepts("53,1"))
        assertTrue(ex("matched", 0).accepts("15"))
        assertTrue(ex("ber", 0).accepts("0,0024"))
        assertTrue(ex("detection", 0).accepts("1,163"))
        assertTrue(ex("detection", 1).accepts("52"))
        assertTrue(ex("fsk", 0).accepts("9,9"))
        assertTrue(ex("psk", 1).accepts("1,414"))
        assertTrue(ex("linecode", 1).accepts("1001"))
        assertTrue(ex("distance", 0).accepts("6,3"))
        assertTrue(ex("distance", 1).accepts("3,4"))
        assertTrue(ex("mystery", 0).accepts("39"))
        assertFalse(ex("linecode", 1).accepts("0110"))
    }
}
