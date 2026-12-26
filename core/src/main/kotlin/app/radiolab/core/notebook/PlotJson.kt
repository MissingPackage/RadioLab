package app.radiolab.core.notebook

import app.radiolab.core.python.PlotAxis
import app.radiolab.core.python.PlotDraw
import app.radiolab.core.python.PlotGuide
import app.radiolab.core.python.PlotHeat
import app.radiolab.core.python.PlotSeries
import app.radiolab.core.python.PlotSpec

/** A plot with its numbers, as it is kept in a notebook. Missing values are written as null. */
internal object PlotJson {
    fun write(p: PlotSpec): Map<String, Any?> = buildMap {
        put("version", 1)
        put("figure", p.figure)
        put("title", p.title)
        put("x", axis(p.x))
        put("y", axis(p.y))
        put("equal", p.equal)
        put("series", p.series.map { s ->
            mapOf(
                "label" to s.label, "draw" to s.draw.name.lowercase(), "x" to numbers(s.x), "y" to numbers(s.y), "upper" to s.upper?.let(::numbers),
                "color" to s.color, "width" to s.width, "size" to s.size, "dashed" to s.dashed, "reduced" to s.reduced,
            )
        })
        put("guides", p.guides.map { mapOf("value" to it.value, "label" to it.label, "vertical" to it.vertical) })
        p.heat?.let { h -> put("heat", mapOf("x" to numbers(h.x), "y" to numbers(h.y), "z" to h.z.map(::numbers), "label" to h.label, "low" to h.low, "high" to h.high)) }
    }

    private fun axis(a: PlotAxis) = mapOf("label" to a.label, "unit" to a.unit, "min" to a.min, "max" to a.max, "log" to a.log)
    private fun numbers(a: DoubleArray): List<Double> = a.asList()

    /** Throws IllegalArgumentException if something is missing or does not match. */
    fun read(m: Map<*, *>): PlotSpec {
        val series = maps(m["series"]).map { s ->
            val draw = PlotDraw.entries.firstOrNull { it.name.equals(s["draw"] as? String, ignoreCase = true) }
            requireNotNull(draw) { "Unknown kind of series" }
            val x = doubles(s["x"])
            val y = doubles(s["y"])
            val upper = s["upper"]?.let(::doubles)
            require(x.size == y.size && (upper == null || upper.size == x.size) && (draw != PlotDraw.BAND || upper != null)) { "Series of different lengths" }
            PlotSeries(text(s["label"]), draw, x, y, upper, s["color"] as? String, number(s["width"]), number(s["size"]), s["dashed"] == true, s["reduced"] == true)
        }
        val heat = (m["heat"] as? Map<*, *>)?.let { h ->
            val x = doubles(h["x"])
            val y = doubles(h["y"])
            val z = (h["z"] as? List<*>).orEmpty().map(::doubles).toTypedArray()
            require(x.size >= 2 && y.size >= 2 && z.size == x.size && z.all { it.size == y.size }) { "Wrong size of the map" }
            PlotHeat(x, y, z, text(h["label"]), number(h["low"]) ?: 0.0, number(h["high"]) ?: 1.0)
        }
        require(series.isNotEmpty() || heat != null) { "Empty plot" }
        val guides = maps(m["guides"]).mapNotNull { g -> number(g["value"])?.let { PlotGuide(it, text(g["label"]), g["vertical"] == true) } }
        return PlotSpec((m["figure"] as? Number)?.toInt() ?: 0, text(m["title"]), axis(m["x"]), axis(m["y"]), m["equal"] == true, series, guides, heat)
    }

    private fun axis(v: Any?): PlotAxis {
        val a = v as? Map<*, *> ?: emptyMap<Any, Any>()
        return PlotAxis(text(a["label"]), text(a["unit"]), number(a["min"]), number(a["max"]), a["log"] == true)
    }

    private fun maps(v: Any?): List<Map<*, *>> = (v as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
    private fun text(v: Any?) = v as? String ?: ""
    private fun number(v: Any?) = (v as? Number)?.toDouble()

    private fun doubles(v: Any?): DoubleArray {
        val list = v as? List<*>
        requireNotNull(list) { "A list of numbers was expected" }
        return DoubleArray(list.size) { (list[it] as? Number)?.toDouble() ?: Double.NaN }
    }
}
