"""Tre sinusoidi sepolte nel rumore: nel tempo si confondono, nello spettro si separano."""

import numpy as np

from radiolab import plot

# %% Il segnale
fs = 10_000  # campioni al secondo
t = np.arange(0, 1, 1 / fs)
rng = np.random.default_rng(42)

signal = (
    np.sin(2 * np.pi * 100 * t)
    + 0.5 * np.sin(2 * np.pi * 350 * t)
    + 0.25 * np.sin(2 * np.pi * 800 * t)
)
received = signal + rng.normal(0, 0.2, len(t))

plot.line(t[:500], received[:500], title="Segnale ricevuto", xlabel="Tempo (s)", ylabel="Ampiezza")

# %% Lo spettro
# Con 1 secondo di dati i punti distano 1 Hz. Il fattore 2 / N fa leggere l'ampiezza di ogni sinusoide.
spectrum = np.abs(np.fft.rfft(received)) * 2 / len(t)
frequencies = np.fft.rfftfreq(len(t), 1 / fs)

plot.line(frequencies, spectrum, title="Spettro del segnale", xlabel="Frequenza (Hz)", ylabel="Magnitudine")

for i in np.sort(np.argsort(spectrum)[-3:]):
    print(f"{frequencies[i]:5.0f} Hz   ampiezza {spectrum[i]:.3f}")

# Prova: porta il rumore da 0.2 a 2. La forma d'onda sparisce, i picchi si vedono ancora. Perché?
