package app.radiolab.core.notebook

import app.radiolab.core.python.Control
import app.radiolab.core.python.ControlKind
import app.radiolab.core.python.PlotAxis
import app.radiolab.core.python.PlotDraw
import app.radiolab.core.python.PlotGuide
import app.radiolab.core.python.PlotHeat
import app.radiolab.core.python.PlotSeries
import app.radiolab.core.python.PlotSpec
import app.radiolab.core.python.PythonEvent
import app.radiolab.core.python.TableData
import app.radiolab.core.plot.PlotSvg
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NotebookFileTest {
    private fun series(draw: PlotDraw, y: DoubleArray, upper: DoubleArray? = null, label: String = draw.name) =
        PlotSeries(label, draw, DoubleArray(y.size) { it.toDouble() }, y, upper, null, null, null, false, false)

    private val plot = PlotSpec(
        3, "RSSI & distance <test>", PlotAxis("Time", "s", null, null, false), PlotAxis("RSSI", "dBm", -100.0, null, false), false,
        listOf(series(PlotDraw.LINE, doubleArrayOf(-50.0, Double.NaN, -52.5)), series(PlotDraw.BAND, doubleArrayOf(-55.0, -56.0, -57.0), doubleArrayOf(-45.0, -46.0, -47.0))),
        listOf(PlotGuide(-60.0, "limit", false)), null,
    )

    @Test fun aNotebookSurvivesWritingAndReading() {
        val n = Notebook(
            listOf(
                NotebookCell("a1", CellKind.MARKDOWN, "# Title\n\n\$x^2\$ à €\n"),
                NotebookCell(
                    "b2", CellKind.CODE, "print(1)\n1 + 1",
                    listOf(
                        CellOutput.Stream("1\n", false), CellOutput.Stream("careful", true), CellOutput.Value("2"),
                        CellOutput.Failure("ValueError", "no", listOf("line 1", "ValueError: no")), CellOutput.Plot(plot), CellOutput.Picture(byteArrayOf(1, 2, 3), "Photo", 1.5),
                    ),
                    7, 0.25, true, mapOf("tags" to listOf("keep")),
                ),
                NotebookCell("c3", CellKind.CODE, ""),
            ),
            mapOf("author" to "someone"),
        )
        val text = NotebookFile.write(n)
        val r = NotebookFile.read(text)
        assertEquals(listOf("a1", "b2", "c3"), r.cells.map { it.id })
        assertEquals(n.cells.map { it.source }, r.cells.map { it.source })
        assertEquals("someone", r.metadata["author"])
        val c = r.cells[1]
        assertEquals(7, c.count)
        assertEquals(0.25, c.seconds!!, 0.0)
        assertTrue(c.collapsed)
        assertEquals(listOf("keep"), c.metadata["tags"])
        assertEquals("1\n", (c.outputs[0] as CellOutput.Stream).text)
        assertTrue((c.outputs[1] as CellOutput.Stream).error)
        assertEquals("2", (c.outputs[2] as CellOutput.Value).text)
        assertEquals(listOf("line 1", "ValueError: no"), (c.outputs[3] as CellOutput.Failure).trace)
        val p = (c.outputs[4] as CellOutput.Plot).spec
        assertEquals(plot.title, p.title)
        assertEquals(-100.0, p.y.min!!, 0.0)
        assertArrayEquals(plot.series[0].y, p.series[0].y, 0.0)
        assertArrayEquals(plot.series[1].upper, p.series[1].upper, 0.0)
        assertEquals("limit", p.guides.single().label)
        assertArrayEquals(byteArrayOf(1, 2, 3), (c.outputs[5] as CellOutput.Picture).png)
        // Writing again changes nothing: files under version control stay quiet.
        assertEquals(text, NotebookFile.write(r))
    }

    /** As written by Jupyter: a table with an HTML form, coloured errors, text in a single string. */
    @Test fun notebooksOfOtherProgramsKeepWhatThisAppDoesNotKnow() {
        val text = """
            {"cells": [
              {"cell_type": "code", "execution_count": 2, "id": "x", "metadata": {"custom": {"a": 1}}, "source": "df",
               "outputs": [
                 {"output_type": "execute_result", "execution_count": 2, "metadata": {}, "data": {"text/html": ["<table>", "</table>"], "text/plain": ["   a\n", "0  1"]}},
                 {"output_type": "error", "ename": "E", "evalue": "v", "traceback": ["\u001b[0;31mE\u001b[0m: v"]}
               ]},
              {"cell_type": "markdown", "metadata": {}, "source": ["one\n", "two"]},
              {"cell_type": "raw", "metadata": {}, "source": "as is"}
            ], "metadata": {"language_info": {"name": "python", "version": "3.12"}}, "nbformat": 4, "nbformat_minor": 2}
        """
        val n = NotebookFile.read(text)
        assertEquals("   a\n0  1", (n.cells[0].outputs[0] as CellOutput.Other).text)
        assertEquals(listOf("E: v"), (n.cells[0].outputs[1] as CellOutput.Failure).trace)
        assertEquals("one\ntwo", n.cells[1].source)
        assertEquals(CellKind.RAW, n.cells[2].kind)
        val again = NotebookFile.write(n)
        assertTrue("<table>" in again)
        assertTrue("\"version\": \"3.12\"" in again)
        assertTrue("\"custom\"" in again)
        assertEquals(3, NotebookFile.read(again).cells.map { it.id }.toSet().size)
    }

    @Test fun otherFilesAreRefused() {
        for (t in listOf("", "[]", "{}", "{\"nbformat\": 3, \"worksheets\": []}", "print(1)")) assertThrows(t, NotebookFormatException::class.java) { NotebookFile.read(t) }
    }

    @Test fun everyKindOfPlotBecomesAValidPicture() {
        val y = doubleArrayOf(1.0, 10.0, Double.NaN, 100.0, 1000.0)
        val specs = PlotDraw.entries.flatMap { d -> listOf(false, true).map { log -> PlotSpec(0, "t", PlotAxis("a", "", null, null, false), PlotAxis("b", "", null, null, log), false, listOf(series(d, y, if (d == PlotDraw.BAND) y.map { it * 2 }.toDoubleArray() else null), series(d, y, y)), emptyList(), null) } } +
            plot + PlotSpec(0, "", PlotAxis("", "", null, null, false), PlotAxis("", "", null, null, false), false, emptyList(), emptyList(), PlotHeat(doubleArrayOf(0.0, 1.0, 2.0), doubleArrayOf(0.0, 1.0), Array(3) { c -> doubleArrayOf(c.toDouble(), 1.0) }, "dB", 0.0, 2.0)) +
            PlotSpec(0, "IQ", PlotAxis("I", "", null, null, false), PlotAxis("Q", "", null, null, false), true, listOf(series(PlotDraw.POINTS, y)), emptyList(), null)
        for (s in specs) {
            val svg = PlotSvg.draw(s)
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(svg.byteInputStream()).documentElement
            assertEquals("svg", root.tagName)
            assertTrue(svg, "NaN" !in svg && "Infinity" !in svg)
        }
    }

    @Test fun tablesFormulasAndControlsComeBack() {
        val table = TableData(listOf("a", "b"), listOf("0"), listOf(listOf(1L, 0.5)), 10, 2)
        val slider = Control("x", "Level", ControlKind.SLIDER, 5.0, 0.0, 10.0, 1.0, true, "dB", emptyList())
        val menu = Control("w", "w", ControlKind.MENU, 1, null, null, null, false, "", listOf("sine", "square"))
        val outputs = listOf(
            CellOutput.Value("t", table), CellOutput.Value("sqrt(x)", latex = "\\sqrt{x}"),
            CellOutput.Controls(listOf(slider, menu), listOf(CellOutput.Stream("inside", false), CellOutput.Plot(plot)), 3), CellOutput.Stream("after", false),
        )
        val text = NotebookFile.write(Notebook(listOf(NotebookCell("a", CellKind.CODE, "x", outputs, 1))))
        val o = NotebookFile.read(text).cells.single().outputs
        assertEquals(4, o.size)
        val t = (o[0] as CellOutput.Value).table!!
        assertEquals(table.rows, t.rows)
        assertEquals(10, t.totalRows)
        assertEquals("\\sqrt{x}", (o[1] as CellOutput.Value).latex)
        val c = o[2] as CellOutput.Controls
        assertEquals(null, c.group)
        assertEquals(listOf(5.0, 1), c.controls.map { it.value })
        assertEquals("dB", c.controls[0].unit)
        assertEquals("inside", (c.outputs[0] as CellOutput.Stream).text)
        assertEquals("after", (o[3] as CellOutput.Stream).text)
        assertTrue("x = 5.0, w = square" in text)
    }

    @Test fun printedTextIsJoinedAndProgressBarsStayOnOneLine() {
        val o = Outputs()
        for (t in listOf("a", "b\n", "10%\r", "20%", "\r30%\n", "end\r\n")) o.add(PythonEvent.Output(t, false))
        assertEquals("ab\n30%\nend\n", (o.list().single() as CellOutput.Stream).text)
        repeat(50) { o.add(PythonEvent.Output("x".repeat(10_000), true)) }
        assertTrue((o.list().last() as CellOutput.Stream).text.length < 210_000)
    }

    @Test fun aFigureShownAgainIsReplaced() {
        val o = Outputs()
        repeat(3) { o.add(PythonEvent.Plot(plot)) }
        assertEquals(1, o.list().size)
    }

    @Test fun aNotebookBecomesAProgramAndComesBack() {
        val n = Notebook(listOf(NotebookCell("a", CellKind.MARKDOWN, "# Title\n\n    # indented"), NotebookCell("b", CellKind.CODE, "x = 1\n\nif x:\n    print(x)"), NotebookCell("c", CellKind.RAW, "raw")))
        val text = PercentFile.write(n)
        assertEquals("# %% [markdown]\n# # Title\n#\n#     # indented\n\n# %%\nx = 1\n\nif x:\n    print(x)\n\n# %% [raw]\n# raw\n", text)
        val r = PercentFile.read(text)
        assertEquals(n.cells.map { it.kind to it.source }, r.cells.map { it.kind to it.source })
        // An ordinary program is a single cell.
        assertEquals(listOf("print(1)"), PercentFile.read("print(1)\n").cells.map { it.source })
    }
}
