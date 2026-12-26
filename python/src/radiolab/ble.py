"""Bluetooth Low Energy: listening to advertisements and talking to your own devices.

    from radiolab import ble, plot

    recording = ble.record_rssi("My Flipper", duration=20)
    plot.line(recording.time, recording.rssi)

    with ble.connect("My Flipper") as device:
        battery = device.read(service="180F", characteristic="2A19")
        print(battery[0], "%")

A device is chosen by the name you registered in the app, by the name it transmits or by its
address. Everything here is really received by the phone: nothing is simulated.

Listening sends nothing to the devices. Connecting to one you have not registered, and writing to
any of them, needs your yes on the screen; the yes lasts until the program ends.

`ble.aio` has the same functions for programs written with `async` and `await`.
"""

import asyncio
import time
from collections import namedtuple

import numpy as np

from radiolab_host import bridge

from . import protocols
from ._records import Stream

__all__ = ["Packet", "Notification", "Device", "Recording", "Characteristic", "Connection", "devices", "scan", "device", "select", "stream", "record_rssi", "connect", "aio"]


class Packet(namedtuple("Packet", "time address name rssi data")):
    """An advertisement. `time` is in seconds since 1970, `rssi` in dBm (NaN if the phone did not measure it), `data` the bytes received."""

    __slots__ = ()

    def parse(self):
        """The decoded content, as `protocols.parse_advertisement` gives it."""
        return protocols.parse_advertisement(self.data)


#: A value sent by a connected device. `time` is in seconds since 1970.
Notification = namedtuple("Notification", "time data")


def _packet(r):
    return Packet(r[0], r[1], r[2], float("nan") if r[3] is None else float(r[3]), bytes.fromhex(r[4]))


class Device:
    """A device heard by the phone, as it was at the last packet."""

    def __init__(self, info):
        self.address = info["address"]
        #: The name you registered, or the transmitted one; None if unknown.
        self.name = info["name"]
        #: Power of the last packet in dBm, NaN if not measured.
        self.rssi = float("nan") if info["rssi"] is None else float(info["rssi"])
        #: Time of the last packet, in seconds since 1970.
        self.time = info["time"]
        #: UUIDs of the services it advertises.
        self.services = info["services"]
        #: True if it accepts connections.
        self.connectable = info["connectable"]
        #: True if you registered it as yours.
        self.own = info["own"]
        #: Bytes of the last packet.
        self.data = bytes.fromhex(info["data"])

    def parse(self):
        """The decoded content of the last packet."""
        return protocols.parse_advertisement(self.data)

    def __repr__(self):
        return f"<Device {self.name or 'without a name'}, {self.address}, {self.rssi:.0f} dBm>"


class Recording:
    """RSSI of one device over time. It can be used directly as the array of its values in dBm."""

    def __init__(self, name, packets, started, ended=None):
        self.name = name
        self.packets = packets
        heard = [p for p in packets if p.rssi == p.rssi]
        #: Seconds from the start of the recording.
        self.time = np.array([p.time - started for p in heard])
        #: Received power in dBm.
        self.rssi = np.array([p.rssi for p in heard])
        #: Packets received without a measure of their power: they are not in `rssi`.
        self.missing = len(packets) - len(heard)
        #: Start, in seconds since 1970.
        self.started = started
        #: Why the recording ended early, None if it did not.
        self.ended = ended

    def __array__(self, dtype=None):
        return self.rssi if dtype is None else self.rssi.astype(dtype)

    def __len__(self):
        return len(self.rssi)

    def __getitem__(self, index):
        return self.rssi[index]

    def __iter__(self):
        return iter(self.rssi)

    def __repr__(self):
        return f"<Recording of {self.name}: {len(self)} values" + (f", {self.missing} without power" if self.missing else "") + ">"


class Characteristic:
    """A value offered by a connected device. The attributes read, write, notify and indicate say what it allows."""

    def __init__(self, info):
        self.id = info["id"]
        self.uuid = info["uuid"]
        self.service = info["service"]
        #: Name in the Bluetooth standard, None if it has none.
        self.name = info["name"]
        self.read = info["read"]
        self.write = info["write"] or info["write_without_response"]
        self.notify = info["notify"]
        self.indicate = info["indicate"]

    def __repr__(self):
        can = [k for k in ("read", "write", "notify", "indicate") if getattr(self, k)]
        return f"<Characteristic {self.name or self.uuid}: {', '.join(can) or 'no access'}>"


def _uuid(text):
    text = f"{text:04X}" if isinstance(text, int) else str(text).strip()
    text = text[2:] if text.lower().startswith("0x") else text
    return (text.lower().zfill(8) + "-0000-1000-8000-00805f9b34fb") if len(text) in (4, 8) else text.lower()


class Connection:
    """An open connection. Use it with `with`, or call `disconnect` when you have finished."""

    def __init__(self, info):
        self._number = info["connection"]
        self.name = info["name"]
        self.address = info["address"]
        #: Largest packet, in bytes: a value can take up to `mtu` - 3 of them.
        self.mtu = info["mtu"]
        self.characteristics = [Characteristic(c) for c in info["characteristics"]]

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.disconnect()

    @property
    def services(self):
        """UUIDs of the services, in the order of the device."""
        return list(dict.fromkeys(c.service for c in self.characteristics))

    def find(self, characteristic, service=None):
        """The characteristic with this UUID, short (4 hexadecimal digits) or complete."""
        if isinstance(characteristic, Characteristic):
            return characteristic
        found = [c for c in self.characteristics if c.uuid == _uuid(characteristic) and (service is None or c.service == _uuid(service))]
        if not found:
            raise bridge.BridgeError(f"{self.name} has no characteristic {characteristic}" + (f" in service {service}" if service is not None else ""), "not_found")
        return found[0]

    def read(self, characteristic, service=None):
        """Value of a characteristic, as bytes."""
        return bridge.call("ble.read", connection=self._number, characteristic=self.find(characteristic, service).id)[1]

    def write(self, characteristic, data, service=None, response=None):
        """Writes bytes. `response` False does not wait for the device to accept; by default it waits if the device allows it."""
        c = self.find(characteristic, service)
        bridge.call("ble.write", protocols.to_bytes(data), connection=self._number, characteristic=c.id, response=response)

    def notifications(self, characteristic, service=None, duration=None):
        """Values that the device sends by itself, as they arrive: an iterable of `Notification`."""
        c = self.find(characteristic, service)
        number, _ = bridge.call("ble.subscribe", connection=self._number, characteristic=c.id)
        return Stream(number, lambda r: Notification(r[0], bytes.fromhex(r[1])), duration)

    def rssi(self):
        """Power of the connection in dBm, measured now; NaN if the phone does not know it."""
        value, _ = bridge.call("ble.rssi", connection=self._number)
        return float("nan") if value is None else float(value)

    def disconnect(self):
        """Closes the connection. Doing it twice does no harm."""
        bridge.call("ble.disconnect", connection=self._number)

    def __repr__(self):
        return f"<Connection to {self.name}, {len(self.characteristics)} characteristics>"


def devices():
    """Devices heard since the app was opened, the last heard first."""
    return sorted((Device(d) for d in bridge.call("ble.heard")[0]), key=lambda d: -d.time)


def scan(duration=5.0):
    """Listens for some seconds and returns the devices heard meanwhile, the strongest first."""
    start = time.time()
    with stream(duration=duration) as packets:
        for _ in packets:
            pass
        if packets.ended is not None:
            raise bridge.BridgeError(f"Listening stopped: {packets.ended}", "not_ready")
    return sorted((d for d in devices() if d.time >= start), key=lambda d: -d.rssi if d.rssi == d.rssi else 1000)


def device(name, timeout=10.0):
    """The device with this name or address, as soon as it is heard."""
    addresses = bridge.call("ble.find", name=name, wait=float(timeout))[0]["addresses"]
    heard = [d for d in devices() if d.address in addresses]
    if heard:
        return heard[0]
    with stream(name, duration=timeout) as packets:
        for p in packets:
            info = {**p._asdict(), "connectable": True, "own": False, "services": p.parse().services, "data": p.data.hex()}
            return next((d for d in devices() if d.address == p.address), None) or Device(info)
    raise bridge.BridgeError(f"{name} was not heard in {timeout:g} seconds", "not_found")


def select():
    """Lets you pick a device in the app and returns its address, which every function here accepts."""
    return bridge.call("ble.select")[0]["address"]


def stream(device=None, duration=None):
    """Advertisements as they arrive, of one device or of all: an iterable of `Packet`.

    With the screen off Android delivers none."""
    addresses = None if device is None else bridge.call("ble.find", name=getattr(device, "address", device), wait=10.0)[0]["addresses"]
    return Stream(bridge.call("ble.listen", addresses=addresses)[0], _packet, duration)


def record_rssi(device, duration=10.0, progress=None):
    """Listens to one device for `duration` seconds and returns a `Recording`.

    `progress`, if given, is called with the list of packets after each group received."""
    name = getattr(device, "name", None) or device
    packets = []
    with stream(device, duration) as s:
        started = time.time()
        while s._open:
            new = [p for p in s.read(0.5) if p.time >= started]
            packets += new
            if new and progress is not None:
                progress(packets)
        return Recording(str(name), packets, started, s.ended)


def connect(device, timeout=20.0, pair=False):
    """Connects to a device and reads the list of its services. With `pair` it also pairs the phone with it, which some characteristics need."""
    return Connection(bridge.call("ble.connect", name=getattr(device, "address", device), timeout=float(timeout), pair=bool(pair))[0])


class _AsyncConnection:
    """Like `Connection`, with functions to be awaited."""

    def __init__(self, connection):
        self._connection = connection

    async def __aenter__(self):
        return self

    async def __aexit__(self, *_):
        await self.disconnect()

    def __getattr__(self, name):
        value = getattr(self._connection, name)
        return _awaitable(value) if name in ("read", "write", "rssi", "disconnect", "notifications") else value


def _awaitable(function):
    async def later(*args, **kwargs):
        return await asyncio.get_running_loop().run_in_executor(None, lambda: function(*args, **kwargs))
    return later


class _Aio:
    """The functions of `radiolab.ble` for `async` programs: each has to be awaited, except `stream`, read with `async for`."""

    scan = staticmethod(_awaitable(scan))
    device = staticmethod(_awaitable(device))
    record_rssi = staticmethod(_awaitable(record_rssi))
    stream = staticmethod(stream)

    @staticmethod
    async def connect(device, timeout=20.0, pair=False):
        return _AsyncConnection(await _awaitable(connect)(device, timeout, pair))

    def __repr__(self):
        return "radiolab.ble for async programs"


aio = _Aio()
