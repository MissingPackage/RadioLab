"""Short descriptions of variables, packages and memory for the app's side panels."""

import reprlib
import types

_short = reprlib.Repr()
_short.maxstring = 80
_short.maxother = 80
_short.maxlist = _short.maxtuple = _short.maxset = _short.maxdict = 6
_MAX_VARIABLES = 200
_MAX_REPR = 20_000


def _summary(value):
    shape = getattr(value, "shape", None)
    kind = type(value)
    if kind.__module__ == "numpy" and kind.__name__ == "ndarray":
        import numpy as np
        text = f"{' × '.join(map(str, shape)) or 'scalar'}, {value.dtype}"
        if value.size and value.dtype.kind in "iuf" and value.size <= 5_000_000:
            finite = value[np.isfinite(value)] if value.dtype.kind == "f" else value
            if finite.size:
                text += f", {finite.min():.4g} … {finite.max():.4g}"
        return text
    if kind.__module__.startswith("pandas.") and isinstance(shape, tuple):
        return " × ".join(map(str, shape))
    return _short.repr(value)


def variables(namespace):
    found = []
    for name, value in list(namespace.items()):
        if name.startswith("_") or isinstance(value, types.ModuleType):
            continue
        try:
            text = _summary(value)
        except Exception as e:  # A broken __repr__ must not break the panel.
            text = f"({type(e).__name__})"
        found.append({"name": name, "kind": type(value).__name__, "summary": text[:200]})
        if len(found) >= _MAX_VARIABLES:
            break
    return found


def full_repr(value):
    text = repr(value)
    return text if len(text) <= _MAX_REPR else text[:_MAX_REPR] + " …"


def packages():
    from importlib import metadata
    found = {}
    for d in metadata.distributions():
        name = d.metadata["Name"]
        if name and not name.lower().startswith("chaquopy-"):
            found[name] = d.version
    return [{"name": n, "version": v} for n, v in sorted(found.items(), key=lambda p: p[0].lower())]


def memory():
    """Memory of this process in bytes: now and at its highest."""
    sizes = {}
    try:
        with open("/proc/self/status") as f:
            for line in f:
                key, _, rest = line.partition(":")
                if key in ("VmRSS", "VmHWM"):
                    sizes[key] = int(rest.split()[0]) * 1024
    except (OSError, ValueError, IndexError):
        pass
    return {"now": sizes.get("VmRSS", 0), "peak": sizes.get("VmHWM", 0)}
