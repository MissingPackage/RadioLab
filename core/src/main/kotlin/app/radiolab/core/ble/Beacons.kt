package app.radiolab.core.ble

import app.radiolab.core.I18n
import app.radiolab.core.Tr
import app.radiolab.core.tr
import kotlin.math.pow

enum class BeaconFormat(label: Tr) {
    BTHOME_V2(Tr("BTHome V2")),
    BTHOME_V1(Tr("BTHome V1")),
    IBEACON(Tr("iBeacon")),
    EDDYSTONE_TLM(Tr("Eddystone TLM")),
    ATC1441(Tr("ATC1441")),
    PVVX(Tr("ATC (formato pvvx)", "ATC (pvvx format)")),
    MIBEACON(Tr("MiBeacon")),
    OEPL(Tr("OpenEPaperLink"));

    val label: String by label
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

    private val ABSOLUTE_CURRENT: String get() = tr("La corrente è in valore assoluto: l'app Flipper scarta il segno, quindi non dice se la batteria si carica o si scarica. ", "Current is an absolute value: the Flipper app drops the sign, so it does not tell whether the battery is charging or discharging. ") +
        tr("Le due temperature sono, nell'ordine, quella della batteria e quella del circuito di ricarica.", "The two temperatures are, in order, that of the battery and that of the charging circuit.")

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
                s.dataOffset + 2, 1, tr("Informazioni", "Information"), "0x%02X".format(info),
                tr("Bit 0 = cifratura (${if (encrypted) "sì" else "no"}); bit 2 = invio a evento (${if (info and 4 != 0) "sì" else "no"}); bit 5–7 = versione ($version).", "Bit 0 = encryption (${if (encrypted) "yes" else "no"}); bit 2 = sent on event (${if (info and 4 != 0) "yes" else "no"}); bits 5–7 = version ($version)."),
            ),
        )
        if (encrypted) {
            return DecodedBeacon(BeaconFormat.BTHOME_V2, fields, emptyList(), listOf(tr("Contenuto cifrato (AES-CCM): senza la chiave non è leggibile, e RadioLab non prova a leggerlo.", "Encrypted content (AES-CCM): it cannot be read without the key, and RadioLab does not try to.")), flipper)
        }
        val measurements = ArrayList<Measurement>()
        val notes = ArrayList<String>()
        if (version != 2) notes += tr("La versione dichiarata è $version, non 2: i valori potrebbero essere interpretati male.", "The declared version is $version, not 2: the values may be misinterpreted.")
        val order = BtHome.readObjects(s.data, 3, s.dataOffset, fields, measurements, notes)
        if (order.zipWithNext().any { (a, b) -> b < a }) {
            notes += tr("Gli identificativi non sono in ordine crescente, come invece chiede BTHome V2: qualche ricevitore potrebbe fermarsi prima.", "The identifiers are not in ascending order, as BTHome V2 requires: some receivers may stop earlier.")
        }
        if (flipper) notes += ABSOLUTE_CURRENT
        return bthome(BeaconFormat.BTHOME_V2, fields, measurements, notes, flipper)
    }

    private fun bthomeV1(p: AdPacket, flipper: Boolean): DecodedBeacon? {
        p.serviceData(0x181E)?.let {
            return DecodedBeacon(BeaconFormat.BTHOME_V1, emptyList(), emptyList(), listOf(tr("BTHome V1 cifrato: senza la chiave non è leggibile.", "Encrypted BTHome V1: it cannot be read without the key.")), flipper)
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
        notes += tr("Nella BTHome V1 ogni oggetto comincia con un byte che ne indica lunghezza e tipo. Qui manca: gli oggetti sono scritti ", "In BTHome V1 every object starts with a byte that states its length and type. Here it is missing: the objects are written ") +
            tr("come nella V2. L'app BLE Beacon del Flipper fa così, quindi un ricevitore V1 rigoroso li scarta.", "as in V2. This is what the Flipper's BLE Beacon app does, so a strict V1 receiver discards them.")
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
            notes += tr("UUID, major, minor e potenza sono valori fissi dell'app Flipper: nessuno è misurato.", "UUID, major, minor and power are fixed values of the Flipper app: none is measured.")
            notes += tr("L'app intende major FACA e minor DEFA, ma li trasmette col byte meno significativo per primo: letti secondo la specifica diventano CAFA e FADE.", "The app intends major FACA and minor DEFA, but transmits them least significant byte first: read according to the specification they become CAFA and FADE.")
        }
        return DecodedBeacon(
            BeaconFormat.IBEACON,
            listOf(
                ByteField(o + 2, 1, tr("Tipo", "Type"), "0x02", tr("Tipo di messaggio Apple: iBeacon.", "Apple message type: iBeacon.")),
                ByteField(o + 3, 1, tr("Lunghezza", "Length"), tr("21 byte", "21 bytes"), tr("UUID (16) + major (2) + minor (2) + potenza (1).", "UUID (16) + major (2) + minor (2) + power (1).")),
                ByteField(o + 4, 16, "UUID", uuid, tr("Identifica la famiglia di beacon.", "Identifies the family of beacons."), origin),
                ByteField(o + 20, 2, "Major", "$major (0x%04X)".format(major), tr("Primo livello di raggruppamento, byte più significativo per primo.", "First grouping level, most significant byte first."), origin),
                ByteField(o + 22, 2, "Minor", "$minor (0x%04X)".format(minor), tr("Secondo livello, distingue il singolo beacon.", "Second level, distinguishes the individual beacon."), origin),
                ByteField(o + 24, 1, tr("Potenza a 1 m", "Power at 1 m"), "$power dBm", tr("RSSI atteso a un metro: serve a stimare la distanza col modello log-distanza.", "Expected RSSI at one metre: used to estimate distance with the log-distance model."), origin),
            ),
            listOf(Measurement(tr("RSSI di riferimento a 1 m", "Reference RSSI at 1 m"), power.toDouble(), "dBm", origin, 0)),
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
        val order = if (little) tr("byte meno significativo per primo (variante Flipper)", "least significant byte first (Flipper variant)") else tr("byte più significativo per primo", "most significant byte first")
        val counterOrigin = if (little) Origin.SIMULATED else Origin.DECLARED
        val temp = rawTemp / 256.0
        val measurements = ArrayList<Measurement>()
        if (mv != 0) measurements += Measurement(tr("Tensione batteria", "Battery voltage"), mv / 1000.0, "V", Origin.MEASURED, 3)
        if (rawTemp != -32768) measurements += Measurement(tr("Temperatura", "Temperature"), temp, "°C", Origin.MEASURED, if (little) 0 else 2)
        measurements += Measurement(tr("Advertising inviati", "Advertisements sent"), count.toDouble(), "", counterOrigin, 0)
        measurements += Measurement(tr("Tempo di attività", "Uptime"), seconds, "s", counterOrigin, if (little) 0 else 1)
        val notes = if (!little) emptyList() else listOf(
            tr("Eddystone prescrive il byte più significativo per primo; l'app Flipper usa l'ordine opposto. Un ricevitore standard leggerebbe ${be / 1000.0} V.", "Eddystone prescribes the most significant byte first; the Flipper app uses the opposite order. A standard receiver would read ${be / 1000.0} V."),
            tr("La temperatura è troncata al grado intero e il tempo è in secondi, non in decimi come da specifica.", "The temperature is truncated to whole degrees and the time is in seconds, not in tenths as the specification says."),
            tr("Il contatore conta gli aggiornamenti dell'app (uno ogni 2 s), non i pacchetti trasmessi davvero.", "The counter counts the app's updates (one every 2 s), not the packets actually transmitted."),
        )
        return DecodedBeacon(
            BeaconFormat.EDDYSTONE_TLM,
            listOf(
                ByteField(o + 2, 1, tr("Tipo di frame", "Frame type"), "0x20 TLM", tr("Telemetria: stato di salute del beacon.", "Telemetry: the beacon's state of health.")),
                ByteField(o + 3, 1, tr("Versione", "Version"), "0x00", tr("TLM non cifrato.", "Unencrypted TLM.")),
                ByteField(o + 4, 2, tr("Tensione batteria", "Battery voltage"), "$mv mV", tr("Un'unità vale 1 mV, $order.", "One unit is 1 mV, $order."), Origin.MEASURED),
                ByteField(o + 6, 2, tr("Temperatura", "Temperature"), "%.2f °C".format(I18n.locale, temp), tr("Virgola fissa 8.8: un byte per i gradi interi e uno per i 256-esimi, $order.", "8.8 fixed point: one byte for whole degrees and one for 256ths, $order."), Origin.MEASURED),
                ByteField(o + 8, 4, tr("Contatore", "Counter"), "$count", tr("Pacchetti inviati dall'accensione, $order.", "Packets sent since power-on, $order."), counterOrigin),
                ByteField(o + 12, 4, tr("Tempo di attività", "Uptime"), "%.1f s".format(I18n.locale, seconds), if (little) tr("Secondi (variante Flipper).", "Seconds (Flipper variant).") else tr("Unità da 0,1 s.", "Units of 0.1 s."), counterOrigin),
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
        val order = if (little) tr("byte meno significativo per primo (variante Flipper)", "least significant byte first (Flipper variant)") else tr("byte più significativo per primo", "most significant byte first")
        return DecodedBeacon(
            BeaconFormat.ATC1441,
            listOf(
                ByteField(o + 2, 6, "MAC", mac, tr("Indirizzo ripetuto nel contenuto, perché alcuni sistemi nascondono quello vero.", "Address repeated in the content, because some systems hide the real one."), if (little) Origin.SIMULATED else Origin.DECLARED),
                ByteField(o + 8, 2, tr("Temperatura", "Temperature"), "%.1f °C".format(I18n.locale, temp), tr("Intero con segno, 0,1 °C per unità, $order.", "Signed integer, 0.1 °C per unit, $order."), Origin.MEASURED),
                ByteField(o + 10, 1, tr("Umidità", "Humidity"), "$humidity %", tr("Percentuale intera.", "Whole percentage.") + if (little) tr(" Il Flipper non ha un igrometro: il valore è inventato dall'app.", " The Flipper has no hygrometer: the value is made up by the app.") else "", simulated),
                ByteField(o + 11, 1, tr("Batteria", "Battery"), "$battery %", tr("Percentuale di carica.", "Charge percentage."), Origin.MEASURED),
                ByteField(o + 12, 2, tr("Tensione batteria", "Battery voltage"), "$mv mV", tr("Un'unità vale 1 mV, $order.", "One unit is 1 mV, $order."), Origin.MEASURED),
                ByteField(o + 14, 1, tr("Contatore", "Counter"), "$counter", tr("Aumenta a ogni nuova misura: permette di scartare i duplicati.", "Increases at every new measurement: lets receivers discard duplicates."), if (little) Origin.SIMULATED else Origin.DECLARED),
            ),
            listOf(
                Measurement(tr("Temperatura", "Temperature"), temp, "°C", Origin.MEASURED, 1),
                Measurement(tr("Umidità", "Humidity"), humidity.toDouble(), "%", simulated, 0),
                Measurement(tr("Batteria", "Battery"), battery.toDouble(), "%", Origin.MEASURED, 0),
                Measurement(tr("Tensione batteria", "Battery voltage"), mv / 1000.0, "V", Origin.MEASURED, 3),
            ),
            if (!little) emptyList() else listOf(
                tr("Il formato ATC1441 originale scrive temperatura e tensione col byte più significativo per primo; l'app Flipper usa l'ordine opposto. ", "The original ATC1441 format writes temperature and voltage most significant byte first; the Flipper app uses the opposite order. ") +
                    tr("Un ricevitore standard leggerebbe ${Bytes.s16be(d, 8) / 10.0} °C.", "A standard receiver would read ${Bytes.s16be(d, 8) / 10.0} °C."),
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
                ByteField(o + 2, 6, "MAC", mac, tr("Indirizzo, byte meno significativo per primo.", "Address, least significant byte first."), Origin.DECLARED),
                ByteField(o + 8, 2, tr("Temperatura", "Temperature"), "%.2f °C".format(I18n.locale, temp), tr("Intero con segno, 0,01 °C per unità.", "Signed integer, 0.01 °C per unit."), Origin.MEASURED),
                ByteField(o + 10, 2, tr("Umidità", "Humidity"), "%.2f %%".format(I18n.locale, hum), tr("0,01 % per unità.", "0.01% per unit."), Origin.MEASURED),
                ByteField(o + 12, 2, tr("Tensione batteria", "Battery voltage"), "$mv mV", tr("Un'unità vale 1 mV.", "One unit is 1 mV."), Origin.MEASURED),
                ByteField(o + 14, 1, tr("Batteria", "Battery"), "$battery %", tr("Percentuale di carica.", "Charge percentage."), Origin.MEASURED),
                ByteField(o + 15, 1, tr("Contatore", "Counter"), "${Bytes.u8(d, 15)}", tr("Aumenta a ogni nuova misura.", "Increases at every new measurement."), Origin.DECLARED),
                ByteField(o + 16, 1, "Flags", "0x%02X".format(Bytes.u8(d, 16)), tr("Stato di pulsante e soglie.", "State of the button and thresholds."), Origin.DECLARED),
            ),
            listOf(
                Measurement(tr("Temperatura", "Temperature"), temp, "°C", Origin.MEASURED, 2),
                Measurement(tr("Umidità", "Humidity"), hum, "%", Origin.MEASURED, 2),
                Measurement(tr("Batteria", "Battery"), battery.toDouble(), "%", Origin.MEASURED, 0),
                Measurement(tr("Tensione batteria", "Battery voltage"), mv / 1000.0, "V", Origin.MEASURED, 3),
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
                ByteField(o + 2, 2, "Frame control", "0x%04X".format(Bytes.u16le(d, 2)), tr("Bit che dichiarano quali parti seguono.", "Bits that state which parts follow."), Origin.SIMULATED),
                ByteField(o + 4, 2, tr("ID prodotto", "Product ID"), "0x%04X".format(Bytes.u16le(d, 4)), tr("Modello del dispositivo: qui è un segnaposto.", "Device model: here it is a placeholder."), Origin.SIMULATED),
                ByteField(o + 6, 6, "MAC", (6..11).joinToString(":") { Bytes.hex(d[it]) }, tr("Indirizzo fisso scritto nell'app.", "Fixed address written in the app."), Origin.SIMULATED),
                ByteField(o + 12, 1, tr("Oggetto", "Object"), "0x0D", tr("Temperatura.", "Temperature.")),
                ByteField(o + 13, 2, tr("Temperatura", "Temperature"), "$temp °C", tr("Gradi interi, byte meno significativo per primo.", "Whole degrees, least significant byte first."), Origin.MEASURED),
                ByteField(o + 15, 1, tr("Oggetto", "Object"), "0x06", tr("Umidità.", "Humidity.")),
                ByteField(o + 16, 2, tr("Umidità", "Humidity"), "%.1f %%".format(I18n.locale, hum), tr("0,1 % per unità. Il Flipper non ha un igrometro: valore inventato dall'app.", "0.1% per unit. The Flipper has no hygrometer: value made up by the app."), Origin.SIMULATED),
                ByteField(o + 18, 1, tr("Oggetto", "Object"), "0x0A", tr("Batteria.", "Battery.")),
                ByteField(o + 19, 1, tr("Batteria", "Battery"), "$battery %", tr("Percentuale di carica.", "Charge percentage."), Origin.MEASURED),
            ),
            listOf(
                Measurement(tr("Temperatura", "Temperature"), temp.toDouble(), "°C", Origin.MEASURED, 0),
                Measurement(tr("Umidità", "Humidity"), hum, "%", Origin.SIMULATED, 1),
                Measurement(tr("Batteria", "Battery"), battery.toDouble(), "%", Origin.MEASURED, 0),
            ),
            listOf(tr("Struttura semplificata dall'app Flipper: mancano il contatore e gli oggetti a 16 bit del vero MiBeacon.", "Structure simplified by the Flipper app: the counter and the 16-bit objects of the real MiBeacon are missing.")), true,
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
                ByteField(o + 2, 1, tr("Versione", "Version"), "2", tr("Versione del formato di advertising.", "Version of the advertising format.")),
                ByteField(o + 3, 2, "Hardware", "0x%04X".format(Bytes.u16le(d, 3)), tr("Tipo di etichetta elettronica.", "Type of electronic label."), sim),
                ByteField(o + 5, 2, "Firmware", "0x%04X".format(Bytes.u16le(d, 5)), tr("Versione del firmware.", "Firmware version."), sim),
                ByteField(o + 7, 2, tr("Funzioni", "Capabilities"), "0x%04X".format(Bytes.u16le(d, 7)), tr("Funzioni disponibili.", "Available capabilities."), sim),
                ByteField(o + 9, 2, tr("Tensione batteria", "Battery voltage"), "$mv mV", tr("Un'unità vale 1 mV.", "One unit is 1 mV."), Origin.MEASURED),
                ByteField(o + 11, 1, tr("Temperatura", "Temperature"), "$temp °C", tr("Gradi interi con segno.", "Signed whole degrees."), Origin.MEASURED),
                ByteField(o + 12, 1, tr("Contatore", "Counter"), "${Bytes.u8(d, 12)}", tr("Aumenta a ogni aggiornamento.", "Increases at every update."), sim),
            ),
            listOf(
                Measurement(tr("Tensione batteria", "Battery voltage"), mv / 1000.0, "V", Origin.MEASURED, 3),
                Measurement(tr("Temperatura", "Temperature"), temp.toDouble(), "°C", Origin.MEASURED, 0),
            ),
            emptyList(), flipperName,
        )
    }

    /** Distance estimated with the log-distance model from the power value at 1 m. */
    fun estimateDistance(rssi: Double, powerAt1m: Double, exponent: Double = 2.0): Double = 10.0.pow((powerAt1m - rssi) / (10 * exponent))
}
