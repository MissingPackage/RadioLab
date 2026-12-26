package app.radiolab.core.ble

object Rssi {
    /** Value Bluetooth controllers use to report "RSSI not available". */
    const val UNAVAILABLE = 127

    fun orNull(rssi: Int): Int? = if (rssi == UNAVAILABLE) null else rssi
}

/** Full description of a packet: generic structures, refined by the recognised format. */
object PacketExplainer {
    fun fields(raw: ByteArray): List<ByteField> {
        val packet = AdParser.parse(raw)
        val generic = AdParser.describe(packet)
        val known = BeaconDecoder.decode(packet)?.fields.orEmpty()
        if (known.isEmpty()) return generic
        // A generic field gives way to more precise ones that cover it.
        return (generic.filter { g -> known.none { it.offset < g.offset + g.length && g.offset < it.offset + it.length } } + known).sortedBy { it.offset }
    }
}

/** Field whose content changes between packets; null if the field is missing from one of them. */
class FieldChange(val name: String, val before: String?, val after: String?, val offset: Int, val length: Int)

/**
 * Positional comparison of two packets. If the structure is the same, fields are compared pairwise
 * in the order received, so two fields with the same identifier stay distinct.
 */
class PacketDiff private constructor(
    val before: List<ByteField>,
    val after: List<ByteField>,
    /** Positions that differ, including those present in only one packet. */
    val changedOffsets: Set<Int>,
    val sameLayout: Boolean,
    val changes: List<FieldChange>,
) {
    companion object {
        fun between(before: ByteArray, after: ByteArray): PacketDiff {
            val a = PacketExplainer.fields(before)
            val b = PacketExplainer.fields(after)
            val changed = (0 until maxOf(before.size, after.size)).filter { before.getOrNull(it) != after.getOrNull(it) }.toSet()
            val same = a.size == b.size && a.indices.all { a[it].name == b[it].name && a[it].offset == b[it].offset && a[it].length == b[it].length }
            fun touched(f: ByteField) = (f.offset until f.offset + f.length).any { it in changed }
            val changes = if (same) a.indices.filter { touched(b[it]) }.map { FieldChange(b[it].name, a[it].value, b[it].value, b[it].offset, b[it].length) }
            else a.filter(::touched).map { FieldChange(it.name, it.value, null, it.offset, it.length) } +
                b.filter(::touched).map { FieldChange(it.name, null, it.value, it.offset, it.length) }
            return PacketDiff(a, b, changed, same, changes)
        }
    }
}
