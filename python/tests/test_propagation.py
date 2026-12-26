import json
import os

import numpy as np
import pytest

from radiolab import experiment, plot, propagation


def test_powers_are_levels_of_the_chip():
    assert propagation._code(0) == 0x19 and propagation._code(-5) == 0x10 and propagation._code(-40) == 0x00
    with pytest.raises(ValueError, match="no level near -30"):
        propagation._code(-30)
    assert len(propagation.POWER_LEVELS) == 32 and sorted(propagation.POWER_LEVELS.values()) == list(propagation.POWER_LEVELS.values())


def test_every_repetition_has_every_power():
    plan = propagation._plan([6, 0, -40], 4, "random", 1)
    assert [sorted(plan[i:i + 3]) for i in range(0, 12, 3)] == [[0x00, 0x19, 0x1F]] * 4
    assert plan == propagation._plan([6, 0, -40], 4, "random", 1) != propagation._plan([6, 0, -40], 4, "given", 1)


def test_only_the_beacon_of_this_run_is_recognised():
    packet = bytes([2, 1, 6, 9, 9]) + b"RadioLab" + bytes([11, 255, 255, 255, 82, 76, 1, 7, 9, 3, 25, 4])
    assert len(packet) <= 31
    assert propagation._decode(packet, bytes([7, 9])) == (3, 25, 4)
    assert propagation._decode(packet, bytes([7, 8])) is None
    for cut in range(len(packet)):
        assert propagation._decode(packet[:cut], bytes([7, 9])) is None
    assert propagation._decode(packet + bytes(6), bytes([7, 9])) == (3, 25, 4)


def test_the_analysis_finds_what_was_simulated():
    trial = propagation.simulate(powers=[6, 0, -5, -10.9, -16.5], repeats=4, sigma=1.5, seed=3)
    assert not trial.measured and "SIMULATED" in trial.summary()
    fit = trial.fit_power()
    assert fit.n == 20 and 1 in fit.slope_interval(0.999)
    for s in trial.steps():
        assert s.mean_power_dbm >= s.mean and s.variance == pytest.approx(s.sd ** 2)
        assert s.updates_heard <= s.updates_sent == 10
    assert np.mean([s.effective_n / s.n for s in trial.steps()]) < 0.5  # Consecutive values resemble each other.
    far = [propagation.simulate(distance=d, exponent=2.7, sigma=1, seed=i, powers=[6, 0, -5]) for i, d in enumerate([0.5, 1, 2, 4])]
    assert propagation.path_loss(*far).exponent == pytest.approx(2.7, abs=0.25)
    with pytest.raises(ValueError, match="different distances"):
        propagation.path_loss(far[0], far[0])


def test_missing_values_and_silent_steps():
    nan = float("nan")
    trial = propagation.Trial(
        {"time_s": [0, 1, 2, 3, 12, 13], "rssi_dbm": [-50, nan, -52, -50, nan, -60], "step": [0, 0, 0, 0, 1, 1], "power_dbm": [0, 0, 0, 0, -10, -10], "update": [0, 1, 1, 2, 0, 0]},
        {"step": [0, 1, 2], "power_code": [25, 10, 0], "power_dbm": [0, -10.9, -40], "updates_sent": [3, 3, 3]},
        {"id": "x", "measured": True, "distance_m": None},
    )
    first, second, third = trial.steps()
    assert (first.n, first.missing, first.mean, first.updates_heard) == (3, 1, pytest.approx(-152 / 3), 3)
    assert (second.n, second.missing) == (1, 1) and np.isnan(second.sd)
    assert third.n == 0 and np.isnan(third.mean)
    text = trial.summary()
    assert "nothing received" in text and "too high" in text
    with pytest.raises(ValueError, match="three different powers"):
        trial.fit_power()
    trial.plot_trace(), trial.plot_boxes(), trial.plot_histograms(), trial.plot_uncertainty()


def test_plots_say_that_the_data_are_simulated(app):
    trial = propagation.simulate(repeats=2)
    for draw in (trial.plot_trace, trial.plot_boxes, trial.plot_power, trial.plot_residuals, trial.plot_histograms, trial.plot_density, trial.plot_uncertainty, trial.plot_autocorrelation):
        draw()
        assert "(simulated)" in app.shown[-1][0]["title"], draw


def test_a_trial_is_saved_whole(tmp_path):
    trial = propagation.simulate(distance=0.3, seed=5)
    folder = trial.save(tmp_path / "trial")
    again = propagation.load(folder)
    assert again.summary() == trial.summary() and again.distance == 0.3 and not again.measured
    assert json.loads((tmp_path / "trial" / "propagation.json").read_text())["seed"] == 5
    assert sorted(os.listdir(folder)) == ["packets.csv", "propagation.json", "steps.csv"]


def test_a_box_shows_quartiles_and_outliers(app):
    plot.boxes([[1, 2, 3, 4, 5, 30], [2, 2, 2]], positions=[0, 10])
    x, y = app.series(0)
    assert np.nanmin(y) == 1 and np.nanmax(y) == 5 and np.isnan(x).sum() == 10
    assert app.series(2)[1].tolist() == [30]


def test_parameters_become_javascript():
    values = {"a": 1, "b": 0.5, "c": True, "d": None, "e": 'x "y" \\', "f": [1, 2.5], "g": np.arange(3), "h": np.float64(2)}
    assert [experiment._literal(v, k) for k, v in values.items()] == ["1", "0.5", "true", "undefined", '"x \\"y\\" \\\\"', "[1, 2.5]", "[0, 1, 2]", "2.0"]
    for wrong in (float("nan"), {}, "two\nlines"):
        with pytest.raises((TypeError, ValueError)):
            experiment._literal(wrong, "x")


def test_a_status_halfway_written_is_not_read():
    whole = b'{"schema":1,"id":"r","state":"RUNNING","seconds":1,"rows":2,"message":""}\n'
    assert experiment._parse_status(whole, "r")["rows"] == 2
    assert experiment._parse_status(whole[:30], "r") is None and experiment._parse_status(b"", "r") is None
    assert experiment._parse_status(whole, "another") is None
    with pytest.raises(experiment.ExperimentError, match="version 2"):
        experiment._parse_status(whole.replace(b'"schema":1', b'"schema":2'), "r")
