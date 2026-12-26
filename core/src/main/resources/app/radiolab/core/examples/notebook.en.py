# %% [markdown]
# # A look at a sinusoid
#
# A notebook mixes **text**, *formulas* and **code**. Tap ▶ next to a cell to run it, or "Run all"
# at the top. Variables stay in memory from one cell to the next.
#
# $$x(t) = A \, \sin(2\pi f t + \varphi)$$

# %%
import numpy as np
from radiolab import plot, widgets

fs = 1000                       # samples per second
t = np.arange(0, 1, 1 / fs)
print(len(t), "samples")

# %% [markdown]
# ## Move the sliders
#
# At every move the function below runs again with the new values: the signal at the top, its
# spectrum at the bottom. The peak sits at the frequency $f$ and its height is the amplitude $A$; the
# phase $\varphi$ shifts the curve in time and leaves the spectrum as it is.

# %%
@widgets.interact(
    frequency=widgets.Slider(1, 100, value=12, unit="Hz"),
    amplitude=(0, 2),
    phase=widgets.Slider(-180, 180, value=0, unit="°"),
)
def show(frequency, amplitude, phase):
    x = amplitude * np.sin(2 * np.pi * frequency * t + np.radians(phase))
    plot.line(t[:300], x[:300], title="Signal", xlabel="Time (s)", ylabel="Amplitude", ylim=(-2.1, 2.1))
    spectrum = np.abs(np.fft.rfft(x)) * 2 / len(x)
    f = np.fft.rfftfreq(len(x), 1 / fs)
    plot.line(f[:150], spectrum[:150], title="Spectrum", xlabel="Frequency (Hz)", ylabel="Amplitude", ylim=(0, 2.1))

# %% [markdown]
# ## A table
#
# The last line of a cell is shown even without `print`. Here is the RMS value, which for a
# sinusoid is $A/\sqrt{2}$.

# %%
import pandas as pd

amplitudes = np.array([0.5, 1.0, 1.5, 2.0])
measured = [np.sqrt(np.mean((a * np.sin(2 * np.pi * 5 * t)) ** 2)) for a in amplitudes]
pd.DataFrame({"amplitude": amplitudes, "rms": measured, "theory": amplitudes / np.sqrt(2)})
