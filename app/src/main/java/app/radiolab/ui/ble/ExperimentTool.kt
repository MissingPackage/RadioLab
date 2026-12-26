package app.radiolab.ui.ble

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.radiolab.core.Export
import app.radiolab.core.ble.RssiSample
import app.radiolab.core.ble.SessionCollector
import app.radiolab.core.stats.Interval
import app.radiolab.core.stats.PowerComparison
import app.radiolab.core.stats.PowerSample
import app.radiolab.ui.KnownDevice
import app.radiolab.ui.LocalServices
import app.radiolab.ui.RadioReadiness
import app.radiolab.ui.SeenDevice
import app.radiolab.ui.Services
import app.radiolab.ui.SessionRecord
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.LabChip
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.LabSlider
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.ProgressBar
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Draw
import app.radiolab.ui.plot.Guide
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.Series
import app.radiolab.ui.plot.fixed
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LocalMono
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Fewer samples than this say nothing about the spread of the RSSI. */
private const val MIN_SAMPLES = 10
private val LABELS = listOf("BLE Beacon", "Bluetooth normale")

/** A session in progress. */
@Stable
class Recording(val deviceId: Long, val address: String, val label: String, val distanceMeters: Double, val wanted: Int, val delaySeconds: Int) {
    var secondsToStart by mutableStateOf(delaySeconds)
    var samples by mutableStateOf<List<RssiSample>>(emptyList())
    val valid: Int get() = samples.count { it.rssi != null }
}

@Stable
class ExperimentState {
    var deviceId by mutableStateOf<Long?>(null)
    var address by mutableStateOf<String?>(null)
    var label by mutableStateOf(LABELS[0])
    var distance by mutableStateOf(1.0)
    var wanted by mutableStateOf(100)
    var delaySeconds by mutableStateOf(5)
    var recording by mutableStateOf<Recording?>(null)
    var groupA by mutableStateOf(emptySet<Long>())
    var groupB by mutableStateOf(emptySet<Long>())
    var confidence by mutableStateOf(0.95)
}

private fun save(r: Recording, services: Services) {
    val d = services.scanner.devices.value.firstOrNull { it.address == r.address }
    services.sessions.save(
        SessionRecord(
            0, r.samples.first().timeMillis, r.deviceId, r.label, r.address, r.distanceMeters, r.samples,
            d?.beacon?.format?.label, d?.let { it.packet.txPower ?: it.link.headerTxPower }, d?.link?.legacy,
        ),
    )
}

/** Collects the samples at the root of the app, so that a session survives moving to another screen. */
@Composable
fun SessionRecorder(s: ExperimentState, services: Services) {
    val r = s.recording
    LaunchedEffect(r) {
        if (r == null) return@LaunchedEffect
        while (r.secondsToStart > 0) { delay(1000); r.secondsToStart-- }
        val collector = SessionCollector(r.wanted)
        services.scanner.devices.collect { list ->
            val d = list.firstOrNull { it.address == r.address }
            val fresh = collector.update(d?.packetCount ?: 0) { n -> d!!.history.takeLast(n).map { RssiSample(it.timeMillis, it.rssi) } }
            if (fresh.isNotEmpty()) r.samples += fresh
            if (collector.complete && s.recording === r) { save(r, services); s.recording = null }
        }
    }
}

@Composable
internal fun ExperimentTool(ble: BleState) {
    val s = ble.experiment
    val services = LocalServices.current
    val known by services.registry.devices.collectAsState()
    val sessions by services.sessions.all.collectAsState()
    val device = known.firstOrNull { it.id == s.deviceId } ?: known.firstOrNull { it.flipper } ?: known.firstOrNull()
    val own = sessions.filter { it.deviceId == device?.id }
    val a = own.filter { it.id in s.groupA }
    val b = own.filter { it.id in s.groupB }
    val setup: @Composable () -> Unit = {
        if (device == null) Panel("Confronta due modi dello stesso dispositivo") {
            Body("Per esempio il Flipper con l'app BLE Beacon e lo stesso Flipper con il Bluetooth normale: quale arriva più forte al telefono, e di quanto?")
            Body("Prima registra il dispositivo: aprilo nello Scanner e tocca È il mio Flipper.")
            PrimaryButton("Vai allo Scanner") { ble.tool = BleTool.SCANNER }
        } else {
            SetupPanel(s, ble, device, known, sessions)
            SessionsPanel(s, own)
        }
    }
    val result: @Composable () -> Unit = {
        if (a.isNotEmpty() && b.isNotEmpty()) ComparisonPanels(s, device!!, a, b)
        else if (own.isNotEmpty()) Panel("Confronto") { Body("Segna almeno una sessione come A e una come B.") }
        Note(
            "In casa le riflessioni cambiano l'RSSI di vari dB spostando il telefono di pochi centimetri. Per confrontare davvero due modi tieni fermi telefono e dispositivo, alterna A e B e ripeti: " +
                "con almeno due sessioni per gruppo il confronto usa le medie delle sessioni e tiene conto anche di questa variabilità.",
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 660.dp) Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (part in listOf(setup, result)) Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { part() }
        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { setup(); result() }
    }
}

@Composable
private fun SetupPanel(s: ExperimentState, ble: BleState, device: KnownDevice, known: List<KnownDevice>, sessions: List<SessionRecord>) {
    val services = LocalServices.current
    val scanner = services.scanner
    val state by scanner.state.collectAsState()
    val devices by scanner.devices.collectAsState()
    val now = rememberNow()
    val address = s.address?.takeIf { it in device.addresses } ?: device.addresses.maxByOrNull { a -> devices.firstOrNull { it.address == a }?.lastSeenMillis ?: 0 }
    val r = s.recording
    Panel(if (r == null) "Nuova sessione" else "Sessione in corso: ${r.label}") {
        if (state.readiness != RadioReadiness.READY) ReadinessNote(state.readiness, "misurare l'RSSI", scanner::resolve)
        else if (!state.scanning) {
            if (r != null) Note("La scansione è ferma: riavviala per continuare a raccogliere campioni.", NoteKind.WARNING)
            PrimaryButton("Avvia la scansione", onClick = scanner::start)
        }
        state.error?.let { Note(it, NoteKind.ERROR) }
        if (r != null) {
            if (r.secondsToStart > 0) Body("Si comincia fra ${r.secondsToStart} s. Allontanati e non toccare i dispositivi.")
            else {
                ProgressBar(r.valid / r.wanted.toFloat())
                Body("${r.valid} campioni su ${r.wanted}, a ${fixed(r.distanceMeters, 2)} m")
                r.samples.lastOrNull()?.rssi?.let { Small("Ultimo RSSI: $it dBm") }
                if (r.samples.isEmpty()) Small("In attesa del primo pacchetto da ${r.address}.")
            }
            WrapRow {
                SecondaryButton("Ferma e salva", enabled = r.valid >= MIN_SAMPLES) { save(r, services); s.recording = null }
                SecondaryButton("Annulla") { s.recording = null }
            }
            Small("Lo schermo resta acceso da solo: a schermo spento Android smette di consegnare i pacchetti.")
            return@Panel
        }
        if (known.size > 1) { Small("Dispositivo"); ChipChoice(known, device, { it.alias }) { s.deviceId = it.id; s.address = null; s.groupA = emptySet(); s.groupB = emptySet() } }
        Small("Trasmissione da misurare: ${device.alias}")
        if (device.addresses.isEmpty()) Note("A questo dispositivo non è collegato nessun indirizzo. Aprilo nello Scanner e collegalo.")
        WrapRow(horizontal = 6.dp, vertical = 6.dp) {
            for (a in device.addresses) LabChip(source(a, devices, now), a == address) { s.address = a }
        }
        if (device.addresses.size == 1) {
            Small("C'è un solo indirizzo. Se l'altro modo del dispositivo ne usa uno diverso, apri quello nello Scanner e collegalo a ${device.alias}.")
            SecondaryButton("Vai allo Scanner") { ble.tool = BleTool.SCANNER }
        }
        val labels = (LABELS + sessions.filter { it.deviceId == device.id }.map { it.label }).distinct()
        LabField("Etichetta: il modo di funzionamento", s.label, mono = false) { s.label = it.take(40) }
        WrapRow(horizontal = 6.dp, vertical = 6.dp) { for (l in labels) LabChip(l, l == s.label) { s.label = l } }
        LabSlider("Distanza, misurata col metro", s.distance, 0.25..15.0, "${fixed(s.distance, 2)} m") { s.distance = Math.rint(it * 4) / 4 }
        Small("Campioni")
        ChipChoice(listOf(50, 100, 200, 500), s.wanted, { "$it" }) { s.wanted = it }
        Small("Attesa prima di cominciare")
        ChipChoice(listOf(0, 5, 15), s.delaySeconds, { "$it s" }) { s.delaySeconds = it }
        PrimaryButton("Registra la sessione", enabled = address != null && s.label.isNotBlank() && state.scanning) {
            s.recording = Recording(device.id, address!!, s.label.trim(), s.distance, s.wanted, s.delaySeconds)
        }
    }
}

private fun source(address: String, devices: List<SeenDevice>, now: Long): String {
    val d = devices.firstOrNull { it.address == address } ?: return "…${address.takeLast(5)}, non ricevuto"
    val what = d.beacon?.format?.label ?: d.name ?: "…${address.takeLast(5)}"
    return if (now - d.lastSeenMillis > 10_000) "$what, ${ago(now - d.lastSeenMillis)}" else "$what, ${d.rssi?.let { "$it dBm" } ?: "RSSI n.d."}"
}

private val DAY = SimpleDateFormat("d MMM, HH:mm", Locale.ITALY)
private fun rssi(l: List<SessionRecord>): DoubleArray = l.sortedBy { it.createdMillis }.flatMap { r -> r.samples.mapNotNull { it.rssi?.toDouble() } }.toDoubleArray()

@Composable
private fun SessionsPanel(s: ExperimentState, own: List<SessionRecord>) = Panel("Sessioni registrate") {
    val services = LocalServices.current
    if (own.isEmpty()) Small("Ancora nessuna. Registrane una per ogni modo, alla stessa distanza.")
    for (r in own) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val x = remember(r) { rssi(listOf(r)) }
        Column(Modifier.weight(1f)) {
            Body(r.label)
            Small("${fixed(r.distanceMeters, 2)} m, ${x.size} campioni" + if (x.isEmpty()) "" else ", media ${fixed(x.average(), 1)} dBm")
            Small(DAY.format(Date(r.createdMillis)))
        }
        LabChip("A", r.id in s.groupA) { s.groupB -= r.id; s.groupA = if (r.id in s.groupA) s.groupA - r.id else s.groupA + r.id }
        LabChip("B", r.id in s.groupB) { s.groupA -= r.id; s.groupB = if (r.id in s.groupB) s.groupB - r.id else s.groupB + r.id }
        SecondaryButton("Elimina") { s.groupA -= r.id; s.groupB -= r.id; services.sessions.delete(r.id) }
    }
}

/** Differences in the conditions that would make a comparison of the two modes misleading. */
private fun cautions(a: List<SessionRecord>, b: List<SessionRecord>): List<String> = buildList {
    val all = a + b
    if (all.map { it.distanceMeters }.distinct().size > 1) add("Le distanze non sono uguali: la differenza comprende anche l'effetto della distanza.")
    if (a.map { it.txPower }.toSet() != b.map { it.txPower }.toSet() && all.mapNotNull { it.txPower }.isNotEmpty()) add("La potenza dichiarata non è la stessa nei due gruppi, o in uno manca: parte della differenza può venire da lì.")
    if (all.mapNotNull { it.legacy }.distinct().size > 1) add("Uno usa annunci classici e l'altro estesi: possono viaggiare su canali e PHY diversi.")
}

private fun power(milliwatt: Double): String = power(milliwatt, milliwatt) { fixed(milliwatt * it, 2) }
private fun power(i: Interval): String = power(i.low, i.high) { "${fixed(i.low * it, 2)}; ${fixed(i.high * it, 2)}" }

/** Both ends of an interval share the unit that suits the lower one. */
private fun power(low: Double, high: Double, text: (scale: Double) -> String): String = when {
    low >= 1e-3 -> "${text(1e3)} µW"
    low >= 1e-6 || high >= 1e-5 -> "${text(1e6)} nW"
    else -> "${text(1e9)} pW"
}

@Composable
private fun CompareRow(name: String, a: String, b: String, header: Boolean = false) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    val style = MaterialTheme.typography.bodySmall
    Text(name, Modifier.weight(1.1f), style = style, color = Lab.TextDim)
    for ((text, color) in listOf(a to Lab.CyanText, b to Lab.AmberText)) Text(
        text, Modifier.weight(1f), style = if (header) style.copy(fontWeight = FontWeight.Bold) else style.copy(fontFamily = LocalMono.current),
        color = if (header) color else Lab.Text, textAlign = TextAlign.End,
    )
}

@Composable
private fun ComparisonPanels(s: ExperimentState, device: KnownDevice, a: List<SessionRecord>, b: List<SessionRecord>) {
    val services = LocalServices.current
    val xa = remember(a.map { it.id }) { rssi(a) }
    val xb = remember(b.map { it.id }) { rssi(b) }
    if (xa.size < MIN_SAMPLES || xb.size < MIN_SAMPLES) { Panel("Confronto") { Body("Servono almeno $MIN_SAMPLES campioni con RSSI valido per gruppo.") }; return }
    fun name(l: List<SessionRecord>) = l.map { it.label }.distinct().joinToString(" + ")
    val nameA = "A: ${name(a)}"
    val nameB = "B: ${name(b)}"
    val pa = remember(xa) { PowerSample(xa) }
    val pb = remember(xb) { PowerSample(xb) }
    val repeated = a.size >= 2 && b.size >= 2
    val c = remember(pa, pb, repeated, s.confidence) {
        fun means(l: List<SessionRecord>) = PowerSample(l.map { rssi(listOf(it)).average() }.toDoubleArray())
        if (repeated) PowerComparison(means(a), means(b), s.confidence) else PowerComparison(pa, pb, s.confidence)
    }
    fun range(i: Interval, digits: Int = 1) = "da ${fixed(i.low, digits)} a ${fixed(i.high, digits)}"

    Panel("Differenza di potenza ricevuta") {
        val strong = if (c.differenceDb >= 0) "A" else "B"
        val weak = if (c.differenceDb >= 0) "B" else "A"
        Text("${if (c.differenceDb >= 0) "+" else "−"}${fixed(abs(c.differenceDb), 1)} dB", style = MaterialTheme.typography.headlineSmall.copy(fontFamily = LocalMono.current), color = if (c.significant) Lab.Text else Lab.TextDim)
        Body(
            if (c.significant) "$strong arriva più forte di $weak. A meno B: ${range(c.differenceInterval)} dB, con confidenza ${(s.confidence * 100).roundToInt()}%."
            else "La differenza non si distingue da zero: A meno B va ${range(c.differenceInterval)} dB, con confidenza ${(s.confidence * 100).roundToInt()}%.",
        )
        CompareRow("In scala lineare, A diviso B", "Rapporto", "Intervallo", header = false)
        CompareRow("Potenza tipica", "${fixed(c.typicalRatio, 2)}×", range(c.typicalRatioInterval, 2))
        if (!repeated) CompareRow("Potenza media", "${fixed(c.meanPowerRatio, 2)}×", range(c.meanPowerRatioInterval, 2))
        Small("La potenza tipica viene dalla media dei dBm. " + if (repeated) "" else "La potenza media in milliwatt pesa di più i campioni forti, quindi i due rapporti differiscono se un gruppo oscilla più dell'altro.")
        Small("Valore p del test di Welch: ${if (c.pValue < 0.001) "sotto 0,001" else fixed(c.pValue, 3)}")
        ChipChoice(listOf(0.90, 0.95, 0.99), s.confidence, { "${(it * 100).roundToInt()}%" }) { s.confidence = it }
        Small(
            if (repeated) "Calcolato sulle medie di ${a.size} e ${b.size} sessioni: comprende anche quanto cambia il risultato da una sessione all'altra."
            else "Calcolato sui singoli campioni: vale per questa posizione dei dispositivi, non per il modo in generale.",
        )
        for (t in cautions(a, b)) Note(t, NoteKind.WARNING)
    }
    Panel("Distribuzione dell'RSSI") {
        val series = remember(xa, xb) {
            val low = minOf(xa.min(), xb.min()).roundToInt()
            val high = maxOf(xa.max(), xb.max()).roundToInt()
            fun bars(x: DoubleArray, name: String, color: Color, shift: Double) = Series(
                name, DoubleArray(high - low + 1) { low + it + shift }, DoubleArray(high - low + 1) { i -> 100.0 * x.count { it.roundToInt() == low + i } / x.size }, color, Draw.BARS, barWidth = 0.42,
            )
            listOf(bars(xa, nameA, Lab.Cyan, -0.21), bars(xb, nameB, Lab.Amber, 0.21))
        }
        Plot(
            series, Axis("RSSI", "dBm"), Axis("Campioni", "%", 0.0), height = 200.dp, cursors = false,
            guides = listOf(Guide(pa.summary.mean, "media A", Lab.CyanText), Guide(pb.summary.mean, "media B", Lab.AmberText)),
        )
        CompareRow("", nameA, nameB, header = true)
        CompareRow("Campioni", "${xa.size}", "${xb.size}")
        CompareRow("Campioni efficaci", "${pa.effectiveSize.roundToInt()}", "${pb.effectiveSize.roundToInt()}")
        CompareRow("Media, dBm", fixed(pa.summary.mean, 1), fixed(pb.summary.mean, 1))
        CompareRow("Intervallo della media", pa.meanInterval(s.confidence).let { "${fixed(it.low, 1)}; ${fixed(it.high, 1)}" }, pb.meanInterval(s.confidence).let { "${fixed(it.low, 1)}; ${fixed(it.high, 1)}" })
        CompareRow("Mediana, dBm", fixed(pa.summary.median, 1), fixed(pb.summary.median, 1))
        CompareRow("Deviazione standard, dB", fixed(pa.summary.sd, 1), fixed(pb.summary.sd, 1))
        CompareRow("Minimo e massimo", "${pa.summary.min.roundToInt()}; ${pa.summary.max.roundToInt()}", "${pb.summary.min.roundToInt()}; ${pb.summary.max.roundToInt()}")
        CompareRow("Potenza media", power(pa.meanMilliwatt), power(pb.meanMilliwatt))
        CompareRow("Suo intervallo", power(pa.milliwattInterval(s.confidence)), power(pb.milliwattInterval(s.confidence)))
        Small("Pacchetti vicini nel tempo hanno RSSI simili e portano meno informazione: i campioni efficaci tengono conto di questa autocorrelazione.")
        val csv = {
            Export.csv(
                listOf("group", "session", "label", "distance_m", "time_ms", "rssi_dbm"),
                listOf("A" to a, "B" to b).flatMap { (g, l) -> l.flatMap { r -> r.samples.map { listOf(g, r.id, r.label, r.distanceMeters, it.timeMillis, it.rssi) } } },
            )
        }
        val outcome = mapOf(
            "device" to device.alias, "a" to name(a), "b" to name(b), "sessions_a" to a.size, "sessions_b" to b.size, "difference_db" to c.differenceDb,
            "difference_low_db" to c.differenceInterval.low, "difference_high_db" to c.differenceInterval.high, "power_ratio" to c.typicalRatio, "confidence" to s.confidence, "p_value" to c.pValue,
        )
        WrapRow {
            SecondaryButton("Salva in archivio") {
                services.experiments.save("RSSI", "${name(a)} e ${name(b)}", "Differenza ${fixed(c.differenceDb, 1)} dB, ${range(c.differenceInterval)}", true, outcome, csv())
            }
            SecondaryButton("CSV") { services.files.export("radiolab-comparison.csv", "text/csv", csv()) }
            SecondaryButton("JSON") {
                services.files.export(
                    "radiolab-comparison.json", "application/json",
                    Export.json(outcome + ("samples" to listOf("A" to a, "B" to b).flatMap { (g, l) -> l.map { r -> mapOf("group" to g, "label" to r.label, "distance_m" to r.distanceMeters, "rssi_dbm" to r.samples.map { it.rssi }) } })),
                )
            }
        }
    }
}
