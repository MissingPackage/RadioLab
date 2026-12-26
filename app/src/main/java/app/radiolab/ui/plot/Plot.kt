package app.radiolab.ui.plot

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.radiolab.core.plot.compact
import app.radiolab.core.plot.niceTicks
import app.radiolab.core.plot.tickLabel
import app.radiolab.core.tr
import app.radiolab.ui.components.LabChip
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LocalMono
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

enum class Draw { LINE, STEP, STEM, POINTS, BARS, BAND, PATH }

/**
 * A series. x values must be increasing, except for [Draw.POINTS] and for [Draw.PATH], which joins the points in their order.
 * For [Draw.BAND] y is the lower edge and [upper] the upper one; for [Draw.BARS] x is the centre and [barWidth] the width.
 */
class Series(
    val label: String,
    val x: DoubleArray,
    val y: DoubleArray,
    val color: Color,
    val draw: Draw = Draw.LINE,
    val upper: DoubleArray? = null,
    val barWidth: Double = 1.0,
    val dashed: Boolean = false,
    val width: Float = 1.8f,
    val pointRadius: Float = 3f,
    val inLegend: Boolean = true,
) {
    companion object {
        /** Evenly spaced samples starting at [start]. */
        fun sampled(label: String, y: DoubleArray, step: Double, color: Color, start: Double = 0.0, draw: Draw = Draw.LINE, dashed: Boolean = false, width: Float = 1.8f) =
            Series(label, DoubleArray(y.size) { start + it * step }, y, color, draw, dashed = dashed, width = width)
    }
}

data class Axis(val label: String, val unit: String = "", val min: Double? = null, val max: Double? = null, val log: Boolean = false)

/** Reference line with a short label. */
class Guide(val value: Double, val label: String, val color: Color, val vertical: Boolean = true)

@Stable
class PlotState {
    /** Visible window, as fractions of the full range. */
    var x0 by mutableStateOf(0.0)
    var x1 by mutableStateOf(1.0)
    var cursorA by mutableStateOf<Double?>(null)
    var cursorB by mutableStateOf<Double?>(null)
    var activeB by mutableStateOf(false)
    val zoomed: Boolean get() = x0 > 1e-9 || x1 < 1 - 1e-9

    fun reset() { x0 = 0.0; x1 = 1.0 }

    fun zoom(factor: Double, at: Double) {
        val w = ((x1 - x0) / factor).coerceIn(1.0 / 5000, 1.0)
        val focus = x0 + at * (x1 - x0)
        setWindow(focus - at * w, w)
    }

    fun pan(fraction: Double) = setWindow(x0 - fraction * (x1 - x0), x1 - x0)

    private fun setWindow(start: Double, w: Double) {
        x0 = start.coerceIn(0.0, 1.0 - w)
        x1 = x0 + w
    }
}

@Composable
fun rememberPlotState(): PlotState = remember { PlotState() }

private class Frame(val rect: Rect, val xMin: Double, val xMax: Double, val yMin: Double, val yMax: Double) {
    fun px(x: Double): Float = (rect.left + (x - xMin) / (xMax - xMin) * rect.width).toFloat()
    fun py(y: Double): Float = (rect.bottom - (y - yMin) / (yMax - yMin) * rect.height).toFloat()
}

/**
 * Instrument-style plot: two fingers to zoom horizontally, one finger sideways to pan,
 * tap to place a cursor, double tap to go back to the full view.
 * Vertical drags are left to the page.
 */
@OptIn(ExperimentalTextApi::class)
@Composable
fun Plot(
    series: List<Series>,
    x: Axis,
    y: Axis,
    modifier: Modifier = Modifier,
    height: Dp = 200.dp,
    guides: List<Guide> = emptyList(),
    state: PlotState = rememberPlotState(),
    cursors: Boolean = true,
    equalAspect: Boolean = false,
    background: (DrawScope.(toX: (Double) -> Float, toY: (Double) -> Float, area: Rect) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val mono = LocalMono.current
    val style = TextStyle(color = Lab.TextDim, fontSize = 10.sp, fontFamily = mono)
    val shown = remember(series, y.log) { if (y.log) series.map(::logSeries) else series }
    val bounds = remember(shown, x, y) { bounds(shown, x, y) }
    val full = rememberUpdatedState(bounds)
    val areaHolder = remember { arrayOf(Rect.Zero) }
    val spoken = remember(series, x, y) {
        tr("Grafico: ${y.label} in funzione di ${x.label}. Serie: ", "Chart: ${y.label} as a function of ${x.label}. Series: ") + series.filter { it.inLegend }.joinToString { it.label } +
            tr(". ${x.label} da ${compact(bounds[0])} a ${compact(bounds[1])} ${x.unit}.", ". ${x.label} from ${compact(bounds[0])} to ${compact(bounds[1])} ${x.unit}.")
    }

    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(6.dp)).background(Lab.Screen)
                .semantics { contentDescription = spoken }
                .pointerInput(state, cursors) {
                    var lastTap = 0L
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val area = areaHolder[0]
                        if (area.width <= 0f) return@awaitEachGesture
                        val slop = viewConfiguration.touchSlop
                        var moved = Offset.Zero
                        var mode = 0 // 0 = undecided, 1 = pan, 2 = zoom, 3 = left to the page, 4/5 = cursor A/B
                        fun toData(px: Float): Double {
                            val b = full.value
                            val w = state.x0 + ((px - area.left) / area.width).coerceIn(0f, 1f) * (state.x1 - state.x0)
                            return b[0] + w * (b[1] - b[0])
                        }
                        fun distanceTo(c: Double?): Float {
                            if (c == null) return Float.MAX_VALUE
                            val b = full.value
                            val f = ((c - b[0]) / (b[1] - b[0]) - state.x0) / (state.x1 - state.x0)
                            return abs(area.left + f.toFloat() * area.width - down.position.x)
                        }
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed == 0) {
                                if (mode == 0 && !event.changes.any { it.isConsumed }) {
                                    val now = event.changes.first().uptimeMillis
                                    if (now - lastTap < 300) { state.reset(); lastTap = 0 } else {
                                        lastTap = now
                                        if (cursors) {
                                            if (state.activeB) state.cursorB = toData(down.position.x) else state.cursorA = toData(down.position.x)
                                        }
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                                break
                            }
                            if (pressed >= 2) {
                                mode = 2
                                val z = event.calculateZoom()
                                val c = event.calculateCentroid(useCurrent = true)
                                if (c != Offset.Unspecified) state.zoom(z.toDouble(), ((c.x - area.left) / area.width).toDouble().coerceIn(0.0, 1.0))
                                state.pan((event.calculatePan().x / area.width).toDouble())
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                                continue
                            }
                            val change = event.changes.first { it.pressed }
                            if (mode == 0) {
                                if (change.isConsumed) { mode = 3; continue }
                                moved += change.position - change.previousPosition
                                if (moved.getDistance() > slop) {
                                    mode = when {
                                        abs(moved.y) > abs(moved.x) -> 3
                                        cursors && distanceTo(state.cursorA) < 24.dp.toPx() -> 4
                                        cursors && distanceTo(state.cursorB) < 24.dp.toPx() -> 5
                                        else -> 1
                                    }
                                }
                            }
                            when (mode) {
                                1 -> { state.pan(((change.position.x - change.previousPosition.x) / area.width).toDouble()); change.consume() }
                                4 -> { state.cursorA = toData(change.position.x); change.consume() }
                                5 -> { state.cursorB = toData(change.position.x); change.consume() }
                            }
                        }
                    }
                },
        ) {
            val left = 46.dp.toPx()
            val right = 10.dp.toPx()
            val top = 24.dp.toPx()
            val bottom = 32.dp.toPx()
            var rect = Rect(left, top, size.width - right, size.height - bottom)
            if (rect.width <= 1f || rect.height <= 1f) return@Canvas
            var yLow = bounds[2]
            var yHigh = bounds[3]
            var xLow = bounds[0]
            var xHigh = bounds[1]
            if (equalAspect) {
                val side = min(rect.width, rect.height)
                rect = Rect(Offset(rect.left + (rect.width - side) / 2, rect.top), Size(side, side))
                val half = max(max(abs(xLow), abs(xHigh)), max(abs(yLow), abs(yHigh)))
                xLow = -half; xHigh = half; yLow = -half; yHigh = half
            }
            areaHolder[0] = rect
            val span = xHigh - xLow
            val f = Frame(rect, xLow + state.x0 * span, xLow + state.x1 * span, yLow, yHigh)
            grid(f, x, y, measurer, style)
            clipRect(rect.left, rect.top, rect.right, rect.bottom) {
                background?.invoke(this, f::px, f::py, rect)
                val taken = ArrayList<Rect>()
                for (g in guides) guide(f, g, measurer, style, y.log, taken)
                for (s in shown) series(f, s)
                cursor(f, state.cursorA, "A", measurer, style.copy(color = Lab.Text))
                cursor(f, state.cursorB, "B", measurer, style.copy(color = Lab.Text))
            }
        }
        val legend = series.filter { it.inLegend }
        if (legend.size > 1) Legend(legend)
        if (cursors && (state.cursorA != null || state.cursorB != null || state.zoomed)) Readout(state, series, x, y, bounds)
    }
}

private fun logSeries(s: Series): Series = Series(
    s.label, s.x, DoubleArray(s.y.size) { if (s.y[it] > 0) log10(s.y[it]) else Double.NaN }, s.color, s.draw,
    s.upper?.let { u -> DoubleArray(u.size) { if (u[it] > 0) log10(u[it]) else Double.NaN } }, s.barWidth, s.dashed, s.width, s.pointRadius, s.inLegend,
)

private fun bounds(series: List<Series>, x: Axis, y: Axis): DoubleArray {
    var a = Double.POSITIVE_INFINITY; var b = Double.NEGATIVE_INFINITY
    var c = Double.POSITIVE_INFINITY; var d = Double.NEGATIVE_INFINITY
    for (s in series) {
        val half = if (s.draw == Draw.BARS) s.barWidth / 2 else 0.0
        for (v in s.x) if (!v.isNaN()) { a = min(a, v - half); b = max(b, v + half) }
        for (v in s.y) if (!v.isNaN()) { c = min(c, v); d = max(d, v) }
        s.upper?.forEach { v -> if (!v.isNaN()) { c = min(c, v); d = max(d, v) } }
        if (s.draw == Draw.BARS || s.draw == Draw.STEM) { c = min(c, 0.0); d = max(d, 0.0) }
    }
    if (a > b) { a = 0.0; b = 1.0 }
    if (c > d) { c = 0.0; d = 1.0 }
    val pad = if (d > c) (d - c) * 0.08 else max(abs(c) * 0.1, 0.5)
    val barsOnly = series.isNotEmpty() && series.all { it.draw == Draw.BARS }
    fun yBound(v: Double?): Double? = if (v == null) null else if (y.log) log10(v) else v
    // Points are discs: without a margin the first and the last would be cut in half.
    val side = if (series.any { it.draw == Draw.POINTS }) (b - a) * 0.02 else 0.0
    val xa = x.min ?: (a - side)
    val xb = x.max ?: (b + side)
    val ya = yBound(y.min) ?: if (barsOnly && c >= 0) 0.0 else c - pad
    val yb = yBound(y.max) ?: (d + pad)
    return doubleArrayOf(xa, if (xb > xa) xb else xa + 1, ya, if (yb > ya) yb else ya + 1)
}

private fun DrawScope.grid(f: Frame, x: Axis, y: Axis, measurer: TextMeasurer, style: TextStyle) {
    val hair = 1f
    val xt = niceTicks(f.xMin, f.xMax, (f.rect.width / 72.dp.toPx()).toInt().coerceIn(2, 10))
    val yt = if (y.log) {
        val from = floor(f.yMin).toInt()
        val to = floor(f.yMax + 1e-9).toInt()
        val every = ((to - from) / 6).coerceAtLeast(1)
        (from..to step every).map { it.toDouble() }.filter { it >= f.yMin - 1e-9 }.toDoubleArray()
    } else niceTicks(f.yMin, f.yMax, (f.rect.height / 34.dp.toPx()).toInt().coerceIn(2, 8))
    val xs = if (xt.size > 1) xt[1] - xt[0] else 0.0
    val ys = if (yt.size > 1) yt[1] - yt[0] else 0.0
    for (t in xt) {
        val px = f.px(t)
        drawLine(Lab.Grid, Offset(px, f.rect.top), Offset(px, f.rect.bottom), hair)
        val l = measurer.measure(tickLabel(t, xs, false), style)
        val at = (px - l.size.width / 2f).coerceIn(0f, max(0f, size.width - l.size.width))
        drawText(l, topLeft = Offset(at, f.rect.bottom + 3.dp.toPx()))
    }
    for (t in yt) {
        val py = f.py(t)
        drawLine(Lab.Grid, Offset(f.rect.left, py), Offset(f.rect.right, py), hair)
        val l = measurer.measure(tickLabel(t, ys, y.log), style)
        drawText(l, topLeft = Offset(max(0f, f.rect.left - l.size.width - 4.dp.toPx()), py - l.size.height / 2f))
    }
    if (!y.log && f.yMin < 0 && f.yMax > 0) drawLine(Lab.Line, Offset(f.rect.left, f.py(0.0)), Offset(f.rect.right, f.py(0.0)), 1.5f)
    drawLine(Lab.Line, Offset(f.rect.left, f.rect.bottom), Offset(f.rect.right, f.rect.bottom), 1.5f)
    val title = measurer.measure(y.label + if (y.unit.isEmpty()) "" else " [${y.unit}]", style)
    drawText(title, topLeft = Offset(6.dp.toPx(), 3.dp.toPx()))
    val xl = measurer.measure(x.label + if (x.unit.isEmpty()) "" else " [${x.unit}]", style)
    drawText(xl, topLeft = Offset(max(0f, size.width - 10.dp.toPx() - xl.size.width), size.height - xl.size.height - 1.dp.toPx()))
}

private fun DrawScope.guide(f: Frame, g: Guide, measurer: TextMeasurer, style: TextStyle, log: Boolean, taken: MutableList<Rect>) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
    val l = measurer.measure(g.label, style)
    if (g.vertical) {
        if (g.value < f.xMin || g.value > f.xMax) return
        val px = f.px(g.value)
        drawLine(g.color, Offset(px, f.rect.top), Offset(px, f.rect.bottom), 1.2.dp.toPx(), pathEffect = dash)
        val at = if (px + l.size.width + 6.dp.toPx() < f.rect.right) px + 4.dp.toPx() else px - l.size.width - 4.dp.toPx()
        // If the label covers another one, it moves down a line.
        var box = Rect(Offset(at, f.rect.top + 1.dp.toPx()), Size(l.size.width + 3.dp.toPx(), l.size.height.toFloat()))
        while (taken.any { it.overlaps(box) }) box = box.translate(0f, l.size.height.toFloat())
        taken += box
        drawText(l, topLeft = box.topLeft)
    } else {
        val v = if (log) log10(g.value) else g.value
        if (v < f.yMin || v > f.yMax) return
        val py = f.py(v)
        drawLine(g.color, Offset(f.rect.left, py), Offset(f.rect.right, py), 1.2.dp.toPx(), pathEffect = dash)
        val ty = if (py - l.size.height - 1 > f.rect.top) py - l.size.height - 1 else py + 1
        drawText(l, topLeft = Offset(f.rect.right - l.size.width - 3.dp.toPx(), ty))
    }
}

private fun lowerIndex(x: DoubleArray, v: Double): Int {
    var lo = 0
    var hi = x.size
    while (lo < hi) {
        val m = (lo + hi) ushr 1
        if (x[m] < v) lo = m + 1 else hi = m
    }
    return lo
}

private fun DrawScope.series(f: Frame, s: Series) {
    if (s.x.isEmpty()) return
    val stroke = Stroke(
        s.width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round,
        pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null,
    )
    if (s.draw == Draw.POINTS) {
        val r = s.pointRadius.dp.toPx()
        for (i in s.x.indices) if (!s.y[i].isNaN() && s.x[i] in f.xMin..f.xMax) {
            drawCircle(Lab.Screen, r + 1.dp.toPx(), Offset(f.px(s.x[i]), f.py(s.y[i])))
            drawCircle(s.color, r, Offset(f.px(s.x[i]), f.py(s.y[i])))
        }
        return
    }
    if (s.draw == Draw.PATH) {
        val path = Path()
        var pen = false
        for (i in s.x.indices) {
            if (s.y[i].isNaN() || s.x[i].isNaN()) { pen = false; continue }
            if (pen) path.lineTo(f.px(s.x[i]), f.py(s.y[i])) else path.moveTo(f.px(s.x[i]), f.py(s.y[i]))
            pen = true
        }
        drawPath(path, s.color, style = stroke)
        return
    }
    val from = max(0, lowerIndex(s.x, f.xMin) - 1)
    val to = min(s.x.size - 1, lowerIndex(s.x, f.xMax) + 1)
    when (s.draw) {
        Draw.BARS -> {
            val gap = 1.dp.toPx()
            val base = f.py(max(0.0, f.yMin))
            for (i in from..to) {
                val a = f.px(s.x[i] - s.barWidth / 2) + gap / 2
                val b = f.px(s.x[i] + s.barWidth / 2) - gap / 2
                val t = f.py(s.y[i])
                if (s.y[i] != 0.0 && !s.y[i].isNaN()) drawRect(s.color, Offset(a, min(t, base)), Size(max(1f, b - a), abs(base - t)))
            }
        }
        Draw.STEM -> for (i in from..to) if (!s.y[i].isNaN()) {
            val p = Offset(f.px(s.x[i]), f.py(s.y[i]))
            drawLine(s.color, Offset(p.x, f.py(0.0)), p, 1.5.dp.toPx())
            drawCircle(s.color, s.pointRadius.dp.toPx(), p)
        }
        Draw.BAND -> {
            val up = s.upper ?: return
            val path = Path()
            var open = false
            fun flush(a: Int, b: Int) {
                if (b < a) return
                path.moveTo(f.px(s.x[a]), f.py(up[a]))
                for (i in a + 1..b) path.lineTo(f.px(s.x[i]), f.py(up[i]))
                for (i in b downTo a) path.lineTo(f.px(s.x[i]), f.py(s.y[i]))
                path.close()
            }
            var start = from
            for (i in from..to) {
                val ok = !s.y[i].isNaN() && !up[i].isNaN()
                if (ok && !open) { start = i; open = true }
                if (!ok && open) { flush(start, i - 1); open = false }
            }
            if (open) flush(start, to)
            drawPath(path, s.color.copy(alpha = 0.22f))
        }
        else -> {
            val step = s.draw == Draw.STEP
            val path = Path()
            val columns = f.rect.width.toInt().coerceAtLeast(1)
            if (to - from > columns * 3) {
                // More points than pixels: draw the excursion of each column, like a digital oscilloscope.
                var i = from
                var first = true
                while (i <= to) {
                    val col = f.px(s.x[i]).toInt()
                    var lo = s.y[i]
                    var hi = s.y[i]
                    val enter = s.y[i]
                    var exit = enter
                    while (i <= to && f.px(s.x[i]).toInt() == col) {
                        val v = s.y[i]
                        if (v < lo) lo = v
                        if (v > hi) hi = v
                        exit = v
                        i++
                    }
                    val px = col.toFloat()
                    if (first) { path.moveTo(px, f.py(enter)); first = false } else path.lineTo(px, f.py(enter))
                    path.lineTo(px, f.py(lo)); path.lineTo(px, f.py(hi)); path.lineTo(px, f.py(exit))
                }
            } else {
                var pen = false
                for (i in from..to) {
                    if (s.y[i].isNaN()) { pen = false; continue }
                    val px = f.px(s.x[i])
                    val py = f.py(s.y[i])
                    if (!pen) path.moveTo(px, py) else {
                        if (step) path.lineTo(px, f.py(s.y[i - 1]))
                        path.lineTo(px, py)
                    }
                    pen = true
                }
            }
            drawPath(path, s.color, style = stroke)
        }
    }
}

private fun DrawScope.cursor(f: Frame, at: Double?, name: String, measurer: TextMeasurer, style: TextStyle) {
    if (at == null || at < f.xMin || at > f.xMax) return
    val px = f.px(at)
    drawLine(Lab.Text, Offset(px, f.rect.top), Offset(px, f.rect.bottom), 1.dp.toPx())
    val l = measurer.measure(name, style)
    val w = l.size.width + 8.dp.toPx()
    drawRect(Lab.PanelHigh, Offset(px - w / 2, f.rect.bottom - l.size.height - 2.dp.toPx()), Size(w, l.size.height + 2.dp.toPx()))
    drawText(l, topLeft = Offset(px - l.size.width / 2f, f.rect.bottom - l.size.height - 1.dp.toPx()))
}

@Composable
private fun Legend(series: List<Series>) {
    WrapRow(Modifier.padding(top = 6.dp), 14.dp, 4.dp) {
        for (s in series) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(9.dp).clip(if (s.draw == Draw.POINTS) CircleShape else RoundedCornerShape(2.dp)).background(if (s.draw == Draw.BAND) s.color.copy(alpha = 0.4f) else s.color))
            Text(s.label, style = MaterialTheme.typography.labelSmall, color = Lab.TextDim)
        }
    }
}

/** Value of the series at the point closest to [at] (or the one in force, for steps). */
private fun valueAt(s: Series, at: Double): Double? {
    if (s.x.isEmpty() || s.draw == Draw.POINTS || s.draw == Draw.PATH || s.draw == Draw.BAND) return null
    val i = lowerIndex(s.x, at)
    val k = when {
        s.draw == Draw.STEP -> if (i < s.x.size && s.x[i] == at) i else i - 1
        i == 0 -> 0
        i >= s.x.size -> s.x.size - 1
        at - s.x[i - 1] < s.x[i] - at -> i - 1
        else -> i
    }.coerceIn(0, s.x.size - 1)
    return s.y[k].takeIf { !it.isNaN() }
}

@Composable
private fun Readout(state: PlotState, series: List<Series>, x: Axis, y: Axis, bounds: DoubleArray) {
    val mono = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalMono.current)
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        fun line(name: String, at: Double): String = "$name  ${compact(at, 4)} ${x.unit}".trimEnd() + "  →  " +
            series.filter { it.inLegend }.mapNotNull { s -> valueAt(s, at)?.let { compact(it, 4) } }.take(4).joinToString("  ·  ").ifEmpty { "–" } +
            if (y.unit.isEmpty()) "" else " ${y.unit}"
        state.cursorA?.let { Text(line("A", it), style = mono, color = Lab.Text) }
        state.cursorB?.let { Text(line("B", it), style = mono, color = Lab.Text) }
        val a = state.cursorA
        val b = state.cursorB
        if (a != null && b != null) {
            val d = abs(b - a)
            val inverse = if (d > 0 && x.unit in INVERSE) "   1/Δ ${compact(1 / d, 4)} ${INVERSE[x.unit]}" else ""
            Text("Δ  ${compact(d, 4)} ${x.unit}$inverse", style = mono, color = Lab.AmberText)
        }
        WrapRow(Modifier.fillMaxWidth(), 6.dp, 4.dp) {
            LabChip(tr("Cursore A", "Cursor A"), !state.activeB) { state.activeB = false; if (state.cursorA == null) state.cursorA = middle(state, bounds) }
            LabChip(tr("Cursore B", "Cursor B"), state.activeB) { state.activeB = true; if (state.cursorB == null) state.cursorB = middle(state, bounds) }
            LabChip(tr("Togli", "Remove"), false) { state.cursorA = null; state.cursorB = null; state.activeB = false; state.reset() }
        }
    }
}

private fun middle(s: PlotState, b: DoubleArray): Double = b[0] + (s.x0 + 0.6 * (s.x1 - s.x0)) * (b[1] - b[0])

private val INVERSE = mapOf("s" to "Hz", "ms" to "kHz", "µs" to "MHz")
