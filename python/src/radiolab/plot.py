"""Interactive plots drawn by the app: zoom with two fingers, pan, place cursors.

    plot.line(x, y, title="Received signal", xlabel="Time (s)", ylabel="Amplitude")

Several series on the same axes:

    with plot.figure(title="Comparison", xlabel="Time (s)") as fig:
        fig.line(t, sent, label="sent")
        fig.scatter(t, received, label="received")

Several plots with the same time axis, whose zoom and cursors move together:

    with plot.panels(2, shared=True) as p:
        p[0].line(t, voltage)
        plot.spectrogram(x, on=p[1])

`on` draws any plot of this module in a panel instead of on its own. `plot.tabs` shows one plot at
a time, behind the names of the others.

A unit written in parentheses at the end of a label, as in "Time (s)", is also
used by the cursors. Outside the app the functions check their arguments and
return the figure without showing it.
"""

import itertools
import re
import time

import numpy as np

from radiolab_host import bridge

from .signals import Signal

__all__ = [
    "figure", "Figure", "line", "scatter", "step", "stem", "bar", "band", "histogram", "density", "ecdf", "boxes", "heatmap", "polar", "pdf", "cdf", "waveform", "spectrum",
    "psd", "spectrogram", "waterfall", "domains", "constellation", "eye", "autocorrelation", "regression", "residuals", "roc", "ber", "live", "Live", "live_waterfall", "LiveWaterfall", "panels", "tabs", "Panels",
]

COLORS = ("amber", "cyan", "rose", "violet")
# Beyond this many points a line is reduced to the extremes of each interval, as an oscilloscope does.
MAX_POINTS = 200_000
# Scattered points hide each other well before this number: beyond it a random part of them is drawn.
MAX_SCATTER = 20_000
_ids = itertools.count(1)


def _t(italian, english):
    return italian if bridge.settings.get("language") == "it" else english


def _numbers(values, what):
    a = np.asarray(values.samples if isinstance(values, Signal) else values)
    if a.ndim == 0:
        a = a.reshape(1)
    a = np.squeeze(a) if a.ndim > 1 and a.size == max(a.shape) else a
    if a.ndim != 1:
        raise ValueError(f"{what} must be one-dimensional, not {a.shape}")
    if np.iscomplexobj(a):
        raise ValueError(f"{what} is complex: plot its .real, .imag or abs(), or use waveform or constellation")
    if a.dtype == object:
        a = np.array([np.nan if v is None else v for v in a], dtype=float)
    a = a.astype(float)
    # Infinite values cannot be drawn: they leave a gap, as missing ones do.
    a[np.isinf(a)] = np.nan
    return a


def _axis(label):
    label = "" if label is None else str(label)
    unit = re.fullmatch(r"(.*\S)\s*[(\[]([^()\[\]]{1,12})[)\]]", label)
    return {"label": unit[1], "unit": unit[2]} if unit else {"label": label, "unit": ""}


def _names(x):
    """The names on the axis if x is made of texts, None otherwise."""
    if isinstance(x, str) or not hasattr(x, "__iter__") or not isinstance(next(iter(x), None), str):
        return None
    return [str(v) for v in x]


def _reduce(x, y):
    """Lowest and highest value of each interval, in order of time: narrow peaks survive."""
    n = len(y)
    if n <= MAX_POINTS:
        return x, y, False
    size = int(np.ceil(n / (MAX_POINTS // 2)))
    whole = n // size * size
    block = np.where(np.isnan(y[:whole]), 0, y[:whole]).reshape(-1, size)
    base = np.arange(0, whole, size)
    keep = np.unique(np.concatenate([base + block.argmin(1), base + block.argmax(1), np.arange(whole, n), [0, n - 1]]))
    return x[keep], y[keep], True


class Figure:
    """Series on the same axes. `show` sends it to the app; calling it again updates the same plot."""

    def __init__(self, title="", xlabel="", ylabel="", xlim=None, ylim=None, log=False, equal=False, logx=False, polar=False):
        self.id = next(_ids)
        self.title = str(title or "")
        self.xlabel, self.ylabel = xlabel, ylabel
        self.xlim, self.ylim = xlim, ylim
        #: Logarithmic vertical axis.
        self.log = bool(log)
        #: Logarithmic horizontal axis.
        self.logx = bool(logx)
        #: Same scale on both axes.
        self.equal = bool(equal)
        #: x is an angle in radians and y the distance from the centre.
        self.polar = bool(polar)
        self._names = None
        self._owner = None
        self._series = []
        self._guides = []
        self._heat = None
        self._shown = False

    def __enter__(self):
        return self

    def __exit__(self, kind, value, trace):
        if kind is None:
            self.show()

    def clear(self):
        """Removes what was drawn and keeps titles and axes, to draw something else."""
        self._series, self._guides, self._heat, self._names, self._shown = [], [], None, None, False
        return self

    def _positions(self, x):
        """Texts become the positions 0, 1, 2…, with their names on the axis."""
        names = _names(x)
        if names is None:
            return x
        self._names = self._names or []
        self._names += [n for n in dict.fromkeys(names) if n not in self._names]
        return [self._names.index(n) for n in names]

    def _add(self, draw, x, y, label, color, **more):
        if y is not None:
            x = self._positions(x)
        if y is None:
            if isinstance(getattr(x, "time", None), np.ndarray):
                x, y = x.time, x  # A signal, or a recording of a device.
            else:
                y = x
                x = getattr(y, "index", None) if type(y).__module__.startswith("pandas") else None
                x = np.arange(len(y)) if x is None or np.asarray(x).dtype.kind not in "iuf" else x
        x, y = _numbers(x, "x"), _numbers(y, "y")
        if len(x) != len(y):
            raise ValueError(f"x has {len(x)} values and y has {len(y)}")
        if color is not None and color not in COLORS:
            raise ValueError(f"color must be one of {', '.join(COLORS)}")
        reduced = False
        if draw == "line":
            if self.polar or len(x) > 1 and np.any(np.diff(x) < 0):
                draw = "path"  # Not a function of x: joined in the order given.
            else:
                x, y, reduced = _reduce(x, y)
        elif draw == "points" and len(x) > MAX_SCATTER:
            keep = np.sort(np.random.default_rng(0).choice(len(x), MAX_SCATTER, replace=False))
            x, y, reduced = x[keep], y[keep], True
        upper = more.pop("upper", None)
        if upper is not None:
            upper = _numbers(upper, "upper")
            if len(upper) != len(x):
                raise ValueError("The two edges of the band have different lengths")
        self._shown = False
        self._series.append({"draw": draw, "x": x, "y": y, "upper": upper, "label": str(label or ""), "color": color, "reduced": reduced, **more})
        return self

    def line(self, x, y=None, label="", color=None, dashed=False):
        return self._add("line", x, y, label, color, dashed=bool(dashed))

    def scatter(self, x, y=None, label="", color=None, size=3.0):
        return self._add("points", x, y, label, color, size=float(size))

    def step(self, x, y=None, label="", color=None):
        return self._add("step", x, y, label, color)

    def stem(self, x, y=None, label="", color=None):
        return self._add("stem", x, y, label, color)

    def bar(self, x, y=None, label="", color=None, width=None):
        """Bars centred on x, which can also be a list of names."""
        if y is not None and _names(x) is not None:
            x, width = self._positions(x), 0.7 if width is None else width
        if width is None:
            p = np.unique(_numbers(x if y is not None else np.arange(len(x)), "x"))
            width = float(np.min(np.diff(p))) if len(p) > 1 else 1.0
        return self._add("bars", x, y, label, color, width=float(width))

    def band(self, x, low, high, label="", color=None):
        """Shaded area between two curves, for example an interval."""
        return self._add("band", x, low, label, color, upper=high)

    def vline(self, x, label=""):
        """Vertical dashed line with a label."""
        self._shown = False
        self._guides.append({"value": float(x), "label": str(label), "vertical": True})
        return self

    def hline(self, y, label=""):
        """Horizontal dashed line with a label."""
        self._shown = False
        self._guides.append({"value": float(y), "label": str(label), "vertical": False})
        return self

    def heatmap(self, z, x=None, y=None, label="", low=None, high=None):
        """`z[row, column]`: rows follow y from bottom to top, columns follow x."""
        a = np.asarray(z, dtype=float)
        if a.ndim != 2 or min(a.shape) < 2:
            raise ValueError("A map needs a two-dimensional array of at least 2 × 2 values")
        rows, columns = a.shape
        x = np.arange(columns) if x is None else _numbers(x, "x")
        y = np.arange(rows) if y is None else _numbers(y, "y")
        if len(x) != columns or len(y) != rows:
            raise ValueError(f"The map is {rows} × {columns}, but y has {len(y)} values and x has {len(x)}")
        # More cells than pixels only cost memory: neighbouring ones are merged keeping the highest.
        for axis, limit in ((0, 256), (1, 400)):
            size = int(np.ceil(a.shape[axis] / limit))
            if size > 1:
                starts = np.arange(0, a.shape[axis], size)
                a = np.maximum.reduceat(a, starts, axis=axis)
                if axis == 0:
                    y = np.linspace(y[0], y[-1], len(starts))
                else:
                    x = np.linspace(x[0], x[-1], len(starts))
        finite = a[np.isfinite(a)]
        if len(finite) == 0:
            raise ValueError("The map contains no valid values")
        lo = float(finite.min() if low is None else low)
        hi = float(finite.max() if high is None else high)
        self._shown = False
        self._heat = {"x": x, "y": y, "z": a, "label": str(label), "low": lo, "high": hi if hi > lo else lo + 1}
        return self

    def _describe(self, put):
        if not self._series and self._heat is None:
            raise ValueError("The figure is empty")
        if self.polar and (self._heat is not None or any(s["draw"] not in ("line", "path", "points") for s in self._series)):
            raise ValueError("A polar plot can only hold lines and points")
        x, y = _axis(self.xlabel), _axis(self.ylabel)
        for axis, limits in ((x, self.xlim), (y, self.ylim)):
            if limits is not None:
                axis["min"], axis["max"] = (None if v is None else float(v) for v in limits)
        x["log"], y["log"] = self.logx, self.log
        if self._names:
            x["names"] = self._names
        series = []
        for s in self._series:
            one = {k: v for k, v in s.items() if k not in ("x", "y", "upper") and v is not None}
            one["x"], one["y"] = put(s["x"]), put(s["y"])
            if s["upper"] is not None:
                one["upper"] = put(s["upper"])
            series.append(one)
        header = {"title": self.title, "x": x, "y": y, "equal": self.equal, "polar": self.polar, "series": series, "guides": self._guides}
        if self._heat is not None:
            h = self._heat
            header["heat"] = {"x": put(h["x"]), "y": put(h["y"]), "z": put(h["z"]), "label": h["label"], "low": h["low"], "high": h["high"]}
        return header

    def show(self):
        """Sends the figure to the app. A figure inside panels is sent with the others."""
        if self._owner is None:
            _send(self)
        return self

    def svg(self):
        """The drawing as SVG text, on a white background. It works inside the app only."""
        header, blob = _pack(self)
        return bridge.call("plot.svg", blob, **header)[0]


class Panels:
    """Several figures shown together: `p[0]` is the first. Best used in a `with` block, which shows them at the end."""

    def __init__(self, figures, columns=1, shared=False, title="", tabs=False):
        self.id = next(_ids)
        self.title = str(title or "")
        self.columns, self.shared, self.tabs = int(columns), bool(shared), bool(tabs)
        self._figures = list(figures)
        self._shown = False
        for f in self._figures:
            f._owner = self

    def __getitem__(self, position):
        return self._figures[position]

    def __len__(self):
        return len(self._figures)

    def __enter__(self):
        return self

    def __exit__(self, kind, value, trace):
        if kind is None:
            self.show()

    def _describe(self, put):
        return {"title": self.title, "panels": {"columns": self.columns, "shared": self.shared, "tabs": self.tabs, "plots": [f._describe(put) for f in self._figures]}}

    def show(self):
        """Sends all the figures to the app; calling it again updates them."""
        _send(self)
        return self

    svg = Figure.svg


def _pack(figure):
    parts, offset = [], 0

    def put(array):
        nonlocal offset
        data = np.ascontiguousarray(array, dtype="<f8").tobytes()
        parts.append(data)
        place = [offset, len(data) // 8]
        offset += len(data) // 8
        return place

    header = figure._describe(put)
    return {"figure": figure.id, **header}, b"".join(parts)


def _send(figure):
    header, blob = _pack(figure)
    bridge.emit({"type": "plot", **header}, blob)
    figure._shown = True


def figure(title="", xlabel="", ylabel="", xlim=None, ylim=None, log=False, equal=False, logx=False, polar=False):
    """An empty figure to fill, best used in a `with` block, which shows it at the end. `log` and `logx` make the vertical and the horizontal axis logarithmic."""
    return Figure(title, xlabel, ylabel, xlim, ylim, log, equal, logx, polar)


def panels(rows=1, columns=1, title="", shared=False):
    """`rows` × `columns` empty figures shown as one. With `shared` the horizontal axes cover the same range, and zoom and cursors move together. On a narrow screen they go one under the other."""
    if not (1 <= rows <= 12 and 1 <= columns <= 4):
        raise ValueError("Between 1 and 12 rows and between 1 and 4 columns")
    return Panels([Figure() for _ in range(rows * columns)], columns, shared, title)


def tabs(*names, title=""):
    """An empty figure for each name, shown one at a time: a tap on a name changes figure."""
    if not names:
        raise ValueError("At least one name is needed")
    return Panels([Figure(n) for n in names], title=title, tabs=True)


_AXES = ("title", "xlabel", "ylabel", "xlim", "ylim", "log", "equal", "logx", "polar", "on")


def _open(on=None, **axes):
    """A new figure, or the panel `on` with these titles and axes where it has none of its own."""
    if on is None:
        return Figure(**axes)
    if not isinstance(on, Figure):
        raise TypeError("on must be a figure, such as one of plot.panels")
    for name, value in axes.items():
        if not getattr(on, name):
            setattr(on, name, value)
    return on


def _split(options, **defaults):
    axes = {k: options.pop(k) for k in _AXES if k in options}
    return {**defaults, **{k: v for k, v in axes.items() if v is not None}}


def _simple(draw, x, y, options):
    axes = _split(options)
    if isinstance(getattr(x, "time", None), np.ndarray) and y is None:
        axes.setdefault("xlabel", _t("Tempo (s)", "Time (s)"))
    f = _open(**axes)
    getattr(f, draw)(x, y, **options)
    return f.show()


def line(x, y=None, **options):
    """Line through the points. With one argument the horizontal axis is time for a Signal, the index otherwise."""
    return _simple("line", x, y, options)


def scatter(x, y=None, **options):
    """Separate points. Beyond 20,000 a random part of them is drawn."""
    return _simple("scatter", x, y, options)


def step(x, y=None, **options):
    """Every value holds until the next one."""
    return _simple("step", x, y, options)


def stem(x, y=None, **options):
    """Vertical lines from zero, for values that exist only at some points."""
    return _simple("stem", x, y, options)


def bar(x, y=None, **options):
    """Bars centred on x, which can also be a list of names."""
    return _simple("bar", x, y, options)


def band(x, low, high, **options):
    """Shaded area between two curves."""
    axes = _split(options)
    return _open(**axes).band(x, low, high, **options).show()


def heatmap(z, x=None, y=None, **options):
    """Coloured map of `z[row, column]`: rows follow y from bottom to top, columns follow x."""
    axes = _split(options)
    return _open(**axes).heatmap(z, x, y, **options).show()


def polar(angle, radius=None, degrees=False, **options):
    """Values around a centre, for example the pattern of an antenna. Angles are in radians, or in `degrees`, counterclockwise from the right. `ylim` sets the values at the centre and at the edge."""
    if radius is None:
        radius = angle
        angle = np.linspace(0, 360 if degrees else 2 * np.pi, len(radius))
    a = _numbers(angle, "angle")
    draw = "scatter" if options.pop("scatter", False) else "line"
    f = _open(polar=True, **_split(options))
    f.polar = True
    return getattr(f, draw)(np.deg2rad(a) if degrees else a, radius, **options).show()


# Statistics

def _valid(values):
    a = _numbers(values, "values")
    a = a[np.isfinite(a)]
    if len(a) == 0:
        raise ValueError("There are no valid values")
    return a


def histogram(values, bins="auto", density=False, **options):
    """Counts per interval, or a density of total area 1. Missing values are left out."""
    a = _valid(values)
    if isinstance(bins, str) and bins == "auto":
        edges = np.histogram_bin_edges(a, "auto")
        bins = min(200, max(1, len(edges) - 1))
        # Whole numbers, such as RSSI in dBm, get bins that are whole numbers wide: no comb effect.
        if np.all(a == np.round(a)):
            width = max(1, int(np.ceil((np.ptp(a) + 1) / max(bins, 1))))
            bins = np.arange(a.min() - 0.5, a.max() + width + 0.5, width)
    counts, edges = np.histogram(a, bins, density=density)
    axes = _split(options, ylabel=_t("Densità", "Density") if density else _t("Conteggio", "Count"))
    return _open(**axes).bar((edges[:-1] + edges[1:]) / 2, counts, width=float(edges[1] - edges[0]), **options).show()


def density(values, **options):
    """Smooth estimate of the density, with a Gaussian kernel."""
    from scipy.stats import gaussian_kde
    a = _valid(values)
    if np.ptp(a) == 0:
        raise ValueError("The values do not vary")
    kernel = gaussian_kde(a)
    margin = 3 * np.sqrt(kernel.covariance[0, 0])
    x = np.linspace(a.min() - margin, a.max() + margin, 400)
    axes = _split(options, ylabel=_t("Densità", "Density"))
    return _open(**axes).line(x, kernel(x), **options).show()


def ecdf(values, **options):
    """Share of the values not above x."""
    a = np.sort(_valid(values))
    axes = _split(options, ylabel=_t("Frazione dei valori", "Fraction of the values"), ylim=(0, 1.02))
    return _open(**axes).step(np.concatenate([[a[0]], a]), np.arange(len(a) + 1) / len(a), **options).show()


def _support(distribution):
    x = np.array([distribution.ppf(0.0005), distribution.ppf(0.9995)], dtype=float)
    return x[0] - 0.05 * np.ptp(x), x[1] + 0.05 * np.ptp(x)


def pdf(distribution, data=None, **options):
    """Density of a distribution of scipy.stats, such as `norm(0, 1)`, or the probability of each value if it is discrete. `data` adds the histogram of a sample."""
    discrete = hasattr(distribution.dist, "pmf")
    low, high = _support(distribution)
    label = options.pop("label", "") or _t("modello", "model")
    f = _open(**_split(options, ylabel=_t("Probabilità", "Probability") if discrete else _t("Densità", "Density")))
    if data is not None:
        a = _valid(data)
        low, high = min(low, a.min()), max(high, a.max())
        if discrete:
            x, n = np.unique(a, return_counts=True)
            f.bar(x, n / len(a), label=_t("dati", "data"), color="violet", width=1.0)
        else:
            n, edges = np.histogram(a, min(200, len(np.histogram_bin_edges(a, "auto")) - 1), density=True)
            f.bar((edges[:-1] + edges[1:]) / 2, n, label=_t("dati", "data"), color="violet", width=float(edges[1] - edges[0]))
    if discrete:
        x = np.arange(np.floor(low), np.ceil(high) + 1)
        return f.stem(x, distribution.pmf(x), label=label, **options).show()
    x = np.linspace(low, high, 500)
    return f.line(x, distribution.pdf(x), label=label, **options).show()


def cdf(distribution, data=None, **options):
    """Probability of a value not above x, for a distribution of scipy.stats. `data` adds the share of a sample."""
    low, high = _support(distribution)
    label = options.pop("label", "") or _t("modello", "model")
    f = _open(**_split(options, ylabel=_t("Probabilità cumulata", "Cumulative probability"), ylim=(0, 1.02)))
    if data is not None:
        a = np.sort(_valid(data))
        low, high = min(low, a[0]), max(high, a[-1])
        f.step(np.concatenate([[a[0]], a]), np.arange(len(a) + 1) / len(a), label=_t("dati", "data"), color="violet")
    x = np.linspace(low, high, 500)
    return f.line(x, distribution.cdf(x), label=label, **options).show()


def boxes(groups, positions=None, width=None, names=None, **options):
    """A box for each group of values, at the given positions or with the given names: median, quartiles, and whiskers to the farthest value within 1.5 times the height of the box. What lies beyond is drawn point by point."""
    data = [_valid(g) for g in groups]
    if not data:
        raise ValueError("At least one group is needed")
    x = _numbers(range(1, len(data) + 1) if positions is None else positions, "positions")
    if len(x) != len(data):
        raise ValueError(f"There are {len(data)} groups and {len(x)} positions")
    if width is None:
        width = 0.6 * float(np.min(np.diff(np.unique(x)))) if len(np.unique(x)) > 1 else 0.6
    h, gap = width / 2, np.nan
    px, py, mx, my, ox, oy = [], [], [], [], [], []
    for c, a in zip(x, data):
        q1, m, q3 = np.percentile(a, [25, 50, 75])
        inside = a[(a >= q1 - 1.5 * (q3 - q1)) & (a <= q3 + 1.5 * (q3 - q1))]
        low, high = min(inside.min(), q1), max(inside.max(), q3)
        px += [c - h, c + h, c + h, c - h, c - h, gap, c, c, gap, c, c, gap, c - h / 2, c + h / 2, gap, c - h / 2, c + h / 2, gap]
        py += [q1, q1, q3, q3, q1, gap, q1, low, gap, q3, high, gap, low, low, gap, high, high, gap]
        mx += [c - h, c + h, gap]
        my += [m, m, gap]
        far = np.setdiff1d(a, inside)
        ox += [c] * len(far)
        oy += list(far)
    f = _open(**_split(options))
    if names is not None:
        if len(names) != len(data):
            raise ValueError(f"There are {len(data)} groups and {len(names)} names")
        f._names, first = [str(n) for n in names], x.min()
        if positions is not None:
            raise ValueError("Choose between positions and names")
        px, mx, ox = np.array(px) - first, np.array(mx) - first, np.array(ox) - first
    f._add("path", np.array(px), np.array(py), _t("quartili ed estremi", "quartiles and extremes"), "cyan")
    f._add("path", np.array(mx), np.array(my), _t("mediana", "median"), "amber")
    if len(ox):
        f.scatter(ox, oy, label=_t("valori isolati", "outlying values"), color="violet")
    return f.show()


def regression(model, confidence=0.95, **options):
    """Data, line, confidence band of the line and band of single observations. For a path loss the axis is the logarithm of the distance."""
    from .stats import PathLoss
    path = isinstance(model, PathLoss)
    axes = _split(options, **({"xlabel": _t("log₁₀(distanza / 1 m)", "log₁₀(distance / 1 m)"), "ylabel": "RSSI (dBm)"} if path else {}))
    x = np.linspace(model.x.min(), model.x.max(), 200)
    percent = f"{100 * confidence:g}%"
    f = _open(**axes)
    f.band(x, *model.band(x, confidence, prediction=True), label=_t(f"singole misure, {percent}", f"single values, {percent}"), color="violet")
    f.band(x, *model.band(x, confidence), label=_t(f"retta, {percent}", f"line, {percent}"), color="cyan")
    f.line(x, model.predict(x), label=_t("retta stimata", "fitted line"), color="cyan")
    return f.scatter(model.x, model.y, label=_t("dati", "data"), color="amber").show()


def residuals(model, **options):
    """Differences between data and line. Any visible pattern means the model misses something."""
    axes = _split(options, xlabel=_t("Valore stimato", "Fitted value"), ylabel=_t("Residuo", "Residual"))
    return _open(**axes).scatter(model.predict(model.x), model.residuals, **options).hline(0).show()


def roc(curve, **options):
    """ROC curve: detection against false alarm."""
    axes = _split(options, xlabel=_t("Falso allarme", "False alarm"), ylabel=_t("Rivelazione", "Detection"), xlim=(0, 1), ylim=(0, 1.02))
    f = _open(**axes).line(curve.false_alarm, curve.detection, label=f"AUC = {curve.auc:.3f}", **options)
    return f.line([0, 1], [0, 1], label=_t("a caso", "by chance"), color="violet", dashed=True).show()


def ber(points, label="", **options):
    """Results of dsp.ber_simulate with their intervals, next to the theory."""
    points = sorted(points, key=lambda p: p.ebn0_db)
    if not points:
        raise ValueError("There are no points")
    x = np.array([p.ebn0_db for p in points])

    def positive(values):
        a = np.array(values, dtype=float)
        a[a <= 0] = np.nan
        return a

    axes = _split(options, xlabel="Eb/N0 (dB)", ylabel="BER", log=True)
    f = _open(**axes).line(x, positive([p.theory for p in points]), label=_t("teoria", "theory"), color="cyan")
    f.band(x, positive([max(p.low, 0.1 / p.bits) for p in points]), positive([p.high for p in points]), label=_t("intervallo", "interval"), color="amber")
    return f.scatter(x, positive([p.ber for p in points]), label=label or _t("simulazione", "simulation"), color="amber").show()


# Signals

def waveform(signal, **options):
    """The signal over time. I and Q are drawn as two lines; Sub-GHz recordings as on and off."""
    axes = _split(options, xlabel=_t("Tempo (s)", "Time (s)"), ylabel=_t("Ampiezza", "Amplitude"))
    if hasattr(signal, "durations"):
        axes["xlabel"] = _t("Tempo (ms)", "Time (ms)")
        axes["ylabel"] = _t("Portante", "Carrier")
        axes.setdefault("ylim", (-0.1, 1.2))
        t, level = signal.levels()
        return _open(**axes).step(t / 1000, level, **options).show()
    if not isinstance(signal, Signal):
        raise TypeError("waveform needs a signals.Signal: for plain arrays use plot.line")
    f = _open(**axes)
    if signal.is_complex:
        return f.line(signal.time, signal.samples.real, label="I").line(signal.time, signal.samples.imag, label="Q").show()
    return f.line(signal, **options).show()


def _draw_spectrum(s, options, name):
    axes = _split(options, xlabel=_t("Frequenza (Hz)", "Frequency (Hz)"), ylabel=f"{name} ({s.unit})")
    top = float(np.max(s.values))
    axes.setdefault("ylim", (max(float(np.min(s.values)), top - 100) - 3, top + 5))
    return _open(**axes).line(s.frequencies, s.values, **options).show()


def spectrum(x, sample_rate=None, window="hann", **options):
    """Amplitude spectrum in decibels, from a signal or from the result of dsp.spectrum."""
    from . import dsp
    s = x if isinstance(x, dsp.Spectrum) else dsp.spectrum(x, sample_rate, window)
    return _draw_spectrum(s, options, _t("Ampiezza", "Amplitude"))


def psd(x, sample_rate=None, segment=1024, **options):
    """Power spectral density in decibels per hertz."""
    from . import dsp
    s = x if isinstance(x, dsp.Spectrum) else dsp.psd(x, sample_rate, segment)
    return _draw_spectrum(s, options, _t("Densità di potenza", "Power density"))


def spectrogram(x, sample_rate=None, nfft=256, hop=None, span=60, **options):
    """Frequency content over time. `span` is how many decibels below the maximum are coloured."""
    s = _falling(x, sample_rate, nfft, hop)
    axes = _split(options, xlabel=_t("Tempo (s)", "Time (s)"), ylabel=_t("Frequenza (Hz)", "Frequency (Hz)"))
    top = float(np.max(s.db))
    return _open(**axes).heatmap(s.db, s.times, s.frequencies, label="dB", low=top - span, high=top).show()


def _falling(x, sample_rate, nfft, hop):
    from . import dsp
    s = x if isinstance(x, dsp.Spectrogram) else dsp.spectrogram(x, sample_rate, nfft, hop)
    if len(s.times) < 2:
        raise ValueError("The signal is too short for this nfft: choose a smaller one")
    return s


def waterfall(x, sample_rate=None, nfft=256, hop=None, span=60, **options):
    """The spectrogram as radio receivers show it: frequency from left to right, time upwards, so the latest instant is at the top."""
    s = _falling(x, sample_rate, nfft, hop)
    axes = _split(options, xlabel=_t("Frequenza (Hz)", "Frequency (Hz)"), ylabel=_t("Tempo (s)", "Time (s)"))
    top = float(np.max(s.db))
    return _open(**axes).heatmap(np.asarray(s.db).T, s.frequencies, s.times, label="dB", low=top - span, high=top).show()


def domains(x, nfft=256, title=""):
    """The same signal in time, in frequency and in both: a tap on a name changes view."""
    if not isinstance(x, Signal):
        raise TypeError("domains needs a signals.Signal")
    p = tabs(_t("Tempo", "Time"), _t("Frequenza", "Frequency"), _t("Tempo e frequenza", "Time and frequency"), title=title)
    waveform(x, on=p[0])
    spectrum(x, on=p[1])
    spectrogram(x, nfft=min(nfft, max(16, len(x.samples) // 8)), on=p[2])
    return p.show()


def constellation(symbols, reference=None, **options):
    """Decision samples on the IQ plane, optionally with the ideal points."""
    z = np.asarray(getattr(symbols, "symbols", symbols)).astype(complex)
    axes = _split(options, xlabel="I", ylabel="Q", equal=True)
    f = _open(**axes)
    f.scatter(z.real, z.imag, label=_t("ricevuti", "received"), color="cyan", size=2.2)
    if reference is not None:
        r = np.unique(np.asarray(getattr(reference, "symbols", reference)).astype(complex))
        f.scatter(r.real, r.imag, label=_t("ideali", "ideal"), color="amber", size=5)
    return f.show()


def eye(x, samples_per_symbol=None, traces=100, **options):
    """Overlapped symbols: the more open the eye, the wider the margin. Complex signals show their real part."""
    from . import dsp
    pieces = np.real(dsp.eye(x, samples_per_symbol))[:traces]
    width = pieces.shape[1]
    t = np.linspace(0, 2, width)
    axes = _split(options, xlabel=_t("Tempo (simboli)", "Time (symbols)"), ylabel=_t("Ampiezza", "Amplitude"))
    # One line with gaps: far lighter than a hundred separate series.
    x_all = np.concatenate([np.append(t, np.nan)] * len(pieces))
    y_all = np.column_stack([pieces, np.full(len(pieces), np.nan)]).ravel()
    f = _open(**axes)
    f._series.append({"draw": "path", "x": x_all, "y": y_all, "upper": None, "label": "", "color": "cyan", "reduced": False})
    return f.show()


def autocorrelation(x, max_lag=100, **options):
    """Autocorrelation with the band where values cannot be told apart from zero (95%)."""
    from . import dsp
    a = np.asarray(x, dtype=float)
    a = a[np.isfinite(a)]
    r = dsp.autocorrelation(a, max_lag)
    lags = np.arange(len(r))
    limit = 2 / np.sqrt(len(a))
    axes = _split(options, xlabel=_t("Ritardo (campioni)", "Lag (samples)"), ylabel=_t("Autocorrelazione", "Autocorrelation"))
    f = _open(**axes).band(lags, np.full(len(r), -limit), np.full(len(r), limit), label=_t("compatibile con zero", "compatible with zero"), color="violet")
    return f.stem(lags, r, label=_t("autocorrelazione", "autocorrelation"), color="cyan").show()


class Live:
    """A plot redrawn while data arrive, at most a few times a second however fast they are added."""

    def __init__(self, title="", xlabel="", ylabel="", window=None, ylim=None, scatter=False, every=0.25):
        self.figure = Figure(title, xlabel, ylabel, ylim=ylim)
        self.window = window
        self.every = float(every)
        self._draw = "points" if scatter else "line"
        self._data = {}
        self._last = 0.0

    def add(self, x, y, label=""):
        """Adds one point, or an array of points, to the series called `label`."""
        xs, ys = self._data.setdefault(str(label), ([], []))
        new_x, new_y = np.atleast_1d(x), np.atleast_1d(y)
        if len(new_x) != len(new_y):
            raise ValueError(f"x has {len(new_x)} values and y has {len(new_y)}")
        xs.extend(new_x.tolist())
        ys.extend(new_y.tolist())
        if time.monotonic() - self._last >= self.every:
            self.show()

    def show(self):
        """Redraws at once. With a `window` only the last stretch of that length on the horizontal axis is shown."""
        latest = max((xs[-1] for xs, _ in self._data.values() if xs), default=None)
        if latest is None:
            return
        self._last = time.monotonic()
        self.figure._series = []
        for label, (xs, ys) in self._data.items():
            if self.window is not None:
                old = next((i for i, v in enumerate(xs) if v >= latest - self.window), len(xs))
                del xs[:old], ys[:old]
            if xs:
                self.figure._add(self._draw, xs, ys, label, None, **({"size": 3.0} if self._draw == "points" else {"dashed": False}))
        self.figure.show()

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.show()


def live(title="", xlabel="", ylabel="", window=None, ylim=None, scatter=False, every=0.25):
    """A plot to be filled while data arrive. Use it in a `with` block, which draws the last points at the end.

    with plot.live("RSSI", "Time (s)", "dBm", window=30) as view:
        for p in ble.stream("My Flipper", duration=60):
            view.add(p.time - start, p.rssi)
    """
    return Live(title, xlabel, ylabel, window, ylim, scatter, every)


class LiveWaterfall:
    """A map that grows one row at a time and keeps the last `rows`, redrawn at most a few times a second."""

    def __init__(self, x, title="", xlabel="", ylabel="", label="", rows=120, low=None, high=None, every=0.25):
        self.figure = Figure(title, xlabel, ylabel or _t("Tempo (s)", "Time (s)"))
        self.x = _numbers(x, "x")
        self.rows = int(rows)
        self.every = float(every)
        self.label, self.low, self.high = label, low, high
        self._kept = []
        self._last = 0.0
        self._start = time.monotonic()

    def add(self, values, at=None):
        """Adds a row measured at the time `at`, by default the seconds since the plot was created."""
        row = _numbers(values, "values")
        if len(row) != len(self.x):
            raise ValueError(f"The row has {len(row)} values and x has {len(self.x)}")
        self._kept.append((time.monotonic() - self._start if at is None else float(at), row))
        del self._kept[:-self.rows]
        if time.monotonic() - self._last >= self.every:
            self.show()

    def show(self):
        """Redraws at once."""
        if len(self._kept) < 2:
            return
        self._last = time.monotonic()
        self.figure.clear().heatmap(np.array([r for _, r in self._kept]), self.x, [t for t, _ in self._kept], self.label, self.low, self.high).show()

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.show()


def live_waterfall(x, title="", xlabel="", ylabel="", label="", rows=120, low=None, high=None, every=0.25):
    """A waterfall to be filled while data arrive, one row of values for the positions `x` at a time. Fix `low` and `high` to keep the same colours.

    with plot.live_waterfall(frequencies, label="dB", low=-80, high=0) as view:
        for block in blocks:
            view.add(dsp.spectrum(block, rate).values)
    """
    return LiveWaterfall(x, title, xlabel, ylabel, label, rows, low, high, every)
