package app.radiolab.ui.plot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas as BitmapCanvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.radiolab.core.plot.compact
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LocalMono
import kotlin.math.roundToInt

/** Map of `z[column][row]` values, with rows from bottom to top. */
class HeatData(val x: DoubleArray, val y: DoubleArray, val z: Array<DoubleArray>)

@Composable
fun Heatmap(data: HeatData, x: Axis, y: Axis, zLabel: String, low: Double, high: Double, modifier: Modifier = Modifier, height: Dp = 200.dp, points: List<Series> = emptyList(), state: PlotState = rememberPlotState(), controls: Boolean = true) {
    if (data.x.size < 2 || data.y.size < 2) return
    val image = remember(data, low, high) {
        val w = data.x.size
        val h = data.y.size
        val bmp = ImageBitmap(w, h)
        val canvas = BitmapCanvas(bmp)
        val paint = Paint().apply { isAntiAlias = false }
        for (i in 0 until w) for (j in 0 until h) {
            paint.color = Lab.heat(((data.z[i][j] - low) / (high - low)).toFloat())
            canvas.drawRect(Rect(i.toFloat(), (h - 1 - j).toFloat(), i + 1f, (h - j).toFloat()), paint)
        }
        bmp
    }
    val dx = (data.x[1] - data.x[0]) / 2
    val dy = (data.y[1] - data.y[0]) / 2
    val ax = x.copy(min = x.min ?: (data.x.first() - dx), max = x.max ?: (data.x.last() + dx))
    val ay = y.copy(min = y.min ?: (data.y.first() - dy), max = y.max ?: (data.y.last() + dy))
    val series = remember(points) { points.ifEmpty { listOf(Series("", doubleArrayOf(), doubleArrayOf(), Lab.Cyan, inLegend = false)) } }
    Column(modifier) {
        Plot(series, ax, ay, height = height, state = state, controls = controls, pick = { px, py ->
            val i = ((px - data.x.first()) / (data.x.last() - data.x.first()) * (data.x.size - 1)).roundToInt().coerceIn(data.x.indices)
            val j = ((py - data.y.first()) / (data.y.last() - data.y.first()) * (data.y.size - 1)).roundToInt().coerceIn(data.y.indices)
            "${compact(data.z[i][j], 4)} $zLabel".trimEnd()
        }, background = { px, py, _ ->
            val l = px(data.x.first() - dx)
            val r = px(data.x.last() + dx)
            val t = py(data.y.last() + dy)
            val b = py(data.y.first() - dy)
            drawImage(image, dstOffset = IntOffset(l.toInt(), t.toInt()), dstSize = IntSize((r - l).toInt().coerceAtLeast(1), (b - t).toInt().coerceAtLeast(1)), filterQuality = FilterQuality.None)
        })
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val mono = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalMono.current)
            Text(compact(low), style = mono, color = Lab.TextDim)
            Canvas(Modifier.width(110.dp).height(8.dp)) {
                val n = 40
                for (i in 0 until n) drawRect(Lab.heat(i / (n - 1f)), androidx.compose.ui.geometry.Offset(size.width * i / n, 0f), androidx.compose.ui.geometry.Size(size.width / n + 1, size.height))
            }
            Text("${compact(high)}  $zLabel", style = mono, color = Lab.TextDim)
        }
    }
}
