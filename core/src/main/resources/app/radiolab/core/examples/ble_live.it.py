"""L'RSSI di un dispositivo Bluetooth mentre arriva, e com'è fatta la sua dispersione."""

import numpy as np

from radiolab import archive, ble, plot

DURATION = 30  # secondi

# %% Quale dispositivo
# Qui il telefono ascolta soltanto: al dispositivo che scegli non viene inviato nulla.
address = ble.select()
device = ble.device(address)
print("In ascolto di", device.name or address)

# %% Dal vivo
# Tieni fermo il telefono per la prima metà, poi giralo o metti una mano in mezzo.
recording = []
with plot.live("RSSI dal vivo", "Tempo (s)", "dBm", window=20) as view:
    for packet in ble.stream(address, duration=DURATION):
        recording.append(packet)
        view.add(packet.time - recording[0].time, packet.rssi)

# %% Statistica
time = np.array([p.time - recording[0].time for p in recording])
rssi = np.array([p.rssi for p in recording])
valid = np.isfinite(rssi)  # Android può consegnare un pacchetto senza la potenza
print(f"{len(rssi)} pacchetti, {np.sum(~valid)} senza RSSI")
print(f"mediana {np.median(rssi[valid]):.0f} dBm, deviazione standard {np.std(rssi[valid]):.1f} dB")
plot.histogram(rssi[valid], title="Distribuzione dell'RSSI", xlabel="dBm")

# I pacchetti ricevuti non sono quelli trasmessi: il telefono non ascolta di continuo.
if len(time) > 1:
    print(f"in media un pacchetto ogni {np.mean(np.diff(time)) * 1000:.0f} ms")

# %% Conservare la misura
archive.save(f"RSSI di {device.name or address}", measured=True, time_s=time, rssi_dbm=rssi)
print("Salvata nell'archivio dell'app.")
