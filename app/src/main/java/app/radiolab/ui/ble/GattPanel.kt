package app.radiolab.ui.ble

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.radiolab.core.PerLanguage
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.KnownUuids
import app.radiolab.core.gatt.ValueCodec
import app.radiolab.core.gatt.VirtualDevices
import app.radiolab.core.tr
import app.radiolab.ui.ConnectionPhase
import app.radiolab.ui.GattCharacteristic
import app.radiolab.ui.LocalServices
import app.radiolab.ui.LogEntry
import app.radiolab.ui.LogKind
import app.radiolab.ui.SeenDevice
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.theme.Lab

private val KNOWN by PerLanguage { VirtualDevices.ALL.flatMap { it.services }.flatMap { it.characteristics }.associateBy { it.uuid } }
private val KNOWN_SERVICES by PerLanguage { VirtualDevices.ALL.flatMap { it.services }.associateBy { it.uuid } }

internal fun serviceName(uuid: String): String? = KNOWN_SERVICES[uuid]?.name ?: KnownUuids.describe(uuid)

@Composable
fun LogPanel(title: String, log: List<LogEntry>) = Panel(title) {
    if (log.isEmpty()) Small(tr("Ancora nessun evento.", "No events yet."))
    for (e in log.takeLast(60).reversed()) Mono(
        "${clock(e.timeMillis)} ${when (e.kind) { LogKind.IN -> "←"; LogKind.OUT -> "→"; LogKind.ERROR -> "!"; LogKind.INFO -> "·" }} ${e.text}",
        color = when (e.kind) { LogKind.ERROR -> Lab.Critical; LogKind.IN -> Lab.CyanText; LogKind.OUT -> Lab.AmberText; LogKind.INFO -> Lab.TextDim },
    )
}

@Composable
internal fun GattPanel(s: BleState, d: SeenDevice) {
    val gatt = LocalServices.current.gatt
    val state by gatt.state.collectAsState()
    val log by gatt.log.collectAsState()
    val here = state.address == d.address
    SecondaryButton(tr("Torna ai pacchetti", "Back to the packets")) { s.showGatt = false }
    Panel(d.name ?: d.address) {
        Reading(tr("Stato", "State"), when (if (here) state.phase else ConnectionPhase.IDLE) {
            ConnectionPhase.IDLE -> tr("non collegato", "not connected")
            ConnectionPhase.CONNECTING -> tr("connessione…", "connecting…")
            ConnectionPhase.DISCOVERING -> tr("ricerca dei servizi…", "discovering services…")
            ConnectionPhase.CONNECTED -> tr("collegato", "connected")
            ConnectionPhase.DISCONNECTING -> tr("chiusura…", "closing…")
        })
        if (here && state.phase == ConnectionPhase.CONNECTED) {
            Reading("MTU", tr("${state.mtu} byte", "${state.mtu} bytes"))
            state.rssi?.let { Reading(tr("RSSI della connessione", "Connection RSSI"), "$it dBm") }
        }
        if (here) state.error?.let { Note(it, NoteKind.ERROR) }
        if (!here || state.phase == ConnectionPhase.IDLE) {
            Note(tr("Collegati solo a dispositivi tuoi: scrivere su quelli altrui può cambiarne il funzionamento.", "Connect only to your own devices: writing to someone else's can change how it works."), NoteKind.WARNING)
            PrimaryButton(tr("È mio, collegati", "It is mine, connect")) { gatt.connect(d.address) }
        } else SecondaryButton(tr("Scollega", "Unlink"), onClick = gatt::disconnect)
    }
    if (here && state.phase == ConnectionPhase.CONNECTED) for (service in state.services) {
        Panel(serviceName(service.uuid) ?: tr("Servizio non standard", "Non-standard service")) {
            Mono(KnownUuids.compact(service.uuid), color = Lab.TextDim)
            if (service.characteristics.isEmpty()) Small(tr("Nessuna caratteristica.", "No characteristics."))
            for (c in service.characteristics) Characteristic(c, gatt::read, gatt::write, gatt::setNotify)
        }
    }
    LogPanel(tr("Registro", "Log"), log)
}

@Composable
private fun Characteristic(c: GattCharacteristic, onRead: (Int) -> Unit, onWrite: (Int, ByteArray) -> Unit, onNotify: (Int, Boolean) -> Unit) {
    val spec = KNOWN[c.uuid]
    var text by remember(c.id) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
        Body(spec?.name ?: KnownUuids.describe(c.uuid) ?: tr("Caratteristica non standard", "Non-standard characteristic"))
        Mono(KnownUuids.compact(c.uuid) + "   " + listOfNotNull(if (c.canRead) tr("lettura", "read") else null, if (c.canWrite) tr("scrittura", "write") else null, if (c.canNotify) tr("notifica", "notify") else null).joinToString(), color = Lab.TextDim)
        c.value?.let { v ->
            Mono(tr("hex  ${Bytes.hex(v).ifEmpty { "(vuoto)" }}", "hex  ${Bytes.hex(v).ifEmpty { "(empty)" }}"))
            if (spec != null) Reading(tr("Valore", "Value"), spec.codec.describe(v, spec.unit), color = Lab.AmberText)
            else if (v.isNotEmpty() && v.all { it in 32..126 }) Reading(tr("Testo", "Text"), String(v, Charsets.UTF_8), color = Lab.AmberText)
        }
        if (c.canRead) SecondaryButton(tr("Leggi", "Read")) { onRead(c.id) }
        if (c.canNotify) LabSwitch(tr("Ricevi le notifiche", "Receive notifications"), c.notifying) { onNotify(c.id, it) }
        if (c.canWrite) {
            val asText = spec?.codec == ValueCodec.TEXT
            val data = if (asText) text.toByteArray(Charsets.UTF_8) else Bytes.parseHex(text)
            LabField(if (asText) tr("Testo da scrivere", "Text to write") else tr("Byte da scrivere (hex)", "Bytes to write (hex)"), text, error = if (text.isNotEmpty() && data == null) tr("Due cifre esadecimali per ogni byte", "Two hexadecimal digits per byte") else null) { text = it }
            WrapRow { SecondaryButton(tr("Scrivi", "Write"), enabled = data != null && data.isNotEmpty()) { onWrite(c.id, data!!) } }
            spec?.explanation?.let { Small(it) }
        }
    }
}
