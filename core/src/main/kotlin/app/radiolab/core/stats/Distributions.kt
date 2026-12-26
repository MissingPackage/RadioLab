package app.radiolab.core.stats

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** Special functions needed for the normal, Student t and chi-squared distributions. */
object Special {
    private val LANCZOS = doubleArrayOf(
        676.5203681218851, -1259.1392167224028, 771.32342877765313,
        -176.61502916214059, 12.507343278686905, -0.13857109526572012,
        9.9843695780195716e-6, 1.5056327351493116e-7,
    )

    fun lnGamma(x: Double): Double {
        require(x > 0)
        if (x < 0.5) return ln(PI / kotlin.math.sin(PI * x)) - lnGamma(1 - x)
        val y = x - 1
        var a = 0.99999999999980993
        for (i in LANCZOS.indices) a += LANCZOS[i] / (y + i + 1)
        val t = y + 7.5
        return 0.5 * ln(2 * PI) + (y + 0.5) * ln(t) - t + ln(a)
    }

    /** Regularised upper incomplete gamma Q(a, x). */
    fun gammaQ(a: Double, x: Double): Double {
        if (x <= 0) return 1.0
        val front = exp(-x + a * ln(x) - lnGamma(a))
        if (x < a + 1) {
            var term = 1 / a
            var sum = term
            var n = a
            repeat(1000) {
                n += 1
                term *= x / n
                sum += term
                if (abs(term) < abs(sum) * 1e-16) return 1 - sum * front
            }
            return 1 - sum * front
        }
        val tiny = 1e-300
        var b = x + 1 - a
        var c = 1 / tiny
        var d = 1 / b
        var h = d
        for (i in 1..1000) {
            val an = -i * (i - a)
            b += 2
            d = an * d + b
            if (abs(d) < tiny) d = tiny
            c = b + an / c
            if (abs(c) < tiny) c = tiny
            d = 1 / d
            val del = d * c
            h *= del
            if (abs(del - 1) < 1e-16) break
        }
        return front * h
    }

    /** Regularised incomplete beta I_x(a, b). */
    fun betaI(a: Double, b: Double, x: Double): Double {
        if (x <= 0) return 0.0
        if (x >= 1) return 1.0
        val front = exp(lnGamma(a + b) - lnGamma(a) - lnGamma(b) + a * ln(x) + b * ln(1 - x))
        return if (x < (a + 1) / (a + b + 2)) front * betaFraction(a, b, x) / a
        else 1 - front * betaFraction(b, a, 1 - x) / b
    }

    private fun betaFraction(a: Double, b: Double, x: Double): Double {
        val tiny = 1e-300
        var c = 1.0
        var d = 1 - (a + b) * x / (a + 1)
        if (abs(d) < tiny) d = tiny
        d = 1 / d
        var h = d
        for (m in 1..1000) {
            val m2 = 2 * m
            var aa = m * (b - m) * x / ((a + m2 - 1) * (a + m2))
            d = 1 + aa * d
            if (abs(d) < tiny) d = tiny
            c = 1 + aa / c
            if (abs(c) < tiny) c = tiny
            d = 1 / d
            h *= d * c
            aa = -(a + m) * (a + b + m) * x / ((a + m2) * (a + m2 + 1))
            d = 1 + aa * d
            if (abs(d) < tiny) d = tiny
            c = 1 + aa / c
            if (abs(c) < tiny) c = tiny
            d = 1 / d
            val del = d * c
            h *= del
            if (abs(del - 1) < 1e-15) break
        }
        return h
    }

    /** Inverts an increasing CDF by bisection. */
    internal inline fun invert(p: Double, lowStart: Double, highStart: Double, cdf: (Double) -> Double): Double {
        var low = lowStart
        var high = highStart
        while (cdf(low) > p) low *= 2
        while (cdf(high) < p) high *= 2
        repeat(200) {
            val mid = (low + high) / 2
            if (cdf(mid) < p) low = mid else high = mid
            if (high - low < 1e-13 * (1 + abs(mid))) return mid
        }
        return (low + high) / 2
    }
}

object Normal {
    fun pdf(x: Double, mean: Double = 0.0, sd: Double = 1.0): Double {
        val z = (x - mean) / sd
        return exp(-z * z / 2) / (sd * sqrt(2 * PI))
    }

    /** Right tail Q(x) = P(Z > x), accurate even very far from the centre. */
    fun q(x: Double): Double =
        if (x >= 0) 0.5 * Special.gammaQ(0.5, x * x / 2) else 1 - 0.5 * Special.gammaQ(0.5, x * x / 2)

    fun cdf(x: Double): Double = q(-x)

    fun quantile(p: Double): Double {
        require(p > 0 && p < 1) { "p must be between 0 and 1" }
        if (p == 0.5) return 0.0
        // Always work on the left tail to avoid losing precision.
        return if (p > 0.5) -quantile(1 - p) else Special.invert(p, -8.0, 0.0) { cdf(it) }
    }
}

object StudentT {
    fun cdf(t: Double, df: Double): Double {
        val tail = 0.5 * Special.betaI(df / 2, 0.5, df / (df + t * t))
        return if (t > 0) 1 - tail else tail
    }

    fun quantile(p: Double, df: Double): Double {
        require(p > 0 && p < 1)
        if (p == 0.5) return 0.0
        return if (p < 0.5) -quantile(1 - p, df) else Special.invert(p, 1e-9, 2.0) { cdf(it, df) }
    }
}

object ChiSquared {
    fun cdf(x: Double, df: Double): Double = if (x <= 0) 0.0 else 1 - Special.gammaQ(df / 2, x / 2)

    fun quantile(p: Double, df: Double): Double = Special.invert(p, 1e-12, df + 10) { cdf(it, df) }
}
