package app.radiolab.ui.subghz

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.radiolab.core.Export
import app.radiolab.core.Tr
import app.radiolab.core.ble.Origin
import app.radiolab.core.stats.Descriptive
import app.radiolab.core.stats.Histogram
import app.radiolab.core.subghz.Pulse
import app.radiolab.core.subghz.PulseAnalysis
import app.radiolab.core.subghz.PulseChannel
import app.radiolab.core.subghz.PulseFilter
import app.radiolab.core.subghz.SubFile
import app.radiolab.core.subghz.SubFormatException
import app.radiolab.core.subghz.SubParser
import app.radiolab.core.subghz.SyntheticProtocol
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.Expandable
import app.radiolab.ui.components.LabChip
import app.radiolab.ui.components.LabPane
import app.radiolab.ui.components.LabSlider
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.OriginTag
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.SeedRow
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.ToolTabs
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Draw
import app.radiolab.ui.plot.Guide
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.Series
import app.radiolab.core.plot.compact
import app.radiolab.core.plot.fixed
import app.radiolab.ui.theme.Lab
import java.util.Random
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class SubTool(label: Tr) {
    PROTOCOLS(Tr("Trasmettitore virtuale", "Virtual transmitter")), ANALYSIS(Tr("Analisi degli impulsi", "Pulse analysis")), GUIDE(Tr("Registrare col Flipper", "Recording with the Flipper"));

    val label: String by label
}

@Stable
class SubGhzState {
    var tool by mutableStateOf(SubTool.PROTOCOLS)

    // Virtual transmitter and receiver
    var protocol by mutableStateOf(SyntheticProtocol.WEATHER)
    val values = mutableStateMapOf<Pair<SyntheticProtocol, Int>, Double>()
    var channel by mutableStateOf(PulseChannel())
    var seed by mutableStateOf(1L)

    // Analysis
    var file by mutableStateOf<SubFile?>(null)
    var fileName by mutableStateOf<String?>(null)
    var fileError by mutableStateOf<String?>(null)
    var group by mutableStateOf<Int?>(null)
    var gapMillis by mutableStateOf(5.0)
    var glitchMicros by mutableStateOf(0.0)
    var pulseFilter by mutableStateOf(PulseFilter.ALL)
    var clusters by mutableStateOf<Int?>(null)
    var maxMillis by mutableStateOf(3.0)

    fun value(i: Int): Double = values[protocol to i] ?: protocol.fields[i].default
    fun currentValues(): List<Double> = protocol.fields.indices.map { value(it) }

    fun load(name: String, text: String) {
        tool = SubTool.ANALYSIS
        group = null
        clusters = null
        try {
            file = SubParser.parse(text)
            fileName = name
            fileError = null
        } catch (e: SubFormatException) {
            file = null
            fileName = null
            fileError = e.message
        }
    }
}

/** Keep at the root of the app: collects files picked or shared by other apps. */
@Composable
fun SubFileReceiver(s: SubGhzState, onReceived: () -> Unit) {
    val files = LocalServices.current.files
    val imported by files.imported.collectAsState()
    LaunchedEffect(imported) {
        imported?.let {
            s.load(it.name, it.text)
            files.consumeImported()
            onReceived()
        }
    }
}

@Composable
fun SubGhzScreen(s: SubGhzState) {
    Column(Modifier.fillMaxSize()) {
        ToolTabs(SubTool.values().toList(), s.tool, { it.label }) { s.tool = it }
        when (s.tool) {
            SubTool.PROTOCOLS -> ProtocolTool(s)
            SubTool.ANALYSIS -> AnalysisTool(s)
            SubTool.GUIDE -> GuideTool(s)
        }
    }
}

@Composable
fun rememberVirtualReception(s: SubGhzState): List<Pulse> {
    val values = s.currentValues()
    return remember(s.protocol, values, s.channel, s.seed) { s.channel.apply(s.protocol.transmit(values), Random(s.seed)) }
}

private fun wave(label: String, pulses: List<Pulse>, color: androidx.compose.ui.graphics.Color, shift: Double = 0.0, start: Double = 0.0): Series {
    val x = DoubleArray(pulses.size + 1)
    val y = DoubleArray(pulses.size + 1)
    var t = start
    for ((i, p) in pulses.withIndex()) {
        x[i] = t / 1000
        y[i] = (if (p.high) 0.8 else 0.0) + shift
        t += p.micros
    }
    x[pulses.size] = t / 1000
    y[pulses.size] = shift
    return Series(label, x, y, color, Draw.STEP, width = 1.5f)
}

@Composable
fun ProtocolPlots(s: SubGhzState, received: List<Pulse>) {
    val sent = remember(s.protocol, s.currentValues()) { s.protocol.transmit(s.currentValues()) }
    val ideal = remember(sent, received) {
        // The two signals are aligned by dropping the initial noise, which lasts as long as the first random pulses.
        val decoded = s.protocol.receive(received).firstOrNull()
        val lead = decoded?.let { d -> received.take(d.startPulse).sumOf { it.micros } } ?: 0.0
        val preamble = if (s.protocol == SyntheticProtocol.SOIL) 24 * s.protocol.timeUnit else 0.0
        listOf(wave(tr("Trasmesso", "Transmitted"), sent, Lab.Amber, 1.1, max(0.0, lead - preamble)), wave(tr("Ricevuto", "Received"), received, Lab.Cyan))
    }
    Plot(ideal, Axis(tr("Tempo", "Time"), "ms"), Axis(tr("Livello, tracce separate", "Level, separate traces"), min = -0.15, max = 2.1), height = 190.dp)
}

@Composable
fun DecodedPanel(s: SubGhzState, received: List<Pulse>) {
    val packets = remember(received, s.protocol) { s.protocol.receive(received) }
    Panel(tr("Ricevitore virtuale", "Virtual receiver"), trailing = { OriginTag(Origin.SIMULATED) }) {
        val good = packets.firstOrNull { it.valid }
        Reading(tr("Messaggi trovati", "Messages found"), "${packets.size}")
        Reading(tr("Con controllo corretto", "With a correct check"), "${packets.count { it.valid }}", color = if (good != null) Lab.Good else Lab.Critical)
        when {
            good != null -> s.protocol.fields.forEachIndexed { i, f -> Reading(f.name, fixed(good.values[i], decimals(f.scale)) + if (f.unit.isEmpty()) "" else " ${f.unit}", color = Lab.AmberText) }
            packets.isNotEmpty() -> Note(tr("Il messaggio c'è, ma il controllo non torna: atteso 0x%02X, ricevuto 0x%02X. Il pacchetto va scartato.", "The message is there, but the check does not match: expected 0x%02X, received 0x%02X. The packet must be discarded.").format(packets[0].checkComputed, packets[0].checkReceived), NoteKind.WARNING)
            else -> Note(tr("Nessun messaggio riconosciuto. Riduci jitter o disturbi.", "No message recognised. Reduce jitter or glitches."), NoteKind.WARNING)
        }
    }
}

private fun decimals(scale: Double) = if (scale >= 1) 0 else 1

@Composable
private fun ProtocolTool(s: SubGhzState) {
    val received = rememberVirtualReception(s)
    val services = LocalServices.current
    LabPane(
        plots = { wide ->
            ProtocolPlots(s, received)
            DecodedPanel(s, received)
            if (wide) PacketLayout(s)
        },
        controls = {
            Panel(tr("Protocollo", "Protocol")) {
                ChipChoice(SyntheticProtocol.values().toList(), s.protocol, { it.title }) { s.protocol = it }
                Reading(tr("Codifica", "Code"), s.protocol.coding)
                Reading(tr("Controllo", "Check"), s.protocol.checkName.substringBefore(" ("))
                Small(tr("Protocolli di fantasia, inventati per RadioLab: non corrispondono a prodotti in commercio.", "Fictional protocols, invented for RadioLab: they do not correspond to commercial products."))
            }
            Panel(tr("Trasmettitore virtuale", "Virtual transmitter")) {
                s.protocol.fields.forEachIndexed { i, f ->
                    if (f.name == tr("Riservato", "Reserved")) return@forEachIndexed
                    val v = f.fromRaw(f.toRaw(s.value(i)))
                    LabSlider(f.name, v, f.min..f.max, fixed(v, decimals(f.scale)) + if (f.unit.isEmpty()) "" else " ${f.unit}") { s.values[s.protocol to i] = it }
                }
            }
            Panel(tr("Canale", "Channel")) {
                LabSlider("Jitter σ", s.channel.jitterMicros, 0.0..150.0, "${fixed(s.channel.jitterMicros, 0)} µs") { s.channel = s.channel.copy(jitterMicros = it) }
                LabSlider(tr("Errore di clock", "Clock error"), s.channel.clockErrorPercent, -30.0..30.0, "${fixed(s.channel.clockErrorPercent, 0)} %") { s.channel = s.channel.copy(clockErrorPercent = it) }
                LabSlider(tr("Disturbi per impulso", "Glitches per pulse"), s.channel.glitchProbability, 0.0..0.2, "${fixed(s.channel.glitchProbability * 100, 1)} %") { s.channel = s.channel.copy(glitchProbability = it) }
                LabSwitch(tr("Rumore prima e dopo", "Noise before and after"), s.channel.idleNoise) { s.channel = s.channel.copy(idleNoise = it) }
                SeedRow(s.seed) { s.seed = it }
            }
            PacketLayoutIfNarrow(s)
            Expandable(tr("Documentazione del protocollo", "Protocol documentation")) {
                Body(s.protocol.documentation)
                Body(tr("Controllo: ${s.protocol.checkName}.", "Check: ${s.protocol.checkName}."))
                for (f in s.protocol.fields) Small(tr("${f.name}, ${f.bits} bit. ${f.explanation}", "${f.name}, ${f.bits} bits. ${f.explanation}"))
            }
            WrapRow {
                PrimaryButton(tr("Analizza gli impulsi", "Analyse the pulses")) {
                    s.file = null; s.fileName = null; s.fileError = null; s.group = null; s.tool = SubTool.ANALYSIS
                }
                SecondaryButton(tr("Salva in archivio", "Save to archive")) {
                    services.experiments.save(
                        "Sub-GHz", tr("${s.protocol.title}, simulato", "${s.protocol.title}, simulated"), tr("${received.size} impulsi", "${received.size} pulses"), false,
                        mapOf("protocol" to s.protocol.title, "jitter_us" to s.channel.jitterMicros, "clock_error_percent" to s.channel.clockErrorPercent, "glitches" to s.channel.glitchProbability, "seed" to s.seed) +
                            s.protocol.fields.mapIndexed { i, f -> f.name to s.value(i) },
                        pulsesCsv(received),
                    )
                }
            }
            Note(tr("Il segnale esiste solo nella memoria del telefono: niente viene trasmesso via radio.", "The signal exists only in the phone's memory: nothing is transmitted by radio."), NoteKind.WARNING)
        },
    )
}

@Composable
private fun PacketLayoutIfNarrow(s: SubGhzState) = Expandable(tr("Bit del pacchetto", "Packet bits")) { PacketBits(s) }

@Composable
private fun PacketLayout(s: SubGhzState) = Panel(tr("Bit del pacchetto", "Packet bits")) { PacketBits(s) }

@Composable
private fun PacketBits(s: SubGhzState) {
    val bits = s.protocol.packetBits(s.currentValues())
    var pos = 0
    for (f in s.protocol.fields) {
        Reading(f.name, bits.copyOfRange(pos, pos + f.bits).joinToString(""))
        pos += f.bits
    }
    Reading(tr("Controllo", "Check"), bits.copyOfRange(pos, pos + 8).joinToString(""), color = Lab.CyanText)
}

fun pulsesCsv(pulses: List<Pulse>): String {
    var t = 0.0
    return Export.csv(listOf("start_us", "level", "duration_us"), pulses.map { p -> listOf(t, if (p.high) 1 else 0, p.micros).also { t += p.micros } })
}

@Composable
private fun AnalysisTool(s: SubGhzState) {
    val services = LocalServices.current
    val virtual = rememberVirtualReception(s)
    val file = s.file
    val source = if (file != null) file.pulses else virtual
    val clean = remember(source, s.glitchMicros) { PulseAnalysis.removeGlitches(source, s.glitchMicros) }
    val groups = remember(clean, s.gapMillis) { PulseAnalysis.split(clean, s.gapMillis * 1000) }
    val pulses = s.group?.let { groups.getOrNull(it) }?.let { clean.subList(it.startIndex, it.endIndex) } ?: clean
    LabPane(
        plots = {
            s.fileError?.let { Note(it, NoteKind.ERROR) }
            if (pulses.isNotEmpty()) PulsePlots(s, pulses) else Note(tr("Questo file non contiene impulsi da analizzare.", "This file contains no pulses to analyse."), NoteKind.WARNING)
        },
        controls = {
            Panel(s.fileName ?: tr("Segnale del trasmettitore virtuale", "Signal from the virtual transmitter"), trailing = { OriginTag(if (file != null) Origin.MEASURED else Origin.SIMULATED) }) {
                PrimaryButton(tr("Apri un file .sub", "Open a .sub file"), onClick = services.files::pickSub)
                if (file != null) {
                    Reading(tr("Frequenza", "Frequency"), file.frequency?.let { "${fixed(it / 1e6, 3)} MHz" } ?: tr("non indicata", "not stated"))
                    Reading("Preset", file.presetDescription)
                    Reading(tr("Durata", "Duration"), "${fixed(file.totalMicros / 1000, 1)} ms")
                    if (!file.isRaw) Reading(tr("Protocollo", "Protocol"), file.protocol ?: tr("sconosciuto", "unknown"))
                    for (w in file.warnings) Note(w)
                    if (file.hasLocation) Note(tr("Il file contiene le coordinate del luogo di registrazione: toglile prima di condividerlo.", "The file contains the coordinates of the recording place: remove them before sharing it."), NoteKind.WARNING)
                    SecondaryButton(tr("Torna al segnale virtuale", "Back to the virtual signal")) { s.file = null; s.fileName = null; s.group = null }
                }
                Reading(tr("Impulsi e pause", "Pulses and gaps"), "${clean.size}")
            }
            if (clean.isNotEmpty()) {
                Panel(tr("Raffiche", "Bursts")) {
                    LabSlider(tr("Pausa che separa due raffiche", "Gap that separates two bursts"), s.gapMillis, 1.0..50.0, "${fixed(s.gapMillis, 0)} ms") { s.gapMillis = Math.rint(it); s.group = null }
                    WrapRow(horizontal = 6.dp, vertical = 6.dp) {
                        LabChip(tr("Tutto", "Everything"), s.group == null) { s.group = null }
                        groups.take(24).forEachIndexed { i, g -> LabChip("${i + 1}: ${g.count}", s.group == i) { s.group = i } }
                    }
                    Small(tr("Accanto al numero della raffica c'è quanti impulsi e pause contiene.", "Next to the burst number is how many pulses and gaps it contains.") + if (groups.size > 24) tr(" Mostrate le prime 24 su ${groups.size}.", " Showing the first 24 of ${groups.size}.") else "")
                }
                Panel(tr("Pulizia e gruppi", "Cleaning and groups")) {
                    LabSlider(tr("Ignora disturbi sotto", "Ignore glitches below"), s.glitchMicros, 0.0..200.0, "${fixed(s.glitchMicros, 0)} µs") { s.glitchMicros = Math.rint(it / 10) * 10; s.group = null }
                    LabSlider(tr("Istogramma fino a", "Histogram up to"), s.maxMillis, 0.5..20.0, "${fixed(s.maxMillis, 1)} ms") { s.maxMillis = it }
                    ChipChoice(PulseFilter.values().toList(), s.pulseFilter, { it.label }) { s.pulseFilter = it }
                    Small(tr("Numero di gruppi", "Number of groups"))
                    ChipChoice(listOf<Int?>(null, 1, 2, 3, 4, 5, 6), s.clusters, { it?.toString() ?: tr("Automatico", "Automatic") }) { s.clusters = it }
                }
                PulseStatistics(s, pulses)
                WrapRow {
                    SecondaryButton(tr("Salva in archivio", "Save to archive")) {
                        services.experiments.save("Sub-GHz", tr("Analisi di ${s.fileName ?: s.protocol.title}", "Analysis of ${s.fileName ?: s.protocol.title}"), tr("${pulses.size} impulsi", "${pulses.size} pulses"), file != null, mapOf("frequency_hz" to file?.frequency, "preset" to file?.preset), pulsesCsv(pulses.take(20_000)))
                    }
                    SecondaryButton(tr("Esporta CSV", "Export CSV")) { services.files.export("radiolab-impulsi.csv", "text/csv", pulsesCsv(pulses)) }
                }
            }
        },
    )
}

@Composable
fun PulsePlots(s: SubGhzState, pulses: List<Pulse>) {
    val series = remember(pulses) { listOf(wave(tr("Segnale demodulato", "Demodulated signal"), pulses, Lab.Cyan)) }
    Plot(series, Axis(tr("Tempo", "Time"), "ms"), Axis(tr("Livello", "Level"), min = -0.15, max = 1.0), height = 130.dp)
    val d = remember(pulses, s.pulseFilter, s.maxMillis) { PulseAnalysis.durations(pulses, s.pulseFilter, s.maxMillis * 1000) }
    if (d.isNotEmpty()) {
        val report = remember(d, s.clusters) { PulseAnalysis.report(d, s.clusters) }!!
        val hist = remember(d) {
            // Bins tied to cluster width, not to the range: this way typical durations stay distinct.
            val h = Histogram.of(d, min(150, max(40, (d.maxOrNull()!! / 25).roundToInt())), 0.0, d.maxOrNull()!! * 1.02)
            listOf(Series(tr("Conteggio", "Count"), h.centers, DoubleArray(h.counts.size) { h.counts[it].toDouble() }, Lab.Cyan, Draw.BARS, barWidth = h.edges[1] - h.edges[0]))
        }
        Plot(hist, Axis(tr("Durata", "Duration"), "µs"), Axis(tr("Conteggio", "Count")), height = 170.dp, guides = report.clusters.map { Guide(it.center, "${it.center.roundToInt()}", Lab.Amber) })
    }
    val auto = remember(pulses) {
        val total = pulses.sumOf { it.micros }
        val step = max(20.0, min(total / 4000, 100.0))
        val x = PulseAnalysis.sample(pulses, step, 8000)
        // Lags long enough to show the peak caused by the repeated message.
        val r = Descriptive.autocorrelation(x, min(x.size * 2 / 3, 2000).coerceAtLeast(1))
        listOf(Series.sampled(tr("Autocorrelazione", "Autocorrelation"), r, step / 1000, Lab.Violet))
    }
    Plot(auto, Axis(tr("Ritardo", "Delay"), "ms"), Axis(tr("Autocorrelazione", "Autocorrelation"), min = -1.0, max = 1.05), height = 140.dp)
}

@Composable
private fun PulseStatistics(s: SubGhzState, pulses: List<Pulse>) {
    val d = remember(pulses, s.pulseFilter, s.maxMillis) { PulseAnalysis.durations(pulses, s.pulseFilter, s.maxMillis * 1000) }
    val r = remember(d, s.clusters) { PulseAnalysis.report(d, s.clusters) } ?: return
    Panel(tr("Statistica delle durate", "Statistics of the durations")) {
        Reading(tr("Conteggio", "Count"), "${r.summary.n}")
        Reading(tr("Media", "Medium"), "${fixed(r.summary.mean, 1)} µs")
        Reading(tr("Deviazione standard", "Standard deviation"), "${fixed(r.summary.sd, 1)} µs")
        Reading(tr("Mediana", "Median"), "${fixed(r.summary.median, 1)} µs")
        r.timeUnit?.let { Reading(tr("Unità di tempo stimata", "Estimated time unit"), "${fixed(it, 0)} µs", color = Lab.AmberText) }
        Reading(tr("Jitter relativo", "Relative jitter"), "${compact(r.relativeJitter * 100, 2)} %")
    }
    Panel(tr("Gruppi di durate", "Duration groups")) {
        Mono(tr("centro µs     σ µs   conteggio  × unità", "centre µs     σ µs       count    × unit"), color = Lab.TextDim)
        for (c in r.clusters) Mono(
            fixed(c.center, 0).padStart(9) + fixed(c.sd, 1).padStart(9) + "${c.count}".padStart(12) + (r.timeUnit?.let { fixed(c.center / it, 2) } ?: "–").padStart(9),
        )
        Small(tr("Se i rapporti con l'unità sono vicini a numeri interi (1, 2, 3…) hai trovato la struttura temporale del protocollo.", "If the ratios to the unit are close to whole numbers (1, 2, 3…) you have found the time structure of the protocol."))
    }
}

@Composable
private fun GuideTool(s: SubGhzState) {
    val files = LocalServices.current.files
    LabPane(
        plots = {
            Panel(tr("Registrare col Flipper Zero", "Recording with the Flipper Zero")) {
                Body(tr("1. Sul Flipper apri Sub-GHz, poi Read RAW.", "1. On the Flipper open Sub-GHz, then Read RAW."))
                Body(tr("2. In Config imposta frequenza e modulazione. In Europa quasi tutti i sensori da giardino e meteo usano 433,92 MHz con AM650, altri 868,35 MHz.", "2. Under Config set frequency and modulation. In Europe almost all garden and weather sensors use 433.92 MHz with AM650, others 868.35 MHz."))
                Body(tr("3. Premi REC, fai trasmettere il tuo sensore, premi Stop e poi Save.", "3. Press REC, make your sensor transmit, press Stop and then Save."))
                Body(tr("4. Collega il Flipper alla sua app per telefono, apri l'archivio, scegli il file e condividilo con RadioLab. In alternativa copialo dalla microSD, cartella subghz.", "4. Connect the Flipper to its phone app, open the archive, choose the file and share it with RadioLab. Alternatively copy it from the microSD, folder subghz."))
                PrimaryButton(tr("Apri un file .sub", "Open a .sub file"), onClick = files::pickSub)
            }
        },
        controls = {
            Panel(tr("Cosa registrare", "What to record")) {
                Body(tr("Un tuo sensore meteo, un termometro da esterno, un anemometro: trasmettono da soli ogni minuto circa, sempre nello stesso formato, e i valori li leggi sul loro schermo. È il modo ideale per imparare.", "Your own weather sensor, an outdoor thermometer, an anemometer: they transmit by themselves every minute or so, always in the same format, and you can read the values on their screen. It is the ideal way to learn."))
            }
            Panel(tr("Cosa vede il Flipper", "What the Flipper sees")) {
                Body(tr("Il file RAW non contiene l'onda radio: contiene le durate degli impulsi già demodulati dal chip CC1101, in microsecondi. Positive quando la portante c'è, negative quando manca.", "The RAW file does not contain the radio wave: it contains the durations of the pulses already demodulated by the CC1101 chip, in microseconds. Positive when the carrier is there, negative when it is not."))
                Body(tr("Perciò qui si può studiare il tempo e la codifica, ma non lo spettro a radiofrequenza, la potenza o la fase.", "So here you can study timing and coding, but not the radio-frequency spectrum, the power or the phase."))
            }
            Note(tr("Laboratorio di sola lettura: RadioLab non crea file .sub e non ritrasmette. Studia solo dispositivi tuoi. I telecomandi di auto e cancelli usano codici che cambiano a ogni pressione: ripeterli può mandare fuori sincronismo l'originale.", "Read-only lab: RadioLab does not create .sub files and does not retransmit. Study only your own devices. Car and gate remotes use codes that change at every press: replaying them can put the original out of sync."), NoteKind.WARNING)
        },
    )
}
