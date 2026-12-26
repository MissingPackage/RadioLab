# %% [markdown]
# # From the Flipper to the phone
#
# Your Flipper transmits a small Bluetooth beacon at several powers, one after the other. The phone
# listens and measures how strong each packet arrives. Two things are worth finding out:
#
# * if the Flipper transmits one decibel more, does the phone receive one decibel more?
# * how much do the values move when nothing changes?
#
# Received power, in dBm, is what is left of the transmitted one:
#
# $$P_{rx} = P_{tx} - L_1 - 10 \, n \log_{10} d$$
#
# $L_1$ is the loss at one metre, antennas included, and $n$ says how fast power falls with the
# distance: 2 in empty space, more or less in a room.

# %%
from radiolab import flipper, plot, propagation, widgets

# %% [markdown]
# ## First without a radio
#
# These data are **simulated** by the phone with the formula above: nothing is transmitted. Move
# the sliders. The band is the uncertainty of the line, the wide one that of a single step.

# %%
@widgets.interact(
    distance=widgets.Slider(0.1, 10, value=0.3, unit="m"),
    sigma=widgets.Slider(0.5, 8, value=2, unit="dB"),
    exponent=widgets.Slider(1.5, 4, value=2),
)
def simulated(distance, sigma, exponent):
    propagation.simulate(distance=distance, sigma=sigma, exponent=exponent, repeats=2).plot_power()

# %% [markdown]
# ## Now with your Flipper
#
# Put the Flipper on a table and the phone at a distance you measure, still, with the screen on.
# Write the distance and how the two are turned: nobody can measure them for you.
#
# The app asks before writing on the Flipper and before starting the script. The beacon is called
# "RadioLab" and stops by itself. The order of the powers is drawn at random, so that a person
# crossing the room does not always disturb the same one.

# %%
DISTANCE = 0.3                    # metres
ORIENTATION = "face to face"
POWERS = [6, 0, -5, -16.5, -40]   # nominal dBm
SECONDS = 10                      # for each power

with flipper.connect() as device:
    trial = propagation.measure(device, POWERS, seconds=SECONDS, repeats=2, distance=DISTANCE, orientation=ORIENTATION)
print(trial.summary())

# %% [markdown]
# ## How to read it
#
# *Nominal* power is what the chip was asked for, not what leaves the antenna. *Independent* is how
# many unrelated values the packets are worth: consecutive ones resemble each other, and intervals
# that ignored it would be too narrow.
#
# The number of packets is **not** a measure of the lost ones: the phone listens only part of the
# time, and nobody counts what the Flipper sends. Only the updates are numbered.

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
# A slope near 1 means that the phone follows the changes of power well. A smaller one often comes
# from the weakest step: only its luckiest packets are heard, and their mean is too high. Very near
# the receiver may also saturate. The residuals show which step is out of line.
#
# ## Keep it, and change the distance
#
# `save` writes packets, steps, script, parameters and firmware in the project, and the packets in
# the archive of the app.

# %%
folder = trial.save()
print("Saved in", folder)

# %% [markdown]
# Repeat the measurement at other distances, for example 0.5, 1, 2 and 4 metres, and keep the
# folders. Then join them to estimate the exponent $n$. Here it is done with simulated trials:
# replace them with `propagation.load("results/…")`.

# %%
trials = [propagation.simulate(distance=d, exponent=2.4, sigma=3, seed=i) for i, d in enumerate([0.3, 0.5, 1, 2, 4])]
fit = propagation.path_loss(*trials)
print(fit.summary())
plot.regression(fit, title="Path loss (simulated)", ylabel="RSSI − nominal power (dB)")
