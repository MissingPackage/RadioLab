package app.radiolab.core.dsp

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Complex baseband signal: x[n] = re[n] + j·im[n]. */
class Iq(val re: DoubleArray, val im: DoubleArray) {
    init {
        require(re.size == im.size) { "I and Q must have the same length" }
    }

    constructor(size: Int) : this(DoubleArray(size), DoubleArray(size))

    val size: Int get() = re.size

    fun magnitude(): DoubleArray = DoubleArray(size) { hypot(re[it], im[it]) }

    fun phase(): DoubleArray = DoubleArray(size) { atan2(im[it], re[it]) }

    /** Mean power E[|x|²]. */
    fun power(): Double {
        if (size == 0) return 0.0
        var acc = 0.0
        for (i in 0 until size) acc += re[i] * re[i] + im[i] * im[i]
        return acc / size
    }

    /** Multiplies by e^{jθ}. */
    fun rotate(theta: Double): Iq {
        val c = cos(theta)
        val s = sin(theta)
        return Iq(
            DoubleArray(size) { re[it] * c - im[it] * s },
            DoubleArray(size) { re[it] * s + im[it] * c },
        )
    }

    /** Moves the signal to frequency [cyclesPerSample]: Re{ x[n]·e^{j2πfn} }. */
    fun toPassband(cyclesPerSample: Double, phase: Double = 0.0): DoubleArray = DoubleArray(size) {
        val a = 2 * PI * cyclesPerSample * it + phase
        re[it] * cos(a) - im[it] * sin(a)
    }

    fun slice(from: Int, until: Int): Iq = Iq(re.copyOfRange(from, until), im.copyOfRange(from, until))

    companion object {
        fun real(values: DoubleArray): Iq = Iq(values.copyOf(), DoubleArray(values.size))
    }
}
