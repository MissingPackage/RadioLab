package app.radiolab.core.subghz

import app.radiolab.core.tr
import kotlin.math.abs

/** Pulse: duration in microseconds and receiver level (true = carrier present). */
data class Pulse(val high: Boolean, val micros: Double)

class SubFile(
    val fileType: String,
    val frequency: Long?,
    val preset: String?,
    val protocol: String?,
    val headers: List<Pair<String, String>>,
    /** One group per RAW_Data line, joined if the sequence goes on. */
    val pulses: List<Pulse>,
    val warnings: List<String>,
) {
    val isRaw: Boolean get() = pulses.isNotEmpty()
    val totalMicros: Double get() = pulses.sumOf { it.micros }

    /** True if the file contains GPS coordinates (some firmwares save them): remove them before sharing. */
    val hasLocation: Boolean
        get() = headers.any { (k, v) -> k.lowercase() in setOf("lat", "lon", "latitute", "latitude", "longitude") && (v.toDoubleOrNull() ?: 0.0) != 0.0 }

    val presetDescription: String
        get() = when (preset) {
            "FuriHalSubGhzPresetOok270Async" -> tr("OOK/AM, banda del filtro 270 kHz", "OOK/AM, 270 kHz filter bandwidth")
            "FuriHalSubGhzPresetOok650Async" -> tr("OOK/AM, banda del filtro 650 kHz", "OOK/AM, 650 kHz filter bandwidth")
            "FuriHalSubGhzPreset2FSKDev238Async" -> tr("2-FSK, deviazione 2,38 kHz", "2-FSK, 2.38 kHz deviation")
            "FuriHalSubGhzPreset2FSKDev476Async" -> tr("2-FSK, deviazione 47,6 kHz", "2-FSK, 47.6 kHz deviation")
            "FuriHalSubGhzPresetCustom" -> tr("Impostazioni personalizzate del CC1101", "Custom CC1101 settings")
            null -> tr("non indicato", "not stated")
            else -> preset
        }
}

class SubFormatException(message: String) : Exception(message)

/** Reader for Flipper Zero .sub files (read-only: RadioLab never writes them). */
object SubParser {
    private const val MAX_PULSES = 400_000

    fun parse(text: String): SubFile {
        val lines = text.removePrefix("\uFEFF").lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        val headers = ArrayList<Pair<String, String>>()
        val raw = ArrayList<Pulse>()
        val warnings = ArrayList<String>()
        var invalid = 0
        var truncated = false
        for (line in lines) {
            val colon = line.indexOf(':')
            if (colon <= 0) {
                invalid++
                continue
            }
            val key = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()
            if (!key.equals("RAW_Data", ignoreCase = true)) {
                headers += key to value
                continue
            }
            for (token in value.split(' ', '\t', ',')) {
                if (token.isEmpty()) continue
                val v = token.toLongOrNull()
                if (v == null || v == 0L) {
                    invalid++
                    continue
                }
                if (raw.size >= MAX_PULSES) {
                    truncated = true
                    break
                }
                append(raw, Pulse(v > 0, abs(v).toDouble()))
            }
        }
        val map = headers.associate { it.first.lowercase() to it.second }
        val type = map["filetype"] ?: throw SubFormatException(tr("Manca la riga Filetype: non sembra un file .sub di Flipper Zero.", "The Filetype line is missing: this does not look like a Flipper Zero .sub file."))
        if (!type.contains("SubGhz", ignoreCase = true)) {
            throw SubFormatException(tr("Il file dichiara \"$type\": non è una registrazione Sub-GHz.", "The file declares \"$type\": it is not a Sub-GHz recording."))
        }
        if (invalid > 0) warnings += tr("$invalid elementi non validi ignorati.", "$invalid invalid items ignored.")
        if (truncated) warnings += tr("File molto lungo: analizzati i primi $MAX_PULSES impulsi.", "Very long file: the first $MAX_PULSES pulses were analysed.")
        if (raw.isEmpty()) {
            warnings += tr("Il file non contiene RAW_Data: Flipper ha salvato solo il codice già decodificato. ", "The file does not contain RAW_Data: the Flipper saved only the already decoded code. ") +
                tr("Per vedere gli impulsi serve una registrazione fatta con Read RAW.", "To see the pulses you need a recording made with Read RAW.")
        }
        return SubFile(type, map["frequency"]?.toLongOrNull(), map["preset"], map["protocol"], headers, raw, warnings)
    }

    /** Adds a pulse, merging it with the previous one if the level does not change. */
    internal fun append(list: MutableList<Pulse>, p: Pulse) {
        val last = list.lastOrNull()
        if (last != null && last.high == p.high) list[list.size - 1] = Pulse(p.high, last.micros + p.micros)
        else list += p
    }
}
