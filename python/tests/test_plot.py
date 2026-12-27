import numpy as np
import pytest
from scipy.stats import norm, poisson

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
        lambda: plot.polar([0, 1, 2, 3], [1, 2, 1, 0]), lambda: plot.polar([-3, -1, -8], degrees=True), lambda: plot.waterfall(tone, nfft=64),
        lambda: plot.pdf(norm(-60, 4), data=x), lambda: plot.pdf(poisson(3), data=[1, 2, 2, 5]), lambda: plot.cdf(norm(-60, 4), data=x),
        lambda: plot.bar(["on", "off"], [3, 4]), lambda: plot.boxes([x, x + 3], names=["near", "far"]), lambda: plot.line([1, 10], [1, 2], logx=True),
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


def test_panels_are_sent_together(app):
    tone = signals.sine(440, sample_rate=8000, duration=0.1)
    with plot.panels(2, title="Both", shared=True) as p:
        plot.waveform(tone, title="In time", on=p[0])
        plot.spectrogram(tone, nfft=64, on=p[1])
        assert not app.shown
    header, blob = app.shown.pop()
    inside = header["panels"]
    assert header["title"] == "Both" and inside["shared"] and not inside["tabs"]
    assert [q["title"] for q in inside["plots"]] == ["In time", ""]
    used = [n for q in inside["plots"] for s in q["series"] for _, n in (s["x"], s["y"])] + [inside["plots"][1]["heat"][k][1] for k in "xyz"]
    assert sum(used) * 8 == len(blob)

    # Drawing again updates the same plot.
    p[1].clear().line([1, 2])
    p.show()
    assert app.shown[0][0]["figure"] == header["figure"] and "heat" not in app.shown[0][0]["panels"]["plots"][1]


def test_domains_show_one_view_at_a_time(app):
    plot.domains(signals.sine(440, sample_rate=8000, duration=0.05))
    inside = app.shown[0][0]["panels"]
    assert inside["tabs"] and len(inside["plots"]) == 3 and all(q["title"] for q in inside["plots"])


def test_an_empty_panel_is_an_error(app):
    with pytest.raises(ValueError, match="empty"):
        with plot.panels(2) as p:
            p[0].line([1, 2])


def test_names_take_the_place_of_numbers(app):
    with plot.figure() as f:
        f.bar(["AM", "FM"], [1, 2], label="first")
        f.scatter(["FM", "PM"], [3, 4], label="second")
    header, _ = app.shown[0]
    assert header["x"]["names"] == ["AM", "FM", "PM"]
    assert list(app.series(1)[0]) == [1, 2]


def test_polar_angles_are_radians(app):
    plot.polar([0, 90, 180], [1, 2, 3], degrees=True)
    assert app.shown[0][0]["polar"] and np.allclose(app.series()[0], [0, np.pi / 2, np.pi])
    with pytest.raises(ValueError, match="polar"):
        plot.figure(polar=True).bar([1, 2], [1, 2]).show()


def test_a_live_waterfall_keeps_the_last_rows(app):
    view = plot.live_waterfall([1, 2, 3], rows=4, every=0)
    for i in range(10):
        view.add([i, i, i], at=i)
    header, _ = app.shown[-1]
    assert header["heat"]["y"][1] == 4 and len({h["figure"] for h, _ in app.shown}) == 1
    with pytest.raises(ValueError, match="2 values"):
        view.add([1, 2])
