import numpy as np
import pytest

from radiolab import dsp, plot, signals, stats
from radiolab_host import bridge


def test_every_function_draws(app):
    tone = signals.sine(440, sample_rate=8000, duration=0.1)
    iq = signals.qpsk(signals.random_bits(200, seed=1), sample_rate=8000, bit_rate=1000)
    x = np.random.default_rng(1).normal(-60, 4, 300)
    model = stats.linear_regression([1, 2, 3, 4], [2, 4.1, 5.9, 8])
    path = stats.fit_path_loss([1, 2, 4, 8], [-50, -55, -63, -69])
    drawings = [
        lambda: plot.line(tone), lambda: plot.scatter([1, 2], [3, 4]), lambda: plot.step([1, 2, 1]), lambda: plot.stem([1, 2]),
        lambda: plot.bar([1, 2], [3, 4]), lambda: plot.band([1, 2], [0, 0], [1, 2]), lambda: plot.histogram(x), lambda: plot.density(x),
        lambda: plot.ecdf(x), lambda: plot.heatmap(np.arange(6).reshape(2, 3)), lambda: plot.waveform(tone), lambda: plot.waveform(iq),
        lambda: plot.spectrum(tone), lambda: plot.psd(tone), lambda: plot.spectrogram(tone, nfft=64), lambda: plot.constellation(dsp.demodulate(iq), iq),
        lambda: plot.eye(iq), lambda: plot.autocorrelation(x), lambda: plot.regression(model), lambda: plot.regression(path),
        lambda: plot.residuals(model), lambda: plot.roc(stats.roc(x, x + 4)),
        lambda: plot.ber([dsp.ber_simulate("BPSK", db, 2000, seed=1) for db in (0, 4, 8)]),
    ]
    for d in drawings:
        d()
    assert len(app.shown) == len(drawings)
    for header, blob in app.shown:
        used = [p for s in header["series"] for p in (s["x"], s["y"], s.get("upper")) if p]
        used += [header["heat"][k] for k in "xyz"] if "heat" in header else []
        assert sum(n for _, n in used) * 8 == len(blob)


def test_units_are_split_from_the_labels(app):
    plot.line([1, 2], xlabel="Time (s)", ylabel="Power (relative to noise) per channel")
    header, _ = app.shown[0]
    assert (header["x"]["label"], header["x"]["unit"]) == ("Time", "s")
    assert header["y"]["unit"] == ""


def test_long_lines_keep_their_peaks(app):
    y = np.zeros(3_000_000)
    y[1_234_567] = 9
    y[7] = -4
    plot.line(y)
    x, reduced = app.series()
    assert len(x) <= plot.MAX_POINTS + 2 and app.shown[0][0]["series"][0]["reduced"]
    assert x[np.argmax(reduced)] == 1_234_567 and reduced.min() == -4
    assert np.all(np.diff(x) > 0)


def test_closed_curves_keep_their_order(app):
    a = np.linspace(0, 2 * np.pi, 50)
    plot.line(np.cos(a), np.sin(a), equal=True)
    assert app.shown[0][0]["series"][0]["draw"] == "path"


def test_whole_numbers_have_whole_bins(app):
    plot.histogram([-60, -60, -61, -63])
    _, counts = app.series()
    width = app.shown[0][0]["series"][0]["width"]
    assert width == round(width) and counts.sum() == 4


def test_default_labels_follow_the_language(app, monkeypatch):
    monkeypatch.setitem(bridge.settings, "language", "it")
    plot.waveform(signals.sine(10, sample_rate=100, duration=1))
    assert app.shown[0][0]["x"]["label"] == "Tempo"


def test_mistakes_are_explained(app):
    with pytest.raises(ValueError, match="x has 2 values and y has 3"):
        plot.line([1, 2], [1, 2, 3])
    with pytest.raises(ValueError, match="complex"):
        plot.line([1j, 2])
    with pytest.raises(TypeError):
        plot.line([1, 2], [1, 2], colour="red")
    with pytest.raises(ValueError, match="empty"):
        plot.figure().show()
    assert app.shown == []


def test_a_block_that_fails_shows_nothing(app):
    with pytest.raises(ZeroDivisionError):
        with plot.figure() as f:
            f.line([1, 2])
            1 / 0
    assert app.shown == []


def test_missing_values_leave_gaps(app):
    plot.line([1, None, 3])
    _, y = app.series()
    assert np.isnan(y[1])
