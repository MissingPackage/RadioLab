package app.radiolab.core.ble

import kotlin.math.pow

enum class BeaconFormat(val label: String) {
    BTHOME_V2("BTHome V2"),
    BTHOME_V1("BTHome V1"),
    IBEACON("iBeacon"),
    EDDYSTONE_TLM("Eddystone TLM"),
    ATC1441("ATC1441"),
    PVVX("ATC (formato pvvx)"),
    MIBEACON("MiBeacon"),
    OEPL("OpenEPaperLink"),
}

class DecodedBeacon(
    val format: BeaconFormat,
    val fields: List<ByteField>,
    val measurements: List<Measurement>,
    /** Explained differences from the public specification. */
    val notes: List<String>,
    /** True if the packet comes from the Flipper Zero BLE Beacon app. */
    val fromFlipper: Boolean,
)

/**
 * Decodes unencrypted environmental beacons.
 *
 * The BLE Beacon 1.1 app for Flipper Zero (github.com/steanlab/BLE-Beacon) writes some fields in an
 * order that differs from the specifications: here the case is recognised, the correct value is read
 * and the difference is reported instead of being hidden.
 */
object BeaconDecoder {
    val FLIPPER_NAMES = setOf("FZ BTH2", "FZ BTH1", "FZ", "FZ EDDY", "FZ ATC", "FZMI", "FZ OEPL")
    const val FLIPPER_IBEACON_UUID = "FACADEFA-DECA-FEED-BEEF-FACADEDECADE"

    private const val ABSOLUTE_CURRENT = "La corrente è in valore assoluto: l'app Flipper scarta il segno, quindi non dice se la batteria si carica o si scarica. " +
        "Le due temperature sono, nell'ordine, quella della batteria e quella del circuito di ricarica."

    fun decode(packet: AdPacket): DecodedBeacon? {
        val flipper = packet.name in FLIPPER_NAMES
        return bthomeV2(packet, flipper)
            ?: bthomeV1(packet, flipper)
            ?: iBeacon(packet)
            ?: eddystone(packet, flipper)
            ?: atc(packet, flipper)
            ?: miBeacon(packet, flipper)
            ?: oepl(packet, flipper)
    }

    fun decode(raw: ByteArray): DecodedBeacon? = decode(AdParser.parse(raw))

    // ---------------------------------------------------------------- BTHome

    /** If a quantity appears more than once, the first one is numbered too: "Temperatura 1", "Temperatura 2". */
    private fun bthome(format: BeaconFormat, fields: List<ByteField>, measurements: List<Measurement>, notes: List<String>, flipper: Boolean): DecodedBeacon {
        val names = fields.map { it.name }.toSet()
        fun first(name: String) = if ("$name 2" in names) "$name 1" else name
        return DecodedBeacon(
            format,
            fields.map { ByteField(it.offset, it.length, first(it.name), it.value, it.explanation, it.origin) },
            measurements.map { Measurement(first(it.name), it.value, it.unit, it.origin, it.decimals) },
            notes, flipper,
        )
    }

    private fun bthomeV2(p: AdPacket, flipper: Boolean): DecodedBeacon? {
        val s = p.serviceData(0xFCD2) ?: return null
        if (s.data.size < 3) return null
        val info = Bytes.u8(s.data, 2)
        val version = info shr 5
        val encrypted = info and 1 == 1
        val fields = arrayListOf(
            ByteField(
                s.dataOffset + 2, 1, "Informazioni", "0x%02X".format(info),
                "Bit 0 = cifratura (${if (encrypted) "sì" else "no"}); bit 2 = invio a evento (${if (info and 4 != 0) "sì" else "no"}); bit 5–7 = versione ($version).",
            ),
        )
        if (encrypted) {
            return DecodedBeacon(BeaconFormat.BTHOME_V2, fields, emptyList(), listOf("Contenuto cifrato (AES-CCM): senza la chiave non è leggibile, e RadioLab non prova a leggerlo."), flipper)
        }
        val measurements = ArrayList<Measurement>()
        val notes = ArrayList<String>()
        if (version != 2) notes += "La versione dichiarata è $version, non 2: i valori potrebbero essere interpretati male."
        val order = BtHome.readObjects(s.data, 3, s.dataOffset, fields, measurements, notes)
        if (order.zipWithNext().any { (a, b) -> b < a }) {
            notes += "Gli identificativi non sono in ordine crescente, come invece chiede BTHome V2: qualche ricevitore potrebbe fermarsi prima."
        }
        if (flipper) notes += ABSOLUTE_CURRENT
        return bthome(BeaconFormat.BTHOME_V2, fields, measurements, notes, flipper)
    }

    private fun bthomeV1(p: AdPacket, flipper: Boolean): DecodedBeacon? {
        p.serviceData(0x181E)?.let {
            return DecodedBeacon(BeaconFormat.BTHOME_V1, emptyList(), emptyList(), listOf("BTHome V1 cifrato: senza la chiave non è leggibile."), flipper)
        }
        val s = p.serviceData(0x181C) ?: return null
        if (s.data.size < 4) return null
        val fields = ArrayList<ByteField>()
        val measurements = ArrayList<Measurement>()
        val notes = ArrayList<String>()
        if (BtHome.readV1(s.data, 2, s.dataOffset, fields, measurements, notes)) {
            return bthome(BeaconFormat.BTHOME_V1, fields, measurements, notes, flipper)
        }
        // Flipper app variant: V2-style objects (identifier and value only) under the V1 UUID.
        fields.clear(); measurements.clear(); notes.clear()
        BtHome.readObjects(s.data, 2, s.dataOffset, fields, measurements, notes)
        if (measurements.isEmpty()) return null
        notes += "Nella BTHome V1 ogni oggetto comincia con un byte che ne indica lunghezza e tipo. Qui manca: gli oggetti sono scritti " +
            "come nella V2. L'app BLE Beacon del Flipper fa così, quindi un ricevitore V1 rigoroso li scarta."
        if (flipper) notes += ABSOLUTE_CURRENT
        return bthome(BeaconFormat.BTHOME_V1, fields, measurements, notes, flipper)
    }

    // --------------------------------------------------------------- iBeacon

    private fun iBeacon(p: AdPacket): DecodedBeacon? {
        val s = p.manufacturerData(0x004C) ?: return null
        val d = s.data
        if (d.size < 25 || Bytes.u8(d, 2) != 0x02 || Bytes.u8(d, 3) != 0x15) return null
        val o = s.dataOffset
        val uuid = Bytes.uuid(d, 4)
        val major = Bytes.u16be(d, 20)
        val minor = Bytes.u16be(d, 22)
        val power = d[24].toInt()
        val flipper = uuid == FLIPPER_IBEACON_UUID
        val origin = if (flipper) Origin.SIMULATED else Origin.DECLARED
        val notes = ArrayList<String>()
        if (flipper) {
            notes += "UUID, major, minor e potenza sono valori fissi dell'app Flipper: nessuno è misurato."
            notes += "L'app intende major FACA e minor DEFA, ma li trasmette col byte meno significativo per primo: letti secondo la specifica diventano CAFA e FADE."
        }
        return DecodedBeacon(
            BeaconFormat.IBEACON,
            listOf(
                ByteField(o + 2, 1, "Tipo", "0x02", "Tipo di messaggio Apple: iBeacon."),
                ByteField(o + 3, 1, "Lunghezza", "21 byte", "UUID (16) + major (2) + minor (2) + potenza (1)."),
                ByteField(o + 4, 16, "UUID", uuid, "Identifica la famiglia di beacon.", origin),
                ByteField(o + 20, 2, "Major", "$major (0x%04X)".format(major), "Primo livello di raggruppamento, byte più significativo per primo.", origin),
                ByteField(o + 22, 2, "Minor", "$minor (0x%04X)".format(minor), "Secondo livello, distingue il singolo beacon.", origin),
                ByteField(o + 24, 1, "Potenza a 1 m", "$power dBm", "RSSI atteso a un metro: serve a stimare la distanza col modello log-distanza.", origin),
            ),
            listOf(Measurement("RSSI di riferimento a 1 m", power.toDouble(), "dBm", origin, 0)),
            notes, flipper,
        )
    }

    // ------------------------------------------------------------- Eddystone

    private fun eddystone(p: AdPacket, flipperName: Boolean): DecodedBeacon? {
        val s = p.serviceData(0xFEAA) ?: return null
        val d = s.data
        if (d.size < 16 || Bytes.u8(d, 2) != 0x20 || Bytes.u8(d, 3) != 0x00) return null
        val o = s.dataOffset
        // The Flipper variant is recognised by its name or, if missing, because only the little-endian reading gives a plausible voltage.
        val be = Bytes.u16be(d, 4)
        val le = Bytes.u16le(d, 4)
        val little = flipperName || (be !in 1500..5000 && be != 0 && le in 1500..5000)
        val mv = if (little) le else be
        val rawTemp = if (little) Bytes.s16le(d, 6) else Bytes.s16be(d, 6)
        val count = if (little) Bytes.u32le(d, 8) else Bytes.u32be(d, 8)
        val time = if (little) Bytes.u32le(d, 12) else Bytes.u32be(d, 12)
        val seconds = if (little) time.toDouble() else time / 10.0
        val order = if (little) "byte meno significativo per primo (variante Flipper)" else "byte più significativo per primo"
        val counterOrigin = if (little) Origin.SIMULATED else Origin.DECLARED
        val temp = rawTemp / 256.0
        val measurements = ArrayList<Measurement>()
        if (mv != 0) measurements += Measurement("Tensione batteria", mv / 1000.0, "V", Origin.MEASURED, 3)
        if (rawTemp != -32768) measurements += Measurement("Temperatura", temp, "°C", Origin.MEASURED, if (little) 0 else 2)
        measurements += Measurement("Advertising inviati", count.toDouble(), "", counterOrigin, 0)
        measurements += Measurement("Tempo di attività", seconds, "s", counterOrigin, if (little) 0 else 1)
        val notes = if (!little) emptyList() else listOf(
            "Eddystone prescrive il byte più significativo per primo; l'app Flipper usa l'ordine opposto. Un ricevitore standard leggerebbe ${be / 1000.0} V.",
            "La temperatura è troncata al grado intero e il tempo è in secondi, non in decimi come da specifica.",
            "Il contatore conta gli aggiornamenti dell'app (uno ogni 2 s), non i pacchetti trasmessi davvero.",
        )
        return DecodedBeacon(
            BeaconFormat.EDDYSTONE_TLM,
            listOf(
                ByteField(o + 2, 1, "Tipo di frame", "0x20 TLM", "Telemetria: stato di salute del beacon."),
                ByteField(o + 3, 1, "Versione", "0x00", "TLM non cifrato."),
                ByteField(o + 4, 2, "Tensione batteria", "$mv mV", "Un'unità vale 1 mV, $order.", Origin.MEASURED),
                ByteField(o + 6, 2, "Temperatura", "%.2f °C".format(java.util.Locale.ITALY, temp), "Virgola fissa 8.8: un byte per i gradi interi e uno per i 256-esimi, $order.", Origin.MEASURED),
                ByteField(o + 8, 4, "Contatore", "$count", "Pacchetti inviati dall'accensione, $order.", counterOrigin),
                ByteField(o + 12, 4, "Tempo di attività", "%.1f s".format(java.util.Locale.ITALY, seconds), if (little) "Secondi (variante Flipper)." else "Unità da 0,1 s.", counterOrigin),
            ),
            measurements, notes, flipperName || little,
        )
    }

    // --------------------------------------------------------------- ATC1441

    private fun atc(p: AdPacket, flipperName: Boolean): DecodedBeacon? {
        val s = p.serviceData(0x181A) ?: return null
        val d = s.data
        val o = s.dataOffset
        if (d.size == 17) return pvvx(d, o, flipperName)
        if (d.size != 15) return null
        val little = flipperName || (Bytes.u16be(d, 12) !in 1500..5000 && Bytes.u16le(d, 12) in 1500..5000)
        val temp = (if (little) Bytes.s16le(d, 8) else Bytes.s16be(d, 8)) / 10.0
        val humidity = Bytes.u8(d, 10)
        val battery = Bytes.u8(d, 11)
        val mv = if (little) Bytes.u16le(d, 12) else Bytes.u16be(d, 12)
        val counter = Bytes.u8(d, 14)
        val mac = (2..7).joinToString(":") { Bytes.hex(d[it]) }
        val simulated = if (little) Origin.SIMULATED else Origin.MEASURED
        val order = if (little) "byte meno significativo per primo (variante Flipper)" else "byte più significativo per primo"
        return DecodedBeacon(
            BeaconFormat.ATC1441,
            listOf(
                ByteField(o + 2, 6, "MAC", mac, "Indirizzo ripetuto nel contenuto, perché alcuni sistemi nascondono quello vero.", if (little) Origin.SIMULATED else Origin.DECLARED),
                ByteField(o + 8, 2, "Temperatura", "%.1f °C".format(java.util.Locale.ITALY, temp), "Intero con segno, 0,1 °C per unità, $order.", Origin.MEASURED),
                ByteField(o + 10, 1, "Umidità", "$humidity %", "Percentuale intera." + if (little) " Il Flipper non ha un igrometro: il valore è inventato dall'app." else "", simulated),
                ByteField(o + 11, 1, "Batteria", "$battery %", "Percentuale di carica.", Origin.MEASURED),
                ByteField(o + 12, 2, "Tensione batteria", "$mv mV", "Un'unità vale 1 mV, $order.", Origin.MEASURED),
                ByteField(o + 14, 1, "Contatore", "$counter", "Aumenta a ogni nuova misura: permette di scartare i duplicati.", if (little) Origin.SIMULATED else Origin.DECLARED),
            ),
            listOf(
                Measurement("Temperatura", temp, "°C", Origin.MEASURED, 1),
                Measurement("Umidità", humidity.toDouble(), "%", simulated, 0),
                Measurement("Batteria", battery.toDouble(), "%", Origin.MEASURED, 0),
                Measurement("Tensione batteria", mv / 1000.0, "V", Origin.MEASURED, 3),
            ),
            if (!little) emptyList() else listOf(
                "Il formato ATC1441 originale scrive temperatura e tensione col byte più significativo per primo; l'app Flipper usa l'ordine opposto. " +
                    "Un ricevitore standard leggerebbe ${Bytes.s16be(d, 8) / 10.0} °C.",
            ),
            flipperName,
        )
    }

    private fun pvvx(d: ByteArray, o: Int, flipper: Boolean): DecodedBeacon {
        val temp = Bytes.s16le(d, 8) / 100.0
        val hum = Bytes.u16le(d, 10) / 100.0
        val mv = Bytes.u16le(d, 12)
        val battery = Bytes.u8(d, 14)
        val mac = (7 downTo 2).joinToString(":") { Bytes.hex(d[it]) }
        return DecodedBeacon(
            BeaconFormat.PVVX,
            listOf(
                ByteField(o + 2, 6, "MAC", mac, "Indirizzo, byte meno significativo per primo.", Origin.DECLARED),
                ByteField(o + 8, 2, "Temperatura", "%.2f °C".format(java.util.Locale.ITALY, temp), "Intero con segno, 0,01 °C per unità.", Origin.MEASURED),
                ByteField(o + 10, 2, "Umidità", "%.2f %%".format(java.util.Locale.ITALY, hum), "0,01 % per unità.", Origin.MEASURED),
                ByteField(o + 12, 2, "Tensione batteria", "$mv mV", "Un'unità vale 1 mV.", Origin.MEASURED),
                ByteField(o + 14, 1, "Batteria", "$battery %", "Percentuale di carica.", Origin.MEASURED),
                ByteField(o + 15, 1, "Contatore", "${Bytes.u8(d, 15)}", "Aumenta a ogni nuova misura.", Origin.DECLARED),
                ByteField(o + 16, 1, "Flags", "0x%02X".format(Bytes.u8(d, 16)), "Stato di pulsante e soglie.", Origin.DECLARED),
            ),
            listOf(
                Measurement("Temperatura", temp, "°C", Origin.MEASURED, 2),
                Measurement("Umidità", hum, "%", Origin.MEASURED, 2),
                Measurement("Batteria", battery.toDouble(), "%", Origin.MEASURED, 0),
                Measurement("Tensione batteria", mv / 1000.0, "V", Origin.MEASURED, 3),
            ),
            emptyList(), flipper,
        )
    }

    // ------------------------------------------- MiBeacon and OEPL (Flipper app only)

    private fun miBeacon(p: AdPacket, flipperName: Boolean): DecodedBeacon? {
        val s = p.serviceData(0xFE95) ?: return null
        val d = s.data
        // Real MiBeacon is almost always encrypted: only the fixed structure of the Flipper app is decoded.
        if (!flipperName || d.size != 20 || Bytes.u8(d, 12) != 0x0D || Bytes.u8(d, 15) != 0x06 || Bytes.u8(d, 18) != 0x0A) return null
        val o = s.dataOffset
        val temp = Bytes.s16le(d, 13)
        val hum = Bytes.u16le(d, 16) / 10.0
        val battery = Bytes.u8(d, 19)
        return DecodedBeacon(
            BeaconFormat.MIBEACON,
            listOf(
                ByteField(o + 2, 2, "Frame control", "0x%04X".format(Bytes.u16le(d, 2)), "Bit che dichiarano quali parti seguono.", Origin.SIMULATED),
                ByteField(o + 4, 2, "ID prodotto", "0x%04X".format(Bytes.u16le(d, 4)), "Modello del dispositivo: qui è un segnaposto.", Origin.SIMULATED),
                ByteField(o + 6, 6, "MAC", (6..11).joinToString(":") { Bytes.hex(d[it]) }, "Indirizzo fisso scritto nell'app.", Origin.SIMULATED),
                ByteField(o + 12, 1, "Oggetto", "0x0D", "Temperatura."),
                ByteField(o + 13, 2, "Temperatura", "$temp °C", "Gradi interi, byte meno significativo per primo.", Origin.MEASURED),
                ByteField(o + 15, 1, "Oggetto", "0x06", "Umidità."),
                ByteField(o + 16, 2, "Umidità", "%.1f %%".format(java.util.Locale.ITALY, hum), "0,1 % per unità. Il Flipper non ha un igrometro: valore inventato dall'app.", Origin.SIMULATED),
                ByteField(o + 18, 1, "Oggetto", "0x0A", "Batteria."),
                ByteField(o + 19, 1, "Batteria", "$battery %", "Percentuale di carica.", Origin.MEASURED),
            ),
            listOf(
                Measurement("Temperatura", temp.toDouble(), "°C", Origin.MEASURED, 0),
                Measurement("Umidità", hum, "%", Origin.SIMULATED, 1),
                Measurement("Batteria", battery.toDouble(), "%", Origin.MEASURED, 0),
            ),
            listOf("Struttura semplificata dall'app Flipper: mancano il contatore e gli oggetti a 16 bit del vero MiBeacon."), true,
        )
    }

    private fun oepl(p: AdPacket, flipperName: Boolean): DecodedBeacon? {
        val s = p.manufacturerData(0x1337) ?: return null
        val d = s.data
        if (d.size < 13 || Bytes.u8(d, 2) != 0x02) return null
        val o = s.dataOffset
        val mv = Bytes.u16le(d, 9)
        val temp = d[11].toInt()
        val sim = if (flipperName) Origin.SIMULATED else Origin.DECLARED
        return DecodedBeacon(
            BeaconFormat.OEPL,
            listOf(
                ByteField(o + 2, 1, "Versione", "2", "Versione del formato di advertising."),
                ByteField(o + 3, 2, "Hardware", "0x%04X".format(Bytes.u16le(d, 3)), "Tipo di etichetta elettronica.", sim),
                ByteField(o + 5, 2, "Firmware", "0x%04X".format(Bytes.u16le(d, 5)), "Versione del firmware.", sim),
                ByteField(o + 7, 2, "Funzioni", "0x%04X".format(Bytes.u16le(d, 7)), "Funzioni disponibili.", sim),
                ByteField(o + 9, 2, "Tensione batteria", "$mv mV", "Un'unità vale 1 mV.", Origin.MEASURED),
                ByteField(o + 11, 1, "Temperatura", "$temp °C", "Gradi interi con segno.", Origin.MEASURED),
                ByteField(o + 12, 1, "Contatore", "${Bytes.u8(d, 12)}", "Aumenta a ogni aggiornamento.", sim),
            ),
            listOf(
                Measurement("Tensione batteria", mv / 1000.0, "V", Origin.MEASURED, 3),
                Measurement("Temperatura", temp.toDouble(), "°C", Origin.MEASURED, 0),
            ),
            emptyList(), flipperName,
        )
    }

    /** Distance estimated with the log-distance model from the power value at 1 m. */
    fun estimateDistance(rssi: Double, powerAt1m: Double, exponent: Double = 2.0): Double = 10.0.pow((powerAt1m - rssi) / (10 * exponent))
}
