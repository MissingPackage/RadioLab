"""Three sinusoids buried in noise: mixed up over time, separate in the spectrum."""

import numpy as np

from radiolab import plot

# %% The signal
fs = 10_000  # samples per second
t = np.arange(0, 1, 1 / fs)
rng = np.random.default_rng(42)

signal = (
    np.sin(2 * np.pi * 100 * t)
    + 0.5 * np.sin(2 * np.pi * 350 * t)
    + 0.25 * np.sin(2 * np.pi * 800 * t)
)
received = signal + rng.normal(0, 0.2, len(t))

plot.line(t[:500], received[:500], title="Received signal", xlabel="Time (s)", ylabel="Amplitude")

# %% The spectrum
# With 1 second of data the points are 1 Hz apart. The factor 2 / N makes each sinusoid read its amplitude.
spectrum = np.abs(np.fft.rfft(received)) * 2 / len(t)
frequencies = np.fft.rfftfreq(len(t), 1 / fs)

plot.line(frequencies, spectrum, title="Signal spectrum", xlabel="Frequency (Hz)", ylabel="Magnitude")

for i in np.sort(np.argsort(spectrum)[-3:]):
    print(f"{frequencies[i]:5.0f} Hz   amplitude {spectrum[i]:.3f}")

# Try: raise the noise from 0.2 to 2. The waveform vanishes, the peaks are still visible. Why?
