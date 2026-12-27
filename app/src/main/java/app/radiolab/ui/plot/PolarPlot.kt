package app.radiolab.ui.plot

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.radiolab.core.plot.PolarScale
import app.radiolab.core.plot.compact
import app.radiolab.core.tr
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LocalMono
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Values around a centre: x of the [series] is the angle in radians, counterclockwise from the right. A tap reads the nearest point. */
@Composable
fun PolarPlot(series: List<Series>, scale: PolarScale, radius: Axis, height: Dp, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val style = TextStyle(color = Lab.TextDim, fontSize = 10.sp, fontFamily = LocalMono.current)
    var picked by remember(series) { mutableStateOf<Pair<Int, Int>?>(null) }
    val name = radius.label + if (radius.unit.isEmpty()) "" else " [${radius.unit}]"

    fun place(width: Float, tall: Float, margin: Float, s: Series, i: Int): Offset {
        val r = (min(width, tall) / 2 - margin) * scale.fraction(s.y[i])
        return Offset((width / 2 + cos(s.x[i]) * r).toFloat(), (tall / 2 - sin(s.x[i]) * r).toFloat())
    }

    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(6.dp)).background(Lab.Screen)
                .semantics { contentDescription = tr("Grafico polare: ${radius.label}. Serie: ", "Polar chart: ${radius.label}. Series: ") + series.filter { it.inLegend }.joinToString { it.label } }
                .pointerInput(series, scale) {
                    detectTapGestures { at ->
                        var best = Float.MAX_VALUE
                        for ((k, s) in series.withIndex()) for (i in s.x.indices) {
                            val d = (place(size.width.toFloat(), size.height.toFloat(), 26.dp.toPx(), s, i) - at).getDistanceSquared()
                            if (d < best) { best = d; picked = k to i }
                        }
                    }
                },
        ) {
            val margin = 26.dp.toPx()
            val edge = min(size.width, size.height) / 2 - margin
            if (edge <= 1f) return@Canvas
            for (d in 0 until 360 step 30) {
                val c = cos(Math.toRadians(d.toDouble())).toFloat()
                val s = sin(Math.toRadians(d.toDouble())).toFloat()
                drawLine(Lab.Grid, center, center + Offset(c * edge, -s * edge))
                val l = measurer.measure("$d°", style)
                val at = center + Offset(c * (edge + 14.dp.toPx()), -s * (edge + 11.dp.toPx()))
                drawText(l, topLeft = at - Offset(l.size.width / 2f, l.size.height / 2f))
            }
            for ((i, t) in scale.ticks.at.withIndex()) {
                val r = (edge * scale.fraction(t)).toFloat()
                drawCircle(if (i == scale.ticks.at.lastIndex) Lab.Line else Lab.Grid, r, style = Stroke(1f))
            }
            for ((k, s) in series.withIndex()) {
                if (s.draw == Draw.POINTS) {
                    for (i in s.x.indices) place(size.width, size.height, margin, s, i).let { if (!s.y[i].isNaN()) drawCircle(s.color, s.pointRadius.dp.toPx(), it) }
                } else {
                    val path = Path()
                    var pen = false
                    for (i in s.x.indices) {
                        if (s.y[i].isNaN() || s.x[i].isNaN()) { pen = false; continue }
                        val p = place(size.width, size.height, margin, s, i)
                        if (pen) path.lineTo(p.x, p.y) else path.moveTo(p.x, p.y)
                        pen = true
                    }
                    val dash = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null
                    drawPath(path, s.color, style = Stroke(s.width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash))
                }
                picked?.takeIf { it.first == k }?.let { (_, i) ->
                    val p = place(size.width, size.height, margin, s, i)
                    drawLine(Lab.Text, center, p, 1.dp.toPx())
                    drawCircle(Lab.Text, 6.dp.toPx(), p, style = Stroke(1.5.dp.toPx()))
                }
            }
            // On top of the lines, or the numbers near the centre could not be read.
            for ((i, t) in scale.ticks.at.withIndex()) {
                val l = measurer.measure(scale.ticks.labels[i], style)
                drawText(l, topLeft = center + Offset(3.dp.toPx(), -(edge * scale.fraction(t)).toFloat()))
            }
            val l = measurer.measure(name, style)
            drawText(l, topLeft = Offset(6.dp.toPx(), 3.dp.toPx()))
        }
        val legend = series.filter { it.inLegend }
        if (legend.size > 1) Legend(legend)
        picked?.let { (k, i) ->
            val s = series.getOrNull(k)?.takeIf { i < it.x.size } ?: return@let
            Text(
                "${compact(Math.toDegrees(s.x[i]), 4)}°  →  ${compact(s.y[i], 4)} ${radius.unit}".trimEnd() + if (series.size > 1 && s.label.isNotEmpty()) "  (${s.label})" else "",
                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalMono.current), color = Lab.Text,
            )
        }
    }
}
