# %% [it]
# # Modulazioni OOK, ASK e FSK
#
# Metti una mano fra telecomando e ricevitore: il segnale si indebolisce. Se l'informazione sta
# nell'**ampiezza**, un segnale debole somiglia a uno zero. Se sta nella **frequenza**, resta leggibile
# finché emerge dal rumore. È un motivo per cui i telecomandi più economici usano l'OOK e molti sensori
# la FSK. Il Bluetooth LE usa una sua variante, la GFSK.
# %% [en]
# # OOK, ASK and FSK modulations
#
# Put a hand between a remote control and its receiver: the signal gets weaker. If information is in the
# **amplitude**, a weak signal looks like a zero. If it is in the **frequency**, it stays readable as long
# as it emerges from the noise. It is one reason why the cheapest remote controls use OOK and many
# sensors use FSK. Bluetooth LE uses a variant of it, GFSK.

# %%
import numpy as np
from radiolab import dsp, plot, signals, widgets

FS, RATE = 40000, 1000   # «campioni al secondo, bit al secondo|samples per second, bits per second»
bits = signals.to_bits("1011 0010")
sent = {
    "OOK": signals.ook(bits, FS, RATE),
    "ASK": signals.ask(bits, FS, RATE, low=0.35),
    "FSK": signals.fsk(bits, FS, RATE, deviation=2000),
}
with plot.panels(3, 1, title="«Gli stessi bit, tre onde|The same bits, three waves»", shared=True) as p:
    for figure, (name, s) in zip(p, sent.items()):
        figure.line(s.time * 1000, s.real)
        figure.title, figure.ylim, figure.xlabel = name, (-1.2, 1.2), "ms"

# %% [it]
# In formule, con $b_k$ il bit in corso:
#
# $$\text{OOK/ASK:}\; z(t) = a(b_k) \qquad \text{FSK:}\; z(t) = e^{\pm j 2\pi \Delta f\, t}$$
#
# L'OOK è un'ASK in cui l'ampiezza dello zero è 0. Della FSK si disegna qui la parte I: ciò che cambia da
# un bit all'altro è il **verso** in cui ruota la fase, e si vede bene nella mappa tempo-frequenza.
# %% [en]
# In formulas, with $b_k$ the current bit:
#
# $$\text{OOK/ASK:}\; z(t) = a(b_k) \qquad \text{FSK:}\; z(t) = e^{\pm j 2\pi \Delta f\, t}$$
#
# OOK is an ASK in which the amplitude of the zero is 0. For FSK the I part is drawn here: what changes
# from one bit to the next is the **direction** in which the phase turns, clearly seen in the
# time-frequency map.

# %%
@widgets.interact(
    kind=widgets.Dropdown(["OOK", "ASK", "FSK"], value="FSK", label="«Modulazione|Modulation»"),
    deviation=widgets.Slider(250, 6000, value=2000, step=250, unit="Hz", label="«Deviazione (FSK)|Deviation (FSK)»"),
    low=widgets.Slider(0, 0.9, value=0.35, label="«Ampiezza dello zero (ASK)|Amplitude of the zero (ASK)»"),
)
def look(kind, deviation, low):
    many = signals.random_bits(64, seed=3)
    s = {"OOK": lambda: signals.ook(many, FS, RATE), "ASK": lambda: signals.ask(many, FS, RATE, low=low), "FSK": lambda: signals.fsk(many, FS, RATE, deviation=deviation)}[kind]()
    plot.domains(s, nfft=64, title=kind)

# %% [it]
# Che cosa aspettarsi:
#
# * **OOK e ASK** hanno una riga alta al centro, la portante, e l'informazione ai lati.
# * **FSK** ha due gobbe a $\pm\Delta f$. Con deviazioni piccole si fondono; con deviazioni grandi si
#   separano e la banda occupata cresce, circa $2(\Delta f + R)$ secondo la regola di Carson.
#
# ## Quando il segnale si indebolisce
#
# Ora muovi l'attenuazione. La soglia dell'OOK è quella giusta per il segnale **pieno**, come in un
# ricevitore che non si adatta. La FSK confronta l'energia delle due frequenze: l'ampiezza non conta.
# %% [en]
# What to expect:
#
# * **OOK and ASK** have a tall line in the centre, the carrier, and information at its sides.
# * **FSK** has two humps at $\pm\Delta f$. With small deviations they merge; with large ones they
#   separate and the occupied band grows, about $2(\Delta f + R)$ by Carson's rule.
#
# ## When the signal gets weaker
#
# Now move the attenuation. The threshold of OOK is the right one for the **full** signal, as in a
# receiver that does not adapt. FSK compares the energy of the two frequencies: amplitude does not matter.

# %%
@widgets.interact(
    loss=widgets.Slider(0, 20, value=0, unit="dB", label="«Attenuazione|Attenuation»"),
    noise=widgets.Slider(0.05, 1.5, value=0.3, label="«Rumore|Noise»"),
)
def fade(loss, noise):
    rng = np.random.default_rng(2)
    many = signals.random_bits(2000, seed=5)
    n, gain = FS // RATE, 10 ** (-loss / 20)
    def received(s):
        z = gain * s.samples + noise * (rng.normal(size=len(s)) + 1j * rng.normal(size=len(s))) / np.sqrt(2)
        return z.reshape(-1, n)
    ook = np.abs(received(signals.ook(many, FS, RATE)).mean(axis=1))
    fsk = received(signals.fsk(many, FS, RATE, deviation=2000))
    t = np.arange(n) / FS
    up, down = (np.abs((fsk * np.exp(-2j * np.pi * f * t)).mean(axis=1)) for f in (2000, -2000))
    names = ["OOK, «soglia fissa|fixed threshold»", "OOK, «soglia adattata|adapted threshold»", "FSK"]
    wrong = [np.mean((ook > 0.5) != many), np.mean((ook > gain / 2) != many), np.mean((up > down) != many)]
    for name, e in zip(names, wrong):
        print(f"{name:<24} {e:7.2%} «errori|errors»")
    plot.bar(names, 100 * np.array(wrong), title="«Bit sbagliati|Wrong bits»", ylabel="%", ylim=(0, 55))

# %% [it]
# Oltre 6 dB di attenuazione l'«uno» scende sotto metà e l'OOK con soglia fissa legge quasi solo zeri, anche con poco
# rumore. Con la soglia adattata torna a funzionare: per questo i ricevitori OOK hanno un controllo
# automatico del guadagno, che però ha bisogno di tempo e, nei silenzi, amplifica il rumore.
#
# ## Limiti
#
# Nella FSK di questo esempio le due frequenze sono note con esattezza. Quarzi economici sbagliano di
# decine di kHz a 433 MHz: se l'errore è paragonabile alla deviazione, la FSK si legge male e l'OOK no.
# Nessuna modulazione vince sempre.
#
# **Con il Flipper**: in *Sub-GHz* i preset si chiamano AM270, AM650, FM238, FM476. AM indica OOK, FM
# la FSK; il numero dice la larghezza del filtro o la deviazione. Prova ad ascoltare un tuo telecomando
# con il preset sbagliato: le barre diventano rumore.
# %% [en]
# Beyond 6 dB of attenuation the "one" falls below one half and OOK with a fixed threshold reads almost only zeros, even
# with little noise. With the adapted threshold it works again: this is why OOK receivers have an
# automatic gain control, which however needs time and, in silences, amplifies the noise.
#
# ## Limits
#
# In the FSK of this example the two frequencies are known exactly. Cheap crystals are wrong by tens of
# kHz at 433 MHz: if the error is comparable with the deviation, FSK is read badly and OOK is not. No
# modulation always wins.
#
# **With the Flipper**: in *Sub-GHz* the presets are called AM270, AM650, FM238, FM476. AM means OOK, FM
# means FSK; the number tells the width of the filter or the deviation. Try listening to a remote control
# of yours with the wrong preset: the bars turn into noise.
