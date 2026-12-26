package app.radiolab.core.dsp

import app.radiolab.core.Tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

enum class FilterKind(label: Tr) {
    LOWPASS(Tr("Passa-basso", "Low-pass")),
    HIGHPASS(Tr("Passa-alto", "High-pass")),
    BANDPASS(Tr("Passa-banda", "Band-pass")),
    MOVING_AVERAGE(Tr("Media mobile", "Moving average"));

    val label: String by label
}

object Filters {
    fun sinc(x: Double): Double = if (abs(x) < 1e-12) 1.0 else sin(PI * x) / (PI * x)

    /** Full convolution: length x + h − 1. */
    fun convolve(x: DoubleArray, h: DoubleArray): DoubleArray {
        if (x.isEmpty() || h.isEmpty()) return DoubleArray(0)
        val y = DoubleArray(x.size + h.size - 1)
        for (i in x.indices) {
            val v = x[i]
            if (v == 0.0) continue
            for (k in h.indices) y[i + k] += v * h[k]
        }
        return y
    }

    fun convolve(x: Iq, h: DoubleArray): Iq = Iq(convolve(x.re, h), convolve(x.im, h))

    /** Applies a symmetric FIR and compensates its group delay: the output is aligned with the input. */
    fun applyAligned(x: DoubleArray, h: DoubleArray): DoubleArray {
        val full = convolve(x, h)
        val delay = (h.size - 1) / 2
        return DoubleArray(x.size) { full[it + delay] }
    }

    /** Windowed-sinc low-pass (Hamming), unit DC gain. [cutoff] in cycles/sample. */
    fun lowpass(cutoff: Double, taps: Int): DoubleArray {
        require(cutoff > 0 && cutoff < 0.5) { "Cutoff must be between 0 and half the sampling rate" }
        val n = taps or 1
        val w = Window.HAMMING.coefficients(n)
        val h = DoubleArray(n) { 2 * cutoff * sinc(2 * cutoff * (it - (n - 1) / 2.0)) * w[it] }
        val sum = h.sum()
        return DoubleArray(n) { h[it] / sum }
    }

    /** High-pass by spectral inversion. */
    fun highpass(cutoff: Double, taps: Int): DoubleArray {
        val h = lowpass(cutoff, taps)
        val mid = h.size / 2
        return DoubleArray(h.size) { (if (it == mid) 1.0 else 0.0) - h[it] }
    }

    fun bandpass(low: Double, high: Double, taps: Int): DoubleArray {
        require(low < high)
        val a = lowpass(high, taps)
        val b = lowpass(low, taps)
        return DoubleArray(a.size) { a[it] - b[it] }
    }

    fun movingAverage(length: Int): DoubleArray = DoubleArray(length) { 1.0 / length }

    fun design(kind: FilterKind, low: Double, high: Double, taps: Int): DoubleArray = when (kind) {
        FilterKind.LOWPASS -> lowpass(high, taps)
        FilterKind.HIGHPASS -> highpass(low, taps)
        FilterKind.BANDPASS -> bandpass(low, high, taps)
        FilterKind.MOVING_AVERAGE -> movingAverage(taps or 1)
    }

    /** Magnitude of the frequency response in dB, at [points] frequencies between 0 and 0.5 cycles/sample. */
    fun responseDb(h: DoubleArray, points: Int = 256): Spectrum {
        val f = DoubleArray(points) { 0.5 * it / (points - 1) }
        return Spectrum(f, DoubleArray(points) { i ->
            var re = 0.0
            var im = 0.0
            for (k in h.indices) {
                re += h[k] * cos(2 * PI * f[i] * k)
                im -= h[k] * sin(2 * PI * f[i] * k)
            }
            max(-120.0, 20 * log10(max(hypot(re, im), 1e-12)))
        })
    }

    /** Discretised first-order RC filter: y[n] = y[n−1] + α(x[n] − y[n−1]). */
    fun singlePole(x: DoubleArray, cutoff: Double): DoubleArray {
        val alpha = 1 - exp(-2 * PI * cutoff)
        val y = DoubleArray(x.size)
        var state = 0.0
        for (i in x.indices) {
            state += alpha * (x[i] - state)
            y[i] = state
        }
        return y
    }

    /** Root-raised-cosine pulse, unit energy, `span·sps + 1` samples long. */
    fun rootRaisedCosine(sps: Int, rolloff: Double, span: Int): DoubleArray {
        require(rolloff > 0 && rolloff <= 1)
        val n = span * sps + 1
        val h = DoubleArray(n) { i ->
            val t = (i - (n - 1) / 2.0) / sps
            val singular = 1 / (4 * rolloff)
            when {
                abs(t) < 1e-9 -> 1 - rolloff + 4 * rolloff / PI
                abs(abs(t) - singular) < 1e-9 -> rolloff / sqrt(2.0) *
                    ((1 + 2 / PI) * sin(PI / (4 * rolloff)) + (1 - 2 / PI) * cos(PI / (4 * rolloff)))
                else -> {
                    val num = sin(PI * t * (1 - rolloff)) + 4 * rolloff * t * cos(PI * t * (1 + rolloff))
                    num / (PI * t * (1 - (4 * rolloff * t) * (4 * rolloff * t)))
                }
            }
        }
        val norm = sqrt(h.sumOf { it * it })
        return DoubleArray(n) { h[it] / norm }
    }
}
