# %% [it]
# # RSSI e distanza
#
# Molte app promettono di trovare le chiavi «a 2,3 metri» dalla potenza ricevuta. Prova con un beacon: a
# un metro leggi −60 dBm, ti giri con il telefono dietro la schiena e leggi −72. Per l'app sei a quattro
# metri. Quanto si può credere davvero a una distanza stimata così?
# %% [en]
# # RSSI and distance
#
# Many apps promise to find your keys "2.3 metres away" from the received power. Try with a beacon: at one
# metre you read −60 dBm, you turn with the phone behind your back and read −72. For the app you are at
# four metres. How far can a distance estimated this way be trusted?

# %%
import numpy as np
from radiolab import plot, stats, widgets

@widgets.interact(
    exponent=widgets.Slider(1.5, 4, value=2, label="«Esponente n|Exponent n»"),
    sigma=widgets.Slider(0, 10, value=5, unit="dB", label="«Fluttuazioni σ|Fluctuations σ»"),
)
def fall(exponent, sigma):
    d = np.repeat([0.5, 1, 2, 3, 5, 8, 12], 40)
    y = stats.simulate_path_loss(d, p0=-60, exponent=exponent, sigma=sigma, seed=1)
    line = np.linspace(0.4, 13, 200)
    with plot.figure(title="«Potenza e distanza (simulata)|Power and distance (simulated)»", xlabel="«Distanza (m)|Distance (m)»", ylabel="RSSI (dBm)", ylim=(-125, -30)) as f:
        f.scatter(d, y)
        f.line(line, -60 - 10 * exponent * np.log10(line), label="«media|mean»")

# %% [it]
# ## Il modello
#
# Una potenza che si allarga su una sfera cala con il quadrato della distanza. In decibel è una retta nel
# **logaritmo** della distanza:
#
# $$RSSI(d) = P_0 - 10\, n \log_{10} d + \varepsilon, \qquad \varepsilon \sim N(0, \sigma^2)$$
#
# $P_0$ è il valore a un metro, $n$ vale 2 nello spazio libero, spesso fra 1,6 e 4 in casa. Tocca
# «lin/log» sotto al grafico per vedere la curva diventare una retta. Con $n=2$ raddoppiare la distanza
# costa sempre 6 dB, da 1 a 2 metri come da 10 a 20.
#
# ## Stimare i parametri, poi la distanza
# %% [en]
# ## The model
#
# Power spreading over a sphere falls with the square of the distance. In decibels it is a line in the
# **logarithm** of the distance:
#
# $$RSSI(d) = P_0 - 10\, n \log_{10} d + \varepsilon, \qquad \varepsilon \sim N(0, \sigma^2)$$
#
# $P_0$ is the value at one metre, $n$ is 2 in free space, often between 1.6 and 4 at home. Tap "lin/log"
# under the plot to see the curve become a line. With $n=2$ doubling the distance always costs 6 dB, from
# 1 to 2 metres as from 10 to 20.
#
# ## Estimating the parameters, then the distance

# %%
distance = np.repeat([0.5, 1, 2, 4, 8], 30)
rssi = stats.simulate_path_loss(distance, p0=-60, exponent=2.4, sigma=5, seed=7)
model = stats.fit_path_loss(distance, rssi)
print(model.summary())
plot.regression(model, title="«Retta, fascia della media e fascia delle letture|Line, band of the mean and band of the readings»", ylabel="RSSI (dBm)")

# %% [it]
# La fascia stretta dice dove sta la **retta**: con molti dati diventa sottile. Quella larga dice dove
# cade una **singola lettura**, e non si stringe mai. Chi stima la distanza usa la seconda.
#
# Invertendo la formula, un errore in dB diventa un errore **moltiplicativo** in metri:
#
# $$\hat d = d \cdot 10^{\varepsilon / (10 n)}$$
#
# Con $\sigma = 5$ dB e $n = 2$, il 95 % delle stime sta fra 0,32 e 3,1 volte la distanza vera.
# %% [en]
# The narrow band tells where the **line** is: with much data it becomes thin. The wide one tells where a
# **single reading** falls, and never shrinks. Whoever estimates distance uses the second.
#
# Inverting the formula, an error in dB becomes a **multiplicative** error in metres:
#
# $$\hat d = d \cdot 10^{\varepsilon / (10 n)}$$
#
# With $\sigma = 5$ dB and $n = 2$, 95 % of the estimates lie between 0.32 and 3.1 times the true distance.

# %%
@widgets.interact(
    true=widgets.Slider(0.5, 15, value=3, unit="m", label="«Distanza vera|True distance»"),
    sigma=widgets.Slider(1, 10, value=5, unit="dB", label="σ"),
    readings=widgets.Slider(1, 100, value=1, label="«Letture mediate|Readings averaged»"),
    shared=widgets.Slider(0, 1, value=0, label="«Parte comune alle letture|Part common to the readings»"),
)
def estimate(true, sigma, readings, shared):
    rng = np.random.default_rng(3)
    trials = 8000
    error = sigma * (np.sqrt(shared) * rng.normal(size=trials) + np.sqrt((1 - shared) / readings) * rng.normal(size=trials))
    guess = true * 10 ** (error / 20)
    low, high = np.quantile(guess, [0.025, 0.975])
    print(f"95 %: «da|from» {low:.1f} «a|to» {high:.1f} m")
    plot.histogram(guess, bins=np.linspace(0, 4 * true, 80), title="«Distanza stimata|Estimated distance»", xlabel="m", xlim=(0, 4 * true))

# %% [it]
# Con la parte comune a 0, mediare aiuta moltissimo. Alzala: è la situazione vera, in cui un mobile o il
# tuo corpo tolgono gli stessi decibel a **tutte** le letture. Cento letture allora valgono poco più di
# una. Servono punti diversi, non più secondi.
#
# ## Con un dispositivo vero
#
# Misura con un metro, scrivi le distanze e muovi il telefono quando il programma lo chiede.
# %% [en]
# With the common part at 0, averaging helps a lot. Raise it: this is the real situation, where a piece of
# furniture or your body takes the same decibels from **all** the readings. A hundred readings are then
# worth little more than one. It takes different points, not more seconds.
#
# ## With a real device
#
# Measure with a tape, write the distances and move the phone when the program asks.

# %%
REAL = False
DISTANCES = [0.5, 1, 2, 4]   # «metri|metres»
SECONDS = 10

if REAL:
    from radiolab import ble
    beacon = ble.select()
    d, y = [], []
    for metres in DISTANCES:
        input(f"«Metti il telefono a|Put the phone at» {metres} m «e premi invio|and press enter» ")
        r = ble.record_rssi(beacon, duration=SECONDS)
        print(r, f"«mediana|median» {np.median(r.rssi):.0f} dBm")
        d += [metres] * len(r)
        y += list(r.rssi)
    model = stats.fit_path_loss(d, y)
    print(model.summary())
    plot.regression(model, title="«La tua stanza|Your room»", ylabel="RSSI (dBm)")
else:
    print("«Metti REAL = True per misurare|Set REAL = True to measure»")

# %% [it]
# ## Limiti
#
# L'intervallo stampato per $n$ suppone letture indipendenti, e con più letture nello stesso punto è
# **troppo stretto**. Un $n$ minore di 2 non è un errore: un corridoio guida l'onda. Orientamento e corpo
# valgono facilmente 10 dB. L'RSSI risponde bene a «mi sto avvicinando?», male a «quanti metri?».
# %% [en]
# ## Limits
#
# The interval printed for $n$ assumes independent readings, and with several readings at the same point it
# is **too narrow**. An $n$ below 2 is not a mistake: a corridor guides the wave. Orientation and body are
# easily worth 10 dB. RSSI is good at "am I getting closer?", bad at "how many metres?".
