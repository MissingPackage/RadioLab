package app.radiolab.core.python

enum class PlotDraw { LINE, PATH, STEP, STEM, POINTS, BARS, BAND }

class PlotAxis(val label: String, val unit: String, val min: Double?, val max: Double?, val log: Boolean)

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
) {
    companion object {
        /** Throws IllegalArgumentException if the description and the data do not match. */
        fun read(frame: Frame): PlotSpec {
            val data = Frames.doubles(frame.blob)

            fun part(from: Map<String, Any?>, key: String): DoubleArray {
                val place = from[key] as? List<*>
                val start = (place?.getOrNull(0) as? Number)?.toInt()
                val count = (place?.getOrNull(1) as? Number)?.toInt()
                require(start != null && count != null && start >= 0 && count >= 0 && start <= data.size - count) { "Wrong position for $key" }
                return data.copyOfRange(start, start + count)
            }

            fun axis(key: String): PlotAxis {
                val a = frame.header.obj(key).orEmpty()
                return PlotAxis(a.text("label").orEmpty(), a.text("unit").orEmpty(), a.number("min"), a.number("max"), a.flag("log"))
            }

            val series = frame.header.objects("series").map { s ->
                val name = s.text("draw")
                val draw = PlotDraw.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                requireNotNull(draw) { "Unknown kind of series: $name" }
                val x = part(s, "x")
                val y = part(s, "y")
                val upper = if (s["upper"] != null) part(s, "upper") else null
                require(x.size == y.size && (upper == null || upper.size == x.size)) { "Series of different lengths" }
                require(draw != PlotDraw.BAND || upper != null) { "A band needs two edges" }
                PlotSeries(s.text("label").orEmpty(), draw, x, y, upper, s.text("color"), s.number("width"), s.number("size"), s.flag("dashed"), s.flag("reduced"))
            }
            val heat = frame.header.obj("heat")?.let { h ->
                val x = part(h, "x")
                val y = part(h, "y")
                val z = part(h, "z")
                require(x.size >= 2 && y.size >= 2 && z.size == x.size * y.size) { "Wrong size of the map" }
                PlotHeat(x, y, Array(x.size) { c -> DoubleArray(y.size) { r -> z[r * x.size + c] } }, h.text("label").orEmpty(), h.number("low") ?: 0.0, h.number("high") ?: 1.0)
            }
            require(series.isNotEmpty() || heat != null) { "Empty plot" }
            val guides = frame.header.objects("guides").mapNotNull { g -> g.number("value")?.let { PlotGuide(it, g.text("label").orEmpty(), g.flag("vertical")) } }
            return PlotSpec(frame.header.int("figure") ?: 0, frame.header.text("title").orEmpty(), axis("x"), axis("y"), frame.header.flag("equal"), series, guides, heat)
        }
    }
}
