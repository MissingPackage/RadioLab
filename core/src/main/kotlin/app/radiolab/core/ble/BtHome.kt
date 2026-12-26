package app.radiolab.core.ble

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

    val TYPES: Map<Int, ObjectType> = listOf(
        u(0x00, "ID pacchetto", 1, 1.0, ""), u(0x01, "Batteria", 1, 1.0, "%"),
        s(0x02, "Temperatura", 2, 0.01, "°C"), u(0x03, "Umidità", 2, 0.01, "%"),
        u(0x04, "Pressione", 3, 0.01, "hPa"), u(0x05, "Illuminamento", 3, 0.01, "lx"),
        u(0x06, "Massa", 2, 0.01, "kg"), u(0x07, "Massa", 2, 0.01, "lb"),
        s(0x08, "Punto di rugiada", 2, 0.01, "°C"), u(0x09, "Conteggio", 1, 1.0, ""),
        u(0x0A, "Energia", 3, 0.001, "kWh"), u(0x0B, "Potenza", 3, 0.01, "W"),
        u(0x0C, "Tensione", 2, 0.001, "V"), u(0x0D, "PM2.5", 2, 1.0, "µg/m³"), u(0x0E, "PM10", 2, 1.0, "µg/m³"),
        b(0x0F, "Stato generico"), b(0x10, "Alimentazione"), b(0x11, "Apertura"),
        u(0x12, "CO₂", 2, 1.0, "ppm"), u(0x13, "TVOC", 2, 1.0, "µg/m³"), u(0x14, "Umidità del materiale", 2, 0.01, "%"),
        b(0x15, "Batteria scarica"), b(0x16, "In carica"), b(0x17, "Monossido di carbonio"), b(0x18, "Freddo"),
        b(0x19, "Connesso"), b(0x1A, "Porta"), b(0x1B, "Porta del garage"), b(0x1C, "Gas"), b(0x1D, "Caldo"),
        b(0x1E, "Luce"), b(0x1F, "Serratura"), b(0x20, "Bagnato"), b(0x21, "Movimento"), b(0x22, "In moto"),
        b(0x23, "Occupato"), b(0x24, "Presa collegata"), b(0x25, "Presenza"), b(0x26, "Problema"), b(0x27, "In funzione"),
        b(0x28, "Sicurezza"), b(0x29, "Fumo"), b(0x2A, "Suono"), b(0x2B, "Manomissione"), b(0x2C, "Vibrazione"), b(0x2D, "Finestra"),
        u(0x2E, "Umidità", 1, 1.0, "%"), u(0x2F, "Umidità del materiale", 1, 1.0, "%"),
        ObjectType(0x3A, "Pulsante", 1, Kind.EVENT, 1.0, ""), ObjectType(0x3C, "Manopola", 2, Kind.EVENT, 1.0, ""),
        u(0x3D, "Conteggio", 2, 1.0, ""), u(0x3E, "Conteggio", 4, 1.0, ""), s(0x3F, "Rotazione", 2, 0.1, "°"),
        u(0x40, "Distanza", 2, 1.0, "mm"), u(0x41, "Distanza", 2, 0.1, "m"), u(0x42, "Durata", 3, 0.001, "s"),
        u(0x43, "Corrente", 2, 0.001, "A"), u(0x44, "Velocità", 2, 0.01, "m/s"), s(0x45, "Temperatura", 2, 0.1, "°C"),
        u(0x46, "Indice UV", 1, 0.1, ""), u(0x47, "Volume", 2, 0.1, "L"), u(0x48, "Volume", 2, 1.0, "mL"),
        u(0x49, "Portata", 2, 0.001, "m³/h"), u(0x4A, "Tensione", 2, 0.1, "V"), u(0x4B, "Gas", 3, 0.001, "m³"),
        u(0x4C, "Gas", 4, 0.001, "m³"), u(0x4D, "Energia", 4, 0.001, "kWh"), u(0x4E, "Volume", 4, 0.001, "L"),
        u(0x4F, "Acqua", 4, 0.001, "L"), ObjectType(0x50, "Data e ora", 4, Kind.TIMESTAMP, 1.0, "s"),
        u(0x51, "Accelerazione", 2, 0.001, "m/s²"), u(0x52, "Velocità angolare", 2, 0.001, "°/s"),
        ObjectType(0x53, "Testo", -1, Kind.TEXT, 1.0, ""), ObjectType(0x54, "Dati grezzi", -1, Kind.RAW, 1.0, ""),
        u(0x55, "Volume immagazzinato", 4, 0.001, "L"), u(0x56, "Conducibilità", 2, 1.0, "µS/cm"),
        s(0x57, "Temperatura", 1, 1.0, "°C"), s(0x58, "Temperatura", 1, 0.35, "°C"),
        s(0x59, "Conteggio", 1, 1.0, ""), s(0x5A, "Conteggio", 2, 1.0, ""), s(0x5B, "Conteggio", 4, 1.0, ""),
        s(0x5C, "Potenza", 4, 0.01, "W"), s(0x5D, "Corrente", 2, 0.001, "A"), u(0x5E, "Direzione", 2, 0.01, "°"),
        u(0x5F, "Precipitazioni", 2, 0.1, "mm"), u(0x60, "Canale", 1, 1.0, ""), u(0x61, "Giri", 2, 1.0, "rpm"),
        s(0x62, "Velocità", 4, 0.000001, "m/s"), s(0x63, "Accelerazione", 4, 0.000001, "m/s²"),
        u(0x64, "Livello di luce", 1, 1.0, ""), u(0x65, "Revisione impostazioni", 1, 1.0, ""),
        u(0x66, "Frequenza", 2, 0.01, "Hz"), u(0x67, "Avanzamento", 1, 1.0, "%"),
        ObjectType(0xF0, "Tipo di dispositivo", 2, Kind.DEVICE_TYPE, 1.0, ""),
        ObjectType(0xF1, "Versione firmware", 4, Kind.FIRMWARE, 1.0, ""), ObjectType(0xF2, "Versione firmware", 3, Kind.FIRMWARE, 1.0, ""),
    ).associateBy { it.id }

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
                notes += "Oggetto 0x%02X sconosciuto: la lettura si ferma qui.".format(id)
                break
            }
            fields += ByteField(base + i, 1, "Oggetto", "0x%02X %s".format(id, type.name), "Identificativo BTHome: fissa significato, lunghezza e scala del valore che segue.")
            i++
            var size = type.size
            if (size < 0) {
                if (i >= d.size) { notes += "Manca la lunghezza dell'oggetto ${type.name}."; break }
                size = Bytes.u8(d, i)
                fields += ByteField(base + i, 1, "Lunghezza", "$size byte", "Lunghezza variabile del contenuto.")
                i++
            }
            if (i + size > d.size) {
                notes += "Pacchetto troncato: l'oggetto ${type.name} richiede $size byte."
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
                val order = if (size > 1) ", byte meno significativo per primo" else ""
                val signed = if (type.kind == Kind.SIGNED) "con segno" else "senza segno"
                fields += ByteField(offset, size, name, m.formatted, "Intero $signed$order: $raw × ${type.factor}.", m.origin)
            }
            Kind.BINARY -> {
                val on = d[i].toInt() != 0
                out += Measurement(name, if (on) 1.0 else 0.0, "", Origin.MEASURED, 0)
                fields += ByteField(offset, 1, name, if (on) "sì" else "no", "Stato binario: 0 = no, 1 = sì.", Origin.MEASURED)
            }
            Kind.EVENT -> fields += ByteField(offset, size, name, Bytes.hex(d.copyOfRange(i, i + size)), if (type.id == 0x3A) buttonEvent(Bytes.u8(d, i)) else "Verso e numero di scatti.", Origin.MEASURED)
            Kind.TIMESTAMP -> fields += ByteField(offset, 4, name, "${Bytes.u32le(d, i)}", "Secondi dal 1° gennaio 1970, UTC.", Origin.DECLARED)
            Kind.TEXT -> fields += ByteField(offset, size, name, String(d, i, size, Charsets.UTF_8), "Testo UTF-8.", Origin.DECLARED)
            Kind.RAW -> fields += ByteField(offset, size, name, Bytes.hex(d.copyOfRange(i, i + size)), "Contenuto libero.", Origin.DECLARED)
            Kind.DEVICE_TYPE -> fields += ByteField(offset, 2, name, "0x%04X".format(Bytes.u16le(d, i)), "Codice del modello.", Origin.DECLARED)
            Kind.FIRMWARE -> fields += ByteField(offset, size, name, (size - 1 downTo 0).joinToString(".") { "${Bytes.u8(d, i + it)}" }, "Versione, dal byte più significativo.", Origin.DECLARED)
        }
    }

    private fun buttonEvent(code: Int): String = "Evento: " + when (code) {
        0x00 -> "nessuno"
        0x01 -> "pressione singola"
        0x02 -> "doppia pressione"
        0x03 -> "tripla pressione"
        0x04 -> "pressione lunga"
        0x05 -> "doppia pressione lunga"
        0x06 -> "tripla pressione lunga"
        0x80 -> "pulsante tenuto premuto"
        else -> "sconosciuto"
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
            val formatName = listOf("intero senza segno", "intero con segno", "virgola mobile", "testo", "MAC")[format]
            fields += ByteField(base + i, 1, "Controllo", "0x%02X".format(control), "Bit 0–4: $length byte seguono. Bit 5–7: $formatName.")
            fields += ByteField(base + i + 1, 1, "Oggetto", "0x%02X %s".format(id, type?.name ?: "sconosciuto"), "Identificativo BTHome.")
            val at = i + 2
            if (type != null && format <= 1 && size <= 8) {
                val raw = if (format == 1) Bytes.signedLe(d, at, size) else Bytes.unsignedLe(d, at, size)
                val nth = (seen[type.name] ?: 0) + 1
                seen[type.name] = nth
                val m = Measurement(if (nth == 1) type.name else "${type.name} $nth", raw * type.factor, type.unit, Origin.MEASURED, type.decimals)
                out += m
                fields += ByteField(base + at, size, m.name, m.formatted, "$raw × ${type.factor}, byte meno significativo per primo.", Origin.MEASURED)
            } else {
                fields += ByteField(base + at, size, type?.name ?: "Valore", Bytes.hex(d.copyOfRange(at, at + size)), "Valore non interpretato.", Origin.DECLARED)
            }
            i += 1 + length
        }
        return out.isNotEmpty() || fields.isNotEmpty()
    }
}
