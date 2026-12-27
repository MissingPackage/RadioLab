# %% [it]
# # Filtri digitali
#
# La temperatura letta da un sensore traballa di qualche decimo, eppure la stanza cambia piano. Se fai la
# media degli ultimi dieci valori la linea si calma, ma reagisce in ritardo quando apri la finestra. Hai
# appena costruito un filtro, con il suo pregio e il suo difetto.
# %% [en]
# # Digital filters
#
# The temperature read by a sensor wobbles by a few tenths, yet the room changes slowly. Average the last
# ten values and the line calms down, but it reacts late when you open the window. You have just built a
# filter, with its virtue and its flaw.

# %%
import numpy as np
from radiolab import dsp, plot, signals, widgets

rng = np.random.default_rng(1)
seconds = np.arange(300.0)
room = np.where(seconds < 150, 22.0, 18 + 4 * np.exp(-(seconds - 150) / 20))   # «la finestra si apre a 150 s|the window opens at 150 s»
sensor = room + rng.normal(0, 0.4, len(seconds))

@widgets.interact(n=widgets.Slider(1, 60, value=10, label="«Valori mediati|Values averaged»"))
def average(n):
    smooth = np.convolve(sensor, np.ones(n) / n)[:len(sensor)]
    smooth[:n] = np.nan
    print(f"«rumore|noise» 0.4 → {0.4 / np.sqrt(n):.2f} °C, «ritardo|delay» {(n - 1) / 2:g} s")
    with plot.figure(title="«Media mobile|Moving average»", xlabel="s", ylabel="°C", ylim=(16.5, 23.5)) as f:
        f.line(seconds, sensor, label="«sensore|sensor»")
        f.line(seconds, smooth, label="«media|average»")
        f.line(seconds, room, label="«vera|true»", dashed=True)

# %% [it]
# ## Un filtro è una lista di pesi
#
# La media mobile somma gli ultimi valori con pesi uguali. Con pesi diversi si ottengono filtri diversi:
#
# $$y_n = \sum_{k=0}^{M-1} h_k\, x_{n-k}$$
#
# Il rumore indipendente si riduce di $\sqrt{M}$, il ritardo è $(M-1)/2$ campioni.
#
# L'effetto sulle **frequenze** è la trasformata dei pesi, $H(f)$: ogni sinusoide esce con la stessa
# frequenza, solo più debole e in ritardo. La media mobile ha dei buchi e delle gobbe; un buon passa-basso
# ha una zona che passa e una che si ferma.
# %% [en]
# ## A filter is a list of weights
#
# The moving average adds the last values with equal weights. Different weights give different filters:
#
# $$y_n = \sum_{k=0}^{M-1} h_k\, x_{n-k}$$
#
# Independent noise falls by $\sqrt{M}$, the delay is $(M-1)/2$ samples.
#
# The effect on **frequencies** is the transform of the weights, $H(f)$: each sinusoid comes out with the
# same frequency, only weaker and later. The moving average has holes and humps; a good low-pass has a zone
# that passes and one that stops.

# %%
from scipy.signal import firwin

@widgets.interact(
    taps=widgets.Slider(3, 101, value=31, step=2, label="«Pesi|Weights»"),
    cutoff=widgets.Slider(20, 450, value=100, unit="Hz", label="«Taglio|Cutoff»"),
)
def shapes(taps, cutoff):
    kinds = {"«media mobile|moving average»": np.ones(taps) / taps, "«passa-basso|low-pass»": firwin(taps, cutoff, fs=1000)}
    response, weights = views = plot.tabs("«Frequenza|Frequency»", "«Pesi|Weights»", title="«Due filtri a confronto|Two filters compared»")
    with views:
        for name, h in kinds.items():
            H = np.abs(np.fft.rfft(h, 4096))
            response.line(np.fft.rfftfreq(4096, 1 / 1000), 20 * np.log10(np.maximum(H, 1e-5)), label=name)
            weights.line(np.arange(taps), h, label=name)
        response.xlabel, response.ylabel, response.ylim = "Hz", "dB", (-80, 5)
        response.vline(cutoff, label="«taglio|cutoff»")

# %% [it]
# Più pesi, più ripido il bordo: la zona di passaggio è larga circa $3{,}3\, f_s / M$. Un filtro ripido
# costa ritardo e calcolo.
#
# ## Isolare una trasmissione
#
# Due trasmettitori parlano insieme su frequenze vicine. Il passa-banda ne lascia passare uno. Stringi
# troppo e perdi i bordi dei bit; allarga troppo e torna l'altro. Il filtro di canale del Flipper, 270 o
# 650 kHz, fa esattamente questo.
# %% [en]
# More weights, steeper edge: the transition is about $3.3\, f_s / M$ wide. A steep filter costs delay and
# computation.
#
# ## Isolating a transmission
#
# Two transmitters talk at once on close frequencies. The band-pass lets one through. Too narrow and you
# lose the edges of the bits; too wide and the other comes back. The channel filter of the Flipper, 270 or
# 650 kHz, does exactly this.

# %%
bits = signals.to_bits("10110010 01101001")
wanted = signals.ook(bits, 48000, 500)
other = signals.ook(signals.random_bits(16, seed=9), 48000, 500) * np.exp(2j * np.pi * 5000 * wanted.time)
mixed = signals.awgn(wanted + other.samples, 15, seed=1)

@widgets.interact(width=widgets.Slider(200, 12000, value=1500, step=100, unit="Hz", label="«Banda|Bandwidth»"))
def isolate(width):
    clean = dsp.lowpass(mixed, width / 2, taps=201)
    level = np.abs(clean.samples).reshape(len(bits), -1).mean(axis=1)
    read = (level > 0.5).astype(int)
    print(f"{'«trasmessi|sent»':<10}", *bits)
    print(f"{'«letti|read»':<10}", *read, f" {np.sum(read != bits)} «errori|errors»")
    a, b = views = plot.tabs("«Inviluppo|Envelope»", "«Spettro|Spectrum»", title="«Dopo il filtro|After the filter»")
    with views:
        a.line(mixed.time * 1000, np.abs(mixed.samples), label="«prima|before»")
        a.line(clean.time * 1000, np.abs(clean.samples), label="«dopo|after»")
        a.xlabel, a.ylim = "ms", (0, 2.6)
        for name, x in (("«prima|before»", mixed), ("«dopo|after»", clean)):
            s = dsp.spectrum(x, nfft=4096)
            b.line(s.frequencies, s.values, label=name)
        b.xlabel, b.ylabel, b.xlim, b.ylim = "Hz", "dB", (-10000, 10000), (-80, 5)

# %% [it]
# ## Il filtro migliore per un impulso noto
#
# Se conosci la **forma** di ciò che cerchi, il filtro che lo fa emergere di più dal rumore bianco è la
# forma stessa: il filtro adattato. Qui l'impulso è nel rumore, invisibile, e il filtro lo trova.
# %% [en]
# ## The best filter for a known pulse
#
# If you know the **shape** of what you look for, the filter that makes it stand out most from white noise is
# the shape itself: the matched filter. Here the pulse is in the noise, invisible, and the filter finds it.

# %%
@widgets.interact(amplitude=widgets.Slider(0, 1.5, value=0.5, label="«Ampiezza|Amplitude»"), seed=widgets.Slider(0, 30, value=2, label="«Rumore n.|Noise no.»"))
def find(amplitude, seed):
    pulse = np.sign(np.sin(2 * np.pi * np.linspace(0, 1, 200) ** 2 * 6))
    x = np.random.default_rng(seed).normal(size=2000)
    x[1200:1400] += amplitude * pulse
    out = np.correlate(x, pulse, "valid") / np.sqrt(np.sum(pulse ** 2))
    print(f"«massimo in posizione|peak at position» {np.argmax(np.abs(out))} («vera|true» 1200), {np.abs(out).max():.1f} σ")
    a, b = views = plot.panels(2, 1, shared=True, title="«Prima e dopo|Before and after»")
    with views:
        a.line(x)
        a.title = "«Ricevuto|Received»"
        b.line(out)
        b.vline(1200, label="«vera|true»")
        b.title, b.ylabel = "«Dopo il filtro adattato|After the matched filter»", "σ"

# %% [it]
# ## Limiti
#
# Tutti questi filtri sono **lineari**: contro un singolo valore assurdo, per esempio un pacchetto con RSSI
# sbagliato, funziona meglio la mediana. Un filtro non crea informazione: ciò che ha la stessa frequenza del
# segnale resta. E `dsp.lowpass` riallinea l'uscita, cosa possibile solo a registrazione finita: dal vivo il
# ritardo non si evita.
#
# **Con i tuoi dati**: carica una registrazione con `archive.load(...)` e filtra la sua colonna `rssi_dbm`.
# %% [en]
# ## Limits
#
# All these filters are **linear**: against a single absurd value, such as a packet with a wrong RSSI, the
# median works better. A filter creates no information: what has the same frequency as the signal stays. And
# `dsp.lowpass` realigns its output, which is possible only once the recording is over: live, the delay
# cannot be avoided.
#
# **With your data**: load a recording with `archive.load(...)` and filter its `rssi_dbm` column.
