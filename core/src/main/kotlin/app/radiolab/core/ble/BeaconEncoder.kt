package app.radiolab.core.ble

import app.radiolab.core.tr
import kotlin.math.roundToInt

/** Data to transmit as a beacon, following the public specifications. */
data class BeaconValues(
    val temperature: Double = 21.5,
    val humidity: Double = 45.0,
    val batteryPercent: Int = 90,
    val batteryMillivolt: Int = 3000,
    val counter: Long = 0,
    val uptimeSeconds: Double = 0.0,
)

/** Content of a "service data" or "manufacturer data" structure. */
class BeaconPayload(val serviceUuid: Int?, val companyId: Int?, val data: ByteArray) {
    /** Whole packet as a scanner would see it, with the leading flags. */
    fun toAdvertisement(flags: Boolean = true): ByteArray {
        val id = serviceUuid ?: companyId ?: 0
        val head = if (flags) byteArrayOf(2, 1, 6) else ByteArray(0)
        val type = if (serviceUuid != null) 0x16 else 0xFF
        return head + byteArrayOf((data.size + 3).toByte(), type.toByte(), id.toByte(), (id shr 8).toByte()) + data
    }
}

object BeaconEncoder {
    /** RadioLab's test UUID, generated at random. */
    const val EDUCATIONAL_UUID = "7E57AB1E-0B5E-4A11-9C0D-5261644C6162"
    private val MAC = byteArrayOf(0x02, 0x52, 0x4C, 0x00, 0x00, 0x01)

    val SUPPORTED = listOf(BeaconFormat.BTHOME_V2, BeaconFormat.BTHOME_V1, BeaconFormat.IBEACON, BeaconFormat.EDDYSTONE_TLM, BeaconFormat.ATC1441)

    private fun le(v: Int, n: Int) = ByteArray(n) { (v shr (8 * it)).toByte() }
    private fun be(v: Long, n: Int) = ByteArray(n) { (v shr (8 * (n - 1 - it))).toByte() }

    fun encode(format: BeaconFormat, v: BeaconValues): BeaconPayload {
        val t = (v.temperature * 100).roundToInt()
        val h = (v.humidity * 100).roundToInt()
        return when (format) {
            BeaconFormat.BTHOME_V2 -> BeaconPayload(
                0xFCD2, null,
                byteArrayOf(0x40, 0x00, v.counter.toByte(), 0x01, v.batteryPercent.toByte()) +
                    byteArrayOf(0x02) + le(t, 2) + byteArrayOf(0x03) + le(h, 2) + byteArrayOf(0x0C) + le(v.batteryMillivolt, 2),
            )
            BeaconFormat.BTHOME_V1 -> BeaconPayload(
                0x181C, null,
                byteArrayOf(0x02, 0x00, v.counter.toByte(), 0x02, 0x01, v.batteryPercent.toByte()) +
                    byteArrayOf(0x23, 0x02) + le(t, 2) + byteArrayOf(0x03, 0x03) + le(h, 2),
            )
            BeaconFormat.IBEACON -> BeaconPayload(
                null, 0x004C,
                byteArrayOf(0x02, 0x15) + Bytes.parseHex(EDUCATIONAL_UUID)!! + be(1, 2) + be(v.counter and 0xFFFF, 2) + byteArrayOf(-59),
            )
            BeaconFormat.EDDYSTONE_TLM -> BeaconPayload(
                0xFEAA, null,
                byteArrayOf(0x20, 0x00) + be(v.batteryMillivolt.toLong(), 2) + be((v.temperature * 256).roundToInt().toLong(), 2) +
                    be(v.counter, 4) + be((v.uptimeSeconds * 10).toLong(), 4),
            )
            BeaconFormat.ATC1441 -> BeaconPayload(
                0x181A, null,
                MAC + be((v.temperature * 10).roundToInt().toLong(), 2) + byteArrayOf(v.humidity.roundToInt().toByte(), v.batteryPercent.toByte()) +
                    be(v.batteryMillivolt.toLong(), 2) + byteArrayOf(v.counter.toByte()),
            )
            else -> throw IllegalArgumentException(tr("Formato non trasmissibile: ${format.label}", "Format that cannot be transmitted: ${format.label}"))
        }
    }
}
