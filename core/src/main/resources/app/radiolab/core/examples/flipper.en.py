"""What a Flipper Zero says about itself over Bluetooth. Nothing is written on it."""

import time

import numpy as np

from radiolab import flipper, plot

# The Flipper must be on, with Bluetooth enabled and not connected to other apps.
# The first time it shows a code, to be typed on the phone.
with flipper.connect() as device:
    # %% Who it is
    info = device.info()
    print(device.name, "·", info.get("firmware_origin_fork", "?"), info.get("firmware_version", "?"))
    print("RPC protocol", ".".join(map(str, device.rpc_version())))

    # %% Battery
    battery = device.battery()
    print(f"battery {battery.level} %, {battery.voltage} V, {battery.current} mA, {battery.temperature} °C")

    # %% Files
    space = device.storage.info()
    print(f"microSD: {space.free / 1e9:.1f} GB free of {space.total / 1e9:.1f}")
    for entry in device.storage.list("/ext"):
        print("  ", entry.name + ("/" if entry.folder else f"  {entry.size} bytes"))

    # %% How long does an exchange take?
    # The phone and the Flipper talk only at fixed instants, the connection events: the times gather around multiples.
    delays = []
    for _ in range(60):
        start = time.perf_counter()
        device.ping()
        delays.append((time.perf_counter() - start) * 1000)

print(f"answer after {np.median(delays):.0f} ms (median), {np.max(delays):.0f} ms at worst")
plot.histogram(delays, title="Time of an exchange", xlabel="ms")
