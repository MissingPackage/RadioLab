import numpy as np
import pytest

from radiolab import widgets


def kinds(r):
    """What was shown, in order; printed text may arrive in several pieces."""
    shown = [h["type"] for h, _ in r.messages if h["type"] not in ("started", "variables", "finished")]
    return [k for i, k in enumerate(shown) if i == 0 or k != "stdout" or shown[i - 1] != k]


def test_cells_share_their_variables_and_show_the_last_value(session):
    assert session.cell("x = 20").status == "ok"
    r = session.cell("print('hi')\nx + 1", cell="b")
    assert kinds(r) == ["stdout", "value"]
    assert r.all("value")[0]["text"] == "21"
    assert session.cell("_ * 2", cell="c").all("value")[0]["text"] == "42"


def test_each_notebook_has_its_own_variables_and_files_do_not_touch_them(session):
    session.cell("x = 1", name="one.ipynb")
    session.cell("x = 2", name="two.ipynb")
    session.run("x = 3")
    assert session.run("x", mode="console").all("value")[0]["text"] == "3"
    assert session.cell("x", name="one.ipynb").all("value")[0]["text"] == "1"
    # The console follows whatever ran last.
    assert session.run("x", mode="console").all("value")[0]["text"] == "1"
    session.channel.send({"type": "reset", "notebook": session.folder + "/one.ipynb"})
    session.until("variables")
    assert session.cell("x", name="one.ipynb").all("error")[0]["kind"] == "NameError"
    assert session.cell("x", name="two.ipynb").all("value")[0]["text"] == "2"


def test_errors_name_the_cell_even_from_another_one(session):
    session.cell("def f(v):\n    return 1 / v")
    e = session.cell("\nf(0)", cell="b").all("error")[0]
    assert [(f["file"], f["line"], f["source"]) for f in e["frames"]] == [("<cell 2>", 2, "f(0)"), ("<cell 1>", 2, "return 1 / v")]


def test_text_and_plots_keep_their_order(session):
    r = session.cell("from radiolab import plot\nprint('a')\nplot.line([1, 2])\nprint('b')\nplot.line([1, 2])")
    # The figure returned by the last line has already been shown.
    assert kinds(r) == ["stdout", "plot", "stdout", "plot"]


def test_a_figure_changed_after_being_shown_is_shown_again(session):
    r = session.cell("from radiolab import plot\nf = plot.line([1, 2])\nf.line([2, 1])")
    assert kinds(r) == ["plot", "plot"]


def test_tables_formulas_and_matplotlib_figures(session):
    r = session.cell("import pandas as pd\npd.DataFrame({'n': [1, 2], 'v': [0.5, float('nan')], 's': ['a', 'b']})")
    v = r.all("value")[0]
    assert v["table"] == {"columns": ["n", "v", "s"], "index": ["0", "1"], "rows": [[1, 0.5, "a"], [2, "nan", "b"]], "total": [2, 3]}
    assert "0.5" in v["text"]
    mixed = session.cell("pd.DataFrame({'n': [1], 'v': [0.5]})").all("value")[0]["table"]["rows"][0]
    assert [type(v) for v in mixed] == [int, float]
    big = session.cell("display(pd.Series(range(1000), name='k'))").all("value")[0]["table"]
    assert len(big["rows"]) == 200 and big["total"] == [1000, 1] and big["columns"] == ["k"]
    assert session.cell("import matplotlib.pyplot as plt\nplt.plot([1, 2]);").all("image")
    pytest.importorskip("sympy")
    assert session.cell("import sympy\nsympy.sqrt(sympy.Symbol('x')) / 2").all("value")[0]["latex"] == "\\frac{\\sqrt{x}}{2}"


INTERACT = """
import time
from radiolab import widgets

@widgets.interact(x=(0, 10), wave=["sine", "square"], twice=False)
def show(x, wave, twice):
    if x == 9:
        print("slow", end="")
        time.sleep(60)
    if x == 8:
        raise ValueError("no")
    print(x, wave, twice)
    return x * 2
"""


def test_controls_run_the_function_again(session):
    r = session.cell(INTERACT)
    assert kinds(r) == ["controls", "area", "stdout", "value", "area"]
    controls = r.all("controls")[0]
    group = controls["group"]
    assert [(c["name"], c["kind"], c["value"]) for c in controls["controls"]] == [("x", "slider", 5), ("wave", "menu", 0), ("twice", "check", False)]
    assert r.text() == "5 sine False\n"
    session.move(group, {"x": 7, "wave": 1, "twice": True})
    r = type(r)(session.until("finished"))
    assert r.text() == "7 square True\n" and r.all("value")[0]["text"] == "14"
    assert not r.all("variables")
    assert [a["group"] for a in r.all("area")] == [group, None]


def test_a_control_survives_errors_and_stops(session):
    group = session.cell(INTERACT).all("controls")[0]["group"]
    session.move(group, {"x": 8})
    messages = session.until("finished")
    assert [h["type"] for h, _ in messages if h["type"] in ("area", "error")] == ["area", "error", "area"]
    assert messages[-1][0]["status"] == "ok"
    n = session.move(group, {"x": 9})
    session.until("stdout")
    session.channel.send({"type": "stop", "run": n})
    messages = session.until("finished")
    assert messages[-1][0]["status"] == "stopped"
    assert [h["whole"] for h, _ in messages if h["type"] == "area" and h["group"] is None] == [False]
    session.move(group, {"x": 1})
    assert "1 sine False\n" == "".join(h["text"] for h, _ in session.until("finished") if h["type"] == "stdout")


def test_controls_disappear_with_their_cell(session):
    group = session.cell(INTERACT).all("controls")[0]["group"]
    session.cell("pass")
    session.move(group, {"x": 1})
    assert [h["type"] for h, _ in session.until("finished")] == ["started", "finished"]


def test_in_a_program_the_function_runs_once(session):
    r = session.run(INTERACT)
    assert r.status == "ok" and r.text() == "5 sine False\n" and not r.all("controls")


def test_values_are_brought_onto_the_scale():
    s = widgets.Slider(0, 1)
    assert s.value == 0.5 and s._read(0.123456) == pytest.approx(0.125) and s._read(7) == 1
    assert widgets.Slider(1, 100).step == 1 and isinstance(widgets.Slider(1, 100)._read(33.4), int)
    assert widgets.Slider(-180, 180, 10)._read(-94) == -90
    r = widgets.RangeSlider(0, 500, value=(300, 100))
    assert r.value == (100, 300) and r._shown(r.value) == [100, 300]
    d = widgets.Dropdown({"Hann": "hann", "None": None})
    assert d._describe() == {"options": ["Hann", "None"]} and d._shown("hann") == 0 and d._read(1) is None
    n = widgets.Number(868.35, low=300, high=928)
    assert n._read(1000) == 928 and isinstance(n._read(400), float)


def test_controls_are_guessed_from_short_forms_and_defaults(monkeypatch):
    shown = []
    monkeypatch.setattr(widgets.bridge, "show_controls", lambda g: shown.append(g) or True)

    def f(a, b=2, c="x", d=None, *, e):
        return a, b, c, d, e

    assert widgets.interact(f, a=(0.0, 1.0), e={"one": 1}) is f
    assert [(n, c.kind) for n, c in shown[0].controls.items()] == [("a", "slider"), ("b", "number"), ("c", "text"), ("e", "menu")]
    assert shown[0].call({"a": 1}) == (1.0, 2, "x", None, 1)


def test_mistakes_are_explained():
    with pytest.raises(TypeError, match="no argument called y"):
        widgets.interact(lambda x: 0, x=1, y=2)
    with pytest.raises(TypeError, match="x needs a control"):
        widgets.interact(lambda x: 0)
    with pytest.raises(ValueError, match="below"):
        widgets.Slider(3, 1)
    with pytest.raises(ValueError, match="among the options"):
        widgets.Dropdown([1, 2], value=3)
    with pytest.raises(TypeError, match="No control"):
        widgets.interact(lambda x: 0, x=np.zeros(3))


def test_files_of_the_project(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    (tmp_path / "data").mkdir()
    (tmp_path / "data" / "a.csv").write_text("")
    (tmp_path / "b.csv").write_text("")
    (tmp_path / "c.txt").write_text("")
    f = widgets.File("*.csv")
    assert f.names == ["b.csv", "data/a.csv"] and f.value == "b.csv" and f._read(1) == "data/a.csv"
    assert widgets.File("*.wav").value is None


def test_commands_of_jupyter_are_skipped(session):
    r = session.cell("%matplotlib inline\n!ls\nx = 7 % 4\nx")
    assert r.status == "ok" and r.all("value")[0]["text"] == "3"
    assert "!ls" in r.text("stderr") and "matplotlib" not in r.text("stderr")
    assert session.cell("%time\nx = = 1", cell="b").all("error")[0]["kind"] == "SyntaxError"
    assert session.run("%time").all("error")[0]["kind"] == "SyntaxError"
