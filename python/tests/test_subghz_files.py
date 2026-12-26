import numpy as np
import pytest

from radiolab import files, protocols, subghz
from radiolab_host.bridge import BridgeError


def recording():
    return subghz.Recording([500, -500, 1000, -20000] + [500, -500] * 5)


def test_durations_are_split_by_level():
    r = recording()
    assert list(r.pulses[:2]) == [500, 1000] and r.gaps.max() == 20000
    assert r.total == pytest.approx(0.027)
    t, level = r.levels()
    assert t[1] == 500 and list(level[:4]) == [1, 0, 1, 0]
    assert list(r.sampled(250)[:5]) == [1, 1, 0, 0, 1]


def test_bursts_are_separated_by_long_gaps():
    assert [len(b) for b in recording().bursts(minimum=3)] == [3, 10]


def test_outside_the_app_the_reason_is_clear():
    with pytest.raises(BridgeError, match="inside the RadioLab app"):
        subghz.parse("x")


def test_packets_keep_repeated_measurements_in_order(app):
    m = [{"name": f"Temperature {i}", "value": v, "unit": "°C", "origin": "declared"} for i, v in ((1, 21.0), (2, 20.5))]
    app.answers["ble.parse"] = ({"name": None, "services": [], "tx_power": None, "structures": [], "format": "BTHome V2", "fields": [], "measurements": m, "notes": []}, b"")
    p = protocols.parse_service_data("FCD2", "40 02 34 08 02 02 08")
    assert app.calls[0][1] == bytes.fromhex("0A16D2FC40023408020208")
    assert p.values("Temperature") == [21.0, 20.5]


def test_csv_and_json_round_trip(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    files.save_csv("results/a.csv", t=[0.5, 1.5], rssi=[-60.0, np.nan], name=["a", "b,c"])
    back = files.load_csv("results/a.csv")
    assert back["t"].tolist() == [0.5, 1.5] and np.isnan(back["rssi"][1]) and back["name"][1] == "b,c"
    with pytest.raises(ValueError):
        files.save_csv("b.csv", a=[1], b=[1, 2])
    files.save_json("c.json", {"mean": np.float64(1.5), "values": np.arange(3)})
    assert files.load_json("c.json") == {"mean": 1.5, "values": [0, 1, 2]}
