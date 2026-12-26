"""Dalle durate degli impulsi ai dati di un sensore inventato."""

import numpy as np

from radiolab import plot, subghz

# %% Registrazione
# Qui è SINTETICA. Per una tua: importa il file RAW del Flipper nel progetto e usa subghz.load("nome.sub").
# Un file RAW contiene durate già demodulate, non l'onda radio: niente IQ, spettro o fase.
recording = subghz.synthesize("weather", {"Temperature": 21.4, "Humidity": 48}, jitter=25, seed=3)
print(recording)
plot.waveform(recording, title="Portante presente o assente")

# %% Quali durate ricorrono?
for name, durations in (("Impulsi", recording.pulses), ("Pause", recording.gaps[recording.gaps < 5000])):
    print(name)
    for c in subghz.cluster(durations):
        print(f"   {c.center:6.0f} µs ± {c.sd:3.0f}   {c.count} volte")
    plot.histogram(durations, bins=np.arange(0, 4000, 40), title=name, xlabel="Durata (µs)")

# %% Decodifica
for m in subghz.decode(recording, "weather"):
    print("valido" if m.valid else "controllo errato", {k: round(v, 2) for k, v in m.values.items()})
