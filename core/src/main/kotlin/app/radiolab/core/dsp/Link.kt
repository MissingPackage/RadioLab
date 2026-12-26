package app.radiolab.core.dsp

import app.radiolab.core.Tr
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class Modulation(val label: String, val bitsPerSymbol: Int) {
    OOK("OOK", 1),
    ASK("ASK", 1),
    FSK("FSK", 1),
    BPSK("BPSK", 1),
    QPSK("QPSK", 2),
}

enum class PulseShape(label: Tr) {
    RECT(Tr("Rettangolare", "Rectangular")), RRC(Tr("Radice di coseno rialzato", "Root raised cosine"));

    val label: String by label
}

data class LinkParams(
    val modulation: Modulation = Modulation.OOK,
    val lineCode: LineCode = LineCode.NRZ,
    val pulse: PulseShape = PulseShape.RECT,
    val samplesPerSymbol: Int = 32,
    val rolloff: Double = 0.35,
    /** Relative low level for ASK (0 = OOK). */
    val askLow: Double = 0.35,
    /** FSK modulation index h = 2Δf/Rs. With integer h the two tones are orthogonal even without a known phase. */
    val fskIndex: Double = 1.0,
    val noise: Boolean = true,
    /** Symbol energy over noise density, in dB. */
    val esN0Db: Double = 14.0,
    /** Timing error in fractions of a symbol, from −0.5 to 0.5. */
    val timingOffset: Double = 0.0,
    val phaseOffsetDeg: Double = 0.0,
    /** Frequency error in cycles per symbol. */
    val frequencyOffset: Double = 0.0,
    val matchedFilter: Boolean = true,
    val symbolSync: Boolean = true,
    val phaseCorrection: Boolean = false,
    val seed: Long = 1L,
)

/** Every intermediate quantity in the chain, from the transmitted bit to the decided one. */
class LinkResult(
    val params: LinkParams,
    val bits: IntArray,
    /** Padding bits added to complete the last symbol. */
    val paddingChips: Int,
    val chips: IntArray,
    val symbols: Iq,
    val transmitted: Iq,
    val received: Iq,
    /** Receive filter output; for FSK, real part = difference between the envelopes of the two correlators. */
    val filtered: Iq,
    /** Synchronisation metric for each candidate delay, in fractions of a symbol. */
    val timingCandidates: DoubleArray,
    val timingMetric: DoubleArray,
    val chosenTiming: Double,
    val sampleIndices: IntArray,
    val samples: Iq,
    val estimatedPhase: Double,
    val decidedChips: IntArray,
    val decodedBits: IntArray,
    val violations: Int,
    val firstSymbolIndex: Int,
) {
    val bitErrors: Int = bits.indices.count { bits[it] != decodedBits.getOrElse(it) { -1 } }
    val chipErrors: Int = chips.indices.count { chips[it] != decidedChips[it] }
}

/**
 * Numerical simulator of a radio link in equivalent complex baseband.
 *
 * Conventions: the transmitted waveform has the amplitude of the symbol; the receive
 * filter is normalised so that, without noise, the sample at the optimal instant is
 * exactly the symbol. With complex noise variance σ² per sample, the noise at the filter
 * output has variance σ²/sps, hence σ² = E[|a|²]·sps / (Es/N0).
 */
object Link {
    private const val RRC_SPAN = 10

    fun averageSymbolEnergy(p: LinkParams): Double = when (p.modulation) {
        Modulation.OOK -> 0.5
        Modulation.ASK -> (1 + p.askLow * p.askLow) / 2
        else -> 1.0
    }

    fun mapSymbols(chips: IntArray, p: LinkParams): Iq = when (p.modulation) {
        Modulation.OOK -> Iq.real(DoubleArray(chips.size) { chips[it].toDouble() })
        Modulation.ASK -> Iq.real(DoubleArray(chips.size) { if (chips[it] == 1) 1.0 else p.askLow })
        // For FSK the "symbol" is the sign of the frequency deviation.
        Modulation.FSK, Modulation.BPSK -> Iq.real(DoubleArray(chips.size) { if (chips[it] == 1) 1.0 else -1.0 })
        Modulation.QPSK -> {
            val n = chips.size / 2
            val a = 1 / sqrt(2.0)
            // Gray mapping: the first bit decides I, the second Q.
            Iq(
                DoubleArray(n) { if (chips[2 * it] == 1) a else -a },
                DoubleArray(n) { if (chips[2 * it + 1] == 1) a else -a },
            )
        }
    }

    private fun pulseTaps(p: LinkParams): DoubleArray {
        val sps = p.samplesPerSymbol
        return if (p.pulse == PulseShape.RECT || p.modulation == Modulation.FSK) DoubleArray(sps) { 1.0 }
        else Filters.rootRaisedCosine(sps, p.rolloff, RRC_SPAN).let { h ->
            val g = sqrt(sps.toDouble())
            DoubleArray(h.size) { h[it] * g }
        }
    }

    fun run(bits: IntArray, p: LinkParams): LinkResult {
        require(bits.isNotEmpty()) { "At least one bit is needed" }
        require(p.samplesPerSymbol >= 4)
        val sps = p.samplesPerSymbol
        val encoded = p.lineCode.encode(bits)
        val padding = (p.modulation.bitsPerSymbol - encoded.size % p.modulation.bitsPerSymbol) % p.modulation.bitsPerSymbol
        val chips = encoded.copyOf(encoded.size + padding)
        val symbols = mapSymbols(chips, p)
        val nSym = symbols.size
        val taps = pulseTaps(p)
        val length = taps.size

        // One guard symbol before and one after, plus the pulse tail.
        val guard = sps
        val total = guard + nSym * sps + length + guard
        val tx = Iq(total)
        if (p.modulation == Modulation.FSK) {
            var phase = 0.0
            for (k in 0 until nSym) for (i in 0 until sps) {
                val n = guard + k * sps + i
                tx.re[n] = cos(phase)
                tx.im[n] = sin(phase)
                phase += 2 * PI * symbols.re[k] * (p.fskIndex / 2) / sps
            }
        } else {
            for (k in 0 until nSym) for (i in 0 until length) {
                val n = guard + k * sps + i
                tx.re[n] += symbols.re[k] * taps[i]
                tx.im[n] += symbols.im[k] * taps[i]
            }
        }

        // Channel: delay, rotation, noise.
        val delay = (p.timingOffset * sps).roundToInt()
        val theta = p.phaseOffsetDeg * PI / 180
        val sigma = if (p.noise) sqrt(averageSymbolEnergy(p) * sps / Db.toLinear(p.esN0Db) / 2) else 0.0
        val random = Random(p.seed)
        val rx = Iq(total)
        for (n in 0 until total) {
            val m = n - delay
            val xr = if (m in 0 until total) tx.re[m] else 0.0
            val xi = if (m in 0 until total) tx.im[m] else 0.0
            val a = theta + 2 * PI * p.frequencyOffset * (n - guard) / sps
            val c = cos(a)
            val s = sin(a)
            rx.re[n] = xr * c - xi * s + sigma * random.nextGaussian()
            rx.im[n] = xr * s + xi * c + sigma * random.nextGaussian()
        }

        // Receive filter.
        val filtered: Iq
        val peakDelay: Int
        if (p.modulation == Modulation.FSK) {
            if (p.matchedFilter) {
                filtered = fskCorrelators(rx, sps, p.fskIndex)
                peakDelay = sps - 1
            } else {
                filtered = discriminator(rx, sps, p.fskIndex)
                peakDelay = sps / 2
            }
        } else if (p.matchedFilter) {
            val reversed = DoubleArray(length) { taps[length - 1 - it] / sps }
            val full = Filters.convolve(rx, reversed)
            filtered = full.slice(0, total)
            peakDelay = length - 1
        } else {
            filtered = rx
            peakDelay = if (p.pulse == PulseShape.RECT) sps / 2 else (length - 1) / 2
        }

        // Symbol synchronisation: try every delay in [−sps/2, sps/2).
        val base = guard + peakDelay
        val candidates = IntArray(sps) { it - sps / 2 }
        val metric = DoubleArray(sps) { timingMetric(filtered, base + candidates[it], sps, nSym, p.modulation) }
        val best = metric.indices.maxByOrNull { metric[it] } ?: (sps / 2)
        val tau = if (p.symbolSync) candidates[best] else 0
        val indices = IntArray(nSym) { (base + tau + it * sps).coerceIn(0, total - 1) }
        var samples = Iq(DoubleArray(nSym) { filtered.re[indices[it]] }, DoubleArray(nSym) { filtered.im[indices[it]] })

        // Phase correction on the first symbols, assumed known to the receiver (preamble).
        var phase = 0.0
        if (p.phaseCorrection && (p.modulation == Modulation.BPSK || p.modulation == Modulation.QPSK)) {
            var cr = 0.0
            var ci = 0.0
            for (k in 0 until minOf(8, nSym)) {
                cr += samples.re[k] * symbols.re[k] + samples.im[k] * symbols.im[k]
                ci += samples.im[k] * symbols.re[k] - samples.re[k] * symbols.im[k]
            }
            phase = atan2(ci, cr)
            samples = samples.rotate(-phase)
        }

        val decided = decide(samples, p, chips.size)
        val decoded = p.lineCode.decode(decided.copyOf(encoded.size))
        return LinkResult(
            p, bits, padding, chips, symbols, tx, rx, filtered,
            DoubleArray(sps) { candidates[it].toDouble() / sps }, metric, tau.toDouble() / sps,
            indices, samples, phase, decided, decoded.bits, decoded.violations, guard,
        )
    }

    private fun timingMetric(y: Iq, start: Int, sps: Int, nSym: Int, m: Modulation): Double {
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (k in 0 until nSym) {
            val i = start + k * sps
            if (i !in 0 until y.size) continue
            val v = if (m == Modulation.FSK) abs(y.re[i]) else hypot(y.re[i], y.im[i])
            sum += v
            sumSq += v * v
            count++
        }
        if (count == 0) return 0.0
        val mean = sum / count
        return when (m) {
            // With two amplitude levels, maximise their separation.
            Modulation.OOK, Modulation.ASK -> sumSq / count - mean * mean
            Modulation.FSK -> mean
            else -> sumSq / count
        }
    }

    /** Sliding correlators on the two tones, one symbol long: |y₁| − |y₀|. */
    private fun fskCorrelators(x: Iq, sps: Int, h: Double): Iq {
        val out = DoubleArray(x.size)
        val c = DoubleArray(sps) { cos(PI * h * it / sps) }
        val s = DoubleArray(sps) { sin(PI * h * it / sps) }
        for (n in 0 until x.size) {
            var ar = 0.0; var ai = 0.0; var br = 0.0; var bi = 0.0
            for (i in 0 until sps) {
                val m = n - sps + 1 + i
                if (m < 0) continue
                val r = x.re[m]
                val q = x.im[m]
                ar += r * c[i] + q * s[i]; ai += q * c[i] - r * s[i]
                br += r * c[i] - q * s[i]; bi += q * c[i] + r * s[i]
            }
            out[n] = (hypot(ar, ai) - hypot(br, bi)) / sps
        }
        return Iq.real(out)
    }

    /** Discriminator: instantaneous frequency normalised to the nominal deviation. */
    private fun discriminator(x: Iq, sps: Int, h: Double): Iq {
        val nominal = PI * h / sps
        return Iq.real(DoubleArray(x.size) { n ->
            if (n == 0) 0.0 else {
                val re = x.re[n] * x.re[n - 1] + x.im[n] * x.im[n - 1]
                val im = x.im[n] * x.re[n - 1] - x.re[n] * x.im[n - 1]
                if (re == 0.0 && im == 0.0) 0.0 else atan2(im, re) / nominal
            }
        })
    }

    private fun decide(y: Iq, p: LinkParams, chipCount: Int): IntArray = when (p.modulation) {
        // Envelope detection: no need to know the phase, as in cheap receivers.
        Modulation.OOK -> IntArray(chipCount) { if (hypot(y.re[it], y.im[it]) > 0.5) 1 else 0 }
        Modulation.ASK -> IntArray(chipCount) { if (hypot(y.re[it], y.im[it]) > (1 + p.askLow) / 2) 1 else 0 }
        Modulation.FSK, Modulation.BPSK -> IntArray(chipCount) { if (y.re[it] > 0) 1 else 0 }
        Modulation.QPSK -> IntArray(chipCount) {
            val k = it / 2
            if ((if (it % 2 == 0) y.re[k] else y.im[k]) > 0) 1 else 0
        }
    }

    /** Eye diagram traces: two symbols centred on the decision instant. */
    fun eyeTraces(r: LinkResult, maxTraces: Int = 80): List<DoubleArray> {
        val sps = r.params.samplesPerSymbol
        val useMagnitude = r.params.modulation == Modulation.OOK || r.params.modulation == Modulation.ASK
        return r.sampleIndices.take(maxTraces).mapNotNull { c ->
            val from = c - sps
            val to = c + sps
            if (from < 0 || to >= r.filtered.size) null
            else DoubleArray(2 * sps + 1) {
                val i = from + it
                if (useMagnitude) hypot(r.filtered.re[i], r.filtered.im[i]) else r.filtered.re[i]
            }
        }
    }
}
