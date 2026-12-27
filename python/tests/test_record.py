import json
import os

import numpy as np
import pytest

from radiolab import experiment, files, plot
from radiolab_host import bridge


@pytest.fixture
def project(app, tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    monkeypatch.setitem(bridge.settings, "phone", {"app": "9.9", "android": "16"})
    app.answers["plot.svg"] = ("<svg/>", b"")
    (tmp_path / "main.py").write_text("print(1)\n")
    (tmp_path / "lib").mkdir()
    (tmp_path / "lib" / "a.js").write_text("print(2);\n")
    return tmp_path


def test_everything_is_kept_with_its_origin(project):
    with experiment.record("noise", seed=42, snr_db=10, powers=np.array([1, 2])) as run:
        x = run.rng.normal(size=50)
        run.data("raw", "simulated", units={"time": "s"}, time=np.arange(50) / 10, amplitude=x)
        assert run.value("mean", x.mean(), "V") == x.mean()
        run.value("battery", 87, "%", origin="declared")
        run.value("nothing", float("nan"))
        run.device({"firmware_version": "1", "hardware_name": "secret", "hardware_uid": "secret"})
        run.note("Antenna towards the window")
    d = json.loads((project / run.folder / "experiment.json").read_text())
    assert (d["state"], d["seed"], d["parameters"]) == ("COMPLETED", 42, {"snr_db": 10, "powers": [1, 2]})
    assert [v["origin"] for v in d["values"]] == ["computed", "declared", "computed"] and d["values"][2]["value"] is None
    assert d["devices"] == [{"firmware_version": "1"}]
    assert d["environment"]["app"] == "9.9" and d["environment"]["packages"]["numpy"] == np.__version__
    assert [f["path"] for f in d["files"]] == ["source/main.py", "source/lib/a.js", "data/raw.csv"]
    assert d["files"][2]["origin"] == "simulated" and d["files"][2]["units"] == {"time": "s"}

    again = experiment.load(experiment.saved()[0])
    np.testing.assert_allclose(again.data("raw")["amplitude"], np.random.default_rng(again.seed).normal(size=50))
    assert again.altered() == [] and again.values["battery"] == 87
    (project / run.folder / "data" / "raw.csv").write_text("time\n0\n")
    assert again.altered() == ["data/raw.csv"]


def test_raw_data_are_never_overwritten(project):
    with experiment.record("a") as run:
        run.data("raw", "measured", x=[1, 2])
        with pytest.raises(FileExistsError, match="never overwritten"):
            run.data("raw", "computed", x=[3, 4])
        assert files.load_csv(os.path.join(run.folder, "data", "raw.csv"))["x"].tolist() == [1, 2]
        with pytest.raises(ValueError, match="origin"):
            run.data("other", "guessed", x=[1])
    with experiment.record("a") as second:
        pass
    assert second.folder != run.folder and len(experiment.saved()) == 2


def test_a_failure_is_described(project):
    with pytest.raises(ZeroDivisionError):
        with experiment.record("b") as run:
            1 / 0
    d = files.load_json(os.path.join(run.folder, "experiment.json"))
    assert d["state"] == "FAILED" and "ZeroDivisionError" in d["error"] and isinstance(d["seed"], int)


def test_results_and_figures(project):
    with experiment.record("c") as run:
        run.figure(plot.line([1, 2, 3], title="A/B"))
        run.file("lib/a.js", origin="measured")
    assert os.path.isfile(os.path.join(run.folder, "figures", "A_B.svg")) and os.path.isfile(os.path.join(run.folder, "inputs", "a.js"))
    path = run.bundle()
    import zipfile
    names = zipfile.ZipFile(path).namelist()
    assert f"{run.id}/experiment.json" in names and f"{run.id}/figures/A_B.svg" in names
    with experiment.record("d") as run:
        pass
    # Earlier results are not copied among the programs.
    assert not os.path.exists(os.path.join(run.folder, "source", "results"))


@pytest.mark.parametrize("name", ["", "../x", "a/b", ".hidden"])
def test_names_stay_in_the_folder(project, name):
    with pytest.raises(ValueError):
        experiment.record(name)
