import os
import time

ACCEPTANCE = """
import numpy as np
from radiolab import plot

fs = 10000
t = np.arange(0, 1, 1 / fs)
rng = np.random.default_rng(42)
signal = np.sin(2 * np.pi * 100 * t) + 0.5 * np.sin(2 * np.pi * 350 * t) + 0.25 * np.sin(2 * np.pi * 800 * t)
received = signal + rng.normal(0, 0.2, len(t))
spectrum = np.abs(np.fft.rfft(received)) * 2 / len(t)
frequencies = np.fft.rfftfreq(len(t), 1 / fs)
print("Samples:", len(t))
plot.line(t[:500], received[:500], title="Received signal", xlabel="Time (s)", ylabel="Amplitude")
plot.line(frequencies, spectrum, title="Spectrum", xlabel="Frequency (Hz)", ylabel="Magnitude")
"""


def test_the_acceptance_script_shows_two_plots(session):
    import numpy as np
    r = session.run(ACCEPTANCE)
    assert r.status == "ok", r.all("error")
    assert r.text() == "Samples: 10000\n"
    plots = [(h, b) for h, b in r.messages if h["type"] == "plot"]
    assert [h["title"] for h, _ in plots] == ["Received signal", "Spectrum"]
    header, blob = plots[1]
    assert header["x"]["label"] == "Frequency" and header["x"]["unit"] == "Hz"
    data = np.frombuffer(blob, "<f8")
    (start, n), (from_y, _) = header["series"][0]["x"], header["series"][0]["y"]
    f, m = data[start:start + n], data[from_y:from_y + n]
    assert sorted(f[np.argsort(m)[-3:]]) == [100, 350, 800]


def test_errors_carry_the_line_and_the_traceback(session):
    r = session.run("def f(x):\n    return 1 / x\n\nf(0)\n")
    assert r.status == "error"
    e = r.all("error")[0]
    assert e["kind"] == "ZeroDivisionError"
    assert [(f["line"], f["function"], f["own"]) for f in e["frames"]] == [(4, "<module>", True), (2, "f", True)]
    assert "return 1 / x" in e["text"]


def test_syntax_errors_point_to_the_line(session):
    e = session.run("a = 1\nb = = 2\n").all("error")[0]
    assert e["kind"] == "SyntaxError"
    assert e["frames"][-1]["line"] == 2


def test_the_console_continues_from_the_last_run(session):
    session.run("x = 20\n")
    r = session.run("y = x + 1\ny * 2", mode="console")
    assert r.all("value")[0]["text"] == "42"
    names = {v["name"] for v in r.all("variables")[0]["variables"]}
    assert {"x", "y"} <= names
    session.channel.send({"type": "reset"})
    session.until("variables")
    assert session.run("x", mode="console").all("error")[0]["kind"] == "NameError"


def test_stop_interrupts_a_loop_and_a_sleep_and_the_session_survives(session):
    for code in ("print('go')\nwhile True:\n    pass\n", "import time\nprint('go')\ntime.sleep(60)\n"):
        n = session.start(code)
        session.until("stdout")
        start = time.monotonic()
        session.channel.send({"type": "stop", "run": n})
        assert session.until("finished")[-1][0]["status"] == "stopped"
        assert time.monotonic() - start < 2
        assert session.run("print(1)").text() == "1\n"


def test_a_late_stop_does_not_hit_the_next_run(session):
    for _ in range(20):
        n = session.start("pass")
        session.channel.send({"type": "stop", "run": n})
        session.until("finished")
        session.channel.send({"type": "stop", "run": n})
        assert session.run("for i in range(1000): pass").status == "ok"


def test_input_asks_the_user(session):
    session.start("name = input('Name? ')\nprint('Hello', name)")
    assert session.until("input")[-1][0]["prompt"] == "Name? "
    session.channel.send({"type": "input", "text": "radio"})
    out = "".join(h["text"] for h, _ in session.until("finished") if h["type"] == "stdout")
    assert out == "Hello radio\n"


def test_project_modules_are_read_again_after_an_edit(session, tmp_path):
    (tmp_path / "helper.py").write_text("value = 1\n")
    assert session.run("import helper\nprint(helper.value)").text() == "1\n"
    (tmp_path / "helper.py").write_text("value = 1000\n")
    assert session.run("import helper\nprint(helper.value)").text() == "1000\n"


def test_files_are_relative_to_the_project(session, tmp_path):
    r = session.run("from radiolab import files\nfiles.save_csv(files.result('a.csv'), n=[1, 2])")
    assert r.status == "ok", r.all("error")
    assert (tmp_path / "results" / "a.csv").read_text().split() == ["n", "1", "2"]


def test_matplotlib_figures_arrive_as_images(session):
    r = session.run("import matplotlib.pyplot as plt\nplt.plot([1, 2])\nplt.title('T')\nplt.show()")
    assert r.status == "ok", r.all("error")
    header, blob = [m for m in r.messages if m[0]["type"] == "image"][0]
    assert header["title"] == "T" and blob[:4] == b"\x89PNG"


def test_calls_reach_the_app_and_can_be_stopped(session):
    session.on["call"] = lambda h, b: session.channel.send({"type": "reply", "id": h["id"], "value": {"frequency": 433920000, "preset": None, "warnings": []}}, b"\0" * 16)
    r = session.run("from radiolab import subghz\nprint(len(subghz.parse('x')))")
    assert r.text() == "2\n", r.all("error")
    session.on.clear()
    n = session.start("from radiolab import subghz\nsubghz.parse('x')")
    session.until("call")
    session.channel.send({"type": "stop", "run": n})
    assert session.until("finished")[-1][0]["status"] == "stopped"


def test_a_flood_of_output_arrives_whole(session):
    r = session.run("for i in range(20000): print(i)")
    assert r.text().split() == [str(i) for i in range(20000)]
    assert len(r.all("stdout")) < 2000


def test_a_dead_process_closes_the_channel(session):
    session.start("import os\nos._exit(3)")
    while session.channel.receive() is not None:
        pass
    assert session.process.wait(5) == 3


def test_packages_are_listed(session):
    session.channel.send({"type": "packages"})
    found = {p["name"].lower(): p["version"] for p in session.until("packages")[-1][0]["packages"]}
    assert found["numpy"] and found["scipy"]
    assert os.path.isdir(session.folder)


def test_printed_text_does_not_wait_for_the_end_of_a_computation(session):
    seen = []
    session.on["stdout"] = lambda h, b: seen.append((time.monotonic(), h["text"]))
    session.start("import time\nend = time.monotonic() + 0.5\nprint('a')\nprint('b')\nwhile time.monotonic() < end: pass")
    session.until("finished")
    end = time.monotonic()
    assert "".join(t for _, t in seen) == "a\nb\n"
    assert end - seen[-1][0] > 0.1


def test_a_long_operation_reports_and_can_be_cancelled(session):
    def answer(header, blob):
        for done in (1, 2):
            session.channel.send({"type": "progress", "id": header["id"], "done": done, "total": 9})
        if header["name"] == "short":
            session.channel.send({"type": "reply", "id": header["id"], "value": 5})
    session.on["call"] = answer
    r = session.run("from radiolab_host import bridge\ndef p(a, b): print(a, b)\nprint(bridge.call('short', progress=p, name='x')[0])")
    assert r.text() == "1 9\n2 9\n5\n"
    r = session.run("from radiolab_host import bridge\ndef p(a, b): 1 / 0\nbridge.call('long', progress=p)")
    assert r.status == "error" and len(r.all("cancel")) == 1


def test_asyncio_can_be_stopped(session):
    n = session.start("import asyncio\nprint('go')\nasyncio.run(asyncio.sleep(60))")
    session.until("stdout")
    time.sleep(0.2)
    session.channel.send({"type": "stop", "run": n})
    assert session.until("finished")[-1][0]["status"] == "stopped"


def test_await_works_outside_functions_in_cells(session):
    assert session.cell("import asyncio\nawait asyncio.sleep(0)\nx = await asyncio.sleep(0, 7)").status == "ok"
    assert session.cell("await asyncio.sleep(0, x)").all("value")[0]["text"] == "7"
    assert session.cell("asyncio.run(asyncio.sleep(0, 8))").all("value")[0]["text"] == "8"
