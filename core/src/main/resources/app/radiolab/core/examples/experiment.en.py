"""An experiment of two programs: this one guides noise_logger.js, which runs on the Flipper."""

import numpy as np

from radiolab import flipper, plot, stats

DURATION = 30  # seconds
FREQUENCY = 433_920_000  # hertz, one where your Flipper can receive

# %% Send the script and start it
# The Flipper only listens here. The app asks you before writing files and before starting the script.
device = flipper.connect()
logger = device.script("noise_logger.js")
logger.configure(duration=DURATION, interval=0.2, frequency=FREQUENCY)
logger.upload()
logger.run()
print("Run", logger.id, "is", logger.state)

# %% Wait for the end
logger.wait(progress=lambda news: print(f"{news['seconds']:.0f} s, {news['rows']} rows"), every=5)
noise = logger.results()

# %% Keep everything: script, parameters, results, firmware
print("Saved in", logger.save())
logger.clean()  # Only this run, from the Flipper
device.disconnect()

# %% Look at the results
# The time is the sum of the waits of the script: a little less than the true one.
print(stats.describe(noise.rssi))
plot.line(noise.time, noise.rssi, title=f"Received power at {FREQUENCY / 1e6:g} MHz", xlabel="Time (s)", ylabel="RSSI (dBm)")
plot.histogram(noise.rssi, title="Distribution", xlabel="RSSI (dBm)")

# A value far above the median is a transmission nearby: a remote control, a weather station.
median = np.nanmedian(noise.rssi)
print(f"{np.sum(noise.rssi > median + 10)} values are more than 10 dB above the median of {median:.0f} dBm")
