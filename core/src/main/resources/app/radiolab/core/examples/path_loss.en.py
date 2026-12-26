"""How RSSI falls with distance, and how little one reading says about distance."""

import numpy as np

from radiolab import plot, stats

# %% Data
# These are SIMULATED. To use yours: measure at known distances, import the CSV into the project and read the columns:
#     table = files.load_csv("measurements.csv"); distance = table["distance_m"]; rssi = table["rssi_dbm"]
distance = np.repeat([0.5, 1, 2, 3, 5, 8, 12], 40)
rssi = np.round(stats.simulate_path_loss(distance, p0=-59, exponent=2.3, sigma=4, seed=7))
rssi[::25] = 127  # readings not available, as really happens

# %% Model
model = stats.fit_path_loss(distance, rssi)
print(model.summary())
plot.regression(model, title="RSSI and distance")
plot.residuals(model, title="Residuals")

# %% The inverse problem
for reading in (-60, -70, -80):
    middle = model.distance_for(reading)
    factor = 10 ** (1.96 * model.sigma / (10 * model.exponent))
    print(f"{reading} dBm: about {middle:.1f} m, plausible between {middle / factor:.1f} and {middle * factor:.1f} m")
