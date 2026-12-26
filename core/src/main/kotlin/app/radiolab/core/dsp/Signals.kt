package app.radiolab.core.dsp

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

object Db {
    fun toLinear(db: Double): Double = 10.0.pow(db / 10)
    fun fromLinear(ratio: Double): Double = 10 * log10(ratio)
    fun dbmToMilliwatt(dbm: Double): Double = toLinear(dbm)
    fun milliwattToDbm(mw: Double): Double = fromLinear(mw)
}

object Signals {
    /** A·cos(2πft + φ) sampled at [sampleRate]. */
    fun cosine(amplitude: Double, frequency: Double, phase: Double, sampleRate: Double, samples: Int): DoubleArray =
        DoubleArray(samples) { amplitude * cos(2 * PI * frequency * it / sampleRate + phase) }

    /**
     * Apparent frequency of a tone [f] observed at sampling rate [fs]:
     * distance from the closest multiple of fs, always in [0, fs/2].
     */
    fun aliasFrequency(f: Double, fs: Double): Double = abs(f - fs * Math.rint(f / fs))

    fun power(x: DoubleArray): Double = if (x.isEmpty()) 0.0 else x.sumOf { it * it } / x.size

    /** Real white Gaussian noise with standard deviation [sigma]. */
    fun gaussianNoise(samples: Int, sigma: Double, random: Random): DoubleArray =
        DoubleArray(samples) { sigma * random.nextGaussian() }

    /** Adds real white noise so that the ratio of mean powers equals [snrDb]. */
    fun addNoise(x: DoubleArray, snrDb: Double, random: Random): DoubleArray {
        val sigma = sqrt(power(x) / Db.toLinear(snrDb))
        return DoubleArray(x.size) { x[it] + sigma * random.nextGaussian() }
    }

    fun parseBits(text: String): IntArray = text.filter { it == '0' || it == '1' }.map { it - '0' }.toIntArray()

    fun randomBits(count: Int, random: Random): IntArray = IntArray(count) { if (random.nextBoolean()) 1 else 0 }

    fun textToBits(text: String): IntArray = text.toByteArray(Charsets.UTF_8)
        .flatMap { b -> (7 downTo 0).map { (b.toInt() shr it) and 1 } }.toIntArray()
}
