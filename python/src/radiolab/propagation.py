"""How much of what your Flipper transmits reaches the phone.

The Flipper transmits a Bluetooth beacon of its own, called "RadioLab", at several powers one after
the other, and the phone measures the power it receives:

    from radiolab import flipper, propagation

    with flipper.connect("My Flipper") as device:
        trial = propagation.measure(device, powers=[6, 0, -5, -16.5, -40], seconds=10, distance=0.3)
    print(trial.summary())
    trial.plot_power()
    trial.save()

Three things are kept apart:

* the nominal power is what the chip is asked to transmit, in dBm. Nobody measures it here: antenna and case change it;
* the RSSI is what the phone says it receives. Phones are not measuring instruments: differences are more reliable than the values;
* the number of packets received says nothing about lost ones, because the phone does not listen all the time and nobody counts what is transmitted. Only the changes of the last byte of the beacon are numbered: `updates_heard` of `updates_sent` is known, a loss rate is not.

Consecutive values resemble each other, so that a hundred packets are not a hundred independent
measurements. The regressions therefore use one mean for each step. `simulate` gives computed data
of the same kind, to try the analysis without a Flipper.
"""

import json
import os
import time
from collections import namedtuple

import numpy as np

from radiolab_host import bridge

from . import archive, files, plot, stats
from ._records import Stream
from .ble import _packet
from .experiment import _ENDED, MANUAL_ACTION_REQUIRED, RUNNING, ExperimentError, Script, _iso, library
from .plot import _t

__all__ = ["POWER_LEVELS", "Step", "Trial", "measure", "simulate", "load", "path_loss"]

#: Nominal power in dBm of each position in the table of the Flipper's radio chip. The positions are not dBm.
POWER_LEVELS = {
    0x00: -40.0, 0x01: -20.85, 0x02: -19.75, 0x03: -18.85, 0x04: -17.6, 0x05: -16.5, 0x06: -15.25, 0x07: -14.1,
    0x08: -13.15, 0x09: -12.05, 0x0A: -10.9, 0x0B: -9.9, 0x0C: -8.85, 0x0D: -7.8, 0x0E: -6.9, 0x0F: -5.9,
    0x10: -4.95, 0x11: -4.0, 0x12: -3.15, 0x13: -2.45, 0x14: -1.8, 0x15: -1.3, 0x16: -0.85, 0x17: -0.5,
    0x18: -0.15, 0x19: 0.0, 0x1A: 1.0, 0x1B: 2.0, 0x1C: 3.0, 0x1D: 4.0, 0x1E: 5.0, 0x1F: 6.0,
}

_PROBE = 255
# Seconds: length of the first transmission, silence between two, and how long to wait for the first packet after the probe.
_PROBE_TIME, _PAUSE, _PATIENCE = 4.0, 1.0, 8.0
_MARK = bytes([0xFF, 0xFF, 0xFF, 0x52, 0x4C, 1])

Step = namedtuple("Step", "step power_dbm n missing mean median variance sd effective_n interval mean_power_dbm mean_power_mw updates_heard updates_sent")


def _code(power):
    code = min(POWER_LEVELS, key=lambda c: abs(POWER_LEVELS[c] - power))
    if abs(POWER_LEVELS[code] - power) > 0.5:
        raise ValueError(f"The chip has no level near {power:g} dBm: the levels are {', '.join(f'{v:g}' for v in POWER_LEVELS.values())}")
    return code


def _decode(data, tag):
    """(step, power code, update) of an advertisement of this run, None for any other."""
    at = 0
    while at + 1 < len(data) and data[at]:
        part = data[at + 1:at + 1 + data[at]]
        if len(part) == 11 and part[:6] == _MARK and part[6:8] == tag:
            return part[8], part[9], part[10]
        at += 1 + data[at]
    return None


class Trial:
    """What was received at each power, and how it was measured."""

    def __init__(self, packets, steps, details):
        #: Columns of the packets received: time_s, rssi_dbm (NaN if the phone did not measure it), step, power_dbm, update.
        self.packets = {k: np.asarray(v, dtype=float) for k, v in packets.items()}
        #: Columns of the steps transmitted: step, power_code, power_dbm, updates_sent.
        self.transmitted = {k: np.asarray(v, dtype=float) for k, v in steps.items()}
        #: Identifier, distance, orientation, interval between advertisements, way of listening and so on.
        self.details = details
        #: The run of the script, None for data loaded from a file or simulated.
        self.script = None

    @property
    def id(self):
        return self.details["id"]

    @property
    def measured(self):
        """False if the data were computed by `simulate`."""
        return bool(self.details["measured"])

    @property
    def distance(self):
        """Distance in metres that you declared, None if you did not."""
        return self.details.get("distance_m")

    def rssi(self, step):
        """RSSI of one step in order of arrival, NaN where missing."""
        return self.packets["rssi_dbm"][self.packets["step"] == step]

    def steps(self, confidence=0.95):
        """A `Step` for each power transmitted, in the order of the experiment. The interval of the mean takes the autocorrelation into account."""
        out = []
        sent = self.transmitted
        for step, power, updates in zip(sent["step"], sent["power_dbm"], sent["updates_sent"]):
            values = self.rssi(step)
            good = values[np.isfinite(values)]
            heard = len(np.unique(self.packets["update"][self.packets["step"] == step]))
            n, nan = len(good), float("nan")
            interval = stats.Interval(nan, nan)
            if n > 1:
                interval = stats.mean_interval(good, confidence, autocorrelated=True) if n > 2 and np.ptp(good) > 0 else stats.mean_interval(good, confidence)
            power_dbm = stats.mean_power_dbm(good) if n else nan
            out.append(Step(
                int(step), float(power), n, len(values) - n, float(good.mean()) if n else nan, float(np.median(good)) if n else nan,
                float(good.var(ddof=1)) if n > 1 else nan, float(good.std(ddof=1)) if n > 1 else nan, stats.effective_size(good) if n else 0.0,
                interval, power_dbm, float(stats.dbm_to_mw(power_dbm)) if n else nan, heard, int(updates),
            ))
        return out

    def _means(self):
        found = [s for s in self.steps() if s.n]
        return np.array([s.power_dbm for s in found]), np.array([s.mean for s in found])

    def fit_power(self):
        """Line of the mean RSSI of each step against the nominal power. An ideal chain has slope 1: one dB more transmitted is one dB more received."""
        x, y = self._means()
        if len(np.unique(x)) < 3:
            raise ValueError("Packets from at least three different powers are needed")
        return stats.linear_regression(x, y)

    def summary(self):
        """The steps in a table, with what limits them."""
        d = self.details
        about = [d["id"], "measured" if self.measured else "SIMULATED"]
        if self.distance is not None:
            about.append(f"{self.distance:g} m")
        if d.get("orientation"):
            about.append(d["orientation"])
        lines = [", ".join(about), "nominal   mean      95% interval     sd   packets  independent  without  updates", "    dBm    dBm               dBm     dB                  about     RSSI    heard"]
        for s in self.steps():
            if s.n:
                lines.append(f"{s.power_dbm:7.2f} {s.mean:6.1f}  [{s.interval.low:6.1f}, {s.interval.high:6.1f}] {s.sd:6.1f} {s.n:9d} {s.effective_n:12.0f} {s.missing:8d} {s.updates_heard:4d}/{s.updates_sent}")
            else:
                lines.append(f"{s.power_dbm:7.2f}   nothing received                                      {s.missing:8d} {s.updates_heard:4d}/{s.updates_sent}")
        try:
            fit = self.fit_power()
            lines.append(f"One dB more transmitted: {fit.slope:.2f} dB more received, 95% interval {fit.slope_interval()}")
        except ValueError:
            pass
        if any(s.updates_heard < s.updates_sent for s in self.steps()):
            lines.append("Where some updates were not heard only the stronger packets may have arrived: the mean is then too high.")
        return "\n".join(lines)

    def _title(self, italian, english):
        return _t(italian, english) + ("" if self.measured else _t(" (simulazione)", " (simulated)"))

    def _groups(self):
        """RSSI by nominal power, from the strongest, joining the repetitions."""
        out = {}
        for s in sorted(self.steps(), key=lambda s: -s.power_dbm):
            values = self.rssi(s.step)
            out.setdefault(s.power_dbm, []).append(values[np.isfinite(values)])
        return {p: np.concatenate(v) for p, v in out.items() if sum(map(len, v))}

    def plot_trace(self):
        """RSSI of every packet over time, with the mean of each step."""
        f = plot.Figure(self._title("Potenza ricevuta", "Received power"), _t("Tempo (s)", "Time (s)"), "RSSI (dBm)")
        t, step = self.packets["time_s"], self.packets["step"]
        f.scatter(t, self.packets["rssi_dbm"], label=_t("pacchetti", "packets"), color="amber")
        x, y = [], []
        for s in self.steps():
            if s.n:
                inside = t[step == s.step]
                x += [inside[0], inside[-1], np.nan]
                y += [s.mean, s.mean, np.nan]
        if x:
            f._add("path", np.array(x), np.array(y), _t("media del passo", "mean of the step"), "cyan")
        return f.show()

    def plot_histograms(self, powers=None):
        """Share of the packets at each RSSI, for up to four powers."""
        f = plot.Figure(self._title("Valori ricevuti", "Received values"), "RSSI (dBm)", _t("Frazione dei pacchetti", "Fraction of the packets"))
        for power, values in self._some(powers):
            levels, counts = np.unique(np.round(values), return_counts=True)
            f.step(np.repeat(levels, 2) + np.tile([-0.5, 0.5], len(levels)), np.repeat(counts / len(values), 2), label=f"{power:g} dBm")
        return f.show()

    def plot_density(self, powers=None):
        """Smooth estimate of the distribution, for up to four powers."""
        from scipy.stats import gaussian_kde
        f = plot.Figure(self._title("Densità stimata", "Estimated density"), "RSSI (dBm)", _t("Densità", "Density"))
        for power, values in self._some(powers):
            if len(values) > 2 and np.ptp(values) > 0:
                x = np.linspace(values.min() - 5, values.max() + 5, 300)
                f.line(x, gaussian_kde(values)(x), label=f"{power:g} dBm")
        if not f._series:
            raise ValueError("The values at each power do not vary: there is no density to estimate")
        return f.show()

    def _some(self, powers):
        groups = self._groups()
        chosen = list(groups) if powers is None else [p for p in groups if any(abs(p - q) <= 0.5 for q in powers)]
        if not chosen:
            raise ValueError("Nothing was received at these powers")
        if len(chosen) > 4:  # More than four curves cannot be told apart.
            chosen = [chosen[i] for i in np.linspace(0, len(chosen) - 1, 4).round().astype(int)]
        return [(p, groups[p]) for p in chosen]

    def plot_boxes(self):
        """Median, quartiles and extremes of the RSSI at each nominal power."""
        groups = self._groups()
        return plot.boxes(list(groups.values()), positions=list(groups), title=self._title("RSSI a ogni potenza", "RSSI at each power"), xlabel=_t("Potenza nominale (dBm)", "Nominal power (dBm)"), ylabel="RSSI (dBm)")

    def plot_power(self):
        """Mean RSSI of each step against the nominal power, with the line and its 95% bands."""
        return plot.regression(self.fit_power(), title=self._title("Trasmesso e ricevuto", "Transmitted and received"), xlabel=_t("Potenza nominale (dBm)", "Nominal power (dBm)"), ylabel=_t("RSSI medio (dBm)", "Mean RSSI (dBm)"))

    def plot_uncertainty(self):
        """95% interval of the mean of each step, with the autocorrelation taken into account."""
        f = plot.Figure(self._title("Incertezza della media", "Uncertainty of the mean"), _t("Potenza nominale (dBm)", "Nominal power (dBm)"), "RSSI (dBm)")
        found = [s for s in self.steps() if s.n > 1]
        if not found:
            raise ValueError("No step has at least two values")
        x, y = [], []
        for s in found:
            x += [s.power_dbm, s.power_dbm, np.nan]
            y += [s.interval.low, s.interval.high, np.nan]
        f._add("path", np.array(x), np.array(y), _t("intervallo al 95%", "95% interval"), "cyan")
        return f.scatter([s.power_dbm for s in found], [s.mean for s in found], label=_t("media", "mean"), color="amber").show()

    def plot_residuals(self):
        """What the line of `fit_power` leaves unexplained."""
        return plot.residuals(self.fit_power(), title=self._title("Residui", "Residuals"), xlabel=_t("RSSI previsto (dBm)", "Expected RSSI (dBm)"), ylabel=_t("Residuo (dB)", "Residual (dB)"))

    def plot_autocorrelation(self, power=None):
        """How much consecutive values resemble each other, in the step with most packets or at a power."""
        found = [s for s in self.steps() if s.n > 10 and (power is None or abs(s.power_dbm - power) <= 0.5)]
        if not found:
            raise ValueError("No step has more than ten values")
        s = max(found, key=lambda s: s.n)
        values = self.rssi(s.step)
        return plot.autocorrelation(values[np.isfinite(values)], min(50, s.n // 2), title=self._title(f"Autocorrelazione a {s.power_dbm:g} dBm", f"Autocorrelation at {s.power_dbm:g} dBm"), xlabel=_t("Ritardo (pacchetti)", "Lag (packets)"))

    def save(self, folder=None, to_archive=True):
        """Writes the whole experiment in the project, by default in `results/<id>`, and returns the folder. With `to_archive` the packets also go to the archive of the app."""
        folder = folder or os.path.join("results", self.id)
        os.makedirs(folder, exist_ok=True)
        if self.script is not None:
            self.script.save(folder)
        files.save_csv(os.path.join(folder, "packets.csv"), **self.packets)
        files.save_csv(os.path.join(folder, "steps.csv"), **self.transmitted)
        files.save_json(os.path.join(folder, "propagation.json"), self.details)
        if to_archive and bridge.available():
            archive.save(f"Propagation {self.id}", self.measured, self.summary(), self.details, distance_m=np.full(len(self.packets["time_s"]), np.nan if self.distance is None else self.distance), **self.packets)
        return folder

    def __repr__(self):
        return f"<Trial {self.id}{'' if self.measured else ', simulated'}: {len(self.packets['time_s'])} packets, {len(self.transmitted['step'])} steps>"


def _plan(powers, repeats, order, seed):
    codes = [_code(float(p)) for p in np.atleast_1d(powers)]
    if not codes:
        raise ValueError("At least one power is needed")
    if order not in ("random", "given"):
        raise ValueError('order must be "random" or "given"')
    rng = np.random.default_rng(seed)
    # Every repetition has all the powers: a slow change of the room weighs on all of them alike.
    plan = [int(c) for _ in range(int(repeats)) for c in (rng.permutation(codes) if order == "random" else codes)]
    if len(plan) > 200:
        raise ValueError(f"{len(plan)} steps are too many: at most 200")
    return plan


def measure(device, powers=(6, 0, -5, -16.5, -40), seconds=10.0, repeats=1, distance=None, orientation="", note="", interval=100, order="random", seed=0, mode="auto", live=True, file=None):
    """Runs the experiment and returns a `Trial`. The script stops by itself at the end.

    `powers` are nominal levels in dBm, see `POWER_LEVELS`; each lasts `seconds` and is transmitted `repeats` times.
    `distance` in metres, `orientation` and `note` are yours to declare: the phone cannot measure them.
    `interval` is the time in milliseconds between two advertisements, from 20 to 235.

    Some phones or firmwares may not receive the beacon while they are connected to the Flipper. `mode` "together" stays
    connected, "separate" disconnects while listening, "auto" tries the first and falls back on the second.
    `live` draws the values as they arrive. `file` is your own version of the script `propagation.js`."""
    if mode not in ("auto", "together", "separate"):
        raise ValueError('mode must be "auto", "together" or "separate"')
    if not 20 <= int(interval) <= 235:
        raise ValueError("The interval must be between 20 and 235 ms")
    if distance is not None and not float(distance) > 0:
        raise ValueError("The distance must be positive, in metres")
    if not float(seconds) >= 1:
        raise ValueError("Each power needs at least one second")
    plan = _plan(powers, repeats, order, seed)
    details = {
        "schema": 1, "measured": True, "distance_m": None if distance is None else float(distance), "orientation": str(orientation), "note": str(note),
        "seconds": float(seconds), "repeats": int(repeats), "interval_ms": int(interval), "order": order, "seed": seed,
        "origin": {"rssi_dbm": "measured", "power_dbm": "declared", "distance_m": "entered manually", "orientation": "entered manually"},
    }
    for way in (["together", "separate"] if mode == "auto" else [mode]):
        trial = _attempt(device, plan, dict(details, mode=way), live, file)
        if trial is not None:
            return trial
    raise ExperimentError("The phone has not heard the beacon. Bring the Flipper nearer and check on its display that the script is running", "not_heard")


def _attempt(device, plan, details, live, file):
    script = Script(device, file) if file is not None else Script(device, source=library("propagation.js"), name="propagation.js")
    tag = os.urandom(2)
    script.configure(
        powers=plan, seconds=details["seconds"], pause=_PAUSE, probe=_PROBE_TIME, interval=details["interval_ms"], tag=list(tag),
        # Marked as chosen by hand and not by a manufacturer at both ends: phone and Flipper write addresses in opposite orders.
        address=[0x02, 0x52, 0x4C, *os.urandom(2), 0x02],
    )
    script.upload()
    total = _PROBE_TIME + _PAUSE + len(plan) * (details["seconds"] + _PAUSE)
    rows = []
    first = None
    view = plot.live(_t("Potenza ricevuta", "Received power"), _t("Tempo (s)", "Time (s)"), "RSSI (dBm)", scatter=True, every=0.5) if live else None
    stream = Stream(bridge.call("ble.listen", addresses=None)[0], _packet)
    try:
        by_hand = script.run(timeout=total * 1.5 + 60) == MANUAL_ACTION_REQUIRED
        if details["mode"] == "separate":
            device.disconnect()
        away = details["mode"] == "separate"
        patience = time.monotonic() + _PROBE_TIME + (180 if by_hand else _PATIENCE)
        ask = None
        while script.state not in _ENDED:
            for p in stream.read(0.5):
                found = _decode(p.data, tag)
                if found is None:
                    continue
                if first is None:
                    first = p.time
                    ask = time.monotonic() + total
                rows.append((p.time - first, p.rssi, *found))
                if view is not None:
                    view.add(rows[-1][0], p.rssi, f"{POWER_LEVELS[found[1]]:g} dBm" if len(set(plan)) <= 4 else "")
            if stream.ended is not None:
                raise bridge.BridgeError(f"Listening stopped: {stream.ended}", "not_ready")
            now = time.monotonic()
            if first is None and now > patience:
                if away:
                    device.reconnect()
                script.cancel()
                script.clean()
                return None
            # Questions to the Flipper only when it should have finished: they use the same radio.
            if ask is not None and now > ask:
                if away:
                    device.reconnect()
                    away = False
                script.status()
                ask = now + 2
    except BaseException:
        if script.state == RUNNING:
            try:
                script.cancel(patience=0)
            except Exception:
                pass  # The script ends by itself.
        raise
    finally:
        stream.close()
        if view is not None and rows:
            view.show()
    if script.state != "COMPLETED":
        raise ExperimentError(f"The script ended as {script.state}: {script.history[-1][2] or 'it gave no reason'}", "failed")
    sent = script.results()
    codes = np.asarray(sent.power_code, dtype=int)
    details.update(id=script.id, started=_iso(first), flipper=device.name, packets_dropped_by_the_program=stream.lost)
    kept = [r for r in rows if r[2] != _PROBE]
    trial = Trial(
        {"time_s": [r[0] for r in kept], "rssi_dbm": [r[1] for r in kept], "step": [r[2] for r in kept], "power_dbm": [POWER_LEVELS[r[3]] for r in kept], "update": [r[4] for r in kept]},
        {"step": sent.step, "power_code": codes, "power_dbm": [POWER_LEVELS[c] for c in codes], "updates_sent": sent.updates},
        details,
    )
    trial.script = script
    return trial


def simulate(powers=(6, 0, -5, -16.5, -40), seconds=10.0, repeats=1, distance=1.0, exponent=2.0, loss_at_1m=45.0, sigma=2.0, memory=0.8, sensitivity=-95.0, interval=100, order="random", seed=0):
    """A `Trial` computed by the phone: nothing is transmitted. RSSI = power − loss at 1 m − 10·n·log₁₀(d) + fluctuations.

    `sigma` is the size of the fluctuations in dB and `memory` how much of each passes to the next packet. Below `sensitivity` packets are not heard."""
    rng = np.random.default_rng(seed)
    plan = _plan(powers, repeats, order, seed)
    n = max(1, int(float(seconds) * 1000 / (interval + 10) * 0.6))  # The phone listens only part of the time.
    columns = {"time_s": [], "rssi_dbm": [], "step": [], "power_dbm": [], "update": []}
    noise = 0.0
    for step, code in enumerate(plan):
        times = np.sort(rng.uniform(0, seconds, n))
        for t in times:
            noise = memory * noise + np.sqrt(1 - memory ** 2) * rng.normal(0, sigma)
            rssi = POWER_LEVELS[code] - loss_at_1m - 10 * exponent * np.log10(distance) + noise
            if rssi + rng.normal(0, 1) < sensitivity:
                continue
            for name, value in zip(columns, (step * (seconds + 1) + t, np.round(rssi), step, POWER_LEVELS[code], int(t))):
                columns[name].append(value)
    details = {
        "schema": 1, "id": f"simulated-{seed}", "measured": False, "distance_m": float(distance), "orientation": "", "note": "",
        "seconds": float(seconds), "repeats": int(repeats), "interval_ms": int(interval), "order": order, "seed": seed, "mode": "simulated",
        "model": {"exponent": exponent, "loss_at_1m_db": loss_at_1m, "sigma_db": sigma, "memory": memory, "sensitivity_dbm": sensitivity},
        "origin": {k: "simulated" for k in ("rssi_dbm", "power_dbm", "distance_m")},
    }
    return Trial(columns, {"step": np.arange(len(plan)), "power_code": plan, "power_dbm": [POWER_LEVELS[c] for c in plan], "updates_sent": np.full(len(plan), int(np.ceil(seconds)))}, details)


def load(folder):
    """A `Trial` saved in the project."""
    with open(os.path.join(folder, "propagation.json"), encoding="utf-8") as f:
        details = json.load(f)
    return Trial(files.load_csv(os.path.join(folder, "packets.csv")), files.load_csv(os.path.join(folder, "steps.csv")), details)


def path_loss(*trials):
    """How the received power falls with the distance, from trials at different distances: a `stats.PathLoss`.

    Of each step it uses the mean RSSI minus the nominal power. At least three different distances are advisable."""
    x, y = [], []
    for t in trials:
        if t.distance is None:
            raise ValueError(f"The trial {t.id} has no distance")
        power, mean = t._means()
        x += [t.distance] * len(power)
        y += list(mean - power)
    if len(set(x)) < 2:
        raise ValueError("Trials at different distances are needed")
    return stats.fit_path_loss(x, y)
