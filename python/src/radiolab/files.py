"""Data files of the current project. Paths are relative to it."""

import csv
import json
import os
from datetime import datetime

import numpy as np

__all__ = ["path", "result", "save_csv", "load_csv", "save_json", "load_json"]


def path(*parts):
    """Absolute path inside the project."""
    return os.path.join(os.getcwd(), *parts)


def result(name, timestamp=False):
    """Path in the project's `results` folder, created if missing. With `timestamp` earlier results are never overwritten."""
    os.makedirs("results", exist_ok=True)
    if timestamp:
        stem, extension = os.path.splitext(name)
        name = f"{stem}-{datetime.now():%Y%m%d-%H%M%S}{extension}"
    return os.path.join("results", name)


def save_csv(name, /, **columns):
    """Writes columns of equal length: files.save_csv("results/rssi.csv", time_s=t, rssi_dbm=r). NaN is left empty."""
    if not columns:
        raise ValueError("At least one column is needed")
    data = {k: np.asarray(v).ravel() for k, v in columns.items()}
    sizes = {k: len(v) for k, v in data.items()}
    if len(set(sizes.values())) > 1:
        raise ValueError(f"The columns have different lengths: {sizes}")
    if os.path.dirname(name):
        os.makedirs(os.path.dirname(name), exist_ok=True)
    with open(name, "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(data)
        for row in zip(*(v.tolist() for v in data.values())):
            w.writerow(["" if isinstance(x, float) and x != x else x for x in row])
    return name


def load_csv(name):
    """Columns as a dictionary of arrays. Numbers become floats, with NaN for empty cells; the rest stays text."""
    with open(name, newline="", encoding="utf-8-sig") as f:
        rows = list(csv.reader(f))
    if not rows:
        raise ValueError("The file is empty")
    header, body = rows[0], [r for r in rows[1:] if r]
    out = {}
    for i, column in enumerate(header):
        cells = [r[i] if i < len(r) else "" for r in body]
        try:
            out[column] = np.array([float(c) if c.strip() else np.nan for c in cells])
        except ValueError:
            out[column] = np.array(cells)
    return out


def _plain(value):
    if isinstance(value, np.ndarray):
        return value.tolist()
    if isinstance(value, np.generic):
        return value.item()
    raise TypeError(f"{type(value).__name__} cannot be written as JSON")


def save_json(name, value):
    """Writes dictionaries, lists, numbers and arrays as JSON."""
    if os.path.dirname(name):
        os.makedirs(os.path.dirname(name), exist_ok=True)
    with open(name, "w", encoding="utf-8") as f:
        json.dump(value, f, ensure_ascii=False, indent=2, default=_plain)
    return name


def load_json(name):
    """Reads a JSON file."""
    with open(name, encoding="utf-8") as f:
        return json.load(f)
