package app.radiolab.ui.signals

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import app.radiolab.core.dsp.Db
import app.radiolab.core.dsp.FilterKind
import app.radiolab.core.dsp.Filters
import app.radiolab.core.dsp.Signals
import app.radiolab.core.dsp.SpectrumAnalyzer
import app.radiolab.core.dsp.Window
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.IntSlider
import app.radiolab.ui.components.LabPane
import app.radiolab.ui.components.LabSlider
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.SeedRow
import app.radiolab.ui.components.Small
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Draw
import app.radiolab.ui.plot.Guide
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.Series
import app.radiolab.ui.plot.compact
import app.radiolab.ui.plot.fixed
import app.radiolab.ui.theme.Lab
import java.util.Random
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.max

private const val CARRIER_FS = 512.0

/** Waveform and spectrum of a carrier; also used in the first lesson. */
@Composable
fun CarrierPlots(s: SignalsState, spectrum: Boolean = true) {
    val clean = remember(s.amplitude, s.frequency, s.phaseDeg) {
        Signals.cosine(s.amplitude, s.frequency, s.phaseDeg * PI / 180, CARRIER_FS, 1024)
    }
    val shown = remember(clean, s.carrierNoise, s.carrierSnr, s.carrierSeed) {
        if (s.carrierNoise) Signals.addNoise(clean, s.carrierSnr, Random(s.carrierSeed)) else clean
    }
    val wave = remember(shown, clean) {
        listOfNotNull(
            if (s.carrierNoise) Series.sampled("Con rumore", shown.copyOf(513), 1 / CARRIER_FS, Lab.Cyan, width = 1.2f) else null,
            Series.sampled("Portante", clean.copyOf(513), 1 / CARRIER_FS, Lab.Amber),
        )
    }
    Plot(wave, Axis("Tempo", "s"), Axis("Ampiezza", min = -2.2, max = 2.2), height = 190.dp)
    if (spectrum) {
        val spec = remember(shown, s.window) { SpectrumAnalyzer.real(shown, CARRIER_FS, s.window, 4096) }
        val series = remember(spec) { listOf(Series("Spettro", spec.frequencies, spec.db, Lab.Cyan)) }
        Plot(series, Axis("Frequenza", "Hz", 0.0, 40.0), Axis("Livello", "dB", -80.0, 10.0), height = 170.dp)
    }
}

@Composable
fun CarrierControls(s: SignalsState) {
    LabSlider("Ampiezza A", s.amplitude, 0.0..2.0, fixed(s.amplitude, 2)) { s.amplitude = it }
    LabSlider("Frequenza f", s.frequency, 0.5..30.0, "${fixed(s.frequency, 1)} Hz") { s.frequency = it }
    LabSlider("Fase φ", s.phaseDeg, -180.0..180.0, "${fixed(s.phaseDeg, 0)}°") { s.phaseDeg = it }
}

@Composable
internal fun CarrierTool(s: SignalsState) = LabPane(
    plots = { CarrierPlots(s) },
    controls = {
        Panel("s(t) = A·cos(2πft + φ)") {
            CarrierControls(s)
            LabSwitch("Rumore bianco gaussiano", s.carrierNoise) { s.carrierNoise = it }
            if (s.carrierNoise) {
                LabSlider("SNR", s.carrierSnr, -10.0..40.0, "${fixed(s.carrierSnr, 0)} dB") { s.carrierSnr = it }
                SeedRow(s.carrierSeed) { s.carrierSeed = it }
            }
        }
        Panel("Letture") {
            Reading("Periodo 1/f", "${compact(1 / s.frequency)} s")
            Reading("Lunghezza d'onda a 433,92 MHz", "${compact(299_792_458 / 433.92e6 * 100)} cm")
            Reading("Potenza A²/2", compact(s.amplitude * s.amplitude / 2))
            Reading("Livello di picco", if (s.amplitude > 0) "${fixed(20 * log10(s.amplitude), 1)} dB" else "–")
        }
        Panel("Finestra della FFT") {
            ChipChoice(Window.values().toList(), s.window, { it.label }) { s.window = it }
            Small("La finestra rettangolare ha il picco più stretto ma lobi laterali alti; le altre scambiano risoluzione con pulizia.")
        }
    },
)

/** Continuous signal, samples, and the wave the samples suggest. */
@Composable
fun SamplingPlots(s: SignalsState) {
    val alias = Signals.aliasFrequency(s.toneFrequency, s.sampleRate)
    val series = remember(s.toneFrequency, s.sampleRate) {
        val dense = Signals.cosine(1.0, s.toneFrequency, 0.0, 1000.0, 2001)
        val n = (2 * s.sampleRate).toInt() + 1
        val x = DoubleArray(n) { it / s.sampleRate }
        val y = Signals.cosine(1.0, s.toneFrequency, 0.0, s.sampleRate, n)
        val seen = Signals.cosine(1.0, alias, 0.0, 1000.0, 2001)
        listOf(
            Series.sampled("Segnale vero, ${fixed(s.toneFrequency, 1)} Hz", dense, 0.001, Lab.Amber, width = 1.4f),
            Series.sampled("Ricostruito, ${fixed(alias, 1)} Hz", seen, 0.001, Lab.Cyan, dashed = true),
            Series("Campioni", x, y, Lab.Rose, Draw.STEM),
        )
    }
    Plot(series, Axis("Tempo", "s", 0.0, 2.0), Axis("Ampiezza", min = -1.3, max = 1.3), height = 220.dp)
    val folding = remember(s.sampleRate) {
        val f = DoubleArray(401) { it * 0.1 }
        listOf(Series("Frequenza apparente", f, DoubleArray(f.size) { Signals.aliasFrequency(f[it], s.sampleRate) }, Lab.Cyan))
    }
    Plot(
        folding, Axis("Frequenza vera", "Hz", 0.0, 40.0), Axis("Frequenza apparente", "Hz", 0.0, 21.0), height = 150.dp, cursors = false,
        guides = listOf(Guide(s.toneFrequency, "tono", Lab.Amber), Guide(s.sampleRate / 2, "Nyquist", Lab.TextDim)),
    )
}

@Composable
fun SamplingControls(s: SignalsState) {
    LabSlider("Frequenza del tono", s.toneFrequency, 0.5..40.0, "${fixed(s.toneFrequency, 1)} Hz") { s.toneFrequency = Math.rint(it * 10) / 10 }
    LabSlider("Frequenza di campionamento fs", s.sampleRate, 4.0..40.0, "${fixed(s.sampleRate, 0)} Hz") { s.sampleRate = Math.rint(it) }
}

@Composable
internal fun SamplingTool(s: SignalsState) = LabPane(
    plots = { SamplingPlots(s) },
    controls = {
        val alias = Signals.aliasFrequency(s.toneFrequency, s.sampleRate)
        val ok = s.toneFrequency <= s.sampleRate / 2
        Panel { SamplingControls(s) }
        Panel("Letture") {
            Reading("Limite di Nyquist fs/2", "${fixed(s.sampleRate / 2, 1)} Hz")
            Reading("Frequenza apparente", "${fixed(alias, 1)} Hz", color = if (ok) Lab.Good else Lab.Warning)
        }
        if (ok) Note("Il tono sta sotto fs/2: dai campioni si può ricostruire esattamente.", NoteKind.GOOD)
        else Note("Il tono supera fs/2. I campioni sono identici a quelli di un'onda a ${fixed(alias, 1)} Hz: l'informazione è persa e nessun calcolo successivo può recuperarla.", NoteKind.WARNING)
        Note("La formula è |f − fs·arrotonda(f/fs)|. È anche il motivo per cui davanti a ogni convertitore c'è un filtro passa-basso.")
    },
)

@Composable
internal fun FilterTool(s: SignalsState) {
    val fs = 1000.0
    val h = remember(s.filter, s.lowCut, s.highCut, s.taps) {
        Filters.design(s.filter, s.lowCut, max(s.highCut, s.lowCut + 0.01), s.taps)
    }
    val input = remember(s.filterSeed, s.filterNoise) {
        val slow = Signals.cosine(1.0, 20.0, 0.0, fs, 1024)
        val mid = Signals.cosine(0.6, 90.0, 0.0, fs, 1024)
        val fast = Signals.cosine(0.5, 250.0, 0.0, fs, 1024)
        val n = Signals.gaussianNoise(1024, s.filterNoise, Random(s.filterSeed))
        DoubleArray(1024) { slow[it] + mid[it] + fast[it] + n[it] }
    }
    val output = remember(input, h) { Filters.applyAligned(input, h) }
    LabPane(
        plots = {
            val response = remember(h) { Filters.responseDb(h).let { r -> listOf(Series("Risposta", DoubleArray(r.frequencies.size) { r.frequencies[it] * fs }, r.db, Lab.Amber)) } }
            Plot(response, Axis("Frequenza", "Hz", 0.0, 500.0), Axis("Guadagno", "dB", -90.0, 10.0), height = 150.dp)
            val time = remember(input, output) {
                listOf(
                    Series.sampled("Ingresso", input.copyOfRange(200, 500), 1.0, Lab.Cyan, width = 1.1f),
                    Series.sampled("Uscita", output.copyOfRange(200, 500), 1.0, Lab.Amber),
                )
            }
            Plot(time, Axis("Tempo", "ms"), Axis("Ampiezza"), height = 170.dp)
            val spec = remember(input, output) {
                val a = SpectrumAnalyzer.real(input, fs)
                val b = SpectrumAnalyzer.real(output, fs)
                listOf(Series("Ingresso", a.frequencies, a.db, Lab.Cyan, width = 1.1f), Series("Uscita", b.frequencies, b.db, Lab.Amber))
            }
            Plot(spec, Axis("Frequenza", "Hz", 0.0, 500.0), Axis("Livello", "dB", -80.0, 10.0), height = 150.dp)
        },
        controls = {
            Panel("Tipo di filtro") {
                ChipChoice(FilterKind.values().toList(), s.filter, { it.label }) { s.filter = it }
                if (s.filter == FilterKind.HIGHPASS || s.filter == FilterKind.BANDPASS)
                    LabSlider("Taglio inferiore", s.lowCut, 0.01..0.40, "${fixed(s.lowCut * fs, 0)} Hz") { s.lowCut = it }
                if (s.filter == FilterKind.LOWPASS || s.filter == FilterKind.BANDPASS)
                    LabSlider("Taglio superiore", s.highCut, 0.02..0.45, "${fixed(max(s.highCut, s.lowCut.takeIf { _ -> s.filter == FilterKind.BANDPASS }?.plus(0.01) ?: 0.0) * fs, 0)} Hz") { s.highCut = it }
                IntSlider(if (s.filter == FilterKind.MOVING_AVERAGE) "Campioni mediati" else "Coefficienti", s.taps, 3..201, "${s.taps or 1}") { s.taps = it }
            }
            Panel("Segnale di prova") {
                Small("Tre toni a 20, 90 e 250 Hz più rumore, campionati a 1 kHz.")
                LabSlider("Rumore σ", s.filterNoise, 0.0..2.0, fixed(s.filterNoise, 2)) { s.filterNoise = it }
                SeedRow(s.filterSeed) { s.filterSeed = it }
            }
            Panel("Letture") {
                Reading("Ritardo introdotto", "${(h.size - 1) / 2} ms")
                Reading("Potenza in ingresso", "${fixed(Db.fromLinear(Signals.power(input)), 1)} dB")
                Reading("Potenza in uscita", "${fixed(Db.fromLinear(max(1e-12, Signals.power(output))), 1)} dB")
            }
            Note("Più coefficienti danno una transizione più ripida, ma anche più ritardo: la larghezza della transizione è circa 3,3·fs/N con la finestra di Hamming.")
        },
    )
}
