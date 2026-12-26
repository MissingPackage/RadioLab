"""Generate, combine and modulate signals.

A `Signal` is an array of samples with its sampling rate. It behaves like a
NumPy array and keeps the rate through arithmetic.

Two representations are used and never mixed silently:

* complex baseband (IQ): what remains after removing the carrier; frequencies
  are relative to the carrier and may be negative;
* real passband: the wave as an antenna would see it, with its carrier.

Modulators return complex baseband. With `carrier=` they return the real wave.
"""

from fractions import Fraction

import numpy as np

__all__ = [
    "Signal", "Modulated", "sine", "iq_tone", "sample", "superpose", "phase_shift", "time_shift", "resample", "quantize",
    "awgn", "to_passband", "to_baseband", "to_bits", "random_bits", "nrz", "manchester", "manchester_decode", "pwm",
    "pwm_decode", "ook", "ask", "fsk", "bpsk", "qpsk",
]


class Signal(np.lib.mixins.NDArrayOperatorsMixin):
    """Samples taken `sample_rate` times per second, the first at time `start` (seconds)."""

    def __init__(self, samples, sample_rate, start=0.0):
        self.samples = np.asarray(samples)
        if self.samples.ndim != 1:
            raise ValueError("A signal is one-dimensional")
        if not sample_rate > 0:
            raise ValueError("sample_rate must be positive, in hertz")
        self.sample_rate = float(sample_rate)
        self.start = float(start)

    @property
    def is_complex(self):
        return np.iscomplexobj(self.samples)

    @property
    def time(self):
        """Time of every sample, in seconds."""
        return self.start + np.arange(len(self.samples)) / self.sample_rate

    @property
    def duration(self):
        return len(self.samples) / self.sample_rate

    @property
    def power(self):
        """Mean of |x|², the power on a unit load."""
        return float(np.mean(np.abs(self.samples) ** 2)) if len(self.samples) else 0.0

    @property
    def real(self):
        return self._with(self.samples.real)

    @property
    def imag(self):
        return self._with(self.samples.imag)

    def _with(self, samples):
        return Signal(samples, self.sample_rate, self.start)

    def __len__(self):
        return len(self.samples)

    def __array__(self, dtype=None, copy=None):
        return np.array(self.samples, dtype=dtype) if copy or dtype is not None else self.samples

    def __getitem__(self, index):
        if isinstance(index, slice):
            begin, _, step = index.indices(len(self.samples))
            if step > 0:
                return Signal(self.samples[index], self.sample_rate / step, self.start + begin / self.sample_rate)
        return self.samples[index]

    def __array_ufunc__(self, ufunc, method, *inputs, **kwargs):
        if method != "__call__" or kwargs.get("out") is not None:
            arrays = [np.asarray(x) if isinstance(x, Signal) else x for x in inputs]
            return getattr(ufunc, method)(*arrays, **kwargs)
        rates = {x.sample_rate for x in inputs if isinstance(x, Signal)}
        if len(rates) > 1:
            raise ValueError(f"Different sampling rates: {sorted(rates)} Hz. Use signals.resample first.")
        sizes = {len(x) for x in inputs if isinstance(x, Signal)}
        if len(sizes) > 1:
            raise ValueError(f"Different lengths: {sorted(sizes)} samples")
        result = ufunc(*[np.asarray(x) if isinstance(x, Signal) else x for x in inputs], **kwargs)
        same = isinstance(result, np.ndarray) and result.shape == self.samples.shape
        return self._with(result) if same else result

    def __repr__(self):
        kind = "complex baseband" if self.is_complex else "real"
        return f"<{type(self).__name__} {kind}, {len(self)} samples, {self.sample_rate:g} Hz, {self.duration:g} s>"


class Modulated(Signal):
    """A signal that remembers how it was modulated, so that dsp.demodulate can read it back."""

    def __init__(self, samples, sample_rate, modulation, bits, symbols, samples_per_symbol, start=0.0, carrier=None, deviation=None):
        super().__init__(samples, sample_rate, start)
        self.modulation = modulation
        self.bits = bits
        self.symbols = symbols
        self.samples_per_symbol = samples_per_symbol
        self.carrier = carrier
        self.deviation = deviation

    def _with(self, samples):
        return Modulated(samples, self.sample_rate, self.modulation, self.bits, self.symbols, self.samples_per_symbol, self.start, self.carrier, self.deviation)


# Elementary signals

def _count(duration, sample_rate):
    n = int(round(duration * sample_rate))
    if n < 1:
        raise ValueError("The duration is shorter than one sample")
    return n


def sine(frequency, amplitude=1.0, phase_deg=0.0, duration=1.0, sample_rate=None):
    """A·cos(2πft + φ), real. Without `sample_rate` at least 20 samples per cycle are taken."""
    fs = sample_rate or max(1000.0, 20.0 * abs(frequency))
    t = np.arange(_count(duration, fs)) / fs
    return Signal(amplitude * np.cos(2 * np.pi * frequency * t + np.radians(phase_deg)), fs)


def iq_tone(frequency, amplitude=1.0, phase_deg=0.0, duration=1.0, sample_rate=None):
    """A·exp(j(2πft + φ)), complex. The frequency is relative to the carrier and may be negative."""
    fs = sample_rate or max(1000.0, 20.0 * abs(frequency))
    t = np.arange(_count(duration, fs)) / fs
    return Signal(amplitude * np.exp(1j * (2 * np.pi * frequency * t + np.radians(phase_deg))), fs)


def sample(function, sample_rate, duration=1.0):
    """Samples of a function of time (seconds), as an ideal converter without a filter would take them."""
    t = np.arange(_count(duration, sample_rate)) / sample_rate
    return Signal(np.broadcast_to(np.asarray(function(t)), t.shape).copy(), sample_rate)


def superpose(*signals):
    """Sum of signals with the same sampling rate. Shorter ones are followed by silence."""
    if not signals:
        raise ValueError("At least one signal is needed")
    fs = signals[0].sample_rate
    if any(s.sample_rate != fs for s in signals):
        raise ValueError("The signals have different sampling rates: use resample first")
    if any(s.is_complex != signals[0].is_complex for s in signals):
        raise ValueError("Complex baseband and real signals cannot be added: convert one with to_passband or to_baseband")
    total = np.zeros(max(len(s) for s in signals), dtype=np.result_type(*[s.samples for s in signals], float))
    for s in signals:
        total[:len(s)] += s.samples
    return Signal(total, fs, signals[0].start)


def phase_shift(signal, degrees):
    """Turns every frequency component by the same angle."""
    angle = np.radians(degrees)
    if signal.is_complex:
        return signal._with(signal.samples * np.exp(1j * angle))
    from scipy.signal import hilbert
    return signal._with(np.real(hilbert(signal.samples) * np.exp(1j * angle)))


def time_shift(signal, seconds):
    """Delays the signal by any time, fractions of a sample included. What comes before is silence."""
    n = len(signal)
    pad = int(np.ceil(abs(seconds) * signal.sample_rate)) + 32
    x = np.concatenate([np.zeros(pad), signal.samples, np.zeros(pad)])
    f = np.fft.fftfreq(len(x), 1 / signal.sample_rate)
    y = np.fft.ifft(np.fft.fft(x) * np.exp(-2j * np.pi * f * seconds))[pad:pad + n]
    return signal._with(y if signal.is_complex else y.real)


def resample(signal, sample_rate):
    """Changes the sampling rate with an anti-aliasing filter."""
    from scipy.signal import resample_poly
    ratio = Fraction(sample_rate / signal.sample_rate).limit_denominator(10_000)
    if ratio.numerator == 0:
        raise ValueError("The new sampling rate is too low")
    return Signal(resample_poly(signal.samples, ratio.numerator, ratio.denominator), signal.sample_rate * float(ratio), signal.start)


def quantize(signal, bits, full_scale=None):
    """Rounds to 2**bits levels between −full_scale and +full_scale, clipping what exceeds them."""
    if bits < 1:
        raise ValueError("At least one bit is needed")

    def one(x, top):
        step = 2 * top / 2 ** bits
        return (np.clip(np.floor(x / step), -(2 ** (bits - 1)), 2 ** (bits - 1) - 1) + 0.5) * step

    x = signal.samples
    parts = [x.real, x.imag] if signal.is_complex else [x]
    top = full_scale or max(float(np.max(np.abs(p))) for p in parts) or 1.0
    return signal._with(one(x.real, top) + 1j * one(x.imag, top) if signal.is_complex else one(x, top))


def awgn(signal, snr_db, seed=None):
    """Adds white Gaussian noise. `snr_db` is the ratio of mean powers over the whole sampled band.

    With the same `seed` the noise is the same. For complex signals the noise power
    is split equally between I and Q.
    """
    if signal.power == 0:
        raise ValueError("The signal has no power: the ratio is undefined")
    rng = np.random.default_rng(seed)
    power = signal.power / 10 ** (snr_db / 10)
    n = len(signal)
    if signal.is_complex:
        noise = np.sqrt(power / 2) * (rng.standard_normal(n) + 1j * rng.standard_normal(n))
    else:
        noise = np.sqrt(power) * rng.standard_normal(n)
    return signal._with(signal.samples + noise)


def _check_carrier(carrier, sample_rate):
    if not 0 < carrier < sample_rate / 2:
        raise ValueError(f"The carrier must lie between 0 and half the sampling rate ({sample_rate / 2:g} Hz)")


def to_passband(signal, carrier):
    """Real wave Re[z(t)·exp(j2πft)] around `carrier` hertz."""
    if not signal.is_complex:
        raise ValueError("The signal is already real")
    _check_carrier(carrier, signal.sample_rate)
    out = signal._with(np.real(signal.samples * np.exp(2j * np.pi * carrier * signal.time)))
    if isinstance(out, Modulated):
        out.carrier = float(carrier)
    return out


def to_baseband(signal, carrier, bandwidth=None):
    """Complex baseband of a real wave: multiplies by the carrier and removes the image with a low-pass filter."""
    if signal.is_complex:
        raise ValueError("The signal is already complex baseband")
    _check_carrier(carrier, signal.sample_rate)
    from scipy.signal import firwin
    cutoff = min(bandwidth / 2 if bandwidth else carrier, signal.sample_rate / 2 * 0.99)
    taps = min(257, len(signal) // 2 * 2 - 1)
    if taps < 3:
        raise ValueError("The signal is too short")
    mixed = 2 * signal.samples * np.exp(-2j * np.pi * carrier * signal.time)
    out = signal._with(np.convolve(mixed, firwin(taps, cutoff, fs=signal.sample_rate), "same"))
    if isinstance(out, Modulated):
        out.carrier = None
    return out


# Bits and line codes

def to_bits(bits):
    """Array of 0 and 1 from a string such as "0110" (spaces ignored) or any sequence."""
    if isinstance(bits, (bytes, bytearray)):
        return np.unpackbits(np.frombuffer(bytes(bits), np.uint8)).astype(int)
    values = [int(c) for c in bits if not c.isspace()] if isinstance(bits, str) else bits
    out = np.asarray(values, dtype=int).ravel()
    if len(out) == 0:
        raise ValueError("At least one bit is needed")
    if np.any((out != 0) & (out != 1)):
        raise ValueError("Bits must be 0 or 1")
    return out


def random_bits(count, seed=None):
    """Independent bits, 0 and 1 with equal probability."""
    return np.random.default_rng(seed).integers(0, 2, count)


def nrz(bits):
    """Every bit keeps its level for the whole duration: one chip per bit."""
    return to_bits(bits)


def manchester(bits):
    """IEEE 802.3 convention: 0 becomes 10, 1 becomes 01."""
    b = to_bits(bits)
    return np.column_stack([1 - b, b]).ravel()


def manchester_decode(chips):
    """Returns (bits, violations): pairs 00 and 11 do not exist and reveal errors without knowing the data."""
    c = to_bits(chips)
    pairs = c[:len(c) // 2 * 2].reshape(-1, 2)
    return pairs[:, 1].copy(), int(np.sum(pairs[:, 0] == pairs[:, 1]))


def pwm(bits):
    """Pulse width: 0 becomes 100, 1 becomes 110."""
    b = to_bits(bits)
    return np.column_stack([np.ones_like(b), b, np.zeros_like(b)]).ravel()


def pwm_decode(chips):
    """Returns (bits, violations)."""
    c = to_bits(chips)
    triples = c[:len(c) // 3 * 3].reshape(-1, 3)
    return triples[:, 1].copy(), int(np.sum((triples[:, 0] != 1) | (triples[:, 2] != 0)))


# Modulations

def _per_symbol(sample_rate, symbol_rate):
    n = sample_rate / symbol_rate
    if n < 2 or abs(n - round(n)) > 1e-6 * n:
        raise ValueError(f"sample_rate must be a whole multiple of the symbol rate, at least 2: {sample_rate:g} / {symbol_rate:g} = {n:g}")
    return int(round(n))


def _finish(z, fs, modulation, bits, symbols, sps, carrier, deviation=None):
    out = Modulated(z, fs, modulation, bits, symbols, sps, deviation=deviation)
    return out if carrier is None else to_passband(out, carrier)


def ask(bits, sample_rate, bit_rate, low=0.35, carrier=None):
    """Amplitude shift keying: amplitude 1 for a one, `low` for a zero."""
    b = to_bits(bits)
    sps = _per_symbol(sample_rate, bit_rate)
    symbols = np.where(b == 1, 1.0, float(low)).astype(complex)
    return _finish(np.repeat(symbols, sps), sample_rate, "OOK" if low == 0 else "ASK", b, symbols, sps, carrier)


def ook(bits, sample_rate, bit_rate, carrier=None):
    """On-off keying: carrier present for a one, absent for a zero."""
    return ask(bits, sample_rate, bit_rate, 0.0, carrier)


def fsk(bits, sample_rate, bit_rate, deviation=None, carrier=None):
    """Frequency shift keying with continuous phase: +deviation for a one, −deviation for a zero, in hertz.

    By default the deviation is half the bit rate, that is a modulation index 2Δf/Rs of 1.
    """
    b = to_bits(bits)
    sps = _per_symbol(sample_rate, bit_rate)
    dev = bit_rate / 2 if deviation is None else float(deviation)
    if not 0 < dev < sample_rate / 2:
        raise ValueError("The deviation must lie between 0 and half the sampling rate")
    symbols = 2.0 * b - 1
    steps = 2 * np.pi * dev / sample_rate * np.repeat(symbols, sps)
    phase = np.concatenate([[0.0], np.cumsum(steps)[:-1]])
    return _finish(np.exp(1j * phase), sample_rate, "FSK", b, symbols.astype(complex), sps, carrier, dev)


def bpsk(bits, sample_rate, bit_rate, carrier=None):
    """Binary phase shift keying: 1 is +1, 0 is −1."""
    b = to_bits(bits)
    sps = _per_symbol(sample_rate, bit_rate)
    symbols = (2.0 * b - 1).astype(complex)
    return _finish(np.repeat(symbols, sps), sample_rate, "BPSK", b, symbols, sps, carrier)


def qpsk(bits, sample_rate, bit_rate, carrier=None):
    """Quadrature phase shift keying: two bits per symbol, the first on I and the second on Q (Gray mapping)."""
    b = to_bits(bits)
    if len(b) % 2:
        raise ValueError("QPSK carries two bits per symbol: the number of bits must be even")
    sps = _per_symbol(sample_rate, bit_rate / 2)
    symbols = ((2.0 * b[0::2] - 1) + 1j * (2.0 * b[1::2] - 1)) / np.sqrt(2)
    return _finish(np.repeat(symbols, sps), sample_rate, "QPSK", b, symbols, sps, carrier)
