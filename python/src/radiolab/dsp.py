"""Spectra, filters, correlation, demodulation and bit error rate."""

from collections import namedtuple

import numpy as np

from ._common import decibel, samples_and_rate
from .signals import Modulated, Signal

__all__ = [
    "Spectrum", "Spectrogram", "fft", "spectrum", "psd", "spectrogram", "autocorrelation", "cross_correlation",
    "lowpass", "highpass", "bandpass", "fir", "matched_filter", "envelope", "instantaneous_frequency",
    "demodulate", "Demodulated", "eye", "ber_theory", "ber_simulate", "BerPoint",
]


class Spectrum(namedtuple("Spectrum", "frequencies values unit")):
    """Frequencies in hertz and values in `unit`."""

    def peak(self, low=None, high=None):
        """Frequency and value of the highest point, optionally between two frequencies."""
        f = self.frequencies
        keep = np.ones(len(f), bool)
        if low is not None:
            keep &= f >= low
        if high is not None:
            keep &= f <= high
        if not keep.any():
            raise ValueError("No frequency lies in this range")
        i = np.flatnonzero(keep)[np.argmax(self.values[keep])]
        return float(f[i]), float(self.values[i])


#: `db[row, column]`: one row per frequency, one column per time.
Spectrogram = namedtuple("Spectrogram", "times frequencies db")


# Spectra

def fft(x, sample_rate=None):
    """(frequencies, complex coefficients), not normalised: one-sided for real data, centred on zero for complex data."""
    a, fs = samples_and_rate(x, sample_rate)
    if np.iscomplexobj(a):
        return np.fft.fftshift(np.fft.fftfreq(len(a), 1 / fs)), np.fft.fftshift(np.fft.fft(a))
    return np.fft.rfftfreq(len(a), 1 / fs), np.fft.rfft(a)


def _window(name, n):
    from scipy.signal import get_window
    return get_window("boxcar" if name in (None, "rect", "rectangular") else name, n)


def spectrum(x, sample_rate=None, window="hann", nfft=None):
    """Amplitude spectrum in decibels. A sinusoid of amplitude 1 falling on a point reads 0 dB."""
    a, fs = samples_and_rate(x, sample_rate)
    if len(a) == 0:
        raise ValueError("There are no samples")
    w = _window(window, len(a))
    n = nfft or len(a)
    if n < len(a):
        raise ValueError("nfft cannot be smaller than the number of samples")
    if np.iscomplexobj(a):
        f = np.fft.fftshift(np.fft.fftfreq(n, 1 / fs))
        m = np.abs(np.fft.fftshift(np.fft.fft(a * w, n))) / w.sum()
    else:
        f = np.fft.rfftfreq(n, 1 / fs)
        m = np.abs(np.fft.rfft(a * w, n)) * 2 / w.sum()
        m[0] /= 2
        if n % 2 == 0:
            m[-1] /= 2
    return Spectrum(f, decibel(m ** 2), "dB")


def psd(x, sample_rate=None, segment=1024, window="hann"):
    """Power spectral density by Welch's method, in dB relative to one unit of power per hertz."""
    from scipy.signal import welch
    a, fs = samples_and_rate(x, sample_rate)
    two_sided = np.iscomplexobj(a)
    f, p = welch(a, fs, window=_window(window, min(segment, len(a))), return_onesided=not two_sided, detrend=False)
    if two_sided:
        f, p = np.fft.fftshift(f), np.fft.fftshift(p)
    return Spectrum(f, decibel(p), "dB/Hz")


def spectrogram(x, sample_rate=None, nfft=256, hop=None, window="hann"):
    """Amplitude in decibels over time and frequency. A longer `nfft` separates frequencies better and instants worse."""
    a, fs = samples_and_rate(x, sample_rate)
    nfft = min(nfft, len(a))
    hop = hop or max(1, nfft // 4)
    if nfft < 2 or hop < 1:
        raise ValueError("The signal is too short")
    w = _window(window, nfft)
    starts = np.arange(0, len(a) - nfft + 1, hop)
    frames = np.lib.stride_tricks.sliding_window_view(a, nfft)[starts] * w
    if np.iscomplexobj(a):
        f = np.fft.fftshift(np.fft.fftfreq(nfft, 1 / fs))
        m = np.abs(np.fft.fftshift(np.fft.fft(frames, axis=1), axes=1)) / w.sum()
    else:
        f = np.fft.rfftfreq(nfft, 1 / fs)
        m = np.abs(np.fft.rfft(frames, axis=1)) * 2 / w.sum()
    begin = x.start if isinstance(x, Signal) else 0.0
    return Spectrogram(begin + (starts + nfft / 2) / fs, f, decibel(m ** 2).T)


# Correlation

def autocorrelation(x, max_lag=None):
    """Normalised autocorrelation for lags 0, 1, 2… samples: the mean is removed and the first value is 1."""
    a = np.asarray(x, dtype=float)
    n = len(a)
    if n < 2:
        raise ValueError("At least two samples are needed")
    d = a - a.mean()
    size = 2 ** int(np.ceil(np.log2(2 * n)))
    r = np.fft.irfft(np.abs(np.fft.rfft(d, size)) ** 2, size)[:n]
    top = min(n - 1, n - 1 if max_lag is None else max_lag) + 1
    if r[0] <= 0:
        return np.concatenate([[1.0], np.zeros(top - 1)])
    return r[:top] / r[0]


def cross_correlation(a, b, sample_rate=None):
    """(lags, values): Σ a[n + lag]·b*[n]. The peak is where `b` best overlaps `a`: at a positive lag when `a` is late.

    Lags are in seconds for signals, in samples otherwise.
    """
    from scipy.signal import correlate, correlation_lags
    x, fs = samples_and_rate(a, sample_rate, needed=False)
    y, fy = samples_and_rate(b, sample_rate, needed=False)
    if fs and fy and fs != fy:
        raise ValueError("The signals have different sampling rates")
    lags = correlation_lags(len(x), len(y))
    return (lags / fs if fs else lags), correlate(x, y)


# Filters

def _keep(x, samples, fs):
    return x._with(samples) if isinstance(x, Signal) else samples


def _band_filter(x, sample_rate, edges, kind, taps, order, method):
    from scipy import signal as sp
    a, fs = samples_and_rate(x, sample_rate)
    for e in np.atleast_1d(edges):
        if not 0 < e < fs / 2:
            raise ValueError(f"Cutoff frequencies must lie between 0 and half the sampling rate ({fs / 2:g} Hz)")
    if method == "fir":
        taps = taps | 1
        if kind == "lowpass":
            h = sp.firwin(taps, edges, fs=fs)
        else:
            h = sp.firwin(taps, edges, pass_zero=kind, fs=fs)
        full = np.convolve(a, h)
        # The constant delay of a symmetric filter is removed, so input and output stay aligned.
        return _keep(x, full[(taps - 1) // 2:(taps - 1) // 2 + len(a)], fs)
    if method == "iir":
        return _keep(x, sp.sosfiltfilt(sp.butter(order, edges, kind, fs=fs, output="sos"), a), fs)
    raise ValueError('method must be "fir" or "iir"')


def lowpass(x, cutoff, sample_rate=None, taps=101, order=4, method="fir"):
    """Keeps what is below `cutoff` hertz. Linear phase FIR, or zero-phase Butterworth with method="iir"."""
    return _band_filter(x, sample_rate, cutoff, "lowpass", taps, order, method)


def highpass(x, cutoff, sample_rate=None, taps=101, order=4, method="fir"):
    """Keeps what is above `cutoff` hertz."""
    return _band_filter(x, sample_rate, cutoff, "highpass", taps, order, method)


def bandpass(x, low, high, sample_rate=None, taps=101, order=4, method="fir"):
    """Keeps what lies between two frequencies in hertz."""
    if not low < high:
        raise ValueError("The lower cutoff must come first")
    return _band_filter(x, sample_rate, [low, high], "bandpass", taps, order, method)


def fir(x, taps):
    """Applies your own coefficients. The output is as long as the input and is not realigned."""
    a, fs = samples_and_rate(x, needed=False)
    return _keep(x, np.convolve(a, taps)[:len(a)], fs)


def matched_filter(x, pulse):
    """Correlates with the expected pulse, normalised so that a clean pulse of amplitude 1 peaks at 1.

    The peak comes at the end of the pulse, when all of its energy has arrived.
    """
    a, fs = samples_and_rate(x, needed=False)
    p = np.asarray(pulse)
    energy = np.sum(np.abs(p) ** 2)
    if energy == 0:
        raise ValueError("The pulse has no energy")
    return _keep(x, np.convolve(a, np.conj(p[::-1]) / energy)[:len(a)], fs)


# Demodulation

def envelope(x):
    """|x| for complex baseband, modulus of the analytic signal for real waves."""
    a, fs = samples_and_rate(x, needed=False)
    if not np.iscomplexobj(a):
        from scipy.signal import hilbert
        a = hilbert(a)
    return Signal(np.abs(a), fs, x.start) if isinstance(x, Signal) else np.abs(a)


def instantaneous_frequency(x, sample_rate=None):
    """Speed of rotation in hertz between consecutive samples (one value fewer than the samples)."""
    a, fs = samples_and_rate(x, sample_rate)
    if not np.iscomplexobj(a):
        from scipy.signal import hilbert
        a = hilbert(a)
    f = np.angle(a[1:] * np.conj(a[:-1])) * fs / (2 * np.pi)
    return Signal(f, fs, x.start + 0.5 / fs) if isinstance(x, Signal) else f


class Demodulated(namedtuple("Demodulated", "bits symbols errors")):
    """Received bits, decision samples and number of wrong bits compared with the transmitted ones."""

    @property
    def error_rate(self):
        return self.errors / len(self.bits)


def demodulate(x, matched=True):
    """Reads back a signal made by signals.ook, ask, fsk, bpsk or qpsk, even after adding noise.

    Symbol timing and phase are assumed known. `matched=False` decides on one sample at mid
    symbol, to see what the matched filter is worth.
    """
    if not isinstance(x, Modulated):
        raise TypeError("Only signals made by the modulators in radiolab.signals can be demodulated")
    if not x.is_complex:
        from .signals import to_baseband
        x = to_baseband(x, x.carrier)
    n = x.samples_per_symbol
    frames = x.samples[:len(x.samples) // n * n].reshape(-1, n)
    if x.modulation == "FSK":
        # Energy at the two tones: the phase does not matter.
        k = np.arange(n) / x.sample_rate
        reference = np.exp(-2j * np.pi * x.deviation * k)
        high = np.abs(frames @ reference) / n
        low = np.abs(frames @ np.conj(reference)) / n
        if not matched:
            step = np.angle(np.sum(frames[:, n // 2:n // 2 + 1] * np.conj(frames[:, n // 2 - 1:n // 2]), axis=1))
            high, low = np.maximum(step, 0), np.maximum(-step, 0)
        symbols = high - low
        bits = (symbols > 0).astype(int)
    else:
        symbols = frames.mean(axis=1) if matched else frames[:, n // 2]
        if x.modulation in ("OOK", "ASK"):
            levels = np.unique(x.symbols.real)
            low = levels[0] if len(levels) > 1 else 0.0
            bits = (np.real(symbols) > (1 + low) / 2).astype(int)
        elif x.modulation == "BPSK":
            bits = (np.real(symbols) > 0).astype(int)
        else:
            bits = np.column_stack([np.real(symbols) > 0, np.imag(symbols) > 0]).astype(int).ravel()
    return Demodulated(bits, symbols, int(np.sum(bits != x.bits[:len(bits)])))


def eye(x, samples_per_symbol=None, symbols=2):
    """Overlapped pieces of the signal, one per row, `symbols` symbols long."""
    n = samples_per_symbol or getattr(x, "samples_per_symbol", None)
    if not n:
        raise ValueError("samples_per_symbol is needed")
    a = np.asarray(x)
    width = symbols * n + 1
    if len(a) < width:
        raise ValueError("The signal is too short")
    return np.lib.stride_tricks.sliding_window_view(a, width)[::n].copy()


# Bit error rate

BerPoint = namedtuple("BerPoint", "ebn0_db bits errors ber low high theory")
_MODULATIONS = ("OOK", "BPSK", "QPSK", "FSK")


def _q(x):
    from scipy.special import erfc
    return 0.5 * erfc(np.asarray(x) / np.sqrt(2))


def ber_theory(modulation, ebn0_db):
    """Bit error probability with white Gaussian noise. FSK is orthogonal and non-coherent, the others are coherent."""
    g = 10 ** (np.asarray(ebn0_db, dtype=float) / 10)
    m = modulation.upper()
    if m == "OOK":
        return _q(np.sqrt(g))
    if m in ("BPSK", "QPSK"):
        return _q(np.sqrt(2 * g))
    if m == "FSK":
        return 0.5 * np.exp(-g / 2)
    raise ValueError(f"modulation must be one of {', '.join(_MODULATIONS)}")


def ber_simulate(modulation, ebn0_db, bits=100_000, seed=None, confidence=0.95):
    """Counts errors on simulated bits, symbol by symbol. The interval is Wilson's, valid even with no errors."""
    from .stats import wilson
    m = modulation.upper()
    theory = float(ber_theory(m, ebn0_db))
    rng = np.random.default_rng(seed)
    sigma = np.sqrt(1 / 10 ** (ebn0_db / 10) / 2)
    errors, left = 0, int(bits)
    while left > 0:
        n = min(left, 500_000)
        sent = rng.integers(0, 2, n).astype(bool)
        if m == "OOK":
            # Mean energy per bit 1/2 with amplitudes 0 and 1.
            errors += int(np.sum((sent + sigma * np.sqrt(0.5) * rng.standard_normal(n) > 0.5) != sent))
        elif m == "FSK":
            noise = sigma * rng.standard_normal((4, n))
            errors += int(np.sum(np.hypot(noise[2], noise[3]) > np.hypot(1 + noise[0], noise[1])))
        else:
            errors += int(np.sum((2.0 * sent - 1 + sigma * rng.standard_normal(n) > 0) != sent))
        left -= n
    low, high = wilson(errors, bits, confidence)
    return BerPoint(float(ebn0_db), int(bits), errors, errors / bits, low, high, theory)
