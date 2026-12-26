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
import app.radiolab.core.tr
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
import app.radiolab.core.plot.compact
import app.radiolab.core.plot.fixed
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
            if (s.carrierNoise) Series.sampled(tr("Con rumore", "With noise"), shown.copyOf(513), 1 / CARRIER_FS, Lab.Cyan, width = 1.2f) else null,
            Series.sampled(tr("Portante", "Carrier"), clean.copyOf(513), 1 / CARRIER_FS, Lab.Amber),
        )
    }
    Plot(wave, Axis(tr("Tempo", "Time"), "s"), Axis(tr("Ampiezza", "Amplitude"), min = -2.2, max = 2.2), height = 190.dp)
    if (spectrum) {
        val spec = remember(shown, s.window) { SpectrumAnalyzer.real(shown, CARRIER_FS, s.window, 4096) }
        val series = remember(spec) { listOf(Series(tr("Spettro", "Spectrum"), spec.frequencies, spec.db, Lab.Cyan)) }
        Plot(series, Axis(tr("Frequenza", "Frequency"), "Hz", 0.0, 40.0), Axis(tr("Livello", "Level"), "dB", -80.0, 10.0), height = 170.dp)
    }
}

@Composable
fun CarrierControls(s: SignalsState) {
    LabSlider(tr("Ampiezza A", "Amplitude A"), s.amplitude, 0.0..2.0, fixed(s.amplitude, 2)) { s.amplitude = it }
    LabSlider(tr("Frequenza f", "Frequency f"), s.frequency, 0.5..30.0, "${fixed(s.frequency, 1)} Hz") { s.frequency = it }
    LabSlider(tr("Fase φ", "Phase φ"), s.phaseDeg, -180.0..180.0, "${fixed(s.phaseDeg, 0)}°") { s.phaseDeg = it }
}

@Composable
internal fun CarrierTool(s: SignalsState) = LabPane(
    plots = { CarrierPlots(s) },
    controls = {
        Panel("s(t) = A·cos(2πft + φ)") {
            CarrierControls(s)
            LabSwitch(tr("Rumore bianco gaussiano", "White Gaussian noise"), s.carrierNoise) { s.carrierNoise = it }
            if (s.carrierNoise) {
                LabSlider("SNR", s.carrierSnr, -10.0..40.0, "${fixed(s.carrierSnr, 0)} dB") { s.carrierSnr = it }
                SeedRow(s.carrierSeed) { s.carrierSeed = it }
            }
        }
        Panel(tr("Letture", "Readings")) {
            Reading(tr("Periodo 1/f", "Period 1/f"), "${compact(1 / s.frequency)} s")
            Reading(tr("Lunghezza d'onda a 433,92 MHz", "Wavelength at 433.92 MHz"), "${compact(299_792_458 / 433.92e6 * 100)} cm")
            Reading(tr("Potenza A²/2", "Power A²/2"), compact(s.amplitude * s.amplitude / 2))
            Reading(tr("Livello di picco", "Peak level"), if (s.amplitude > 0) "${fixed(20 * log10(s.amplitude), 1)} dB" else "–")
        }
        Panel(tr("Finestra della FFT", "FFT window")) {
            ChipChoice(Window.values().toList(), s.window, { it.label }) { s.window = it }
            Small(tr("La finestra rettangolare ha il picco più stretto ma lobi laterali alti; le altre scambiano risoluzione con pulizia.", "The rectangular window has the narrowest peak but high side lobes; the others trade resolution for cleanliness."))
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
            Series.sampled(tr("Segnale vero, ${fixed(s.toneFrequency, 1)} Hz", "True signal, ${fixed(s.toneFrequency, 1)} Hz"), dense, 0.001, Lab.Amber, width = 1.4f),
            Series.sampled(tr("Ricostruito, ${fixed(alias, 1)} Hz", "Reconstructed, ${fixed(alias, 1)} Hz"), seen, 0.001, Lab.Cyan, dashed = true),
            Series(tr("Campioni", "Samples"), x, y, Lab.Rose, Draw.STEM),
        )
    }
    Plot(series, Axis(tr("Tempo", "Time"), "s", 0.0, 2.0), Axis(tr("Ampiezza", "Amplitude"), min = -1.3, max = 1.3), height = 220.dp)
    val folding = remember(s.sampleRate) {
        val f = DoubleArray(401) { it * 0.1 }
        listOf(Series(tr("Frequenza apparente", "Apparent frequency"), f, DoubleArray(f.size) { Signals.aliasFrequency(f[it], s.sampleRate) }, Lab.Cyan))
    }
    Plot(
        folding, Axis(tr("Frequenza vera", "True frequency"), "Hz", 0.0, 40.0), Axis(tr("Frequenza apparente", "Apparent frequency"), "Hz", 0.0, 21.0), height = 150.dp, cursors = false,
        guides = listOf(Guide(s.toneFrequency, tr("tono", "tone"), Lab.Amber), Guide(s.sampleRate / 2, "Nyquist", Lab.TextDim)),
    )
}

@Composable
fun SamplingControls(s: SignalsState) {
    LabSlider(tr("Frequenza del tono", "Tone frequency"), s.toneFrequency, 0.5..40.0, "${fixed(s.toneFrequency, 1)} Hz") { s.toneFrequency = Math.rint(it * 10) / 10 }
    LabSlider(tr("Frequenza di campionamento fs", "Sampling rate fs"), s.sampleRate, 4.0..40.0, "${fixed(s.sampleRate, 0)} Hz") { s.sampleRate = Math.rint(it) }
}

@Composable
internal fun SamplingTool(s: SignalsState) = LabPane(
    plots = { SamplingPlots(s) },
    controls = {
        val alias = Signals.aliasFrequency(s.toneFrequency, s.sampleRate)
        val ok = s.toneFrequency <= s.sampleRate / 2
        Panel { SamplingControls(s) }
        Panel(tr("Letture", "Readings")) {
            Reading(tr("Limite di Nyquist fs/2", "Nyquist limit fs/2"), "${fixed(s.sampleRate / 2, 1)} Hz")
            Reading(tr("Frequenza apparente", "Apparent frequency"), "${fixed(alias, 1)} Hz", color = if (ok) Lab.Good else Lab.Warning)
        }
        if (ok) Note(tr("Il tono sta sotto fs/2: dai campioni si può ricostruire esattamente.", "The tone is below fs/2: it can be reconstructed exactly from the samples."), NoteKind.GOOD)
        else Note(tr("Il tono supera fs/2. I campioni sono identici a quelli di un'onda a ${fixed(alias, 1)} Hz: l'informazione è persa e nessun calcolo successivo può recuperarla.", "The tone exceeds fs/2. The samples are identical to those of a ${fixed(alias, 1)} Hz wave: the information is lost and no later computation can recover it."), NoteKind.WARNING)
        Note(tr("La formula è |f − fs·arrotonda(f/fs)|. È anche il motivo per cui davanti a ogni convertitore c'è un filtro passa-basso.", "The formula is |f − fs·round(f/fs)|. It is also why there is a low-pass filter in front of every converter."))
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
            val response = remember(h) { Filters.responseDb(h).let { r -> listOf(Series(tr("Risposta", "Response"), DoubleArray(r.frequencies.size) { r.frequencies[it] * fs }, r.db, Lab.Amber)) } }
            Plot(response, Axis(tr("Frequenza", "Frequency"), "Hz", 0.0, 500.0), Axis(tr("Guadagno", "Gain"), "dB", -90.0, 10.0), height = 150.dp)
            val time = remember(input, output) {
                listOf(
                    Series.sampled(tr("Ingresso", "Input"), input.copyOfRange(200, 500), 1.0, Lab.Cyan, width = 1.1f),
                    Series.sampled(tr("Uscita", "Output"), output.copyOfRange(200, 500), 1.0, Lab.Amber),
                )
            }
            Plot(time, Axis(tr("Tempo", "Time"), "ms"), Axis(tr("Ampiezza", "Amplitude")), height = 170.dp)
            val spec = remember(input, output) {
                val a = SpectrumAnalyzer.real(input, fs)
                val b = SpectrumAnalyzer.real(output, fs)
                listOf(Series(tr("Ingresso", "Input"), a.frequencies, a.db, Lab.Cyan, width = 1.1f), Series(tr("Uscita", "Output"), b.frequencies, b.db, Lab.Amber))
            }
            Plot(spec, Axis(tr("Frequenza", "Frequency"), "Hz", 0.0, 500.0), Axis(tr("Livello", "Level"), "dB", -80.0, 10.0), height = 150.dp)
        },
        controls = {
            Panel(tr("Tipo di filtro", "Filter type")) {
                ChipChoice(FilterKind.values().toList(), s.filter, { it.label }) { s.filter = it }
                if (s.filter == FilterKind.HIGHPASS || s.filter == FilterKind.BANDPASS)
                    LabSlider(tr("Taglio inferiore", "Lower cutoff"), s.lowCut, 0.01..0.40, "${fixed(s.lowCut * fs, 0)} Hz") { s.lowCut = it }
                if (s.filter == FilterKind.LOWPASS || s.filter == FilterKind.BANDPASS)
                    LabSlider(tr("Taglio superiore", "Upper cutoff"), s.highCut, 0.02..0.45, "${fixed(max(s.highCut, s.lowCut.takeIf { _ -> s.filter == FilterKind.BANDPASS }?.plus(0.01) ?: 0.0) * fs, 0)} Hz") { s.highCut = it }
                IntSlider(if (s.filter == FilterKind.MOVING_AVERAGE) tr("Campioni mediati", "Averaged samples") else tr("Coefficienti", "Coefficients"), s.taps, 3..201, "${s.taps or 1}") { s.taps = it }
            }
            Panel(tr("Segnale di prova", "Test signal")) {
                Small(tr("Tre toni a 20, 90 e 250 Hz più rumore, campionati a 1 kHz.", "Three tones at 20, 90 and 250 Hz plus noise, sampled at 1 kHz."))
                LabSlider(tr("Rumore σ", "Noise σ"), s.filterNoise, 0.0..2.0, fixed(s.filterNoise, 2)) { s.filterNoise = it }
                SeedRow(s.filterSeed) { s.filterSeed = it }
            }
            Panel(tr("Letture", "Readings")) {
                Reading(tr("Ritardo introdotto", "Delay introduced"), "${(h.size - 1) / 2} ms")
                Reading(tr("Potenza in ingresso", "Input power"), "${fixed(Db.fromLinear(Signals.power(input)), 1)} dB")
                Reading(tr("Potenza in uscita", "Output power"), "${fixed(Db.fromLinear(max(1e-12, Signals.power(output))), 1)} dB")
            }
            Note(tr("Più coefficienti danno una transizione più ripida, ma anche più ritardo: la larghezza della transizione è circa 3,3·fs/N con la finestra di Hamming.", "More coefficients give a steeper transition, but also more delay: the transition width is about 3.3·fs/N with the Hamming window."))
        },
    )
}
