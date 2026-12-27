# %% [it]
# # Python e JavaScript nello stesso esperimento
#
# Due frequenze vicine, 433,92 e 434,50 MHz: quale delle due è più silenziosa in casa tua? Per rispondere serve
# qualcosa che ascolti la radio, il Flipper, e qualcosa che faccia i conti, il telefono. Lo script `two_bands.js`
# misura; questo notebook lo carica, lo avvia, riceve i dati e decide.
#
# Senza Flipper tutto gira con dati **simulati**, dichiarati come tali anche nei file salvati.
# %% [en]
# # Python and JavaScript in the same experiment
#
# Two close frequencies, 433.92 and 434.50 MHz: which one is quieter in your home? The answer takes something that
# listens to the radio, the Flipper, and something that does the sums, the phone. The script `two_bands.js`
# measures; this notebook uploads it, starts it, receives the data and decides.
#
# Without a Flipper everything runs on **simulated** data, declared as such in the saved files too.

# %%
import numpy as np
from radiolab import experiment, plot, stats, widgets

FLIPPER = False          # «True quando il Flipper è vicino|True when the Flipper is near»
DURATION = 30            # «secondi|seconds»
INTERVAL = 0.2           # «secondi fra due coppie|seconds between two pairs»
FREQUENCIES = [433_920_000, 434_500_000]   # Hz

print(open("two_bands.js").read())

# %% [it]
# ## Prima l'esperimento, poi i dati
#
# Si potrebbe ascoltare trenta secondi la prima frequenza e trenta la seconda. Ma il rumore di casa va e viene: se
# parte il frigorifero a metà, sembrerà colpa della frequenza. Lo script invece **alterna**: ogni riga contiene le
# due misure, prese a pochi centesimi di secondo l'una dall'altra.
#
# La simulazione mostra quanto conta. La differenza vera è 1 dB; la deriva è un disturbo lento, comune alle due.
# %% [en]
# ## The experiment first, then the data
#
# One could listen to the first frequency for thirty seconds and to the second for thirty more. But the noise of a
# home comes and goes: if the fridge starts halfway, it will look like the fault of the frequency. The script
# **alternates** instead: each row holds the two measurements, taken a few hundredths of a second apart.
#
# The simulation shows how much it matters. The true difference is 1 dB; the drift is a slow disturbance, common to both.

# %%
def simulate(n, difference=1.0, drift=4.0, noise=1.5, seed=0):
    rng = np.random.default_rng(seed)
    slow = np.cumsum(rng.normal(size=2 * n)) / np.sqrt(2 * n) * drift
    first = -95 + slow + rng.normal(0, noise, 2 * n)
    second = -95 - difference + slow + rng.normal(0, noise, 2 * n)
    return first, second

@widgets.interact(
    drift=widgets.Slider(0, 10, value=4, unit="dB", label="«Deriva|Drift»"),
    pairs=widgets.Slider(10, 300, value=150, label="«Coppie|Pairs»"),
)
def design(drift, pairs):
    alternated, sequential = [], []
    for seed in range(400):
        a, b = simulate(pairs, drift=drift, seed=seed)
        alternated.append(np.mean(a[::2] - b[1::2]))
        sequential.append(a[:pairs].mean() - b[pairs:].mean())
    print(f"«errore tipico|typical error»: «alternando|alternating» {np.std(alternated):.2f} dB, «in sequenza|in sequence» {np.std(sequential):.2f} dB")
    plot.boxes([alternated, sequential], names=["«alternando|alternating»", "«in sequenza|in sequence»"], title="«Differenza stimata (vera: 1 dB)|Estimated difference (true: 1 dB)»", ylabel="dB")

# %% [it]
# ## Misurare
#
# `experiment.record` apre una cartella in cui finisce tutto: programmi, parametri, versioni, dati. Ogni dato
# porta la sua **origine**, e ciò che è stato registrato non si può sovrascrivere.
#
# Il Flipper qui ascolta soltanto. L'app chiede il permesso di scrivere i file e di avviare lo script.
# %% [en]
# ## Measuring
#
# `experiment.record` opens a folder that receives everything: programs, parameters, versions, data. Each piece of
# data carries its **origin**, and what has been recorded cannot be overwritten.
#
# The Flipper only listens here. The app asks before writing the files and before starting the script.

# %%
run = experiment.record("two-bands", seed=1, duration=DURATION, interval=INTERVAL, frequencies=FREQUENCIES)
with run:
    if FLIPPER:
        from radiolab import flipper
        with flipper.connect() as device:
            run.device(device.info())
            script = device.script("two_bands.js")
            script.configure(duration=DURATION, interval=INTERVAL, first=FREQUENCIES[0], second=FREQUENCIES[1])
            script.upload()
            script.run()
            script.wait(progress=lambda news: print(f"{news['seconds']:.0f} s, {news['rows']} «righe|rows»"), every=5)
            data = script.results()
            time, first, second = data.time, data.first, data.second
            script.clean()                  # «cancella solo questa prova dal Flipper|deletes only this run from the Flipper»
        origin = "measured"
    else:
        n = int(DURATION / INTERVAL)
        a, b = simulate(n, seed=run.seed)
        time, first, second = np.arange(n) * INTERVAL, a[:n], b[:n]
        origin = "simulated"
    run.data("raw", origin, time_s=time, first_dbm=first, second_dbm=second, units={"time_s": "s", "first_dbm": "dBm", "second_dbm": "dBm"})
print(origin, len(time), "→", run.folder)

# %% [it]
# ## Decidere
#
# Si lavora sulla **differenza** di ogni coppia: la deriva comune si cancella. L'intervallo tiene conto della
# memoria del segnale, come nel notebook 16.
# %% [en]
# ## Deciding
#
# We work on the **difference** of each pair: the common drift cancels out. The interval allows for the memory of the
# signal, as in notebook 16.

# %%
saved = experiment.load(run.folder)
d = saved.data("raw")
difference = d["first_dbm"] - d["second_dbm"]
difference = difference[np.isfinite(difference)]
interval = stats.mean_interval(difference, autocorrelated=True)

names = [f"{f / 1e6:.2f} MHz" for f in FREQUENCIES]
with plot.figure(title=f"«Fondo radio|Radio background» ({'«misurato|measured»' if origin == 'measured' else '«simulato|simulated»'})", xlabel="«Tempo (s)|Time (s)»", ylabel="RSSI (dBm)") as f:
    f.line(d["time_s"], d["first_dbm"], label=names[0])
    f.line(d["time_s"], d["second_dbm"], label=names[1])
plot.histogram(difference, title="«Differenza in ogni coppia|Difference in each pair»", xlabel="dB")

print(f"{names[0]} − {names[1]}: {difference.mean():.2f} dB, 95 % {interval}")
if 0 in interval:
    print("«Con questi dati non si distinguono.|These data cannot tell them apart.»")
else:
    print("«Più silenziosa|Quieter»:", names[int(difference.mean() > 0)])

# %% [it]
# ## Conservare il risultato
#
# I risultati calcolati vanno in un secondo esperimento, che dice da quali dati vengono: quelli grezzi restano come
# sono. `altered()` ricontrolla l'impronta di ogni file e `bundle()` fa uno ZIP da mandare a qualcuno.
# %% [en]
# ## Keeping the result
#
# Computed results go to a second experiment, which says which data they come from: raw ones stay as they are.
# `altered()` checks the fingerprint of each file again and `bundle()` makes a ZIP to send to someone.

# %%
with experiment.record("two-bands-analysis", seed=1, source=saved.id) as analysis:
    analysis.value("mean difference", difference.mean(), "dB")
    analysis.value("interval low", interval.low, "dB")
    analysis.value("interval high", interval.high, "dB")
    analysis.data("differences", "computed", difference_db=difference, units={"difference_db": "dB"})
print("«file cambiati dopo la misura|files changed after the measurement»:", saved.altered())
print(run.bundle())

# %% [it]
# ## Limiti
#
# * L'RSSI del chip ha un errore che può **dipendere dalla frequenza**: una differenza di pochi decimi può venire dal Flipper e non dalla stanza. Per escluderlo ripeti altrove, o scambia l'antenna.
# * Trenta secondi raccontano trenta secondi. Prova di sera e di mattina, e confronta le cartelle.
# * Il silenzio medio non basta per scegliere un canale: contano anche le raffiche. Guarda i valori massimi.
# * Alcune frequenze non sono ammesse dal firmware della tua regione: lo script allora si ferma e lo dice.
#
# Per un esperimento tuo cambia lo script, le colonne in `lab.begin` e i parametri in `configure`: il resto resta uguale.
# %% [en]
# ## Limits
#
# * The RSSI of the chip has an error that may **depend on the frequency**: a difference of a few tenths may come from the Flipper and not from the room. To rule it out, repeat elsewhere or swap the antenna.
# * Thirty seconds tell about thirty seconds. Try in the evening and in the morning, and compare the folders.
# * A quiet mean is not enough to choose a channel: bursts matter too. Look at the maximum values.
# * Some frequencies are not allowed by the firmware of your region: the script then stops and says so.
#
# For an experiment of yours, change the script, the columns in `lab.begin` and the parameters in `configure`: the rest stays the same.
