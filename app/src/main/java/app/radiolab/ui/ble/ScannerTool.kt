package app.radiolab.ui.ble

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.radiolab.core.Export
import app.radiolab.core.ble.BeaconDecoder
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.DeviceQuery
import app.radiolab.core.ble.FlipperFirmware
import app.radiolab.core.ble.KnownUuids
import app.radiolab.core.ble.NameSource
import app.radiolab.core.ble.Origin
import app.radiolab.core.ble.ResolvedName
import app.radiolab.core.tr
import app.radiolab.ui.KnownDevice
import app.radiolab.ui.LocalServices
import app.radiolab.ui.RadioReadiness
import app.radiolab.ui.ReceivedPacket
import app.radiolab.ui.SeenDevice
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.Expandable
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.OriginTag
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Draw
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.Series
import app.radiolab.core.plot.fixed
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LocalMono
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val CLOCK = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)
fun clock(millis: Long): String = synchronized(CLOCK) { CLOCK.format(Date(millis)) }

@Composable
fun ReadinessNote(readiness: RadioReadiness, purpose: String, onResolve: () -> Unit) {
    val (text, action) = when (readiness) {
        RadioReadiness.READY -> return
        RadioReadiness.UNSUPPORTED -> tr("Questo dispositivo non può $purpose: manca il Bluetooth LE o la funzione necessaria.", "This device cannot $purpose: Bluetooth LE or the required feature is missing.") to null
        RadioReadiness.MISSING_PERMISSION -> tr("Per $purpose servono i permessi Bluetooth e, per la scansione, quello di posizione. RadioLab non legge mai la tua posizione: Android lo chiede perché i beacon possono rivelarla.", "To $purpose the Bluetooth permissions are needed and, for scanning, the location one. RadioLab never reads your location: Android asks for it because beacons can reveal it.") to tr("Concedi i permessi", "Grant permissions")
        RadioReadiness.BLUETOOTH_OFF -> tr("Il Bluetooth è spento.", "Bluetooth is off.") to tr("Accendi il Bluetooth", "Turn on Bluetooth")
        RadioReadiness.LOCATION_OFF -> tr("La localizzazione del telefono è spenta: in questo stato Android non consegna i risultati della scansione.", "The phone's location setting is off: in this state Android does not deliver scan results.") to tr("Apri le impostazioni", "Open settings")
    }
    Note(text, NoteKind.WARNING)
    if (action != null) PrimaryButton(action, onClick = onResolve)
}

/** Current time, refreshed every second while visible. */
@Composable
internal fun rememberNow(): Long {
    var tick by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick = System.currentTimeMillis() } }
    return tick
}

/** Mean of the latest packets: with the single value the list would never stand still. */
private fun steadyRssi(d: SeenDevice): Int = d.history.takeLast(8).mapNotNull { it.rssi }.let { if (it.isEmpty()) -999 else it.average().roundToInt() }

@Composable
internal fun ScannerTool(s: BleState) {
    val services = LocalServices.current
    val scanner = services.scanner
    val state by scanner.state.collectAsState()
    val devices by scanner.devices.collectAsState()
    val known by services.registry.devices.collectAsState()
    val owners = remember(known) { known.flatMap { k -> k.addresses.map { it to k } }.toMap() }
    val now = rememberNow()
    val current = devices.firstOrNull { it.address == s.selected }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 660.dp
        val list: @Composable (Modifier) -> Unit = { m ->
            fun title(d: SeenDevice) = d.resolveName(owners[d.address]?.alias)
            val query = DeviceQuery(s.search)
            val shown = devices.filter { d ->
                val owner = owners[d.address]
                when (s.filter) {
                    DeviceFilter.ALL -> true
                    DeviceFilter.FLIPPER_BEACON -> d.fromFlipper
                    DeviceFilter.MY_FLIPPERS -> owner?.flipper == true
                    DeviceFilter.BEACON -> d.beacon != null
                } && query.matches(listOf(d.completeName, d.shortName, d.cachedName, owner?.alias, d.address), d.packet.services.map { it.uuid })
            }.sortedWith(
                when (s.sort) {
                    SortBy.DEFAULT -> compareByDescending<SeenDevice> { owners[it.address]?.flipper == true }.thenByDescending { it.fromFlipper }.thenByDescending { it.beacon != null }
                    SortBy.RSSI -> compareByDescending { steadyRssi(it) }
                    SortBy.NAME -> compareBy<SeenDevice> { title(it).source == NameSource.UNKNOWN }.thenBy { title(it).text.lowercase() }
                    SortBy.PACKETS -> compareByDescending { it.packetCount }
                    // Steps of five seconds, otherwise devices heard together would keep swapping places.
                    SortBy.LAST_SEEN -> compareByDescending { it.lastSeenMillis / 5000 }
                }.thenBy { it.address },
            )
            val (active, past) = shown.partition { now - it.lastSeenMillis <= s.timeoutSeconds * 1000L }
            LazyColumn(m, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ReadinessNote(state.readiness, tr("cercare dispositivi BLE", "search for BLE devices"), scanner::resolve)
                        if (state.readiness == RadioReadiness.READY) WrapRow {
                            if (state.scanning) SecondaryButton(tr("Ferma la scansione", "Stop scanning"), onClick = scanner::stop) else PrimaryButton(tr("Avvia la scansione", "Start scanning"), onClick = scanner::start)
                            if (devices.isNotEmpty()) SecondaryButton(tr("Svuota", "Clear"), onClick = scanner::clear)
                        }
                        state.error?.let { Note(it, NoteKind.ERROR) }
                        ChipChoice(DeviceFilter.values().toList(), s.filter, { it.label }) { s.filter = it }
                        LabField(tr("Cerca nome, indirizzo, servizio", "Search name, address, service"), s.search, mono = false) { s.search = it }
                        Expandable(tr("Ordine: ${s.sort.label}. Attivi: ${span(s.timeoutSeconds)}", "Order: ${s.sort.label}. Active: ${span(s.timeoutSeconds)}")) {
                            Small(tr("Ordina per", "Sort by"))
                            ChipChoice(SortBy.values().toList(), s.sort, { it.label }) { s.sort = it }
                            Small(tr("Un dispositivo passa tra quelli non più ricevuti dopo un silenzio di", "A device moves to the no longer received ones after a silence of"))
                            ChipChoice(listOf(10, 30, 60, 300), s.timeoutSeconds, ::span) { s.timeoutSeconds = it }
                        }
                    }
                }
                fun section(name: String, group: List<SeenDevice>) {
                    if (group.isEmpty()) return
                    item(key = name) { Small("$name: ${group.size}", Modifier.padding(top = 4.dp)) }
                    items(group, key = { it.address }) { d -> DeviceRow(d, title(d), owners[d.address], now, d.address == s.selected) { s.selected = d.address; s.showGatt = false } }
                }
                if (shown.isEmpty()) item(key = "empty") { EmptyScan(state.scanning, s.filter, known.any { it.flipper }, !query.isEmpty) }
                section(tr("Attivi", "Active"), active)
                section(tr("Non più ricevuti", "No longer received"), past)
                if (s.filter == DeviceFilter.MY_FLIPPERS) items(known.filter { it.flipper }, key = { "known-${it.id}" }) { k -> KnownDevicePanel(k, devices, now) }
            }
        }
        val detail: @Composable (SeenDevice, Modifier) -> Unit = { d, m ->
            Column(m.verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!wide) SecondaryButton(tr("Torna all'elenco", "Back to the list")) { s.selected = null }
                if (s.showGatt) GattPanel(s, d) else key(d.address) { DeviceDetail(s, d, devices, known, now) }
            }
        }
        if (wide) Row(Modifier.fillMaxSize()) {
            list(Modifier.weight(1f).fillMaxHeight())
            if (current != null) detail(current, Modifier.weight(1.5f).fillMaxHeight())
            else Column(Modifier.weight(1.5f).padding(24.dp)) { Body(tr("Scegli un dispositivo dall'elenco per vederne pacchetti, segnale e servizi.", "Choose a device from the list to see its packets, signal and services."), dim = true) }
        } else if (current != null) detail(current, Modifier.fillMaxSize()) else list(Modifier.fillMaxSize())
    }
}

private fun span(seconds: Int): String = if (seconds < 60) "$seconds s" else "${seconds / 60} min"

@Composable
private fun EmptyScan(scanning: Boolean, filter: DeviceFilter, registered: Boolean, searching: Boolean) = Panel {
    when {
        searching -> Body(tr("Nessun dispositivo corrisponde alla ricerca. Un servizio si cerca per nome o con almeno quattro cifre, per esempio 0xFCD2.", "No device matches the search. Search a service by name or with at least four digits, for example 0xFCD2."))
        filter == DeviceFilter.MY_FLIPPERS && !registered -> {
            Body(tr("Non hai ancora registrato un Flipper.", "You have not registered a Flipper yet."))
            Body(tr("Cercalo in Tutti, aprilo e tocca È il mio Flipper. Vale sia per l'app BLE Beacon sia per il Bluetooth normale, che si accende sul Flipper in Settings, Bluetooth.", "Find it in All, open it and tap It is my Flipper. This works both for the BLE Beacon app and for normal Bluetooth, which is turned on in the Flipper's Settings, Bluetooth."))
        }
        filter == DeviceFilter.MY_FLIPPERS -> Body(if (scanning) tr("Il tuo Flipper non si sente ancora.", "Your Flipper has not been heard yet.") else tr("Avvia la scansione per cercare il tuo Flipper.", "Start scanning to look for your Flipper."))
        scanning && filter == DeviceFilter.ALL -> Body(tr("In ascolto. I primi dispositivi compaiono entro pochi secondi.", "Listening. The first devices appear within a few seconds."))
        scanning -> Body(tr("Nessun dispositivo di questo tipo finora.", "No device of this kind so far."))
        else -> Body(tr("Per vedere il tuo Flipper Zero:", "To see your Flipper Zero:"))
    }
    if (!searching && filter != DeviceFilter.MY_FLIPPERS && (!scanning || filter == DeviceFilter.FLIPPER_BEACON)) {
        Body(tr("1. Sul Flipper apri Apps, Bluetooth, BLE Beacon.", "1. On the Flipper open Apps, Bluetooth, BLE Beacon."))
        Body(tr("2. Scegli il formato con le frecce destra e sinistra e premi OK: in alto compare ADV.", "2. Choose the format with the right and left arrows and press OK: ADV appears at the top."))
        Body(tr("3. Qui avvia la scansione. Il Flipper compare tra i primi, col nome che comincia per FZ.", "3. Start scanning here. The Flipper appears among the first, with a name that starts with FZ."))
        Small(tr("Se l'app non c'è, si trova nel catalogo dell'app Flipper per telefono o nel repository steanlab/BLE-Beacon.", "If the app is not there, find it in the catalogue of the Flipper phone app or in the steanlab/BLE-Beacon repository."))
    }
}

@Composable
private fun DeviceRow(d: SeenDevice, title: ResolvedName, owner: KnownDevice?, now: Long, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (selected) Lab.PanelHigh else Lab.Panel).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title.text, style = MaterialTheme.typography.titleSmall, color = if (title.source == NameSource.UNKNOWN) Lab.TextDim else Lab.Text)
            if (title.source != NameSource.UNKNOWN) Small(tr("Nome: ${title.source.label}", "Name: ${title.source.label}"))
            if (owner != null) Text(
                (if (owner.flipper) "Mio Flipper" else "Mio dispositivo") + if (title.source == NameSource.ALIAS) "" else ": ${owner.alias}",
                style = MaterialTheme.typography.labelMedium, color = Lab.AmberText,
            )
            Mono(d.address, color = Lab.TextDim)
            if (d.beacon == null) {
                val services = d.packet.services.mapNotNull { serviceName(it.uuid) }.distinct()
                if (services.isNotEmpty()) Small(tr("Servizi: ", "Services: ") + services.joinToString())
                else d.packet.manufacturers.firstOrNull()?.let { m -> m.company?.let { Small(tr("Produttore dichiarato: $it", "Declared manufacturer: $it")) } }
                if (owner == null && FlipperFirmware.advertisedBy(d.packet)) Text(tr("Forse un Flipper Zero in modo normale", "Possibly a Flipper Zero in normal mode"), style = MaterialTheme.typography.labelMedium, color = Lab.CyanText)
            }
            d.beacon?.let { b ->
                Text(b.format.label + if (b.fromFlipper) tr(", da Flipper Zero", ", from a Flipper Zero") else "", style = MaterialTheme.typography.labelMedium, color = Lab.CyanText)
                val m = b.measurements.filter { it.origin == Origin.MEASURED }.take(2)
                if (m.isNotEmpty()) Small(m.joinToString("   ") { "${it.name} ${it.formatted}" })
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(d.rssi?.let { "$it dBm" } ?: "n.d.", style = MaterialTheme.typography.bodyMedium.copy(fontFamily = LocalMono.current), color = Lab.AmberText)
            Sparkline(d.history)
            Small(tr("${d.packetCount} pacchetti", "${d.packetCount} packets"))
            Small(ago(now - d.lastSeenMillis))
        }
    }
}

/** RSSI over time; missing values (127) stay as gaps in the trace. */
@Composable
fun RssiPlot(history: List<ReceivedPacket>) {
    val series = remember(history) {
        val t0 = history.first().timeMillis
        val x = DoubleArray(history.size) { (history[it].timeMillis - t0) / 1000.0 }
        val y = DoubleArray(history.size) { history[it].rssi?.toDouble() ?: Double.NaN }
        // Exponential moving average, on logarithmic power as almost every app does.
        var state = Double.NaN
        val smooth = DoubleArray(y.size) { i -> if (!y[i].isNaN()) state = if (state.isNaN()) y[i] else state + 0.15 * (y[i] - state); state }
        listOf(Series(tr("RSSI ricevuto", "Received RSSI"), x, y, Lab.Cyan, Draw.POINTS, pointRadius = 2f), Series(tr("Media mobile", "Moving average"), x, smooth, Lab.Amber))
    }
    Plot(series, Axis(tr("Tempo", "Time"), "s"), Axis("RSSI", "dBm", -105.0, -25.0), height = 180.dp)
}

@Composable
private fun DeviceDetail(s: BleState, d: SeenDevice, devices: List<SeenDevice>, known: List<KnownDevice>, now: Long) {
    val services = LocalServices.current
    val owner = known.firstOrNull { d.address in it.addresses }
    val title = d.resolveName(owner?.alias)
    IdentityPanel(d, title, now)
    if (d.connectable) SecondaryButton(tr("Esplora i servizi GATT", "Explore the GATT services")) { s.showGatt = true }
    if (owner != null) KnownDevicePanel(owner, devices, now) else RegisterPanel(d, title, devices, known)
    d.beacon?.let { b ->
        Panel(b.format.label, trailing = { if (b.fromFlipper) Text("Flipper Zero", style = MaterialTheme.typography.labelMedium, color = Lab.CyanText) }) {
            BeaconSummary(b)
            b.measurements.firstOrNull { it.name.startsWith(tr("RSSI di riferimento", "Reference RSSI")) }?.let { ref ->
                d.rssi?.let { r -> Reading(tr("Distanza stimata (n = 2)", "Estimated distance (n = 2)"), "${fixed(BeaconDecoder.estimateDistance(r.toDouble(), ref.value), 1)} m") }
                Small(tr("Stima molto grossolana: in casa l'errore tipico è di un fattore 2 o più.", "A very rough estimate: indoors the typical error is a factor of 2 or more."))
            }
        }
        TelemetryPanel(d)
    }
    ReceptionPanel(d, now)
    MetadataPanel(d)
    HistoryPanels(s, d)
    WrapRow {
        SecondaryButton(tr("Salva in archivio", "Save to archive")) {
            services.experiments.save(
                "BLE", tr("Ascolto di ${if (title.source == NameSource.UNKNOWN) d.address else title.text}", "Listening to ${if (title.source == NameSource.UNKNOWN) d.address else title.text}"), tr("${d.history.size} pacchetti", "${d.history.size} packets") + (d.beacon?.let { ", ${it.format.label}" } ?: ""), true,
                mapOf("name" to d.name, "address" to d.address, "format" to d.beacon?.format?.label), historyCsv(d),
            )
        }
        SecondaryButton("CSV") { services.files.export("radiolab-ble.csv", "text/csv", historyCsv(d)) }
        SecondaryButton("JSON") { services.files.export("radiolab-ble.json", "application/json", historyJson(d)) }
    }
}

/** Trend of the quantities the device really measures. */
@Composable
private fun TelemetryPanel(d: SeenDevice) {
    val names = d.beacon!!.measurements.filter { it.origin == Origin.MEASURED }.map { it.name }
    if (names.isEmpty() || d.history.size < 2) return
    var chosen by remember(d.address) { mutableStateOf(names.firstOrNull { it.startsWith(tr("Temperatura", "Temperature")) } ?: names.first()) }
    if (chosen !in names) chosen = names.first()
    val series = remember(d.history, chosen) {
        val t0 = d.history.first().timeMillis
        val x = ArrayList<Double>()
        val y = ArrayList<Double>()
        for (p in d.history) BeaconDecoder.decode(p.raw)?.measurements?.firstOrNull { it.name == chosen }?.let { x += (p.timeMillis - t0) / 1000.0; y += it.value }
        listOf(Series(chosen, x.toDoubleArray(), y.toDoubleArray(), Lab.Amber, Draw.STEP))
    }
    val unit = d.beacon.measurements.first { it.name == chosen }.unit
    Panel(tr("Andamento", "Trend"), trailing = { OriginTag(Origin.MEASURED) }) {
        ChipChoice(names, chosen, { it }) { chosen = it }
        Plot(series, Axis(tr("Tempo", "Time"), "s"), Axis(chosen, unit), height = 170.dp)
    }
}

@Composable
private fun HistoryPanels(s: BleState, d: SeenDevice) {
    // Only packets that differ from the previous one: the others are repeats.
    val distinct = remember(d.history) { d.history.filterIndexed { i, p -> i == 0 || !p.raw.contentEquals(d.history[i - 1].raw) } }
    var compare by remember(d.address) { mutableStateOf(false) }
    var follow by remember(d.address) { mutableStateOf(true) }
    var afterTime by remember(d.address) { mutableStateOf(0L) }
    val index = if (follow) distinct.size - 1 else distinct.indexOfFirst { it.timeMillis == afterTime }.takeIf { it >= 0 } ?: (distinct.size - 1)
    val packet = distinct[index]
    Panel(tr("Pacchetto", "Packet")) {
        LabSwitch(tr("Segui l'ultimo pacchetto", "Follow the last packet"), follow) { follow = it; afterTime = packet.timeMillis }
        LabSwitch(tr("Confronta col precedente diverso", "Compare with the previous different one"), compare, index > 0, if (index > 0) null else tr("Finora il contenuto non è mai cambiato", "The content has never changed so far")) { compare = it }
        Mono(tr("${clock(packet.timeMillis)}   ${packet.rssi?.let { "$it dBm" } ?: "RSSI n.d."}", "${clock(packet.timeMillis)}   ${packet.rssi?.let { "$it dBm" } ?: "RSSI n/a"}"), color = Lab.TextDim)
        if (compare && index > 0) PacketComparison(distinct[index - 1].raw, packet.raw, s.base) { s.base = it }
        else PacketInspector(packet.raw, s.base, { s.base = it })
    }
    Panel(tr("Messaggi ricevuti", "Messages received")) {
        Small(tr("${d.history.size} in memoria, ${distinct.size} con contenuto diverso dal precedente. Tocca una riga per esaminarla.", "${d.history.size} in memory, ${distinct.size} with content different from the previous one. Tap a row to examine it."))
        for (p in distinct.takeLast(30).reversed()) Mono(
            tr("${clock(p.timeMillis)} ${(p.rssi?.toString() ?: "n.d.").padStart(5)}  ${Bytes.hex(p.raw, "").chunked(8).joinToString(" ")}", "${clock(p.timeMillis)} ${(p.rssi?.toString() ?: "n/a").padStart(5)}  ${Bytes.hex(p.raw, "").chunked(8).joinToString(" ")}"),
            Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).clickable { follow = false; afterTime = p.timeMillis }.background(if (p === packet) Lab.PanelHigh else Lab.Panel).padding(vertical = 6.dp, horizontal = 4.dp),
        )
    }
}

private fun historyCsv(d: SeenDevice): String {
    val names = d.history.asReversed().firstNotNullOfOrNull { BeaconDecoder.decode(it.raw)?.measurements }?.map { it.name }.orEmpty()
    return Export.csv(
        listOf("time_ms", "rssi_dbm", "packet_hex") + names,
        d.history.map { p ->
            val m = BeaconDecoder.decode(p.raw)?.measurements.orEmpty()
            listOf(p.timeMillis, p.rssi, Bytes.hex(p.raw, "")) + names.map { n -> m.firstOrNull { it.name == n }?.value }
        },
    )
}

private fun historyJson(d: SeenDevice): String = Export.json(
    mapOf(
        "name" to d.name, "address" to d.address, "format" to d.beacon?.format?.label,
        "first_seen_ms" to d.firstSeenMillis, "last_seen_ms" to d.lastSeenMillis, "packet_count" to d.packetCount, "connectable" to d.connectable,
        "legacy" to d.link.legacy, "primary_phy" to d.link.primaryPhy, "secondary_phy" to d.link.secondaryPhy, "tx_power_dbm" to (d.packet.txPower ?: d.link.headerTxPower),
        "company_ids" to d.packet.manufacturers.map { "0x%04X".format(it.companyId) }, "service_uuids" to d.packet.services.map { KnownUuids.compact(it.uuid) },
        "packets" to d.history.map { p ->
            mapOf(
                "time_ms" to p.timeMillis, "rssi_dbm" to p.rssi, "hex" to Bytes.hex(p.raw, ""),
                "measurements" to BeaconDecoder.decode(p.raw)?.measurements.orEmpty().map { mapOf("name" to it.name, "value" to it.value, "unit" to it.unit, "origin" to it.origin.label) },
            )
        },
    ),
)

