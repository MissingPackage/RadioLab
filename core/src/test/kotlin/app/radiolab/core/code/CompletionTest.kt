package app.radiolab.core.code

import app.radiolab.core.I18n
import app.radiolab.core.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompletionTest {
    private val head = "import numpy as np\nimport scipy.signal as sig, math\nfrom radiolab import plot, signals as s\nfrom radiolab.signals import sine\n"

    private fun labels(line: String) = Completion.suggest(head + "counter = 1\n$line", line).map { it.label }

    @Test fun importsAreFollowed() {
        val i = Completion.imports(head)
        assertEquals("numpy", i["np"])
        assertEquals("scipy.signal", i["sig"])
        assertEquals("radiolab.signals", i["s"])
        assertEquals("radiolab.signals.sine", i["sine"])
    }

    @Test fun membersOfModules() {
        assertTrue("spectrogram" in labels("plot.spec"))
        assertTrue("linspace" in labels("x = np.lin"))
        assertTrue("rfft" in labels("np.fft.rf"))
        assertTrue("butter" in labels("sig.but"))
        assertTrue("fft" in labels("np.f"))
        assertEquals(emptyList<String>(), labels("unknown.x"))
        val line = Completion.suggest(head, "plot.li").first { it.label == "line" }
        assertEquals("line(", line.insert)
        assertEquals(2, line.replaced)
        assertTrue(line.detail, line.detail.startsWith("(x, y=None"))
    }

    @Test fun wordsKeywordsAndImports() {
        assertTrue("counter" in labels("cou"))
        assertTrue("return" in labels("    ret"))
        assertTrue("sine" in labels("si"))
        assertTrue("radiolab.signals" in labels("from radiolab.si"))
        assertTrue("awgn" in labels("from radiolab.signals import aw"))
        assertTrue("dsp" in labels("from radiolab import d"))
    }

    @Test fun nothingInsideTextAndComments() {
        for (l in listOf("x = 'pri", "# pri", "12")) assertEquals(l, emptyList<String>(), labels(l))
    }

    @Test fun theGuideExistsInBothLanguages() {
        for (m in ApiGuide.modules.filter { it.own }) {
            val both = Language.entries.map { I18n.within(it) { m.doc } }
            assertNotEquals(m.name, both[0], both[1])
            assertTrue(m.entries.isNotEmpty())
        }
    }

    @Test fun cellsKeepTheLineNumbers() {
        val t = "import a\n# %% one\nx = 1\n# %% two\ny = 2\n"
        assertTrue(Cells.present(t))
        assertEquals("import a", Cells.around(t, 0))
        assertEquals("\n# %% one\nx = 1", Cells.around(t, 2))
        assertEquals("\n\n\n# %% two\ny = 2\n", Cells.around(t, 5))
    }
}
