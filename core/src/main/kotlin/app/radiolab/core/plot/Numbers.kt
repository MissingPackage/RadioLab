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
fun tickLabel(v: Double, step: Double, log: Boolean): String {
    if (log) return "10" + superscript(v.toInt())
    if (abs(v) >= 1e6 || (step < 1e-4 && v != 0.0)) return compact(v)
    val decimals = if (step <= 0) 0 else (-floor(log10(step) + 1e-9)).toInt().coerceIn(0, 5)
    return String.format(I18n.locale, "%.${decimals}f", v)
}
