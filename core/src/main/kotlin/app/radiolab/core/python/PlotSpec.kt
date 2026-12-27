package app.radiolab.core.python

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class PlotDraw { LINE, PATH, STEP, STEM, POINTS, BARS, BAND }

/** With [names] the positions 0, 1, 2… carry a name instead of a number. */
class PlotAxis(val label: String, val unit: String, val min: Double?, val max: Double?, val log: Boolean, val names: List<String> = emptyList())

class PlotSeries(
    val label: String,
    val draw: PlotDraw,
    val x: DoubleArray,
    val y: DoubleArray,
    val upper: DoubleArray?,
    /** One of the four colours of the app, or null for the next one. */
    val color: String?,
    val width: Double?,
    val size: Double?,
    val dashed: Boolean,
    /** True if only the extremes of each interval were sent. */
    val reduced: Boolean,
)

class PlotGuide(val value: Double, val label: String, val vertical: Boolean)

/** `z[column][row]`, as the app's heat maps want it. */
class PlotHeat(val x: DoubleArray, val y: DoubleArray, val z: Array<DoubleArray>, val label: String, val low: Double, val high: Double)

/** Several plots shown as one: side by side, or one at a time behind their titles. */
class PlotPanels(plots: List<PlotSpec>, val columns: Int, val tabs: Boolean, /** The horizontal axes cover the same range and move together. */ val shared: Boolean) {
    val plots: List<PlotSpec> = if (!shared) plots else {
        val ranges = plots.mapNotNull { it.xRange() }
        if (ranges.isEmpty()) plots else plots.map { it.withRange(ranges.minOf { r -> r.start }, ranges.maxOf { r -> r.endInclusive }) }
    }
}

/** A plot described by a Python program and drawn by the app. */
class PlotSpec(
    /** Showing again a figure with the same number replaces it. */
    val figure: Int,
    val title: String,
    val x: PlotAxis,
    val y: PlotAxis,
    val equal: Boolean,
    val series: List<PlotSeries>,
    val guides: List<PlotGuide>,
    val heat: PlotHeat?,
    /** x is an angle in radians, counterclockwise from the right, and y the distance from the centre. */
    val polar: Boolean = false,
    /** If present, the plots inside are what is drawn and only the title of this one counts. */
    val panels: PlotPanels? = null,
) {
    /** This plot, or the ones inside it. */
    val parts: List<PlotSpec> get() = panels?.plots ?: listOf(this)

    /** What the horizontal axis has to cover, null without data. */
    internal fun xRange(): ClosedFloatingPointRange<Double>? {
        var low = Double.POSITIVE_INFINITY
        var high = Double.NEGATIVE_INFINITY
        fun cover(v: DoubleArray, half: Double) { for (a in v) if (a.isFinite()) { low = min(low, a - half); high = max(high, a + half) } }
        heat?.let { cover(it.x, abs(it.x[1] - it.x[0]) / 2) }
        for (s in series) cover(s.x, if (s.draw == PlotDraw.BARS) (s.width ?: 1.0) / 2 else 0.0)
        low = x.min ?: low
        high = x.max ?: high
        return if (low <= high) low..high else null
    }

    internal fun withRange(low: Double, high: Double) =
        PlotSpec(figure, title, PlotAxis(x.label, x.unit, low, high, x.log, x.names), y, equal, series, guides, heat, polar, panels)

    companion object {
        /** Throws IllegalArgumentException if the description and the data do not match. */
        fun read(header: Map<String, Any?>, blob: ByteArray): PlotSpec {
            val data = Frames.doubles(blob)
            fun part(place: Any?): DoubleArray {
                val start = ((place as? List<*>)?.getOrNull(0) as? Number)?.toInt()
                val count = ((place as? List<*>)?.getOrNull(1) as? Number)?.toInt()
                require(start != null && count != null && start >= 0 && count >= 0 && start <= data.size - count) { "Wrong position of the data" }
                return data.copyOfRange(start, start + count)
            }
            return read(header, ::part) { place, columns, rows ->
                val z = part(place)
                require(z.size == columns * rows) { "Wrong size of the map" }
                Array(columns) { c -> DoubleArray(rows) { r -> z[r * columns + c] } }
            }
        }

        /** The same description is used by the messages of Python and by the notebooks: only the [numbers] are stored differently. */
        internal fun read(m: Map<*, *>, numbers: (Any?) -> DoubleArray, map: (Any?, Int, Int) -> Array<DoubleArray>): PlotSpec {
            val panels = (m["panels"] as? Map<*, *>)?.let { p ->
                val plots = maps(p["plots"]).map { read(it, numbers, map) }
                require(plots.isNotEmpty() && plots.all { it.panels == null }) { "Wrong panels" }
                PlotPanels(plots, (p["columns"] as? Number)?.toInt()?.coerceIn(1, 4) ?: 1, p["tabs"] == true, p["shared"] == true)
            }
            val series = maps(m["series"]).map { s ->
                val draw = PlotDraw.entries.firstOrNull { it.name.equals(s["draw"] as? String, ignoreCase = true) }
                requireNotNull(draw) { "Unknown kind of series: ${s["draw"]}" }
                val x = numbers(s["x"])
                val y = numbers(s["y"])
                val upper = s["upper"]?.let(numbers)
                require(x.size == y.size && (upper == null || upper.size == x.size)) { "Series of different lengths" }
                require(draw != PlotDraw.BAND || upper != null) { "A band needs two edges" }
                PlotSeries(text(s["label"]), draw, x, y, upper, s["color"] as? String, number(s["width"]), number(s["size"]), s["dashed"] == true, s["reduced"] == true)
            }
            val heat = (m["heat"] as? Map<*, *>)?.let { h ->
                val x = numbers(h["x"])
                val y = numbers(h["y"])
                require(x.size >= 2 && y.size >= 2) { "Wrong size of the map" }
                PlotHeat(x, y, map(h["z"], x.size, y.size), text(h["label"]), number(h["low"]) ?: 0.0, number(h["high"]) ?: 1.0)
            }
            require(series.isNotEmpty() || heat != null || panels != null) { "Empty plot" }
            val guides = maps(m["guides"]).mapNotNull { g -> number(g["value"])?.let { PlotGuide(it, text(g["label"]), g["vertical"] == true) } }
            return PlotSpec((m["figure"] as? Number)?.toInt() ?: 0, text(m["title"]), axis(m["x"]), axis(m["y"]), m["equal"] == true, series, guides, heat, m["polar"] == true, panels)
        }

        private fun axis(v: Any?): PlotAxis {
            val a = v as? Map<*, *> ?: emptyMap<Any, Any>()
            return PlotAxis(text(a["label"]), text(a["unit"]), number(a["min"]), number(a["max"]), a["log"] == true, (a["names"] as? List<*>).orEmpty().map { it.toString() })
        }

        private fun maps(v: Any?): List<Map<*, *>> = (v as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        private fun text(v: Any?) = v as? String ?: ""
        private fun number(v: Any?) = (v as? Number)?.toDouble()
    }
}
