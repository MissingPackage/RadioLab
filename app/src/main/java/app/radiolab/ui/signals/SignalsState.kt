package app.radiolab.ui.signals

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.radiolab.core.Tr
import app.radiolab.core.dsp.BerPoint
import app.radiolab.core.dsp.FilterKind
import app.radiolab.core.dsp.LinkParams
import app.radiolab.core.dsp.Modulation
import app.radiolab.core.dsp.Window

enum class SignalTool(label: Tr) {
    CARRIER(Tr("Portante", "Carrier")), LINK(Tr("Dal bit all'onda", "From bit to wave")), SAMPLING(Tr("Campionamento", "Sampling")), FILTERS(Tr("Filtri", "Filters")), BER(Tr("BER e SNR", "BER and SNR"));

    val label: String by label
}

enum class LinkView(label: Tr) {
    CHIPS(Tr("Bit e chip", "Bits and chips")), TRANSMITTED(Tr("Onda trasmessa", "Transmitted wave")), RECEIVED(Tr("Ricevuto", "Received")), FILTERED(Tr("Filtro adattato", "Matched filter")),
    CONSTELLATION(Tr("Costellazione", "Constellation")), EYE(Tr("Occhio", "Eye")), SYNC(Tr("Sincronismo", "Timing")), SPECTRUM(Tr("Spettro", "Spectrum")), SPECTROGRAM(Tr("Spettrogramma", "Spectrogram"));

    val label: String by label
}

/** Signal lab settings: they stay alive when moving between screens. */
@Stable
class SignalsState {
    var tool by mutableStateOf(SignalTool.LINK)

    // Carrier
    var amplitude by mutableStateOf(1.0)
    var frequency by mutableStateOf(5.0)
    var phaseDeg by mutableStateOf(0.0)
    var carrierNoise by mutableStateOf(false)
    var carrierSnr by mutableStateOf(10.0)
    var window by mutableStateOf(Window.HANN)
    var carrierSeed by mutableStateOf(1L)

    // Chain
    var bitText by mutableStateOf("10110010")
    var link by mutableStateOf(LinkParams())
    var view by mutableStateOf(LinkView.TRANSMITTED)

    // Sampling
    var toneFrequency by mutableStateOf(3.0)
    var sampleRate by mutableStateOf(20.0)

    // Filters
    var filter by mutableStateOf(FilterKind.LOWPASS)
    var lowCut by mutableStateOf(0.05)
    var highCut by mutableStateOf(0.12)
    var taps by mutableStateOf(51)
    var filterSeed by mutableStateOf(1L)
    var filterNoise by mutableStateOf(0.5)

    // BER
    var berModulations by mutableStateOf(setOf(Modulation.BPSK, Modulation.OOK, Modulation.FSK))
    var berBits by mutableStateOf(100_000)
    var berSeed by mutableStateOf(1L)
    var berConfidence by mutableStateOf(0.95)
    val berResults = mutableStateListOf<Pair<Modulation, BerPoint>>()
    var berRunning by mutableStateOf(false)
}
