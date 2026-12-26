"""Frames exchanged with the app.

A frame is two big-endian 32-bit lengths, a JSON header in UTF-8 and an
optional binary part that carries arrays or pictures without converting them
to text. Both directions use the same format.
"""

import json
import queue
import struct
import threading

_LENGTHS = struct.Struct(">II")
MAX_HEADER = 32 * 1024 * 1024
MAX_BLOB = 512 * 1024 * 1024


class Channel:
    """Reads and writes frames on a pair of binary streams. Writing is safe from any thread.

    A thread of its own does the writing: Stop raises an exception between any two instructions of
    the user's thread, and half a frame would make everything after it unreadable.
    """

    def __init__(self, reader, writer):
        self._reader = reader
        self._writer = writer
        self._outbox = queue.SimpleQueue()
        self._failure = None
        threading.Thread(target=self._write, name="channel", daemon=True).start()

    def send(self, header, blob=b""):
        data = json.dumps(header, ensure_ascii=False, allow_nan=False).encode("utf-8", "surrogatepass")
        written = threading.Lock()
        written.acquire()
        self._outbox.put((_LENGTHS.pack(len(data), len(blob)), data, blob, written))
        # Waiting keeps a flood of output from filling the memory, and what was printed before a crash safe.
        written.acquire()
        if self._failure is not None:
            raise OSError("The channel is closed") from self._failure

    def _write(self):
        while True:
            *parts, written = self._outbox.get()
            try:
                if self._failure is None:
                    for part in parts:
                        if part:
                            self._writer.write(part)
                    self._writer.flush()
            except (OSError, ValueError) as e:
                self._failure = e
            written.release()

    def receive(self):
        """The next (header, blob), or None when the other side has closed."""
        lengths = self._exactly(_LENGTHS.size)
        if lengths is None:
            return None
        size, extra = _LENGTHS.unpack(lengths)
        if size > MAX_HEADER or extra > MAX_BLOB:
            raise ValueError("Frame too large")
        data = self._exactly(size)
        blob = self._exactly(extra) if extra else b""
        if data is None or blob is None:
            return None
        return json.loads(data.decode("utf-8", "surrogatepass")), blob

    def _exactly(self, count):
        parts = []
        while count:
            part = self._reader.read(count)
            if not part:
                return None
            parts.append(part)
            count -= len(part)
        return b"".join(parts)
