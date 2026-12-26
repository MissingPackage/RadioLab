package app.radiolab.core

import app.radiolab.core.stats.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Random
import kotlin.math.exp
import kotlin.math.sqrt

class StatsTest {
    @Test fun `normal distribution against reference values`() {
        assertEquals(0.9750021048517795, Normal.cdf(1.96), 1e-13)
        assertEquals(2.866515718791939e-7, Normal.q(5.0), 1e-19)
        assertEquals(6.22096057427178e-16, Normal.q(8.0), 1e-28)
        assertEquals(1.959963984540054, Normal.quantile(0.975), 1e-10)
        assertEquals(-3.090232306167813, Normal.quantile(0.001), 1e-10)
    }

    @Test fun `Student t and chi-squared against reference values`() {
        assertEquals(2.7764451051977987, StudentT.quantile(0.975, 4.0), 1e-9)
        assertEquals(2.2281388519649385, StudentT.quantile(0.975, 10.0), 1e-9)
        assertEquals(12.706204736432095, StudentT.quantile(0.975, 1.0), 1e-7)
        assertEquals(0.5, StudentT.cdf(0.0, 7.0), 1e-15)
        assertEquals(3.841458820694124, ChiSquared.quantile(0.95, 1.0), 1e-8)
        assertEquals(18.307038053275146, ChiSquared.quantile(0.95, 10.0), 1e-8)
    }

    @Test fun `regression against the Anscombe dataset`() {
        val x = doubleArrayOf(10.0, 8.0, 13.0, 9.0, 11.0, 14.0, 6.0, 4.0, 12.0, 7.0, 5.0)
        val y = doubleArrayOf(8.04, 6.95, 7.58, 8.81, 8.33, 9.96, 7.24, 4.26, 10.84, 4.82, 5.68)
        val r = Regression.fit(x, y)
        assertEquals(0.5000909, r.slope, 1e-6)
        assertEquals(3.0000909, r.intercept, 1e-6)
        assertEquals(0.1179055, r.slopeSe, 1e-6)
        assertEquals(1.1247468, r.interceptSe, 1e-6)
        assertEquals(1.2366033, r.residualSd, 1e-6)
        assertEquals(0.6665425, r.r2, 1e-6)
    }

    @Test fun `path loss fit recovers parameters and distance`() {
        val exact = listOf(1.0, 2.0, 4.0, 8.0).map { PathLoss.Sample(it, PathLoss.rssi(-59.0, 2.4, it)) }
        val f = PathLoss.fit(exact)
        assertEquals(2.4, f.exponent, 1e-10); assertEquals(-59.0, f.p0, 1e-10)
        assertEquals(5.0, f.distanceFor(PathLoss.rssi(-59.0, 2.4, 5.0)), 1e-9)
        val noisy = PathLoss.fit(PathLoss.simulate(-59.0, 2.4, 4.0, doubleArrayOf(0.5, 1.0, 2.0, 4.0, 8.0), 200, Random(1)))
        assertTrue(2.4 in noisy.exponentInterval(0.999))
        assertEquals(4.0, noisy.sigma, 0.3)
    }

    @Test fun `intervals reach nominal coverage`() {
        val t = MonteCarlo.coverage(5.0, 2.0, 5, 0.95, 20_000, true, Random(1))
        assertEquals(0.95, t.rate, 0.006)
        val z = MonteCarlo.coverage(5.0, 2.0, 5, 0.95, 20_000, false, Random(1))
        // With n = 5 normal quantiles cover only about 88 %.
        assertEquals(0.8784, z.rate, 0.01)
    }

    @Test fun `Wilson interval against reference values and at the extremes`() {
        val i = Intervals.wilson(10, 100)
        assertEquals(0.05522914, i.low, 1e-6); assertEquals(0.17436566, i.high, 1e-6)
        assertEquals(0.0, Intervals.wilson(0, 50).low, 0.0)
        assertTrue(Intervals.wilson(0, 50).high > 0.05)
        assertEquals(1.0, Intervals.wilson(50, 50).high, 0.0)
    }

    @Test fun `maximum likelihood is really a maximum`() {
        val r = Random(2)
        val x = DoubleArray(50) { 3 + 2 * r.nextGaussian() }
        val m = GaussianMle.fit(x)
        for (dm in listOf(-0.1, 0.0, 0.1)) for (ds in listOf(-0.1, 0.0, 0.1)) {
            assertTrue(GaussianMle.logLikelihood(x, m.mean + dm, m.sigma + ds) <= m.logLikelihood + 1e-9)
        }
        assertEquals(Descriptive.sd(x) * sqrt(49.0 / 50), m.sigma, 1e-12)
    }

    @Test fun `detection and ROC`() {
        val d = Detection(0.5, 1.0, 16)
        assertEquals(2.0, d.separation, 1e-12)
        val th = d.threshold(0.05)
        assertEquals(0.05, d.falseAlarm(th), 1e-10)
        assertEquals(0.6387600, d.detection(th), 1e-6)
        val roc = Roc.empirical(d.simulateMeans(4000, false, Random(1)), d.simulateMeans(4000, true, Random(2)))
        assertEquals(d.auc, Roc.auc(roc), 0.01)
        assertEquals(d.auc, Roc.auc(Roc.theoretical(d, 2000)), 0.001)
        assertEquals(0.5, Roc.auc(listOf(RocPoint(0.0, 0.0), RocPoint(1.0, 1.0))), 0.0)
        // On ties the ROC must rise diagonally, not in favour of the signal.
        assertEquals(0.5, Roc.auc(Roc.empirical(DoubleArray(10) { 1.0 }, DoubleArray(10) { 1.0 })), 1e-12)
    }

    @Test fun `Monte Carlo converges to the Gaussian tail`() {
        val s = MonteCarlo.tailProbability(1.0, 200_000, Random(4)).last()
        assertEquals(200_000, s.n)
        assertEquals(Normal.q(1.0), s.estimate, 0.004)
        assertTrue(s.interval.width < 0.005)
    }

    @Test fun `histogram, median and autocorrelation`() {
        val h = Histogram.of(doubleArrayOf(0.0, 0.5, 1.0, 2.0), 2, 0.0, 2.0)
        assertArrayEquals(intArrayOf(2, 2), h.counts)
        assertEquals(4, Histogram.of(DoubleArray(4) { 7.0 }, 5).counts.sum())
        assertEquals(2.5, Descriptive.summary(doubleArrayOf(4.0, 1.0, 3.0, 2.0)).median, 1e-12)
        val square = DoubleArray(400) { if (it % 20 < 10) 1.0 else 0.0 }
        val r = Descriptive.autocorrelation(square, 40)
        assertEquals(1.0, r[0], 1e-12)
        assertEquals(20, (15..25).maxByOrNull { r[it] })
        assertTrue(r[10] < -0.9)
    }

    @Test fun `suggested number of clusters finds the true groups`() {
        val r = Random(6)
        fun group(center: Double, n: Int) = List(n) { center * exp(0.05 * r.nextGaussian()) }
        val v = (group(350.0, 60) + group(1050.0, 50) + group(10_000.0, 4)).toDoubleArray()
        assertEquals(3, Clustering.suggestK(v))
        val c = Clustering.kMeansLog(v, 3).second
        assertEquals(350.0, c[0].center, 10.0); assertEquals(1050.0, c[1].center, 30.0)
        assertEquals(listOf(60, 50, 4), c.map { it.count })
        assertEquals(1, Clustering.suggestK(DoubleArray(30) { 500.0 }))
    }
}
