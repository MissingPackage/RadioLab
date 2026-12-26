"""Un esperimento con due programmi: questo guida noise_logger.js, che gira sul Flipper."""

import numpy as np

from radiolab import flipper, plot, stats

DURATION = 30  # secondi
FREQUENCY = 433_920_000  # hertz, una su cui il tuo Flipper può ricevere

# %% Mandare lo script e avviarlo
# Qui il Flipper ascolta soltanto. L'app chiede prima di scrivere file e prima di avviare lo script.
device = flipper.connect()
logger = device.script("noise_logger.js")
logger.configure(duration=DURATION, interval=0.2, frequency=FREQUENCY)
logger.upload()
logger.run()
print("La prova", logger.id, "è", logger.state)

# %% Aspettare la fine
logger.wait(progress=lambda news: print(f"{news['seconds']:.0f} s, {news['rows']} righe"), every=5)
noise = logger.results()

# %% Conservare tutto: script, parametri, risultati, firmware
print("Salvato in", logger.save())
logger.clean()  # Solo questa prova, dal Flipper
device.disconnect()

# %% Guardare i risultati
# Il tempo è la somma delle attese dello script: un po' meno di quello vero.
print(stats.describe(noise.rssi))
plot.line(noise.time, noise.rssi, title=f"Potenza ricevuta a {FREQUENCY / 1e6:g} MHz", xlabel="Tempo (s)", ylabel="RSSI (dBm)")
plot.histogram(noise.rssi, title="Distribuzione", xlabel="RSSI (dBm)")

# Un valore molto sopra la mediana è una trasmissione vicina: un telecomando, una stazione meteo.
median = np.nanmedian(noise.rssi)
print(f"{np.sum(noise.rssi > median + 10)} valori superano di oltre 10 dB la mediana di {median:.0f} dBm")
