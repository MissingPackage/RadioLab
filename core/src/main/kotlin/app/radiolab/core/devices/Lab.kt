package app.radiolab.core.devices

import app.radiolab.core.ble.BleConnection
import app.radiolab.core.ble.LinkException

/*
 * What programs may ask of the phone. The app implements these interfaces with Android; the
 * tests with simulated devices.
 */

/** An advertising packet received from [address]. [name] is the best one known for the device so far. */
class Advertisement(
    val address: String,
    val name: String?,
    /** null if the radio reports it as not available. */
    val rssi: Int?,
    val timeMillis: Long,
    val connectable: Boolean,
    val raw: ByteArray,
)

/** A device that the user has declared as their own, with the addresses it uses. */
class OwnDevice(val alias: String, val flipper: Boolean, val addresses: List<String>)

interface LabRadio {
    /** Latest packet of each device heard since the app started, with the last power that was measured. */
    val heard: List<Advertisement>
    val own: List<OwnDevice>

    /**
     * Listens until the result is closed. [onStopped] is called if the reception ends before, with
     * the reason. Throws a [LinkException] if the radio is not ready.
     */
    fun listen(onPacket: (Advertisement) -> Unit, onStopped: (String) -> Unit): AutoCloseable

    /** Waits for the connection and for the list of services. With [pair] it also waits until the two devices are paired. */
    fun connect(address: String, pair: Boolean, timeoutSeconds: Int): BleConnection
}

enum class AccessKind {
    /** Connecting to a device that the user has not registered as their own. */
    CONNECT,

    /** Writing to a characteristic. */
    WRITE,

    /** Creating files and folders on a Flipper. */
    CREATE,

    /** Replacing, renaming or deleting something that was already on the Flipper. */
    REPLACE,
    DELETE,

    /** Starting an app or a script on the Flipper. */
    START,
}

/** Something a program wants to do to a device. [detail] is a path, a characteristic or the name of an app. */
class AccessRequest(val kind: AccessKind, val device: String, val address: String, val detail: String)

/** Asks the person holding the phone. Functions wait for the answer and may be interrupted. */
interface UserGate {
    fun allow(request: AccessRequest): Boolean

    /** Address of the device picked in a list, null if none was. */
    fun choose(flippersOnly: Boolean): String?
}

/** Saved measurements, as columns of text and numbers. */
class SavedData(
    val id: String,
    val kind: String,
    val title: String,
    val summary: String,
    val createdMillis: Long,
    /** true if the numbers come from a radio, false if they were computed or simulated. */
    val measured: Boolean,
    /** JSON object. */
    val parameters: String,
    val csv: String,
)

interface LabArchive {
    val all: List<SavedData>
    fun save(title: String, summary: String, measured: Boolean, parameters: Map<String, Any?>, csv: String)
}
