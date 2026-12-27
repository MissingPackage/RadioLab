# %% [it]
# # Fourier, FFT e spettrogrammi
#
# Un ricevitore SDR mostra una cascata colorata: ogni trasmissione è una traccia alla sua frequenza.
# L'antenna, però, riceve una sola linea che oscilla, con tutto mescolato. Che cosa separa le voci? Lo
# stesso calcolo che fa il tuo orecchio con un accordo.
# %% [en]
# # Fourier, FFT and spectrograms
#
# An SDR receiver shows a coloured waterfall: each transmission is a trace at its own frequency. The
# antenna, though, receives a single oscillating line, with everything mixed. What separates the voices?
# The same computation that your ear does with a chord.

# %%
import numpy as np
from radiolab import dsp, plot, signals, widgets

FS = 2000   # «campioni al secondo|samples per second»
chord = signals.superpose(signals.sine(110, 1, duration=1, sample_rate=FS), signals.sine(275, 0.6, duration=1, sample_rate=FS), signals.sine(440, 0.3, duration=1, sample_rate=FS))
a, b = views = plot.panels(2, 1, title="«Tre note insieme|Three notes together»")
with views:
    a.line(chord.time[:200], chord.samples[:200])
    a.xlabel = "s"
    s = dsp.spectrum(chord)
    b.line(s.frequencies, s.values)
    b.xlabel, b.ylabel, b.ylim = "Hz", "dB", (-80, 5)

# %% [it]
# ## Cercare una frequenza avvolgendola
#
# Per sapere se nel segnale c'è la frequenza $f$, si avvolge il segnale attorno a un cerchio che gira $f$
# volte al secondo e si guarda dove sta il **baricentro**. Se nel segnale quella frequenza non c'è, i punti
# si distribuiscono tutto intorno e il baricentro resta al centro. Se c'è, si accumulano da un lato.
#
# $$X(f) = \frac{1}{N}\sum_n x_n\, e^{-j 2\pi f n / f_s}$$
#
# Muovi $f$ e cerca le tre note.
# %% [en]
# ## Looking for a frequency by winding
#
# To know whether frequency $f$ is in the signal, wind the signal around a circle that turns $f$ times a
# second and look where the **centre of mass** is. If that frequency is not there, the points spread all
# around and the centre of mass stays in the middle. If it is, they pile up on one side.
#
# $$X(f) = \frac{1}{N}\sum_n x_n\, e^{-j 2\pi f n / f_s}$$
#
# Move $f$ and look for the three notes.

# %%
@widgets.interact(f=widgets.Slider(50, 500, value=100, step=1, unit="Hz", label="«Frequenza f|Frequency f»"))
def wind(f):
    z = chord.samples * np.exp(-2j * np.pi * f * chord.time)
    center = z.mean()
    print(f"|X| = {abs(center):.3f}   «ampiezza|amplitude» 2|X| = {2 * abs(center):.2f}")
    with plot.figure(title="«Il segnale avvolto|The wound signal»", equal=True, xlim=(-2, 2), ylim=(-2, 2)) as p:
        p.line(z.real, z.imag)
        p.scatter([center.real], [center.imag], size=7, label="«baricentro|centre of mass»")

# %% [it]
# La **FFT** fa questo per tutte le frequenze insieme, riusando i calcoli: per un milione di campioni
# servono circa venti milioni di operazioni invece di mille miliardi.
#
# ## Quanto si possono avvicinare due frequenze?
#
# Osservando per un tempo $T$ si distinguono frequenze lontane almeno circa $1/T$. Non dipende dalla
# velocità di campionamento: per vedere più fine bisogna **ascoltare più a lungo**.
# %% [en]
# The **FFT** does this for all frequencies together, reusing the work: a million samples take about twenty
# million operations instead of a million million.
#
# ## How close can two frequencies be?
#
# Observing for a time $T$ tells apart frequencies at least about $1/T$ apart. It does not depend on the
# sampling rate: to see finer you must **listen longer**.

# %%
@widgets.interact(
    gap=widgets.Slider(0.5, 30, value=8, unit="Hz", label="«Distanza|Distance»"),
    duration=widgets.Slider(0.05, 2, value=0.5, unit="s", label="«Ascolto|Listening»"),
    window=widgets.Dropdown({"Hann": "hann", "«Nessuna|None»": "boxcar", "Blackman": "blackman"}, label="«Finestra|Window»"),
    weak=widgets.Slider(-60, 0, value=0, unit="dB", label="«La seconda|The second»"),
)
def resolution(gap, duration, window, weak):
    x = signals.sine(200, duration=duration, sample_rate=FS) + signals.sine(200 + gap, 10 ** (weak / 20), duration=duration, sample_rate=FS)
    s = dsp.spectrum(x, window=window, nfft=16384)
    print(f"1/T = {1 / duration:.1f} Hz")
    with plot.figure(title="«Due sinusoidi vicine|Two close sinusoids»", xlabel="Hz", ylabel="dB", xlim=(120, 320), ylim=(-90, 10)) as f:
        f.line(s.frequencies, s.values)
        f.vline(200)
        f.vline(200 + gap)

# %% [it]
# Porta la seconda a −40 dB e la distanza a 30 Hz. Senza finestra sparisce sotto le «code» della prima; con
# Hann o Blackman riappare. La finestra smussa i bordi dell'osservazione: le code scendono, la riga si
# allarga un po'. È sempre uno scambio.
#
# ## Quando la frequenza cambia
#
# Lo spettro di tutto il segnale dice **quali** frequenze ci sono, non **quando**. Lo spettrogramma taglia il
# segnale a pezzi e fa la FFT di ciascuno. Pezzi lunghi: frequenze nitide, istanti sfocati. Pezzi corti: il
# contrario.
# %% [en]
# Bring the second to −40 dB and the distance to 30 Hz. Without a window it disappears under the "tails" of
# the first; with Hann or Blackman it comes back. The window smooths the edges of the observation: tails go
# down, the line gets a little wider. It is always a trade-off.
#
# ## When the frequency changes
#
# The spectrum of the whole signal tells **which** frequencies there are, not **when**. The spectrogram cuts
# the signal in pieces and does the FFT of each. Long pieces: sharp frequencies, blurred instants. Short
# pieces: the opposite.

# %%
hops = np.repeat([-600, 200, 700, -200, 400], FS // 5)
hopping = signals.Signal(np.exp(2j * np.pi * np.cumsum(hops) / FS), FS)

@widgets.interact(
    nfft=widgets.Dropdown([16, 32, 64, 128, 256, 512], value=64, label="«Campioni per pezzo|Samples per piece»"),
    snr=widgets.Slider(-10, 30, value=15, unit="dB", label="SNR"),
)
def cut(nfft, snr):
    print(f"«un pezzo dura|a piece lasts» {nfft / FS * 1000:.0f} ms, «una riga è larga|a line is» {FS / nfft:.0f} Hz")
    plot.waterfall(signals.awgn(hopping, snr, seed=1), nfft=nfft, hop=max(4, nfft // 4), title="«Salti di frequenza|Frequency hops»")

# %% [it]
# ## Sotto i piedi: l'aliasing
#
# Con $f_s$ campioni al secondo le frequenze oltre $f_s/2$ si travestono da frequenze più basse, e dopo il
# campionamento nessun calcolo può smascherarle. Serve un filtro **prima** del convertitore.
# %% [en]
# ## Underfoot: aliasing
#
# With $f_s$ samples per second, frequencies beyond $f_s/2$ dress up as lower ones, and after sampling no
# computation can unmask them. It takes a filter **before** the converter.

# %%
@widgets.interact(true=widgets.Slider(10, 1900, value=300, unit="Hz", label="«Frequenza vera|True frequency»"))
def alias(true):
    x = signals.sample(lambda t: np.cos(2 * np.pi * true * t), 1000, duration=0.5)
    print(f"«campionata a|sampled at» 1000 Hz «si vede a|it is seen at» {dsp.spectrum(x).peak()[0]:.0f} Hz")

# %% [it]
# ## Limiti
#
# Le registrazioni RAW del Flipper contengono durate, non campioni dell'onda: il loro «spettro» direbbe
# quanto spesso si accende la portante, non a quale frequenza sta. Per una cascata vera serve un ricevitore
# SDR; i suoi campioni I/Q si possono importare nel progetto e leggere con `np.fromfile`.
# %% [en]
# ## Limits
#
# RAW recordings of the Flipper contain durations, not samples of the wave: their "spectrum" would tell how
# often the carrier turns on, not at which frequency it is. A real waterfall takes an SDR receiver; its I/Q
# samples can be imported into the project and read with `np.fromfile`.
