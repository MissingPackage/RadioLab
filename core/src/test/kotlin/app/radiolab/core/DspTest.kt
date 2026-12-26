package app.radiolab.core

import app.radiolab.core.dsp.*
import app.radiolab.core.stats.Descriptive
import org.junit.Assert.*
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

class DspTest {
    @Test fun `FFT matches the DFT computed from its definition`() {
        val r = Random(3)
        val n = 32
        val re = DoubleArray(n) { r.nextGaussian() }
        val im = DoubleArray(n) { r.nextGaussian() }
        val fr = re.copyOf(); val fi = im.copyOf()
        Fft.transform(fr, fi)
        for (k in 0 until n) {
            var a = 0.0; var b = 0.0
            for (i in 0 until n) {
                val p = -2 * PI * k * i / n
                a += re[i] * cos(p) - im[i] * sin(p)
                b += re[i] * sin(p) + im[i] * cos(p)
            }
            assertEquals(a, fr[k], 1e-10)
            assertEquals(b, fi[k], 1e-10)
        }
    }

    @Test fun `inverse FFT returns the signal and Parseval holds`() {
        val r = Random(4)
        val re = DoubleArray(256) { r.nextGaussian() }
        val im = DoubleArray(256) { r.nextGaussian() }
        val a = re.copyOf(); val b = im.copyOf()
        Fft.transform(a, b)
        val time = re.indices.sumOf { re[it] * re[it] + im[it] * im[it] }
        assertEquals(time, a.indices.sumOf { a[it] * a[it] + b[it] * b[it] } / 256, 1e-9)
        Fft.transform(a, b, inverse = true)
        for (i in re.indices) { assertEquals(re[i], a[i], 1e-12); assertEquals(im[i], b[i], 1e-12) }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `FFT rejects lengths that are not powers of two`() = Fft.transform(DoubleArray(12), DoubleArray(12))

    @Test fun `a unit cosine reads zero dB at its frequency`() {
        val s = SpectrumAnalyzer.real(Signals.cosine(1.0, 64.0, 0.3, 1024.0, 1024), 1024.0, Window.RECT)
        assertEquals(64.0, s.frequencies[s.peakIndex], 1e-9)
        assertEquals(0.0, s.db[s.peakIndex], 1e-6)
    }

    @Test fun `complex spectrum tells positive from negative frequencies`() {
        val n = 512
        val x = Iq(DoubleArray(n) { cos(-2 * PI * 0.125 * it) }, DoubleArray(n) { sin(-2 * PI * 0.125 * it) })
        val s = SpectrumAnalyzer.complex(x, 1.0, Window.HANN, 512)
        assertEquals(-0.125, s.frequencies[s.peakIndex], 1e-9)
    }

    @Test fun `spectrogram follows a frequency hop`() {
        val x = Iq(1024)
        for (i in 0 until 1024) { val f = if (i < 512) -0.25 else 0.25; x.re[i] = cos(2 * PI * f * i); x.im[i] = sin(2 * PI * f * i) }
        val sg = SpectrumAnalyzer.spectrogram(x, 1.0, 64)
        fun peak(f: Int) = sg.frequencies[sg.db[f].indices.maxByOrNull { sg.db[f][it] }!!]
        assertEquals(-0.25, peak(0), 1e-9)
        assertEquals(0.25, peak(sg.db.size - 1), 1e-9)
    }

    @Test fun `computed and observed alias agree`() {
        assertEquals(3.0, Signals.aliasFrequency(7.0, 10.0), 1e-12)
        assertEquals(0.0, Signals.aliasFrequency(20.0, 10.0), 1e-12)
        assertEquals(4.0, Signals.aliasFrequency(4.0, 10.0), 1e-12)
        val fs = 1024.0
        val s = SpectrumAnalyzer.real(Signals.cosine(1.0, 900.0, 0.0, fs, 1024), fs, Window.RECT)
        assertEquals(Signals.aliasFrequency(900.0, fs), s.frequencies[s.peakIndex], 1e-9)
    }

    @Test fun `added noise has the requested SNR`() {
        val x = Signals.cosine(1.0, 10.0, 0.0, 1000.0, 200_000)
        val y = Signals.addNoise(x, 6.0, Random(1))
        val noise = DoubleArray(x.size) { y[it] - x[it] }
        assertEquals(6.0, Db.fromLinear(Signals.power(x) / Signals.power(noise)), 0.05)
    }

    @Test fun `filters pass and attenuate where they should`() {
        val lp = Filters.responseDb(Filters.lowpass(0.1, 101), 501)
        assertEquals(0.0, lp.db[0], 1e-9)
        assertEquals(-6.0, lp.db[100], 0.3)
        assertTrue(lp.db[200] < -45)
        val hp = Filters.responseDb(Filters.highpass(0.1, 101), 501)
        assertTrue(hp.db[0] < -45); assertEquals(0.0, hp.db[400], 0.05)
        val bp = Filters.responseDb(Filters.bandpass(0.1, 0.2, 101), 501)
        assertEquals(0.0, bp.db[150], 0.05); assertTrue(bp.db[0] < -45); assertTrue(bp.db[400] < -45)
    }

    @Test fun `the RRC filter pair causes no intersymbol interference`() {
        val sps = 16
        val h = Filters.rootRaisedCosine(sps, 0.35, 10)
        assertEquals(1.0, h.sumOf { it * it }, 1e-12)
        val rc = Filters.convolve(h, h)
        val mid = rc.size / 2
        assertEquals(1.0, rc[mid], 1e-9)
        for (k in 1..4) assertEquals(0.0, rc[mid + k * sps], 0.01)
    }

    @Test fun `every line code is invertible`() {
        val bits = Signals.randomBits(200, Random(9))
        for (c in LineCode.values()) {
            val d = c.decode(c.encode(bits))
            assertArrayEquals(c.name, bits, d.bits)
            assertEquals(0, d.violations)
        }
        assertArrayEquals(intArrayOf(0, 1, 1, 0), LineCode.MANCHESTER.encode(intArrayOf(1, 0)))
        assertArrayEquals(intArrayOf(1, 1, 0, 1, 0, 0), LineCode.PWM.encode(intArrayOf(1, 0)))
        assertEquals(1, LineCode.MANCHESTER.decode(intArrayOf(1, 1)).violations)
    }

    @Test fun `without noise the chain returns the bits for every combination`() {
        val bits = Signals.randomBits(41, Random(5))
        for (m in Modulation.values()) for (c in LineCode.values()) for (p in PulseShape.values()) for (mf in listOf(true, false)) {
            val r = Link.run(bits, LinkParams(m, c, p, noise = false, matchedFilter = mf))
            assertEquals("$m $c $p filter=$mf", 0, r.bitErrors)
            assertEquals(0, r.violations)
        }
    }

    @Test fun `matched filter without noise returns the symbol`() {
        val r = Link.run(intArrayOf(1, 0, 1, 1, 0, 0, 1, 0), LinkParams(Modulation.QPSK, noise = false))
        for (k in 0 until r.symbols.size) {
            assertEquals(r.symbols.re[k], r.samples.re[k], 1e-12)
            assertEquals(r.symbols.im[k], r.samples.im[k], 1e-12)
        }
    }

    @Test fun `synchronisation recovers a known delay`() {
        val bits = Signals.randomBits(64, Random(2))
        for (m in Modulation.values()) for (d in listOf(-0.4, -0.25, 0.125, 0.4)) {
            val on = Link.run(bits, LinkParams(m, timingOffset = d, esN0Db = 20.0))
            assertEquals("$m", d, on.chosenTiming, 0.07)
            assertEquals("$m $d", 0, on.bitErrors)
        }
        val off = Link.run(bits, LinkParams(Modulation.BPSK, timingOffset = 0.45, symbolSync = false, noise = false))
        val on = Link.run(bits, LinkParams(Modulation.BPSK, timingOffset = 0.45, noise = false))
        val mean = { r: LinkResult -> r.samples.re.sumOf { abs(it) } }
        assertTrue(mean(off) < mean(on))
    }

    @Test fun `phase correction straightens the constellation`() {
        val bits = Signals.randomBits(64, Random(2))
        val p = LinkParams(Modulation.BPSK, phaseOffsetDeg = 170.0, esN0Db = 20.0)
        assertEquals(64, Link.run(bits, p).bitErrors)
        val fixed = Link.run(bits, p.copy(phaseCorrection = true))
        assertEquals(0, fixed.bitErrors)
        assertEquals(170.0 * PI / 180, fixed.estimatedPhase, 0.1)
    }

    @Test fun `noise at the filter output has the expected variance`() {
        // With many symbols the spread of BPSK samples must be 1/(2·Es/N0) per dimension.
        val bits = Signals.randomBits(20_000, Random(7))
        val r = Link.run(bits, LinkParams(Modulation.BPSK, samplesPerSymbol = 8, esN0Db = 7.0, symbolSync = false))
        val err = DoubleArray(r.symbols.size) { r.samples.re[it] - r.symbols.re[it] }
        assertEquals(1 / (2 * Db.toLinear(7.0)), Descriptive.variance(err), 0.003)
    }

    @Test fun `the full chain matches the theoretical BER`() {
        val bits = Signals.randomBits(60_000, Random(8))
        for ((m, db) in listOf(Modulation.BPSK to 5.0, Modulation.FSK to 9.0)) {
            val r = Link.run(bits, LinkParams(m, samplesPerSymbol = 8, esN0Db = db, symbolSync = false))
            val expected = Ber.theory(m, db)
            val sd = sqrt(expected * (1 - expected) / bits.size)
            assertEquals("$m", expected, r.bitErrors / 60_000.0, 4 * sd)
        }
    }

    @Test fun `theoretical BERs match known values`() {
        // Table values: BPSK at 9.59 dB → 1e-5; at 0 dB → 0.0786.
        assertEquals(0.0786496, Ber.theory(Modulation.BPSK, 0.0), 1e-6)
        assertEquals(1e-5, Ber.theory(Modulation.BPSK, 9.588), 2e-8)
        assertEquals(Ber.theory(Modulation.BPSK, 4.0), Ber.theory(Modulation.QPSK, 4.0), 0.0)
        // OOK costs 3.01 dB more than BPSK at equal mean energy.
        assertEquals(Ber.theory(Modulation.BPSK, 5.0), Ber.theory(Modulation.OOK, 5.0 + Db.fromLinear(2.0)), 1e-12)
        assertEquals(Ber.theory(Modulation.OOK, 6.0), Ber.theory(Modulation.ASK, 6.0, askLow = 0.0), 1e-15)
    }

    @Test fun `BER simulation is close to theory and reproducible`() {
        for (m in Modulation.values()) {
            val p = Ber.simulate(m, 6.0, 300_000, Random(11))
            val sd = sqrt(p.theory * (1 - p.theory) / p.bits)
            assertEquals("$m", p.theory, p.ber, 4 * sd)
            assertEquals(p.errors, Ber.simulate(m, 6.0, 300_000, Random(11)).errors)
        }
    }

    @Test fun `eye diagram goes through the decided samples`() {
        val r = Link.run(Signals.randomBits(20, Random(1)), LinkParams(Modulation.BPSK))
        val eye = Link.eyeTraces(r)
        assertTrue(eye.isNotEmpty())
        assertEquals(r.samples.re[0], eye[0][r.params.samplesPerSymbol], 1e-12)
    }

    @Test fun `text and bits`() {
        assertArrayEquals(intArrayOf(0, 1, 0, 0, 0, 0, 0, 1), Signals.textToBits("A"))
        assertArrayEquals(intArrayOf(1, 0, 1), Signals.parseBits("1 0,x1"))
        assertEquals(1.0, hypot(Iq.real(doubleArrayOf(1.0)).rotate(1.0).re[0], Iq.real(doubleArrayOf(1.0)).rotate(1.0).im[0]), 1e-12)
    }
}
