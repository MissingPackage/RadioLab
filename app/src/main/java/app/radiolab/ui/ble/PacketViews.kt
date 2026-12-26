package app.radiolab.ui.ble

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.radiolab.core.ble.AdParser
import app.radiolab.core.ble.BeaconDecoder
import app.radiolab.core.ble.ByteField
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.DecodedBeacon
import app.radiolab.core.ble.PacketDiff
import app.radiolab.core.ble.PacketExplainer
import app.radiolab.core.tr
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.LabChip
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.LabPane
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.OriginTag
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LocalMono

/**
 * Packet bytes, to be tapped one by one. Neighbouring fields have alternating backgrounds; changed bytes
 * have a border and a mark, so they can be told apart without relying on colour.
 */
@Composable
fun ByteGrid(raw: ByteArray, fields: List<ByteField>, selected: Int?, changed: Set<Int>, base: ByteBase, onSelect: (Int) -> Unit) {
    val style = MaterialTheme.typography.bodyMedium.copy(fontFamily = LocalMono.current)
    val owner = remember(raw, fields) { IntArray(raw.size) { i -> fields.indexOfFirst { i in it.offset until it.offset + it.length } } }
    val active = selected?.let { owner.getOrNull(it) } ?: -1
    WrapRow(horizontal = 3.dp, vertical = 3.dp) {
        for (i in raw.indices) {
            val field = owner[i]
            val on = field >= 0 && field == active
            val shape = RoundedCornerShape(4.dp)
            val text = when (base) { ByteBase.HEX -> Bytes.hex(raw[i]); ByteBase.BIN -> Bytes.binary(raw[i]); ByteBase.DEC -> (raw[i].toInt() and 0xFF).toString() }
            Column(
                Modifier.clip(shape)
                    .background(if (on) MaterialTheme.colorScheme.primaryContainer else if (field % 2 == 0) Lab.PanelHigh else Lab.Screen)
                    .border(1.5.dp, if (i in changed) Lab.Rose else if (on) Lab.Amber else Lab.Line, shape)
                    .clickable { onSelect(i) }
                    .semantics { contentDescription = "Byte $i: ${Bytes.hex(raw[i])}" + (if (field >= 0) ", ${fields[field].name}" else "") + if (i in changed) tr(", cambiato", ", changed") else "" }
                    .defaultMinSize(minWidth = 38.dp, minHeight = 42.dp).padding(horizontal = 4.dp, vertical = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text(text, style = style, color = Lab.Text)
                Text(if (i in changed) "$i ▲" else "$i", style = MaterialTheme.typography.labelSmall, color = if (i in changed) Lab.Critical else Lab.TextDim)
            }
        }
    }
}

@Composable
fun FieldCard(raw: ByteArray, f: ByteField) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Lab.PanelHigh).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(f.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            f.origin?.let { OriginTag(it) }
        }
        Text(f.value, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = LocalMono.current, fontWeight = FontWeight.Bold), color = Lab.AmberText)
        Body(f.explanation)
        val bytes = raw.copyOfRange(f.offset.coerceAtMost(raw.size), (f.offset + f.length).coerceAtMost(raw.size))
        Mono("hex  ${Bytes.hex(bytes)}", color = Lab.TextDim)
        if (bytes.size <= 4) Mono("bin  ${Bytes.binary(bytes)}", color = Lab.TextDim)
        Mono("dec  ${Bytes.decimal(bytes)}", color = Lab.TextDim)
        Small(if (f.length == 1) "Byte ${f.offset}" else tr("Byte da ${f.offset} a ${f.offset + f.length - 1}", "Bytes ${f.offset} to ${f.offset + f.length - 1}"))
    }
}

/** Packet that can be explored byte by byte. */
@Composable
fun PacketInspector(raw: ByteArray, base: ByteBase, onBase: (ByteBase) -> Unit, changed: Set<Int> = emptySet()) {
    val fields = remember(raw) { PacketExplainer.fields(raw) }
    val packet = remember(raw) { AdParser.parse(raw) }
    var selected by remember(raw.size) { mutableStateOf<Int?>(null) }
    ChipChoice(ByteBase.values().toList(), base, { it.label }, onSelect = onBase)
    ByteGrid(raw, fields, selected, changed, base) { selected = it }
    val f = selected?.let { i -> fields.firstOrNull { i in it.offset until it.offset + it.length } }
    when {
        f != null -> FieldCard(raw, f)
        selected != null -> Small(tr("Questo byte non appartiene a nessuna struttura riconosciuta.", "This byte does not belong to any recognised structure."))
        else -> Small(tr("Tocca un byte per sapere cosa significa. ${raw.size} byte in ${packet.structures.size} strutture.", "Tap a byte to find out what it means. ${raw.size} bytes in ${packet.structures.size} structures."))
    }
    packet.error?.let { Note(it, NoteKind.ERROR) }
}

@Composable
fun BeaconSummary(b: DecodedBeacon) {
    for (m in b.measurements) Reading(m.name, m.formatted, origin = m.origin)
    for (n in b.notes) Note(n)
}

/** Comparison of two packets: highlighted bytes and differences explained in words. */
@Composable
fun PacketComparison(before: ByteArray, after: ByteArray, base: ByteBase, onBase: (ByteBase) -> Unit) {
    val diff = remember(before, after) { PacketDiff.between(before, after) }
    var selected by remember(before.size, after.size) { mutableStateOf<Int?>(null) }
    ChipChoice(ByteBase.values().toList(), base, { it.label }, onSelect = onBase)
    Small(tr("Prima", "Before"))
    ByteGrid(before, diff.before, selected, diff.changedOffsets, base) { selected = it }
    Small(tr("Dopo", "After"))
    ByteGrid(after, diff.after, selected, diff.changedOffsets, base) { selected = it }
    selected?.let { i ->
        val a = diff.before.firstOrNull { i in it.offset until it.offset + it.length }
        val b = diff.after.firstOrNull { i in it.offset until it.offset + it.length }
        if (diff.sameLayout && a != null && b != null && a.value != b.value) Body(tr("${b.name}: da ${a.value} a ${b.value}.", "${b.name}: from ${a.value} to ${b.value}."))
        (b ?: a)?.let { FieldCard(if (b != null) after else before, it) }
    }
    if (diff.changes.isEmpty()) Note(tr("I due pacchetti sono identici.", "The two packets are identical.")) else {
        Small(if (diff.changedOffsets.size == 1) tr("1 byte cambiato (▲)", "1 byte changed (▲)") else tr("${diff.changedOffsets.size} byte cambiati (▲)", "${diff.changedOffsets.size} bytes changed (▲)"))
        if (!diff.sameLayout) Note(tr("I due pacchetti hanno una struttura diversa: i campi non si possono confrontare a coppie.", "The two packets have a different structure: their fields cannot be compared pair by pair."), NoteKind.WARNING)
        for (c in diff.changes) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Mono(c.before ?: tr("assente", "absent"), color = Lab.TextDim)
            Text("→", Modifier.width(28.dp), textAlign = TextAlign.Center, color = Lab.TextDim)
            Mono(c.after ?: tr("assente", "absent"), color = Lab.AmberText)
        }
    }
}

/** Interprets pasted text: a whole packet, or service data alone to be wrapped in its structure. */
private fun readPacket(text: String, s: BleState): ByteArray? {
    val data = Bytes.parseHex(text) ?: return null
    if (data.isEmpty() || data.size > 255) return null
    if (!s.serviceDataOnly) return data
    val uuid = Bytes.parseHex(s.serviceUuid)?.takeIf { it.size == 2 } ?: return null
    if (data.size > 251) return null
    return byteArrayOf((data.size + 3).toByte(), 0x16, uuid[1], uuid[0]) + data
}

private class Sample(val label: String, val now: String, val before: String?, val serviceUuid: String?)

private val SAMPLES: List<Sample> = listOf(
    Sample(tr("Cattura da Flipper", "Flipper capture"), "4001620CBC0E431800020C08023606", "4001620CBC0E431800020208023606", "FCD2"),
    Sample(tr("Esempio BTHome", "BTHome example"), "0201060A16D2FC4002CA0903BF13", null, null),
) + app.radiolab.core.ble.FlipperPackets.let { f ->
    f.all(app.radiolab.core.ble.FlipperPackets.Telemetry()).zip(f.all(app.radiolab.core.ble.FlipperPackets.Telemetry(voltageMv = 4098, currentMa = 31, batteryCentiC = 2851, count = 43, uptime = 86)))
        .map { (a, b) -> Sample(a.first, Bytes.hex(b.second, ""), Bytes.hex(a.second, ""), null) }
}

@Composable
internal fun PacketsTool(s: BleState) {
    val now = remember(s.packetText, s.serviceDataOnly, s.serviceUuid) { readPacket(s.packetText, s) }
    val before = remember(s.previousText, s.serviceDataOnly, s.serviceUuid) { readPacket(s.previousText, s) }
    LabPane(
        plots = {
            Panel(if (s.compare) tr("Confronto", "Comparison") else tr("Pacchetto", "Packet")) {
                when {
                    now == null -> Note(tr("Scrivi una sequenza esadecimale valida: due cifre per ogni byte.", "Write a valid hexadecimal sequence: two digits per byte."), NoteKind.ERROR)
                    s.compare && before == null -> Note(tr("Il pacchetto precedente non è una sequenza esadecimale valida.", "The previous packet is not a valid hexadecimal sequence."), NoteKind.ERROR)
                    s.compare -> PacketComparison(before!!, now, s.base) { s.base = it }
                    else -> PacketInspector(now, s.base, { s.base = it })
                }
            }
        },
        controls = {
            Panel(tr("Esempi", "Examples")) {
                WrapRow(horizontal = 6.dp, vertical = 6.dp) {
                    for (e in SAMPLES) LabChip(e.label, e.now == s.packetText) {
                        s.packetText = e.now
                        s.serviceDataOnly = e.serviceUuid != null
                        e.serviceUuid?.let { s.serviceUuid = it }
                        if (e.before != null) s.previousText = e.before else s.compare = false
                    }
                }
                Small(tr("La cattura da Flipper è un pacchetto vero ricevuto da un telefono. Gli altri sono costruiti byte per byte secondo le specifiche o il codice dell'app BLE Beacon: valori simulati.", "The Flipper capture is a real packet received by a phone. The others are built byte by byte from the specifications or the code of the BLE Beacon app: simulated values."))
            }
            Panel(tr("Pacchetto", "Packet")) {
                LabSwitch(tr("Solo dati di servizio", "Service data only"), s.serviceDataOnly, detail = tr("Senza lunghezza, tipo e UUID, come li mostrano molte app", "Without length, type and UUID, as many apps show them")) { s.serviceDataOnly = it }
                if (s.serviceDataOnly) LabField(tr("UUID del servizio (16 bit)", "Service UUID (16 bit)"), s.serviceUuid, error = if (Bytes.parseHex(s.serviceUuid)?.size != 2) tr("Quattro cifre esadecimali, per esempio FCD2", "Four hexadecimal digits, for example FCD2") else null) { s.serviceUuid = it }
                LabField(tr("Byte in esadecimale", "Bytes in hexadecimal"), s.packetText, singleLine = false) { s.packetText = it }
                LabSwitch(tr("Confronta col precedente", "Compare with the previous"), s.compare) { s.compare = it }
                if (s.compare) LabField(tr("Pacchetto precedente", "Previous packet"), s.previousText, singleLine = false) { s.previousText = it }
            }
            now?.let { raw -> BeaconDecoder.decode(raw)?.let { b -> Panel(b.format.label) { BeaconSummary(b) } } ?: Note(tr("Formato non riconosciuto fra quelli che RadioLab sa leggere: restano visibili le strutture generiche.", "Format not recognised among those RadioLab can read: the generic structures are still shown.")) }
        },
    )
}
