package app.radiolab.core.ble

/** Where a device name comes from, from the most to the least direct source. */
enum class NameSource(val label: String) {
    COMPLETE("nome completo annunciato"),
    SHORTENED("nome abbreviato annunciato"),
    CACHED("memoria di Android"),
    ALIAS("alias scelto da te"),
    UNKNOWN("nessun nome"),
}

data class ResolvedName(val text: String, val source: NameSource)

object NameResolver {
    const val UNKNOWN = "Dispositivo sconosciuto"

    fun resolve(complete: String?, shortened: String?, cached: String?, alias: String?): ResolvedName {
        for ((text, source) in listOf(complete to NameSource.COMPLETE, shortened to NameSource.SHORTENED, cached to NameSource.CACHED, alias to NameSource.ALIAS)) {
            if (!text.isNullOrBlank()) return ResolvedName(text.trim(), source)
        }
        return ResolvedName(UNKNOWN, NameSource.UNKNOWN)
    }
}

/** What the address says about itself. Random subtypes are encoded in the two most significant bits. */
enum class AddressKind(val label: String, val explanation: String) {
    PUBLIC("pubblico", "Assegnato dal produttore: non cambia."),
    STATIC("casuale statico", "Scelto dal dispositivo: di solito cambia solo a un riavvio."),
    RESOLVABLE("privato risolvibile", "Cambia ogni pochi minuti. Solo chi è abbinato può riconoscere il dispositivo."),
    NON_RESOLVABLE("privato non risolvibile", "Cambia spesso e non permette di riconoscere il dispositivo."),
    UNKNOWN("non indicato da Android", "Solo da Android 15 un'app può sapere se l'indirizzo è pubblico o casuale.");

    companion object {
        /** [random] is null when the system does not say whether the address is random. */
        fun of(address: String, random: Boolean?): AddressKind = when (random) {
            null -> UNKNOWN
            false -> PUBLIC
            true -> when (address.take(2).toIntOrNull(16)?.shr(6)) {
                3 -> STATIC
                1 -> RESOLVABLE
                0 -> NON_RESOLVABLE
                else -> UNKNOWN
            }
        }
    }
}

/** Free-text search over device names and service UUIDs. */
class DeviceQuery(text: String) {
    private val needle = text.trim().lowercase()
    val isEmpty: Boolean get() = needle.isEmpty()

    fun matches(names: List<String?>, serviceUuids: List<String>): Boolean {
        if (isEmpty || names.any { it != null && needle in it.lowercase() }) return true
        val hex = needle.removePrefix("0x")
        // Fewer than four digits would match almost every 128-bit UUID.
        val searchable = hex.length >= 4 && hex.all { it == '-' || it.digitToIntOrNull(16) != null }
        return serviceUuids.any { u ->
            (searchable && hex in KnownUuids.compact(u).lowercase().removePrefix("0x")) || KnownUuids.describe(u)?.lowercase()?.contains(needle) == true || u.lowercase() == needle
        }
    }
}

/**
 * In its ordinary Bluetooth mode the Flipper firmware advertises a 16-bit service equal to 0x3080 plus
 * the hardware colour code (0 to 3): see serial_profile.c in flipperdevices/flipperzero-firmware.
 * The number is not reserved to anyone, so a match is a hint, not a proof.
 */
object FlipperFirmware {
    private val SERVICES = (0x3080..0x3083).map { KnownUuids.full(it) }

    fun advertisedBy(packet: AdPacket): Boolean = packet.serviceUuids.any { it in SERVICES }
}
