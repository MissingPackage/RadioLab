package app.radiolab.core.ble

/**
 * Reproduces byte by byte the packets of the BLE Beacon 1.1 app for Flipper Zero.
 * Used by the tests and the demo mode: in the app these packets are always labelled as simulated.
 */
object FlipperPackets {
    class Telemetry(
        val batteryPercent: Int = 87, val voltageMv: Int = 4102, val currentMa: Int = 23,
        val batteryCentiC: Int = 2743, val chargerCentiC: Int = 2900,
        val count: Long = 42, val uptime: Long = 84,
    ) {
        val humidityCenti: Int get() = 4200 + ((count - 1) * 37 % 601).toInt()
    }

    private val MAC = byteArrayOf(0x6C, 0x45, 0x23, 0x01, 0x89.toByte(), 0xC0.toByte())
    private val FLAGS = byteArrayOf(2, 1, 6)

    private fun le(v: Long, n: Int) = ByteArray(n) { (v shr (8 * it)).toByte() }
    private fun le16(v: Int) = le(v.toLong(), 2)
    private fun name(s: String) = byteArrayOf((s.length + 1).toByte(), 0x09) + s.toByteArray(Charsets.US_ASCII)
    private fun service(uuid: Int, body: ByteArray) = byteArrayOf((body.size + 3).toByte(), 0x16) + le16(uuid) + body

    fun bthome(v2: Boolean, t: Telemetry = Telemetry()): ByteArray = FLAGS +
        service(
            if (v2) 0xFCD2 else 0x181C,
            (if (v2) byteArrayOf(0x40) else ByteArray(0)) +
                byteArrayOf(0x01, t.batteryPercent.toByte(), 0x0C) + le16(t.voltageMv) + byteArrayOf(0x43) + le16(t.currentMa) +
                byteArrayOf(0x02) + le16(t.batteryCentiC) + byteArrayOf(0x02) + le16(t.chargerCentiC),
        ) + name(if (v2) "FZ BTH2" else "FZ BTH1")

    fun iBeacon(withName: Boolean): ByteArray = (if (withName) ByteArray(0) else FLAGS) +
        byteArrayOf(0x1A, 0xFF.toByte(), 0x4C, 0x00, 0x02, 0x15) + Bytes.parseHex(BeaconDecoder.FLIPPER_IBEACON_UUID)!! +
        le16(0xFACA) + le16(0xDEFA) + byteArrayOf(-59) + (if (withName) name("FZ") else ByteArray(0))

    fun eddystone(t: Telemetry = Telemetry()): ByteArray = FLAGS +
        service(0xFEAA, byteArrayOf(0x20, 0x00) + le16(t.voltageMv) + le16((t.batteryCentiC / 100) shl 8) + le(t.count, 4) + le(t.uptime, 4)) + name("FZ EDDY")

    fun atc(t: Telemetry = Telemetry()): ByteArray = FLAGS +
        service(0x181A, MAC + le16(t.batteryCentiC / 10) + byteArrayOf((t.humidityCenti / 100).toByte(), t.batteryPercent.toByte()) + le16(t.voltageMv) + byteArrayOf(t.count.toByte())) + name("FZ ATC")

    fun miBeacon(t: Telemetry = Telemetry()): ByteArray = FLAGS +
        service(
            0xFE95,
            le16(0x3040) + le16(0x1F8A) + MAC + byteArrayOf(0x0D) + le16(t.batteryCentiC / 100) + byteArrayOf(0x06) + le16(t.humidityCenti / 10) + byteArrayOf(0x0A, t.batteryPercent.toByte()),
        ) + name("FZMI")

    fun oepl(t: Telemetry = Telemetry()): ByteArray = FLAGS +
        byteArrayOf(0x0E, 0xFF.toByte(), 0x37, 0x13, 0x02) + le16(0) + le16(0x0100) + le16(0) + le16(t.voltageMv) +
        byteArrayOf((t.batteryCentiC / 100).toByte(), t.count.toByte()) + name("FZ OEPL")

    fun all(t: Telemetry = Telemetry()): List<Pair<String, ByteArray>> = listOf(
        "BTHome V2" to bthome(true, t), "BTHome V1" to bthome(false, t), "iBeacon" to iBeacon(false), "iBeacon FZ" to iBeacon(true),
        "Eddystone TLM" to eddystone(t), "ATC1441" to atc(t), "MiBeacon" to miBeacon(t), "OEPL" to oepl(t),
    )
}
