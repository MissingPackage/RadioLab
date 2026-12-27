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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.radiolab.core.plot.compact
import app.radiolab.core.plot.ticks
import app.radiolab.core.tr
import app.radiolab.ui.components.LabChip
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LocalMono
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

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

/** With [names] the positions 0, 1, 2… carry a name instead of a number. */
data class Axis(val label: String, val unit: String = "", val min: Double? = null, val max: Double? = null, val log: Boolean = false, val names: List<String> = emptyList()) {
    /** From the position on the axis, which is a power of ten if the axis is logarithmic, to the value. */
    fun value(at: Double) = if (log) 10.0.pow(at) else at
}

/** Reference line with a short label. */
class Guide(val value: Double, val label: String, val color: Color, val vertical: Boolean = true)

/** A place marked on a plot: a vertical line, or a point if it has a [y]. Then [owner] is the plot it was taken from. */
class Mark(val x: Double, val y: Double? = null, val owner: Any? = null)

/** Horizontal window and cursors. Plots that share it move together. */
@Stable
class PlotState {
    /** Visible window, as fractions of the full range. */
    var x0 by mutableStateOf(0.0)
    var x1 by mutableStateOf(1.0)
    var cursorA by mutableStateOf<Mark?>(null)
    var cursorB by mutableStateOf<Mark?>(null)
    var activeB by mutableStateOf(false)
    val zoomed: Boolean get() = x0 > 1e-9 || x1 < 1 - 1e-9

    fun reset() { x0 = 0.0; x1 = 1.0 }

    fun zoom(factor: Double, at: Double) = zoomed(x0, x1, factor, at) { a, b -> x0 = a; x1 = b }
    fun pan(fraction: Double) = moved(x0, x1, fraction) { a, b -> x0 = a; x1 = b }
}

/** Vertical window of one plot. */
@Stable
private class Vertical {
    var y0 by mutableStateOf(0.0)
    var y1 by mutableStateOf(1.0)
    val zoomed: Boolean get() = y0 > 1e-9 || y1 < 1 - 1e-9

    fun reset() { y0 = 0.0; y1 = 1.0 }
    fun zoom(factor: Double, at: Double) = zoomed(y0, y1, factor, at) { a, b -> y0 = a; y1 = b }
    fun pan(fraction: Double) = moved(y0, y1, fraction) { a, b -> y0 = a; y1 = b }
}

private inline fun zoomed(from: Double, to: Double, factor: Double, at: Double, set: (Double, Double) -> Unit) {
    val w = ((to - from) / factor).coerceIn(1.0 / 5000, 1.0)
    val start = (from + at * (to - from) - at * w).coerceIn(0.0, 1.0 - w)
    set(start, start + w)
}

private inline fun moved(from: Double, to: Double, fraction: Double, set: (Double, Double) -> Unit) {
    val w = to - from
    val start = (from - fraction * w).coerceIn(0.0, 1.0 - w)
    set(start, start + w)
}

@Composable
fun rememberPlotState(): PlotState = remember { PlotState() }

private class Frame(val rect: Rect, val xMin: Double, val xMax: Double, val yMin: Double, val yMax: Double) {
    fun px(x: Double): Float = (rect.left + (x - xMin) / (xMax - xMin) * rect.width).toFloat()
    fun py(y: Double): Float = (rect.bottom - (y - yMin) / (yMax - yMin) * rect.height).toFloat()
    fun x(px: Float): Double = xMin + ((px - rect.left) / rect.width).coerceIn(0f, 1f) * (xMax - xMin)
    fun y(py: Float): Double = yMin + ((rect.bottom - py) / rect.height).coerceIn(0f, 1f) * (yMax - yMin)
}

/**
 * Instrument-style plot. Two fingers side by side zoom horizontally, one above the other
 * vertically, askew in both directions. One finger sideways pans, a tap places a cursor, or marks
 * the nearest point of a cloud, and a double tap goes back to the full view.
 * Vertical drags are left to the page, unless the plot is zoomed vertically.
 *
 * [pick] says what is at a place of a map: then every tap marks a point. [controls] shows the
 * keys of the cursors, which plots with the same [state] need only once.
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
    pick: ((Double, Double) -> String)? = null,
    controls: Boolean = true,
    background: (DrawScope.(toX: (Double) -> Float, toY: (Double) -> Float, area: Rect) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val mono = LocalMono.current
    val style = TextStyle(color = Lab.TextDim, fontSize = 10.sp, fontFamily = mono)
    val shown = remember(series, x.log, y.log) { if (x.log || y.log) series.map { logSeries(it, x.log, y.log) } else series }
    val bounds = remember(shown, x, y) { bounds(shown, x, y) }
    val vertical = remember { Vertical() }
    val held = remember { arrayOfNulls<Frame>(1) }
    val visible = rememberUpdatedState(shown)
    val picking = rememberUpdatedState(pick != null)
    val equal = rememberUpdatedState(equalAspect)
    val spoken = remember(series, x, y) {
        tr("Grafico: ${y.label} in funzione di ${x.label}. Serie: ", "Chart: ${y.label} as a function of ${x.label}. Series: ") + series.filter { it.inLegend }.joinToString { it.label } +
            tr(". ${x.label} da ${compact(x.value(bounds[0]))} a ${compact(x.value(bounds[1]))} ${x.unit}.", ". ${x.label} from ${compact(x.value(bounds[0]))} to ${compact(x.value(bounds[1]))} ${x.unit}.")
    }

    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(6.dp)).background(Lab.Screen)
                .semantics { contentDescription = spoken }
                .pointerInput(state, cursors) {
                    var lastTap = 0L
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val f = held[0] ?: return@awaitEachGesture
                        val area = f.rect
                        if (area.width <= 0f) return@awaitEachGesture
                        val slop = viewConfiguration.touchSlop
                        var moved = Offset.Zero
                        var mode = 0 // 0 = undecided, 1 = pan, 2 = zoom, 3 = left to the page, 4/5 = cursor A/B
                        fun distanceTo(c: Mark?): Float = if (c == null) Float.MAX_VALUE else abs(f.px(c.x) - down.position.x)
                        fun mark(at: Offset): Mark = when {
                            picking.value || equal.value -> nearest(f, visible.value, at, 24.dp.toPx()) ?: Mark(f.x(at.x), f.y(at.y), held)
                            else -> nearest(f, visible.value, at, 20.dp.toPx()) ?: Mark(f.x(at.x))
                        }.let { if (it.y == null) it else Mark(it.x, it.y, held) }
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed == 0) {
                                if (mode == 0 && !event.changes.any { it.isConsumed }) {
                                    val now = event.changes.first().uptimeMillis
                                    if (now - lastTap < 300) { state.reset(); vertical.reset(); lastTap = 0 } else {
                                        lastTap = now
                                        if (cursors) {
                                            if (state.activeB) state.cursorB = mark(down.position) else state.cursorA = mark(down.position)
                                        }
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                                break
                            }
                            if (pressed >= 2) {
                                mode = 2
                                val c = event.calculateCentroid(useCurrent = true)
                                val fingers = event.changes.filter { it.pressed }
                                val between = fingers[0].position - fingers[1].position
                                val z = event.calculateZoom().toDouble()
                                if (c != Offset.Unspecified) {
                                    val wide = abs(between.x) > 0.4f * abs(between.y)
                                    val tall = abs(between.y) > 0.4f * abs(between.x)
                                    if (wide || equal.value) state.zoom(z, ((c.x - area.left) / area.width).toDouble().coerceIn(0.0, 1.0))
                                    if (tall || equal.value) vertical.zoom(z, ((area.bottom - c.y) / area.height).toDouble().coerceIn(0.0, 1.0))
                                }
                                val pan = event.calculatePan()
                                state.pan((pan.x / area.width).toDouble())
                                vertical.pan((-pan.y / area.height).toDouble())
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                                continue
                            }
                            val change = event.changes.first { it.pressed }
                            if (mode == 0) {
                                if (change.isConsumed) { mode = 3; continue }
                                moved += change.position - change.previousPosition
                                if (moved.getDistance() > slop) {
                                    mode = when {
                                        abs(moved.y) > abs(moved.x) && !vertical.zoomed -> 3
                                        cursors && distanceTo(state.cursorA) < 24.dp.toPx() -> 4
                                        cursors && distanceTo(state.cursorB) < 24.dp.toPx() -> 5
                                        else -> 1
                                    }
                                }
                            }
                            when (mode) {
                                1 -> {
                                    val by = change.position - change.previousPosition
                                    state.pan((by.x / area.width).toDouble())
                                    vertical.pan((-by.y / area.height).toDouble())
                                    change.consume()
                                }
                                4 -> { state.cursorA = mark(change.position); change.consume() }
                                5 -> { state.cursorB = mark(change.position); change.consume() }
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
            val span = xHigh - xLow
            val rise = yHigh - yLow
            val f = Frame(rect, xLow + state.x0 * span, xLow + state.x1 * span, yLow + vertical.y0 * rise, yLow + vertical.y1 * rise)
            held[0] = f
            grid(f, x, y, measurer, style)
            clipRect(rect.left, rect.top, rect.right, rect.bottom) {
                background?.invoke(this, f::px, f::py, rect)
                val taken = ArrayList<Rect>()
                for (g in guides) guide(f, g, measurer, style, x.log, y.log, taken)
                for (s in shown) series(f, s)
                cursor(f, state.cursorA, "A", held, shown, measurer, style.copy(color = Lab.Text))
                cursor(f, state.cursorB, "B", held, shown, measurer, style.copy(color = Lab.Text))
            }
        }
        val legend = series.filter { it.inLegend }
        if (legend.size > 1) Legend(legend)
        if (cursors && (state.cursorA != null || state.cursorB != null)) Readout(state, held, shown, x, y, pick)
        if (controls && (vertical.zoomed || state.zoomed || cursors && (state.cursorA != null || state.cursorB != null))) WrapRow(Modifier.fillMaxWidth().padding(top = 2.dp), 6.dp, 4.dp) {
            val middle = Mark(bounds[0] + (state.x0 + 0.6 * (state.x1 - state.x0)) * (bounds[1] - bounds[0]))
            if (cursors) {
                LabChip(tr("Cursore A", "Cursor A"), !state.activeB) { state.activeB = false; if (state.cursorA == null) state.cursorA = middle }
                LabChip(tr("Cursore B", "Cursor B"), state.activeB) { state.activeB = true; if (state.cursorB == null) state.cursorB = middle }
            }
            if (state.cursorA != null || state.cursorB != null) LabChip(tr("Togli i cursori", "Remove the cursors"), false) { state.cursorA = null; state.cursorB = null; state.activeB = false }
            if (state.zoomed || vertical.zoomed) LabChip(tr("Vista intera", "Full view"), false) { state.reset(); vertical.reset() }
        }
    }
}

private fun logSeries(s: Series, across: Boolean, up: Boolean): Series {
    fun log(v: DoubleArray) = DoubleArray(v.size) { if (v[it] > 0) log10(v[it]) else Double.NaN }
    // A point without a place on the axis is left out: the positions must stay in increasing order.
    val keep = if (across && s.draw != Draw.POINTS && s.draw != Draw.PATH) s.x.indices.filter { s.x[it] > 0 }.toIntArray() else null
    fun kept(v: DoubleArray) = if (keep == null) v else DoubleArray(keep.size) { v[keep[it]] }
    return Series(
        s.label, kept(s.x).let { if (across) log(it) else it }, kept(s.y).let { if (up) log(it) else it }, s.color, s.draw,
        s.upper?.let { u -> kept(u).let { if (up) log(it) else it } }, s.barWidth, s.dashed, s.width, s.pointRadius, s.inLegend,
    )
}

/** The point of a cloud, or of a line that is not a function of x, closest to a finger. */
private fun nearest(f: Frame, series: List<Series>, at: Offset, within: Float): Mark? {
    var best = within * within
    var found: Mark? = null
    for (s in series) if (s.draw == Draw.POINTS || s.draw == Draw.PATH) for (i in s.x.indices) {
        val dx = f.px(s.x[i]) - at.x
        val dy = f.py(s.y[i]) - at.y
        val d = dx * dx + dy * dy
        if (d < best) { best = d; found = Mark(s.x[i], s.y[i]) } // Missing values give NaN, which is never smaller.
    }
    return found
}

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
    val bars = series.any { it.draw == Draw.BARS }
    fun bound(v: Double?, log: Boolean): Double? = if (v == null || !log) v else if (v > 0) log10(v) else null
    // Points are discs: without a margin the first and the last would be cut in half.
    val side = if (series.any { it.draw == Draw.POINTS }) (b - a) * 0.02 else 0.0
    val xa = bound(x.min, x.log) ?: (a - side)
    val xb = bound(x.max, x.log) ?: (b + side)
    val ya = bound(y.min, y.log) ?: if (bars && c >= 0) 0.0 else c - pad
    val yb = bound(y.max, y.log) ?: (d + pad)
    return doubleArrayOf(xa, if (xb > xa) xb else xa + 1, ya, if (yb > ya) yb else ya + 1)
}

private fun DrawScope.grid(f: Frame, x: Axis, y: Axis, measurer: TextMeasurer, style: TextStyle) {
    val hair = 1f
    val xt = ticks(f.xMin, f.xMax, (f.rect.width / 72.dp.toPx()).toInt().coerceIn(2, 10), x.log, x.names)
    val yt = ticks(f.yMin, f.yMax, (f.rect.height / 34.dp.toPx()).toInt().coerceIn(2, 8), y.log)
    for ((i, t) in xt.at.withIndex()) {
        val px = f.px(t)
        drawLine(Lab.Grid, Offset(px, f.rect.top), Offset(px, f.rect.bottom), hair)
        // A name that is too long for its place is cut, so that it does not cover the next one.
        val room = if (x.names.isEmpty() || xt.at.size < 2) Constraints() else Constraints(maxWidth = (f.px(xt.at[1]) - f.px(xt.at[0]) - 4.dp.toPx()).toInt().coerceAtLeast(1))
        val l = measurer.measure(xt.labels[i], style, TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = room)
        val at = (px - l.size.width / 2f).coerceIn(0f, max(0f, size.width - l.size.width))
        drawText(l, topLeft = Offset(at, f.rect.bottom + 3.dp.toPx()))
    }
    for ((i, t) in yt.at.withIndex()) {
        val py = f.py(t)
        drawLine(Lab.Grid, Offset(f.rect.left, py), Offset(f.rect.right, py), hair)
        val l = measurer.measure(yt.labels[i], style)
        drawText(l, topLeft = Offset(max(0f, f.rect.left - l.size.width - 4.dp.toPx()), py - l.size.height / 2f))
    }
    if (!y.log && f.yMin < 0 && f.yMax > 0) drawLine(Lab.Line, Offset(f.rect.left, f.py(0.0)), Offset(f.rect.right, f.py(0.0)), 1.5f)
    drawLine(Lab.Line, Offset(f.rect.left, f.rect.bottom), Offset(f.rect.right, f.rect.bottom), 1.5f)
    val title = measurer.measure(y.label + if (y.unit.isEmpty()) "" else " [${y.unit}]", style)
    drawText(title, topLeft = Offset(6.dp.toPx(), 3.dp.toPx()))
    val xl = measurer.measure(x.label + if (x.unit.isEmpty()) "" else " [${x.unit}]", style)
    drawText(xl, topLeft = Offset(max(0f, size.width - 10.dp.toPx() - xl.size.width), size.height - xl.size.height - 1.dp.toPx()))
}

private fun DrawScope.guide(f: Frame, g: Guide, measurer: TextMeasurer, style: TextStyle, logX: Boolean, logY: Boolean, taken: MutableList<Rect>) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
    val l = measurer.measure(g.label, style)
    if (g.vertical) {
        val at = if (logX) log10(g.value) else g.value
        if (!(at >= f.xMin && at <= f.xMax)) return
        val px = f.px(at)
        drawLine(g.color, Offset(px, f.rect.top), Offset(px, f.rect.bottom), 1.2.dp.toPx(), pathEffect = dash)
        val start = if (px + l.size.width + 6.dp.toPx() < f.rect.right) px + 4.dp.toPx() else px - l.size.width - 4.dp.toPx()
        // If the label covers another one, it moves down a line.
        var box = Rect(Offset(start, f.rect.top + 1.dp.toPx()), Size(l.size.width + 3.dp.toPx(), l.size.height.toFloat()))
        while (taken.any { it.overlaps(box) }) box = box.translate(0f, l.size.height.toFloat())
        taken += box
        drawText(l, topLeft = box.topLeft)
    } else {
        val v = if (logY) log10(g.value) else g.value
        if (!(v >= f.yMin && v <= f.yMax)) return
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

private fun DrawScope.cursor(f: Frame, mark: Mark?, name: String, here: Any, series: List<Series>, measurer: TextMeasurer, style: TextStyle) {
    if (mark == null || mark.x < f.xMin || mark.x > f.xMax) return
    val px = f.px(mark.x)
    val hair = 1.dp.toPx()
    drawLine(Lab.Text, Offset(px, f.rect.top), Offset(px, f.rect.bottom), hair)
    val ring = Stroke(1.5.dp.toPx())
    if (mark.y != null && mark.owner === here) {
        val py = f.py(mark.y)
        drawLine(Lab.Text, Offset(f.rect.left, py), Offset(f.rect.right, py), hair)
        drawCircle(Lab.Text, 6.dp.toPx(), Offset(px, py), style = ring)
    } else for (s in series) valueAt(s, mark.x)?.let { drawCircle(s.color, 4.dp.toPx(), Offset(px, f.py(it)), style = ring) }
    val l = measurer.measure(name, style)
    val w = l.size.width + 8.dp.toPx()
    drawRect(Lab.PanelHigh, Offset(px - w / 2, f.rect.bottom - l.size.height - 2.dp.toPx()), Size(w, l.size.height + 2.dp.toPx()))
    drawText(l, topLeft = Offset(px - l.size.width / 2f, f.rect.bottom - l.size.height - 1.dp.toPx()))
}

@Composable
internal fun Legend(series: List<Series>) {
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

/** What the cursors mark, and the differences between them. [series] and the cursors are in positions on the axes. */
@Composable
private fun Readout(state: PlotState, here: Any, series: List<Series>, x: Axis, y: Axis, pick: ((Double, Double) -> String)?) {
    val mono = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalMono.current)
    val named = series.filter { it.inLegend || series.size == 1 }

    /** The marked point, or the values of the lines under a vertical cursor. */
    fun values(m: Mark): List<Double?> = if (m.y != null && m.owner === here) listOf(m.y) else named.map { valueAt(it, m.x) }.let { v -> if (v.all { it == null }) emptyList() else v.take(4) }
    fun number(v: Double?) = if (v == null) "–" else compact(v, 4)
    fun line(name: String, m: Mark): String {
        val at = x.names.getOrNull(Math.rint(m.x).toInt()) ?: "${compact(x.value(m.x), 4)} ${x.unit}".trimEnd()
        val v = values(m)
        val unit = if (y.unit.isEmpty()) "" else " ${y.unit}"
        val map = if (pick != null && m.y != null && m.owner === here) "  →  " + pick(m.x, m.y) else ""
        return "$name  $at" + (if (v.isEmpty()) "" else "  →  " + v.joinToString("  ·  ") { number(it?.let(y::value)) } + unit) + map
    }
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val a = state.cursorA
        val b = state.cursorB
        a?.let { Text(line("A", it), style = mono, color = Lab.Text) }
        b?.let { Text(line("B", it), style = mono, color = Lab.Text) }
        if (a != null && b != null) {
            val d = x.value(b.x) - x.value(a.x)
            val inverse = if (d != 0.0 && x.unit in INVERSE) "   1/Δ ${compact(1 / abs(d), 4)} ${INVERSE[x.unit]}" else ""
            val va = values(a)
            val vb = values(b)
            val rise = if (va.isEmpty() || va.size != vb.size) "" else "  →  " + va.indices.joinToString("  ·  ") { i ->
                number(va[i]?.let { p -> vb[i]?.let { q -> y.value(q) - y.value(p) } })
            } + if (y.unit.isEmpty()) "" else " " + difference(y.unit)
            Text("Δ  ${compact(d, 4)} ${difference(x.unit)}$rise$inverse", style = mono, color = Lab.AmberText)
        }
    }
}

/** Subtracting two powers in dBm gives a ratio, in dB. */
private fun difference(unit: String) = if (unit == "dBm") "dB" else unit

private val INVERSE = mapOf("s" to "Hz", "ms" to "kHz", "µs" to "MHz", "Hz" to "s", "kHz" to "ms", "MHz" to "µs")
