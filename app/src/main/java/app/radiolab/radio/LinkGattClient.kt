package app.radiolab.radio

import app.radiolab.core.ble.BleConnection
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.KnownUuids
import app.radiolab.core.ble.LinkException
import app.radiolab.core.ble.RemoteCharacteristic
import app.radiolab.core.devices.LabRadio
import app.radiolab.core.gatt.VirtualDevices
import app.radiolab.core.tr
import app.radiolab.ui.ConnectionPhase
import app.radiolab.ui.GattCharacteristic
import app.radiolab.ui.GattClientService
import app.radiolab.ui.GattService
import app.radiolab.ui.GattState
import app.radiolab.ui.LogKind
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow

/** The connection of the BLE section. Everything it does with the device happens in order on a thread of its own. */
class LinkGattClient(private val radio: LabRadio) : GattClientService {
    override val state = MutableStateFlow(GattState())
    private val events = EventLog()
    override val log = events.entries

    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "gatt-panel").apply { isDaemon = true } }
    private var attempt: Future<*>? = null

    // Touched only by the worker.
    private var link: BleConnection? = null
    private var rssi: Int? = null
    private val values = HashMap<Int, ByteArray>()
    private val notifying = HashSet<Int>()

    private fun name(c: RemoteCharacteristic): String =
        VirtualDevices.ALL.flatMap { it.characteristics }.firstOrNull { it.uuid == c.uuid }?.name ?: KnownUuids.describe(c.uuid) ?: c.uuid.take(8)

    private fun publish() {
        val l = link ?: return
        state.value = GattState(
            ConnectionPhase.CONNECTED, l.address,
            l.characteristics.groupBy { it.service }.map { (service, list) ->
                GattService(service, list.map { GattCharacteristic(it.id, it.uuid, it.read, it.write || it.writeWithoutResponse, it.notify || it.indicate, values[it.id], it.id in notifying) })
            },
            l.mtu, rssi, null,
        )
    }

    private fun drop(error: String?) {
        val l = link
        link = null
        l?.close()
        rssi = null
        values.clear()
        notifying.clear()
        state.value = GattState(ConnectionPhase.IDLE, state.value.address, error = error)
    }

    override fun connect(address: String) {
        attempt?.cancel(true)
        state.value = GattState(ConnectionPhase.CONNECTING, address)
        attempt = worker.submit {
            link?.let { drop(null) }
            state.value = GattState(ConnectionPhase.CONNECTING, address)
            events.clear()
            events.add(LogKind.OUT, tr("Richiesta di connessione", "Connection request"))
            try {
                val l = radio.connect(address, pair = false, timeoutSeconds = 25)
                link = l
                events.add(LogKind.INFO, tr("Collegato, MTU ${l.mtu} byte", "Connected, MTU ${l.mtu} bytes"))
                events.add(LogKind.INFO, tr("${l.characteristics.distinctBy { it.service }.size} servizi, ${l.characteristics.size} caratteristiche", "${l.characteristics.distinctBy { it.service }.size} services, ${l.characteristics.size} characteristics"))
                l.onClosed { reason ->
                    worker.execute {
                        if (link === l) {
                            events.add(LogKind.ERROR, reason)
                            drop(reason)
                        }
                    }
                }
                publish()
                poll(l)
            } catch (e: LinkException) {
                events.add(LogKind.ERROR, e.message.orEmpty())
                drop(e.message)
            } catch (_: InterruptedException) {
                events.add(LogKind.INFO, tr("Connessione annullata", "Connection cancelled"))
                drop(null)
            }
        }
    }

    private fun poll(l: BleConnection) {
        worker.schedule({
            if (link === l) {
                try {
                    rssi = l.rssi()
                    publish()
                } catch (_: LinkException) { }
                poll(l)
            }
        }, 3, TimeUnit.SECONDS)
    }

    override fun disconnect() {
        state.value = GattState(ConnectionPhase.DISCONNECTING, state.value.address)
        attempt?.cancel(true)
        worker.execute {
            if (link != null) events.add(LogKind.INFO, tr("Scollegato", "Disconnected"))
            drop(null)
        }
    }

    private fun use(id: Int, action: (BleConnection, RemoteCharacteristic) -> Unit) = worker.execute {
        val l = link ?: return@execute
        val c = l.characteristics.firstOrNull { it.id == id } ?: return@execute
        try {
            action(l, c)
        } catch (e: LinkException) {
            events.add(LogKind.ERROR, e.message.orEmpty())
        }
        publish()
    }

    private fun arrived(c: RemoteCharacteristic, data: ByteArray, how: String) {
        values[c.id] = data
        events.add(LogKind.IN, "$how ${name(c)}: ${Bytes.hex(data)}")
    }

    override fun read(id: Int) = use(id) { l, c -> arrived(c, l.read(id), tr("Letto", "Read")) }

    override fun write(id: Int, data: ByteArray) = use(id) { l, c ->
        events.add(LogKind.OUT, tr("Scrivo ${name(c)}: ${Bytes.hex(data)}", "Writing ${name(c)}: ${Bytes.hex(data)}"))
        l.write(id, data, response = c.write)
        events.add(LogKind.INFO, tr("Scrittura ${name(c)}: accettata", "Write ${name(c)}: accepted"))
        // Read back to show what the device actually accepted.
        if (c.read) arrived(c, l.read(id), tr("Letto", "Read"))
    }

    override fun setNotify(id: Int, enabled: Boolean) = use(id) { l, c ->
        val how = tr("Notifica", "Notification")
        l.subscribe(id, if (!enabled) null else { data, _ -> worker.execute { if (link === l) { arrived(c, data, how); publish() } } })
        if (enabled) notifying += id else notifying -= id
        events.add(LogKind.INFO, tr("${name(c)}: notifiche ${if (enabled) "attive" else "spente"}", "${name(c)}: notifications ${if (enabled) "on" else "off"}"))
    }
}
