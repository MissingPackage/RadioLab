"""Everything needed to understand and repeat an experiment, in one folder. Public names are in `radiolab.experiment`."""

import hashlib
import math
import os
import re
import shutil
import sys
import time
import zipfile
from datetime import datetime

import numpy as np

from radiolab_host import bridge, inspection

from . import files

ORIGINS = ("measured", "simulated", "computed", "declared", "entered")
SCHEMA = 1
_DESCRIPTION = "experiment.json"
_SOURCES = (".py", ".ipynb", ".js", ".json", ".md", ".txt")
_MAX_SOURCES = 20_000_000


def _origin(value):
    if value not in ORIGINS:
        raise ValueError(f"origin must be one of {', '.join(ORIGINS)}")
    return value


def _file_name(name):
    name = str(name).strip()
    if not name or name.startswith(".") or re.search(r'[/\\:*?"<>|\x00-\x1f]', name):
        raise ValueError(f"This name cannot be used for a file: {name!r}")
    return name


def _digest(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def _now():
    return datetime.now().astimezone().isoformat(timespec="milliseconds")


def _tidy(value):
    """The value as JSON can hold it. What JSON does not know becomes text, and numbers that are not finite become null."""
    if isinstance(value, np.ndarray):
        value = value.tolist()
    elif isinstance(value, np.generic):
        value = value.item()
    if isinstance(value, dict):
        return {str(k): _tidy(v) for k, v in value.items()}
    if isinstance(value, (list, tuple, set, range)):
        return [_tidy(v) for v in value]
    if isinstance(value, float):
        return value if math.isfinite(value) else None
    return value if value is None or isinstance(value, (bool, int, str)) else repr(value)


def environment():
    """Versions of what computes, and of the phone if the app is there."""
    from . import __version__
    wanted = {"numpy", "scipy", "pandas", "matplotlib", "sympy"}
    return {
        "radiolab": __version__,
        "python": sys.version.split()[0],
        "packages": {p["name"].lower(): p["version"] for p in inspection.packages() if p["name"].lower() in wanted},
        **bridge.settings.get("phone", {}),
    }


class Record:
    """An experiment written to a folder while it runs. Use it in a `with` block, which writes the description at the end, also after an error."""

    def __init__(self, name, seed=None, folder=None, **parameters):
        self.name = _file_name(name)
        #: Identifier, with the time of the start: two runs never share a folder.
        self.id = f"{datetime.now():%Y%m%d-%H%M%S}-{self.name}"
        base = os.path.join(folder or "results", self.id)
        self.folder, again = base, 1
        while os.path.exists(self.folder):
            again += 1
            self.folder = f"{base}-{again}"
        self.id = os.path.basename(self.folder)
        os.makedirs(self.folder)
        #: The seed of `rng`. If none was given it is drawn at random, and saved all the same.
        self.seed = int(np.random.SeedSequence().entropy % 2 ** 32) if seed is None else int(seed)
        #: Random numbers that a second run with the same seed will find again.
        self.rng = np.random.default_rng(self.seed)
        self.parameters = dict(parameters)
        self.state = "RUNNING"
        self._values, self._files, self._notes, self._devices = [], [], [], []
        self._environment = environment()
        self._started, self._clock, self._seconds, self._error = _now(), time.monotonic(), None, None
        self._copy_sources()
        self._write()

    def __enter__(self):
        return self

    def __exit__(self, kind, value, trace):
        self.state = "COMPLETED" if kind is None else "CANCELLED" if issubclass(kind, KeyboardInterrupt) else "FAILED"
        self._error = None if kind is None else f"{kind.__name__}: {value}"
        self._seconds = time.monotonic() - self._clock
        self._write()

    def _path(self, *parts):
        path = os.path.join(self.folder, *parts)
        if os.path.exists(path):
            raise FileExistsError(f"{os.path.join(*parts)} is already in this experiment: what was recorded is never overwritten, choose another name")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        return path

    def _add(self, path, origin, **more):
        self._files.append({"path": os.path.relpath(path, self.folder).replace(os.sep, "/"), "origin": origin, "bytes": os.path.getsize(path), "sha256": _digest(path), **more})
        self._write()
        return path

    def _copy_sources(self):
        """The programs of the project as they are now: they may change after the experiment."""
        total = 0
        for here, folders, names in os.walk("."):
            folders[:] = sorted(f for f in folders if not f.startswith((".", "__")) and os.path.join(here, f) != os.path.join(".", "results"))
            for name in sorted(names):
                source = os.path.join(here, name)
                if name.startswith(".") or not name.lower().endswith(_SOURCES):
                    continue
                total += os.path.getsize(source)
                if total > _MAX_SOURCES:
                    self._notes.append({"time": _now(), "text": "The project is large: not all its programs were copied."})
                    return
                path = os.path.join(self.folder, "source", os.path.relpath(source, "."))
                os.makedirs(os.path.dirname(path), exist_ok=True)
                shutil.copyfile(source, path)
                self._files.append({"path": os.path.relpath(path, self.folder).replace(os.sep, "/"), "origin": "entered", "bytes": os.path.getsize(path), "sha256": _digest(path)})

    def value(self, name, value, unit="", origin="computed"):
        """Notes a single number or text with its unit and its origin: "measured", "simulated", "computed", "declared" by a device or "entered" by you. Returns the value."""
        self._values.append({"name": str(name), "value": value, "unit": str(unit), "origin": _origin(origin)})
        self._write()
        return value

    def data(self, name, origin, units=None, **columns):
        """Writes columns of equal length to `data/<name>.csv`. `units` gives the unit of each column. A name can be used once: results computed from raw data need another."""
        _origin(origin)
        unknown = set(units or {}) - set(columns)
        if unknown:
            raise ValueError(f"There is no column named {', '.join(sorted(unknown))}")
        path = self._path("data", _file_name(name) + ".csv")
        files.save_csv(path, **columns)
        return self._add(path, origin, units=dict(units or {}), rows=len(np.ravel(next(iter(columns.values())))))

    def figure(self, figure, name=None):
        """Draws a figure of `radiolab.plot` to `figures/<name>.svg`."""
        svg = figure.svg()
        path = self._path("figures", _file_name(name or re.sub(r"[^\w -]+", "_", figure.title) or f"figure-{len(self._files) + 1}") + ".svg")
        with open(path, "w", encoding="utf-8") as f:
            f.write(svg)
        return self._add(path, "computed")

    def file(self, path, origin="entered"):
        """Copies an input file, such as a recording, to `inputs`."""
        _origin(origin)
        target = self._path("inputs", _file_name(os.path.basename(path)))
        shutil.copyfile(path, target)
        return self._add(target, origin)

    def device(self, description):
        """Keeps what a device says about itself, for example `flipper.connect().info()`. Names, addresses and serial numbers are left out."""
        private = ("name", "uid", "serial", "address", "mac", "otp")
        self._devices.append({str(k): str(v) for k, v in dict(description).items() if not any(p in str(k).lower() for p in private)})
        self._write()

    def note(self, text):
        """Adds a line of text with the time."""
        self._notes.append({"time": _now(), "text": str(text)})
        self._write()

    def describe(self):
        """What is written to `experiment.json`."""
        return {
            "schema": SCHEMA, "id": self.id, "name": self.name, "state": self.state, "error": self._error, "started": self._started, "seconds": self._seconds,
            "seed": self.seed, "parameters": self.parameters, "values": self._values, "devices": self._devices, "notes": self._notes,
            "environment": self._environment, "files": self._files,
        }

    def _write(self):
        # Written at every step: if Android closes the app, what was done so far is still described.
        path = os.path.join(self.folder, _DESCRIPTION)
        files.save_json(path + ".new", _tidy(self.describe()))
        os.replace(path + ".new", path)

    def bundle(self):
        """Packs the folder in a ZIP file next to it, to be exported or imported in another RadioLab. Returns its path."""
        return _pack(self.folder)

    def __repr__(self):
        return f"<Record {self.id}, {self.state}, {len(self._files)} files>"


def _pack(folder):
    path = folder.rstrip("/\\") + ".zip"
    with zipfile.ZipFile(path + ".new", "w", zipfile.ZIP_DEFLATED) as z:
        for here, _, names in os.walk(folder):
            for name in sorted(names):
                full = os.path.join(here, name)
                z.write(full, os.path.join(os.path.basename(folder), os.path.relpath(full, folder)))
    os.replace(path + ".new", path)
    return path


def record(name, seed=None, folder=None, **parameters):
    """Starts an experiment that keeps everything: a copy of the programs, parameters, seed, versions, data with their origin, figures and times.

    with experiment.record("noise", seed=42, snr_db=10) as run:
        x = signals.awgn(tone, run.parameters["snr_db"], seed=run.seed)
        run.data("received", "simulated", time=x.time, amplitude=x.samples, units={"time": "s"})
        run.value("mean", x.samples.mean())

    The folder is `results/<time>-<name>`."""
    return Record(name, seed, folder, **parameters)


class Saved:
    """An experiment read from its folder: `parameters`, `values`, `data(name)` and `altered()`."""

    def __init__(self, folder):
        self.folder = folder
        self.description = files.load_json(os.path.join(folder, _DESCRIPTION))
        self.id = self.description["id"]
        self.state = self.description["state"]
        self.seed = self.description.get("seed")
        self.parameters = self.description.get("parameters", {})
        self.values = {v["name"]: v["value"] for v in self.description.get("values", [])}

    def data(self, name):
        """The columns written with `Record.data`, as arrays."""
        return files.load_csv(os.path.join(self.folder, "data", _file_name(name) + ".csv"))

    def altered(self):
        """Files that are missing or no longer the same as when they were recorded: an empty list means that nothing has changed."""
        found = []
        for f in self.description.get("files", []):
            path = os.path.join(self.folder, *f["path"].split("/"))
            if not os.path.isfile(path) or _digest(path) != f["sha256"]:
                found.append(f["path"])
        return found

    def __repr__(self):
        return f"<Saved {self.id}, {self.state}>"


def load(folder):
    """Reads an experiment written by `record`, from its folder."""
    return Saved(folder)


def saved(folder="results"):
    """The folders of the experiments in the project, the latest first."""
    if not os.path.isdir(folder):
        return []
    return sorted((os.path.join(folder, n) for n in os.listdir(folder) if os.path.isfile(os.path.join(folder, n, _DESCRIPTION))), reverse=True)
