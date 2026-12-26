"""New experiment. Press Run: plots and messages appear alongside or in the other views."""

import numpy as np

from radiolab import files, plot

config = files.load_json("config.json")
rng = np.random.default_rng(config["seed"])

x = np.linspace(0, 10, 200)
y = np.sin(x) + rng.normal(0, 0.1, len(x))

print("Samples:", len(x))
plot.line(x, y, title="First plot", xlabel="x", ylabel="y")
