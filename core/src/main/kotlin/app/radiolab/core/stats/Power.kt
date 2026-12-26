package app.radiolab.core.stats

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

object Decibel {
    fun milliwatt(dbm: Double): Double = 10.0.pow(dbm / 10)
    fun dbm(milliwatt: Double): Double = 10 * log10(milliwatt)
    /** Power ratio corresponding to a difference in dB. */
    fun ratio(db: Double): Double = 10.0.pow(db / 10)
}

/**
 * RSSI samples of one measurement session. Consecutive samples are correlated, so intervals use the
 * effective sample size instead of the raw count; otherwise they would be far too narrow.
 */
class PowerSample(val dbm: DoubleArray) {
    init { require(dbm.size >= 2) { "At least two samples are needed" } }

    val summary: Summary = Descriptive.summary(dbm)
    val effectiveSize: Double = effectiveSize(dbm)
    /** Whole-dBm rounding alone gives a variance of 1/12: a constant reading does not mean zero uncertainty. */
    internal val variance: Double = max(Descriptive.variance(dbm), 1.0 / 12)

    private val linear = DoubleArray(dbm.size) { Decibel.milliwatt(dbm[it]) }
    /** Mean received power in mW. It weighs strong samples more than the mean of the dBm values does. */
    val meanMilliwatt: Double = Descriptive.mean(linear)
    /** Relative standard error of [meanMilliwatt]. */
    internal val linearRelativeError: Double =
        sqrt(max(Descriptive.variance(linear), (meanMilliwatt * ln(10.0) / 10).pow(2) / 12) / effectiveSize) / meanMilliwatt

    fun meanInterval(confidence: Double): Interval {
        val half = StudentT.quantile(0.5 + confidence / 2, effectiveSize - 1) * sqrt(variance / effectiveSize)
        return Interval(summary.mean - half, summary.mean + half)
    }

    fun milliwattInterval(confidence: Double): Interval {
        val half = StudentT.quantile(0.5 + confidence / 2, effectiveSize - 1) * linearRelativeError
        return Interval(meanMilliwatt * exp(-half), meanMilliwatt * exp(half))
    }

    companion object {
        /** n / (1 + 2 Σ ρₖ), summing the autocorrelation until it is no longer distinguishable from zero. */
        fun effectiveSize(x: DoubleArray): Double {
            val r = Descriptive.autocorrelation(x, (x.size / 3).coerceAtLeast(1))
            val noise = 2 / sqrt(x.size.toDouble())
            var sum = 0.0
            for (k in 1 until r.size) {
                if (r[k] < noise) break
                sum += r[k]
            }
            return (x.size / (1 + 2 * sum)).coerceIn(2.0, x.size.toDouble())
        }
    }
}

/** Comparison of received power between two sessions, A minus B in dB and A over B on a linear scale. */
class PowerComparison(val a: PowerSample, val b: PowerSample, val confidence: Double = 0.95) {
    private val va = a.variance / a.effectiveSize
    private val vb = b.variance / b.effectiveSize
    private val se = sqrt(va + vb)
    /** Welch–Satterthwaite degrees of freedom. */
    val degreesOfFreedom: Double = (va + vb).pow(2) / (va * va / (a.effectiveSize - 1) + vb * vb / (b.effectiveSize - 1))
    private val t = StudentT.quantile(0.5 + confidence / 2, degreesOfFreedom)

    val differenceDb: Double = a.summary.mean - b.summary.mean
    val differenceInterval: Interval = Interval(differenceDb - t * se, differenceDb + t * se)
    /** Two-sided p-value of "same mean RSSI". */
    val pValue: Double = 2 * StudentT.cdf(-abs(differenceDb / se), degreesOfFreedom)
    val significant: Boolean get() = 0.0 !in differenceInterval

    /** Ratio of typical (geometric mean) powers: the same information as the dB difference. */
    val typicalRatio: Double = Decibel.ratio(differenceDb)
    val typicalRatioInterval: Interval = Interval(Decibel.ratio(differenceInterval.low), Decibel.ratio(differenceInterval.high))

    /** Ratio of mean powers in mW. It differs from [typicalRatio] when the two sessions fluctuate differently. */
    val meanPowerRatio: Double = a.meanMilliwatt / b.meanMilliwatt
    val meanPowerRatioInterval: Interval = sqrt(a.linearRelativeError.pow(2) + b.linearRelativeError.pow(2)).let {
        Interval(meanPowerRatio * exp(-t * it), meanPowerRatio * exp(t * it))
    }
}
