package app.radiolab.core.notebook

import app.radiolab.core.python.PlotAxis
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
        if (p.polar) put("polar", true)
        p.panels?.let { a -> put("panels", mapOf("columns" to a.columns, "tabs" to a.tabs, "shared" to a.shared, "plots" to a.plots.map(::write))) }
    }

    private fun axis(a: PlotAxis) = mapOf("label" to a.label, "unit" to a.unit, "min" to a.min, "max" to a.max, "log" to a.log) + if (a.names.isEmpty()) emptyMap() else mapOf("names" to a.names)
    private fun numbers(a: DoubleArray): List<Double> = a.asList()

    /** Throws IllegalArgumentException if something is missing or does not match. */
    fun read(m: Map<*, *>): PlotSpec = PlotSpec.read(m, ::doubles) { v, columns, rows ->
        val z = (v as? List<*>).orEmpty().map(::doubles).toTypedArray()
        require(z.size == columns && z.all { it.size == rows }) { "Wrong size of the map" }
        z
    }

    private fun doubles(v: Any?): DoubleArray {
        val list = v as? List<*>
        requireNotNull(list) { "A list of numbers was expected" }
        return DoubleArray(list.size) { (list[it] as? Number)?.toDouble() ?: Double.NaN }
    }
}
