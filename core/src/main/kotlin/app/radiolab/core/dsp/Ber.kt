package app.radiolab.core.dsp

import app.radiolab.core.stats.Interval
import app.radiolab.core.stats.Intervals
import app.radiolab.core.stats.Normal
import java.util.Random
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt

class BerPoint(val ebN0Db: Double, val bits: Long, val errors: Long, val theory: Double, val interval: Interval) {
    val ber: Double get() = if (bits == 0L) 0.0 else errors.toDouble() / bits
}

/**
 * Theoretical and symbol-level Monte Carlo BER (AWGN channel, ideal synchronisation).
 * OOK, ASK, BPSK and QPSK use a coherent receiver; FSK is binary, orthogonal and non-coherent.
 */
object Ber {
    fun theory(m: Modulation, ebN0Db: Double, askLow: Double = 0.35): Double {
        val g = Db.toLinear(ebN0Db)
        return when (m) {
            Modulation.OOK -> Normal.q(sqrt(g))
            // Distance (1−l) with mean energy (1+l²)/2: Pe = Q( sqrt(d²/(2N0)) ).
            Modulation.ASK -> Normal.q(sqrt(g * (1 - askLow) * (1 - askLow) / (1 + askLow * askLow)))
            Modulation.FSK -> 0.5 * exp(-g / 2)
            Modulation.BPSK, Modulation.QPSK -> Normal.q(sqrt(2 * g))
        }
    }

    fun simulate(
        m: Modulation,
        ebN0Db: Double,
        maxBits: Long,
        random: Random,
        targetErrors: Long = Long.MAX_VALUE,
        askLow: Double = 0.35,
        confidence: Double = 0.95,
        cancelled: () -> Boolean = { false },
    ): BerPoint {
        val g = Db.toLinear(ebN0Db)
        var bits = 0L
        var errors = 0L
        // N0 for a known mean Eb; σ is the deviation per real dimension: σ² = N0/2.
        when (m) {
            Modulation.OOK, Modulation.ASK -> {
                val low = if (m == Modulation.OOK) 0.0 else askLow
                val sigma = sqrt((1 + low * low) / 2 / g / 2)
                val threshold = (1 + low) / 2
                while (bits < maxBits && errors < targetErrors) {
                    if (bits and 0xFFFF == 0L && cancelled()) break
                    val b = random.nextBoolean()
                    val y = (if (b) 1.0 else low) + sigma * random.nextGaussian()
                    if ((y > threshold) != b) errors++
                    bits++
                }
            }
            Modulation.BPSK, Modulation.QPSK -> {
                // With Gray mapping QPSK is two independent BPSKs on I and Q: same BER at equal Eb.
                val sigma = sqrt(1 / g / 2)
                while (bits < maxBits && errors < targetErrors) {
                    if (bits and 0xFFFF == 0L && cancelled()) break
                    val b = random.nextBoolean()
                    val y = (if (b) 1.0 else -1.0) + sigma * random.nextGaussian()
                    if ((y > 0) != b) errors++
                    bits++
                }
            }
            Modulation.FSK -> {
                val sigma = sqrt(1 / g / 2)
                while (bits < maxBits && errors < targetErrors) {
                    if (bits and 0xFFFF == 0L && cancelled()) break
                    // By symmetry it is enough to always transmit the first tone.
                    val right = hypot(1 + sigma * random.nextGaussian(), sigma * random.nextGaussian())
                    val wrong = hypot(sigma * random.nextGaussian(), sigma * random.nextGaussian())
                    if (wrong > right) errors++
                    bits++
                }
            }
        }
        return BerPoint(ebN0Db, bits, errors, theory(m, ebN0Db, askLow), Intervals.wilson(errors, bits, confidence))
    }
}
