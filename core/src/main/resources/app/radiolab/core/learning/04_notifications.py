# %% [it]
# # Ricevere notifiche BLE in tempo reale
#
# Una fascia cardiaca manda un valore a ogni battito, e il telefono lo mostra subito. Non è il telefono
# a chiedere di continuo «ci sono novità?»: è la fascia a parlare quando ha qualcosa da dire. Queste
# sono le **notifiche**.
#
# La differenza conta per la batteria e per il ritardo. Vediamola con dei numeri, poi con un dispositivo.
# %% [en]
# # Receiving BLE notifications in real time
#
# A heart rate strap sends a value at every beat, and the phone shows it at once. The phone does not
# keep asking "any news?": the strap speaks when it has something to say. These are **notifications**.
#
# The difference matters for the battery and for the delay. Let us see it with numbers, then with a device.

# %% [it]
# ## Chiedere o aspettare
#
# Un valore cambia a istanti casuali, in media una volta ogni $T$ secondi. Se lo leggi ogni $P$
# secondi, una novità aspetta in media $P/2$ prima di essere vista, e molte letture trovano il valore
# di prima. Se due novità cadono nello stesso periodo, la prima va persa.
#
# La probabilità di perderne almeno una in un periodo, se le novità sono indipendenti, è quella di
# Poisson con $\lambda = P/T$: $1 - e^{-\lambda}(1 + \lambda)$.
#
# Con le notifiche, invece, ogni novità parte al primo evento di connessione utile.
# %% [en]
# ## Asking or waiting
#
# A value changes at random instants, once every $T$ seconds on average. If you read it every $P$
# seconds, a change waits $P/2$ on average before being seen, and many readings find the old value.
# If two changes fall in the same period, the first is lost.
#
# The probability of losing at least one in a period, if changes are independent, is the Poisson one
# with $\lambda = P/T$: $1 - e^{-\lambda}(1 + \lambda)$.
#
# With notifications, instead, each change leaves at the first useful connection event.

# %%
import numpy as np
from radiolab import plot, widgets

@widgets.interact(
    mean_time=widgets.Slider(0.2, 10, value=2, unit="s", label="«Una novità ogni|A change every»"),
    period=widgets.Slider(0.1, 10, value=1, unit="s", label="«Lettura ogni|A reading every»"),
    interval=widgets.Slider(10, 200, value=50, unit="ms", label="«Intervallo di connessione|Connection interval»"),
)
def compare(mean_time, period, interval):
    rng = np.random.default_rng(4)
    changes = np.cumsum(rng.exponential(mean_time, 4000))
    seen = np.ceil(changes / period)
    lost = np.mean(np.diff(seen) == 0)
    polling = seen * period - changes
    notified = np.ceil(changes / (interval / 1000)) * interval / 1000 - changes
    empty = 1 - len(np.unique(seen)) / seen[-1]
    print(f"«letture|readings»: «ritardo medio|mean delay» {polling.mean():.2f} s, {empty:.0%} «inutili|useless», {lost:.0%} «novità perse|changes lost»")
    print(f"«notifiche|notifications»: «ritardo medio|mean delay» {notified.mean() * 1000:.0f} ms")
    with plot.figure(title="«Quanto si aspetta una novità|How long a change waits»", xlabel="«Ritardo (s)|Delay (s)»", ylabel="«Quota|Share»", logx=True) as f:
        for name, t in (("«letture|readings»", polling), ("«notifiche|notifications»", notified)):
            t = np.sort(np.maximum(t, 1e-4))
            f.step(t[::20], (np.arange(len(t)) / len(t))[::20], label=name)

# %% [it]
# ## Un flusso, mentre arriva
#
# In Python le notifiche sono un flusso: un ciclo `for` che va avanti da solo quando arriva qualcosa.
# Qui la sorgente è **simulata**, un sensore che manda un valore di 16 bit in centesimi di grado, con il
# byte meno significativo per primo. Il grafico si aggiorna durante il ciclo; ■ lo ferma.
# %% [en]
# ## A stream, while it arrives
#
# In Python notifications are a stream: a `for` loop that moves on by itself when something arrives.
# Here the source is **simulated**, a sensor that sends a 16-bit value in hundredths of a degree, least
# significant byte first. The plot is updated during the loop; ■ stops it.

# %%
import time

def simulated_sensor(duration, every=0.1):
    rng = np.random.default_rng(0)
    start, temperature = time.time(), 21.0
    while time.time() - start < duration:
        time.sleep(every)
        temperature += rng.normal(0, 0.05)
        yield time.time(), round(temperature * 100).to_bytes(2, "little", signed=True)

SECONDS = 5
received = []
with plot.live("«Temperatura simulata|Simulated temperature»", "«Tempo (s)|Time (s)»", "°C", window=10) as view:
    for at, data in simulated_sensor(SECONDS):
        received.append((at, int.from_bytes(data, "little", signed=True) / 100))
        view.add(at - received[0][0], received[-1][1])
print(len(received), "«valori, l'ultimo era|values, the last was»", data.hex(" "), "=", received[-1][1], "°C")

# %% [it]
# ## Con un dispositivo vero
#
# Metti `REAL = True` e scegli un tuo dispositivo. La cella si iscrive alla prima caratteristica che
# notifica, oppure a quella che scrivi in `WANTED`: `2A19` è la batteria, `2A37` il battito cardiaco.
# Collegando o staccando il caricatore del Flipper si vede arrivare la sua batteria.
# %% [en]
# ## With a real device
#
# Set `REAL = True` and choose a device of yours. The cell subscribes to the first characteristic that
# notifies, or to the one you write in `WANTED`: `2A19` is the battery, `2A37` the heart rate. Plug or
# unplug the charger of the Flipper to see its battery arrive.

# %%
REAL = False
WANTED = "2A19"
LISTEN = 30   # «secondi|seconds»

if REAL:
    from radiolab import ble
    with ble.connect(ble.select()) as device:
        c = device.find(WANTED) if WANTED else next(c for c in device.characteristics if c.notify)
        print("«iscritto a|subscribed to»", c)
        arrived = []
        for n in device.notifications(c, duration=LISTEN):
            arrived.append(n.time)
            print(f"{n.time - arrived[0]:6.2f} s  {n.data.hex(' ')}")
        print(len(arrived), "«notifiche|notifications»")
else:
    print("«Metti REAL = True per ascoltare un dispositivo|Set REAL = True to listen to a device»")

# %% [it]
# ## Come leggerlo, e i limiti
#
# Zero notifiche non è un errore: il dispositivo parla solo quando il valore cambia. L'ora di arrivo è
# quella in cui il **telefono** ha consegnato il dato, dopo l'attesa della connessione e quella di
# Android, non l'istante della misura. Se quell'istante ti serve, il dispositivo deve scriverlo dentro i dati.
#
# Una notifica non viene confermata dal programma che la riceve; un'*indicazione* sì, ed è più lenta.
# `device.notifications` accetta entrambe.
# %% [en]
# ## Reading it, and the limits
#
# No notifications is not an error: the device speaks only when the value changes. The time of arrival
# is when the **phone** delivered the data, after the wait of the connection and that of Android, not
# the instant of the measurement. If you need that instant, the device must write it in the data.
#
# A notification is not confirmed by the program that receives it; an *indication* is, and it is
# slower. `device.notifications` accepts both.
