package app.radiolab.core.dsp

import app.radiolab.core.Tr

/** Line code: turns each bit into one or more on/off "chips" before modulation. */
enum class LineCode(label: Tr, val chipsPerBit: Int, description: Tr) {
    NRZ(Tr("NRZ"), 1, Tr("Ogni bit resta sul suo livello per tutta la durata. Semplice, ma lunghe serie uguali non hanno transizioni.", "Every bit stays at its level for the whole duration. Simple, but long equal runs have no transitions.")),
    MANCHESTER(Tr("Manchester"), 2, Tr("Convenzione IEEE 802.3: 0 = alto→basso, 1 = basso→alto. Una transizione garantita a metà di ogni bit.", "IEEE 802.3 convention: 0 = high→low, 1 = low→high. A guaranteed transition in the middle of every bit.")),
    PWM(Tr("Larghezza d'impulso", "Pulse width"), 3, Tr("0 = impulso corto (1 chip su 3), 1 = impulso lungo (2 chip su 3). Ogni bit comincia con un fronte di salita.", "0 = short pulse (1 chip in 3), 1 = long pulse (2 chips in 3). Every bit starts with a rising edge."));

    val label: String by label
    val description: String by description

    fun encode(bits: IntArray): IntArray {
        val out = IntArray(bits.size * chipsPerBit)
        for (i in bits.indices) {
            val b = bits[i]
            when (this) {
                NRZ -> out[i] = b
                MANCHESTER -> {
                    out[2 * i] = 1 - b
                    out[2 * i + 1] = b
                }
                PWM -> {
                    out[3 * i] = 1
                    out[3 * i + 1] = b
                    out[3 * i + 2] = 0
                }
            }
        }
        return out
    }

    /**
     * Decodes the chips. [violations] counts the groups the code cannot produce
     * (for example 00 or 11 in Manchester): these are channel errors the receiver can
     * recognise without knowing the transmitted bits.
     */
    fun decode(chips: IntArray): Decoded {
        val n = chips.size / chipsPerBit
        val bits = IntArray(n)
        var violations = 0
        for (i in 0 until n) {
            when (this) {
                NRZ -> bits[i] = chips[i]
                MANCHESTER -> {
                    val a = chips[2 * i]
                    val b = chips[2 * i + 1]
                    if (a == b) violations++
                    bits[i] = b
                }
                PWM -> {
                    val a = chips[3 * i]
                    val c = chips[3 * i + 2]
                    if (a != 1 || c != 0) violations++
                    bits[i] = chips[3 * i + 1]
                }
            }
        }
        return Decoded(bits, violations)
    }

    class Decoded(val bits: IntArray, val violations: Int)
}
