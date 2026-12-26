package app.radiolab.ui.course

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import app.radiolab.core.ble.Bytes
import app.radiolab.core.dsp.Db
import app.radiolab.core.dsp.LineCode
import app.radiolab.core.dsp.LinkParams
import app.radiolab.core.dsp.Modulation
import app.radiolab.core.dsp.Signals
import app.radiolab.core.dsp.SpectrumAnalyzer
import app.radiolab.core.dsp.Window
import app.radiolab.core.gatt.ValueCodec
import app.radiolab.core.subghz.PulseChannel
import app.radiolab.core.subghz.SyntheticProtocol
import app.radiolab.core.tr
import app.radiolab.ui.ble.ByteBase
import app.radiolab.ui.ble.PacketComparison
import app.radiolab.ui.ble.PacketInspector
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.IntSlider
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.LabSlider
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Draw
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.Series
import app.radiolab.core.plot.compact
import app.radiolab.core.plot.fixed
import app.radiolab.ui.signals.BerPlot
import app.radiolab.ui.signals.BerRunner
import app.radiolab.ui.signals.CarrierControls
import app.radiolab.ui.signals.CarrierPlots
import app.radiolab.ui.signals.LinkPlot
import app.radiolab.ui.signals.LinkView
import app.radiolab.ui.signals.SamplingControls
import app.radiolab.ui.signals.SamplingPlots
import app.radiolab.ui.signals.SignalsState
import app.radiolab.ui.signals.rememberLink
import app.radiolab.ui.stats.DetectionPlots
import app.radiolab.ui.stats.DistancePlots
import app.radiolab.ui.stats.StatsState
import app.radiolab.ui.subghz.PulsePlots
import app.radiolab.ui.subghz.SubGhzState
import app.radiolab.ui.theme.Lab
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/*
 * Interactive visualizations of the lessons. Each has its own settings, so playing
 * with a lesson does not change the experiment left halfway in the lab.
 */

@Composable
internal fun CarrierVisual() {
    val s = remember { SignalsState().apply { frequency = 3.0 } }
    CarrierPlots(s, spectrum = false)
    CarrierControls(s)
}

@Composable
internal fun NoiseVisual() {
    val s = remember { SignalsState().apply { carrierNoise = true; frequency = 8.0; carrierSnr = 5.0 } }
    var dbm by remember { mutableStateOf(-60.0) }
    CarrierPlots(s)
    LabSlider("SNR", s.carrierSnr, -20.0..40.0, "${fixed(s.carrierSnr, 0)} dB") { s.carrierSnr = Math.rint(it) }
    Reading(tr("Potenza segnale / potenza rumore", "Signal power / noise power"), compact(Db.toLinear(s.carrierSnr), 3))
    LabSlider(tr("Convertitore: livello ricevuto", "Converter: received level"), dbm, -120.0..20.0, "${fixed(dbm, 0)} dBm") { dbm = Math.rint(it) }
    Reading(tr("In milliwatt", "In milliwatts"), "${compact(Db.dbmToMilliwatt(dbm), 3)} mW", color = Lab.AmberText)
}

@Composable
internal fun SamplingVisual() {
    val s = remember { SignalsState() }
    SamplingPlots(s)
    SamplingControls(s)
}

/** Two close tones: how long must you look to tell them apart? */
@Composable
internal fun SpectrumVisual() {
    var gap by remember { mutableStateOf(6.0) }
    var length by remember { mutableStateOf(256) }
    var weak by remember { mutableStateOf(0.0) }
    var window by remember { mutableStateOf(Window.HANN) }
    val fs = 1000.0
    val series = remember(gap, length, weak, window) {
        val a = Signals.cosine(1.0, 100.0, 0.0, fs, length)
        val b = Signals.cosine(Math.pow(10.0, weak / 20), 100.0 + gap, 0.7, fs, length)
        val s = SpectrumAnalyzer.real(DoubleArray(length) { a[it] + b[it] }, fs, window, 8192)
        listOf(Series(tr("Spettro", "Spectrum"), s.frequencies, s.db, Lab.Cyan))
    }
    Plot(series, Axis(tr("Frequenza", "Frequency"), "Hz", 60.0, 160.0), Axis(tr("Livello", "Level"), "dB", -80.0, 10.0), height = 220.dp)
    LabSlider(tr("Distanza fra i due toni", "Distance between the two tones"), gap, 1.0..40.0, "${fixed(gap, 1)} Hz") { gap = it }
    LabSlider(tr("Livello del secondo tono", "Level of the second tone"), weak, -60.0..0.0, "${fixed(weak, 0)} dB") { weak = it }
    ChipChoice(listOf(64, 128, 256, 512, 1024), length, { tr("$it campioni", "$it samples") }) { length = it }
    ChipChoice(Window.values().toList(), window, { it.label }) { window = it }
    Reading(tr("Durata osservata T", "Observed duration T"), "${length} ms")
    Reading(tr("Risoluzione circa 1/T", "Resolution about 1/T"), "${fixed(fs / length, 1)} Hz", color = Lab.AmberText)
}

/** A rotating complex number: the same thing seen as I, Q and a point on the plane. */
@Composable
internal fun PhasorVisual() {
    var offset by remember { mutableStateOf(1.0) }
    var phase by remember { mutableStateOf(30.0) }
    var amplitude by remember { mutableStateOf(1.0) }
    val series = remember(offset, phase, amplitude) {
        val n = 401
        val p = phase * PI / 180
        fun a(i: Int) = 2 * PI * offset * i / 200.0 + p
        listOf(
            Series.sampled("I = A·cos(…)", DoubleArray(n) { amplitude * cos(a(it)) }, 1 / 200.0, Lab.Amber),
            Series.sampled("Q = A·sin(…)", DoubleArray(n) { amplitude * sin(a(it)) }, 1 / 200.0, Lab.Rose),
        )
    }
    Plot(series, Axis(tr("Tempo", "Time"), "s"), Axis(tr("Ampiezza", "Amplitude"), min = -1.6, max = 1.6), height = 170.dp)
    val plane = remember(offset, phase, amplitude) {
        // Quarter-second tail ending at time zero.
        val n = 60
        val p = phase * PI / 180
        listOf(
            Series(tr("Percorso", "Path"), DoubleArray(n) { amplitude * cos(p + 2 * PI * offset * it / n / 4) }, DoubleArray(n) { amplitude * sin(p + 2 * PI * offset * it / n / 4) }, Lab.Cyan, Draw.POINTS, pointRadius = 1.6f),
            Series(tr("Istante t = 0", "Instant t = 0"), doubleArrayOf(amplitude * cos(p)), doubleArrayOf(amplitude * sin(p)), Lab.Amber, Draw.POINTS, pointRadius = 5f),
        )
    }
    Plot(plane, Axis("I", min = -1.6, max = 1.6), Axis("Q", min = -1.6, max = 1.6), height = 230.dp, cursors = false, equalAspect = true)
    LabSlider(tr("Ampiezza A", "Amplitude A"), amplitude, 0.1..1.5, fixed(amplitude, 2)) { amplitude = it }
    LabSlider(tr("Fase φ", "Phase φ"), phase, -180.0..180.0, "${fixed(phase, 0)}°") { phase = it }
    LabSlider(tr("Scarto di frequenza Δf", "Frequency offset Δf"), offset, -3.0..3.0, "${fixed(offset, 1)} Hz") { offset = Math.rint(it * 10) / 10 }
    Small(tr("I punti ciano mostrano dove va il numero nel quarto di secondo successivo: antiorario se Δf è positivo, orario se è negativo.", "The cyan points show where the number goes in the next quarter of a second: anticlockwise if Δf is positive, clockwise if negative."))
}

@Composable
internal fun LinkVisual(
    bits: String, initial: LinkParams, views: List<LinkView>, controls: @Composable (LinkParams, (LinkParams) -> Unit) -> Unit,
) {
    var p by remember { mutableStateOf(initial) }
    var view by remember { mutableStateOf(views.first()) }
    val r = rememberLink(bits, p) ?: return
    if (views.size > 1) ChipChoice(views, view, { it.label }) { view = it }
    LinkPlot(r, view)
    Mono("TX " + r.bits.joinToString(""), color = Lab.AmberText)
    Mono("RX " + r.decodedBits.joinToString(""), color = Lab.CyanText)
    Reading(tr("Bit sbagliati", "Wrong bits"), tr("${r.bitErrors} su ${r.bits.size}", "${r.bitErrors} of ${r.bits.size}"), color = if (r.bitErrors == 0) Lab.Good else Lab.Critical)
    controls(p) { p = it }
}

@Composable
internal fun NoiseSlider(p: LinkParams, set: (LinkParams) -> Unit) =
    LabSlider("Es/N0", p.esN0Db, -5.0..30.0, "${fixed(p.esN0Db, 0)} dB") { set(p.copy(esN0Db = Math.rint(it))) }

@Composable
internal fun OokVisual() = LinkVisual("1011001110", LinkParams(esN0Db = 16.0), listOf(LinkView.TRANSMITTED, LinkView.RECEIVED, LinkView.FILTERED)) { p, set ->
    ChipChoice(listOf(Modulation.OOK, Modulation.ASK), p.modulation, { it.label }) { set(p.copy(modulation = it)) }
    if (p.modulation == Modulation.ASK) LabSlider(tr("Livello basso", "Low level"), p.askLow, 0.1..0.9, fixed(p.askLow, 2)) { set(p.copy(askLow = it)) }
    NoiseSlider(p, set)
}

@Composable
internal fun FskVisual() = LinkVisual("1011001110", LinkParams(modulation = Modulation.FSK, esN0Db = 20.0, fskIndex = 2.0), listOf(LinkView.TRANSMITTED, LinkView.SPECTROGRAM, LinkView.SPECTRUM, LinkView.FILTERED)) { p, set ->
    LabSlider(tr("Indice h = 2Δf/Rs", "Index h = 2Δf/Rs"), p.fskIndex, 0.5..6.0, fixed(p.fskIndex, 1)) { set(p.copy(fskIndex = Math.rint(it * 2) / 2)) }
    NoiseSlider(p, set)
}

@Composable
internal fun PskVisual() = LinkVisual("110010011011010011100010", LinkParams(modulation = Modulation.QPSK, esN0Db = 16.0), listOf(LinkView.CONSTELLATION, LinkView.TRANSMITTED, LinkView.FILTERED)) { p, set ->
    ChipChoice(listOf(Modulation.BPSK, Modulation.QPSK), p.modulation, { it.label }) { set(p.copy(modulation = it)) }
    LabSlider(tr("Rotazione di fase", "Phase rotation"), p.phaseOffsetDeg, -180.0..180.0, "${fixed(p.phaseOffsetDeg, 0)}°") { set(p.copy(phaseOffsetDeg = Math.rint(it))) }
    LabSwitch(tr("Correzione di fase dal preambolo", "Phase correction from the preamble"), p.phaseCorrection) { set(p.copy(phaseCorrection = it)) }
    NoiseSlider(p, set)
}

@Composable
internal fun LineCodeVisual() = LinkVisual("1110000101", LinkParams(lineCode = LineCode.MANCHESTER, esN0Db = 20.0), listOf(LinkView.CHIPS, LinkView.TRANSMITTED)) { p, set ->
    ChipChoice(LineCode.values().toList(), p.lineCode, { it.label }) { set(p.copy(lineCode = it)) }
    Small(p.lineCode.description)
}

@Composable
internal fun MatchedVisual() = LinkVisual("101100111000101101001110", LinkParams(modulation = Modulation.BPSK, esN0Db = 6.0), listOf(LinkView.FILTERED, LinkView.RECEIVED)) { p, set ->
    LabSwitch(tr("Filtro adattato", "Matched filter"), p.matchedFilter, detail = tr("Spento: si decide su un solo campione a metà simbolo", "Off: the decision uses a single sample at mid symbol")) { set(p.copy(matchedFilter = it)) }
    NoiseSlider(p, set)
    SecondaryButton(tr("Altro rumore", "Different noise")) { set(p.copy(seed = p.seed + 1)) }
}

@Composable
internal fun SyncVisual() = LinkVisual("101100111000101101001110", LinkParams(modulation = Modulation.BPSK, esN0Db = 18.0, timingOffset = 0.3, symbolSync = false), listOf(LinkView.EYE, LinkView.SYNC, LinkView.FILTERED)) { p, set ->
    LabSlider(tr("Errore di tempo", "Timing error"), p.timingOffset, -0.45..0.45, tr("${fixed(p.timingOffset, 2)} simboli", "${fixed(p.timingOffset, 2)} symbols")) { set(p.copy(timingOffset = it)) }
    LabSwitch(tr("Sincronismo di simbolo", "Symbol timing recovery"), p.symbolSync) { set(p.copy(symbolSync = it)) }
    NoiseSlider(p, set)
}

@Composable
internal fun BerVisual() {
    val s = remember { SignalsState().apply { berModulations = setOf(Modulation.BPSK, Modulation.OOK, Modulation.FSK); berBits = 10_000 } }
    BerRunner(s)
    BerPlot(s, 270.dp)
    ChipChoice(listOf(10_000, 100_000), s.berBits, { if (it == 10_000) tr("10⁴ bit per punto", "10⁴ bits per point") else tr("10⁵ bit per punto", "10⁵ bits per point") }) { if (!s.berRunning) s.berBits = it }
    if (s.berRunning) SecondaryButton(tr("Ferma", "Stopped")) { s.berRunning = false } else PrimaryButton(tr("Simula", "Simulate")) { s.berRunning = true }
}

@Composable
internal fun DetectionVisual() {
    val s = remember { StatsState() }
    DetectionPlots(s)
    LabSlider(tr("Soglia", "Threshold"), s.threshold, -2.0..3.0, fixed(s.threshold, 2)) { s.threshold = it }
    IntSlider(tr("Campioni mediati", "Averaged samples"), s.averaged, 1..64) { s.averaged = it }
}

/** The real packet captured from the Flipper, with the previous one. */
@Composable
internal fun AdvertisingVisual() {
    var base by remember { mutableStateOf(ByteBase.HEX) }
    var compare by remember { mutableStateOf(false) }
    fun packet(service: String) = Bytes.parseHex(service)!!.let { d -> byteArrayOf((d.size + 3).toByte(), 0x16, 0xD2.toByte(), 0xFC.toByte()) + d }
    val now = remember { packet("4001620CBC0E431800020C08023606") }
    val before = remember { packet("4001620CBC0E431800020208023606") }
    LabSwitch(tr("Confronta col pacchetto precedente", "Compare with the previous packet"), compare) { compare = it }
    if (compare) PacketComparison(before, now, base) { base = it } else PacketInspector(now, base, { base = it })
}

@Composable
internal fun DistanceVisual() {
    val s = remember { StatsState() }
    DistancePlots(s)
    LabSlider(tr("Esponente n", "Exponent n"), s.exponent, 1.0..5.0, fixed(s.exponent, 1)) { s.exponent = Math.rint(it * 10) / 10 }
    LabSlider(tr("Fluttuazioni σ", "Fluctuations σ"), s.shadowing, 0.5..12.0, "${fixed(s.shadowing, 1)} dB") { s.shadowing = it }
    LabSwitch(tr("Distanza in scala logaritmica", "Distance on a logarithmic scale"), s.logAxis) { s.logAxis = it }
}

/** From a physical value to the bytes of a characteristic, and back. */
@Composable
internal fun GattVisual() {
    val options = listOf(ValueCodec.SINT16_CENTI to tr("Temperatura 0x2A6E", "Temperature 0x2A6E"), ValueCodec.UINT16_CENTI to tr("Umidità 0x2A6F", "Humidity 0x2A6F"), ValueCodec.PERCENT to tr("Batteria 0x2A19", "Battery 0x2A19"))
    var choice by remember { mutableStateOf(options[0]) }
    var value by remember { mutableStateOf(21.5) }
    var received by remember { mutableStateOf("6608") }
    val unit = if (choice.first == ValueCodec.SINT16_CENTI) "°C" else "%"
    ChipChoice(options, choice, { it.second }) { choice = it }
    LabSlider(tr("Valore nel sensore", "Value in the sensor"), value, if (unit == "°C") -20.0..45.0 else 0.0..100.0, "${fixed(value, 2)} $unit") { value = it }
    val bytes = choice.first.encode(value)
    Reading(tr("Byte letti dal central", "Bytes read by the central"), Bytes.hex(bytes), color = Lab.AmberText)
    Mono(Bytes.binary(bytes), color = Lab.TextDim)
    Small(tr("Tipo ${choice.first.label}, byte meno significativo per primo.", "Type ${choice.first.label}, least significant byte first."))
    val data = Bytes.parseHex(received)
    LabField(tr("Prova al contrario: byte ricevuti", "Try it backwards: received bytes"), received, error = if (data == null) tr("Due cifre esadecimali per byte", "Two hexadecimal digits per byte") else null) { received = it }
    if (data != null) Reading(tr("Valore decodificato", "Decoded value"), choice.first.decode(data)?.let { "${fixed(it, 2)} $unit" } ?: tr("numero di byte sbagliato", "wrong number of bytes"))
}

@Composable
internal fun PulsesVisual() {
    val s = remember { SubGhzState() }
    var jitter by remember { mutableStateOf(20.0) }
    val pulses = remember(s.protocol, jitter) { PulseChannel(jitterMicros = jitter, idleNoise = false).apply(s.protocol.transmit(s.currentValues()), Random(1)) }
    ChipChoice(SyntheticProtocol.values().toList(), s.protocol, { it.title }) { s.protocol = it }
    PulsePlots(s, pulses)
    LabSlider("Jitter σ", jitter, 0.0..120.0, "${fixed(jitter, 0)} µs") { jitter = it }
}

/** Final test: a signal from an unknown protocol with hidden values, to be recognised and decoded. */
@Composable
internal fun MysteryVisual() {
    var seed by remember { mutableStateOf(7L) }
    var showProtocol by remember { mutableStateOf(false) }
    var showBits by remember { mutableStateOf(false) }
    var answer by remember(seed) { mutableStateOf("") }
    val s = remember { SubGhzState() }
    val secret = remember(seed) {
        val r = Random(seed * 7919)
        val p = SyntheticProtocol.values()[r.nextInt(3)]
        p to p.fields.map { f -> if (f.name == tr("Riservato", "Reserved")) 0.0 else f.fromRaw(f.toRaw(f.min + (f.max - f.min) * r.nextDouble())) }
    }
    val (protocol, values) = secret
    val pulses = remember(secret) { PulseChannel(jitterMicros = 18.0, idleNoise = false).apply(protocol.transmit(values), Random(seed)) }
    val target = when (protocol) { SyntheticProtocol.WEATHER -> 4; SyntheticProtocol.SOIL -> 2; SyntheticProtocol.WIND -> 1 }
    val first = remember(pulses) { pulses.take(protocol.receive(pulses).firstOrNull()?.let { it.startPulse + 2 * (protocol.payloadBits + 8) + 2 } ?: 80) }
    PulsePlots(s, first)
    Small(tr("È mostrata la prima ripetizione. Misura le durate, riconosci il protocollo, poi scrivi il valore del campo richiesto.", "The first repetition is shown. Measure the durations, recognise the protocol, then write the value of the requested field."))
    WrapRow {
        SecondaryButton(if (showProtocol) tr("Nascondi il protocollo", "Hide the protocol") else tr("Aiuto 1: che protocollo è?", "Hint 1: which protocol is it?")) { showProtocol = !showProtocol }
        SecondaryButton(if (showBits) tr("Nascondi i bit", "Hide the bits") else tr("Aiuto 2: mostra i bit", "Hint 2: show the bits")) { showBits = !showBits }
    }
    if (showProtocol) { Reading(tr("Protocollo", "Protocol"), protocol.title); Small(protocol.documentation) }
    if (showBits) protocol.packetBits(values).joinToString("").chunked(8).chunked(4).forEach { Mono(it.joinToString(" ")) }
    val f = protocol.fields[target]
    val v = parseNumber(answer)
    LabField(tr("Quanto vale \"${f.name}\"${if (f.unit.isEmpty()) "" else " in ${f.unit}"}?", "What is the value of \"${f.name}\"${if (f.unit.isEmpty()) "" else " in ${f.unit}"}?"), answer) { answer = it }
    if (v != null) {
        if (abs(v - values[target]) <= f.scale * 0.51) Note(tr("Esatto: hai ricostruito il messaggio dagli impulsi al valore fisico.", "Exactly: you rebuilt the message from the pulses to the physical value."), NoteKind.GOOD)
        else Note(tr("Non ancora. Controlla ordine dei bit, posizione del campo, scala e offset.", "Not yet. Check the bit order, the position of the field, the scale and the offset."))
    }
    PrimaryButton(tr("Un altro segnale", "Another signal")) { seed++; showProtocol = false; showBits = false }
}
