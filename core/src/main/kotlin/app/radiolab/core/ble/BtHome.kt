package app.radiolab.core.ble

import app.radiolab.core.PerLanguage
import app.radiolab.core.tr

/** Table and reader of BTHome objects (bthome.io/format). */
object BtHome {
    enum class Kind { UNSIGNED, SIGNED, BINARY, EVENT, TIMESTAMP, TEXT, RAW, DEVICE_TYPE, FIRMWARE }

    class ObjectType(val id: Int, val name: String, val size: Int, val kind: Kind, val factor: Double, val unit: String) {
        val decimals: Int get() = when {
            factor >= 1 -> 0
            factor >= 0.1 -> if (factor == 0.35) 2 else 1
            factor >= 0.01 -> 2
            factor >= 0.001 -> 3
            else -> 6
        }
    }

    private fun u(id: Int, name: String, size: Int, factor: Double, unit: String) = ObjectType(id, name, size, Kind.UNSIGNED, factor, unit)
    private fun s(id: Int, name: String, size: Int, factor: Double, unit: String) = ObjectType(id, name, size, Kind.SIGNED, factor, unit)
    private fun b(id: Int, name: String) = ObjectType(id, name, 1, Kind.BINARY, 1.0, "")

    private val byLanguage = PerLanguage {
        listOf(
            u(0x00, tr("ID pacchetto", "Packet ID"), 1, 1.0, ""), u(0x01, tr("Batteria", "Battery"), 1, 1.0, "%"),
            s(0x02, tr("Temperatura", "Temperature"), 2, 0.01, "°C"), u(0x03, tr("Umidità", "Humidity"), 2, 0.01, "%"),
            u(0x04, tr("Pressione", "Pressure"), 3, 0.01, "hPa"), u(0x05, tr("Illuminamento", "Illuminance"), 3, 0.01, "lx"),
            u(0x06, tr("Massa", "Mass"), 2, 0.01, "kg"), u(0x07, tr("Massa", "Mass"), 2, 0.01, "lb"),
            s(0x08, tr("Punto di rugiada", "Dew point"), 2, 0.01, "°C"), u(0x09, tr("Conteggio", "Count"), 1, 1.0, ""),
            u(0x0A, tr("Energia", "Energy"), 3, 0.001, "kWh"), u(0x0B, tr("Potenza", "Power"), 3, 0.01, "W"),
            u(0x0C, tr("Tensione", "Voltage"), 2, 0.001, "V"), u(0x0D, "PM2.5", 2, 1.0, "µg/m³"), u(0x0E, "PM10", 2, 1.0, "µg/m³"),
            b(0x0F, tr("Stato generico", "Generic state")), b(0x10, tr("Alimentazione", "Mains power")), b(0x11, tr("Apertura", "Opening")),
            u(0x12, "CO₂", 2, 1.0, "ppm"), u(0x13, "TVOC", 2, 1.0, "µg/m³"), u(0x14, tr("Umidità del materiale", "Moisture"), 2, 0.01, "%"),
            b(0x15, tr("Batteria scarica", "Battery low")), b(0x16, tr("In carica", "Charging")), b(0x17, tr("Monossido di carbonio", "Carbon monoxide")), b(0x18, tr("Freddo", "Cold")),
            b(0x19, tr("Connesso", "Connected")), b(0x1A, tr("Porta", "Door")), b(0x1B, tr("Porta del garage", "Garage door")), b(0x1C, "Gas"), b(0x1D, tr("Caldo", "Heat")),
            b(0x1E, tr("Luce", "Light")), b(0x1F, tr("Serratura", "Lock")), b(0x20, tr("Bagnato", "Wet")), b(0x21, tr("Movimento", "Motion")), b(0x22, tr("In moto", "Moving")),
            b(0x23, tr("Occupato", "Occupied")), b(0x24, tr("Presa collegata", "Plugged in")), b(0x25, tr("Presenza", "Presence")), b(0x26, tr("Problema", "Problem")), b(0x27, tr("In funzione", "Running")),
            b(0x28, tr("Sicurezza", "Safety")), b(0x29, tr("Fumo", "Smoke")), b(0x2A, tr("Suono", "Sound")), b(0x2B, tr("Manomissione", "Tampering")), b(0x2C, tr("Vibrazione", "Vibration")), b(0x2D, tr("Finestra", "Window")),
            u(0x2E, tr("Umidità", "Humidity"), 1, 1.0, "%"), u(0x2F, tr("Umidità del materiale", "Moisture"), 1, 1.0, "%"),
            ObjectType(0x3A, tr("Pulsante", "Button"), 1, Kind.EVENT, 1.0, ""), ObjectType(0x3C, tr("Manopola", "Dimmer"), 2, Kind.EVENT, 1.0, ""),
            u(0x3D, tr("Conteggio", "Count"), 2, 1.0, ""), u(0x3E, tr("Conteggio", "Count"), 4, 1.0, ""), s(0x3F, tr("Rotazione", "Rotation"), 2, 0.1, "°"),
            u(0x40, tr("Distanza", "Distance"), 2, 1.0, "mm"), u(0x41, tr("Distanza", "Distance"), 2, 0.1, "m"), u(0x42, tr("Durata", "Duration"), 3, 0.001, "s"),
            u(0x43, tr("Corrente", "Current"), 2, 0.001, "A"), u(0x44, tr("Velocità", "Speed"), 2, 0.01, "m/s"), s(0x45, tr("Temperatura", "Temperature"), 2, 0.1, "°C"),
            u(0x46, tr("Indice UV", "UV index"), 1, 0.1, ""), u(0x47, "Volume", 2, 0.1, "L"), u(0x48, "Volume", 2, 1.0, "mL"),
            u(0x49, tr("Portata", "Flow rate"), 2, 0.001, "m³/h"), u(0x4A, tr("Tensione", "Voltage"), 2, 0.1, "V"), u(0x4B, "Gas", 3, 0.001, "m³"),
            u(0x4C, "Gas", 4, 0.001, "m³"), u(0x4D, tr("Energia", "Energy"), 4, 0.001, "kWh"), u(0x4E, "Volume", 4, 0.001, "L"),
            u(0x4F, tr("Acqua", "Water"), 4, 0.001, "L"), ObjectType(0x50, tr("Data e ora", "Date and time"), 4, Kind.TIMESTAMP, 1.0, "s"),
            u(0x51, tr("Accelerazione", "Acceleration"), 2, 0.001, "m/s²"), u(0x52, tr("Velocità angolare", "Angular velocity"), 2, 0.001, "°/s"),
            ObjectType(0x53, tr("Testo", "Text"), -1, Kind.TEXT, 1.0, ""), ObjectType(0x54, tr("Dati grezzi", "Raw data"), -1, Kind.RAW, 1.0, ""),
            u(0x55, tr("Volume immagazzinato", "Stored volume"), 4, 0.001, "L"), u(0x56, tr("Conducibilità", "Conductivity"), 2, 1.0, "µS/cm"),
            s(0x57, tr("Temperatura", "Temperature"), 1, 1.0, "°C"), s(0x58, tr("Temperatura", "Temperature"), 1, 0.35, "°C"),
            s(0x59, tr("Conteggio", "Count"), 1, 1.0, ""), s(0x5A, tr("Conteggio", "Count"), 2, 1.0, ""), s(0x5B, tr("Conteggio", "Count"), 4, 1.0, ""),
            s(0x5C, tr("Potenza", "Power"), 4, 0.01, "W"), s(0x5D, tr("Corrente", "Current"), 2, 0.001, "A"), u(0x5E, tr("Direzione", "Direction"), 2, 0.01, "°"),
            u(0x5F, tr("Precipitazioni", "Precipitation"), 2, 0.1, "mm"), u(0x60, tr("Canale", "Channel"), 1, 1.0, ""), u(0x61, tr("Giri", "Revolutions"), 2, 1.0, "rpm"),
            s(0x62, tr("Velocità", "Speed"), 4, 0.000001, "m/s"), s(0x63, tr("Accelerazione", "Acceleration"), 4, 0.000001, "m/s²"),
            u(0x64, tr("Livello di luce", "Light level"), 1, 1.0, ""), u(0x65, tr("Revisione impostazioni", "Settings revision"), 1, 1.0, ""),
            u(0x66, tr("Frequenza", "Frequency"), 2, 0.01, "Hz"), u(0x67, tr("Avanzamento", "Progress"), 1, 1.0, "%"),
            ObjectType(0xF0, tr("Tipo di dispositivo", "Device type"), 2, Kind.DEVICE_TYPE, 1.0, ""),
            ObjectType(0xF1, tr("Versione firmware", "Firmware version"), 4, Kind.FIRMWARE, 1.0, ""), ObjectType(0xF2, tr("Versione firmware", "Firmware version"), 3, Kind.FIRMWARE, 1.0, ""),
        ).associateBy { it.id }
    }

    val TYPES: Map<Int, ObjectType> by byLanguage

    /**
     * Reads V2 objects (identifier + value) starting at [from]. Returns the identifiers read, in order.
     * As the specification requires, it stops at the first unknown identifier: without its
     * length there is no way to know where the next one starts.
     */
    internal fun readObjects(
        d: ByteArray, from: Int, base: Int,
        fields: MutableList<ByteField>, out: MutableList<Measurement>, notes: MutableList<String>,
    ): List<Int> {
        val ids = ArrayList<Int>()
        val seen = HashMap<String, Int>()
        var i = from
        while (i < d.size) {
            val id = Bytes.u8(d, i)
            val type = TYPES[id]
            if (type == null) {
                notes += tr("Oggetto 0x%02X sconosciuto: la lettura si ferma qui.", "Unknown object 0x%02X: reading stops here.").format(id)
                break
            }
            fields += ByteField(base + i, 1, tr("Oggetto", "Object"), "0x%02X %s".format(id, type.name), tr("Identificativo BTHome: fissa significato, lunghezza e scala del valore che segue.", "BTHome identifier: it fixes the meaning, length and scale of the value that follows."))
            i++
            var size = type.size
            if (size < 0) {
                if (i >= d.size) { notes += tr("Manca la lunghezza dell'oggetto ${type.name}.", "The length of object ${type.name} is missing."); break }
                size = Bytes.u8(d, i)
                fields += ByteField(base + i, 1, tr("Lunghezza", "Length"), tr("$size byte", "$size bytes"), tr("Lunghezza variabile del contenuto.", "Variable length of the content."))
                i++
            }
            if (i + size > d.size) {
                notes += tr("Pacchetto troncato: l'oggetto ${type.name} richiede $size byte.", "Truncated packet: object ${type.name} requires $size bytes.")
                break
            }
            val nth = (seen[type.name] ?: 0) + 1
            seen[type.name] = nth
            read(type, d, i, size, base + i, if (nth == 1) type.name else "${type.name} $nth", fields, out)
            ids += id
            i += size
        }
        return ids
    }

    private fun read(
        type: ObjectType, d: ByteArray, i: Int, size: Int, offset: Int, name: String,
        fields: MutableList<ByteField>, out: MutableList<Measurement>,
    ) {
        when (type.kind) {
            Kind.UNSIGNED, Kind.SIGNED -> {
                val raw = if (type.kind == Kind.SIGNED) Bytes.signedLe(d, i, size) else Bytes.unsignedLe(d, i, size)
                val m = Measurement(name, raw * type.factor, type.unit, if (type.id == 0) Origin.DECLARED else Origin.MEASURED, type.decimals)
                out += m
                val order = if (size > 1) tr(", byte meno significativo per primo", ", least significant byte first") else ""
                val signed = if (type.kind == Kind.SIGNED) tr("con segno", "signed") else tr("senza segno", "unsigned")
                fields += ByteField(offset, size, name, m.formatted, tr("Intero $signed$order: $raw × ${type.factor}.", "$signed integer$order: $raw × ${type.factor}."), m.origin)
            }
            Kind.BINARY -> {
                val on = d[i].toInt() != 0
                out += Measurement(name, if (on) 1.0 else 0.0, "", Origin.MEASURED, 0)
                fields += ByteField(offset, 1, name, if (on) tr("sì", "yes") else "no", tr("Stato binario: 0 = no, 1 = sì.", "Binary state: 0 = no, 1 = yes."), Origin.MEASURED)
            }
            Kind.EVENT -> fields += ByteField(offset, size, name, Bytes.hex(d.copyOfRange(i, i + size)), if (type.id == 0x3A) buttonEvent(Bytes.u8(d, i)) else tr("Verso e numero di scatti.", "Direction and number of steps."), Origin.MEASURED)
            Kind.TIMESTAMP -> fields += ByteField(offset, 4, name, "${Bytes.u32le(d, i)}", tr("Secondi dal 1° gennaio 1970, UTC.", "Seconds since 1 January 1970, UTC."), Origin.DECLARED)
            Kind.TEXT -> fields += ByteField(offset, size, name, String(d, i, size, Charsets.UTF_8), tr("Testo UTF-8.", "UTF-8 text."), Origin.DECLARED)
            Kind.RAW -> fields += ByteField(offset, size, name, Bytes.hex(d.copyOfRange(i, i + size)), tr("Contenuto libero.", "Free content."), Origin.DECLARED)
            Kind.DEVICE_TYPE -> fields += ByteField(offset, 2, name, "0x%04X".format(Bytes.u16le(d, i)), tr("Codice del modello.", "Model code."), Origin.DECLARED)
            Kind.FIRMWARE -> fields += ByteField(offset, size, name, (size - 1 downTo 0).joinToString(".") { "${Bytes.u8(d, i + it)}" }, tr("Versione, dal byte più significativo.", "Version, from the most significant byte."), Origin.DECLARED)
        }
    }

    private fun buttonEvent(code: Int): String = tr("Evento: ", "Event: ") + when (code) {
        0x00 -> tr("nessuno", "none")
        0x01 -> tr("pressione singola", "single press")
        0x02 -> tr("doppia pressione", "double press")
        0x03 -> tr("tripla pressione", "triple press")
        0x04 -> tr("pressione lunga", "long press")
        0x05 -> tr("doppia pressione lunga", "long double press")
        0x06 -> tr("tripla pressione lunga", "long triple press")
        0x80 -> tr("pulsante tenuto premuto", "button held down")
        else -> tr("sconosciuto", "unknown")
    } + "."

    /**
     * Strict V1 reader: each object has a control byte (bits 0–4 length, bits 5–7 type),
     * the identifier and the value. Returns false if the structure does not add up.
     */
    internal fun readV1(
        d: ByteArray, from: Int, base: Int,
        fields: MutableList<ByteField>, out: MutableList<Measurement>, notes: MutableList<String>,
    ): Boolean {
        val seen = HashMap<String, Int>()
        var i = from
        while (i < d.size) {
            val control = Bytes.u8(d, i)
            val length = control and 0x1F
            val format = control shr 5
            if (length < 2 || format > 4 || i + 1 + length > d.size) return false
            val id = Bytes.u8(d, i + 1)
            val size = length - 1
            val type = TYPES[id]
            val formatName = listOf(tr("intero senza segno", "unsigned integer"), tr("intero con segno", "signed integer"), tr("virgola mobile", "floating point"), tr("testo", "text"), "MAC")[format]
            fields += ByteField(base + i, 1, tr("Controllo", "Check"), "0x%02X".format(control), tr("Bit 0–4: $length byte seguono. Bit 5–7: $formatName.", "Bits 0–4: $length bytes follow. Bits 5–7: $formatName."))
            fields += ByteField(base + i + 1, 1, tr("Oggetto", "Object"), "0x%02X %s".format(id, type?.name ?: tr("sconosciuto", "unknown")), tr("Identificativo BTHome.", "BTHome identifier."))
            val at = i + 2
            if (type != null && format <= 1 && size <= 8) {
                val raw = if (format == 1) Bytes.signedLe(d, at, size) else Bytes.unsignedLe(d, at, size)
                val nth = (seen[type.name] ?: 0) + 1
                seen[type.name] = nth
                val m = Measurement(if (nth == 1) type.name else "${type.name} $nth", raw * type.factor, type.unit, Origin.MEASURED, type.decimals)
                out += m
                fields += ByteField(base + at, size, m.name, m.formatted, tr("$raw × ${type.factor}, byte meno significativo per primo.", "$raw × ${type.factor}, least significant byte first."), Origin.MEASURED)
            } else {
                fields += ByteField(base + at, size, type?.name ?: tr("Valore", "Value"), Bytes.hex(d.copyOfRange(at, at + size)), tr("Valore non interpretato.", "Value not interpreted."), Origin.DECLARED)
            }
            i += 1 + length
        }
        return out.isNotEmpty() || fields.isNotEmpty()
    }
}
