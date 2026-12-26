"""Sub-GHz recordings made by the Flipper Zero, and synthetic teaching protocols.

A RAW `.sub` file holds the durations of the pulses already demodulated by the
CC1101 chip: positive while the carrier was present, negative while it was not,
in microseconds. It is not a recording of the radio wave: there are no IQ
samples, no spectrum, no phase and no power in it.

Files are only read. Nothing in this module writes `.sub` files or transmits.
"""

import os
from collections import namedtuple

import numpy as np

from radiolab_host import bridge

__all__ = ["Recording", "Cluster", "Protocol", "Field", "Message", "load", "parse", "cluster", "protocols", "synthesize", "decode"]

Cluster = namedtuple("Cluster", "center sd count low high")
Field = namedtuple("Field", "name bits unit low high default")
Protocol = namedtuple("Protocol", "key title coding time_unit fields")
Message = namedtuple("Message", "valid values bits start")


class Recording:
    """Durations in microseconds: positive with the carrier present, negative without."""

    def __init__(self, durations, name="", frequency=None, preset=None, warnings=(), synthetic=False):
        self.durations = np.asarray(durations, dtype=float)
        self.name = name
        #: Carrier frequency in hertz, as declared by the file.
        self.frequency = frequency
        self.preset = preset
        self.warnings = list(warnings)
        #: True when computed by the phone and not recorded.
        self.synthetic = synthetic

    @property
    def pulses(self):
        """Durations with the carrier present."""
        return self.durations[self.durations > 0]

    @property
    def gaps(self):
        """Durations without the carrier, as positive numbers."""
        return -self.durations[self.durations < 0]

    @property
    def total(self):
        """Total duration in seconds."""
        return float(np.sum(np.abs(self.durations))) / 1e6

    def levels(self):
        """(times in µs, 0 or 1): the value holds until the next time."""
        t = np.concatenate([[0.0], np.cumsum(np.abs(self.durations))])
        level = np.append(self.durations > 0, False).astype(float)
        return t, level

    def sampled(self, step=50.0):
        """The on-off signal sampled every `step` microseconds, for example for an autocorrelation."""
        ends = np.cumsum(np.abs(self.durations))
        if len(ends) == 0:
            return np.array([])
        t = (np.arange(int(ends[-1] / step)) + 0.5) * step
        return (self.durations > 0)[np.minimum(np.searchsorted(ends, t, "right"), len(ends) - 1)].astype(float)

    def bursts(self, gap=5000.0, minimum=8):
        """Pieces separated by gaps longer than `gap` microseconds, with at least `minimum` durations."""
        cuts = np.flatnonzero(self.durations < -gap)
        found, start = [], 0
        for c in [*cuts, len(self.durations)]:
            if c - start >= minimum:
                found.append(Recording(self.durations[start:c], self.name, self.frequency, self.preset, synthetic=self.synthetic))
            start = c + 1
        return found

    def __len__(self):
        return len(self.durations)

    def __repr__(self):
        kind = "synthetic" if self.synthetic else "recorded"
        at = f", {self.frequency / 1e6:g} MHz" if self.frequency else ""
        return f"<Recording {self.name or kind}, {len(self)} durations, {self.total:.3g} s{at}>"


def _floats(blob):
    return np.frombuffer(blob, dtype="<f8")


def parse(text, name=""):
    """Reads the content of a RAW .sub file."""
    info, blob = bridge.call("subghz.parse", text=text)
    return Recording(_floats(blob), name, info["frequency"], info["preset"], info["warnings"])


def load(path):
    """Reads a RAW .sub file of the project."""
    with open(path, encoding="utf-8", errors="replace") as f:
        return parse(f.read(), os.path.basename(path))


def cluster(durations, groups=None):
    """Groups durations around their typical values, from the shortest. The number is chosen from the data if not given."""
    a = np.abs(np.asarray(durations, dtype=float))
    a = a[np.isfinite(a) & (a > 0)]
    if len(a) < 2:
        raise ValueError("At least two durations are needed")
    found, _ = bridge.call("subghz.cluster", a.astype("<f8").tobytes(), groups=groups)
    return [Cluster(**c) for c in found]


def protocols():
    """The teaching protocols, invented for RadioLab: they match no commercial product."""
    found, _ = bridge.call("subghz.protocols")
    return {p["key"]: Protocol(p["key"], p["title"], p["coding"], p["time_unit"], [Field(**f) for f in p["fields"]]) for p in found}


def synthesize(protocol, values=None, jitter=15.0, clock_error=0.0, glitches=0.0, noise=True, seed=1):
    """Pulses a sensor with one of the teaching protocols would produce. Computed, never transmitted.

    `values` maps field names to physical values; the others keep their default. `jitter` is the
    standard deviation of each edge in microseconds, `clock_error` a percentage, `glitches` the
    probability that a pulse is split, `noise` the random pulses before and after the message.
    """
    _, blob = bridge.call(
        "subghz.synthesize", protocol=protocol, values={k: float(v) for k, v in (values or {}).items()},
        jitter=float(jitter), clock_error=float(clock_error), glitches=float(glitches), noise=bool(noise), seed=int(seed),
    )
    return Recording(_floats(blob), protocol, synthetic=True)


def decode(recording, protocol):
    """Messages of a teaching protocol found in a recording, each with its fields and whether the check is right."""
    d = recording.durations if isinstance(recording, Recording) else np.asarray(recording, dtype=float)
    found, _ = bridge.call("subghz.decode", d.astype("<f8").tobytes(), protocol=protocol)
    return [Message(m["valid"], m["values"], np.array(m["bits"], dtype=int), m["start"]) for m in found]
