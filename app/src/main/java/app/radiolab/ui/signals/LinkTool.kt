package app.radiolab.ui.signals

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.radiolab.core.Export
import app.radiolab.core.dsp.LineCode
import app.radiolab.core.dsp.Link
import app.radiolab.core.dsp.LinkParams
import app.radiolab.core.dsp.LinkResult
import app.radiolab.core.dsp.Modulation
import app.radiolab.core.dsp.PulseShape
import app.radiolab.core.dsp.Signals
import app.radiolab.core.dsp.SpectrumAnalyzer
import app.radiolab.core.dsp.Window
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.LabPane
import app.radiolab.ui.components.LabSlider
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.ScrollingChoice
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.SeedRow
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Draw
import app.radiolab.ui.plot.Guide
import app.radiolab.ui.plot.HeatData
import app.radiolab.ui.plot.Heatmap
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.PlotState
import app.radiolab.ui.plot.Series
import app.radiolab.ui.plot.fixed
import app.radiolab.ui.plot.rememberPlotState
import app.radiolab.ui.theme.Lab
import java.util.Random
import kotlin.math.PI
import kotlin.math.hypot

const val MAX_BITS = 96
private const val CARRIER_PER_SYMBOL = 4.0

@Composable
fun rememberLink(bits: String, params: LinkParams): LinkResult? = remember(bits, params) {
    Signals.parseBits(bits).take(MAX_BITS).toIntArray().takeIf { it.isNotEmpty() }?.let { Link.run(it, params) }
}

private fun time(r: LinkResult, n: Int) = (n - r.firstSymbolIndex).toDouble() / r.params.samplesPerSymbol
private fun axis(r: LinkResult) = Axis("Tempo", "simboli", -0.5, r.symbols.size + if (r.params.pulse == PulseShape.RRC && r.params.modulation != Modulation.FSK) 10.5 else 1.5)
private fun sampled(r: LinkResult, label: String, y: DoubleArray, color: androidx.compose.ui.graphics.Color, width: Float = 1.6f, dashed: Boolean = false) =
    Series.sampled(label, y, 1.0 / r.params.samplesPerSymbol, color, time(r, 0), width = width, dashed = dashed)

/** One of the observation points along the chain. */
@Composable
fun LinkPlot(r: LinkResult, view: LinkView, height: Dp = 210.dp, state: PlotState = rememberPlotState()) {
    val m = r.params.modulation
    val fsk = m == Modulation.FSK
    val qpsk = m == Modulation.QPSK
    val envelope = m == Modulation.OOK || m == Modulation.ASK
    when (view) {
        LinkView.CHIPS -> {
            val per = 1.0 / m.bitsPerSymbol
            val series = remember(r) {
                val c = r.params.lineCode.chipsPerBit * per
                fun steps(v: IntArray, d: Double, shift: Double) = DoubleArray(v.size + 1) { it * d } to DoubleArray(v.size + 1) { v[it.coerceAtMost(v.size - 1)] * 0.8 + shift }
                val (bx, by) = steps(r.bits, c, 2.4)
                val (cx, cy) = steps(r.chips, per, 1.2)
                val (dx, dy) = steps(r.decodedBits, c, 0.0)
                listOf(Series("Bit trasmessi", bx, by, Lab.Amber, Draw.STEP), Series("Chip dopo la codifica", cx, cy, Lab.Violet, Draw.STEP), Series("Bit decodificati", dx, dy, Lab.Cyan, Draw.STEP))
            }
            Plot(series, Axis("Tempo", "simboli"), Axis("Livelli logici, separati", min = -0.2, max = 3.5), height = height, state = state, cursors = false)
        }
        LinkView.TRANSMITTED -> {
            val series = remember(r) {
                val pass = r.transmitted.toPassband(CARRIER_PER_SYMBOL / r.params.samplesPerSymbol)
                val list = arrayListOf(sampled(r, "Onda a radiofrequenza (portante rallentata)", pass, Lab.Cyan, 1.2f))
                if (fsk) list += sampled(r, "Frequenza istantanea (relativa)", DoubleArray(r.transmitted.size) { n ->
                    val k = Math.floorDiv(n - r.firstSymbolIndex, r.params.samplesPerSymbol)
                    if (k in 0 until r.symbols.size) r.symbols.re[k] else Double.NaN
                }, Lab.Amber) else {
                    list += sampled(r, if (qpsk) "Componente I" else "Banda base", r.transmitted.re, Lab.Amber)
                    if (qpsk) list += sampled(r, "Componente Q", r.transmitted.im, Lab.Rose)
                }
                list
            }
            Plot(series, axis(r), Axis("Ampiezza", min = -1.9, max = 1.9), height = height, state = state)
        }
        LinkView.RECEIVED -> {
            val series = remember(r) {
                if (envelope) listOf(sampled(r, "Inviluppo |x| ricevuto", r.received.magnitude(), Lab.Cyan, 1.1f), sampled(r, "Trasmesso", r.transmitted.re, Lab.Amber, dashed = true))
                else listOf(sampled(r, "I ricevuta", r.received.re, Lab.Cyan, 1.1f), sampled(r, "Q ricevuta", r.received.im, Lab.Rose, 1.1f))
            }
            Plot(series, axis(r), Axis("Ampiezza"), height = height, state = state)
        }
        LinkView.FILTERED -> {
            val series = remember(r) {
                val y = if (envelope) r.filtered.magnitude() else r.filtered.re
                val list = arrayListOf(sampled(r, when { envelope -> "Inviluppo filtrato"; fsk -> "|y₁| − |y₀|"; else -> "I filtrata" }, y, Lab.Cyan))
                if (qpsk) list += sampled(r, "Q filtrata", r.filtered.im, Lab.Rose)
                list += Series("Istanti di decisione", DoubleArray(r.sampleIndices.size) { time(r, r.sampleIndices[it]) }, DoubleArray(r.sampleIndices.size) { y[r.sampleIndices[it]] }, Lab.Amber, Draw.POINTS, pointRadius = 3.5f)
                list
            }
            val threshold = when (m) { Modulation.OOK -> 0.5; Modulation.ASK -> (1 + r.params.askLow) / 2; else -> 0.0 }
            Plot(series, axis(r), Axis("Ampiezza"), height = height, state = state, guides = listOf(Guide(threshold, "soglia", Lab.TextDim, vertical = false)))
        }
        LinkView.CONSTELLATION -> {
            val series = remember(r) {
                val ideal = r.symbols.re.indices.map { r.symbols.re[it] to r.symbols.im[it] }.distinct()
                listOf(
                    Series(if (fsk) "Campioni |y₁| − |y₀|" else "Campioni", r.samples.re, r.samples.im, Lab.Cyan, Draw.POINTS),
                    Series("Punti ideali", ideal.map { it.first }.toDoubleArray(), ideal.map { it.second }.toDoubleArray(), Lab.Amber, Draw.POINTS, pointRadius = 5f),
                )
            }
            Plot(series, Axis("I", min = -1.8, max = 1.8), Axis("Q", min = -1.8, max = 1.8), height = height + 60.dp, cursors = false, equalAspect = true)
        }
        LinkView.EYE -> {
            val series = remember(r) {
                Link.eyeTraces(r).mapIndexed { i, t -> Series.sampled("Due simboli sovrapposti", t, 1.0 / r.params.samplesPerSymbol, Lab.Cyan.copy(alpha = 0.55f), -1.0, width = 1.1f).let { if (i == 0) it else Series(it.label, it.x, it.y, it.color, width = it.width, inLegend = false) } }
            }
            Plot(series, Axis("Tempo dall'istante di decisione", "simboli", -1.0, 1.0), Axis("Ampiezza"), height = height, state = state, guides = listOf(Guide(0.0, "decisione", Lab.Amber)))
        }
        LinkView.SYNC -> {
            val series = remember(r) { listOf(Series("Metrica di sincronismo", r.timingCandidates, r.timingMetric, Lab.Cyan)) }
            Plot(series, Axis("Ritardo provato", "simboli", -0.5, 0.5), Axis("Metrica"), height = height, state = state, guides = listOf(Guide(r.params.timingOffset, "vero", Lab.Rose), Guide(r.chosenTiming, "scelto", Lab.Amber)))
        }
        LinkView.SPECTRUM -> {
            val series = remember(r) {
                val fs = r.params.samplesPerSymbol.toDouble()
                val a = SpectrumAnalyzer.complex(r.received, fs, Window.HANN, 2048)
                val b = SpectrumAnalyzer.complex(r.transmitted, fs, Window.HANN, 2048)
                listOf(Series("Ricevuto", a.frequencies, a.db, Lab.Cyan, width = 1.1f), Series("Trasmesso", b.frequencies, b.db, Lab.Amber, width = 1.4f))
            }
            Plot(series, Axis("Frequenza rispetto alla portante", "× Rs", -8.0, 8.0), Axis("Livello", "dB", -80.0, 5.0), height = height, state = state)
        }
        LinkView.SPECTROGRAM -> {
            val data = remember(r) {
                val sps = r.params.samplesPerSymbol
                val s = SpectrumAnalyzer.spectrogram(r.received, sps.toDouble(), 32, 4)
                val keep = s.frequencies.indices.filter { s.frequencies[it] in -8.0..8.0 }
                HeatData(DoubleArray(s.times.size) { s.times[it] - 1 }, DoubleArray(keep.size) { s.frequencies[keep[it]] }, Array(s.db.size) { t -> DoubleArray(keep.size) { s.db[t][keep[it]] } })
            }
            Heatmap(data, Axis("Tempo", "simboli"), Axis("Frequenza", "× Rs"), "dB", -32.0, 0.0, height = height)
        }
    }
}

@Composable
fun BitEntry(s: SignalsState) {
    val count = Signals.parseBits(s.bitText).size
    LabField(
        "Sequenza di bit ($count)", s.bitText,
        error = when { count == 0 -> "Scrivi almeno uno 0 o un 1"; count > MAX_BITS -> "Sono usati solo i primi $MAX_BITS bit"; else -> null },
    ) { t -> s.bitText = t.filter { it == '0' || it == '1' || it == ' ' }.take(400) }
    WrapRow(horizontal = 6.dp, vertical = 6.dp) {
        SecondaryButton("Casuali") { s.bitText = Signals.randomBits(24, Random()).joinToString("") }
        SecondaryButton("Alternati") { s.bitText = "10".repeat(12) }
        SecondaryButton("Testo \"RF\"") { s.bitText = Signals.textToBits("RF").joinToString("") }
    }
}

@Composable
fun LinkSummary(r: LinkResult) {
    Panel("Risultato") {
        Mono("TX " + r.bits.joinToString(""), color = Lab.AmberText)
        Mono("RX " + r.decodedBits.joinToString(""), color = Lab.CyanText)
        Reading("Bit sbagliati", "${r.bitErrors} su ${r.bits.size}", color = if (r.bitErrors == 0) Lab.Good else Lab.Critical)
        if (r.params.lineCode != LineCode.NRZ) Reading("Violazioni di codice viste", "${r.violations}")
        if (r.params.noise) Reading("SNR per campione", "${fixed(r.params.esN0Db - 10 * kotlin.math.log10(r.params.samplesPerSymbol.toDouble()), 1)} dB")
        if (r.params.phaseCorrection) Reading("Fase stimata", "${fixed(r.estimatedPhase * 180 / PI, 1)}°")
        val evm = r.symbols.re.indices.map { hypot(r.samples.re[it] - r.symbols.re[it], r.samples.im[it] - r.symbols.im[it]).let { e -> e * e } }.average()
        if (r.params.modulation != Modulation.FSK && r.params.modulation != Modulation.OOK && r.params.modulation != Modulation.ASK)
            Reading("Errore medio sul simbolo (EVM)", "${fixed(100 * kotlin.math.sqrt(evm), 1)} %")
    }
}

@Composable
internal fun LinkTool(s: SignalsState) {
    val r = rememberLink(s.bitText, s.link)
    val p = s.link
    val files = LocalServices.current.files
    val experiments = LocalServices.current.experiments
    val views = LinkView.values().toList()
    LabPane(
        plots = { wide ->
            // A single scrolling row: the plot needs the space.
            ScrollingChoice(views, s.view, { it.label }) { s.view = it }
            if (r != null) {
                LinkPlot(r, s.view, if (wide) 280.dp else 200.dp)
                Small(caption(s.view, r))
                if (wide && s.view != LinkView.FILTERED) LinkPlot(r, LinkView.FILTERED, 190.dp)
            }
        },
        controls = {
            Panel("Messaggio") {
                BitEntry(s)
                Small("Codifica di linea")
                ChipChoice(LineCode.values().toList(), p.lineCode, { it.label }) { s.link = p.copy(lineCode = it) }
                Small(p.lineCode.description)
            }
            Panel("Modulazione") {
                ChipChoice(Modulation.values().toList(), p.modulation, { it.label }) { s.link = p.copy(modulation = it) }
                if (p.modulation == Modulation.ASK) LabSlider("Livello basso", p.askLow, 0.1..0.9, fixed(p.askLow, 2)) { s.link = p.copy(askLow = it) }
                if (p.modulation == Modulation.FSK) {
                    LabSlider("Indice h = 2Δf/Rs", p.fskIndex, 0.5..4.0, fixed(p.fskIndex, 2)) { s.link = p.copy(fskIndex = Math.rint(it * 20) / 20) }
                } else {
                    Small("Forma dell'impulso")
                    ChipChoice(PulseShape.values().toList(), p.pulse, { it.label }) { s.link = p.copy(pulse = it) }
                    if (p.pulse == PulseShape.RRC) LabSlider("Rolloff β", p.rolloff, 0.1..1.0, fixed(p.rolloff, 2)) { s.link = p.copy(rolloff = it) }
                }
            }
            Panel("Canale") {
                LabSwitch("Rumore (AWGN)", p.noise) { s.link = p.copy(noise = it) }
                if (p.noise) LabSlider("Es/N0", p.esN0Db, -5.0..30.0, "${fixed(p.esN0Db, 1)} dB") { s.link = p.copy(esN0Db = it) }
                LabSlider("Errore di tempo", p.timingOffset, -0.45..0.45, "${fixed(p.timingOffset, 2)} simboli") { s.link = p.copy(timingOffset = it) }
                LabSlider("Rotazione di fase", p.phaseOffsetDeg, -180.0..180.0, "${fixed(p.phaseOffsetDeg, 0)}°") { s.link = p.copy(phaseOffsetDeg = it) }
                LabSlider("Errore di frequenza", p.frequencyOffset, -0.1..0.1, "${fixed(p.frequencyOffset, 3)} cicli/simbolo") { s.link = p.copy(frequencyOffset = it) }
                SeedRow(p.seed) { s.link = p.copy(seed = it) }
            }
            Panel("Ricevitore") {
                LabSwitch("Filtro adattato", p.matchedFilter, detail = "Integra tutta l'energia del simbolo") { s.link = p.copy(matchedFilter = it) }
                LabSwitch("Sincronismo di simbolo", p.symbolSync, detail = "Cerca l'istante migliore in cui campionare") { s.link = p.copy(symbolSync = it) }
                val psk = p.modulation == Modulation.BPSK || p.modulation == Modulation.QPSK
                LabSwitch("Correzione di fase", p.phaseCorrection && psk, psk, if (psk) "Usa i primi 8 simboli come preambolo noto" else "Serve solo a BPSK e QPSK") { s.link = p.copy(phaseCorrection = it) }
            }
            if (r != null) {
                LinkSummary(r)
                WrapRow {
                    SecondaryButton("Salva in archivio") {
                        experiments.save("Collegamento", "${p.modulation.label} con ${p.lineCode.label}", "${r.bitErrors} errori su ${r.bits.size} bit", false, linkParameters(r), linkCsv(r))
                    }
                    SecondaryButton("Esporta CSV") { files.export("radiolab-collegamento.csv", "text/csv", linkCsv(r)) }
                }
            }
            Note("Tutto è calcolato dal telefono, niente viene trasmesso. Android non espone alcun trasmettitore a 433 o 868 MHz.", NoteKind.WARNING)
        },
    )
}

private fun caption(v: LinkView, r: LinkResult): String = when (v) {
    LinkView.CHIPS -> "Ogni bit diventa ${r.params.lineCode.chipsPerBit} chip; il ricevitore fa il percorso inverso."
    LinkView.TRANSMITTED -> "Sono mostrati solo $CARRIER_PER_SYMBOL cicli di portante per simbolo. A 433,92 MHz con simboli da 400 µs sarebbero circa 174 000.".replace(".0 cicli", " cicli")
    LinkView.RECEIVED -> "Lo stesso segnale dopo il canale: ritardo, rotazione e rumore."
    LinkView.FILTERED -> "I punti sono i campioni su cui il ricevitore decide. Il picco cade alla fine del simbolo, quando tutta l'energia è stata raccolta."
    LinkView.CONSTELLATION -> if (r.params.modulation == Modulation.FSK) "Per la FSK l'asse orizzontale è la differenza fra i due correlatori, non una vera costellazione." else "Ogni punto è un simbolo. Il rumore allarga le nuvole, un errore di fase le ruota."
    LinkView.EYE -> "Più l'occhio è aperto, più margine c'è contro rumore ed errori di tempo."
    LinkView.SYNC -> "Il ricevitore prova ogni ritardo e tiene quello con la metrica più alta."
    LinkView.SPECTRUM -> "Frequenze in multipli della velocità di simbolo Rs. Prova a cambiare forma dell'impulso."
    LinkView.SPECTROGRAM -> "Tempo in orizzontale, frequenza in verticale. Con la FSK si vede il salto fra i due toni."
}

private fun linkParameters(r: LinkResult): Map<String, Any?> = r.params.let {
    mapOf(
        "modulation" to it.modulation.label, "line_code" to it.lineCode.label, "pulse" to it.pulse.label, "samples_per_symbol" to it.samplesPerSymbol,
        "noise" to it.noise, "es_n0_db" to it.esN0Db, "timing_error" to it.timingOffset, "phase_deg" to it.phaseOffsetDeg, "frequency_error" to it.frequencyOffset,
        "matched_filter" to it.matchedFilter, "symbol_sync" to it.symbolSync, "phase_correction" to it.phaseCorrection, "seed" to it.seed, "bits" to r.bits.joinToString(""),
    )
}

private fun linkCsv(r: LinkResult): String = Export.csv(
    listOf("time_symbols", "tx_i", "tx_q", "rx_i", "rx_q", "filtered_i", "filtered_q"),
    List(r.transmitted.size) { listOf(time(r, it), r.transmitted.re[it], r.transmitted.im[it], r.received.re[it], r.received.im[it], r.filtered.re[it], r.filtered.im[it]) },
)
