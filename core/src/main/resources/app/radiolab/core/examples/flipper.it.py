"""Che cosa dice di sé un Flipper Zero via Bluetooth. Sul Flipper non viene scritto nulla."""

import time

import numpy as np

from radiolab import flipper, plot

# Il Flipper deve essere acceso, con il Bluetooth attivo e non collegato ad altre app.
# La prima volta mostra un codice, da scrivere sul telefono.
with flipper.connect() as device:
    # %% Chi è
    info = device.info()
    print(device.name, "·", info.get("firmware_origin_fork", "?"), info.get("firmware_version", "?"))
    print("Protocollo RPC", ".".join(map(str, device.rpc_version())))

    # %% Batteria
    battery = device.battery()
    print(f"batteria {battery.level} %, {battery.voltage} V, {battery.current} mA, {battery.temperature} °C")

    # %% File
    space = device.storage.info()
    print(f"microSD: {space.free / 1e9:.1f} GB liberi su {space.total / 1e9:.1f}")
    for entry in device.storage.list("/ext"):
        print("  ", entry.name + ("/" if entry.folder else f"  {entry.size} byte"))

    # %% Quanto dura uno scambio?
    # Telefono e Flipper si parlano solo a istanti fissi, gli eventi di connessione: i tempi si addensano intorno a multipli.
    delays = []
    for _ in range(60):
        start = time.perf_counter()
        device.ping()
        delays.append((time.perf_counter() - start) * 1000)

print(f"risposta dopo {np.median(delays):.0f} ms (mediana), {np.max(delays):.0f} ms nel caso peggiore")
plot.histogram(delays, title="Durata di uno scambio", xlabel="ms")
