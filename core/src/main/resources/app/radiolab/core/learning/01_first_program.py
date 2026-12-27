# %% [it]
# # Il mio primo programma Python in RadioLab
#
# Apri lo scanner BLE e guarda un dispositivo fermo sul tavolo: la sua potenza ricevuta non sta mai
# ferma. Un pacchetto arriva a −58 dBm, il successivo a −63. Niente si è mosso, eppure il numero
# balla di qualche decibel. In questo notebook quei numeri diventano un programma.
#
# Tocca ▶ accanto a una cella per eseguirla. Puoi cambiare tutto: l'originale si ricrea quando vuoi.
# %% [en]
# # My first Python program in RadioLab
#
# Open the BLE scanner and look at a device lying still on the table: its received power never
# stays put. One packet arrives at −58 dBm, the next at −63. Nothing moved, yet the number jumps by
# a few decibels. In this notebook those numbers become a program.
#
# Tap ▶ next to a cell to run it. You can change everything: the original can be created again at any time.

# %%
rssi = [-58, -63, -60, -59, -66, -61, -58, -64, -60, -62]   # «dBm, inventati ma verosimili|dBm, made up but plausible»

print(len(rssi), "«pacchetti|packets»")
print("«media|mean»", sum(rssi) / len(rssi), "dBm")
print("«dal più debole al più forte|from the weakest to the strongest»:", min(rssi), max(rssi))

# %% [it]
# `rssi` è una lista e resta in memoria per le celle che seguono. Cambia un numero, esegui di nuovo
# e la media cambia. Se scrivi qualcosa di sbagliato non si rompe nulla: l'errore compare sotto la
# cella con la riga da correggere.
#
# ## Dal numero al disegno
#
# `plot` disegna grafici che si ingrandiscono con due dita. Toccando un punto si legge il suo valore.
# %% [en]
# `rssi` is a list and stays in memory for the cells that follow. Change a number, run again and the
# mean changes. Nothing breaks if you write something wrong: the error appears under the cell, with
# the line to correct.
#
# ## From numbers to a drawing
#
# `plot` draws plots that you can zoom with two fingers. Tap a point to read its value.

# %%
from radiolab import plot

with plot.figure(title="«Dieci pacchetti|Ten packets»", xlabel="«Pacchetto|Packet»", ylabel="RSSI (dBm)") as f:
    f.line(rssi)
    f.scatter(rssi)
    f.hline(sum(rssi) / len(rssi), label="«media|mean»")

# %% [it]
# ## Mille pacchetti al posto di dieci
#
# Per capire se un comportamento è tipico servono molti valori. NumPy li genera e li tratta tutti
# insieme, senza cicli. Il modello più semplice dice che ogni lettura è un valore medio più un
# disturbo gaussiano:
#
# $$x_k = \mu + \sigma \, z_k, \qquad z_k \sim N(0, 1)$$
#
# Muovi i cursori. $\mu$ sposta la campana, $\sigma$ la allarga, il numero di pacchetti la rende più
# regolare senza cambiarne la larghezza.
# %% [en]
# ## A thousand packets instead of ten
#
# Many values are needed to tell whether a behaviour is typical. NumPy generates them and handles
# them all together, without loops. The simplest model says that each reading is a mean value plus a
# Gaussian disturbance:
#
# $$x_k = \mu + \sigma \, z_k, \qquad z_k \sim N(0, 1)$$
#
# Move the sliders. $\mu$ shifts the bell, $\sigma$ widens it, the number of packets makes it
# smoother without changing its width.

# %%
import numpy as np
from radiolab import widgets

@widgets.interact(
    mu=widgets.Slider(-90, -30, value=-61, unit="dBm", label="«Media μ|Mean μ»"),
    sigma=widgets.Slider(0.5, 8, value=2.5, unit="dB", label="«Dispersione σ|Spread σ»"),
    count=widgets.Slider(10, 5000, value=1000, label="«Pacchetti|Packets»"),
)
def packets(mu, sigma, count):
    rng = np.random.default_rng(1)          # «stesso seme, stessi numeri|same seed, same numbers»
    x = np.round(mu + sigma * rng.normal(size=count))   # «il telefono dà decibel interi|the phone gives whole decibels»
    print(f"«media|mean» {x.mean():.2f} dBm, «deviazione standard|standard deviation» {x.std():.2f} dB, «errore della media|error of the mean» {x.std() / np.sqrt(count):.2f} dB")
    plot.histogram(x, bins=np.arange(-110.5, -10), title="«Quanto spesso arriva ogni valore|How often each value arrives»", xlabel="RSSI (dBm)", xlim=(-100, -20))

# %% [it]
# ## Che cosa si vede, e che cosa manca
#
# L'errore della media diventa piccolo con molti pacchetti, circa $\sigma/\sqrt{n}$, mentre la
# larghezza dell'istogramma resta $\sigma$: la precisione della media e la dispersione delle letture
# sono due cose diverse.
#
# Il modello ha un limite importante: qui ogni lettura è **indipendente** dalla precedente. Quelle
# vere si somigliano se arrivano vicine nel tempo, perché la stanza cambia lentamente, e la media è
# meno precisa di quanto dica la formula. Se ne parla nel notebook 16.
#
# ## Con un dispositivo vero
#
# Metti `REAL = True` ed esegui la cella: l'app ti fa scegliere un dispositivo vicino e lo ascolta
# per dieci secondi. Il telefono riceve soltanto, non trasmette nulla.
# %% [en]
# ## What you see, and what is missing
#
# The error of the mean gets small with many packets, about $\sigma/\sqrt{n}$, while the width of the
# histogram stays $\sigma$: how precise the mean is and how scattered the readings are, are two
# different things.
#
# The model has an important limit: here every reading is **independent** of the previous one. Real
# ones resemble each other when they arrive close in time, because the room changes slowly, and the
# mean is less precise than the formula says. Notebook 16 is about this.
#
# ## With a real device
#
# Set `REAL = True` and run the cell: the app lets you choose a nearby device and listens to it for
# ten seconds. The phone only receives, it transmits nothing.

# %%
REAL = False
SECONDS = 10

if REAL:
    from radiolab import ble
    recording = ble.record_rssi(ble.select(), duration=SECONDS)
    print(recording)
    plot.line(recording.time, recording.rssi, title="«Misurato adesso|Measured now»", xlabel="«Tempo (s)|Time (s)»", ylabel="RSSI (dBm)")
    plot.histogram(recording.rssi, title="«Quanto spesso arriva ogni valore|How often each value arrives»", xlabel="RSSI (dBm)")
else:
    print("«Metti REAL = True per misurare|Set REAL = True to measure»")
