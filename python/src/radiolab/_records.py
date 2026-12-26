"""Records that arrive while the program goes on, from the queue kept by the app."""

import asyncio
import time

from radiolab_host import bridge


class Stream:
    """Iterates over what a radio receives, one record at a time, with `for` or `async for`.

    It ends after `duration` seconds, or never if it is None. Close it, or use it with `with`, to
    stop earlier. `lost` counts the records dropped because the program was too slow."""

    def __init__(self, number, make, duration=None):
        self._number = number
        self._make = make
        self._end = None if duration is None else time.monotonic() + float(duration)
        self._held = []
        self._open = True
        self.lost = 0
        #: Why the stream ended before its time, for example a lost connection.
        self.ended = None

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.close()

    def __iter__(self):
        return self

    def __aiter__(self):
        return self

    def __del__(self):
        try:
            self.close()
        except Exception:
            pass  # The app closes forgotten streams by itself.

    def close(self):
        """Stops receiving. What had already arrived can still be read."""
        if self._open:
            self._open = False
            if bridge.available():
                bridge.call("ble.stop", stream=self._number)

    def read(self, wait=0.0):
        """All the records received since the last reading. Waits up to `wait` seconds for the first."""
        held, self._held = self._held, []
        if held or not self._open:
            return held
        if self._end is not None:
            wait = min(wait, max(self._end - time.monotonic(), 0.0))
        value, _ = bridge.call("ble.next", stream=self._number, wait=float(wait))
        self.lost = value["lost"]
        records = [self._make(r) for r in value["records"]]
        if value["ended"] is not None:
            self._open = False
            self.ended = value["ended"]
        elif self._end is not None and time.monotonic() >= self._end:
            self.close()
        return records

    def _more(self):
        while not self._held and self._open:
            self._held = self.read(1.0)
        return bool(self._held)

    def __next__(self):
        if not self._more():
            raise StopIteration
        return self._held.pop(0)

    async def __anext__(self):
        if not self._held:
            await asyncio.get_running_loop().run_in_executor(None, self._more)
        if not self._held:
            raise StopAsyncIteration
        return self._held.pop(0)
