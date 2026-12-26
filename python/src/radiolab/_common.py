"""Small helpers shared by the modules."""

import numpy as np

from .signals import Signal


def samples_and_rate(x, sample_rate=None, needed=True):
    """Array and sampling rate of a Signal, or of any array with an explicit rate."""
    if isinstance(x, Signal):
        return x.samples, x.sample_rate
    array = np.asarray(x)
    if array.ndim != 1:
        raise ValueError("One-dimensional data are needed")
    if sample_rate is None and needed:
        raise ValueError("This array has no sampling rate: pass sample_rate= in hertz, or use a signals.Signal")
    return array, sample_rate


def decibel(power, floor=-200.0):
    """10·log10 without warnings for zero power."""
    power = np.asarray(power, dtype=float)
    out = np.full(power.shape, floor)
    np.log10(power, out=out, where=power > 0)
    return np.where(power > 0, np.maximum(10 * out, floor), floor)
