"""Statistics for measurements: description, intervals, regression, path loss, resampling and detection.

Missing values are NaN and are left out of every computation. In RSSI readings
127 means "not available": use `clean_rssi`, which `fit_path_loss` applies by itself.
"""

from collections import namedtuple

import numpy as np

__all__ = [
    "RSSI_UNAVAILABLE", "clean_rssi", "describe", "Description", "Interval", "mean_interval", "effective_size", "wilson",
    "bootstrap", "Bootstrap", "monte_carlo", "welch_test", "WelchTest", "fit_normal", "NormalFit", "linear_regression",
    "Regression", "fit_path_loss", "PathLoss", "simulate_path_loss", "roc", "roc_theory", "Roc", "dbm_to_mw", "mw_to_dbm",
    "mean_power_dbm",
]

#: Value the Bluetooth standard uses for "RSSI not available".
RSSI_UNAVAILABLE = 127


class Interval(namedtuple("Interval", "low high")):
    def __contains__(self, value):
        return self.low <= value <= self.high

    def __str__(self):
        return f"[{self.low:.4g}, {self.high:.4g}]"


def _finite(x):
    a = np.asarray(x, dtype=float).ravel()
    return a[np.isfinite(a)]


def clean_rssi(values):
    """RSSI as floating-point dBm, with NaN where the reading was missing (None or 127)."""
    a = np.array([np.nan if v is None else v for v in np.asarray(values, dtype=object).ravel()], dtype=float)
    a[a == RSSI_UNAVAILABLE] = np.nan
    return a


def dbm_to_mw(dbm):
    """From dBm to milliwatts."""
    return 10 ** (np.asarray(dbm, dtype=float) / 10)


def mw_to_dbm(milliwatt):
    """From milliwatts to dBm."""
    return 10 * np.log10(np.asarray(milliwatt, dtype=float))


def mean_power_dbm(dbm):
    """Mean of the powers in milliwatts, expressed in dBm. It is never below the mean of the dBm values."""
    return float(mw_to_dbm(np.mean(dbm_to_mw(_finite(dbm)))))


# Description and intervals

class Description(namedtuple("Description", "n missing mean sd median low high effective_n")):
    def __str__(self):
        return (f"n = {self.n} ({self.missing} missing, about {self.effective_n:.0f} effective)\n"
                f"mean {self.mean:.4g}, median {self.median:.4g}, standard deviation {self.sd:.4g}\n"
                f"from {self.low:.4g} to {self.high:.4g}")


def describe(x):
    """Count, mean, spread, extremes and effective size, leaving out missing values."""
    a = np.asarray(x, dtype=float).ravel()
    f = _finite(a)
    if len(f) == 0:
        raise ValueError("There are no valid values")
    return Description(
        len(f), len(a) - len(f), float(f.mean()), float(f.std(ddof=1)) if len(f) > 1 else 0.0, float(np.median(f)),
        float(f.min()), float(f.max()), effective_size(f) if len(f) > 2 else float(len(f)),
    )


def effective_size(x):
    """How many independent samples carry the same information about the mean: n / (1 + 2·Σρ).

    The autocorrelation is summed until it can no longer be told apart from zero.
    """
    from .dsp import autocorrelation
    f = _finite(x)
    n = len(f)
    if n < 3:
        return float(n)
    r = autocorrelation(f, max(1, n // 3))[1:]
    below = np.flatnonzero(r < 2 / np.sqrt(n))
    total = float(np.sum(r[:below[0]] if len(below) else r))
    return float(np.clip(n / (1 + 2 * total), 2, n))


def mean_interval(x, confidence=0.95, autocorrelated=False):
    """Confidence interval of the mean (Student's t). With `autocorrelated` it uses the effective size."""
    from scipy.stats import t
    f = _finite(x)
    if len(f) < 2:
        raise ValueError("At least two valid values are needed")
    n = effective_size(f) if autocorrelated else len(f)
    half = t.ppf(0.5 + confidence / 2, n - 1) * f.std(ddof=1) / np.sqrt(n)
    return Interval(float(f.mean() - half), float(f.mean() + half))


def wilson(successes, trials, confidence=0.95):
    """Interval for a proportion, valid even with zero successes."""
    from scipy.stats import norm
    if trials == 0:
        return Interval(0.0, 1.0)
    z = norm.ppf(0.5 + confidence / 2)
    p = successes / trials
    den = 1 + z * z / trials
    mid = (p + z * z / (2 * trials)) / den
    half = z * np.sqrt(p * (1 - p) / trials + z * z / (4 * trials ** 2)) / den
    return Interval(0.0 if successes == 0 else float(max(0, mid - half)), 1.0 if successes == trials else float(min(1, mid + half)))


Bootstrap = namedtuple("Bootstrap", "estimate interval replicates")


def bootstrap(x, statistic=np.mean, replicates=2000, confidence=0.95, seed=None):
    """Percentile interval of any statistic, by resampling. It assumes independent values."""
    f = _finite(x)
    if len(f) < 2:
        raise ValueError("At least two valid values are needed")
    rng = np.random.default_rng(seed)
    values = np.array([statistic(f[rng.integers(0, len(f), len(f))]) for _ in range(replicates)], dtype=float)
    low, high = np.quantile(values, [0.5 - confidence / 2, 0.5 + confidence / 2])
    return Bootstrap(float(statistic(f)), Interval(float(low), float(high)), values)


def monte_carlo(experiment, trials=1000, seed=None):
    """Repeats experiment(rng) and returns the results as an array. The same seed gives the same results."""
    rng = np.random.default_rng(seed)
    return np.array([experiment(rng) for _ in range(trials)])


class WelchTest(namedtuple("WelchTest", "difference interval p_value degrees_of_freedom")):
    def __str__(self):
        return f"difference {self.difference:.4g}, interval {self.interval}, p = {self.p_value:.3g}"


def welch_test(a, b, confidence=0.95, autocorrelated=False):
    """Compares two means without assuming equal variances: the difference is a − b."""
    from scipy.stats import t
    x, y = _finite(a), _finite(b)
    if len(x) < 2 or len(y) < 2:
        raise ValueError("At least two valid values per group are needed")
    nx, ny = (effective_size(x), effective_size(y)) if autocorrelated else (len(x), len(y))
    vx, vy = x.var(ddof=1) / nx, y.var(ddof=1) / ny
    if vx + vy == 0:
        raise ValueError("The values do not vary")
    df = (vx + vy) ** 2 / (vx ** 2 / (nx - 1) + vy ** 2 / (ny - 1))
    d, se = float(x.mean() - y.mean()), np.sqrt(vx + vy)
    half = t.ppf(0.5 + confidence / 2, df) * se
    return WelchTest(d, Interval(float(d - half), float(d + half)), float(2 * t.sf(abs(d) / se, df)), float(df))


NormalFit = namedtuple("NormalFit", "mean sigma log_likelihood")


def fit_normal(x):
    """Maximum likelihood estimates of a normal distribution (sigma divides by n)."""
    f = _finite(x)
    s = float(f.std())
    if len(f) < 2 or s == 0:
        raise ValueError("At least two different values are needed")
    return NormalFit(float(f.mean()), s, float(-len(f) * (np.log(s) + 0.5 * np.log(2 * np.pi) + 0.5)))


# Regression

class Regression:
    """Least-squares line y = intercept + slope·x."""

    def __init__(self, x, y):
        a, b = np.asarray(x, dtype=float).ravel(), np.asarray(y, dtype=float).ravel()
        if len(a) != len(b):
            raise ValueError(f"x has {len(a)} values and y has {len(b)}")
        keep = np.isfinite(a) & np.isfinite(b)
        self.x, self.y = a[keep], b[keep]
        self.n = len(self.x)
        if self.n < 3:
            raise ValueError("At least three points are needed")
        self._mean = self.x.mean()
        self._sxx = np.sum((self.x - self._mean) ** 2)
        if self._sxx == 0:
            raise ValueError("The x values are all equal")
        self.slope = float(np.sum((self.x - self._mean) * (self.y - self.y.mean())) / self._sxx)
        self.intercept = float(self.y.mean() - self.slope * self._mean)
        self.residuals = self.y - self.predict(self.x)
        rss = np.sum(self.residuals ** 2)
        self.sigma = float(np.sqrt(rss / (self.n - 2)))
        tss = np.sum((self.y - self.y.mean()) ** 2)
        self.r2 = float(1 - rss / tss) if tss > 0 else 1.0
        self.slope_error = float(self.sigma / np.sqrt(self._sxx))
        self.intercept_error = float(self.sigma * np.sqrt(1 / self.n + self._mean ** 2 / self._sxx))

    def predict(self, x):
        """Value of the line at x."""
        return self.intercept + self.slope * np.asarray(x, dtype=float)

    def _t(self, confidence):
        from scipy.stats import t
        return t.ppf(0.5 + confidence / 2, self.n - 2)

    def slope_interval(self, confidence=0.95):
        half = self._t(confidence) * self.slope_error
        return Interval(float(self.slope - half), float(self.slope + half))

    def band(self, x, confidence=0.95, prediction=False):
        """(low, high) around the line: for the mean, or for a single new observation with `prediction`."""
        x = np.asarray(x, dtype=float)
        spread = 1 / self.n + (x - self._mean) ** 2 / self._sxx + (1 if prediction else 0)
        half = self._t(confidence) * self.sigma * np.sqrt(spread)
        return self.predict(x) - half, self.predict(x) + half

    def summary(self):
        """Results in words, ready to print."""
        return (f"y = {self.intercept:.4g} + {self.slope:.4g}·x   (n = {self.n})\n"
                f"slope {self.slope:.4g}, 95% interval {self.slope_interval()}\n"
                f"residual standard deviation {self.sigma:.4g}, R² = {self.r2:.3f}")

    def __repr__(self):
        return f"<{type(self).__name__} {self.summary()}>"


def linear_regression(x, y):
    """Fits a least-squares line. See Regression for what it returns."""
    return Regression(x, y)


class PathLoss(Regression):
    """RSSI(d) = P₀ − 10·n·log₁₀(d): a line in log₁₀ of the distance."""

    def __init__(self, distance, rssi):
        self.distance = np.asarray(distance, dtype=float).ravel()
        self.rssi = clean_rssi(rssi)
        if np.any(self.distance <= 0):
            raise ValueError("Distances must be positive, in metres")
        super().__init__(np.log10(self.distance), self.rssi)

    @property
    def exponent(self):
        return -self.slope / 10

    @property
    def p0(self):
        """Expected RSSI at one metre, in dBm."""
        return self.intercept

    def exponent_interval(self, confidence=0.95):
        low, high = self.slope_interval(confidence)
        return Interval(-high / 10, -low / 10)

    def rssi_at(self, distance):
        """Expected RSSI at a distance in metres."""
        return self.predict(np.log10(np.asarray(distance, dtype=float)))

    def distance_for(self, rssi):
        """Distance in metres for a reading: a rough figure, see `summary`."""
        return 10 ** ((self.p0 - np.asarray(rssi, dtype=float)) / (10 * self.exponent))

    def summary(self):
        text = (f"RSSI at 1 m: {self.p0:.1f} dBm\nexponent n = {self.exponent:.2f}, 95% interval {self.exponent_interval()}\n"
                f"fluctuations σ = {self.sigma:.1f} dB, {self.n} readings")
        # Where power hardly falls the factor would be enormous, or too large to be computed.
        if self.exponent <= 0 or self.sigma > 30 * self.exponent:
            text += "\nthe power does not fall enough with the distance: these data cannot give a distance"
        else:
            text += f"\none reading gives the distance within a factor of {10 ** (self.sigma / (10 * self.exponent)):.2f} (one σ)"
        return text


def fit_path_loss(distance, rssi):
    """Fits the log-distance model. Distances in metres, RSSI in dBm; missing readings are ignored."""
    return PathLoss(distance, rssi)


def simulate_path_loss(distance, p0=-59.0, exponent=2.0, sigma=4.0, seed=None):
    """Simulated RSSI at the given distances, with Gaussian fluctuations in dB."""
    d = np.asarray(distance, dtype=float)
    return p0 - 10 * exponent * np.log10(d) + np.random.default_rng(seed).normal(0, sigma, d.shape)


# Detection

class Roc(namedtuple("Roc", "false_alarm detection threshold auc")):
    """One point per threshold, from the strictest to the most permissive."""


def roc(noise, signal):
    """Empirical ROC curve of the rule "there is a signal if the value exceeds the threshold"."""
    a, b = _finite(noise), _finite(signal)
    if len(a) == 0 or len(b) == 0:
        raise ValueError("Values with and without the signal are needed")
    thresholds = np.concatenate([[np.inf], np.unique(np.concatenate([a, b]))[::-1], [-np.inf]])
    fa = 1 - np.searchsorted(np.sort(a), thresholds, "right") / len(a)
    pd = 1 - np.searchsorted(np.sort(b), thresholds, "right") / len(b)
    return Roc(fa, pd, thresholds, float(np.trapz(pd, fa)))


def roc_theory(separation, points=201):
    """ROC of two equal normal distributions whose means are `separation` standard deviations apart."""
    from scipy.stats import norm
    fa = np.linspace(0, 1, points)
    return Roc(fa, norm.sf(norm.isf(fa) - separation), norm.isf(fa), float(norm.cdf(separation / np.sqrt(2))))
