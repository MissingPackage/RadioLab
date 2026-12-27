# %% [it]
# # BPSK, QPSK e costellazioni IQ
#
# Il Wi-Fi di casa trasporta centinaia di milioni di bit al secondo in un canale largo qualche decina
# di MHz. Accendere e spegnere una portante non basterebbe. Il trucco è usare la **fase**: la stessa
# onda, fatta partire in un altro punto del suo ciclo, è un simbolo diverso.
#
# Ogni simbolo è un punto su un piano, e un ricevitore non fa che chiedersi: quale punto è il più vicino?
# %% [en]
# # BPSK, QPSK and IQ constellations
#
# The Wi-Fi at home carries hundreds of millions of bits per second in a channel some tens of MHz wide.
# Turning a carrier on and off would not be enough. The trick is to use the **phase**: the same wave,
# started at another point of its cycle, is a different symbol.
#
# Each symbol is a point on a plane, and all a receiver does is ask: which point is the nearest?

# %%
import numpy as np
from radiolab import dsp, plot, signals, widgets

FS, RATE = 80000, 2000
bits = signals.random_bits(3000, seed=1)
IDEAL = {"BPSK": np.array([-1, 1]), "QPSK": np.array([1 + 1j, -1 + 1j, -1 - 1j, 1 - 1j]) / np.sqrt(2)}
MAKE = {"BPSK": signals.bpsk, "QPSK": signals.qpsk}

@widgets.interact(kind=["BPSK", "QPSK"], ebn0=widgets.Slider(-2, 16, value=8, unit="dB", label="Eb/N0"))
def constellation(kind, ebn0):
    s = MAKE[kind](bits, FS, RATE)
    # «Eb/N0 confronta l'energia di un bit con il rumore; awgn vuole il rapporto su tutta la banda|Eb/N0 compares the energy of a bit with the noise; awgn wants the ratio over the whole band»
    r = dsp.demodulate(signals.awgn(s, ebn0 - 10 * np.log10(FS / RATE), seed=2))
    print(f"{kind}: {r.errors} «errori su|errors out of» {len(bits)}, «teoria|theory» {dsp.ber_theory(kind, ebn0) * len(bits):.1f}")
    plot.constellation(r.symbols, reference=IDEAL[kind], title=f"{kind}, Eb/N0 {ebn0:g} dB")

# %% [it]
# ## Che cosa dicono le nuvole
#
# I due assi sono I e Q: quanto del segnale segue un coseno e quanto un seno. La **distanza dal
# centro** è l'ampiezza, l'**angolo** è la fase. Il rumore trasforma ogni punto in una nuvola tonda; un
# errore nasce quando un punto scavalca il confine verso quello vicino.
#
# La BPSK porta un bit per simbolo e la QPSK due, nella stessa banda. Con lo stesso rapporto $E_b/N_0$
# sbagliano **allo stesso modo**: la QPSK è fatta di due BPSK indipendenti, una su I e una su Q.
#
# $$P_b = Q\!\left(\sqrt{2 E_b/N_0}\right)$$
#
# Contiamo gli errori e confrontiamoli con la formula. Le barre sono intervalli al 95 %.
# %% [en]
# ## What the clouds say
#
# The two axes are I and Q: how much of the signal follows a cosine and how much a sine. The **distance
# from the centre** is the amplitude, the **angle** is the phase. Noise turns each point into a round
# cloud; an error happens when a point crosses the border towards its neighbour.
#
# BPSK carries one bit per symbol and QPSK two, in the same band. At the same $E_b/N_0$ they fail **in
# the same way**: QPSK is made of two independent BPSK, one on I and one on Q.
#
# $$P_b = Q\!\left(\sqrt{2 E_b/N_0}\right)$$
#
# Let us count the errors and compare them with the formula. The bars are 95 % intervals.

# %%
points = [dsp.ber_simulate("QPSK", ebn0, bits=200000, seed=3) for ebn0 in range(-2, 9)]
plot.ber(points, title="«Errori contati e teoria (QPSK)|Counted errors and theory (QPSK)»")

# %% [it]
# ## Quando la fase scivola
#
# Trasmettitore e ricevitore hanno due orologi diversi. Anche una differenza minuscola fa **ruotare**
# tutta la costellazione, sempre di più. Muovi l'errore di frequenza: le nuvole diventano archi, poi un
# anello. L'informazione c'è ancora, ma nessuno sa più da dove si contano gli angoli.
# %% [en]
# ## When the phase slips
#
# Transmitter and receiver have two different clocks. Even a tiny difference makes the whole
# constellation **turn**, more and more. Move the frequency error: the clouds become arcs, then a ring.
# The information is still there, but nobody knows any more where angles are counted from.

# %%
@widgets.interact(
    offset=widgets.Slider(0, 5, value=0.1, unit="Hz", label="«Errore di frequenza|Frequency error»"),
    differential=widgets.Checkbox(False, label="«Confronta ogni simbolo con il precedente|Compare each symbol with the previous one»"),
)
def slipping(offset, differential):
    s = signals.qpsk(bits, FS, RATE)
    turned = s * np.exp(2j * np.pi * offset * s.time)
    symbols = dsp.demodulate(signals.awgn(turned, 0, seed=4)).symbols
    if differential:
        symbols = symbols[1:] * np.conj(symbols[:-1])
    print(f"«in|in» {s.duration:.2f} s «la fase ruota di|the phase turns by» {360 * offset * s.duration:.0f}°")
    plot.constellation(symbols, title="«Simboli ricevuti|Received symbols»")

# %% [it]
# Confrontando ogni simbolo con il precedente la rotazione quasi scompare, perché in un simbolo l'errore
# accumulato è minimo. Il prezzo è un po' di rumore in più: entrambi i simboli sono sporchi. È l'idea
# della **PSK differenziale**, usata dal Bluetooth classico ad alta velocità. Gli altri ricevitori
# inseguono la fase con un anello di controllo o trasmettono simboli noti.
#
# ## Limiti
#
# Qui gli istanti di decisione sono perfetti e il canale non ha echi (vedi il notebook 10). Il Flipper non
# può mostrarti una costellazione: il suo chip Sub-GHz consegna bit o durate, non campioni I e Q. Serve
# un ricevitore SDR. Tutto ciò che vedi qui è simulato.
# %% [en]
# Comparing each symbol with the previous one makes the rotation almost disappear, because within one
# symbol the accumulated error is tiny. The price is some more noise: both symbols are dirty. This is the
# idea of **differential PSK**, used by classic Bluetooth at high speed. Other receivers chase the phase
# with a control loop or transmit known symbols.
#
# ## Limits
#
# Here the decision instants are perfect and the channel has no echoes (see notebook 10). The Flipper
# cannot show you a constellation: its Sub-GHz chip delivers bits or durations, not I and Q samples. It
# takes an SDR receiver. Everything you see here is simulated.
