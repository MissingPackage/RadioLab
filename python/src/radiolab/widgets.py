"""Controls inside a notebook: moving one runs the function again and redraws its output.

    @widgets.interact(frequency=(1, 100), amplitude=(0.0, 2.0), wave=["sine", "square"])
    def show(frequency, amplitude, wave):
        ...
        plot.line(t, y)

A short form is enough for most controls: `(lowest, highest)` or `(lowest, highest, step)` is a
slider; a list or a dictionary is a menu; `True` or `False`
is a checkbox; a number is a numerical field and a text is a text field. The classes below set
everything.

While a control moves, only its latest value counts: a computation made useless by a newer value
is stopped. In a program that is not a notebook there are no controls, and the function runs once
with the initial values.
"""

import inspect
import itertools
import math
import numbers

from radiolab_host import bridge

__all__ = ["interact", "Slider", "RangeSlider", "Dropdown", "Checkbox", "Button", "Number", "Text", "File", "Device"]

_ids = itertools.count(1)


def _whole(*values):
    return all(isinstance(v, numbers.Integral) and not isinstance(v, bool) for v in values)


def _finite(*values):
    for v in values:
        if isinstance(v, bool) or not isinstance(v, numbers.Real) or not math.isfinite(v):
            raise ValueError(f"{v!r} is not a finite number")


class Control:
    """A control of `interact`. `label` replaces the name of the argument."""

    kind = ""

    def __init__(self, value, label=None):
        self.value = value
        self.label = label

    def _describe(self):
        """What the app needs to draw it."""
        return {}

    def _shown(self, value):
        """The value as the app writes it."""
        return value

    def _read(self, value):
        """The value for the function from what the app sends."""
        return value


class _Scale(Control):
    def _limits(self, low, high, step):
        _finite(low, high)
        if not low < high:
            raise ValueError(f"The lowest value {low} must be below the highest {high}")
        self.low, self.high = low, high
        # From 1 to 100 one expects whole numbers, from 0 to 2 fractions: a step says it explicitly.
        self.whole = _whole(low, high) and (high - low >= 10 if step is None else _whole(step))
        if step is None:
            # About two hundred positions, on a round step.
            rough = (high - low) / 200
            power = 10.0 ** math.floor(math.log10(rough))
            step = 1 if self.whole else next(m * power for m in (1, 2, 5, 10) if m * power >= rough * 0.999)
        _finite(step)
        if not 0 < step <= high - low:
            raise ValueError(f"The step {step} does not fit between {low} and {high}")
        self.step = step

    def _near(self, value):
        value = min(max(value, self.low), self.high)
        steps = round((value - self.low) / self.step)
        near = min(self.low + steps * self.step, self.high)
        return int(near) if self.whole else float(f"{near:.12g}")

    def _describe(self):
        return {"min": self.low, "max": self.high, "step": self.step, "whole": self.whole}


class Slider(_Scale):
    """A number between two limits. It moves by whole numbers with a whole step, or without a step if
    the limits are whole and at least 10 apart.

    Example: widgets.Slider(0, 20, value=8, label="SNR", unit="dB")
    """

    kind = "slider"

    def __init__(self, low, high, step=None, value=None, label=None, unit=""):
        self._limits(low, high, step)
        super().__init__(self._near((low + high) / 2 if value is None else value), label)
        self.unit = str(unit)

    def _describe(self):
        return {**super()._describe(), "unit": self.unit}

    def _read(self, value):
        return self._near(value)


class RangeSlider(_Scale):
    """An interval between two limits: the function receives a pair.

    Example: widgets.RangeSlider(0, 500, value=(100, 300), label="Band", unit="Hz")
    """

    kind = "range"

    def __init__(self, low, high, step=None, value=None, label=None, unit=""):
        self._limits(low, high, step)
        a, b = (low, high) if value is None else value
        super().__init__(self._read((a, b)), label)
        self.unit = str(unit)

    def _describe(self):
        return {**super()._describe(), "unit": self.unit}

    def _shown(self, value):
        return list(value)

    def _read(self, value):
        a, b = value
        return self._near(min(a, b)), self._near(max(a, b))


class Dropdown(Control):
    """One of several values. With a dictionary, the keys are shown and the function receives the values.

    Example: widgets.Dropdown({"Hann": "hann", "None": "boxcar"}, label="Window")
    """

    kind = "menu"

    def __init__(self, options, value=None, label=None):
        pairs = list(options.items()) if isinstance(options, dict) else [(o, o) for o in options]
        if not pairs:
            raise ValueError("A menu needs at least one option")
        self.names = [str(name) for name, _ in pairs]
        self.values = [v for _, v in pairs]
        if value is None:
            value = self.values[0]
        if not any(value is v or value == v for v in self.values):
            raise ValueError(f"{value!r} is not among the options")
        super().__init__(value, label)

    def _describe(self):
        return {"options": self.names}

    def _shown(self, value):
        return next(i for i, v in enumerate(self.values) if value is v or value == v)

    def _read(self, value):
        return self.values[int(value)]


class Checkbox(Control):
    """Yes or no.

    Example: widgets.Checkbox(True, label="Show the noise")
    """

    kind = "check"

    def __init__(self, value=False, label=None):
        super().__init__(bool(value), label)

    def _read(self, value):
        return bool(value)


class Button(Control):
    """Runs the function when it is touched: the function receives True that time and False otherwise.

    Example: widgets.Button("New noise")
    """

    kind = "button"

    def __init__(self, label=None):
        super().__init__(False, label)

    def _read(self, value):
        return bool(value)


class Number(Control):
    """A number typed on the keyboard, optionally within limits.

    Example: widgets.Number(868.35, low=300, high=928, label="Frequency", unit="MHz")
    """

    kind = "number"

    def __init__(self, value=0, low=None, high=None, label=None, unit=""):
        _finite(*(v for v in (value, low, high) if v is not None))
        self.low, self.high = low, high
        self.whole = _whole(*(v for v in (value, low, high) if v is not None))
        self.unit = str(unit)
        super().__init__(self._read(value), label)

    def _describe(self):
        return {"min": self.low, "max": self.high, "whole": self.whole, "unit": self.unit}

    def _read(self, value):
        if self.low is not None:
            value = max(value, self.low)
        if self.high is not None:
            value = min(value, self.high)
        return int(value) if self.whole else float(value)


class Text(Control):
    """A line of text.

    Example: widgets.Text("CAFE", label="Message")
    """

    kind = "text"

    def __init__(self, value="", label=None):
        super().__init__(str(value), label)

    def _read(self, value):
        return str(value)


class File(Control):
    """A file of the project, chosen from a menu: the function receives its path, or None if there is none.

    Example: widgets.File("*.csv", label="Recording")
    """

    kind = "file"

    def __init__(self, pattern="*", value=None, label=None):
        from pathlib import Path
        found = sorted(str(p) for p in Path(".").rglob(pattern) if p.is_file() and not any(part.startswith((".", "__")) for part in p.parts))
        self.names = found[:500]
        super().__init__(value if value in found else (self.names[0] if self.names else None), label)

    def _describe(self):
        return {"options": self.names}

    def _shown(self, value):
        return self.names.index(value) if value in self.names else -1

    def _read(self, value):
        return self.names[int(value)] if 0 <= int(value) < len(self.names) else None


class Device(Dropdown):
    """One of the devices you registered in the app: the function receives its name, which `ble` and `flipper` accept.

    Example: widgets.Device(flipper=True, label="Transmitter")
    """

    def __init__(self, value=None, flipper=False, label=None):
        from . import devices
        names = [d.name for d in (devices.flippers() if flipper else devices.own())]
        if not names:
            raise ValueError("No " + ("Flipper" if flipper else "device") + " is registered: open it in the BLE section of the app and say that it is yours")
        super().__init__(names, value, label)


def _control(what):
    if isinstance(what, Control):
        return what
    if isinstance(what, type) and issubclass(what, Control):
        return what()
    if isinstance(what, bool):
        return Checkbox(what)
    if isinstance(what, numbers.Real):
        return Number(what)
    if isinstance(what, str):
        return Text(what)
    if isinstance(what, tuple) and len(what) in (2, 3) and all(isinstance(v, numbers.Real) and not isinstance(v, bool) for v in what):
        return Slider(*what)
    if isinstance(what, range) and len(what) > 1 and what.step > 0:
        return Slider(what[0], what[-1], what.step)
    if isinstance(what, (list, tuple, dict)):
        return Dropdown(what)
    raise TypeError(f"No control for {what!r}: use a tuple of numbers, a list, a number, a text, True or False")


class _Group:
    def __init__(self, function, controls):
        self.id = next(_ids)
        self.function = function
        self.controls = controls

    def describe(self):
        return [
            {"name": name, "label": c.label or name, "kind": c.kind, "value": c._shown(c.value), **c._describe()}
            for name, c in self.controls.items()
        ]

    def initial(self):
        return {name: c.value for name, c in self.controls.items()}

    def call(self, sent):
        """Runs the function with the values sent by the app; what is missing keeps its initial value."""
        values = {name: c._read(sent[name]) if sent.get(name) is not None else c.value for name, c in self.controls.items()}
        return self.function(**values)


def interact(function=None, /, **controls):
    """Shows controls for the arguments of a function and runs it at every change.

    As a decorator, or as `widgets.interact(function, x=(0, 10))`. Arguments with a default value that
    are not named get a control from it. The function itself comes back unchanged.

    Example:
        @widgets.interact(frequency=(1, 100), amplitude=(0.0, 2.0))
        def show(frequency, amplitude):
            plot.line(t, amplitude * np.sin(2 * np.pi * frequency * t))
    """
    if function is None:
        return lambda f: interact(f, **controls)
    if not callable(function):
        raise TypeError("interact needs a function")
    parameters = inspect.signature(function).parameters
    named = any(p.kind is p.VAR_KEYWORD for p in parameters.values())
    for name in controls:
        if name not in parameters and not named:
            raise TypeError(f"{function.__name__} has no argument called {name}")
    chosen = {}
    for name, p in parameters.items():
        if p.kind in (p.VAR_KEYWORD, p.VAR_POSITIONAL):
            continue
        if p.kind is p.POSITIONAL_ONLY:
            raise TypeError(f"The argument {name} cannot be given by name")
        if name in controls:
            chosen[name] = _control(controls[name])
        elif p.default is p.empty:
            raise TypeError(f"The argument {name} needs a control")
        else:
            try:
                chosen[name] = _control(p.default)
            except TypeError:
                pass  # A default without a natural control stays as it is.
    for name in controls:
        if name not in chosen:
            chosen[name] = _control(controls[name])
    group = _Group(function, chosen)
    if not bridge.show_controls(group):
        function(**group.initial())
    return function
