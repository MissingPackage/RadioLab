package app.radiolab.core.stats

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

data class Interval(val low: Double, val high: Double) {
    operator fun contains(x: Double): Boolean = x in low..high
    val width: Double get() = high - low
}

class Summary(val n: Int, val mean: Double, val sd: Double, val min: Double, val max: Double, val median: Double) {
    /** Coefficient of variation. */
    val cv: Double get() = if (mean == 0.0) 0.0 else sd / abs(mean)
}

object Descriptive {
    fun mean(x: DoubleArray): Double = x.sum() / x.size

    /** Sample variance (n − 1). */
    fun variance(x: DoubleArray): Double {
        if (x.size < 2) return 0.0
        val m = mean(x)
        return x.sumOf { (it - m) * (it - m) } / (x.size - 1)
    }

    fun sd(x: DoubleArray): Double = sqrt(variance(x))

    fun quantile(sorted: DoubleArray, p: Double): Double {
        val pos = p * (sorted.size - 1)
        val i = floor(pos).toInt()
        val f = pos - i
        return if (i + 1 < sorted.size) sorted[i] * (1 - f) + sorted[i + 1] * f else sorted[i]
    }

    fun summary(x: DoubleArray): Summary {
        require(x.isNotEmpty())
        val s = x.sortedArray()
        return Summary(x.size, mean(x), sd(x), s.first(), s.last(), quantile(s, 0.5))
    }

    /** Normalised autocorrelation r[0..maxLag], with r[0] = 1. */
    fun autocorrelation(x: DoubleArray, maxLag: Int): DoubleArray {
        val m = mean(x)
        val d = DoubleArray(x.size) { x[it] - m }
        val r0 = d.sumOf { it * it }
        return DoubleArray(min(maxLag, x.size - 1) + 1) { lag ->
            if (r0 == 0.0) (if (lag == 0) 1.0 else 0.0) else {
                var acc = 0.0
                for (i in 0 until x.size - lag) acc += d[i] * d[i + lag]
                acc / r0
            }
        }
    }
}

class Histogram(val edges: DoubleArray, val counts: IntArray) {
    val centers: DoubleArray get() = DoubleArray(counts.size) { (edges[it] + edges[it + 1]) / 2 }

    companion object {
        fun of(x: DoubleArray, bins: Int, low: Double = x.minOrNull() ?: 0.0, high: Double = x.maxOrNull() ?: 1.0): Histogram {
            require(bins > 0)
            val hi = if (high > low) high else low + 1
            val width = (hi - low) / bins
            val counts = IntArray(bins)
            for (v in x) if (v in low..hi) counts[min(((v - low) / width).toInt(), bins - 1)]++
            return Histogram(DoubleArray(bins + 1) { low + it * width }, counts)
        }

        /** Number of bins by the Freedman–Diaconis rule, limited to [min]..[max]. */
        fun suggestedBins(x: DoubleArray, min: Int = 10, max: Int = 120): Int {
            if (x.size < 2) return min
            val s = x.sortedArray()
            val iqr = Descriptive.quantile(s, 0.75) - Descriptive.quantile(s, 0.25)
            if (iqr <= 0) return min
            val w = 2 * iqr / x.size.toDouble().pow(1.0 / 3)
            return ceil((s.last() - s.first()) / w).toInt().coerceIn(min, max)
        }
    }
}

object Intervals {
    /** Wilson interval for a proportion: valid even with few (or zero) successes. */
    fun wilson(successes: Long, trials: Long, confidence: Double = 0.95): Interval {
        if (trials == 0L) return Interval(0.0, 1.0)
        val z = Normal.quantile(0.5 + confidence / 2)
        val n = trials.toDouble()
        val p = successes / n
        val den = 1 + z * z / n
        val mid = (p + z * z / (2 * n)) / den
        val half = z * sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / den
        return Interval(
            if (successes == 0L) 0.0 else max(0.0, mid - half),
            if (successes == trials) 1.0 else min(1.0, mid + half),
        )
    }

    /** Interval for the mean with unknown variance (Student t). */
    fun meanT(x: DoubleArray, confidence: Double): Interval {
        val t = StudentT.quantile(0.5 + confidence / 2, x.size - 1.0)
        val half = t * Descriptive.sd(x) / sqrt(x.size.toDouble())
        val m = Descriptive.mean(x)
        return Interval(m - half, m + half)
    }

    /** The same interval built (wrongly, for small n) with normal quantiles. */
    fun meanZ(x: DoubleArray, confidence: Double): Interval {
        val half = Normal.quantile(0.5 + confidence / 2) * Descriptive.sd(x) / sqrt(x.size.toDouble())
        val m = Descriptive.mean(x)
        return Interval(m - half, m + half)
    }
}

/** Least-squares linear regression y = intercept + slope·x. */
class Regression(
    val n: Int, val slope: Double, val intercept: Double,
    val slopeSe: Double, val interceptSe: Double, val residualSd: Double, val r2: Double,
    private val meanX: Double, private val sxx: Double,
) {
    fun predict(x: Double): Double = intercept + slope * x

    private fun t(confidence: Double) = StudentT.quantile(0.5 + confidence / 2, n - 2.0)

    fun slopeInterval(confidence: Double = 0.95): Interval =
        t(confidence).let { Interval(slope - it * slopeSe, slope + it * slopeSe) }

    fun interceptInterval(confidence: Double = 0.95): Interval =
        t(confidence).let { Interval(intercept - it * interceptSe, intercept + it * interceptSe) }

    /** Band for a new observation at [x]. */
    fun predictionInterval(x: Double, confidence: Double = 0.95): Interval {
        val half = t(confidence) * residualSd * sqrt(1 + 1.0 / n + (x - meanX) * (x - meanX) / sxx)
        return Interval(predict(x) - half, predict(x) + half)
    }

    companion object {
        fun fit(x: DoubleArray, y: DoubleArray): Regression {
            require(x.size == y.size && x.size >= 3) { "At least three points are needed" }
            val n = x.size
            val mx = Descriptive.mean(x)
            val my = Descriptive.mean(y)
            var sxx = 0.0
            var sxy = 0.0
            var syy = 0.0
            for (i in 0 until n) {
                sxx += (x[i] - mx) * (x[i] - mx)
                sxy += (x[i] - mx) * (y[i] - my)
                syy += (y[i] - my) * (y[i] - my)
            }
            require(sxx > 0) { "x values must not all be equal" }
            val slope = sxy / sxx
            val intercept = my - slope * mx
            var sse = 0.0
            for (i in 0 until n) {
                val e = y[i] - intercept - slope * x[i]
                sse += e * e
            }
            val s = sqrt(sse / (n - 2))
            return Regression(
                n, slope, intercept, s / sqrt(sxx), s * sqrt(1.0 / n + mx * mx / sxx), s,
                if (syy > 0) 1 - sse / syy else 1.0, mx, sxx,
            )
        }
    }
}

/** Log-distance model: RSSI(d) = P₀ − 10·n·log₁₀(d/d₀) + X_σ, with d₀ = 1 m. */
object PathLoss {
    class Sample(val distance: Double, val rssi: Double)

    class Fit(val regression: Regression) {
        val exponent: Double get() = -regression.slope / 10
        val p0: Double get() = regression.intercept
        val sigma: Double get() = regression.residualSd
        fun exponentInterval(confidence: Double = 0.95): Interval =
            regression.slopeInterval(confidence).let { Interval(-it.high / 10, -it.low / 10) }

        fun distanceFor(rssi: Double): Double = 10.0.pow((p0 - rssi) / (10 * exponent))
    }

    fun rssi(p0: Double, exponent: Double, distance: Double): Double = p0 - 10 * exponent * log10(distance)

    fun simulate(
        p0: Double, exponent: Double, sigma: Double, distances: DoubleArray, perDistance: Int,
        random: Random, quantize: Boolean = true,
    ): List<Sample> = distances.flatMap { d ->
        List(perDistance) {
            val v = rssi(p0, exponent, d) + sigma * random.nextGaussian()
            // Phones report RSSI in whole dBm.
            Sample(d, if (quantize) Math.rint(v) else v)
        }
    }

    fun fit(samples: List<Sample>): Fit = Fit(
        Regression.fit(
            DoubleArray(samples.size) { log10(samples[it].distance) },
            DoubleArray(samples.size) { samples[it].rssi },
        ),
    )
}

/** Maximum likelihood for Gaussian data. */
object GaussianMle {
    class Estimate(val mean: Double, val sigma: Double, val logLikelihood: Double)

    fun fit(x: DoubleArray): Estimate {
        val m = Descriptive.mean(x)
        // The maximum likelihood estimator divides by n, not by n − 1.
        val s = sqrt(x.sumOf { (it - m) * (it - m) } / x.size)
        return Estimate(m, s, logLikelihood(x, m, s))
    }

    fun logLikelihood(x: DoubleArray, mean: Double, sigma: Double): Double {
        if (sigma <= 0) return Double.NEGATIVE_INFINITY
        val ss = x.sumOf { (it - mean) * (it - mean) }
        return -x.size / 2.0 * ln(2 * PI * sigma * sigma) - ss / (2 * sigma * sigma)
    }

    /** Cramér–Rao bound for the standard deviation of the estimator of the mean. */
    fun meanBound(sigma: Double, n: Int): Double = sigma / sqrt(n.toDouble())
}

/**
 * Detection of a constant level μ in N(0, σ²) noise by averaging n samples:
 * H0: X ~ N(0, σ²), H1: X ~ N(μ, σ²).
 */
class Detection(val mu: Double, val sigma: Double, val n: Int) {
    private val se = sigma / sqrt(n.toDouble())
    /** Separation index d' between the two distributions of the mean. */
    val separation: Double get() = mu / se

    fun threshold(alpha: Double): Double = Normal.quantile(1 - alpha) * se
    fun falseAlarm(threshold: Double): Double = Normal.q(threshold / se)
    fun detection(threshold: Double): Double = Normal.q((threshold - mu) / se)
    val auc: Double get() = Normal.cdf(separation / sqrt(2.0))

    fun simulateMeans(trials: Int, signal: Boolean, random: Random): DoubleArray = DoubleArray(trials) {
        var acc = 0.0
        repeat(n) { acc += (if (signal) mu else 0.0) + sigma * random.nextGaussian() }
        acc / n
    }
}

class RocPoint(val falseAlarm: Double, val detection: Double)

object Roc {
    /** Empirical ROC curve: each observed threshold gives one point. */
    fun empirical(noise: DoubleArray, signal: DoubleArray): List<RocPoint> {
        val all = (noise.map { it to false } + signal.map { it to true }).sortedByDescending { it.first }
        val out = ArrayList<RocPoint>(all.size + 1)
        out += RocPoint(0.0, 0.0)
        var fp = 0
        var tp = 0
        var i = 0
        while (i < all.size) {
            val v = all[i].first
            while (i < all.size && all[i].first == v) {
                if (all[i].second) tp++ else fp++
                i++
            }
            out += RocPoint(fp.toDouble() / noise.size, tp.toDouble() / signal.size)
        }
        return out
    }

    /** Area under the curve by the trapezoidal rule. */
    fun auc(points: List<RocPoint>): Double = points.zipWithNext().sumOf { (a, b) ->
        (b.falseAlarm - a.falseAlarm) * (a.detection + b.detection) / 2
    }

    fun theoretical(d: Detection, points: Int = 200): List<RocPoint> = List(points + 1) {
        when (it) {
            0 -> RocPoint(0.0, 0.0)
            points -> RocPoint(1.0, 1.0)
            else -> {
                val pfa = (it.toDouble() / points).pow(2)
                RocPoint(pfa, d.detection(d.threshold(pfa)))
            }
        }
    }
}

object MonteCarlo {
    class Step(val n: Int, val estimate: Double, val interval: Interval)

    /** Running estimate of P(Z > γ), with its interval at each step. */
    fun tailProbability(gamma: Double, trials: Int, random: Random, confidence: Double = 0.95, steps: Int = 120): List<Step> {
        val marks = (0..steps).map { 10.0.pow(1 + (log10(trials.toDouble()) - 1) * it / steps).toInt().coerceIn(1, trials) }.distinct()
        val out = ArrayList<Step>(marks.size)
        var hits = 0L
        var next = 0
        for (i in 1..trials) {
            if (random.nextGaussian() > gamma) hits++
            if (next < marks.size && i == marks[next]) {
                out += Step(i, hits.toDouble() / i, Intervals.wilson(hits, i.toLong(), confidence))
                next++
            }
        }
        return out
    }

    class Coverage(val intervals: List<Interval>, val hits: Int, val trials: Int) {
        val rate: Double get() = hits.toDouble() / trials
    }

    /** How often the interval really contains the true mean. */
    fun coverage(
        mean: Double, sd: Double, n: Int, confidence: Double, trials: Int, useT: Boolean, random: Random, keep: Int = 60,
    ): Coverage {
        val quantile = if (useT) StudentT.quantile(0.5 + confidence / 2, n - 1.0) else Normal.quantile(0.5 + confidence / 2)
        val kept = ArrayList<Interval>(keep)
        var hits = 0
        repeat(trials) {
            val x = DoubleArray(n) { mean + sd * random.nextGaussian() }
            val m = Descriptive.mean(x)
            val half = quantile * Descriptive.sd(x) / sqrt(n.toDouble())
            val iv = Interval(m - half, m + half)
            if (mean in iv) hits++
            if (kept.size < keep) kept += iv
        }
        return Coverage(kept, hits, trials)
    }
}

class Cluster(val center: Double, val sd: Double, val count: Int, val min: Double, val max: Double)

/**
 * 1-D clustering of durations. It works on the logarithm, because the jitter of cheap
 * receivers is roughly proportional to duration and pulses span several orders of magnitude.
 */
object Clustering {
    fun kMeansLog(values: DoubleArray, k: Int, iterations: Int = 100): Pair<IntArray, List<Cluster>> {
        require(values.isNotEmpty() && values.all { it > 0 })
        val x = DoubleArray(values.size) { ln(values[it]) }
        val sorted = x.sortedArray()
        // Deterministic k-means++-like initialisation: each time add the point farthest from the centres.
        val centers = ArrayList<Double>()
        centers += Descriptive.quantile(sorted, 0.5)
        while (centers.size < min(k, sorted.distinct().size)) {
            centers += sorted.maxByOrNull { v -> centers.minOf { abs(v - it) } } ?: break
        }
        var c = centers.toDoubleArray().also { it.sort() }
        val label = IntArray(x.size)
        for (iter in 0 until iterations) {
            for (i in x.indices) label[i] = c.indices.minByOrNull { abs(x[i] - c[it]) } ?: 0
            val next = DoubleArray(c.size) { j ->
                var sum = 0.0
                var n = 0
                for (i in x.indices) if (label[i] == j) { sum += x[i]; n++ }
                if (n == 0) c[j] else sum / n
            }
            val moved = next.indices.sumOf { abs(next[it] - c[it]) }
            c = next
            if (moved < 1e-12) break
        }
        val clusters = c.indices.map { j ->
            val members = DoubleArray(values.size) { values[it] }.filterIndexed { i, _ -> label[i] == j }.toDoubleArray()
            if (members.isEmpty()) Cluster(0.0, 0.0, 0, 0.0, 0.0)
            else Cluster(Descriptive.mean(members), Descriptive.sd(members), members.size, members.minOrNull()!!, members.maxOrNull()!!)
        }
        return label to clusters
    }

    /**
     * Chooses k by comparing the BIC of mixtures with common variance. The variance has a floor
     * (3 % of the duration), otherwise nearly jitter-free data would reward useless clusters.
     */
    fun suggestK(values: DoubleArray, maxK: Int = 6): Int {
        val x = DoubleArray(values.size) { ln(values[it]) }
        val n = x.size
        var best = 1
        var bestBic = Double.POSITIVE_INFINITY
        for (k in 1..min(maxK, values.distinct().size)) {
            val (label, _) = kMeansLog(values, k)
            val means = DoubleArray(k) { j -> x.filterIndexed { i, _ -> label[i] == j }.let { if (it.isEmpty()) 0.0 else it.average() } }
            val sizes = IntArray(k) { j -> label.count { it == j } }
            val sse = x.indices.sumOf { (x[it] - means[label[it]]).pow(2) }
            val v = max(sse / n, 0.03 * 0.03)
            var logLik = -n / 2.0 * ln(2 * PI * v) - sse / (2 * v)
            for (s in sizes) if (s > 0) logLik += s * ln(s.toDouble() / n)
            val bic = -2 * logLik + (2 * k) * ln(n.toDouble())
            if (bic < bestBic - 1e-9) {
                bestBic = bic
                best = k
            }
        }
        return best
    }
}
