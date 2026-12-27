package app.radiolab.ui.code

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import app.radiolab.core.Export
import app.radiolab.core.plot.PolarScale
import app.radiolab.core.python.PlotAxis
import app.radiolab.core.python.PlotDraw
import app.radiolab.core.python.PlotPanels
import app.radiolab.core.python.PlotSpec
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Draw
import app.radiolab.ui.plot.Guide
import app.radiolab.ui.plot.HeatData
import app.radiolab.ui.plot.Heatmap
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.PlotState
import app.radiolab.ui.plot.PolarPlot
import app.radiolab.ui.plot.Series
import app.radiolab.ui.theme.Lab

private val COLORS = mapOf("amber" to Lab.Amber, "cyan" to Lab.Cyan, "rose" to Lab.Rose, "violet" to Lab.Violet)

private fun series(spec: PlotSpec): List<Series> {
    val order = COLORS.values.toList()
    var next = 0
    return spec.series.map { s ->
        val given = COLORS[s.color]
        val position = if (given == null) next++ else 0
        val draw = when (s.draw) {
            PlotDraw.LINE -> Draw.LINE
            PlotDraw.PATH -> Draw.PATH
            PlotDraw.STEP -> Draw.STEP
            PlotDraw.STEM -> Draw.STEM
            PlotDraw.POINTS -> Draw.POINTS
            PlotDraw.BARS -> Draw.BARS
            PlotDraw.BAND -> Draw.BAND
        }
        // From the fifth series the colours start again, told apart by the dashes.
        Series(s.label, s.x, s.y, given ?: order[position % order.size], draw, s.upper, s.width ?: 1.0, s.dashed || position >= order.size, pointRadius = s.size?.toFloat() ?: 3f, inLegend = s.label.isNotEmpty())
    }
}

/** Scales chosen by the user, null while the ones of the program hold. */
internal class Scales {
    var x by mutableStateOf<Boolean?>(null)
    var y by mutableStateOf<Boolean?>(null)
}

private fun PlotSpec.free() = heat == null && !polar && !equal

/** True if a logarithmic axis would lose no value but the zeros. */
internal fun canBeLogarithmic(spec: PlotSpec, vertical: Boolean): Boolean {
    if (!spec.free() || !vertical && (spec.x.names.isNotEmpty() || spec.series.any { it.draw == PlotDraw.BARS })) return false
    val values = spec.series.flatMap { if (vertical) listOfNotNull(it.y, it.upper) else listOf(it.x) }
    return values.any { v -> v.any { it > 0 } } && values.all { v -> v.none { it < 0 } }
}

/** One plot, several next to each other, or several behind their titles. */
@Composable
internal fun Drawing(spec: PlotSpec, height: Dp, scales: Scales = remember { Scales() }) {
    val panels = spec.panels ?: return Single(spec, height, scales)
    if (panels.tabs) Tabs(panels, height, scales) else {
        // On a phone the plots go one under the other, whatever the program has asked. The width is
        // read after the layout because a cell of a notebook asks for its height in advance, which BoxWithConstraints refuses.
        var width by remember { mutableStateOf(0) }
        val columns = if (with(LocalDensity.current) { width.toDp() } < 560.dp) 1 else panels.columns
        val rows = (panels.plots.size + columns - 1) / columns
        val each = (height * (if (rows == 1) 1f else 1.5f / rows)).coerceAtLeast(150.dp)
        val common = remember(scales.x) { PlotState() }
        Column(Modifier.fillMaxWidth().onSizeChanged { width = it.width }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (row in panels.plots.withIndex().chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((i, p) in row) Column(Modifier.weight(1f)) {
                    Heading(p)
                    if (panels.shared) Single(p, each, scales, common, i == panels.plots.lastIndex) else Single(p, each, scales)
                }
                repeat(columns - row.size) { Column(Modifier.weight(1f)) {} }
            }
        }
    }
}

@Composable
private fun Tabs(panels: PlotPanels, height: Dp, scales: Scales) {
    var chosen by remember { mutableStateOf(0) }
    val at = chosen.coerceAtMost(panels.plots.lastIndex)
    Column {
        ChipChoice(panels.plots.indices.toList(), at, { panels.plots[it].title.ifEmpty { "${it + 1}" } }) { chosen = it }
        // Each plot keeps its own zoom and cursors while the others are looked at.
        val states = remember(panels.plots.size, scales.x) { List(panels.plots.size) { PlotState() } }
        Column(Modifier.padding(top = 8.dp)) { key(at) { Single(panels.plots[at], height, scales, states[at]) } }
    }
}

@Composable
private fun Heading(p: PlotSpec) {
    if (p.title.isNotEmpty()) Text(p.title, Modifier.padding(start = 4.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = Lab.TextDim)
}

@Composable
private fun Single(
    spec: PlotSpec, height: Dp, scales: Scales,
    // The cursors are positions on the axis: they would mean something else on another scale.
    state: PlotState = remember(scales.x) { PlotState() }, controls: Boolean = true,
) {
    val series = remember(spec) { series(spec) }
    val free = remember(spec) { listOf(false, true).map { canBeLogarithmic(spec, it) } }
    fun axis(a: PlotAxis, chosen: Boolean?, vertical: Boolean) = Axis(a.label, a.unit, a.min, a.max, if (chosen != null && free[if (vertical) 1 else 0]) chosen else a.log, a.names)
    val x = axis(spec.x, scales.x, false)
    val y = axis(spec.y, scales.y, true)
    val heat = spec.heat
    when {
        heat != null -> Heatmap(remember(spec) { HeatData(heat.x, heat.y, heat.z) }, x, y, heat.label, heat.low, heat.high, height = height, points = series, state = state, controls = controls)
        spec.polar -> PolarPlot(series, remember(spec) { PolarScale(spec) }, y, height)
        else -> {
            val guides = remember(spec) { spec.guides.map { Guide(it.value, it.label, Lab.TextDim, it.vertical) } }
            Plot(series, x, y, Modifier.fillMaxWidth(), height, guides, state, equalAspect = spec.equal, controls = controls)
        }
    }
}

/** The numbers of a plot, one row per point. */
internal fun table(spec: PlotSpec): String {
    val panels = spec.panels
    if (panels != null) return Export.csv(
        listOf("plot", "series", "x", "y", "upper"),
        panels.plots.flatMapIndexed { i, p ->
            val name = p.title.ifEmpty { "${i + 1}" }
            p.heat?.let { h -> h.x.indices.flatMap { c -> h.y.indices.map { r -> listOf(name, h.label.ifEmpty { "value" } + "=" + h.z[c][r], h.x[c], h.y[r], null) } } } ?: rows(p).map { listOf(name) + it }
        },
    )
    spec.heat?.let { h -> return Export.csv(listOf(spec.x.label.ifEmpty { "x" }, spec.y.label.ifEmpty { "y" }, h.label.ifEmpty { "value" }), h.x.indices.flatMap { c -> h.y.indices.map { r -> listOf(h.x[c], h.y[r], h.z[c][r]) } }) }
    return Export.csv(listOf("series", "x", "y", "upper"), rows(spec))
}

private fun rows(spec: PlotSpec) = spec.series.flatMapIndexed { i, s -> s.x.indices.map { k -> listOf(s.label.ifEmpty { "${i + 1}" }, s.x[k], s.y[k], s.upper?.get(k)) } }
