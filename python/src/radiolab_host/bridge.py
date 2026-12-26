"""What the `radiolab` package may ask the app: sending plots and calling Kotlin functions."""

import itertools
import queue
import threading

_host = None
_ids = itertools.count(1)
_waiting = {}
_lock = threading.Lock()

# Sent by the app: the language of default labels.
settings = {"language": "en"}


class BridgeError(RuntimeError):
    """The app could not carry out a request. `code` is stable, the message is for people."""

    def __init__(self, message, code="error"):
        super().__init__(message)
        self.code = code


def attach(host):
    global _host
    _host = host


def available():
    return _host is not None


def emit(header, blob=b""):
    """Sends something to show, tied to the current run. Outside the app it does nothing."""
    if _host is not None:
        _host.emit(header, blob)


def show_controls(group):
    """Shows the controls of `radiolab.widgets.interact` and runs its function. False outside a notebook."""
    return _host is not None and _host.show_controls(group)


def call(name, blob=b"", /, progress=None, **arguments):
    """Calls a function of the app and waits for its answer. Stop interrupts the wait.

    `progress(done, total)` is called now and then during a long operation: an exception raised
    there, or a stop, cancels it."""
    if _host is None:
        raise BridgeError("This function works only inside the RadioLab app", "no_app")
    number = next(_ids)
    answer = queue.Queue()
    header = None
    with _lock:
        _waiting[number] = answer
    try:
        _host.channel.send({"type": "call", "id": number, "name": name, "args": arguments}, blob)
        while True:
            try:
                message, data = answer.get(timeout=0.05)
            except queue.Empty:
                continue
            if message.get("type") != "progress":
                header = message
                break
            if progress is not None:
                progress(message["done"], message["total"])
    finally:
        with _lock:
            _waiting.pop(number, None)
        if header is None:
            _host.channel.send({"type": "cancel", "id": number})
    if "error" in header:
        raise BridgeError(header["error"], header.get("code", "error"))
    return header.get("value"), data


def answered(header, blob):
    with _lock:
        waiting = _waiting.get(header.get("id"))
    if waiting is not None:
        waiting.put((header, blob))
