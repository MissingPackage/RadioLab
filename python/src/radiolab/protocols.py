"""Reading BLE advertisements and BTHome data, with the same parsers the app uses.

    packet = protocols.parse_service_data("FCD2", "4001620CBC0E431800020C08023606")
    for m in packet.measurements:
        print(m.name, m.value, m.unit, m.origin)

Names are always in English, whatever the language of the app, so that a program
gives the same results on every phone. Repeated measurements keep their order.
"""

from collections import namedtuple

from radiolab_host import bridge

__all__ = ["Structure", "Field", "Measurement", "Packet", "parse_advertisement", "parse_service_data", "to_bytes"]

Structure = namedtuple("Structure", "type name data")
#: `offset` and `length` are positions in the packet, in bytes.
Field = namedtuple("Field", "offset length name value explanation origin")
#: `origin` is "measured", "simulated" or "declared".
Measurement = namedtuple("Measurement", "name value unit origin")


class Packet:
    """A decoded advertisement. `format` is None when no known beacon format was recognised."""

    def __init__(self, raw, info):
        self.raw = raw
        self.name = info["name"]
        self.services = info["services"]
        self.tx_power = info["tx_power"]
        self.structures = [Structure(s["type"], s["name"], bytes.fromhex(s["data"])) for s in info["structures"]]
        self.format = info["format"]
        self.fields = [Field(**f) for f in info["fields"]]
        self.measurements = [Measurement(**m) for m in info["measurements"]]
        self.notes = info["notes"]

    def values(self, name):
        """All the measurements with this name, in the order they were transmitted."""
        return [m.value for m in self.measurements if m.name == name or m.name.rsplit(" ", 1)[0] == name and m.name.rsplit(" ", 1)[1].isdigit()]

    def __repr__(self):
        return f"<Packet {self.format or 'unknown format'}, {len(self.raw)} bytes, {len(self.measurements)} measurements>"


def to_bytes(data):
    """Bytes from bytes, a list of numbers or hexadecimal text with any separator."""
    if isinstance(data, str):
        return bytes.fromhex("".join(c for c in data.replace("0x", "") if c.isalnum()))
    return bytes(data)


def parse_advertisement(data):
    """Decodes the whole content of an advertisement: a sequence of length, type, data."""
    raw = to_bytes(data)
    info, _ = bridge.call("ble.parse", raw)
    return Packet(raw, info)


def parse_service_data(service, data):
    """Decodes the data of one 16-bit service, as most apps show them, without length, type and UUID."""
    uuid = int(service, 16) if isinstance(service, str) else int(service)
    body = to_bytes(data)
    return parse_advertisement(bytes([len(body) + 3, 0x16, uuid & 0xFF, uuid >> 8]) + body)
