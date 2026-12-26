package app.radiolab.core.subghz

import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** Field of a synthetic packet: `value = raw·scale + offset`. */
class PacketField(
    val name: String, val bits: Int, val unit: String, val scale: Double, val offset: Double,
    val min: Double, val max: Double, val default: Double, val explanation: String,
) {
    fun toRaw(value: Double): Int = ((value.coerceIn(min, max) - offset) / scale).roundToInt().coerceIn(0, (1 shl bits) - 1)
    fun fromRaw(raw: Int): Double = raw * scale + offset
}

class DecodedPacket(val raw: List<Int>, val values: List<Double>, val checkReceived: Int, val checkComputed: Int, val bits: IntArray, val startPulse: Int) {
    val valid: Boolean get() = checkReceived == checkComputed
}

/** Impairments the virtual channel applies to the durations. */
data class PulseChannel(
    /** Standard deviation of the jitter on each edge, in µs. */
    val jitterMicros: Double = 15.0,
    /** Transmitter clock error, in percent. */
    val clockErrorPercent: Double = 0.0,
    /** Probability that a pulse is split by a glitch. */
    val glitchProbability: Double = 0.0,
    /** Random pulses before and after the message, as an OOK receiver produces without a signal. */
    val idleNoise: Boolean = true,
) {
    fun apply(pulses: List<Pulse>, random: Random): List<Pulse> {
        val out = ArrayList<Pulse>()
        if (idleNoise) noise(out, 40, random)
        val factor = 1 + clockErrorPercent / 100
        for (p in pulses) {
            val d = max(20.0, p.micros * factor + jitterMicros * random.nextGaussian())
            if (glitchProbability > 0 && d > 150 && random.nextDouble() < glitchProbability) {
                val at = d * (0.2 + 0.6 * random.nextDouble())
                val g = 20 + 40 * random.nextDouble()
                SubParser.append(out, Pulse(p.high, at))
                SubParser.append(out, Pulse(!p.high, g))
                SubParser.append(out, Pulse(p.high, max(20.0, d - at - g)))
            } else SubParser.append(out, Pulse(p.high, d))
        }
        if (idleNoise) noise(out, 40, random)
        return out
    }

    private fun noise(out: MutableList<Pulse>, count: Int, random: Random) {
        var high = out.lastOrNull()?.high?.not() ?: true
        repeat(count) {
            SubParser.append(out, Pulse(high, 40.0 * 10.0.pow(random.nextDouble() * 1.3)))
            high = !high
        }
    }
}

/**
 * Fictional protocols, invented for RadioLab: they match no commercial product.
 */
enum class SyntheticProtocol(
    val title: String,
    val coding: String,
    val timeUnit: Double,
    val fields: List<PacketField>,
    val checkName: String,
    val documentation: String,
) {
    METEO(
        "RL-1 Meteo", "Larghezza d'impulso (PWM)", 400.0,
        listOf(
            PacketField("ID", 8, "", 1.0, 0.0, 0.0, 255.0, 66.0, "Identificativo casuale scelto all'accensione del sensore."),
            PacketField("Batteria scarica", 1, "", 1.0, 0.0, 0.0, 1.0, 0.0, "1 quando la pila va cambiata."),
            PacketField("Canale", 3, "", 1.0, 0.0, 0.0, 7.0, 1.0, "Selettore di canale sul sensore."),
            PacketField("Contatore", 4, "", 1.0, 0.0, 0.0, 15.0, 3.0, "Aumenta a ogni trasmissione: serve a scartare i duplicati."),
            PacketField("Temperatura", 12, "°C", 0.1, -100.0, -40.0, 85.0, 21.4, "12 bit senza segno, 0,1 °C per unità, con −100 °C di offset."),
            PacketField("Umidità", 8, "%", 0.5, 0.0, 0.0, 100.0, 48.0, "Passi da 0,5 %."),
            PacketField("Riservato", 4, "", 1.0, 0.0, 0.0, 15.0, 0.0, "Sempre zero: allinea il pacchetto a un numero intero di byte."),
        ),
        "CRC-8 (polinomio 0x31, iniziale 0x00)",
        "Unità T = 400 µs. Sincronismo: impulso 8T, pausa 4T. Bit 0: impulso T, pausa 2T. Bit 1: impulso 2T, pausa T. " +
            "40 bit di dati, dal più significativo, poi 8 bit di CRC. Il messaggio è ripetuto 3 volte con 10 ms di pausa.",
    ),
    SUOLO(
        "RL-2 Suolo", "Manchester", 250.0,
        listOf(
            PacketField("ID", 12, "", 1.0, 0.0, 0.0, 4095.0, 1234.0, "Identificativo a 12 bit."),
            PacketField("Contatore", 4, "", 1.0, 0.0, 0.0, 15.0, 7.0, "Aumenta a ogni trasmissione."),
            PacketField("Umidità del suolo", 8, "%", 0.5, 0.0, 0.0, 100.0, 35.5, "Passi da 0,5 %."),
            PacketField("Temperatura", 8, "°C", 0.5, -40.0, -40.0, 87.5, 14.5, "Passi da 0,5 °C con offset −40 °C."),
        ),
        "CRC-8 (polinomio 0x07, iniziale 0x00)",
        "Mezzo bit T = 250 µs, convenzione IEEE: 0 = alto→basso, 1 = basso→alto. Preambolo di 12 bit a 1, parola di sincronismo 0xD391, " +
            "32 bit di dati e 8 bit di CRC. Il messaggio è ripetuto 2 volte con 12 ms di pausa.",
    ),
    VENTO(
        "RL-3 Vento", "Distanza fra impulsi (PPM)", 500.0,
        listOf(
            PacketField("ID", 8, "", 1.0, 0.0, 0.0, 255.0, 17.0, "Identificativo a 8 bit."),
            PacketField("Velocità", 10, "m/s", 0.1, 0.0, 0.0, 60.0, 4.7, "10 bit, 0,1 m/s per unità."),
            PacketField("Direzione", 4, "°", 22.5, 0.0, 0.0, 337.5, 225.0, "Rosa dei venti in 16 settori da 22,5°."),
            PacketField("Batteria", 2, "/3", 1.0, 0.0, 0.0, 3.0, 3.0, "Quattro livelli di carica."),
        ),
        "XOR dei tre byte di dati",
        "Impulsi tutti uguali da T = 500 µs; l'informazione sta nella pausa che segue: 2T = 0, 4T = 1. Sincronismo: impulso T e pausa 8T. " +
            "24 bit di dati, 8 bit di controllo e un impulso finale. Il messaggio è ripetuto 4 volte con 15 ms di pausa.",
    );

    val payloadBits: Int = fields.sumOf { it.bits }

    fun packetBits(values: List<Double>): IntArray {
        require(values.size == fields.size)
        val out = ArrayList<Int>(payloadBits + 8)
        for (i in fields.indices) {
            val raw = fields[i].toRaw(values[i])
            for (b in fields[i].bits - 1 downTo 0) out += (raw shr b) and 1
        }
        val check = check(out.toIntArray())
        for (b in 7 downTo 0) out += (check shr b) and 1
        return out.toIntArray()
    }

    fun check(payload: IntArray): Int {
        val bytes = Bits.toBytes(payload)
        return when (this) {
            METEO -> Crc.crc8(bytes, 0x31, 0)
            SUOLO -> Crc.crc8(bytes, 0x07, 0)
            VENTO -> bytes.fold(0) { a, b -> a xor b }
        }
    }

    /** Ideal pulses, repetitions included. */
    fun transmit(values: List<Double>): List<Pulse> {
        val bits = packetBits(values)
        val out = ArrayList<Pulse>()
        val t = timeUnit
        fun put(high: Boolean, units: Double) = SubParser.append(out, Pulse(high, units * t))
        when (this) {
            METEO -> repeat(3) {
                put(true, 8.0); put(false, 4.0)
                for (b in bits) { put(true, 1.0 + b); put(false, 2.0 - b) }
                SubParser.append(out, Pulse(false, 10_000.0))
            }
            SUOLO -> repeat(2) {
                val all = IntArray(12) { 1 } + Bits.fromInt(0xD391, 16) + bits
                for (b in all) { put(b == 0, 1.0); put(b == 1, 1.0) }
                SubParser.append(out, Pulse(false, 12_000.0))
            }
            VENTO -> repeat(4) {
                put(true, 1.0); put(false, 8.0)
                for (b in bits) { put(true, 1.0); put(false, 2.0 + 2 * b) }
                put(true, 1.0)
                SubParser.append(out, Pulse(false, 15_000.0))
            }
        }
        return out
    }

    /** Finds all valid or corrupted messages in the pulse sequence. */
    fun receive(pulses: List<Pulse>, tolerance: Double = 0.35): List<DecodedPacket> {
        val found = ArrayList<DecodedPacket>()
        fun close(p: Pulse, high: Boolean, units: Double) = p.high == high && abs(p.micros - units * timeUnit) <= tolerance * units * timeUnit
        val need = payloadBits + 8
        when (this) {
            METEO -> {
                var i = 0
                while (i + 1 + 2 * need < pulses.size) {
                    if (close(pulses[i], true, 8.0) && close(pulses[i + 1], false, 4.0)) {
                        val bits = IntArray(need)
                        var ok = true
                        for (b in 0 until need) {
                            val h = pulses[i + 2 + 2 * b]
                            val l = pulses[i + 3 + 2 * b]
                            val last = b == need - 1
                            // Compare pulse with gap, not with an absolute threshold: this way the clock may be off.
                            if (!h.high || h.micros > 3 * timeUnit || (!last && l.micros > 3 * timeUnit)) { ok = false; break }
                            bits[b] = if (last) (if (h.micros > 1.5 * timeUnit) 1 else 0) else if (h.micros > l.micros) 1 else 0
                        }
                        if (ok) {
                            found += interpret(bits, i)
                            i += 2 + 2 * need
                            continue
                        }
                    }
                    i++
                }
            }
            VENTO -> {
                var i = 0
                while (i + 2 * need + 2 < pulses.size) {
                    if (close(pulses[i], true, 1.0) && close(pulses[i + 1], false, 8.0)) {
                        val bits = IntArray(need)
                        var ok = true
                        for (b in 0 until need) {
                            val h = pulses[i + 2 + 2 * b]
                            val l = pulses[i + 3 + 2 * b]
                            if (!h.high || h.micros > 2 * timeUnit || l.micros > 6 * timeUnit) { ok = false; break }
                            bits[b] = if (l.micros > 3 * timeUnit) 1 else 0
                        }
                        if (ok) {
                            found += interpret(bits, i)
                            i += 2 + 2 * need
                            continue
                        }
                    }
                    i++
                }
            }
            SUOLO -> {
                // Each duration becomes an integer number of half bits; then look for the sync word in both phases.
                val half = ArrayList<Int>()
                val origin = ArrayList<Int>()
                for ((i, p) in pulses.withIndex()) {
                    val units = (p.micros / timeUnit).roundToInt()
                    if (units in 1..2) repeat(units) { half += if (p.high) 1 else 0; origin += i }
                    // An out-of-range duration ends the message; the first half bit of the final gap is still useful.
                    else { if (units > 2) { half += if (p.high) 1 else 0; origin += i }; half += -1; origin += i }
                }
                val sync = Bits.fromInt(0xD391, 16)
                val length = 2 * (16 + need)
                var i = 0
                while (i + length <= half.size) {
                    var ok = true
                    for (b in 0 until 16 + need) {
                        val a = half[i + 2 * b]
                        val c = half[i + 2 * b + 1]
                        if (a < 0 || c < 0 || a == c || (b < 16 && c != sync[b])) { ok = false; break }
                    }
                    if (ok) {
                        found += interpret(IntArray(need) { half[i + 2 * (16 + it) + 1] }, origin[i])
                        i += length
                    } else i++
                }
            }
        }
        return found
    }

    private fun interpret(bits: IntArray, start: Int): DecodedPacket {
        var pos = 0
        val raw = fields.map { f ->
            var v = 0
            repeat(f.bits) { v = (v shl 1) or bits[pos++] }
            v
        }
        val payload = bits.copyOf(payloadBits)
        var received = 0
        for (b in payloadBits until payloadBits + 8) received = (received shl 1) or bits[b]
        return DecodedPacket(raw, raw.mapIndexed { i, v -> fields[i].fromRaw(v) }, received, check(payload), bits, start)
    }
}

object Bits {
    fun toBytes(bits: IntArray): IntArray = IntArray((bits.size + 7) / 8) { i ->
        var v = 0
        for (b in 0 until 8) v = (v shl 1) or bits.getOrElse(i * 8 + b) { 0 }
        v
    }

    fun fromInt(value: Int, count: Int): IntArray = IntArray(count) { (value shr (count - 1 - it)) and 1 }
}

object Crc {
    fun crc8(bytes: IntArray, polynomial: Int, initial: Int): Int {
        var crc = initial
        for (b in bytes) {
            crc = crc xor (b and 0xFF)
            repeat(8) { crc = if (crc and 0x80 != 0) ((crc shl 1) xor polynomial) and 0xFF else (crc shl 1) and 0xFF }
        }
        return crc
    }
}
