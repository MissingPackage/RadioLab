"""Experiments made of two programs: one in Python on the phone and a script on your Flipper.

    from radiolab import flipper, plot

    with flipper.connect("My Flipper") as device:
        logger = device.script("temperature_logger.js")
        logger.configure(duration=30, interval=1)
        logger.upload()
        logger.run()
        results = logger.results()
        plot.line(results.time_s, results.temperature_c)
        logger.save()

The script loads `radiolab.js`, which the app uploads next to it. It gives the script the
parameters, tells the phone how the script is doing and writes the rows of the results:

    let lab = load(__dirname + "/radiolab.js", {});
    let config = lab.begin({ duration: 30, interval: 1 }, ["time_s", "value"]);
    while (lab.running()) {
        lab.record([lab.time, 42]);
        lab.wait(config.interval);
    }
    lab.end();

Every run has its own identifier and its own folders on the Flipper, so nothing is overwritten:
the script goes to `/ext/apps/Scripts/RadioLab/runs/<id>`, what it writes to
`/ext/apps_data/radiolab/<id>`. `clean` deletes both.

A run goes through these states: CREATED, UPLOADING, READY, RUNNING and then COMPLETED, FAILED or
CANCELLED. MANUAL_ACTION_REQUIRED means that the firmware does not let the phone start scripts:
start it by hand on the Flipper, and the experiment goes on from there.

The state comes from a file written by the script, not from the Flipper itself: a script that stops
with an error says nothing, and is taken as failed after `silence` seconds without news. Its display
is then kept in `display`.

An experiment in Python alone, or one that puts several measurements together, is kept by `record`:
a folder with the programs, the parameters, the seed, the versions, and data that say whether they
were measured, simulated, computed, declared by a device or entered by hand.
"""

import json
import os
import re
import time
from datetime import datetime, timezone

import numpy as np

from radiolab_host import bridge

from ._record import Record, Saved, environment, load, record, saved
from .archive import Data, _columns

__all__ = ["CREATED", "UPLOADING", "READY", "RUNNING", "COMPLETED", "FAILED", "CANCELLED", "MANUAL_ACTION_REQUIRED", "ExperimentError", "Results", "Script", "runs", "recover",
           "Record", "Saved", "record", "load", "saved", "environment"]

CREATED = "CREATED"
UPLOADING = "UPLOADING"
READY = "READY"
RUNNING = "RUNNING"
COMPLETED = "COMPLETED"
FAILED = "FAILED"
CANCELLED = "CANCELLED"
MANUAL_ACTION_REQUIRED = "MANUAL_ACTION_REQUIRED"

#: Version of the files exchanged with the script.
SCHEMA = 1
_SCRIPTS = "/ext/apps/Scripts/RadioLab/runs"
_DATA = "/ext/apps_data/radiolab"
_LIBRARY = "radiolab.js"
_ENDED = (COMPLETED, FAILED, CANCELLED)


class ExperimentError(bridge.BridgeError):
    """The experiment could not go on. `code` is stable: "script", "no_library", "state", "failed", "no_results", "not_heard"."""


class Results(Data):
    """What the script has recorded: every column is an attribute, as in the measurements of `archive`."""

    def __init__(self, columns, script_id, state, parameters, seconds, message="", raw=b""):
        super().__init__(columns, script_id, parameters, True)
        self.id = script_id
        #: State of the run when the results were read: RUNNING or FAILED mean that they are partial.
        self.state = state
        #: Duration told by the script: the sum of its waits, a little less than the true time.
        self.seconds = seconds
        #: Why the script failed, if it said so.
        self.message = message
        #: The CSV file, byte by byte as on the Flipper.
        self.raw = raw

    @property
    def complete(self):
        """True if the script reached its end."""
        return self.state == COMPLETED

    def __repr__(self):
        return f"<Results of {self.id}, {self.state}: {len(self)} rows, columns {', '.join(self.columns) or 'none'}>"


def _new_id():
    return f"{datetime.now():%Y%m%d-%H%M%S}-{os.urandom(2).hex()}"


def _literal(value, name):
    """A value written in JavaScript."""
    if isinstance(value, np.generic):
        value = value.item()
    if value is None:
        return "undefined"
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, (int, float)):
        if value != value or value in (float("inf"), float("-inf")):
            raise ValueError(f"{name} is not a finite number")
        return repr(value)
    if isinstance(value, str):
        if any(ord(c) < 32 for c in value):
            raise ValueError(f"{name} may not contain line breaks or control characters")
        return '"' + value.replace("\\", "\\\\").replace('"', '\\"') + '"'
    if isinstance(value, (list, tuple, np.ndarray, bytes)):
        return "[" + ", ".join(_literal(v, name) for v in value) + "]"
    raise TypeError(f"{name}: a script accepts numbers, texts, True, False, None and lists of them, not {type(value).__name__}")


def _parse_status(data, run=None):
    """The status file, None if the script is halfway through writing it."""
    try:
        status = json.loads(data.decode("utf-8", "replace"))
    except ValueError:
        return None
    if not isinstance(status, dict) or "state" not in status:
        return None
    if status.get("schema") != SCHEMA:
        raise ExperimentError(f"The script writes version {status.get('schema')} of the status file, this app reads version {SCHEMA}", "script")
    return None if run is not None and status.get("id") != run else status


class Script:
    """A script for the Flipper and its latest run. `flipper.Flipper.script` creates it."""

    def __init__(self, device, file=None, source=None, name=None):
        self.device = device
        if source is None:
            with open(file, encoding="utf-8") as f:
                source = f.read()
        #: Name of the script, without folders.
        self.name = os.path.basename(name or file or "script.js")
        if not re.fullmatch(r"[\w.-]+\.js", self.name, re.ASCII):
            raise ValueError(f"{self.name!r}: the Flipper accepts names with letters, digits, dots, hyphens and underscores, ending in .js")
        self.source = source
        found = bridge.call("script.check", source.encode())[0]
        #: What the app has noticed in the script: `line`, `message`, and `error` if it certainly stops there.
        self.problems = found["problems"]
        #: Files sent together, by name.
        self.files = {self.name: source}
        folder = os.path.dirname(file) if file else ""
        for extra in found["loads"]:
            path = os.path.join(folder, extra)
            if os.path.exists(path):
                with open(path, encoding="utf-8") as f:
                    self.files[extra] = f.read()
            elif extra == _LIBRARY:
                self.files[extra] = library(_LIBRARY)
            else:
                raise ExperimentError(f"{self.name} loads {extra}, which is not in the project", "script")
        #: Seconds without news after which the script is taken as failed.
        self.silence = 20.0
        self.parameters = {}
        self._new()

    def _new(self):
        #: Identifier of the run.
        self.id = _new_id()
        #: Every state with its time, in seconds since 1970, and a note.
        self.history = []
        self._status = None
        self._results = None
        self._closed = False
        self._limit = None
        self._heard = 0.0
        #: What the Flipper showed when the script failed: an array of 64 rows and 128 columns, None if it did not fail.
        self.display = None
        self._set(CREATED)

    def _set(self, state, note=""):
        self.history.append((time.time(), state, note))

    @property
    def state(self):
        """Last known state of the run. It does not ask the Flipper: `status` does."""
        return self.history[-1][1]

    @property
    def script_folder(self):
        """Folder of the script on the Flipper."""
        return f"{_SCRIPTS}/{self.id}"

    @property
    def data_folder(self):
        """Folder on the Flipper where the script writes."""
        return f"{_DATA}/{self.id}"

    def configure(self, **parameters):
        """Chooses the parameters, which take the place of the defaults of the script. After a run it prepares a new one.

        `duration`, in seconds, ends `lab.running()`. The others have the meaning given by the script."""
        for name, value in parameters.items():
            _literal(value, name)
        if self.state != CREATED:
            self._new()
        self.parameters.update(parameters)
        return self

    def _config(self):
        # mJS cannot read JSON: the parameters are themselves a small script.
        inside = ", ".join(f"{k}: {_literal(v, k)}" for k, v in self.parameters.items())
        return f'({{ schema: {SCHEMA}, id: "{self.id}", folder: "{self.data_folder}", config: {{ {inside} }} }});\n'

    def upload(self, progress=None):
        """Copies the script, what it loads and the parameters to the Flipper, comparing each copy with the original. It starts nothing."""
        if _LIBRARY not in self.files:
            raise ExperimentError(f'{self.name} does not load {_LIBRARY}: begin it with  let lab = load(__dirname + "/{_LIBRARY}", {{}});', "no_library")
        errors = [p for p in self.problems if p["error"]]
        if errors:
            raise ExperimentError(f"The Flipper would stop at line {errors[0]['line']} of {self.name}: {errors[0]['message']}", "script")
        if self.state != CREATED:
            self._new()
        self._set(UPLOADING)
        try:
            storage = self.device.storage
            storage.make_folder(self.script_folder)
            storage.make_folder(self.data_folder)
            for name, text in {**self.files, "config.js": self._config()}.items():
                if "/" in name:
                    storage.make_folder(f"{self.script_folder}/{os.path.dirname(name)}")
                storage.write(f"{self.script_folder}/{name}", text, progress=progress)
        except BaseException as e:
            self._set(FAILED, f"Not uploaded: {e}")
            raise
        self._set(READY)
        return self

    def run(self, timeout=None):
        """Starts the script on the Flipper and returns the state: RUNNING, or MANUAL_ACTION_REQUIRED if the firmware does not allow it.

        After `timeout` seconds the script is stopped; by default once and a half its `duration` plus 30 s, or 10 minutes."""
        if self.state != READY:
            raise ExperimentError(f"The script is {self.state}: upload it first", "state")
        if timeout is None:
            duration = self.parameters.get("duration")
            timeout = 1.5 * float(duration) + 30 if duration is not None else 600.0
        opened = self.device._call("run_script", path=f"{self.script_folder}/{self.name}")[0]
        self._limit = time.monotonic() + float(timeout)
        self._heard = time.monotonic()
        if opened:
            self._set(RUNNING)
        else:
            self._set(MANUAL_ACTION_REQUIRED, f"On the Flipper open Apps, Scripts, RadioLab, runs, {self.id} and then {self.name}")
            print(self.history[-1][2])
        return self.state

    def _read_status(self):
        try:
            return _parse_status(self.device.storage.read(f"{self.data_folder}/status.json"), self.id)
        except bridge.BridgeError as e:
            # The script may be writing it at this very moment.
            if e.code in ("not_found", "in_use", "damaged"):
                return None
            raise

    def status(self):
        """Asks the Flipper how the run is going and returns the state."""
        if self.state not in (RUNNING, MANUAL_ACTION_REQUIRED):
            return self.state
        new = self._read_status()
        now = time.monotonic()
        if new is not None and new != self._status:
            self._status, self._heard = new, now
            if self.state == MANUAL_ACTION_REQUIRED:
                self._set(RUNNING, "Started by hand")
            if new["state"] in _ENDED:
                self._close()
                self._set(new["state"], new.get("message", ""))
        elif self.state == RUNNING:
            if not self.device.app_running():
                # It may have ended between the two questions.
                last = self._read_status()
                if last is not None and last["state"] in _ENDED:
                    return self.status()
                self._fail("The script was closed before its end")
            elif now - self._heard > self.silence:
                self._fail(f"No news from the script for {self.silence:g} s: read its display on the Flipper")
        return self.state

    def _fail(self, note):
        try:
            self.display = self.device.screen()
        except bridge.BridgeError:
            pass  # Only an aid to understand what happened.
        self._set(FAILED, note)

    def _close(self):
        """Leaves the console of the script, which stays open after the end and would prevent another start."""
        if not self._closed:
            self._closed = True
            try:
                self.device._call("close_script")
            except bridge.BridgeError as e:
                if e.code == "connection_lost":
                    raise

    def wait(self, progress=None, every=1.0):
        """Waits for the end of the run and returns the state. A lost connection is opened again, while the script goes on by itself.

        `progress` is called with the latest news: a dictionary with `state`, `seconds` and `rows`."""
        lost = 0
        told = None
        while self.state in (RUNNING, MANUAL_ACTION_REQUIRED):
            try:
                self.status()
                lost = 0
            except bridge.BridgeError as e:
                if e.code not in ("connection_lost", "timeout") or lost == 5:
                    raise
                lost += 1
                time.sleep(2)
                try:
                    self.device.reconnect()
                except bridge.BridgeError:
                    continue
            if progress is not None and self._status is not None and self._status != told:
                told = self._status
                progress(dict(told))
            if self.state not in (RUNNING, MANUAL_ACTION_REQUIRED):
                break
            if time.monotonic() > self._limit:
                self.cancel()
                if self.state == CANCELLED:
                    self._set(FAILED, "The time limit has passed")
                break
            time.sleep(every)
        return self.state

    def cancel(self, patience=10.0):
        """Asks the script to stop, so that it can write its last rows. If it does not within `patience` seconds, closes it as the Back key does."""
        if self.state not in (RUNNING, MANUAL_ACTION_REQUIRED):
            return self.state
        if self.state == MANUAL_ACTION_REQUIRED:
            self._set(CANCELLED, "It had not started")
            return self.state
        self.device.storage.write(f"{self.data_folder}/stop", "stop\n")
        end = time.monotonic() + patience
        while self.state == RUNNING and time.monotonic() < end:
            time.sleep(0.5)
            self.status()
        if self.state == RUNNING:
            self._close()
            self._set(CANCELLED, "Closed from the phone")
        return self.state

    def results(self, wait=True):
        """The rows recorded by the script. By default it waits for the end, and raises `ExperimentError` if the script failed.

        With `wait` False it gives what there is, also after a failure: the results are then partial, see `Results.state`."""
        if self.state in (CREATED, UPLOADING, READY):
            raise ExperimentError(f"The script is {self.state}: it has not run yet", "state")
        if self._results is not None:
            return self._results
        if wait and self.wait() == FAILED:
            raise ExperimentError(f"{self.name} failed: {self.history[-1][2] or 'it gave no reason'}. What it had recorded is in results(wait=False)", "failed")
        found = _download(self.device, self.id)
        found.state = self.state
        if self.state in _ENDED:
            self._results = found
        return found

    def clean(self):
        """Deletes the script and the results of this run from the Flipper. Copy or save the results first."""
        for folder in (self.script_folder, self.data_folder):
            if self.device.storage.exists(folder):
                self.device.storage.delete(folder, recursive=True)

    def describe(self):
        """Everything needed to repeat the run, as a dictionary."""
        try:
            info = self.device.info()
        except bridge.BridgeError:
            info = {}
        return {
            "schema": SCHEMA,
            "id": self.id,
            "script": self.name,
            "state": self.state,
            "history": [{"time": _iso(t), "state": s, "note": n} for t, s, n in self.history],
            "parameters": {k: v.tolist() if isinstance(v, np.ndarray) else list(v) if isinstance(v, (tuple, bytes)) else v for k, v in self.parameters.items()},
            "flipper": {k: v for k, v in info.items() if k.startswith(("firmware_", "hardware_model", "hardware_target", "protobuf_"))},
            "phone": environment(),
            "origin": {"parameters": "entered manually", "results": "measured", "flipper": "declared by the device"},
        }

    def save(self, folder=None):
        """Writes the run in the project, by default in `results/<id>`: script, parameters, results as they were on the Flipper, and a description. Returns the folder."""
        folder = folder or os.path.join("results", self.id)
        os.makedirs(folder, exist_ok=True)
        for name, text in {**self.files, "config.js": self._config()}.items():
            path = os.path.join(folder, name)
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "w", encoding="utf-8") as f:
                f.write(text)
        if self.state in (RUNNING, *_ENDED):
            try:
                with open(os.path.join(folder, "results.csv"), "wb") as f:
                    f.write(self.results(wait=False).raw)
            except ExperimentError as e:
                if e.code != "no_results":
                    raise
        with open(os.path.join(folder, "experiment.json"), "w", encoding="utf-8") as f:
            json.dump(self.describe(), f, ensure_ascii=False, indent=2)
        return folder

    def __repr__(self):
        return f"<Script {self.name}, run {self.id}, {self.state}>"


def _iso(seconds):
    return datetime.fromtimestamp(seconds, timezone.utc).isoformat(timespec="milliseconds")


def library(name):
    """Text of a script that comes with the app: "radiolab.js" or "propagation.js"."""
    return bridge.call("script.library", name=name)[0]


def _download(device, run):
    """Reads the results of a run, whole or partial, and checks that they arrived as they are on the Flipper."""
    path = f"{_DATA}/{run}/results.csv"
    for attempt in range(10):
        try:
            raw = device.storage.read(path)
            status = _parse_status(device.storage.read(f"{_DATA}/{run}/status.json"), run)
            # While the script runs the file may have grown in the meantime.
            if status is not None and (status["state"] == RUNNING or device.storage.md5(path) == _md5(raw)):
                break
        except bridge.BridgeError as e:
            if e.code == "not_found":
                raise ExperimentError(f"The Flipper has no results of the run {run}", "no_results") from None
            if e.code not in ("in_use", "damaged"):
                raise
        time.sleep(0.3)
    else:
        raise ExperimentError(f"The results of the run {run} cannot be read", "no_results")
    text = raw.decode("utf-8", "replace")
    # A last line without its end was cut while it was being written.
    text = text[:text.rfind("\n") + 1]
    return Results(_columns(text), run, status["state"], {}, float(status.get("seconds", 0)), status.get("message", ""), raw)


def _md5(data):
    import hashlib
    return hashlib.md5(data).hexdigest()


def runs(device):
    """Identifiers of the runs whose results are on the Flipper, the latest first."""
    try:
        found = device.storage.list(_DATA)
    except bridge.BridgeError as e:
        if e.code == "not_found":
            return []
        raise
    return sorted((f.name for f in found if f.folder and re.fullmatch(r"\d{8}-\d{6}-[0-9a-f]{4}", f.name)), reverse=True)


def recover(device, run=None):
    """Results of an earlier run, also if the program that started it was closed. Without an identifier, of the latest."""
    if run is None:
        found = runs(device)
        if not found:
            raise ExperimentError("There are no results on the Flipper", "no_results")
        run = found[0]
    return _download(device, run)
