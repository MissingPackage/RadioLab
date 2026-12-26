package app.radiolab.radio

import android.content.Context
import app.radiolab.core.ble.BleConnection
import app.radiolab.core.ble.LinkException
import app.radiolab.core.devices.Advertisement
import app.radiolab.core.devices.LabRadio
import app.radiolab.core.devices.OwnDevice
import app.radiolab.core.tr
import app.radiolab.ui.RadioReadiness
import app.radiolab.ui.RegistryService

/** The Bluetooth of the phone for programs and for the connections of the screens. */
class AndroidLabRadio(private val context: Context, private val radio: Radio, private val scanner: AndroidScanner, private val registry: RegistryService) : LabRadio {
    override val own: List<OwnDevice> get() = registry.devices.value.map { OwnDevice(it.alias, it.flipper, it.addresses) }

    override val heard: List<Advertisement>
        get() = scanner.devices.value.map { Advertisement(it.address, it.name, it.rssi, it.lastSeenMillis, it.connectable, it.raw) }

    private fun check() {
        val problem = when (radio.readiness(true)) {
            RadioReadiness.READY -> return
            RadioReadiness.UNSUPPORTED -> tr("Questo telefono non ha il Bluetooth Low Energy.", "This phone has no Bluetooth Low Energy.")
            RadioReadiness.MISSING_PERMISSION -> tr("Serve il permesso per i dispositivi vicini e per la posizione: concedilo e riprova.", "The permission for nearby devices and for the location is needed: grant it and try again.")
            RadioReadiness.BLUETOOTH_OFF -> tr("Il Bluetooth è spento: accendilo e riprova.", "Bluetooth is off: turn it on and try again.")
            RadioReadiness.LOCATION_OFF -> tr("La posizione è spenta, e senza Android non mostra i dispositivi: accendila e riprova.", "Location is off, and without it Android shows no devices: turn it on and try again.")
        }
        // The request appears on the screen while the program ends with the explanation.
        scanner.askWhatIsMissing()
        throw LinkException(problem, LinkException.NOT_READY)
    }

    override fun listen(onPacket: (Advertisement) -> Unit, onStopped: (String) -> Unit): AutoCloseable {
        check()
        return scanner.listen(onPacket, onStopped)
    }

    override fun connect(address: String, pair: Boolean, timeoutSeconds: Int): BleConnection {
        check()
        val device = scanner.device(address) ?: radio.adapter?.getRemoteDevice(address) ?: throw LinkException(tr("Bluetooth non disponibile.", "Bluetooth is not available."), LinkException.NOT_READY)
        return AndroidBleConnection.open(context, device, pair, timeoutSeconds)
    }
}
