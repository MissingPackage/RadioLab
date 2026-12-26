"""The bytes of a BTHome V2 advertisement, read one by one."""

from radiolab import protocols

# Service data transmitted by the Flipper Zero BLE Beacon app, without the service name (0xFCD2).
data = "4001620CBC0E431800020C08023606"
packet = protocols.parse_service_data("FCD2", data)

print(packet.format, "-", len(packet.raw), "bytes")
for f in packet.fields:
    raw = packet.raw[f.offset:f.offset + f.length].hex(" ").upper()
    print(f"{f.offset:3}  {raw:<12} {f.name}: {f.value}")

print()
for m in packet.measurements:
    print(f"{m.name}: {m.value:g} {m.unit} ({m.origin})")

# Temperature appears twice: battery and charging circuit, in this order.
print("Temperatures:", packet.values("Temperature"))

# The same value read by hand: two bytes, least significant first, in hundredths of a degree.
raw = bytes.fromhex(data)
i = raw.index(0x02, 1)
print("By hand:", int.from_bytes(raw[i + 1:i + 3], "little", signed=True) / 100)
