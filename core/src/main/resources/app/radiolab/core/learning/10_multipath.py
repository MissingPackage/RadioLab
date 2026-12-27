# %% [it]
# # Propagazione multipath
#
# Appoggia un beacon e il telefono, fermi, e registra la potenza ricevuta. Poi fai camminare qualcuno
# nella stanza: la linea, prima quasi piatta, comincia a saltare, anche se nessuno passa in mezzo.
# Al telefono non arriva un'onda sola ma decine, rimbalzate su pareti, tavoli e persone. Basta che una
# cambi e la somma cambia tutta.
# %% [en]
# # Multipath propagation
#
# Put down a beacon and the phone, both still, and record the received power. Then have someone walk
# around the room: the line, almost flat before, starts to jump, even if nobody passes in between. Not one
# wave reaches the phone but tens of them, bounced off walls, tables and people. If one changes, the whole
# sum changes.

# %%
import numpy as np
from radiolab import dsp, plot, signals, widgets

@widgets.interact(
    echoes=widgets.Slider(0, 40, value=12, label="«Echi|Echoes»"),
    direct=widgets.Slider(0, 5, value=1.5, label="«Raggio diretto|Direct ray»"),
    room=widgets.Slider(0, 100, value=1, label="«Stanza n.|Room no.»"),
)
def walk(echoes, direct, room):
    rng = np.random.default_rng(room)
    wavelength = 0.123                                     # «2,44 GHz, in metri|2.44 GHz, in metres»
    x = np.linspace(0, 1, 2000)                            # «un metro di cammino|a walk of one metre»
    k = 2 * np.pi / wavelength
    field = direct * np.exp(1j * k * x)
    for angle, phase in zip(rng.uniform(0, 2 * np.pi, echoes), rng.uniform(0, 2 * np.pi, echoes)):
        field = field + np.exp(1j * (k * x * np.cos(angle) + phase)) / np.sqrt(max(echoes, 1))
    power = 20 * np.log10(np.maximum(np.abs(field), 1e-4))
    print(f"«fra il punto migliore e il peggiore|between the best and the worst point»: {power.max() - power.min():.0f} dB")
    plot.line(x * 100, power, title="«Potenza lungo un metro|Power along one metre»", xlabel="cm", ylabel="dB", ylim=(-45, 18))

# %% [it]
# Metti a zero il raggio diretto, come dietro un muro: i minimi diventano profondissimi. Aumentalo e la
# linea si calma. Sono due situazioni con un nome:
#
# * **Rayleigh**: solo echi. Con molti echi indipendenti I e Q diventano gaussiane (teorema del limite centrale), l'ampiezza segue la distribuzione di Rayleigh e la **potenza è esponenziale**.
# * **Rice**: gli stessi echi più un raggio diretto, $K$ volte più potente della loro somma.
#
# Con la potenza esponenziale, la probabilità di essere più di $m$ dB sotto la media è
#
# $$P = 1 - \exp\left(-10^{-m/10}\right) \approx 10^{-m/10}$$
#
# Un punto su cento perde 20 dB o più.
# %% [en]
# Set the direct ray to zero, as behind a wall: the minima become very deep. Raise it and the line calms
# down. These two situations have a name:
#
# * **Rayleigh**: only echoes. With many independent echoes I and Q become Gaussian (central limit theorem), the amplitude follows the Rayleigh distribution and the **power is exponential**.
# * **Rice**: the same echoes plus a direct ray, $K$ times as powerful as their sum.
#
# With exponential power, the probability of being more than $m$ dB below the mean is
#
# $$P = 1 - \exp\left(-10^{-m/10}\right) \approx 10^{-m/10}$$
#
# One point in a hundred loses 20 dB or more.

# %%
@widgets.interact(k_factor=widgets.Slider(0, 20, value=0, label="K"), margin=widgets.Slider(1, 30, value=10, unit="dB", label="«Margine|Margin»"))
def fading(k_factor, margin):
    rng = np.random.default_rng(0)
    n = 20000
    field = np.sqrt(k_factor / (k_factor + 1)) + (rng.normal(size=n) + 1j * rng.normal(size=n)) / np.sqrt(2 * (k_factor + 1))
    level = 10 * np.log10(np.abs(field) ** 2)
    print(f"«più di|more than» {margin:g} dB «sotto la media|below the mean»: {np.mean(level < -margin):.2%}   (Rayleigh: {1 - np.exp(-10 ** (-margin / 10)):.2%})")
    with plot.figure(title="«Potenza rispetto alla media|Power compared with the mean»", xlabel="dB", ylabel="«Densità|Density»", xlim=(-35, 12)) as f:
        counts, edges = np.histogram(level, bins=np.arange(-40, 12.5, 0.5), density=True)
        f.bar((edges[1:] + edges[:-1]) / 2, counts, width=0.5)
        f.vline(-margin, label="«margine|margin»")

# %% [it]
# ## Gli echi arrivano tardi
#
# Un eco che percorre 30 metri in più arriva 100 ns dopo. Se un simbolo dura molto di più, l'eco cambia
# solo ampiezza e fase. Se dura quanto il ritardo, un simbolo cade sopra il successivo. In frequenza si
# vede come una serie di buchi, distanti $1/\tau$.
#
# Qui i ritardi sono molto più grandi di quelli di una stanza e i simboli molto più lenti: conta solo il
# loro rapporto.
# %% [en]
# ## Echoes arrive late
#
# An echo that travels 30 metres more arrives 100 ns later. If a symbol lasts much longer, the echo only
# changes amplitude and phase. If it lasts about as long as the delay, one symbol falls on the next. In
# frequency this is a series of holes, $1/\tau$ apart.
#
# Here delays are much larger than those of a room and symbols much slower: only their ratio matters.

# %%
@widgets.interact(
    delay=widgets.Slider(0, 1.5, value=0.4, unit="T", label="«Ritardo in simboli|Delay in symbols»"),
    echo=widgets.Slider(0, 0.9, value=0.6, label="«Ampiezza dell'eco|Amplitude of the echo»"),
)
def symbols(delay, echo):
    fs, rate = 40000, 1000
    s = signals.bpsk(signals.random_bits(400, seed=1), fs, rate)
    late = np.roll(s.samples, int(delay * fs / rate))
    r = s + echo * late
    eye, response = views = plot.tabs("«Occhio|Eye»", "«Canale|Channel»", title="«Un eco in ritardo|A late echo»")
    with views:
        pieces = np.pad(np.real(dsp.eye(r))[:80], ((0, 0), (0, 1)), constant_values=np.nan)   # «NaN stacca un pezzo dal successivo|NaN separates a piece from the next»
        eye.line(np.tile(np.arange(pieces.shape[1]) / (fs // rate), len(pieces)), pieces.ravel())
        eye.xlabel, eye.ylim = "«Simboli|Symbols»", (-2.1, 2.1)
        f = np.linspace(-3000, 3000, 1200)
        response.line(f, 20 * np.log10(np.abs(1 + echo * np.exp(-2j * np.pi * f * delay / rate))))
        response.xlabel, response.ylabel, response.ylim = "Hz", "dB", (-22, 8)

# %% [it]
# ## Difendersi
#
# * **Diversità**: due antenne distanti mezza lunghezza d'onda raramente stanno in un minimo insieme. Se la probabilità è $p$ per una, è circa $p^2$ per entrambe.
# * **Salto di frequenza**: un minimo a 2402 MHz può non esserlo a 2480. Il Bluetooth cambia canale di continuo anche per questo.
# * **Ripetere** nel tempo, se qualcosa si muove.
# %% [en]
# ## Ways out
#
# * **Diversity**: two antennas half a wavelength apart are rarely in a minimum together. If the probability is $p$ for one, it is about $p^2$ for both.
# * **Frequency hopping**: a minimum at 2402 MHz may not be one at 2480. It is one reason why Bluetooth keeps changing channel.
# * **Repeating** over time, if something moves.

# %%
rng = np.random.default_rng(5)
one, two = rng.exponential(size=(2, 200000))
for name, p in (("«una antenna|one antenna»", one), ("«la migliore di due|the better of two»", np.maximum(one, two))):
    print(f"{name:<22} {np.mean(p < 0.1):.2%} «dei casi oltre 10 dB sotto|of cases more than 10 dB below»")

# %% [it]
# ## Con un beacon vero, e i limiti
#
# `REAL = True` registra trenta secondi: stai fermo nei primi quindici, poi cammina. Il telefono arrotonda
# a un decibel, mescola tre canali e non riceve i pacchetti più deboli, quindi i minimi più profondi **non
# compaiono**: la distribuzione misurata sembra meno larga di quella vera.
# %% [en]
# ## With a real beacon, and the limits
#
# `REAL = True` records thirty seconds: stay still in the first fifteen, then walk. The phone rounds to one
# decibel, mixes three channels and does not receive the weakest packets, so the deepest minima **do not
# appear**: the measured distribution looks narrower than the true one.

# %%
REAL = False
SECONDS = 30

if REAL:
    from radiolab import ble
    r = ble.record_rssi(ble.select(), duration=SECONDS)
    still, moving = r.rssi[r.time < SECONDS / 2], r.rssi[r.time >= SECONDS / 2]
    print(f"«fermo|still» {np.std(still):.1f} dB, «in movimento|moving» {np.std(moving):.1f} dB")
    plot.line(r.time, r.rssi, title="«Fermo, poi in movimento|Still, then moving»", xlabel="«Tempo (s)|Time (s)»", ylabel="RSSI (dBm)")
    plot.boxes([still, moving], names=["«fermo|still»", "«in movimento|moving»"], ylabel="RSSI (dBm)")
else:
    print("«Metti REAL = True per misurare|Set REAL = True to measure»")
