package app.radiolab.core.plot

import app.radiolab.core.I18n
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** "Round" ticks (1, 2, 5 × 10ⁿ) covering the range. */
fun niceTicks(min: Double, max: Double, target: Int): DoubleArray {
    if (!(max > min) || target < 1) return doubleArrayOf(min)
    val raw = (max - min) / target
    val mag = 10.0.pow(floor(log10(raw)))
    val step = when (val r = raw / mag) {
        in 0.0..1.5 -> mag
        in 1.5..3.5 -> 2 * mag
        in 3.5..7.5 -> 5 * mag
        else -> if (r.isNaN()) return doubleArrayOf(min) else 10 * mag
    }
    val first = ceil(min / step - 1e-9)
    val count = (floor(max / step + 1e-9) - first).toInt() + 1
    // Adding 0.0 turns a possible −0 into 0.
    return DoubleArray(count.coerceIn(0, 50)) { (first + it) * step + 0.0 }
}

/** Compact number, with the decimal separator of the language in use. */
fun compact(v: Double, digits: Int = 3): String {
    if (v.isNaN()) return "–"
    if (v == 0.0) return "0"
    val a = abs(v)
    if (a >= 1e6 || a < 1e-3) {
        val e = floor(log10(a)).toInt()
        return String.format(I18n.locale, "%.${(digits - 1).coerceIn(0, 2)}f", v / 10.0.pow(e)).trimZeros() + "·10" + superscript(e)
    }
    val decimals = (digits - 1 - floor(log10(a)).toInt()).coerceIn(0, 6)
    return String.format(I18n.locale, "%.${decimals}f", v).trimZeros()
}

fun fixed(v: Double, decimals: Int): String = String.format(I18n.locale, "%.${decimals}f", v)

private fun String.trimZeros(): String = if (any { it == ',' || it == '.' }) trimEnd('0').trimEnd(',', '.') else this

fun superscript(n: Int): String = n.toString().map { "⁰¹²³⁴⁵⁶⁷⁸⁹".getOrElse(it - '0') { _ -> '⁻' } }.joinToString("")

/** Tick label: decimals depend on the step, so all ticks have the same number of them. */
fun tickLabel(v: Double, step: Double): String {
    if (abs(v) >= 1e6 || (step < 1e-4 && v != 0.0)) return compact(v)
    val decimals = if (step <= 0) 0 else (-floor(log10(step) + 1e-9)).toInt().coerceIn(0, 5)
    return String.format(I18n.locale, "%.${decimals}f", v)
}

/** Positions on an axis with what is written next to them. */
class Ticks(val at: DoubleArray, val labels: List<String>)

/**
 * Ticks of an axis between [min] and [max]. On a logarithmic axis the limits and the positions are
 * powers of ten: whole decades if at least two are visible, otherwise round values inside them.
 */
fun ticks(min: Double, max: Double, target: Int, log: Boolean = false, names: List<String> = emptyList()): Ticks {
    if (names.isNotEmpty()) {
        val visible = names.indices.filter { it >= min && it <= max }
        val every = 1 + visible.size / (2 * target.coerceAtLeast(1))
        return visible.filterIndexed { i, _ -> i % every == 0 }.let { v -> Ticks(DoubleArray(v.size) { v[it].toDouble() }, v.map { names[it] }) }
    }
    if (log) {
        val first = ceil(min - 1e-9).toInt()
        val last = floor(max + 1e-9).toInt()
        if (last - first >= 2) {
            val decades = (first..last step ((last - first) / 6).coerceAtLeast(1)).toList()
            return Ticks(DoubleArray(decades.size) { decades[it].toDouble() }, decades.map { "10" + superscript(it) })
        }
        val inside = (first - 1..last).flatMap { d -> listOf(1.0, 2.0, 5.0).map { it * 10.0.pow(d) } }.filter { log10(it) in min..max }
        val values = if (inside.size >= 2) inside.toDoubleArray() else niceTicks(10.0.pow(min), 10.0.pow(max), target).filter { it > 0 }.toDoubleArray()
        return Ticks(DoubleArray(values.size) { log10(values[it]) }, values.map { compact(it) })
    }
    val at = niceTicks(min, max, target)
    val step = if (at.size > 1) at[1] - at[0] else 0.0
    return Ticks(at, at.map { tickLabel(it, step) })
}
