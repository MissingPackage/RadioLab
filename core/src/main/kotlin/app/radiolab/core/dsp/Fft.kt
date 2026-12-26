package app.radiolab.core.dsp

import app.radiolab.core.Tr
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin

enum class Window(label: Tr) {
    RECT(Tr("Rettangolare", "Rectangular")),
    HANN(Tr("Hann")),
    HAMMING(Tr("Hamming")),
    BLACKMAN(Tr("Blackman"));

    val label: String by label

    fun coefficients(n: Int): DoubleArray {
        if (n == 1) return doubleArrayOf(1.0)
        return DoubleArray(n) { i ->
            val x = 2 * PI * i / (n - 1)
            when (this) {
                RECT -> 1.0
                HANN -> 0.5 - 0.5 * cos(x)
                HAMMING -> 0.54 - 0.46 * cos(x)
                BLACKMAN -> 0.42 - 0.5 * cos(x) + 0.08 * cos(2 * x)
            }
        }
    }
}

/** In-place iterative radix-2 FFT. */
object Fft {
    fun isPowerOfTwo(n: Int): Boolean = n > 0 && (n and (n - 1)) == 0

    fun nextPowerOfTwo(n: Int): Int {
        var p = 1
        while (p < n) p = p shl 1
        return p
    }

    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean = false) {
        val n = re.size
        require(n == im.size)
        require(isPowerOfTwo(n)) { "Radix-2 FFT needs a power of two, not $n" }
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val half = len / 2
            // Twiddles computed directly: no error build-up.
            val wr = DoubleArray(half) { cos(2 * PI * it / len) }
            val wi = DoubleArray(half) { sign * sin(2 * PI * it / len) }
            var start = 0
            while (start < n) {
                for (k in 0 until half) {
                    val a = start + k
                    val b = a + half
                    val xr = re[b] * wr[k] - im[b] * wi[k]
                    val xi = re[b] * wi[k] + im[b] * wr[k]
                    re[b] = re[a] - xr
                    im[b] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                }
                start += len
            }
            len = len shl 1
        }
        if (inverse) for (i in 0 until n) {
            re[i] /= n.toDouble()
            im[i] /= n.toDouble()
        }
    }
}

/** Spectrum in dB with its frequency axis. */
class Spectrum(val frequencies: DoubleArray, val db: DoubleArray) {
    val peakIndex: Int get() = db.indices.maxByOrNull { db[it] } ?: 0
}

/** Spectrogram: `db[frame][bin]`, with bins from −fs/2 to +fs/2 (complex) or from 0 to fs/2 (real). */
class Spectrogram(val times: DoubleArray, val frequencies: DoubleArray, val db: Array<DoubleArray>)

object SpectrumAnalyzer {
    private const val FLOOR_DB = -120.0

    private fun toDb(magnitude: Double): Double =
        max(FLOOR_DB, 20 * log10(max(magnitude, 1e-12)))

    /**
     * One-sided spectrum of a real signal. A cosine of amplitude 1 falling
     * exactly on a bin reads 0 dB.
     */
    fun real(x: DoubleArray, sampleRate: Double, window: Window = Window.HANN, minFft: Int = 1024): Spectrum {
        val n = Fft.nextPowerOfTwo(max(x.size, minFft))
        val w = window.coefficients(x.size)
        val gain = w.sum()
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (i in x.indices) re[i] = x[i] * w[i]
        Fft.transform(re, im)
        val half = n / 2 + 1
        return Spectrum(
            DoubleArray(half) { it * sampleRate / n },
            DoubleArray(half) {
                val scale = if (it == 0 || it == n / 2) 1.0 else 2.0
                toDb(scale * hypot(re[it], im[it]) / gain)
            },
        )
    }

    /** Two-sided spectrum of a complex signal, centred on zero frequency. */
    fun complex(x: Iq, sampleRate: Double, window: Window = Window.HANN, minFft: Int = 1024): Spectrum {
        val n = Fft.nextPowerOfTwo(max(x.size, minFft))
        val w = window.coefficients(x.size)
        val gain = w.sum()
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (i in 0 until x.size) {
            re[i] = x.re[i] * w[i]
            im[i] = x.im[i] * w[i]
        }
        Fft.transform(re, im)
        return Spectrum(
            DoubleArray(n) { (it - n / 2) * sampleRate / n },
            DoubleArray(n) {
                val k = (it + n / 2) % n
                toDb(hypot(re[k], im[k]) / gain)
            },
        )
    }

    fun spectrogram(x: Iq, sampleRate: Double, nfft: Int = 64, hop: Int = nfft / 4, window: Window = Window.HANN): Spectrogram {
        require(Fft.isPowerOfTwo(nfft))
        require(hop > 0)
        val frames = if (x.size < nfft) 0 else (x.size - nfft) / hop + 1
        val w = window.coefficients(nfft)
        val gain = w.sum()
        val out = Array(frames) { f ->
            val re = DoubleArray(nfft) { x.re[f * hop + it] * w[it] }
            val im = DoubleArray(nfft) { x.im[f * hop + it] * w[it] }
            Fft.transform(re, im)
            DoubleArray(nfft) {
                val k = (it + nfft / 2) % nfft
                toDb(hypot(re[k], im[k]) / gain)
            }
        }
        return Spectrogram(
            DoubleArray(frames) { (it * hop + nfft / 2.0) / sampleRate },
            DoubleArray(nfft) { (it - nfft / 2) * sampleRate / nfft },
            out,
        )
    }
}
