package app.radiolab.core.plot

import app.radiolab.core.python.PlotDraw
import app.radiolab.core.python.PlotSeries
import app.radiolab.core.python.PlotSpec
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * A plot as an SVG picture on a white background, for documents and for programs that do not know
 * this app. It shows the whole range, whatever the zoom on the screen.
 */
object PlotSvg {
    private const val WIDTH = 640.0
    private const val HEIGHT = 360.0
    private const val LEFT = 62.0
    private const val RIGHT = 16.0
    private const val BOTTOM = 44.0
    private const val HEAT_COLUMNS = 240
    private const val HEAT_ROWS = 160
    private const val MAX_POINTS = 5000

    // Same order as on the screen, darker for a white background.
    private val palette = listOf("#b06f00", "#0b7f94", "#c03560", "#7350c4")
    private val names = mapOf("amber" to 0, "cyan" to 1, "rose" to 2, "violet" to 3)

    private class Area(val x0: Double, val x1: Double, val y0: Double, val y1: Double, val xa: Double, val xb: Double, val ya: Double, val yb: Double) {
        fun px(x: Double) = x0 + (x - xa) / (xb - xa) * (x1 - x0)
        fun py(y: Double) = y1 - (y - ya) / (yb - ya) * (y1 - y0)
    }

    fun draw(spec: PlotSpec): String {
        val log = spec.y.log
        fun up(v: Double) = if (!log) v else if (v > 0) log10(v) else Double.NaN
        val series = spec.series.map { s ->
            if (!log) s else PlotSeries(s.label, s.draw, s.x, DoubleArray(s.y.size) { up(s.y[it]) }, s.upper?.let { u -> DoubleArray(u.size) { up(u[it]) } }, s.color, s.width, s.size, s.dashed, s.reduced)
        }
        val colours = colours(series)
        val legend = series.withIndex().filter { it.value.label.isNotEmpty() }.takeIf { it.size > 1 }.orEmpty()
        val top = (if (spec.title.isEmpty()) 14.0 else 34.0) + if (legend.isEmpty()) 0.0 else 18.0

        val b = bounds(spec, series, ::up)
        var x0 = LEFT
        var x1 = WIDTH - RIGHT
        if (spec.equal) {
            val side = HEIGHT - BOTTOM - top
            x0 = (WIDTH - side) / 2
            x1 = x0 + side
            val half = b.maxOf(::abs)
            b[0] = -half; b[1] = half; b[2] = -half; b[3] = half
        }
        val a = Area(x0, x1, top, HEIGHT - BOTTOM, b[0], b[1], b[2], b[3])

        return buildString {
            append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ${n(WIDTH)} ${n(HEIGHT)}\" width=\"${n(WIDTH)}\" height=\"${n(HEIGHT)}\" font-family=\"sans-serif\" font-size=\"11\">\n")
            append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>\n")
            append("<clipPath id=\"area\"><rect x=\"${n(a.x0)}\" y=\"${n(a.y0)}\" width=\"${n(a.x1 - a.x0)}\" height=\"${n(a.y1 - a.y0)}\"/></clipPath>\n")
            if (spec.title.isNotEmpty()) text(WIDTH / 2, 20.0, spec.title, "middle", "font-size=\"14\" font-weight=\"600\"")
            var at = LEFT
            for ((i, s) in legend) {
                append("<rect x=\"${n(at)}\" y=\"${n(top - 16)}\" width=\"10\" height=\"10\" fill=\"${colours[i]}\"/>\n")
                text(at + 14, top - 7, s.label, "start")
                at += 30 + s.label.length * 6.2
            }
            axes(spec, a)
            append("<g clip-path=\"url(#area)\">\n")
            spec.heat?.let { heat(it.x, it.y, it.z, it.low, it.high, a) }
            for ((i, s) in series.withIndex()) if (s.draw == PlotDraw.BAND) series(s, colours[i], a)
            for ((i, s) in series.withIndex()) if (s.draw != PlotDraw.BAND) series(s, colours[i], a)
            for (g in spec.guides) {
                if (g.vertical) {
                    val x = a.px(g.value)
                    if (g.value in a.xa..a.xb) { line(x, a.y0, x, a.y1, "#666666", "stroke-dasharray=\"5 4\""); text(x + 4, a.y0 + 11, g.label, "start") }
                } else {
                    val v = up(g.value)
                    if (v in a.ya..a.yb) { line(a.x0, a.py(v), a.x1, a.py(v), "#666666", "stroke-dasharray=\"5 4\""); text(a.x1 - 4, a.py(v) - 4, g.label, "end") }
                }
            }
            append("</g>\n</svg>\n")
        }
    }

    private fun colours(series: List<PlotSeries>): List<String> {
        var next = 0
        return series.map { s -> palette[(names[s.color] ?: next++) % palette.size] }
    }

    private fun bounds(spec: PlotSpec, series: List<PlotSeries>, up: (Double) -> Double): DoubleArray {
        val heat = spec.heat
        var a = Double.POSITIVE_INFINITY; var b = Double.NEGATIVE_INFINITY
        var c = Double.POSITIVE_INFINITY; var d = Double.NEGATIVE_INFINITY
        if (heat != null) {
            a = heat.x.min(); b = heat.x.max(); c = heat.y.min(); d = heat.y.max()
        } else {
            for (s in series) {
                val half = if (s.draw == PlotDraw.BARS) (s.width ?: 1.0) / 2 else 0.0
                for (v in s.x) if (v.isFinite()) { a = min(a, v - half); b = max(b, v + half) }
                for (v in s.y) if (v.isFinite()) { c = min(c, v); d = max(d, v) }
                s.upper?.forEach { v -> if (v.isFinite()) { c = min(c, v); d = max(d, v) } }
                if (s.draw == PlotDraw.BARS || s.draw == PlotDraw.STEM) { c = min(c, 0.0); d = max(d, 0.0) }
            }
            if (a > b) { a = 0.0; b = 1.0 }
            if (c > d) { c = 0.0; d = 1.0 }
            val pad = if (d > c) (d - c) * 0.08 else max(abs(c) * 0.1, 0.5)
            val bars = series.isNotEmpty() && series.all { it.draw == PlotDraw.BARS }
            if (!(bars && c >= 0)) c -= pad
            d += pad
            if (series.any { it.draw == PlotDraw.POINTS }) { val side = (b - a) * 0.02; a -= side; b += side }
        }
        a = spec.x.min ?: a
        b = spec.x.max ?: b
        c = spec.y.min?.let(up)?.takeIf { it.isFinite() } ?: c
        d = spec.y.max?.let(up)?.takeIf { it.isFinite() } ?: d
        return doubleArrayOf(a, if (b > a) b else a + 1, c, if (d > c) d else c + 1)
    }

    private fun StringBuilder.axes(spec: PlotSpec, a: Area) {
        val xt = niceTicks(a.xa, a.xb, 8)
        val yt = if (spec.y.log) {
            val from = floor(a.ya).toInt()
            val to = floor(a.yb + 1e-9).toInt()
            (from..to step ((to - from) / 6).coerceAtLeast(1)).map { it.toDouble() }.filter { it >= a.ya - 1e-9 }.toDoubleArray()
        } else niceTicks(a.ya, a.yb, 6)
        val xs = if (xt.size > 1) xt[1] - xt[0] else 0.0
        val ys = if (yt.size > 1) yt[1] - yt[0] else 0.0
        for (t in xt) { line(a.px(t), a.y0, a.px(t), a.y1, "#e3e6e9"); text(a.px(t), a.y1 + 15, tickLabel(t, xs, false), "middle") }
        for (t in yt) { line(a.x0, a.py(t), a.x1, a.py(t), "#e3e6e9"); text(a.x0 - 6, a.py(t) + 4, tickLabel(t, ys, spec.y.log), "end") }
        append("<rect x=\"${n(a.x0)}\" y=\"${n(a.y0)}\" width=\"${n(a.x1 - a.x0)}\" height=\"${n(a.y1 - a.y0)}\" fill=\"none\" stroke=\"#9aa3ab\"/>\n")
        fun name(label: String, unit: String) = label + if (unit.isEmpty()) "" else " [$unit]"
        text((a.x0 + a.x1) / 2, HEIGHT - 10, name(spec.x.label, spec.x.unit), "middle")
        val y = name(spec.y.label, spec.y.unit)
        val middle = (a.y0 + a.y1) / 2
        text(14.0, middle, y, "middle", "transform=\"rotate(-90 14 ${n(middle)})\"")
    }

    private fun StringBuilder.series(s: PlotSeries, colour: String, a: Area) {
        val dash = if (s.dashed) " stroke-dasharray=\"6 4\"" else ""
        fun fine(i: Int) = s.x[i].isFinite() && s.y[i].isFinite()
        // Scattered points beyond a few thousand only make the picture heavier.
        val every = if (s.draw == PlotDraw.POINTS || s.draw == PlotDraw.PATH) 1 + s.x.size / MAX_POINTS else 1
        val chosen = if ((s.draw == PlotDraw.LINE || s.draw == PlotDraw.STEP) && s.x.size > MAX_POINTS) extremes(s, a) else s.x.indices step every
        when (s.draw) {
            PlotDraw.LINE, PlotDraw.PATH, PlotDraw.STEP -> {
                val d = StringBuilder()
                var pen = false
                for (i in chosen) {
                    if (!fine(i)) { pen = false; continue }
                    val x = n(a.px(s.x[i]))
                    if (pen && s.draw == PlotDraw.STEP) d.append('H').append(x).append('V').append(n(a.py(s.y[i])))
                    else d.append(if (pen) 'L' else 'M').append(x).append(' ').append(n(a.py(s.y[i])))
                    pen = true
                }
                append("<path d=\"$d\" fill=\"none\" stroke=\"$colour\" stroke-width=\"1.5\" stroke-linejoin=\"round\"$dash/>\n")
            }
            PlotDraw.POINTS -> for (i in chosen) if (fine(i)) append("<circle cx=\"${n(a.px(s.x[i]))}\" cy=\"${n(a.py(s.y[i]))}\" r=\"${n(s.size ?: 3.0)}\" fill=\"$colour\"/>\n")
            PlotDraw.STEM -> for (i in s.x.indices) if (fine(i)) {
                line(a.px(s.x[i]), a.py(0.0), a.px(s.x[i]), a.py(s.y[i]), colour)
                append("<circle cx=\"${n(a.px(s.x[i]))}\" cy=\"${n(a.py(s.y[i]))}\" r=\"3\" fill=\"$colour\"/>\n")
            }
            PlotDraw.BARS -> {
                val base = a.py(max(0.0, a.ya))
                val w = s.width ?: 1.0
                for (i in s.x.indices) if (fine(i) && s.y[i] != 0.0) {
                    val left = a.px(s.x[i] - w / 2) + 0.5
                    val t = a.py(s.y[i])
                    append("<rect x=\"${n(left)}\" y=\"${n(min(t, base))}\" width=\"${n(max(0.6, a.px(s.x[i] + w / 2) - left - 0.5))}\" height=\"${n(abs(base - t))}\" fill=\"$colour\"/>\n")
                }
            }
            PlotDraw.BAND -> {
                val u = s.upper ?: return
                var i = 0
                while (i < s.x.size) {
                    if (!fine(i) || !u[i].isFinite()) { i++; continue }
                    var e = i
                    while (e + 1 < s.x.size && fine(e + 1) && u[e + 1].isFinite()) e++
                    val d = StringBuilder()
                    for (k in i..e) d.append(if (k == i) 'M' else 'L').append(n(a.px(s.x[k]))).append(' ').append(n(a.py(u[k])))
                    for (k in e downTo i) d.append('L').append(n(a.px(s.x[k]))).append(' ').append(n(a.py(s.y[k])))
                    append("<path d=\"${d}Z\" fill=\"$colour\" fill-opacity=\"0.22\"/>\n")
                    i = e + 1
                }
            }
        }
    }

    /** Lowest and highest point of each third of a unit, in order: the line looks the same. */
    private fun extremes(s: PlotSeries, a: Area): List<Int> {
        val out = ArrayList<Int>()
        var from = 0
        while (from < s.x.size) {
            val column = floor(a.px(s.x[from]) * 3)
            var end = from
            var low = from
            var high = from
            while (end < s.x.size && !(floor(a.px(s.x[end]) * 3) > column) && s.y[end].isFinite()) {
                if (s.y[end] < s.y[low]) low = end
                if (s.y[end] > s.y[high]) high = end
                end++
            }
            if (end == from) out += end++ else out += listOf(from, min(low, high), max(low, high), end - 1).distinct()
            from = end
        }
        return out
    }

    /** One rectangle for each run of equal colours; large maps are thinned. */
    private fun StringBuilder.heat(x: DoubleArray, y: DoubleArray, z: Array<DoubleArray>, low: Double, high: Double, a: Area) {
        val columns = min(x.size, HEAT_COLUMNS)
        val rows = min(y.size, HEAT_ROWS)
        val w = (a.px(x.last()) - a.px(x.first())) / columns
        val h = (a.py(y.first()) - a.py(y.last())) / rows
        for (r in 0 until rows) {
            val row = r * (y.size - 1) / max(1, rows - 1)
            var c = 0
            while (c < columns) {
                fun level(k: Int): Int {
                    val v = z[k * (x.size - 1) / max(1, columns - 1)][row]
                    return if (v.isFinite()) (((v - low) / (high - low)).coerceIn(0.0, 1.0) * 31).toInt() else -1
                }
                val l = level(c)
                var e = c + 1
                while (e < columns && level(e) == l) e++
                if (l > 0) append("<rect x=\"${n(a.px(x.first()) + c * w)}\" y=\"${n(a.py(y.first()) - (r + 1) * h)}\" width=\"${n((e - c) * w + 0.3)}\" height=\"${n(h + 0.3)}\" fill=\"${shade(l / 31.0)}\"/>\n")
                c = e
            }
        }
    }

    /** White to amber to dark brown: a single hue, so that it also reads in black and white. */
    private fun shade(t: Double): String {
        fun mix(p: IntArray, q: IntArray, f: Double) = String.format(Locale.ROOT, "#%02x%02x%02x", *Array(3) { (p[it] + (q[it] - p[it]) * f).toInt() })
        val white = intArrayOf(255, 255, 255)
        val amber = intArrayOf(217, 138, 0)
        val dark = intArrayOf(64, 32, 0)
        return if (t < 0.6) mix(white, amber, t / 0.6) else mix(amber, dark, (t - 0.6) / 0.4)
    }

    private fun StringBuilder.line(x0: Double, y0: Double, x1: Double, y1: Double, colour: String, more: String = "") {
        append("<line x1=\"${n(x0)}\" y1=\"${n(y0)}\" x2=\"${n(x1)}\" y2=\"${n(y1)}\" stroke=\"$colour\" $more/>\n")
    }

    private fun StringBuilder.text(x: Double, y: Double, s: String, anchor: String, more: String = "") {
        if (s.isNotEmpty()) append("<text x=\"${n(x)}\" y=\"${n(y)}\" text-anchor=\"$anchor\" fill=\"#30363c\" $more>${escape(s)}</text>\n")
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun n(v: Double): String = String.format(Locale.ROOT, "%.1f", v).removeSuffix(".0")
}
