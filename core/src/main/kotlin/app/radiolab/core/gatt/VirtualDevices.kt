package app.radiolab.core.gatt

import app.radiolab.core.I18n
import app.radiolab.core.Tr
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.KnownUuids
import app.radiolab.core.tr
import java.util.Random
import kotlin.math.PI
import kotlin.math.roundToLong
import kotlin.math.sin

/** How a numeric value becomes bytes. */
enum class ValueCodec(label: Tr, val size: Int, val scale: Double, val signed: Boolean) {
    UINT8(Tr("uint8"), 1, 1.0, false),
    PERCENT(Tr("uint8 (%)"), 1, 1.0, false),
    BOOL(Tr("uint8 (0/1)"), 1, 1.0, false),
    SINT16_CENTI(Tr("sint16 × 0,01", "sint16 × 0.01"), 2, 0.01, true),
    UINT16_CENTI(Tr("uint16 × 0,01", "uint16 × 0.01"), 2, 0.01, false),
    UINT16(Tr("uint16"), 2, 1.0, false),
    UINT32_DECI(Tr("uint32 × 0,1", "uint32 × 0.1"), 4, 0.1, false),
    RGB(Tr("3 × uint8 (R, G, B)"), 3, 1.0, false),
    TEXT(Tr("testo UTF-8", "UTF-8 text"), -1, 1.0, false);

    val label: String by label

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
        this == BOOL && data.size == 1 -> if (data[0].toInt() != 0) tr("acceso", "on") else tr("spento", "off")
        else -> decode(data)?.let {
            val decimals = if (scale == 0.01) 2 else if (scale == 0.1) 1 else 0
            String.format(I18n.locale, "%.${decimals}f", it) + if (unit.isEmpty()) "" else " $unit"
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
            if (!Uuids.isValid(s.uuid)) problems += tr("UUID del servizio \"${s.name}\" non valido.", "Invalid UUID for service \"${s.name}\".")
            for (c in s.characteristics) {
                if (!Uuids.isValid(c.uuid)) problems += tr("UUID della caratteristica \"${c.name}\" non valido.", "Invalid UUID for characteristic \"${c.name}\".")
                if (!c.read && !c.write && !c.notify) problems += tr("La caratteristica \"${c.name}\" non ha alcuna proprietà.", "Characteristic \"${c.name}\" has no properties.")
            }
            if (s.characteristics.map { Uuids.normalize(it.uuid) }.distinct().size != s.characteristics.size) {
                problems += tr("Nel servizio \"${s.name}\" due caratteristiche hanno lo stesso UUID.", "Two characteristics of service \"${s.name}\" have the same UUID.")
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

/** Built on demand, because names and explanations follow the language. */
object VirtualDevices {
    private val temperature get() = CharacteristicSpec(
        "temperature", tr("Temperatura", "Temperature"), KnownUuids.full(0x2A6E), ValueCodec.SINT16_CENTI, "°C", notify = true,
        min = -10.0, max = 45.0, initial = 21.5, simulated = true,
        explanation = tr("Caratteristica standard 0x2A6E: intero con segno a 16 bit, 0,01 °C per unità, byte meno significativo per primo.", "Standard characteristic 0x2A6E: signed 16-bit integer, 0.01 °C per unit, least significant byte first."),
    )
    private val humidity get() = CharacteristicSpec(
        "humidity", tr("Umidità", "Humidity"), KnownUuids.full(0x2A6F), ValueCodec.UINT16_CENTI, "%", notify = true,
        min = 0.0, max = 100.0, initial = 45.0, simulated = true,
        explanation = tr("Caratteristica standard 0x2A6F: intero senza segno a 16 bit, 0,01 % per unità.", "Standard characteristic 0x2A6F: unsigned 16-bit integer, 0.01% per unit."),
    )
    private val pressure get() = CharacteristicSpec(
        "pressure", tr("Pressione", "Pressure"), KnownUuids.full(0x2A6D), ValueCodec.UINT32_DECI, "Pa", notify = true,
        min = 95_000.0, max = 105_000.0, initial = 101_325.0, simulated = true,
        explanation = tr("Caratteristica standard 0x2A6D: intero senza segno a 32 bit, 0,1 Pa per unità.", "Standard characteristic 0x2A6D: unsigned 32-bit integer, 0.1 Pa per unit."),
    )
    private val battery get() = CharacteristicSpec(
        "battery", tr("Livello batteria", "Battery level"), KnownUuids.full(0x2A19), ValueCodec.PERCENT, "%", notify = true,
        min = 0.0, max = 100.0, initial = 85.0, simulated = true,
        explanation = tr("Caratteristica standard 0x2A19: un byte da 0 a 100.", "Standard characteristic 0x2A19: one byte from 0 to 100."),
    )

    private fun environmental(vararg c: CharacteristicSpec) = ServiceSpec("Environmental Sensing", KnownUuids.full(0x181A), c.toList())
    private val batteryService get() = ServiceSpec("Battery", KnownUuids.full(0x180F), listOf(battery))

    val THERMOMETER get() = DeviceSpec("thermometer", tr("Sensore di temperatura", "Temperature sensor"), tr("Servizio standard Environmental Sensing con la sola temperatura.", "Standard Environmental Sensing service with temperature only."), listOf(environmental(temperature)))
    val HYGROMETER get() = DeviceSpec("hygrometer", tr("Sensore di umidità", "Humidity sensor"), tr("Servizio standard Environmental Sensing con la sola umidità.", "Standard Environmental Sensing service with humidity only."), listOf(environmental(humidity)))
    val BATTERY get() = DeviceSpec("battery", tr("Monitor batteria", "Battery monitor"), tr("Servizio standard Battery: il più semplice possibile, un solo byte.", "Standard Battery service: as simple as possible, a single byte."), listOf(batteryService))
    val LIGHT get() = DeviceSpec(
        "light", tr("Lampada", "Lamp"), tr("Servizio personalizzato: accensione e luminosità si comandano scrivendo.", "Custom service: power and brightness are controlled by writing."),
        listOf(ServiceSpec(tr("Lampada RadioLab", "RadioLab lamp"), Uuids.radioLab(0x100), listOf(
            CharacteristicSpec("power", tr("Accensione", "Power"), Uuids.radioLab(0x101), ValueCodec.BOOL, write = true, notify = true, max = 1.0, explanation = tr("Scrivi 01 per accendere, 00 per spegnere.", "Write 01 to turn on, 00 to turn off.")),
            CharacteristicSpec("brightness", tr("Luminosità", "Brightness"), Uuids.radioLab(0x102), ValueCodec.PERCENT, "%", write = true, notify = true, initial = 60.0, explanation = tr("Un byte da 0 a 100 (0x64).", "One byte from 0 to 100 (0x64).")),
        ))),
    )
    val RGB get() = DeviceSpec(
        "rgb", tr("LED RGB", "RGB LED"), tr("Un colore in tre byte: rosso, verde, blu.", "One colour in three bytes: red, green, blue."),
        listOf(ServiceSpec(tr("LED RGB RadioLab", "RadioLab RGB LED"), Uuids.radioLab(0x200), listOf(
            CharacteristicSpec("power", tr("Accensione", "Power"), Uuids.radioLab(0x201), ValueCodec.BOOL, write = true, notify = true, max = 1.0, initial = 1.0, explanation = tr("Scrivi 01 per accendere, 00 per spegnere.", "Write 01 to turn on, 00 to turn off.")),
            CharacteristicSpec("color", tr("Colore", "Colour"), Uuids.radioLab(0x202), ValueCodec.RGB, write = true, notify = true, initialText = "FFB000", explanation = tr("Tre byte: rosso, verde, blu. FF B0 00 è ambra.", "Three bytes: red, green, blue. FF B0 00 is amber.")),
        ))),
    )
    val SWITCH get() = DeviceSpec(
        "switch", tr("Interruttore", "Switch"), tr("Un solo stato, acceso o spento, con notifica a ogni cambio.", "A single state, on or off, with a notification at every change."),
        listOf(ServiceSpec(tr("Interruttore RadioLab", "RadioLab switch"), Uuids.radioLab(0x300), listOf(
            CharacteristicSpec("power", tr("Stato", "State"), Uuids.radioLab(0x301), ValueCodec.BOOL, write = true, notify = true, max = 1.0, explanation = tr("Scrivi 01 o 00. A ogni cambio parte una notifica.", "Write 01 or 00. A notification is sent at every change.")),
        ))),
    )
    val STATION get() = DeviceSpec(
        "station", tr("Stazione ambientale", "Environmental station"), tr("Temperatura, umidità, pressione e batteria: due servizi insieme.", "Temperature, humidity, pressure and battery: two services together."),
        listOf(environmental(temperature, humidity, pressure), batteryService),
    )
    val CUSTOM get() = DeviceSpec(
        "custom", tr("Periferica didattica", "Teaching peripheral"), tr("Da configurare: UUID, proprietà e valori a scelta.", "To be configured: UUIDs, properties and values of your choice."),
        listOf(ServiceSpec(tr("Servizio didattico", "Teaching service"), Uuids.radioLab(0x400), listOf(
            CharacteristicSpec("message", tr("Messaggio", "Message"), Uuids.radioLab(0x401), ValueCodec.TEXT, write = true, notify = true, initialText = tr("Ciao BLE", "Hello BLE"), explanation = tr("Testo libero in UTF-8.", "Free text in UTF-8.")),
            CharacteristicSpec("value", tr("Valore", "Value"), Uuids.radioLab(0x402), ValueCodec.SINT16_CENTI, write = true, notify = true, min = -100.0, max = 100.0, initial = 0.0, simulated = true, explanation = tr("Numero con segno a 16 bit, 0,01 per unità.", "Signed 16-bit number, 0.01 per unit.")),
        ))),
    )

    val ALL get() = listOf(THERMOMETER, HYGROMETER, BATTERY, LIGHT, RGB, SWITCH, STATION, CUSTOM)
}

enum class SeriesKind(label: Tr) {
    CONSTANT(Tr("Costante", "Constant")), SINE(Tr("Sinusoide", "Sinusoid")), RANDOM_WALK(Tr("Cammino casuale", "Random walk")), NOISE(Tr("Rumore gaussiano", "Gaussian noise")), RAMP(Tr("Rampa", "Ramp"));

    val label: String by label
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
