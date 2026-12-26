# %% [markdown]
# # Dal Flipper al telefono
#
# Il Flipper trasmette un piccolo beacon Bluetooth a più potenze, una dopo l'altra. Il telefono
# ascolta e misura con quanta forza arriva ogni pacchetto. Due cose meritano di essere scoperte:
#
# * se il Flipper trasmette un decibel in più, il telefono riceve un decibel in più?
# * quanto si muovono i valori quando non cambia nulla?
#
# La potenza ricevuta, in dBm, è ciò che resta di quella trasmessa:
#
# $$P_{rx} = P_{tx} - L_1 - 10 \, n \log_{10} d$$
#
# $L_1$ è la perdita a un metro, antenne comprese, e $n$ dice quanto in fretta cala la potenza con
# la distanza: 2 nello spazio vuoto, un po' di più o di meno in una stanza.

# %%
from radiolab import flipper, plot, propagation, widgets

# %% [markdown]
# ## Prima senza radio
#
# Questi dati sono **simulati** dal telefono con la formula qui sopra: non si trasmette nulla. Muovi
# i cursori. La banda stretta è l'incertezza della retta, quella larga l'incertezza di un solo passo.

# %%
@widgets.interact(
    distance=widgets.Slider(0.1, 10, value=0.3, unit="m", label="distanza"),
    sigma=widgets.Slider(0.5, 8, value=2, unit="dB"),
    exponent=widgets.Slider(1.5, 4, value=2, label="esponente"),
)
def simulated(distance, sigma, exponent):
    propagation.simulate(distance=distance, sigma=sigma, exponent=exponent, repeats=2).plot_power()

# %% [markdown]
# ## Adesso con il tuo Flipper
#
# Appoggia il Flipper su un tavolo e il telefono a una distanza che misuri tu, fermi, con lo schermo
# acceso. Scrivi la distanza e come sono girati: nessuno può misurarli al posto tuo.
#
# L'app chiede prima di scrivere sul Flipper e prima di avviare lo script. Il beacon si chiama
# "RadioLab" e si ferma da solo. L'ordine delle potenze è estratto a sorte, così una persona che
# attraversa la stanza non disturba sempre la stessa.

# %%
DISTANCE = 0.3                    # metri
ORIENTATION = "uno di fronte all'altro"
POWERS = [6, 0, -5, -16.5, -40]   # dBm nominali
SECONDS = 10                      # per ogni potenza

with flipper.connect() as device:
    trial = propagation.measure(device, POWERS, seconds=SECONDS, repeats=2, distance=DISTANCE, orientation=ORIENTATION)
print(trial.summary())

# %% [markdown]
# ## Come si legge
#
# La potenza *nominale* (nominal) è quella chiesta al chip, non quella che esce dall'antenna.
# *Independent* dice quanti valori senza legami valgono i pacchetti: quelli consecutivi si
# somigliano, e un intervallo che lo ignorasse sarebbe troppo stretto.
#
# Il numero di pacchetti **non** misura quelli persi: il telefono ascolta solo per una parte del
# tempo e nessuno conta ciò che il Flipper trasmette. Sono numerati soltanto gli aggiornamenti
# (updates).

# %%
trial.plot_trace()
trial.plot_boxes()

# %%
trial.plot_power()
trial.plot_residuals()

# %%
trial.plot_histograms()
trial.plot_density()

# %%
trial.plot_uncertainty()
trial.plot_autocorrelation()

# %% [markdown]
# Una pendenza vicina a 1 vuol dire che il telefono segue bene i cambi di potenza. Una più piccola
# viene spesso dal passo più debole: si sentono solo i suoi pacchetti più fortunati, e la media è
# troppo alta. Da molto vicino può anche saturare il ricevitore. I residui mostrano quale passo è
# fuori linea.
#
# ## Conservarla, e cambiare distanza
#
# `save` scrive nel progetto i pacchetti, i passi, lo script, i parametri e il firmware, e mette i
# pacchetti anche nell'archivio dell'app.

# %%
folder = trial.save()
print("Salvato in", folder)

# %% [markdown]
# Ripeti la misura ad altre distanze, per esempio 0,5, 1, 2 e 4 metri, e conserva le cartelle. Poi
# uniscile per stimare l'esponente $n$. Qui lo si fa con prove simulate: sostituiscile con
# `propagation.load("results/…")`.

# %%
trials = [propagation.simulate(distance=d, exponent=2.4, sigma=3, seed=i) for i, d in enumerate([0.3, 0.5, 1, 2, 4])]
fit = propagation.path_loss(*trials)
print(fit.summary())
plot.regression(fit, title="Perdita con la distanza (simulazione)", ylabel="RSSI − potenza nominale (dB)")
