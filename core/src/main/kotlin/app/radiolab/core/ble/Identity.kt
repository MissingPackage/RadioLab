package app.radiolab.core.ble

import app.radiolab.core.Tr
import app.radiolab.core.tr

/** Where a device name comes from, from the most to the least direct source. */
enum class NameSource(label: Tr) {
    COMPLETE(Tr("nome completo annunciato", "complete name advertised")),
    SHORTENED(Tr("nome abbreviato annunciato", "shortened name advertised")),
    CACHED(Tr("memoria di Android", "Android's memory")),
    ALIAS(Tr("alias scelto da te", "alias chosen by you")),
    UNKNOWN(Tr("nessun nome", "no name"));

    val label: String by label
}

data class ResolvedName(val text: String, val source: NameSource)

object NameResolver {
    val UNKNOWN: String by Tr("Dispositivo sconosciuto", "Unknown device")

    fun resolve(complete: String?, shortened: String?, cached: String?, alias: String?): ResolvedName {
        for ((text, source) in listOf(complete to NameSource.COMPLETE, shortened to NameSource.SHORTENED, cached to NameSource.CACHED, alias to NameSource.ALIAS)) {
            if (!text.isNullOrBlank()) return ResolvedName(text.trim(), source)
        }
        return ResolvedName(UNKNOWN, NameSource.UNKNOWN)
    }
}

/** What the address says about itself. Random subtypes are encoded in the two most significant bits. */
enum class AddressKind(label: Tr, explanation: Tr) {
    PUBLIC(Tr("pubblico", "public"), Tr("Assegnato dal produttore: non cambia.", "Assigned by the manufacturer: it does not change.")),
    STATIC(Tr("casuale statico", "random static"), Tr("Scelto dal dispositivo: di solito cambia solo a un riavvio.", "Chosen by the device: it usually changes only on a restart.")),
    RESOLVABLE(Tr("privato risolvibile", "resolvable private"), Tr("Cambia ogni pochi minuti. Solo chi è abbinato può riconoscere il dispositivo.", "Changes every few minutes. Only a paired device can recognise it.")),
    NON_RESOLVABLE(Tr("privato non risolvibile", "non-resolvable private"), Tr("Cambia spesso e non permette di riconoscere il dispositivo.", "Changes often and does not allow recognising the device.")),
    UNKNOWN(Tr("non indicato da Android", "not stated by Android"), Tr("Solo da Android 15 un'app può sapere se l'indirizzo è pubblico o casuale.", "Only from Android 15 can an app know whether the address is public or random."));

    val label: String by label
    val explanation: String by explanation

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
