# %% [it]
# # Analisi statistica dei segnali
#
# Registri un beacon per un minuto e ricevi 400 letture. La formula imparata a scuola dice che la media è
# nota entro 0,2 dB. Rifai la misura dopo cinque minuti e trovi una media diversa di 2 dB. La formula non è
# sbagliata: suppone che le 400 letture siano indipendenti, e non lo sono.
# %% [en]
# # Statistical analysis of signals
#
# You record a beacon for a minute and get 400 readings. The formula learned at school says that the mean is
# known within 0.2 dB. You repeat the measurement five minutes later and the mean differs by 2 dB. The formula
# is not wrong: it assumes that the 400 readings are independent, and they are not.

# %%
import numpy as np
from radiolab import plot, stats, widgets

def readings(n=400, mean=-62, sigma=3, memory=0.9, seed=None):
    """«RSSI simulato: ogni valore ricorda in parte il precedente|Simulated RSSI: each value partly remembers the previous one»"""
    rng = np.random.default_rng(seed)
    x = np.empty(n)
    x[0] = rng.normal()
    for k in range(1, n):
        x[k] = memory * x[k - 1] + np.sqrt(1 - memory ** 2) * rng.normal()
    return mean + sigma * x

@widgets.interact(memory=widgets.Slider(0, 0.99, value=0.9, label="«Memoria|Memory»"), seed=widgets.Slider(0, 50, value=1, label="«Prova n.|Trial no.»"))
def look(memory, seed):
    x = readings(memory=memory, seed=seed)
    print(stats.describe(x))
    a, b = views = plot.tabs("«Nel tempo|Over time»", "«Istogramma|Histogram»", title="«Le letture simulate|The simulated readings»")
    with views:
        a.line(x)
        a.hline(x.mean(), label="«media|mean»")
        counts, edges = np.histogram(x, 25)
        b.bar((edges[1:] + edges[:-1]) / 2, counts, width=edges[1] - edges[0])
        a.ylabel = b.xlabel = "RSSI (dBm)"

# %% [it]
# L'istogramma è quasi lo stesso con o senza memoria: butta via l'**ordine**, che è proprio dove sta il
# problema. Guarda invece «effettive» nel riassunto.
#
# ## Quanto vale davvero un campione
#
# L'autocorrelazione $\rho_k$ dice quanto si somigliano due letture distanti $k$ posti. Con essa si ricava
# quante letture indipendenti darebbero la stessa informazione sulla media:
#
# $$n_{eff} = \frac{n}{1 + 2\sum_k \rho_k}$$
#
# Se ogni valore ricorda il precedente con coefficiente $a$, vale $n_{eff} \approx n\,\frac{1-a}{1+a}$: con
# $a = 0{,}9$, 400 letture ne valgono 21.
# %% [en]
# The histogram is nearly the same with or without memory: it throws away the **order**, which is just where
# the problem is. Look at "effective" in the summary instead.
#
# ## What a sample is really worth
#
# The autocorrelation $\rho_k$ tells how much two readings $k$ places apart resemble each other. From it one
# gets how many independent readings would carry the same information about the mean:
#
# $$n_{eff} = \frac{n}{1 + 2\sum_k \rho_k}$$
#
# If each value remembers the previous one with coefficient $a$, then $n_{eff} \approx n\,\frac{1-a}{1+a}$: with
# $a = 0.9$, 400 readings are worth 21.

# %%
x = readings(seed=1)
plot.autocorrelation(x, max_lag=60, title="«Quanto durano i ricordi|How long memories last»")
print(f"{'«ingenuo|naive»':<16}", stats.mean_interval(x))
print(f"{'«con la memoria|with the memory»':<16}", stats.mean_interval(x, autocorrelated=True))

# %% [it]
# ## La prova del nove
#
# Un intervallo al 95 % deve contenere il valore vero 95 volte su 100. Qui il valore vero lo conosciamo,
# −62 dBm: ripetiamo l'esperimento 400 volte e contiamo.
# %% [en]
# ## The proof
#
# A 95 % interval must contain the true value 95 times out of 100. Here we know the true value, −62 dBm: let
# us repeat the experiment 400 times and count.

# %%
for memory in (0, 0.5, 0.9):
    good = {False: 0, True: 0}
    for seed in range(400):
        x = readings(200, memory=memory, seed=seed)
        for aware in good:
            good[aware] += -62 in stats.mean_interval(x, autocorrelated=aware)
    print(f"«memoria|memory» {memory}: «ingenuo|naive» {good[False] / 4:.0f} %, «con la memoria|with the memory» {good[True] / 4:.0f} %")

# %% [it]
# L'intervallo ingenuo, con memoria 0,9, sbaglia più spesso di quanto indovini. Quello corretto si avvicina
# al 95 % senza raggiungerlo del tutto, perché anche $n_{eff}$ è stimato dagli stessi dati.
#
# ## Confrontare due situazioni
#
# Ruotare il telefono cambia qualcosa? Si confrontano due medie. Muovi la differenza vera e la memoria, e
# guarda quando la conclusione regge.
# %% [en]
# With memory 0.9 the naive interval is wrong more often than right. The corrected one gets close to 95 %
# without quite reaching it, because $n_{eff}$ too is estimated from the same data.
#
# ## Comparing two situations
#
# Does turning the phone change anything? Two means are compared. Move the true difference and the memory, and
# see when the conclusion holds.

# %%
@widgets.interact(
    shift=widgets.Slider(0, 6, value=0, unit="dB", label="«Differenza vera|True difference»"),
    memory=widgets.Slider(0, 0.98, value=0.9, label="«Memoria|Memory»"),
    seed=widgets.Slider(0, 50, value=2, label="«Prova n.|Trial no.»"),
)
def compare(shift, memory, seed):
    a = readings(300, memory=memory, seed=2 * seed)
    b = readings(300, mean=-62 - shift, memory=memory, seed=2 * seed + 1)
    print(f"{'«ingenuo|naive»':<16}", stats.welch_test(a, b))
    print(f"{'«con la memoria|with the memory»':<16}", stats.welch_test(a, b, autocorrelated=True))
    plot.boxes([a, b], names=["«com'era|as it was»", "«ruotato|turned»"], ylabel="RSSI (dBm)", title="«Le due situazioni|The two situations»")

# %% [it]
# Con differenza vera **zero** il test ingenuo trova un effetto «significativo» circa due volte su tre, invece
# di una su venti: cambia il numero della prova e conta. È il modo più facile di scoprire cose che non esistono.
#
# ## Statistiche senza formula
#
# Per la mediana o un quantile non c'è una formula comoda. Il *bootstrap* ricampiona i dati e guarda quanto
# cambia il risultato. Attenzione: anche lui suppone valori indipendenti, quindi qui si prende una lettura
# ogni venti.
# %% [en]
# With a true difference of **zero** the naive test finds a "significant" effect about twice out of three,
# instead of once in twenty: change the trial number and count. It is the easiest way to discover things that
# do not exist.
#
# ## Statistics without a formula
#
# There is no handy formula for the median or a quantile. The *bootstrap* resamples the data and looks at how
# much the result changes. Careful: it too assumes independent values, so here one reading in twenty is taken.

# %%
x = readings(4000, seed=3)[::20]
b = stats.bootstrap(x, lambda v: np.quantile(v, 0.1), seed=0)
print("«il 10 % più debole sta sotto|the weakest 10 % is below»", round(np.quantile(x, 0.1), 1), "dBm", b.interval)

# %% [it]
# ## Misurare meglio
#
# * Allunga il **tempo**, non la frequenza delle letture: dieci letture al secondo dello stesso istante non aggiungono nulla.
# * **Alterna** le condizioni (A B A B) invece di fare prima tutta A e poi tutta B: la deriva della stanza le colpisce allo stesso modo. Se ne fa uso nel notebook 20.
# * Scegli l'ordine **a caso** quando le condizioni sono molte.
#
# ## Limiti, e i tuoi dati
#
# La memoria del modello svanisce in fretta; quella vera ha anche salti, quando qualcuno si sposta. Se la
# serie ha una deriva, $n_{eff}$ non basta. Con una registrazione dell'archivio:
# %% [en]
# ## Measuring better
#
# * Extend the **time**, not the rate of the readings: ten readings a second of the same instant add nothing.
# * **Alternate** the conditions (A B A B) instead of doing all A and then all B: the drift of the room hits them alike. Notebook 20 uses this.
# * Choose the order **at random** when the conditions are many.
#
# ## Limits, and your data
#
# The memory of the model fades quickly; the real one also has jumps, when someone moves. If the series drifts,
# $n_{eff}$ is not enough. With a recording from the archive:

# %%
from radiolab import archive

TITLE = ""   # «il titolo di una misura fra quelle elencate|the title of one of the listed measurements»
for item in archive.items():
    print(item.title)
if TITLE:
    data = archive.load(TITLE)
    print(stats.describe(data.rssi))
    print(stats.mean_interval(data.rssi, autocorrelated=True))
    plot.autocorrelation(data.rssi[np.isfinite(data.rssi)], max_lag=100)
