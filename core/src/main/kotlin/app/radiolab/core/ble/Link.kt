package app.radiolab.core.ble

/** What went wrong on a Bluetooth link. The [code] is stable, the message is for people. */
class LinkException(message: String, val code: String) : Exception(message) {
    companion object {
        const val LOST = "connection_lost"
        const val TIMEOUT = "timeout"
        const val REFUSED = "refused"
        const val NOT_FOUND = "not_found"
        const val NOT_READY = "not_ready"
    }
}

class RemoteCharacteristic(
    val id: Int,
    val service: String,
    val uuid: String,
    val read: Boolean = false,
    /** With an answer from the device. */
    val write: Boolean = false,
    val writeWithoutResponse: Boolean = false,
    val notify: Boolean = false,
    /** Like a notification, but the device waits for the phone to confirm each one. */
    val indicate: Boolean = false,
)

/**
 * A connection to one device. Functions wait for their result and must not be called from the
 * main thread; listeners are called on a thread of the radio and must return quickly.
 */
interface BleConnection {
    val address: String
    val characteristics: List<RemoteCharacteristic>

    /** Largest packet of the attribute protocol, 3 bytes of which are its header. */
    val mtu: Int
    val open: Boolean

    fun read(id: Int): ByteArray
    fun write(id: Int, data: ByteArray, response: Boolean)

    /** Notifications or indications, whichever the characteristic offers; null ends them. */
    fun subscribe(id: Int, listener: ((data: ByteArray, timeMillis: Long) -> Unit)?)
    fun rssi(): Int?

    /** Each listener is called once, with the reason, when the link ends for any cause: at once if it has already ended. */
    fun onClosed(listener: (String) -> Unit)
    fun close()

    fun find(service: String, characteristic: String): RemoteCharacteristic? {
        val s = Uuids.full(service)
        val c = Uuids.full(characteristic)
        return characteristics.firstOrNull { it.uuid.equals(c, true) && it.service.equals(s, true) }
    }
}

object Uuids {
    private val SHORT = Regex("(0[xX])?([0-9a-fA-F]{4}|[0-9a-fA-F]{8})")

    /** Full form of a UUID given in 16, 32 or 128 bits. */
    fun full(uuid: String): String {
        val m = SHORT.matchEntire(uuid.trim()) ?: return uuid.trim().lowercase()
        return m.groupValues[2].lowercase().padStart(8, '0') + "-0000-1000-8000-00805f9b34fb"
    }
}
