"""Writes the description of the libraries used by the editor's completion and by the guide.

Run it after changing the functions or the documentation of `radiolab`:

    python tools/describe_api.py

The Italian texts are in api_it.json: a missing or superfluous one is an error.
"""

import importlib
import inspect
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(HERE), "src"))
OUTPUT = os.path.join(os.path.dirname(os.path.dirname(HERE)), "core", "src", "main", "resources", "app", "radiolab", "core", "code", "python_api.json")
TRANSLATIONS = os.path.join(HERE, "api_it.json")

RADIOLAB = ["signals", "dsp", "stats", "plot", "widgets", "subghz", "protocols", "ble", "flipper", "experiment", "propagation", "devices", "archive", "files"]
OTHERS = ["numpy", "numpy.fft", "numpy.linalg", "numpy.random", "math", "time", "random", "json", "csv", "scipy.signal", "scipy.stats", "scipy.optimize", "matplotlib.pyplot"]


def signature(value):
    try:
        text = str(inspect.signature(value))
    except (TypeError, ValueError):
        # Functions written in C often repeat it at the start of the documentation.
        first = (inspect.getdoc(value) or "").split("\n")[0]
        found = re.match(r"^[\w.]+(\(.*\))$", first)
        return found[1].replace(", /, out=None, *, where=True, casting='same_kind', order='K', dtype=None, subok=True[, signature, extobj]", "") if found else "()"
    text = re.sub(r"<class '([\w.]+)'>", r"\1", text)
    text = re.sub(r"<(?:function|built-in function) (\w+)(?: at 0x\w+)?>", r"\1", text)
    text = re.sub(r"<([A-Z]\w+\.\w+): \d+>", r"\1", text)
    # What is left, such as the output stream in use, means nothing to who reads and changes from run to run.
    text = re.sub(r"<(?:[^<>]|<[^<>]*>)*>", "…", text)
    return "(…)" if " at 0x" in text or len(text) > 160 else text


def without_self(text):
    return re.sub(r"^\(self(, )?(/(, )?)?", "(", text)


def summary(value):
    lines = (inspect.getdoc(value) or "").split("\n")
    text = next((line.strip() for line in lines if line.strip() and not re.match(r"^[\w.]+\(.*\)", line.strip())), "")
    return text if len(text) <= 140 else text[:139] + "…"


def unwrapped(text):
    """One line per paragraph, list item or line of code."""
    return re.sub(r"(?<!\n)\n(?!\n| {4}|\* ) *", " ", text).strip()


def documentation(value):
    return unwrapped(inspect.getdoc(value) or "")


def is_tuple(value):
    return isinstance(value, type) and issubclass(value, tuple) and hasattr(value, "_fields")


def own_entries(name):
    module = importlib.import_module("radiolab." + name)
    entries = []
    for key in module.__all__:
        value = getattr(module, key)
        if inspect.isclass(value):
            base = [b for b in value.__mro__ if is_tuple(b)]
            # Named tuples get an automatic text that only repeats the fields: it is left out.
            described = next((c.__doc__ for c in [value, *base] if c.__doc__ and not c.__doc__.startswith(c.__name__ + "(")), "")
            entry = {"name": key, "kind": "class", "signature": "" if base else without_self(signature(value.__init__)), "doc": unwrapped(inspect.cleandoc(described))}
            members = [{"name": f, "kind": "value", "signature": "", "doc": ""} for f in (base[0]._fields if base else ())]
            for m, v in vars(value).items():
                if m.startswith("_"):
                    continue
                if isinstance(v, property):
                    members.append({"name": m, "kind": "value", "signature": "", "doc": documentation(v)})
                elif inspect.isfunction(v):
                    members.append({"name": m, "kind": "function", "signature": without_self(signature(v)), "doc": documentation(v)})
            entry["members"] = members
        elif callable(value):
            entry = {"name": key, "kind": "function", "signature": signature(value), "doc": documentation(value)}
        else:
            entry = {"name": key, "kind": "value", "signature": "", "doc": f"{value!r}"}
        entries.append(entry)
    return {"name": "radiolab." + name, "doc": documentation(module), "entries": entries}


def other_entries(name):
    module = importlib.import_module(name)
    names = getattr(module, "__all__", None) or [n for n in dir(module) if not n.startswith("_")]
    entries = []
    for key in sorted(set(names), key=lambda n: (n.lower(), n)):
        value = getattr(module, key, None)
        if value is None or key.startswith(("_", "CLOCK_")) or inspect.ismodule(value):
            continue
        kind = "class" if inspect.isclass(value) else "function" if callable(value) else "value"
        if kind == "class" and issubclass(value, Warning):
            continue
        entries.append({"name": key, "kind": kind, "signature": signature(value) if kind == "function" else "", "doc": summary(value) if kind != "value" else ""})
    return {"name": name, "doc": summary(module), "entries": entries}


def texts(module):
    """(address, entry) of everything to be translated."""
    yield module["name"], module
    for e in module["entries"]:
        yield f"{module['name']}.{e['name']}", e
        for m in e.get("members", ()):
            yield f"{module['name']}.{e['name']}.{m['name']}", m


def describe():
    with open(TRANSLATIONS, encoding="utf-8") as f:
        italian = json.load(f)
    modules = [own_entries(n) for n in RADIOLAB]
    missing, used = [], set()
    for module in modules:
        for address, entry in texts(module):
            if entry["doc"] and entry.get("kind") != "value" or (entry["doc"] and address.count(".") == 3):
                used.add(address)
                if address in italian:
                    entry["doc_it"] = italian[address]
                else:
                    missing.append((address, entry["doc"]))
    return {"modules": modules + [other_entries(n) for n in OTHERS]}, missing, sorted(set(italian) - used)


def serialised(description):
    return json.dumps(description, ensure_ascii=False, separators=(",", ":")) + "\n"


if __name__ == "__main__":
    result, missing, extra = describe()
    if "--missing" in sys.argv:
        print(json.dumps(dict(missing), ensure_ascii=False, indent=1))
        sys.exit()
    if missing or extra:
        sys.exit(f"Italian texts missing: {[a for a, _ in missing]}\nItalian texts without a function: {extra}")
    os.makedirs(os.path.dirname(OUTPUT), exist_ok=True)
    with open(OUTPUT, "w", encoding="utf-8") as f:
        f.write(serialised(result))
