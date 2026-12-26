"""From pulse durations to the data of an invented sensor."""

import numpy as np

from radiolab import plot, subghz

# %% Recording
# This one is SYNTHETIC. For yours: import the Flipper's RAW file into the project and use subghz.load("name.sub").
# A RAW file holds durations already demodulated, not the radio wave: no IQ, no spectrum, no phase.
recording = subghz.synthesize("weather", {"Temperature": 21.4, "Humidity": 48}, jitter=25, seed=3)
print(recording)
plot.waveform(recording, title="Carrier present or absent")

# %% Which durations recur?
for name, durations in (("Pulses", recording.pulses), ("Gaps", recording.gaps[recording.gaps < 5000])):
    print(name)
    for c in subghz.cluster(durations):
        print(f"   {c.center:6.0f} µs ± {c.sd:3.0f}   {c.count} times")
    plot.histogram(durations, bins=np.arange(0, 4000, 40), title=name, xlabel="Duration (µs)")

# %% Decoding
for m in subghz.decode(recording, "weather"):
    print("valid" if m.valid else "wrong check", {k: round(v, 2) for k, v in m.values.items()})
