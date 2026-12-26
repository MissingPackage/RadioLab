package app.radiolab.ui

import androidx.compose.runtime.staticCompositionLocalOf
import app.radiolab.core.ble.BeaconFormat
import app.radiolab.core.ble.BeaconValues
import app.radiolab.core.ble.DecodedBeacon
import app.radiolab.core.gatt.DeviceSpec
import kotlinx.coroutines.flow.StateFlow

/*
 * Boundary between UI and Android: screens only know these interfaces, never the
 * Bluetooth or Room classes. This way they can also be tried without a phone.
 */

enum class LogKind { INFO, IN, OUT, ERROR }

class LogEntry(val timeMillis: Long, val kind: LogKind, val text: String)

enum class RadioReadiness { READY, UNSUPPORTED, MISSING_PERMISSION, BLUETOOTH_OFF, LOCATION_OFF }

/** An advertising packet that was really received. */
class ReceivedPacket(
    val timeMillis: Long,
    /** null when the controller reports 127, i.e. "not available". */
    val rssi: Int?,
    val raw: ByteArray,
)

class SeenDevice(
    val address: String,
    val name: String?,
    /** Latest valid RSSI. */
    val rssi: Int?,
    val lastSeenMillis: Long,
    val packetCount: Int,
    val connectable: Boolean,
    val raw: ByteArray,
    val beacon: DecodedBeacon?,
    /** Oldest to newest. */
    val history: List<ReceivedPacket>,
) {
    val fromFlipper: Boolean get() = beacon?.fromFlipper == true
}

class ScanState(val readiness: RadioReadiness, val scanning: Boolean, val error: String? = null)

interface ScannerService {
    val state: StateFlow<ScanState>
    val devices: StateFlow<List<SeenDevice>>
    fun start()
    fun stop()
    fun clear()
    /** Asks for missing permissions or switches. */
    fun resolve()
}

class GattCharacteristic(
    val id: Int,
    val uuid: String,
    val canRead: Boolean,
    val canWrite: Boolean,
    val canNotify: Boolean,
    val value: ByteArray?,
    val notifying: Boolean,
)

class GattService(val uuid: String, val characteristics: List<GattCharacteristic>)

enum class ConnectionPhase { IDLE, CONNECTING, DISCOVERING, CONNECTED, DISCONNECTING }

class GattState(
    val phase: ConnectionPhase = ConnectionPhase.IDLE,
    val address: String? = null,
    val services: List<GattService> = emptyList(),
    val mtu: Int = 23,
    val rssi: Int? = null,
    val error: String? = null,
)

interface GattClientService {
    val state: StateFlow<GattState>
    val log: StateFlow<List<LogEntry>>
    fun connect(address: String)
    fun disconnect()
    fun read(id: Int)
    fun write(id: Int, data: ByteArray)
    fun setNotify(id: Int, enabled: Boolean)
}

enum class AdvertisePower(val label: String) { LOW("Bassa"), MEDIUM("Media"), HIGH("Alta") }

data class AdvertiseOptions(val intervalMillis: Int = 250, val power: AdvertisePower = AdvertisePower.MEDIUM, val includeName: Boolean = false)

class PeripheralState(
    val readiness: RadioReadiness,
    val running: Boolean = false,
    val title: String? = null,
    val centrals: List<String> = emptyList(),
    val values: Map<String, ByteArray> = emptyMap(),
    val subscribers: Map<String, Int> = emptyMap(),
    val error: String? = null,
)

interface PeripheralService {
    val state: StateFlow<PeripheralState>
    val log: StateFlow<List<LogEntry>>
    fun start(spec: DeviceSpec, options: AdvertiseOptions)
    fun startBeacon(format: BeaconFormat, values: BeaconValues, options: AdvertiseOptions)
    fun stop()
    fun setValue(key: String, data: ByteArray)
    fun resolve()
}

class ExperimentRecord(
    val id: Long, val createdMillis: Long, val kind: String, val title: String, val summary: String,
    val measured: Boolean, val parameters: String, val csv: String,
)

interface ExperimentService {
    val all: StateFlow<List<ExperimentRecord>>
    val completedLessons: StateFlow<Set<String>>
    fun save(kind: String, title: String, summary: String, measured: Boolean, parameters: Map<String, Any?>, csv: String)
    fun delete(id: Long)
    fun setLessonCompleted(lesson: String, completed: Boolean)
}

class ImportedFile(val name: String, val text: String)

interface FileService {
    /** Lets the user choose where to save. */
    fun export(fileName: String, mime: String, content: String)
    fun pickSub()
    /** File picked or shared by another app, until it is consumed. */
    val imported: StateFlow<ImportedFile?>
    fun consumeImported()
    /** Short message about the latest save. */
    val message: StateFlow<String?>
    fun consumeMessage()
}

class Services(
    val scanner: ScannerService,
    val gatt: GattClientService,
    val peripheral: PeripheralService,
    val experiments: ExperimentService,
    val files: FileService,
)

val LocalServices = staticCompositionLocalOf<Services> { error("Servizi non disponibili") }
