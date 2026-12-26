package app.radiolab.core

import app.radiolab.core.stats.*
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

class PowerTest {
    /** AR(1) series rounded to whole dBm, like a real RSSI trace. */
    private fun series(mean: Double, sd: Double, rho: Double, n: Int, r: Random, round: Boolean = true): DoubleArray {
        var x = r.nextGaussian()
        return DoubleArray(n) { x = rho * x + sqrt(1 - rho * rho) * r.nextGaussian(); (mean + sd * x).let { v -> if (round) Math.rint(v) else v } }
    }

    @Test fun `decibel conversions`() {
        assertEquals(1.0, Decibel.milliwatt(0.0), 0.0)
        assertEquals(1e-6, Decibel.milliwatt(-60.0), 1e-18)
        assertEquals(-60.0, Decibel.dbm(1e-6), 1e-9)
        assertEquals(1.9953, Decibel.ratio(3.0), 1e-4)
    }

    @Test fun `effective sample size matches the theory of an autoregressive series`() {
        val r = Random(1)
        fun average(rho: Double) = (1..40).map { PowerSample.effectiveSize(series(-60.0, 4.0, rho, 2000, r)) / 2000 }.average()
        assertTrue(average(0.0) > 0.95)
        // n (1 − ρ) / (1 + ρ)
        assertEquals(1.0 / 3, average(0.5), 0.05)
        assertEquals(1.0 / 9, average(0.8), 0.03)
    }

    @Test fun `difference interval covers the truth even with correlated samples`() {
        val r = Random(7)
        for (rho in listOf(0.0, 0.6)) {
            var hits = 0
            repeat(600) {
                val c = PowerComparison(PowerSample(series(-58.0, 4.0, rho, 200, r)), PowerSample(series(-63.0, 6.0, rho, 150, r)))
                if (5.0 in c.differenceInterval) hits++
            }
            assertTrue("rho $rho: $hits of 600", hits / 600.0 in 0.90..0.98)
        }
    }

    @Test fun `Welch test against a worked example`() {
        // Independent values computed from the textbook formulas.
        val a = doubleArrayOf(-60.0, -64.0, -59.0, -65.0, -61.0, -63.0)
        val b = doubleArrayOf(-70.0, -66.0, -71.0, -65.0, -69.0, -67.0)
        val c = PowerComparison(PowerSample(a), PowerSample(b))
        assertEquals(6.0, a.size.toDouble(), 0.0)
        assertEquals(6.0, c.differenceDb, 1e-9)
        assertEquals(10.0, c.degreesOfFreedom, 1e-6)
        val se = sqrt(2 * Descriptive.variance(a) / 6)
        assertEquals(6 - 2.228139 * se, c.differenceInterval.low, 1e-4)
        assertTrue(c.significant && c.pValue < 0.01)
        assertEquals(3.981, c.typicalRatio, 1e-3)
    }

    @Test fun `comparison is antisymmetric`() {
        val r = Random(3)
        val a = PowerSample(series(-55.0, 3.0, 0.3, 100, r)); val b = PowerSample(series(-60.0, 5.0, 0.3, 80, r))
        val x = PowerComparison(a, b); val y = PowerComparison(b, a)
        assertEquals(x.differenceDb, -y.differenceDb, 1e-9)
        assertEquals(x.differenceInterval.low, -y.differenceInterval.high, 1e-9)
        assertEquals(1.0, x.meanPowerRatio * y.meanPowerRatio, 1e-9)
        assertEquals(x.pValue, y.pValue, 1e-9)
    }

    @Test fun `mean power exceeds typical power when the signal fluctuates`() {
        // For Gaussian dB values, mean power is higher by ln(10)/20 · σ² dB.
        val s = PowerSample(series(-60.0, 5.0, 0.0, 200_000, Random(9), round = false))
        assertEquals(Math.log(10.0) / 20 * 25, Decibel.dbm(s.meanMilliwatt) - s.summary.mean, 0.1)
    }

    @Test fun `constant readings keep the rounding uncertainty`() {
        val s = PowerSample(DoubleArray(50) { -60.0 })
        assertTrue(s.meanInterval(0.95).width > 0.05)
        val c = PowerComparison(s, PowerSample(DoubleArray(50) { -60.0 }))
        assertFalse(c.significant)
        assertTrue(abs(c.pValue - 1) < 1e-9 && c.meanPowerRatioInterval.low < 1 && c.meanPowerRatioInterval.high > 1)
    }
}
