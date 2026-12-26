package app.radiolab.core.gatt

import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.KnownUuids
import java.util.Locale
import java.util.Random
import kotlin.math.PI
import kotlin.math.roundToLong
import kotlin.math.sin

/** How a numeric value becomes bytes. */
enum class ValueCodec(val label: String, val size: Int, val scale: Double, val signed: Boolean) {
    UINT8("uint8", 1, 1.0, false),
    PERCENT("uint8 (%)", 1, 1.0, false),
    BOOL("uint8 (0/1)", 1, 1.0, false),
    SINT16_CENTI("sint16 × 0,01", 2, 0.01, true),
    UINT16_CENTI("uint16 × 0,01", 2, 0.01, false),
    UINT16("uint16", 2, 1.0, false),
    UINT32_DECI("uint32 × 0,1", 4, 0.1, false),
    RGB("3 × uint8 (R, G, B)", 3, 1.0, false),
    TEXT("testo UTF-8", -1, 1.0, false);

    val numeric: Boolean get() = this != RGB && this != TEXT

    private val range: LongRange
        get() = if (signed) -(1L shl (8 * size - 1))..((1L shl (8 * size - 1)) - 1) else 0L..((1L shl (8 * size)) - 1)

    fun encode(value: Double): ByteArray {
        check(numeric)
        var raw = (value / scale).roundToLong().coerceIn(range)
        if (this == PERCENT) raw = raw.coerceAtMost(100)
        if (this == BOOL) raw = if (raw != 0L) 1 else 0
        // GATT profiles always put the least significant byte first.
        return ByteArray(size) { (raw shr (8 * it)).toByte() }
    }

    fun decode(data: ByteArray): Double? {
        if (!numeric || data.size != size) return null
        return (if (signed) Bytes.signedLe(data, 0, size) else Bytes.unsignedLe(data, 0, size)) * scale
    }

    fun describe(data: ByteArray, unit: String): String = when {
        this == TEXT -> String(data, Charsets.UTF_8)
        this == RGB && data.size == 3 -> "#" + Bytes.hex(data, "")
        this == BOOL && data.size == 1 -> if (data[0].toInt() != 0) "acceso" else "spento"
        else -> decode(data)?.let {
            val decimals = if (scale == 0.01) 2 else if (scale == 0.1) 1 else 0
            String.format(Locale.ITALY, "%.${decimals}f", it) + if (unit.isEmpty()) "" else " $unit"
        } ?: Bytes.hex(data)
    }
}

data class CharacteristicSpec(
    val key: String,
    val name: String,
    val uuid: String,
    val codec: ValueCodec,
    val unit: String = "",
    val read: Boolean = true,
    val write: Boolean = false,
    val notify: Boolean = false,
    val min: Double = 0.0,
    val max: Double = 100.0,
    val initial: Double = 0.0,
    val initialText: String = "",
    val simulated: Boolean = false,
    val explanation: String = "",
) {
    fun initialBytes(): ByteArray = when (codec) {
        ValueCodec.TEXT -> initialText.toByteArray(Charsets.UTF_8)
        ValueCodec.RGB -> Bytes.parseHex(initialText) ?: byteArrayOf(0, 0, 0)
        else -> codec.encode(initial)
    }
}

data class ServiceSpec(val name: String, val uuid: String, val characteristics: List<CharacteristicSpec>)

data class DeviceSpec(val key: String, val title: String, val description: String, val services: List<ServiceSpec>) {
    val characteristics: List<CharacteristicSpec> get() = services.flatMap { it.characteristics }
    val simulatedCharacteristics: List<CharacteristicSpec> get() = characteristics.filter { it.simulated }

    /** Errors that would prevent the service from being published. */
    fun validate(): List<String> {
        val problems = ArrayList<String>()
        for (s in services) {
            if (!Uuids.isValid(s.uuid)) problems += "UUID del servizio \"${s.name}\" non valido."
            for (c in s.characteristics) {
                if (!Uuids.isValid(c.uuid)) problems += "UUID della caratteristica \"${c.name}\" non valido."
                if (!c.read && !c.write && !c.notify) problems += "La caratteristica \"${c.name}\" non ha alcuna proprietà."
            }
            if (s.characteristics.map { Uuids.normalize(it.uuid) }.distinct().size != s.characteristics.size) {
                problems += "Nel servizio \"${s.name}\" due caratteristiche hanno lo stesso UUID."
            }
        }
        return problems
    }
}

object Uuids {
    private val FULL = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private val SHORT = Regex("(0x)?[0-9a-fA-F]{4}")

    fun isValid(text: String): Boolean = FULL.matches(text.trim()) || SHORT.matches(text.trim())

    /** Expands the short form (for example 2A19) to the full one. */
    fun normalize(text: String): String {
        val t = text.trim()
        return if (SHORT.matches(t)) KnownUuids.full(t.removePrefix("0x").toInt(16)) else t.lowercase()
    }

    /** RadioLab's family of random UUIDs: only the first group changes. */
    fun radioLab(n: Int): String = "%08x-5261-4469-6f4c-61622d656475".format(0x52L shl 24 or n.toLong())
}

object VirtualDevices {
    private val temperature = CharacteristicSpec(
        "temperature", "Temperatura", KnownUuids.full(0x2A6E), ValueCodec.SINT16_CENTI, "°C", notify = true,
        min = -10.0, max = 45.0, initial = 21.5, simulated = true,
        explanation = "Caratteristica standard 0x2A6E: intero con segno a 16 bit, 0,01 °C per unità, byte meno significativo per primo.",
    )
    private val humidity = CharacteristicSpec(
        "humidity", "Umidità", KnownUuids.full(0x2A6F), ValueCodec.UINT16_CENTI, "%", notify = true,
        min = 0.0, max = 100.0, initial = 45.0, simulated = true,
        explanation = "Caratteristica standard 0x2A6F: intero senza segno a 16 bit, 0,01 % per unità.",
    )
    private val pressure = CharacteristicSpec(
        "pressure", "Pressione", KnownUuids.full(0x2A6D), ValueCodec.UINT32_DECI, "Pa", notify = true,
        min = 95_000.0, max = 105_000.0, initial = 101_325.0, simulated = true,
        explanation = "Caratteristica standard 0x2A6D: intero senza segno a 32 bit, 0,1 Pa per unità.",
    )
    private val battery = CharacteristicSpec(
        "battery", "Livello batteria", KnownUuids.full(0x2A19), ValueCodec.PERCENT, "%", notify = true,
        min = 0.0, max = 100.0, initial = 85.0, simulated = true,
        explanation = "Caratteristica standard 0x2A19: un byte da 0 a 100.",
    )

    private fun environmental(vararg c: CharacteristicSpec) = ServiceSpec("Environmental Sensing", KnownUuids.full(0x181A), c.toList())
    private val batteryService = ServiceSpec("Battery", KnownUuids.full(0x180F), listOf(battery))

    val THERMOMETER = DeviceSpec("thermometer", "Sensore di temperatura", "Servizio standard Environmental Sensing con la sola temperatura.", listOf(environmental(temperature)))
    val HYGROMETER = DeviceSpec("hygrometer", "Sensore di umidità", "Servizio standard Environmental Sensing con la sola umidità.", listOf(environmental(humidity)))
    val BATTERY = DeviceSpec("battery", "Monitor batteria", "Servizio standard Battery: il più semplice possibile, un solo byte.", listOf(batteryService))
    val LIGHT = DeviceSpec(
        "light", "Lampada", "Servizio personalizzato: accensione e luminosità si comandano scrivendo.",
        listOf(ServiceSpec("Lampada RadioLab", Uuids.radioLab(0x100), listOf(
            CharacteristicSpec("power", "Accensione", Uuids.radioLab(0x101), ValueCodec.BOOL, write = true, notify = true, max = 1.0, explanation = "Scrivi 01 per accendere, 00 per spegnere."),
            CharacteristicSpec("brightness", "Luminosità", Uuids.radioLab(0x102), ValueCodec.PERCENT, "%", write = true, notify = true, initial = 60.0, explanation = "Un byte da 0 a 100 (0x64)."),
        ))),
    )
    val RGB = DeviceSpec(
        "rgb", "LED RGB", "Un colore in tre byte: rosso, verde, blu.",
        listOf(ServiceSpec("LED RGB RadioLab", Uuids.radioLab(0x200), listOf(
            CharacteristicSpec("power", "Accensione", Uuids.radioLab(0x201), ValueCodec.BOOL, write = true, notify = true, max = 1.0, initial = 1.0, explanation = "Scrivi 01 per accendere, 00 per spegnere."),
            CharacteristicSpec("color", "Colore", Uuids.radioLab(0x202), ValueCodec.RGB, write = true, notify = true, initialText = "FFB000", explanation = "Tre byte: rosso, verde, blu. FF B0 00 è ambra."),
        ))),
    )
    val SWITCH = DeviceSpec(
        "switch", "Interruttore", "Un solo stato, acceso o spento, con notifica a ogni cambio.",
        listOf(ServiceSpec("Interruttore RadioLab", Uuids.radioLab(0x300), listOf(
            CharacteristicSpec("power", "Stato", Uuids.radioLab(0x301), ValueCodec.BOOL, write = true, notify = true, max = 1.0, explanation = "Scrivi 01 o 00. A ogni cambio parte una notifica."),
        ))),
    )
    val STATION = DeviceSpec(
        "station", "Stazione ambientale", "Temperatura, umidità, pressione e batteria: due servizi insieme.",
        listOf(environmental(temperature, humidity, pressure), batteryService),
    )
    val CUSTOM = DeviceSpec(
        "custom", "Periferica didattica", "Da configurare: UUID, proprietà e valori a scelta.",
        listOf(ServiceSpec("Servizio didattico", Uuids.radioLab(0x400), listOf(
            CharacteristicSpec("message", "Messaggio", Uuids.radioLab(0x401), ValueCodec.TEXT, write = true, notify = true, initialText = "Ciao BLE", explanation = "Testo libero in UTF-8."),
            CharacteristicSpec("value", "Valore", Uuids.radioLab(0x402), ValueCodec.SINT16_CENTI, write = true, notify = true, min = -100.0, max = 100.0, initial = 0.0, simulated = true, explanation = "Numero con segno a 16 bit, 0,01 per unità."),
        ))),
    )

    val ALL = listOf(THERMOMETER, HYGROMETER, BATTERY, LIGHT, RGB, SWITCH, STATION, CUSTOM)
}

enum class SeriesKind(val label: String) {
    CONSTANT("Costante"), SINE("Sinusoide"), RANDOM_WALK("Cammino casuale"), NOISE("Rumore gaussiano"), RAMP("Rampa")
}

/** Reproducible generator of a time series bounded to [min]..[max]. */
class SeriesGenerator(
    val kind: SeriesKind, val center: Double, val amplitude: Double, val periodSteps: Int,
    val min: Double, val max: Double, seed: Long,
) {
    private val random = Random(seed)
    private var step = 0
    private var state = center

    fun next(): Double {
        val period = periodSteps.coerceAtLeast(2)
        val v = when (kind) {
            SeriesKind.CONSTANT -> center
            SeriesKind.SINE -> center + amplitude * sin(2 * PI * step / period)
            SeriesKind.NOISE -> center + amplitude / 3 * random.nextGaussian()
            SeriesKind.RAMP -> center - amplitude + 2 * amplitude * (step % period) / (period - 1)
            SeriesKind.RANDOM_WALK -> {
                // Elastic pull towards the centre: the walk stays stationary.
                state += 0.05 * (center - state) + amplitude / 8 * random.nextGaussian()
                state
            }
        }
        step++
        return v.coerceIn(min, max)
    }
}
