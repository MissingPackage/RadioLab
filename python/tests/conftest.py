import json
import os
import subprocess
import sys
import threading

import numpy as np
import pytest

SOURCE = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "src")
sys.path.insert(0, SOURCE)

from radiolab_host import bridge  # noqa: E402
from radiolab_host.protocol import Channel  # noqa: E402


class Recorder:
    """Stands in for the app: keeps what is shown and answers calls with prepared values."""

    def __init__(self):
        self.shown = []
        self.answers = {}
        self.calls = []
        self.channel = self

    def emit(self, header, blob=b""):
        json.dumps(header, allow_nan=False)  # Numbers JSON cannot hold would be lost on the way.
        self.shown.append((header, blob))

    def show_controls(self, group):
        return False

    def send(self, header, blob=b""):
        self.calls.append((header, blob))
        value, data = self.answers[header["name"]]
        bridge.answered({"id": header["id"], "value": value}, data)

    def series(self, i=0, figure=-1):
        header, blob = self.shown[figure]
        s = header["series"][i]
        data = np.frombuffer(blob, "<f8")
        cut = lambda p: data[p[0]:p[0] + p[1]]  # noqa: E731
        return cut(s["x"]), cut(s["y"])


@pytest.fixture
def app(monkeypatch):
    recorder = Recorder()
    monkeypatch.setattr(bridge, "_host", recorder)
    return recorder


class Session:
    """A real interpreter process, driven as the app drives it."""

    def __init__(self, folder):
        self.folder = str(folder)
        self.process = subprocess.Popen(
            [sys.executable, "-m", "radiolab_host"], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
            env={**os.environ, "PYTHONPATH": SOURCE}, cwd=self.folder,
        )
        self.channel = Channel(self.process.stdout, self.process.stdin)
        self.hello, _ = self.channel.receive()
        self.number = 0
        self.on = {}

    def start(self, code, mode="file", name="main.py"):
        self.number += 1
        self.channel.send({"type": "run", "run": self.number, "mode": mode, "code": code, "project": self.folder, "path": os.path.join(self.folder, name)})
        return self.number

    def until(self, kind):
        messages = []
        while True:
            message = self.channel.receive()
            assert message is not None, "the interpreter ended"
            messages.append(message)
            header, blob = message
            if header["type"] in self.on:
                self.on[header["type"]](header, blob)
            if header["type"] == kind:
                return messages

    def run(self, code, mode="file", name="main.py"):
        self.start(code, mode, name)
        return Result(self.until("finished"))

    def cell(self, code, cell="a", name="n.ipynb"):
        """Runs a cell of a notebook."""
        self.number += 1
        self.channel.send({
            "type": "run", "run": self.number, "mode": "cell", "code": code, "project": self.folder,
            "path": os.path.join(self.folder, name), "cell": cell, "count": self.number,
        })
        return Result(self.until("finished"))

    def move(self, group, values):
        """Sends new values for the controls of a cell, without waiting."""
        self.number += 1
        self.channel.send({"type": "run", "run": self.number, "mode": "widget", "group": group, "values": values, "project": self.folder})
        return self.number

    def close(self):
        self.process.stdin.close()
        timer = threading.Timer(10, self.process.kill)
        timer.start()
        self.process.wait()
        timer.cancel()


class Result:
    def __init__(self, messages):
        self.messages = messages

    def all(self, kind):
        return [h for h, _ in self.messages if h["type"] == kind]

    def text(self, kind="stdout"):
        return "".join(h["text"] for h in self.all(kind))

    @property
    def status(self):
        return self.all("finished")[0]["status"]


@pytest.fixture
def session(tmp_path):
    s = Session(tmp_path)
    yield s
    s.close()
