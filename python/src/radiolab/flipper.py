"""Your Flipper Zero, over Bluetooth: information, battery, files and apps.

    from radiolab import flipper

    with flipper.connect() as device:
        print(device.info()["firmware_version"], device.battery().level, "%")
        for file in device.storage.list("/ext/apps/Scripts"):
            print(file.name, file.size)

The Flipper must be on, near, with Bluetooth enabled and not connected to another app. The first
time it shows a code that has to be typed on the phone.

Creating files and starting apps needs your yes on the screen, once for each program. Replacing or
deleting something that the program did not create is asked every time.

Errors are `FlipperError`, with a `code` such as "not_found", "exists", "busy", "timeout",
"connection_lost" or "not_allowed".
"""

from collections import namedtuple

import numpy as np

from radiolab_host import bridge

__all__ = ["FlipperError", "File", "Space", "Battery", "Storage", "Flipper", "connect"]

#: Same class as every refusal of the app, so that `except` works with either name.
FlipperError = bridge.BridgeError

File = namedtuple("File", "name folder size")
#: Bytes.
Space = namedtuple("Space", "total free")


class Battery(namedtuple("Battery", "level state voltage current temperature health")):
    """`level` and `health` in per cent, `voltage` in volts, `current` in milliamperes (negative while discharging), `temperature` in degrees Celsius. None is what the firmware does not report."""

    __slots__ = ()

    @property
    def charging(self):
        """True while it is being charged."""
        return self.state == "charging"


def _number(values, *names, scale=1.0):
    for name in names:
        try:
            return float(values[name]) * scale
        except (KeyError, ValueError):
            continue
    return None


class Storage:
    """Files of the Flipper. Paths are complete: `/ext` is the microSD card, `/int` the internal memory.

    `progress`, where accepted, is a function called with the bytes done and the total; an exception
    raised there cancels the transfer."""

    def __init__(self, call):
        self._call = call

    def info(self, path="/ext"):
        """Total and free space."""
        return Space(**self._call("space", path=path)[0])

    def list(self, path="/ext"):
        """Content of a folder, folders first."""
        return sorted((File(**f) for f in self._call("list", path=path)[0]), key=lambda f: (not f.folder, f.name.lower()))

    def stat(self, path):
        """Size and kind of a file, None if there is nothing at that path."""
        found = self._call("stat", path=path)[0]
        return None if found is None else File(**found)

    def exists(self, path):
        """True if there is a file or a folder at that path."""
        return self.stat(path) is not None

    def read(self, path, progress=None):
        """Content of a file, as bytes."""
        return self._call("read", path=path, progress=progress)[1]

    def read_text(self, path, progress=None):
        """Content of a text file."""
        return self.read(path, progress).decode("utf-8", "replace")

    def write(self, path, data, overwrite=False, progress=None):
        """Writes text or bytes to a file. The copy on the Flipper is compared with the original before it takes its name."""
        self._call("write", data.encode() if isinstance(data, str) else bytes(data), path=path, overwrite=bool(overwrite), progress=progress)

    def make_folder(self, path):
        """Creates a folder and the ones above it. It may already exist."""
        self._call("folder", path=path)

    def rename(self, path, to):
        """Renames or moves a file or a folder. The new name must be free."""
        self._call("rename", path=path, to=to)

    def delete(self, path, recursive=False):
        """Deletes a file or an empty folder; with `recursive` also a folder with its content. It cannot be undone."""
        self._call("delete", path=path, recursive=bool(recursive))

    def md5(self, path):
        """Checksum of a file, computed by the Flipper."""
        return self._call("md5", path=path)[0]


class Flipper:
    """An open connection to a Flipper. Use it with `with`, or call `disconnect` when you have finished."""

    def __init__(self, info):
        self._number = info["flipper"]
        self.name = info["name"]
        self.address = info["address"]
        self.storage = Storage(self._call)

    def _call(self, function, blob=b"", progress=None, **arguments):
        return bridge.call("flipper." + function, blob, progress=progress, flipper=self._number, **arguments)

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.disconnect()

    def ping(self, data=b""):
        """Sends some bytes, which the Flipper sends back: to measure how long an exchange takes."""
        return self._call("ping", bytes(data))[1]

    def info(self):
        """Hardware and firmware, as a dictionary with the names used by the firmware."""
        return self._call("info")[0]

    def rpc_version(self):
        """Version of the remote control protocol, as (major, minor)."""
        return tuple(self._call("version")[0])

    def power_info(self):
        """Everything the firmware says about battery and charger, as text."""
        return self._call("power")[0]

    def battery(self):
        """State of the battery."""
        p = self.power_info()
        return Battery(
            _number(p, "charge_level", "charge.level"), p.get("charge_state", p.get("charge.state")), _number(p, "battery_voltage", "battery.voltage", scale=0.001),
            _number(p, "battery_current", "battery.current"), _number(p, "battery_temp", "battery.temp"), _number(p, "battery_health", "battery.health"),
        )

    def alert(self):
        """Makes the Flipper light up, sound and vibrate, to see which one it is."""
        self._call("alert")

    def start_app(self, name, arguments=""):
        """Starts an app of the menu by its name, or the file of an app by its path."""
        self._call("start", app=str(name), arguments=str(arguments))

    def app_running(self):
        """True while an app is open on the Flipper."""
        return self._call("running")[0]

    def screen(self):
        """What the display shows now: an array of True for the dark points, by rows. Draw it with `plot.heatmap(screen[::-1])`."""
        size, data = self._call("screen")
        return np.frombuffer(data, np.uint8).reshape(size["height"], size["width"]).astype(bool)

    def script(self, file):
        """A script of the project, to be uploaded and run on the Flipper: see `radiolab.experiment`."""
        from .experiment import Script
        return Script(self, file)

    def reconnect(self, timeout=20.0):
        """Opens the connection again after it was lost."""
        try:
            self.disconnect()
        except FlipperError:
            pass
        self._number = bridge.call("flipper.connect", name=self.address, timeout=float(timeout))[0]["flipper"]

    def disconnect(self):
        """Closes the connection. Doing it twice does no harm."""
        self._call("disconnect")

    def __repr__(self):
        return f"<Flipper {self.name}>"


def connect(name=None, timeout=20.0):
    """Connects to the Flipper with this name. Without a name it takes the only one you registered, or lets you choose."""
    return Flipper(bridge.call("flipper.connect", name=getattr(name, "name", name), timeout=float(timeout))[0])
