package app.radiolab.core.plot

import app.radiolab.core.python.PlotSpec
import kotlin.math.max
import kotlin.math.min

/** Distances from the centre of a polar plot. The centre is zero unless the values are negative, as with decibels. */
class PolarScale(spec: PlotSpec) {
    val low: Double
    val high: Double
    val ticks: Ticks

    init {
        val values = spec.series.flatMap { s -> s.y.filter { it.isFinite() } }
        val top = spec.y.max ?: values.maxOrNull() ?: 1.0
        val bottom = spec.y.min ?: values.minOrNull()?.let { min(0.0, it) } ?: 0.0
        // Rings on round values, the outermost at the edge.
        val rings = niceTicks(bottom, max(top, bottom + 1e-12), 4)
        val step = if (rings.size > 1) rings[1] - rings[0] else top - bottom
        low = if (spec.y.min != null || rings.isEmpty() || rings.first() <= bottom + 1e-9) bottom else rings.first() - step
        high = if (spec.y.max != null || rings.isEmpty() || rings.last() >= top - 1e-9) top else rings.last() + step
        val at = niceTicks(low, high, 4).filter { it > low + 1e-9 }.toDoubleArray()
        ticks = Ticks(at, at.map { tickLabel(it, step) })
    }

    /** 0 at the centre, 1 on the outermost ring. What is below the centre stays in the centre. */
    fun fraction(v: Double): Double = if (v.isNaN()) v else ((v - low) / (high - low)).coerceAtLeast(0.0)
}
