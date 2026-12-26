package app.radiolab.ui.devices

import app.radiolab.core.Export
import app.radiolab.core.devices.LabArchive
import app.radiolab.core.devices.SavedData
import app.radiolab.ui.ExperimentRecord
import app.radiolab.ui.ExperimentService
import app.radiolab.ui.RegistryService
import app.radiolab.ui.SessionRecord
import app.radiolab.ui.SessionService

/** The archive of the app as programs see it: saved experiments and RSSI sessions of the user's devices. */
class AppArchive(private val experiments: ExperimentService, private val sessions: SessionService, private val registry: RegistryService) : LabArchive {
    override val all: List<SavedData> get() = experiments.all.value.map(::of) + sessions.all.value.map(::of)

    private fun of(e: ExperimentRecord) = SavedData("experiment-${e.id}", e.kind, e.title, e.summary, e.createdMillis, e.measured, e.parameters, e.csv)

    private fun of(s: SessionRecord): SavedData {
        val device = registry.devices.value.firstOrNull { it.id == s.deviceId }?.alias
        val start = s.samples.firstOrNull()?.timeMillis ?: s.createdMillis
        return SavedData(
            "session-${s.id}", "RSSI", listOfNotNull(device, s.label).joinToString(", "), "${s.samples.size} packets at ${s.distanceMeters} m", s.createdMillis, true,
            Export.json(mapOf("device" to device, "address" to s.address, "label" to s.label, "distance_m" to s.distanceMeters, "format" to s.format, "tx_power_dbm" to s.txPower, "legacy" to s.legacy)),
            Export.csv(listOf("time_s", "rssi_dbm"), s.samples.map { listOf((it.timeMillis - start) / 1000.0, it.rssi) }),
        )
    }

    override fun save(title: String, summary: String, measured: Boolean, parameters: Map<String, Any?>, csv: String) {
        val before = experiments.all.value.size
        experiments.save("Python", title, summary, measured, parameters, csv)
        // The database writes on its own thread: a program that loads what it has just saved must find it.
        repeat(40) { if (experiments.all.value.size == before) Thread.sleep(50) }
    }
}
