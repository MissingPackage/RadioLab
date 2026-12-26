package app.radiolab.core.ble

import app.radiolab.core.I18n
import app.radiolab.core.Tr
import app.radiolab.core.tr

/** Origin of a value shown to the user. */
enum class Origin(label: Tr) {
    MEASURED(Tr("misurato", "measured")),
    SIMULATED(Tr("simulato", "simulated")),
    DECLARED(Tr("dichiarato", "declared"));

    val label: String by label
}

/** Run of bytes with a meaning of its own. [offset] is absolute within the packet. */
class ByteField(
    val offset: Int, val length: Int, val name: String, val value: String,
    val explanation: String, val origin: Origin? = null,
)

class Measurement(
    val name: String, val value: Double, val unit: String, val origin: Origin, val decimals: Int = 2,
) {
    val formatted: String
        get() = String.format(I18n.locale, "%.${decimals}f", value) + if (unit.isEmpty()) "" else " $unit"
}

/** AD structure: length, type and data. [offset] points to the length byte. */
class AdStructure(val offset: Int, val type: Int, val data: ByteArray) {
    val dataOffset: Int get() = offset + 2
    val typeName: String get() = AdTypes.name(type)
}

object AdTypes {
    const val FLAGS = 0x01
    const val SHORT_NAME = 0x08
    const val COMPLETE_NAME = 0x09
    const val TX_POWER = 0x0A
    const val SERVICE_DATA_16 = 0x16
    const val MANUFACTURER = 0xFF

    fun flagNames(flags: Int): List<String> =
        listOf("LE Limited Discoverable", "LE General Discoverable", tr("BR/EDR non supportato", "BR/EDR not supported"), tr("LE e BR/EDR insieme (controller)", "LE and BR/EDR together (controller)"), tr("LE e BR/EDR insieme (host)", "LE and BR/EDR together (host)"))
            .filterIndexed { i, _ -> (flags shr i) and 1 == 1 }

    fun name(type: Int): String = when (type) {
        0x01 -> "Flags"
        0x02 -> tr("UUID a 16 bit (elenco parziale)", "16-bit UUIDs (incomplete list)")
        0x03 -> tr("UUID a 16 bit (elenco completo)", "16-bit UUIDs (complete list)")
        0x04 -> tr("UUID a 32 bit (elenco parziale)", "32-bit UUIDs (incomplete list)")
        0x05 -> tr("UUID a 32 bit (elenco completo)", "32-bit UUIDs (complete list)")
        0x06 -> tr("UUID a 128 bit (elenco parziale)", "128-bit UUIDs (incomplete list)")
        0x07 -> tr("UUID a 128 bit (elenco completo)", "128-bit UUIDs (complete list)")
        0x08 -> tr("Nome abbreviato", "Shortened name")
        0x09 -> tr("Nome completo", "Complete name")
        0x0A -> tr("Potenza di trasmissione", "Transmission power")
        0x12 -> tr("Intervallo di connessione consigliato", "Suggested connection interval")
        0x14 -> tr("Servizi richiesti (16 bit)", "Requested services (16 bit)")
        0x15 -> tr("Servizi richiesti (128 bit)", "Requested services (128 bit)")
        0x16 -> tr("Dati di servizio (UUID a 16 bit)", "Service data (16-bit UUID)")
        0x19 -> tr("Aspetto del dispositivo", "Device appearance")
        0x1A -> tr("Intervallo di advertising", "Advertising interval")
        0x20 -> tr("Dati di servizio (UUID a 32 bit)", "Service data (32-bit UUID)")
        0x21 -> tr("Dati di servizio (UUID a 128 bit)", "Service data (128-bit UUID)")
        0x24 -> "URI"
        0x2D -> "Broadcast Name"
        0xFF -> tr("Dati del produttore", "Manufacturer data")
        else -> tr("Tipo 0x%02X", "Type 0x%02X").format(type)
    }
}

object Bytes {
    fun hex(b: Byte): String = "%02X".format(b.toInt() and 0xFF)
    fun hex(data: ByteArray, separator: String = " "): String = data.joinToString(separator) { hex(it) }
    fun binary(b: Byte): String = (b.toInt() and 0xFF).toString(2).padStart(8, '0')
    fun binary(data: ByteArray): String = data.joinToString(" ") { binary(it) }
    fun decimal(data: ByteArray): String = data.joinToString(" ") { (it.toInt() and 0xFF).toString() }

    /** Reads a hexadecimal string, ignoring spaces and separators. Returns null if it is not valid. */
    fun parseHex(text: String): ByteArray? {
        val clean = text.replace("0x", "", ignoreCase = true).filterNot { it.isWhitespace() || it in ":-,;" }
        if (clean.length % 2 != 0 || clean.any { it.digitToIntOrNull(16) == null }) return null
        return ByteArray(clean.length / 2) { clean.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }

    fun u8(d: ByteArray, i: Int): Int = d[i].toInt() and 0xFF
    fun u16le(d: ByteArray, i: Int): Int = u8(d, i) or (u8(d, i + 1) shl 8)
    fun u16be(d: ByteArray, i: Int): Int = (u8(d, i) shl 8) or u8(d, i + 1)
    fun s16le(d: ByteArray, i: Int): Int = u16le(d, i).toShort().toInt()
    fun s16be(d: ByteArray, i: Int): Int = u16be(d, i).toShort().toInt()
    fun u32le(d: ByteArray, i: Int): Long = unsignedLe(d, i, 4)
    fun u32be(d: ByteArray, i: Int): Long = (u16be(d, i).toLong() shl 16) or u16be(d, i + 2).toLong()

    fun unsignedLe(d: ByteArray, i: Int, n: Int): Long {
        var v = 0L
        for (k in n - 1 downTo 0) v = (v shl 8) or u8(d, i + k).toLong()
        return v
    }

    fun signedLe(d: ByteArray, i: Int, n: Int): Long {
        val shift = 64 - 8 * n
        return (unsignedLe(d, i, n) shl shift) shr shift
    }

    fun uuid(d: ByteArray, i: Int): String {
        val h = hex(d.copyOfRange(i, i + 16), "")
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}"
    }
}

enum class ServiceRole(label: Tr) {
    OFFERED(Tr("offerto", "offered")), DATA(Tr("dati nel pacchetto", "data in the packet")), REQUESTED(Tr("cercato", "requested"));

    val label: String by label
}

class ServiceRecord(val uuid: String, val role: ServiceRole)

/**
 * Manufacturer data. The company identifier is only what the transmitter declares: anyone can write
 * any number there, so it does not prove who made the device.
 */
class ManufacturerRecord(val companyId: Int, val data: ByteArray) {
    val company: String? get() = KnownUuids.company(companyId)
}

class AdPacket(val raw: ByteArray, val structures: List<AdStructure>, val error: String?) {
    val name: String? get() = completeName ?: shortName
    val completeName: String? get() = text(AdTypes.COMPLETE_NAME)
    val shortName: String? get() = text(AdTypes.SHORT_NAME)

    private fun text(type: Int): String? = structures.firstOrNull { it.type == type }?.let { String(it.data, Charsets.UTF_8).trimEnd('\u0000') }?.takeIf { it.isNotBlank() }

    /** Every service the packet mentions, with the reason why it appears. */
    val services: List<ServiceRecord>
        get() = structures.flatMap { s ->
            fun list(size: Int, role: ServiceRole) = (0 until s.data.size / size).map { ServiceRecord(uuidLe(s.data, it * size, size), role) }
            fun data(size: Int) = if (s.data.size < size) emptyList() else listOf(ServiceRecord(uuidLe(s.data, 0, size), ServiceRole.DATA))
            when (s.type) {
                0x02, 0x03 -> list(2, ServiceRole.OFFERED)
                0x04, 0x05 -> list(4, ServiceRole.OFFERED)
                0x06, 0x07 -> list(16, ServiceRole.OFFERED)
                0x14 -> list(2, ServiceRole.REQUESTED)
                0x15 -> list(16, ServiceRole.REQUESTED)
                0x1F -> list(4, ServiceRole.REQUESTED)
                0x16 -> data(2)
                0x20 -> data(4)
                0x21 -> data(16)
                else -> emptyList()
            }
        }

    /** Advertised service UUIDs, in full form. */
    val serviceUuids: List<String> get() = services.filter { it.role == ServiceRole.OFFERED }.map { it.uuid }

    val flags: Int? get() = structures.firstOrNull { it.type == AdTypes.FLAGS && it.data.isNotEmpty() }?.let { Bytes.u8(it.data, 0) }
    /** Power the transmitter claims, in dBm. */
    val txPower: Int? get() = structures.firstOrNull { it.type == AdTypes.TX_POWER && it.data.isNotEmpty() }?.data?.get(0)?.toInt()
    val manufacturers: List<ManufacturerRecord>
        get() = structures.filter { it.type == AdTypes.MANUFACTURER && it.data.size >= 2 }.map { ManufacturerRecord(Bytes.u16le(it.data, 0), it.data.copyOfRange(2, it.data.size)) }

    private fun uuidLe(d: ByteArray, from: Int, size: Int): String {
        val h = Bytes.hex(d.copyOfRange(from, from + size).reversedArray(), "").lowercase()
        return if (size == 16) "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}" else KnownUuids.full(h.toLong(16))
    }

    fun serviceData(uuid: Int): AdStructure? = structures.firstOrNull {
        it.type == AdTypes.SERVICE_DATA_16 && it.data.size >= 2 && Bytes.u16le(it.data, 0) == uuid
    }

    fun manufacturerData(company: Int): AdStructure? = structures.firstOrNull {
        it.type == AdTypes.MANUFACTURER && it.data.size >= 2 && Bytes.u16le(it.data, 0) == company
    }
}

object AdParser {
    /** Splits the packet into length–type–data structures. Trailing zero padding is ignored. */
    fun parse(raw: ByteArray): AdPacket {
        val out = ArrayList<AdStructure>()
        var i = 0
        var error: String? = null
        while (i < raw.size) {
            val length = Bytes.u8(raw, i)
            if (length == 0) break
            if (i + length >= raw.size) {
                error = tr("La struttura al byte $i dichiara $length byte, ma ne restano ${raw.size - i - 1}.", "The structure at byte $i declares $length bytes, but only ${raw.size - i - 1} are left.")
                break
            }
            out += AdStructure(i, Bytes.u8(raw, i + 1), raw.copyOfRange(i + 2, i + 1 + length))
            i += length + 1
        }
        return AdPacket(raw, out, error)
    }

    /** Byte-by-byte explanation of generic structures; known formats refine it. */
    fun describe(packet: AdPacket): List<ByteField> = packet.structures.flatMap { s ->
        listOf(
            ByteField(s.offset, 1, tr("Lunghezza", "Length"), tr("${s.data.size + 1} byte", "${s.data.size + 1} bytes"), tr("Quanti byte seguono in questa struttura, compreso quello del tipo.", "How many bytes follow in this structure, including the type one.")),
            ByteField(s.offset + 1, 1, tr("Tipo AD", "AD type"), s.typeName, tr("Dice come leggere i dati che seguono. I codici sono assegnati dal Bluetooth SIG.", "Tells how to read the data that follows. The codes are assigned by the Bluetooth SIG.")),
        ) + dataField(s)
    }

    private fun dataField(s: AdStructure): List<ByteField> {
        if (s.data.isEmpty()) return emptyList()
        val o = s.dataOffset
        return when (s.type) {
            AdTypes.FLAGS -> {
                val f = Bytes.u8(s.data, 0)
                val names = AdTypes.flagNames(f)
                listOf(ByteField(o, s.data.size, "Flags", "0x%02X".format(f), tr("Bit attivi: ", "Bits set: ") + names.joinToString().ifEmpty { tr("nessuno", "none") } + "."))
            }
            AdTypes.COMPLETE_NAME, AdTypes.SHORT_NAME ->
                listOf(ByteField(o, s.data.size, tr("Nome", "Name"), String(s.data, Charsets.UTF_8), tr("Nome del dispositivo in UTF-8, un byte per ogni carattere semplice.", "Device name in UTF-8, one byte per plain character.")))
            AdTypes.TX_POWER ->
                listOf(ByteField(o, 1, tr("Potenza TX", "TX power"), "${s.data[0]} dBm", tr("Potenza dichiarata dal trasmettitore, intero con segno.", "Power declared by the transmitter, signed integer.")))
            0x02, 0x03 -> (0 until s.data.size / 2).map {
                val u = Bytes.u16le(s.data, 2 * it)
                ByteField(o + 2 * it, 2, tr("UUID servizio", "Service UUID"), "0x%04X %s".format(u, KnownUuids.short(u) ?: "").trim(), tr("UUID a 16 bit, byte meno significativo per primo.", "16-bit UUID, least significant byte first."))
            }
            AdTypes.SERVICE_DATA_16 -> if (s.data.size < 2) emptyList() else {
                val u = Bytes.u16le(s.data, 0)
                listOfNotNull(
                    ByteField(o, 2, tr("UUID servizio", "Service UUID"), "0x%04X %s".format(u, KnownUuids.short(u) ?: "").trim(), tr("Identifica chi ha definito il formato dei dati. Byte meno significativo per primo.", "Identifies who defined the data format. Least significant byte first.")),
                    if (s.data.size > 2) ByteField(o + 2, s.data.size - 2, tr("Dati di servizio", "Service data"), tr("${s.data.size - 2} byte", "${s.data.size - 2} bytes"), tr("Contenuto definito dal servizio.", "Content defined by the service.")) else null,
                )
            }
            AdTypes.MANUFACTURER -> if (s.data.size < 2) emptyList() else {
                val c = Bytes.u16le(s.data, 0)
                listOfNotNull(
                    ByteField(o, 2, tr("ID azienda", "Company ID"), "0x%04X %s".format(c, KnownUuids.company(c) ?: "").trim(), tr("Codice assegnato dal Bluetooth SIG, byte meno significativo per primo.", "Code assigned by the Bluetooth SIG, least significant byte first.")),
                    if (s.data.size > 2) ByteField(o + 2, s.data.size - 2, tr("Dati proprietari", "Proprietary data"), tr("${s.data.size - 2} byte", "${s.data.size - 2} bytes"), tr("Il formato è deciso dal produttore e spesso non è documentato.", "The format is decided by the manufacturer and is often undocumented.")) else null,
                )
            }
            else -> listOf(ByteField(o, s.data.size, s.typeName, Bytes.hex(s.data), tr("Contenuto grezzo.", "Content")))
        }
    }
}

object KnownUuids {
    // Tables from the bluetooth-numbers project (MIT); the names below take precedence.
    private val services by lazy { table("services.tsv") }
    private val companies by lazy { table("companies.tsv") }

    private fun table(name: String): Map<Int, String> = KnownUuids::class.java.getResourceAsStream("/app/radiolab/core/ble/$name")!!
        .bufferedReader().useLines { lines -> lines.associate { it.substringBefore('\t').toInt(16) to it.substringAfter('\t') } }

    fun short(uuid: Int): String? = when (uuid) {
        0x1800 -> "Generic Access"
        0x1801 -> "Generic Attribute"
        0x180A -> "Device Information"
        0x180D -> "Heart Rate"
        0x180F -> "Battery"
        0x1812 -> "HID"
        0x181A -> "Environmental Sensing"
        0x181C -> tr("User Data (usato da BTHome V1)", "User Data (used by BTHome V1)")
        0xFCD2 -> "BTHome V2"
        0xFE95 -> "Xiaomi"
        0xFEAA -> "Eddystone"
        0xFD6F -> "Exposure Notification"
        0xFEF3, 0xFE2C -> "Google"
        0x2A00 -> "Device Name"
        0x2A01 -> "Appearance"
        0x2A04 -> "Connection Parameters"
        0x2A05 -> "Service Changed"
        0x2A19 -> "Battery Level"
        0x2A24 -> "Model Number"
        0x2A25 -> "Serial Number"
        0x2A26 -> "Firmware Revision"
        0x2A27 -> "Hardware Revision"
        0x2A28 -> "Software Revision"
        0x2A29 -> "Manufacturer Name"
        0x2A6D -> "Pressure"
        0x2A6E -> "Temperature"
        0x2A6F -> "Humidity"
        0x2901 -> "Characteristic User Description"
        0x2902 -> "Client Characteristic Configuration (CCCD)"
        else -> services[uuid]
    }

    fun company(id: Int): String? = when (id) {
        0x0006 -> "Microsoft"
        0x004C -> "Apple"
        0x0059 -> "Nordic Semiconductor"
        0x0075 -> "Samsung"
        0x00E0 -> "Google"
        0x02E5 -> "Espressif"
        0x1337 -> tr("OpenEPaperLink (non ufficiale)", "OpenEPaperLink (unofficial)")
        0xFFFF -> tr("Uso interno / prove", "Internal use / tests")
        else -> companies[id]
    }

    private const val BASE = "-0000-1000-8000-00805f9b34fb"

    fun full(uuid: Int): String = full(uuid.toLong())
    fun full(uuid: Long): String = "%08x".format(uuid) + BASE

    /** Short form such as 0x180F when the UUID derives from the Bluetooth base, otherwise the full one. */
    fun compact(uuid: String): String {
        val u = uuid.lowercase()
        return if (!u.endsWith(BASE)) u else "0x" + u.substring(0, 8).trimStart('0').padStart(4, '0').uppercase()
    }

    /** Readable name of a 128-bit UUID, if it is a known one. */
    fun describe(uuid: String): String? {
        val u = uuid.lowercase()
        if (u.length == 36 && u.endsWith(BASE) && u.startsWith("0000")) return short(u.substring(4, 8).toInt(16))
        return null
    }
}
