package app.radiolab.data

import app.radiolab.core.ble.RssiSample
import app.radiolab.ui.KnownDevice
import app.radiolab.ui.RegistryService
import app.radiolab.ui.SessionRecord
import app.radiolab.ui.SessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RoomRegistry(private val dao: LabDao, private val scope: CoroutineScope) : RegistryService {
    override val devices: StateFlow<List<KnownDevice>> = combine(dao.knownDevices(), dao.knownAddresses()) { devices, addresses ->
        val byDevice = addresses.groupBy({ it.deviceId }, { it.address })
        devices.map { KnownDevice(it.id, it.alias, it.flipper, byDevice[it.id].orEmpty()) }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override fun register(alias: String, flipper: Boolean, address: String) {
        scope.launch { dao.register(KnownDeviceEntity(alias = alias, flipper = flipper), address, System.currentTimeMillis()) }
    }

    override fun update(id: Long, alias: String, flipper: Boolean) { scope.launch { dao.update(id, alias, flipper) } }
    override fun link(id: Long, address: String) { scope.launch { dao.link(KnownAddressEntity(address, id, System.currentTimeMillis())) } }
    override fun unlink(address: String) { scope.launch { dao.unlink(address) } }
    override fun forget(id: Long) { scope.launch { dao.forget(id) } }
}

class RoomSessions(private val dao: LabDao, private val scope: CoroutineScope) : SessionService {
    override val all: StateFlow<List<SessionRecord>> = dao.sessions().map { l ->
        l.map { SessionRecord(it.id, it.createdMillis, it.deviceId, it.label, it.address, it.distanceMeters, RssiSample.decode(it.samples), it.format, it.txPower, it.legacy) }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override fun save(session: SessionRecord) {
        scope.launch {
            dao.add(
                SessionEntity(
                    createdMillis = session.createdMillis, deviceId = session.deviceId, label = session.label, address = session.address, distanceMeters = session.distanceMeters,
                    samples = RssiSample.encode(session.samples), format = session.format, txPower = session.txPower, legacy = session.legacy,
                ),
            )
        }
    }

    override fun delete(id: Long) { scope.launch { dao.deleteSession(id) } }
}
