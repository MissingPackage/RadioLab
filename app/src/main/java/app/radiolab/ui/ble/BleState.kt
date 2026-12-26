package app.radiolab.ui.ble

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.radiolab.core.Tr
import app.radiolab.core.ble.BeaconFormat
import app.radiolab.core.ble.BeaconValues
import app.radiolab.core.gatt.DeviceSpec
import app.radiolab.core.gatt.SeriesKind
import app.radiolab.core.gatt.VirtualDevices
import app.radiolab.ui.AdvertiseOptions

enum class BleTool(label: Tr) {
    SCANNER(Tr("Scanner")), PACKETS(Tr("Pacchetti", "Packets")), EXPERIMENTS(Tr("Esperimenti", "Experiments")), FLIPPER(Tr("Flipper")), PERIPHERAL(Tr("Periferica virtuale", "Virtual peripheral")), GUIDE(Tr("Guida e limiti", "Guide and limits"));

    val label: String by label
}

enum class DeviceFilter(label: Tr) {
    ALL(Tr("Tutti", "All")), FLIPPER_BEACON(Tr("Flipper BLE Beacon")), MY_FLIPPERS(Tr("I miei Flipper", "My Flippers")), BEACON(Tr("Tutti i beacon", "All beacons"));

    val label: String by label
}

enum class SortBy(label: Tr) {
    DEFAULT(Tr("Prima i Flipper", "Flippers first")), RSSI(Tr("RSSI")), NAME(Tr("Nome", "Name")), PACKETS(Tr("Pacchetti", "Packets")), LAST_SEEN(Tr("Ultimo ricevuto", "Last received"));

    val label: String by label
}

enum class ByteBase(label: Tr) {
    HEX(Tr("Hex")), BIN(Tr("Binario", "Binary")), DEC(Tr("Decimale", "Decimal"));

    val label: String by label
}

data class SeriesSettings(val kind: SeriesKind, val center: Double, val amplitude: Double, val period: Int)

@Stable
class BleState {
    var tool by mutableStateOf(BleTool.SCANNER)
    var base by mutableStateOf(ByteBase.HEX)

    // Scanner
    var filter by mutableStateOf(DeviceFilter.ALL)
    var selected by mutableStateOf<String?>(null)
    var showGatt by mutableStateOf(false)
    var search by mutableStateOf("")
    var sort by mutableStateOf(SortBy.DEFAULT)
    /** After this silence a device moves from the active ones to the past ones. */
    var timeoutSeconds by mutableStateOf(30)

    val experiment = ExperimentState()

    // Packets
    var packetText by mutableStateOf("4001620CBC0E431800020C08023606")
    var previousText by mutableStateOf("4001620CBC0E431800020208023606")
    var serviceDataOnly by mutableStateOf(true)
    var serviceUuid by mutableStateOf("FCD2")
    var compare by mutableStateOf(true)

    // Peripheral
    var beaconMode by mutableStateOf(false)
    var device by mutableStateOf(VirtualDevices.STATION)
    /** Editable copy of the teaching peripheral. */
    var custom by mutableStateOf(VirtualDevices.CUSTOM)
    var options by mutableStateOf(AdvertiseOptions())
    var beaconFormat by mutableStateOf(BeaconFormat.BTHOME_V2)
    var beaconValues by mutableStateOf(BeaconValues())
    var simulate by mutableStateOf(false)
    var stepMillis by mutableStateOf(1000)
    var seriesSeed by mutableStateOf(1L)
    val series = mutableStateMapOf<String, SeriesSettings>()
    /** Latest generated values, for the plots. */
    val produced = mutableStateMapOf<String, List<Double>>()

    val activeSpec: DeviceSpec get() = if (device.key == VirtualDevices.CUSTOM.key) custom else device

    fun languageChanged() {
        device = VirtualDevices.ALL.first { it.key == device.key }
    }
}
