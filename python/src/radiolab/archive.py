"""Measurements saved in the archive of the app, as arrays.

    from radiolab import archive, stats

    for item in archive.items():
        print(item.id, item.title)
    data = archive.load("session-1")
    print(data.distance, data.rssi.mean())

Every column of a measurement is an attribute; `data.columns` lists them all. RSSI sessions taken
with the scanner also have a `distance` for each value, so that several can be joined and used
with `stats.fit_path_loss`.
"""

import csv
import io
import json
from collections import namedtuple

import numpy as np

from radiolab_host import bridge

__all__ = ["Item", "Data", "items", "load", "join", "save"]

#: `measured` is False for what was computed or simulated. `time` is in seconds since 1970.
Item = namedtuple("Item", "id kind title summary time measured")


class Data:
    """Columns of numbers (NaN for empty cells) or text, all of the same length."""

    def __init__(self, columns, title="", parameters=None, measured=False):
        self.columns = columns
        self.title = title
        #: What was noted with the measurement, such as the address and the distance.
        self.parameters = parameters or {}
        #: False if the values were computed or simulated.
        self.measured = measured

    def __getattr__(self, name):
        columns = self.__dict__.get("columns", {})
        if name in columns:
            return columns[name]
        # rssi is also called rssi_dbm, distance distance_m: the unit may be left out.
        found = [v for k, v in columns.items() if k.rsplit("_", 1)[0] == name]
        if len(found) == 1:
            return found[0]
        raise AttributeError(f"No column {name!r}: there are {', '.join(columns) or 'none'}")

    def __getitem__(self, name):
        return self.columns[name]

    def __len__(self):
        return max((len(v) for v in self.columns.values()), default=0)

    def frame(self):
        """The same columns as a pandas DataFrame."""
        import pandas
        return pandas.DataFrame(self.columns)

    def __repr__(self):
        return f"<Data {self.title!r}: {len(self)} rows, columns {', '.join(self.columns)}>"


def _array(cells):
    try:
        return np.array([float(c) if c.strip() else np.nan for c in cells])
    except ValueError:
        return np.array(cells)


def _columns(text):
    rows = [r for r in csv.reader(io.StringIO(text)) if r]
    if not rows:
        return {}
    return {name: _array([r[i] if i < len(r) else "" for r in rows[1:]]) for i, name in enumerate(rows[0])}


def items():
    """What the archive holds, the most recent first."""
    return sorted((Item(**d) for d in bridge.call("archive.list")[0]), key=lambda i: -i.time)


def load(name):
    """A measurement, by `id` or by title. If several have the same title the most recent is taken."""
    found = next((i for i in items() if name in (i.id, i.title)), None)
    if found is None:
        raise bridge.BridgeError(f"Nothing in the archive is called {name!r}", "not_found")
    d, _ = bridge.call("archive.load", id=found.id)
    parameters = json.loads(d["parameters"] or "{}")
    columns = _columns(d["csv"])
    size = max((len(v) for v in columns.values()), default=0)
    if "distance_m" in parameters and "distance_m" not in columns:
        columns["distance_m"] = np.full(size, float(parameters["distance_m"]))
    return Data(columns, d["title"], parameters, d["measured"])


def join(*measurements):
    """One set of data from several, keeping the columns they have in common."""
    data = [m if isinstance(m, Data) else load(m) for m in measurements]
    if not data:
        raise ValueError("At least one measurement is needed")
    common = [c for c in data[0].columns if all(c in d.columns for d in data)]
    return Data({c: np.concatenate([d.columns[c] for d in data]) for c in common}, " + ".join(d.title for d in data), {}, all(d.measured for d in data))


def save(title, measured, summary="", parameters=None, **columns):
    """Adds a measurement to the archive. `measured` must say whether the values were really received (True) or computed (False)."""
    if not columns:
        raise ValueError("At least one column is needed")
    data = {k: np.asarray(v).ravel() for k, v in columns.items()}
    sizes = {k: len(v) for k, v in data.items()}
    if len(set(sizes.values())) > 1:
        raise ValueError(f"The columns have different lengths: {sizes}")
    out = io.StringIO()
    w = csv.writer(out, lineterminator="\n")
    w.writerow(data)
    for row in zip(*(v.tolist() for v in data.values())):
        w.writerow(["" if isinstance(x, float) and x != x else x for x in row])
    bridge.call("archive.save", out.getvalue().encode(), title=str(title), summary=str(summary), measured=bool(measured), parameters=dict(parameters or {}))
