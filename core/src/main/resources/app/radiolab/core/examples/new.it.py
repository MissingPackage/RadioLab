"""Nuovo esperimento. Premi Esegui: i grafici e i messaggi compaiono accanto o nelle altre viste."""

import numpy as np

from radiolab import files, plot

config = files.load_json("config.json")
rng = np.random.default_rng(config["seed"])

x = np.linspace(0, 10, 200)
y = np.sin(x) + rng.normal(0, 0.1, len(x))

print("Campioni:", len(x))
plot.line(x, y, title="Primo grafico", xlabel="x", ylabel="y")
