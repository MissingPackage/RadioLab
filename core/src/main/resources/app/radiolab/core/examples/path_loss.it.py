"""Quanto cala l'RSSI con la distanza, e quanto poco una lettura dice della distanza."""

import numpy as np

from radiolab import plot, stats

# %% Dati
# Qui sono SIMULATI. Per usare i tuoi: misura a distanze note, importa il CSV nel progetto e leggi le colonne:
#     table = files.load_csv("misure.csv"); distance = table["distance_m"]; rssi = table["rssi_dbm"]
distance = np.repeat([0.5, 1, 2, 3, 5, 8, 12], 40)
rssi = np.round(stats.simulate_path_loss(distance, p0=-59, exponent=2.3, sigma=4, seed=7))
rssi[::25] = 127  # letture non disponibili, come capita davvero

# %% Modello
model = stats.fit_path_loss(distance, rssi)
print(model.summary())
plot.regression(model, title="RSSI e distanza")
plot.residuals(model, title="Residui")

# %% Il problema inverso
for reading in (-60, -70, -80):
    middle = model.distance_for(reading)
    factor = 10 ** (1.96 * model.sigma / (10 * model.exponent))
    print(f"{reading} dBm: circa {middle:.1f} m, plausibile fra {middle / factor:.1f} e {middle * factor:.1f} m")
