"""I byte di un annuncio BTHome V2 letti uno per uno."""

from radiolab import protocols

# Dati di servizio trasmessi dall'app BLE Beacon del Flipper Zero, senza il nome del servizio (0xFCD2).
data = "4001620CBC0E431800020C08023606"
packet = protocols.parse_service_data("FCD2", data)

print(packet.format, "-", len(packet.raw), "byte")
for f in packet.fields:
    raw = packet.raw[f.offset:f.offset + f.length].hex(" ").upper()
    print(f"{f.offset:3}  {raw:<12} {f.name}: {f.value}")

print()
for m in packet.measurements:
    print(f"{m.name}: {m.value:g} {m.unit} ({m.origin})")

# La temperatura compare due volte: batteria e circuito di ricarica, in quest'ordine.
print("Temperature:", packet.values("Temperature"))

# Lo stesso valore letto a mano: due byte, dal meno significativo, in centesimi di grado.
raw = bytes.fromhex(data)
i = raw.index(0x02, 1)
print("A mano:", int.from_bytes(raw[i + 1:i + 3], "little", signed=True) / 100)
