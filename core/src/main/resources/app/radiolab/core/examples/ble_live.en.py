"""The RSSI of a Bluetooth device while it arrives, and what its scatter looks like."""

import numpy as np

from radiolab import archive, ble, plot

DURATION = 30  # seconds

# %% Which device
# The phone only listens here: nothing is sent to the device you choose.
address = ble.select()
device = ble.device(address)
print("Listening to", device.name or address)

# %% Live
# Keep the phone still for the first half, then turn it or put your hand between the two.
recording = []
with plot.live("Live RSSI", "Time (s)", "dBm", window=20) as view:
    for packet in ble.stream(address, duration=DURATION):
        recording.append(packet)
        view.add(packet.time - recording[0].time, packet.rssi)

# %% Statistics
time = np.array([p.time - recording[0].time for p in recording])
rssi = np.array([p.rssi for p in recording])
valid = np.isfinite(rssi)  # Android may deliver a packet without its power
print(f"{len(rssi)} packets, {np.sum(~valid)} without RSSI")
print(f"median {np.median(rssi[valid]):.0f} dBm, standard deviation {np.std(rssi[valid]):.1f} dB")
plot.histogram(rssi[valid], title="Distribution of RSSI", xlabel="dBm")

# The number of packets is not the number transmitted: the phone does not listen all the time.
if len(time) > 1:
    print(f"on average one packet every {np.mean(np.diff(time)) * 1000:.0f} ms")

# %% Keep the measurement
archive.save(f"RSSI of {device.name or address}", measured=True, time_s=time, rssi_dbm=rssi)
print("Saved in the archive of the app.")
