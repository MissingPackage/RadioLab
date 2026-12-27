# %% [it]
# # Fase e interferenza
#
# Sposta il telefono di sei centimetri e il segnale di un dispositivo Bluetooth può crollare di 20 dB,
# per poi tornare come prima. Non è diventato più lontano: nello stesso punto arrivano due onde, e lì una
# sale mentre l'altra scende. Due segnali sommati possono dare **meno** di uno solo.
# %% [en]
# # Phase and interference
#
# Move the phone by six centimetres and the signal of a Bluetooth device may collapse by 20 dB, and then
# come back. It did not get farther: two waves arrive at the same point, and there one rises while the
# other falls. Two signals added together can give **less** than one.

# %%
import numpy as np
from radiolab import plot, signals, widgets

@widgets.interact(
    phase=widgets.Slider(0, 360, value=60, unit="°", label="«Sfasamento|Phase difference»"),
    amplitude=widgets.Slider(0, 1.5, value=1, label="«Ampiezza della seconda|Amplitude of the second»"),
)
def add(phase, amplitude):
    a = signals.sine(2, duration=1, sample_rate=400)
    b = signals.sine(2, amplitude=amplitude, phase_deg=phase, duration=1, sample_rate=400)
    total = abs(1 + amplitude * np.exp(1j * np.radians(phase)))
    level = 20 * np.log10(total) if total > 1e-9 else -np.inf
    print(f"«ampiezza della somma|amplitude of the sum» {total:.2f}, {level:+.1f} dB «rispetto alla prima onda sola|compared with the first wave alone»")
    with plot.figure(title="«Due onde e la loro somma|Two waves and their sum»", xlabel="«Tempo (s)|Time (s)»", ylim=(-2.6, 2.6)) as f:
        f.line(a.time, a.samples, label="«prima|first»", dashed=True)
        f.line(b.time, b.samples, label="«seconda|second»", dashed=True)
        f.line(a.time, a.samples + b.samples, label="«somma|sum»")

# %% [it]
# ## Frecce al posto delle onde
#
# Ogni sinusoide della stessa frequenza è una freccia: lunga $A$, con angolo $\varphi$. Sommare le onde è
# mettere le frecce una in fila all'altra:
#
# $$\left|1 + A e^{j\varphi}\right|^2 = 1 + A^2 + 2A\cos\varphi$$
#
# L'ultimo termine è l'**interferenza**. In fase si ottiene il doppio dell'ampiezza e il quadruplo della
# potenza, +6 dB; in opposizione, con ampiezze uguali, nulla. L'energia non sparisce: va dove le due onde
# si rinforzano.
#
# ## Muoversi nello spazio
#
# Lo sfasamento dipende dalla differenza di cammino $\Delta$: ogni lunghezza d'onda $\lambda = c/f$ è un
# giro completo, $\varphi = 2\pi\Delta/\lambda$. Qui un ricevitore si muove fra un trasmettitore e una
# parete che riflette.
# %% [en]
# ## Arrows instead of waves
#
# Every sinusoid of the same frequency is an arrow: $A$ long, at angle $\varphi$. Adding waves means
# putting the arrows one after the other:
#
# $$\left|1 + A e^{j\varphi}\right|^2 = 1 + A^2 + 2A\cos\varphi$$
#
# The last term is the **interference**. In phase you get twice the amplitude and four times the power,
# +6 dB; in opposition, with equal amplitudes, nothing. Energy does not disappear: it goes where the two
# waves reinforce each other.
#
# ## Moving through space
#
# The phase difference depends on the path difference $\Delta$: each wavelength $\lambda = c/f$ is a
# complete turn, $\varphi = 2\pi\Delta/\lambda$. Here a receiver moves between a transmitter and a wall
# that reflects.

# %%
C = 299_792_458

@widgets.interact(
    band=widgets.Dropdown({"433 MHz": 433.92e6, "868 MHz": 868.35e6, "«2,4 GHz (Bluetooth)|2.4 GHz (Bluetooth)»": 2.44e9}, value=2.44e9, label="«Banda|Band»"),
    reflection=widgets.Slider(0, 1, value=0.7, label="«Riflessione della parete|Reflection of the wall»"),
)
def standing(band, reflection):
    wall = 3.0
    x = np.linspace(0.5, wall - 0.01, 3000)
    k = 2 * np.pi * band / C
    # «cammino diretto x, riflesso 2·parete − x; la parete inverte il segno|direct path x, reflected 2·wall − x; the wall flips the sign»
    field = np.exp(-1j * k * x) / x - reflection * np.exp(-1j * k * (2 * wall - x)) / (2 * wall - x)
    print(f"λ = {C / band * 100:.1f} cm, «un minimo ogni|a minimum every» {C / band * 50:.1f} cm")
    with plot.figure(title="«Potenza verso la parete|Power towards the wall»", xlabel="«Distanza dal trasmettitore (m)|Distance from the transmitter (m)»", ylabel="dB") as f:
        f.line(x, 20 * np.log10(np.abs(field)), label="«con la parete|with the wall»")
        f.line(x, -20 * np.log10(x), label="«senza|without»", dashed=True)

# %% [it]
# I minimi distano **mezza lunghezza d'onda**, 6 cm a 2,4 GHz e 35 cm a 433 MHz, e sono più profondi
# vicino alla parete, dove le due onde hanno ampiezze simili. Ingrandisci e misura la distanza con due cursori.
#
# ## Due antenne che puntano
#
# La stessa somma si può usare di proposito. Due antenne vicine, alimentate con uno sfasamento scelto da
# te, mandano più potenza in una direzione. Così funzionano le antenne che inseguono il telefono nel 5G.
# %% [en]
# The minima are **half a wavelength** apart, 6 cm at 2.4 GHz and 35 cm at 433 MHz, and are deeper near
# the wall, where the two waves have similar amplitudes. Zoom in and measure the distance with two cursors.
#
# ## Two antennas that aim
#
# The same sum can be used on purpose. Two antennas close together, fed with a phase difference that you
# choose, send more power in one direction. This is how antennas follow the phone in 5G.

# %%
@widgets.interact(
    spacing=widgets.Slider(0.1, 2, value=0.5, unit="λ", label="«Distanza|Spacing»"),
    feed=widgets.Slider(-180, 180, value=0, unit="°", label="«Sfasamento|Phase difference»"),
    antennas=widgets.Slider(2, 8, value=2, step=1, label="«Antenne|Antennas»"),
)
def pattern(spacing, feed, antennas):
    angle = np.linspace(0, 2 * np.pi, 721)
    step = 2 * np.pi * spacing * np.cos(angle) + np.radians(feed)
    total = np.abs(sum(np.exp(1j * n * step) for n in range(antennas))) / antennas
    plot.polar(angle, 20 * np.log10(np.maximum(total, 1e-3)), title="«Dove va la potenza (dB)|Where the power goes (dB)»", ylim=(-30, 0))

# %% [it]
# ## Limiti
#
# Le onde qui hanno una sola frequenza e la parete riflette in modo perfetto a ogni angolo. In una
# stanza le riflessioni sono decine: è il tema del notebook 10.
#
# **Con un dispositivo vero**: apri lo scanner BLE, scegli un beacon fermo e sposta il telefono molto
# lentamente, pochi centimetri alla volta. I salti di 10 o 20 dB su spostamenti di 6 cm sono questi. Il
# Bluetooth annuncia su tre canali diversi e il telefono non dice quale: i minimi appaiono più confusi.
# %% [en]
# ## Limits
#
# The waves here have a single frequency and the wall reflects perfectly at every angle. In a room there
# are tens of reflections: that is notebook 10.
#
# **With a real device**: open the BLE scanner, choose a beacon that stands still and move the phone very
# slowly, a few centimetres at a time. Jumps of 10 or 20 dB over 6 cm are these. Bluetooth advertises on
# three different channels and the phone does not say which: the minima look more blurred.
