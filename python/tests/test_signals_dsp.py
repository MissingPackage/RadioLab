import numpy as np
import pytest

from radiolab import dsp, signals


def test_a_cosine_of_amplitude_one_reads_zero_decibels():
    s = dsp.spectrum(signals.sine(1000, sample_rate=8000, duration=1))
    f, db = s.peak()
    assert f == 1000 and abs(db) < 0.01
    f, db = dsp.spectrum(signals.iq_tone(-500, sample_rate=8000, duration=1)).peak()
    assert f == -500 and abs(db) < 0.01


def test_psd_integrates_to_the_power():
    x = np.random.default_rng(1).normal(0, 2, 200_000)
    p = dsp.psd(x, 1000)
    assert np.sum(10 ** (p.values / 10)) * (p.frequencies[1] - p.frequencies[0]) == pytest.approx(4, rel=0.02)


def test_noise_has_the_requested_snr_and_repeats_with_the_seed():
    clean = signals.sine(50, sample_rate=10000, duration=5)
    noisy = signals.awgn(clean, snr_db=10, seed=3)
    noise = noisy.samples - clean.samples
    assert 10 * np.log10(np.mean(clean.samples ** 2) / np.mean(noise ** 2)) == pytest.approx(10, abs=0.1)
    assert np.array_equal(noisy.samples, signals.awgn(clean, snr_db=10, seed=3).samples)


@pytest.mark.parametrize("make", [signals.ook, signals.ask, signals.fsk, signals.bpsk, signals.qpsk])
def test_every_modulation_comes_back(make):
    bits = signals.random_bits(400, seed=5)
    sent = make(bits=bits, sample_rate=100_000, bit_rate=1000)
    for matched in (True, False):
        assert dsp.demodulate(sent, matched=matched).errors == 0
    assert dsp.demodulate(signals.awgn(sent, snr_db=0, seed=1)).errors <= 2
    assert np.array_equal(dsp.demodulate(sent).bits, bits)


def test_the_example_of_the_guide():
    signal = signals.fsk(bits="01100010", sample_rate=100000, bit_rate=1000)
    noisy = signals.awgn(signal, snr_db=10)
    assert len(noisy) == 800 and noisy.is_complex
    assert "".join(map(str, dsp.demodulate(noisy).bits)) == "01100010"


def test_line_codes():
    bits = signals.to_bits("1011001")
    for name in ("manchester", "pwm"):
        chips = getattr(signals, name)(bits)
        back, violations = getattr(signals, name + "_decode")(chips)
        assert np.array_equal(back, bits) and violations == 0
    assert signals.manchester_decode([1, 1, 1, 0])[1] == 1


def test_correlation_finds_the_delay():
    x = signals.random_bits(200, seed=1) * 2.0 - 1
    late = np.concatenate([np.zeros(37), x])
    lags, r = dsp.cross_correlation(late, x)
    assert lags[np.argmax(r)] == 37
    assert dsp.autocorrelation(x)[0] == 1


def test_filters_keep_and_remove():
    fs = 10_000
    x = signals.sine(200, sample_rate=fs, duration=1) + signals.sine(3000, sample_rate=fs, duration=1)
    for method in ("fir", "iir"):
        low = dsp.spectrum(dsp.lowpass(x, 1000, method=method))
        assert abs(low.peak(100, 300)[1]) < 0.2 and low.peak(2900, 3100)[1] < -40
        high = dsp.spectrum(dsp.highpass(x, 1000, method=method))
        assert abs(high.peak(2900, 3100)[1]) < 0.2 and high.peak(100, 300)[1] < -40
        band = dsp.spectrum(dsp.bandpass(x, 2500, 3500, method=method))
        assert abs(band.peak(2900, 3100)[1]) < 0.2 and band.peak(100, 300)[1] < -40
    # No delay: the filtered tone overlaps the original one.
    y = dsp.lowpass(x, 1000).samples[500:-500]
    assert np.max(np.abs(y - signals.sine(200, sample_rate=fs, duration=1).samples[500:-500])) < 0.02
    with pytest.raises(ValueError):
        dsp.lowpass(x, 6000)


def test_matched_filter_peaks_at_one():
    pulse = np.ones(10)
    x = np.concatenate([np.zeros(20), pulse, np.zeros(20)])
    y = dsp.matched_filter(x, pulse)
    assert y.max() == pytest.approx(1) and np.argmax(y) == 29


def test_instantaneous_frequency_of_a_tone():
    f = dsp.instantaneous_frequency(signals.iq_tone(123, sample_rate=10_000, duration=0.1))
    assert np.allclose(f.samples, 123)


def test_spectrogram_shape():
    s = dsp.spectrogram(signals.sine(1000, sample_rate=8000, duration=1), nfft=256)
    assert s.db.shape == (len(s.frequencies), len(s.times)) == (129, 122)
    assert s.frequencies[np.argmax(s.db[:, 60])] == pytest.approx(1000, abs=32)


@pytest.mark.parametrize("modulation,db", [("OOK", 8), ("FSK", 8), ("BPSK", 5), ("QPSK", 5)])
def test_simulated_errors_agree_with_the_theory(modulation, db):
    p = dsp.ber_simulate(modulation, db, bits=400_000, seed=11, confidence=0.999)
    assert p.low <= p.theory <= p.high


def test_ber_reference_values():
    assert dsp.ber_theory("BPSK", 9.6) == pytest.approx(1e-5, rel=0.05)
    assert dsp.ber_theory("FSK", 10) == pytest.approx(0.5 * np.exp(-5))


def test_quantisation_noise():
    x = signals.sine(97, sample_rate=100_000, duration=1)
    q = signals.quantize(x, 8)
    error = q.samples - x.samples
    assert 10 * np.log10(np.mean(x.samples ** 2) / np.mean(error ** 2)) == pytest.approx(6.02 * 8 + 1.76, abs=0.3)
