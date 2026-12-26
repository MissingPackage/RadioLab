package app.radiolab.ui

import androidx.compose.runtime.staticCompositionLocalOf
import app.radiolab.core.Language
import app.radiolab.core.Tr
import app.radiolab.core.ble.AdPacket
import app.radiolab.core.ble.AdParser
import app.radiolab.core.ble.BeaconFormat
import app.radiolab.core.ble.BeaconValues
import app.radiolab.core.ble.DecodedBeacon
import app.radiolab.core.ble.NameResolver
import app.radiolab.core.ble.NameSource
import app.radiolab.core.ble.ResolvedName
import app.radiolab.core.ble.RssiSample
import app.radiolab.core.gatt.DeviceSpec
import app.radiolab.ui.code.CodeServices
import app.radiolab.ui.devices.ProgramGate
import app.radiolab.ui.flipper.FlipperDesk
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

/** Radio details of the latest packet. A null value is one Android did not report. */
class LinkInfo(
    /** true for the packets every Bluetooth version understands, false for the extended ones of Bluetooth 5. */
    val legacy: Boolean? = null,
    val primaryPhy: String? = null,
    val secondaryPhy: String? = null,
    val setId: Int? = null,
    /** Transmit power read from the header of extended packets, in dBm. */
    val headerTxPower: Int? = null,
    val periodicIntervalMillis: Double? = null,
    val truncated: Boolean = false,
    val randomAddress: Boolean? = null,
)

class SeenDevice(
    val address: String,
    /** Names found in the packets, and the one Android remembers for this address. */
    val completeName: String?,
    val shortName: String?,
    val cachedName: String?,
    /** Latest valid RSSI. */
    val rssi: Int?,
    val firstSeenMillis: Long,
    val lastSeenMillis: Long,
    val packetCount: Int,
    val connectable: Boolean,
    val raw: ByteArray,
    val beacon: DecodedBeacon?,
    /** Oldest to newest. */
    val history: List<ReceivedPacket>,
    val link: LinkInfo = LinkInfo(),
) {
    /** Best name without the user's alias. */
    val name: String? get() = resolveName(null).takeIf { it.source != NameSource.UNKNOWN }?.text
    val packet: AdPacket by lazy { AdParser.parse(raw) }
    val fromFlipper: Boolean get() = beacon?.fromFlipper == true

    fun resolveName(alias: String?): ResolvedName = NameResolver.resolve(completeName, shortName, cachedName, alias)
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

enum class AdvertisePower(label: Tr) {
    LOW(Tr("Bassa", "Low")), MEDIUM(Tr("Media", "Medium")), HIGH(Tr("Alta", "High"));

    val label: String by label
}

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

/** A device the user declared as their own, with every address it was seen using. */
class KnownDevice(val id: Long, val alias: String, val flipper: Boolean, val addresses: List<String>)

/** Registered devices, stored only on this phone. */
interface RegistryService {
    val devices: StateFlow<List<KnownDevice>>
    fun register(alias: String, flipper: Boolean, address: String)
    fun update(id: Long, alias: String, flipper: Boolean)
    /** An address belongs to one device at a time: linking it moves it. */
    fun link(id: Long, address: String)
    fun unlink(address: String)
    /** Also deletes the sessions measured on the device. */
    fun forget(id: Long)
}

/** RSSI samples of one device in one operating mode, taken at a known distance. */
class SessionRecord(
    val id: Long,
    val createdMillis: Long,
    val deviceId: Long,
    val label: String,
    val address: String,
    val distanceMeters: Double,
    val samples: List<RssiSample>,
    /** Conditions of the transmission, needed to judge whether two sessions are comparable. */
    val format: String?,
    val txPower: Int?,
    val legacy: Boolean?,
)

interface SessionService {
    val all: StateFlow<List<SessionRecord>>
    fun save(session: SessionRecord)
    fun delete(id: Long)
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
    val registry: RegistryService,
    val sessions: SessionService,
    val preferences: Preferences,
    val code: CodeServices,
    /** Questions of the running program. */
    val gate: ProgramGate = ProgramGate(),
    val flipper: FlipperDesk,
)

/** Small settings kept on the device: language, editor font size and the like. */
interface Preferences {
    fun get(key: String): String?
    fun set(key: String, value: String?)

    companion object { const val LANGUAGE = "language" }
}

/** Language in use and how to change it: the whole interface is rebuilt in the new one. */
class LanguageSwitch(val current: Language, val choose: (Language) -> Unit)

val LocalLanguage = staticCompositionLocalOf { LanguageSwitch(Language.ITALIAN) {} }

val LocalServices = staticCompositionLocalOf<Services> { error("Services not available") }
