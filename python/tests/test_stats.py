import numpy as np
import pytest

from radiolab import stats


def test_missing_rssi_never_enters_the_computation():
    r = stats.clean_rssi([-60, 127, None, -62])
    d = stats.describe(r)
    assert (d.n, d.missing, d.mean) == (2, 2, -61)
    model = stats.fit_path_loss([1, 1, 10, 10, 100], [-40, 127, -60, -60, -80])
    assert model.n == 4 and model.exponent == pytest.approx(2) and model.p0 == pytest.approx(-40)


def test_path_loss_recovers_its_parameters():
    d = np.repeat([0.5, 1, 2, 4, 8, 16], 200)
    model = stats.fit_path_loss(d, stats.simulate_path_loss(d, -55, 2.7, 4, seed=2))
    assert 2.7 in model.exponent_interval(0.99)
    assert model.sigma == pytest.approx(4, rel=0.1)
    assert model.distance_for(model.rssi_at(3)) == pytest.approx(3)
    assert "exponent" in model.summary()


def test_regression_agrees_with_scipy():
    from scipy.stats import linregress
    rng = np.random.default_rng(1)
    x = rng.uniform(0, 10, 50)
    y = 3 + 2 * x + rng.normal(0, 1, 50)
    a, b = stats.linear_regression(x, y), linregress(x, y)
    assert a.slope == pytest.approx(b.slope) and a.intercept == pytest.approx(b.intercept)
    assert a.slope_error == pytest.approx(b.stderr) and a.intercept_error == pytest.approx(b.intercept_stderr)
    assert a.r2 == pytest.approx(b.rvalue ** 2)
    low, high = a.band(5.0, prediction=True)
    assert low < a.predict(5.0) < high


def test_welch_agrees_with_scipy():
    from scipy.stats import ttest_ind
    rng = np.random.default_rng(4)
    a, b = rng.normal(0, 1, 30), rng.normal(0.5, 2, 50)
    assert stats.welch_test(a, b).p_value == pytest.approx(ttest_ind(a, b, equal_var=False).pvalue)


def test_intervals_cover_as_promised():
    hits = stats.monte_carlo(lambda rng: 5 in stats.mean_interval(rng.normal(5, 2, 12)), 2000, seed=7)
    assert np.mean(hits) == pytest.approx(0.95, abs=0.015)


def test_effective_size_shrinks_with_correlation():
    rng = np.random.default_rng(3)
    e = rng.normal(size=5000)
    x = np.empty(5000)
    x[0] = e[0]
    for i in range(1, 5000):
        x[i] = 0.8 * x[i - 1] + e[i]
    # For this process the exact ratio is (1 − 0.8) / (1 + 0.8) = 1/9.
    assert stats.effective_size(x) == pytest.approx(5000 / 9, rel=0.3)
    assert stats.effective_size(e) > 4000


def test_wilson_without_successes():
    low, high = stats.wilson(0, 100)
    assert low == 0 and high == pytest.approx(0.037, abs=0.001)


def test_bootstrap_repeats_with_the_seed():
    x = np.random.default_rng(1).normal(size=80)
    a, b = stats.bootstrap(x, np.median, 500, seed=1), stats.bootstrap(x, np.median, 500, seed=1)
    assert a.interval == b.interval and a.estimate in a.interval


def test_roc_agrees_with_the_theory():
    rng = np.random.default_rng(5)
    curve = stats.roc(rng.normal(0, 1, 20_000), rng.normal(1.5, 1, 20_000))
    assert curve.auc == pytest.approx(stats.roc_theory(1.5).auc, abs=0.01)
    assert curve.false_alarm[0] == 0 and curve.detection[-1] == 1
    assert np.all(np.diff(curve.false_alarm) >= 0)


def test_mean_of_powers():
    assert stats.mean_power_dbm([-50, -50]) == pytest.approx(-50)
    assert stats.mean_power_dbm([-40, -60]) == pytest.approx(-42.967, abs=0.001)
