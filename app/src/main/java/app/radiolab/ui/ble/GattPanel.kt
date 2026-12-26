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
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.KnownUuids
import app.radiolab.core.gatt.ValueCodec
import app.radiolab.core.gatt.VirtualDevices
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

private val KNOWN = VirtualDevices.ALL.flatMap { it.services }.flatMap { it.characteristics }.associateBy { it.uuid }
private val KNOWN_SERVICES = VirtualDevices.ALL.flatMap { it.services }.associateBy { it.uuid }

internal fun serviceName(uuid: String): String? = KNOWN_SERVICES[uuid]?.name ?: KnownUuids.describe(uuid)

private fun shortUuid(uuid: String) = if (uuid.endsWith("-0000-1000-8000-00805f9b34fb")) "0x" + uuid.substring(4, 8).uppercase() else uuid

@Composable
fun LogPanel(title: String, log: List<LogEntry>) = Panel(title) {
    if (log.isEmpty()) Small("Ancora nessun evento.")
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
    SecondaryButton("Torna ai pacchetti") { s.showGatt = false }
    Panel(d.name ?: d.address) {
        Reading("Stato", when (if (here) state.phase else ConnectionPhase.IDLE) {
            ConnectionPhase.IDLE -> "non collegato"
            ConnectionPhase.CONNECTING -> "connessione…"
            ConnectionPhase.DISCOVERING -> "ricerca dei servizi…"
            ConnectionPhase.CONNECTED -> "collegato"
            ConnectionPhase.DISCONNECTING -> "chiusura…"
        })
        if (here && state.phase == ConnectionPhase.CONNECTED) {
            Reading("MTU", "${state.mtu} byte")
            state.rssi?.let { Reading("RSSI della connessione", "$it dBm") }
        }
        if (here) state.error?.let { Note(it, NoteKind.ERROR) }
        if (!here || state.phase == ConnectionPhase.IDLE) {
            Note("Collegati solo a dispositivi tuoi: scrivere su quelli altrui può cambiarne il funzionamento.", NoteKind.WARNING)
            PrimaryButton("È mio, collegati") { gatt.connect(d.address) }
        } else SecondaryButton("Scollega", onClick = gatt::disconnect)
    }
    if (here && state.phase == ConnectionPhase.CONNECTED) for (service in state.services) {
        Panel(serviceName(service.uuid) ?: "Servizio non standard") {
            Mono(shortUuid(service.uuid), color = Lab.TextDim)
            if (service.characteristics.isEmpty()) Small("Nessuna caratteristica.")
            for (c in service.characteristics) Characteristic(c, gatt::read, gatt::write, gatt::setNotify)
        }
    }
    LogPanel("Registro", log)
}

@Composable
private fun Characteristic(c: GattCharacteristic, onRead: (Int) -> Unit, onWrite: (Int, ByteArray) -> Unit, onNotify: (Int, Boolean) -> Unit) {
    val spec = KNOWN[c.uuid]
    var text by remember(c.id) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
        Body(spec?.name ?: KnownUuids.describe(c.uuid) ?: "Caratteristica non standard")
        Mono(shortUuid(c.uuid) + "   " + listOfNotNull(if (c.canRead) "lettura" else null, if (c.canWrite) "scrittura" else null, if (c.canNotify) "notifica" else null).joinToString(), color = Lab.TextDim)
        c.value?.let { v ->
            Mono("hex  ${Bytes.hex(v).ifEmpty { "(vuoto)" }}")
            if (spec != null) Reading("Valore", spec.codec.describe(v, spec.unit), color = Lab.AmberText)
            else if (v.isNotEmpty() && v.all { it in 32..126 }) Reading("Testo", String(v, Charsets.UTF_8), color = Lab.AmberText)
        }
        if (c.canRead) SecondaryButton("Leggi") { onRead(c.id) }
        if (c.canNotify) LabSwitch("Ricevi le notifiche", c.notifying) { onNotify(c.id, it) }
        if (c.canWrite) {
            val asText = spec?.codec == ValueCodec.TEXT
            val data = if (asText) text.toByteArray(Charsets.UTF_8) else Bytes.parseHex(text)
            LabField(if (asText) "Testo da scrivere" else "Byte da scrivere (hex)", text, error = if (text.isNotEmpty() && data == null) "Due cifre esadecimali per ogni byte" else null) { text = it }
            WrapRow { SecondaryButton("Scrivi", enabled = data != null && data.isNotEmpty()) { onWrite(c.id, data!!) } }
            spec?.explanation?.let { Small(it) }
        }
    }
}
