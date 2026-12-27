# %% [it]
# # Dal bit al segnale radio
#
# Premi un telecomando a 433 MHz accanto al Flipper in ascolto e sullo schermo compaiono barre: portante
# presente, portante assente. Quelle barre sono bit. Ma un'antenna non trasmette «uno» e «zero»:
# trasmette un'onda. In questo notebook seguiamo una lettera, dai suoi bit fino all'onda e ritorno.
# %% [en]
# # From bits to a radio signal
#
# Press a 433 MHz remote control next to a listening Flipper and bars appear on the screen: carrier
# present, carrier absent. Those bars are bits. But an antenna does not transmit "one" and "zero": it
# transmits a wave. In this notebook we follow a letter from its bits to the wave, and back.

# %%
import numpy as np
from radiolab import dsp, plot, signals, widgets

letter = "R"
bits = signals.to_bits(f"{ord(letter):08b}")
print(letter, "=", ord(letter), "=", bits)

# %% [it]
# ## Un'onda che si accende e si spegne
#
# Il modo più semplice è l'OOK: $b(t)$ vale 1 o 0 e moltiplica la portante.
#
# $$s(t) = b(t)\,\cos(2\pi f_c t)$$
#
# Le portanti vere hanno milioni di cicli al secondo: in un bit ce ne sono migliaia e non si vedrebbero.
# Qui la portante è di pochi cicli per bit, solo per poterla guardare. Tocca i nomi in alto per passare
# dal tempo alla frequenza.
# %% [en]
# ## A wave that turns on and off
#
# The simplest way is OOK: $b(t)$ is 1 or 0 and multiplies the carrier.
#
# $$s(t) = b(t)\,\cos(2\pi f_c t)$$
#
# Real carriers make millions of cycles per second: a bit holds thousands of them and they could not be
# seen. Here the carrier makes a few cycles per bit, just to be able to look at it. Tap the names at the
# top to move from time to frequency.

# %%
@widgets.interact(
    bit_rate=widgets.Slider(100, 2000, value=500, step=100, unit="bit/s", label="«Velocità|Speed»"),
    carrier=widgets.Slider(1000, 8000, value=3000, step=500, unit="Hz", label="«Portante|Carrier»"),
)
def transmit(bit_rate, carrier):
    wave = signals.ook(bits, 48000, bit_rate, carrier=carrier)
    time_view, frequency_view = views = plot.tabs("«Tempo|Time»", "«Frequenza|Frequency»", title="«La lettera trasmessa|The letter transmitted»")
    with views:
        time_view.line(wave.time * 1000, wave.samples, label="«onda|wave»")
        time_view.line(wave.time * 1000, dsp.envelope(wave), label="«inviluppo|envelope»")
        time_view.xlabel, time_view.ylabel = "ms", "«Ampiezza|Amplitude»"
        s = dsp.spectrum(wave, nfft=8192)
        frequency_view.line(s.frequencies, s.values)
        frequency_view.vline(carrier, label="«portante|carrier»")
        frequency_view.xlabel, frequency_view.ylabel, frequency_view.ylim, frequency_view.xlim = "Hz", "dB", (-70, 5), (0, 12000)
    print(f"«durata della lettera|time for the letter»: {8 / bit_rate * 1000:.0f} ms")

# %% [it]
# Aumenta la velocità e guarda la frequenza: la riga attorno alla portante **si allarga**. È una legge
# senza eccezioni: più il segnale cambia in fretta, più banda occupa. Per bit di durata $T$ gran parte
# della potenza sta entro $\pm 1/T$ dalla portante. La portante sposta tutto a destra o a sinistra senza
# cambiarne la larghezza.
#
# ## Togliere la portante
#
# Poiché la portante non contiene informazione, i ricevitori la tolgono subito. Resta la **banda
# base complessa**, due numeri per istante, I e Q, che dicono ampiezza e fase:
#
# $$s(t) = \mathrm{Re}\left[ z(t)\, e^{j 2\pi f_c t} \right]$$
#
# RadioLab lavora quasi sempre così. Le due rappresentazioni descrivono lo stesso segnale.
# %% [en]
# Raise the rate and look at the frequency: the line around the carrier **gets wider**. It is a law with
# no exceptions: the faster a signal changes, the more band it takes. For bits of duration $T$ most of
# the power lies within $\pm 1/T$ of the carrier. The carrier shifts everything left or right without
# changing its width.
#
# ## Removing the carrier
#
# Since the carrier holds no information, receivers remove it at once. What is left is the **complex
# baseband**, two numbers for each instant, I and Q, that tell amplitude and phase:
#
# $$s(t) = \mathrm{Re}\left[ z(t)\, e^{j 2\pi f_c t} \right]$$
#
# RadioLab nearly always works this way. The two representations describe the same signal.

# %%
wave = signals.ook(bits, 48000, 500, carrier=6000)
base = signals.to_baseband(wave, 6000)
plot.waveform(base, title="«La lettera senza la portante|The letter without the carrier»")

# %% [it]
# ## Il ritorno
#
# Aggiungi rumore e prova a rileggere la lettera. Il ricevitore fa la media su ogni bit e la confronta
# con una soglia: fare la media è ciò che gli permette di leggere anche quando a occhio non si distingue
# più nulla.
# %% [en]
# ## The way back
#
# Add noise and try to read the letter. The receiver averages over each bit and compares the result
# with a threshold: averaging is what lets it read even when the eye sees nothing any more.

# %%
@widgets.interact(snr=widgets.Slider(-20, 20, value=5, unit="dB", label="SNR"), seed=widgets.Slider(0, 50, value=1, label="«Rumore n.|Noise no.»"))
def receive(snr, seed):
    noisy = signals.awgn(signals.ook(bits, 48000, 500), snr, seed=seed)
    result = dsp.demodulate(noisy)
    code = int("".join(map(str, result.bits)), 2)
    print(f"{'«trasmessi|sent»':<10}", *bits)
    print(f"{'«ricevuti|received»':<10}", *result.bits, "→", chr(code) if 32 <= code < 127 else "?", f"({result.errors} «errori|errors»)")
    plot.line(noisy.time * 1000, noisy.real, title="«Ciò che arriva (I)|What arrives (I)»", xlabel="ms", ylabel="«Ampiezza|Amplitude»")

# %% [it]
# ## Limiti del modello
#
# * Il ricevitore sa già quando comincia ogni bit. Uno vero deve scoprirlo, e per questo i messaggi iniziano con un preambolo.
# * Il rumore è gaussiano e bianco; in un appartamento ci sono anche altri trasmettitori.
# * Qui nulla viene trasmesso: è tutto calcolato.
#
# **Con il Flipper**: registra in *Read RAW* un telecomando tuo, importa il file nel progetto e guarda le
# barre con `subghz.load("nome.sub")`. Ci troverai le durate, non l'onda: il chip radio ha già tolto la portante.
# %% [en]
# ## Limits of the model
#
# * The receiver already knows when each bit begins. A real one must find out, which is why messages start with a preamble.
# * The noise is Gaussian and white; a flat also holds other transmitters.
# * Nothing is transmitted here: it is all computed.
#
# **With the Flipper**: record a remote control of yours with *Read RAW*, import the file into the project
# and look at the bars with `subghz.load("name.sub")`. You will find durations, not the wave: the radio
# chip has already removed the carrier.
