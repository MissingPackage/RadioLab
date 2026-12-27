"""The interpreter session: runs code, captures what it prints, stops it on request."""

import ast
import builtins
import ctypes
import inspect
import io
import linecache
import os
import platform
import queue
import re
import selectors
import sys
import threading
import time
import traceback
import types
import warnings

from . import bridge, display, inspection

_HERE = os.path.dirname(os.path.abspath(__file__))
_FLUSH_SECONDS = 0.04
_FLUSH_CHARS = 8192
_real_sleep = time.sleep
_ORDERED = {"plot", "image", "value", "controls", "area", "error"}

_COMMAND = re.compile(r"[%!]")


class _Selector(selectors.DefaultSelector):
    """What asyncio waits on, in short steps: a stop is noticed only between two instructions."""

    def select(self, timeout=None):
        end = None if timeout is None else time.monotonic() + timeout
        while True:
            left = 0.05 if end is None else min(0.05, end - time.monotonic())
            found = super().select(max(left, 0))
            if found or end is not None and time.monotonic() >= end:
                return found


class _Stream(io.TextIOBase):
    """Collects small writes and sends them together, so that a print loop does not flood the app."""

    def __init__(self, host, name):
        self._host = host
        self._name = name
        self._parts = []
        self._size = 0
        self._last = 0.0
        self._lock = threading.RLock()

    encoding = "utf-8"
    errors = "strict"

    def writable(self):
        return True

    def write(self, text):
        if not isinstance(text, str):
            raise TypeError("write() argument must be str, not " + type(text).__name__)
        with self._lock:
            self._parts.append(text)
            self._size += len(text)
            due = self._size >= _FLUSH_CHARS or time.monotonic() - self._last >= _FLUSH_SECONDS
        if due:
            self.flush()
        else:
            self._host.unsent.set()
        return len(text)

    def flush(self):
        with self._lock:
            if not self._parts:
                return
            text = "".join(self._parts)
            self._parts = []
            self._size = 0
            self._last = time.monotonic()
            # Sent while holding the lock: two threads printing must not swap their texts.
            for i in range(0, len(text), 1 << 20):
                self._host.emit({"type": self._name, "text": text[i:i + (1 << 20)]})


class _Input(io.TextIOBase):
    """Standard input: every line is asked to the user."""

    def __init__(self, host):
        self._host = host

    def readable(self):
        return True

    def readline(self, size=-1):
        return self._host.ask("") + "\n"


class Host:
    def __init__(self, channel, home):
        self.channel = channel
        self.home = home
        self._jobs = queue.Queue()
        self._answers = queue.Queue()
        self._guard = threading.Lock()
        self._running = None
        self._last_run = 0
        self._console_count = 0
        self._projects = set()
        self._namespace = None
        # Variables of the notebooks, by path: each has its own, and running a file does not touch them.
        self._notebooks = {}
        self._groups = {}
        self._cell = None
        self._in_area = False
        self._loop = None
        #: Set when printed text is waiting to be sent.
        self.unsent = threading.Event()
        self._thread = threading.Thread(target=self._work, name="python", daemon=True)

    # Life of the process

    def serve(self):
        """Runs until the app closes the channel."""
        bridge.attach(self)
        self._out = _Stream(self, "stdout")
        self._err = _Stream(self, "stderr")
        sys.stdout, sys.stderr, sys.stdin = self._out, self._err, _Input(self)
        builtins.input = self._input
        builtins.display = self.display
        time.sleep = self._sleep
        selectors.DefaultSelector = _Selector
        os.environ.setdefault("MPLBACKEND", "module://radiolab_host.pictures")
        os.environ.setdefault("MPLCONFIGDIR", os.path.join(self.home, "matplotlib"))
        # As in an ordinary Python: `open(...).read()` in one line is not worth a warning.
        warnings.filterwarnings("ignore", category=ResourceWarning)
        self._fresh_namespace(None)
        # Deep recursion inside C extensions needs more than the default stack of a secondary thread.
        threading.stack_size(16 * 1024 * 1024)
        self._thread.start()
        threading.stack_size(0)
        threading.Thread(target=self._flush, name="output", daemon=True).start()
        self.channel.send({
            "type": "hello", "python": platform.python_version(), "machine": platform.machine(),
            "pid": os.getpid(), "page_size": os.sysconf("SC_PAGE_SIZE"),
        })
        while True:
            message = self.channel.receive()
            if message is None:
                return
            header, blob = message
            kind = header.get("type")
            if kind == "stop":
                self._stop(header.get("run"))
            elif kind == "input":
                self._answers.put(header.get("text", ""))
            elif kind == "configure":
                bridge.settings.update(header.get("settings", {}))
            elif kind in ("reply", "progress"):
                bridge.answered(header, blob)
            else:
                self._jobs.put(header)

    def _flush(self):
        """What was printed just before a long wait or computation must not stay hidden until its end."""
        while True:
            self.unsent.wait()
            _real_sleep(_FLUSH_SECONDS)
            self.unsent.clear()
            self._out.flush()
            self._err.flush()

    def _work(self):
        while True:
            try:
                self._handle(self._jobs.get())
            except KeyboardInterrupt:
                pass  # A stop that arrived just after the run had ended.
            except BaseException:  # noqa: B036 - the session must outlive any mistake in the host itself
                self.emit({"type": "stderr", "text": traceback.format_exc()})

    def _handle(self, job):
        kind = job.get("type")
        if kind == "run":
            self._run(job)
        elif kind == "reset":
            notebook = job.get("notebook")
            if notebook is None:
                self._notebooks.clear()
                self._groups.clear()
            else:
                self._notebooks.pop(notebook, None)
                self._groups = {n: g for n, g in self._groups.items() if g[1][0] != notebook}
            self._fresh_namespace(None)
            self._forget_modules()
            self.emit({"type": "variables", "variables": []})
        elif kind == "variables":
            self.emit({"type": "variables", "variables": inspection.variables(self._namespace)})
        elif kind == "packages":
            self.emit({"type": "packages", "packages": inspection.packages()})

    def emit(self, header, blob=b""):
        header.setdefault("run", self._last_run)
        if header["type"] in _ORDERED:
            # What was printed before a plot must arrive before it.
            self._out.flush()
            self._err.flush()
        self.channel.send(header, blob)

    # Running code

    def _run(self, job):
        run = job["run"]
        project = job.get("project")
        while not self._answers.empty():
            self._answers.get_nowait()
        start = time.perf_counter()
        try:
            # From here on a stop may arrive between any two instructions.
            with self._guard:
                self._running = run
                self._last_run = run
            self.emit({"type": "started"})
            status = self._attempt(job, project)
        except KeyboardInterrupt:
            status = "stopped"
        while True:
            try:
                with self._guard:
                    self._running = None
                    # Forget a stop requested too late, so that it cannot hit the next run.
                    ctypes.pythonapi.PyThreadState_SetAsyncExc(ctypes.c_ulong(threading.get_ident()), None)
                break
            except KeyboardInterrupt:
                status = "stopped"
        seconds = time.perf_counter() - start
        try:
            # Moving a control repeats many times a second: the list can wait.
            if job["mode"] != "widget":
                self.emit({"type": "variables", "variables": inspection.variables(self._namespace)})
        finally:
            self.emit({"type": "finished", "status": status, "seconds": seconds, "memory": inspection.memory()})

    def _attempt(self, job, project):
        self._cell = None
        self._in_area = False
        try:
            try:
                if job["mode"] == "widget":
                    self._widget(job, project)
                else:
                    self._execute(job, project)
            finally:
                self._out.flush()
                self._err.flush()
        except KeyboardInterrupt:
            return "stopped"
        except SystemExit as e:
            if e.code in (None, 0):
                return "ok"
            self.emit({"type": "error", "kind": "SystemExit", "message": str(e.code), "frames": [], "text": f"SystemExit: {e.code}"})
        except BaseException as e:  # noqa: B036 - whatever the user's code raises is reported, not propagated
            self.emit(self._describe(e))
        else:
            return "ok"
        return "error"

    def _enter(self, project):
        if project:
            self._projects.add(project)
            os.makedirs(project, exist_ok=True)
            os.chdir(project)
            sys.path[:] = [project] + [p for p in sys.path if p not in self._projects and p != ""]

    def _execute(self, job, project):
        code = job["code"]
        mode = job["mode"]
        self._enter(project)
        if mode == "file":
            path = job["path"]
            self._forget_modules()
            self._fresh_namespace(path)
            sys.argv = [path]
            # The editor's text, which may not have reached the disk, is what tracebacks must quote.
            for name in [k for k, v in linecache.cache.items() if len(v) == 4 and v[1] is None and not k.startswith("<")]:
                del linecache.cache[name]
            linecache.checkcache()
            linecache.cache[path] = (len(code), None, code.splitlines(True), path)
            exec(compile(code, path, "exec", dont_inherit=True), self._namespace)
            return
        if mode == "cell":
            self._use_notebook(job["path"])
            self._cell = (job["path"], job["cell"])
            # The controls made by the previous run of the cell go away with its output.
            for number in [n for n, (_, cell) in self._groups.items() if cell == self._cell]:
                del self._groups[number]
            self._pieces(code, f"<cell {job['count']}>")
            display.open_figures()
            return
        # Selections and console lines work on the variables left by the last run.
        self._console_count += 1
        # A numbered part has its lines at the same height as in the file: errors can point there.
        self._pieces(code, job["path"] if job.get("numbered") else f"<{mode} {self._console_count}>")

    def _pieces(self, code, name):
        """Runs a part of a program on the current variables and shows the value of its last expression."""
        lines = code.splitlines(True)
        linecache.cache[name] = (len(code), None, lines, name)
        tree = self._parse(code, name)
        last = tree.body.pop() if tree.body and isinstance(tree.body[-1], ast.Expr) else None
        self._evaluate(compile(tree, name, "exec", ast.PyCF_ALLOW_TOP_LEVEL_AWAIT, dont_inherit=True))
        if last is not None:
            value = self._evaluate(compile(ast.Expression(last.value), name, "eval", ast.PyCF_ALLOW_TOP_LEVEL_AWAIT, dont_inherit=True))
            if value is not None:
                self._namespace["_"] = value
                self.display(value)

    def _evaluate(self, code):
        """Runs compiled code. In cells and in the console `await` may be used outside functions, as in Jupyter."""
        value = eval(code, self._namespace)
        if not code.co_flags & inspect.CO_COROUTINE:
            return value
        import asyncio
        if self._loop is None or self._loop.is_closed():
            self._loop = asyncio.new_event_loop()
        asyncio.set_event_loop(self._loop)
        task = self._loop.create_task(value)
        try:
            return self._loop.run_until_complete(task)
        except KeyboardInterrupt:
            # The interrupted task must not go on together with the next cell.
            task.cancel()
            try:
                self._loop.run_until_complete(task)
            except (asyncio.CancelledError, KeyboardInterrupt):
                pass
            raise

    def _parse(self, code, name):
        try:
            return ast.parse(code, name)
        except SyntaxError:
            # Notebooks written with Jupyter contain commands that are not Python, such as "%matplotlib inline".
            lines = code.split("\n")
            commands = [i for i, line in enumerate(lines) if _COMMAND.match(line)]
            if self._cell is None or not commands:
                raise
            skipped = [lines[i].strip() for i in commands]
            for i in commands:
                lines[i] = "pass"
            tree = ast.parse("\n".join(lines), name)
            # Figures appear in the page anyway.
            skipped = [c for c in skipped if not c.startswith("%matplotlib")]
            if skipped:
                print("Skipped, only Jupyter knows it: " + ", ".join(skipped), file=sys.stderr)
            return tree

    def display(self, *values):
        """Shows values as the last line of a cell does: tables, formulas and figures in their own form."""
        for value in values:
            shown = display.describe(value)
            if shown is not None:
                self.emit(shown)

    # Notebooks

    def _use_notebook(self, path):
        module = self._notebooks.get(path)
        if module is None:
            self._fresh_namespace(None)
            self._notebooks[path] = sys.modules["__main__"]
        else:
            sys.modules["__main__"] = module
            self._namespace = module.__dict__

    def show_controls(self, group):
        """Called by `radiolab.widgets`. Only a cell has a place for controls, and not inside other controls."""
        if self._cell is None or self._in_area or threading.get_ident() != self._thread.ident:
            return False
        self._groups[group.id] = (group, self._cell)
        self.emit({"type": "controls", "group": group.id, "controls": group.describe()})
        self._in_group(group, {})
        return True

    def _widget(self, job, project):
        found = self._groups.get(job["group"])
        if found is None:
            return
        self._enter(project)
        group, (path, _) = found
        self._use_notebook(path)
        self._in_group(group, job["values"])

    def _in_group(self, group, values):
        """Runs the function of a group of controls: what it shows replaces what it showed before."""
        self.emit({"type": "area", "group": group.id})
        self._in_area = True
        whole = False
        try:
            try:
                value = group.call(values)
                if value is not None:
                    self.display(value)
                display.open_figures()
            except (KeyboardInterrupt, SystemExit):
                raise
            except BaseException as e:  # noqa: B036 - shown in its place, the controls stay usable
                self.emit(self._describe(e))
            whole = True
        finally:
            self._in_area = False
            self.emit({"type": "area", "group": None, "whole": whole})

    def _fresh_namespace(self, path):
        module = types.ModuleType("__main__")
        if path:
            module.__file__ = path
        module.__builtins__ = builtins
        sys.modules["__main__"] = module
        self._namespace = module.__dict__

    def _forget_modules(self):
        """The project's own modules are read again at every run, so that edits take effect."""
        roots = tuple(p.rstrip(os.sep) + os.sep for p in self._projects)
        if not roots:
            return
        for name, module in list(sys.modules.items()):
            file = getattr(module, "__file__", None)
            if name != "__main__" and file and os.path.abspath(file).startswith(roots):
                del sys.modules[name]

    def _describe(self, error):
        frames = []
        for f in traceback.extract_tb(error.__traceback__):
            path = f.filename
            if os.path.abspath(path).startswith(_HERE + os.sep) or path.startswith("<frozen"):
                continue
            own = path.startswith("<") or any(path.startswith(p.rstrip(os.sep) + os.sep) for p in self._projects)
            frames.append({"file": path, "line": f.lineno, "function": f.name, "source": (f.line or "").strip(), "own": own})
        if isinstance(error, SyntaxError) and error.filename:
            frames.append({
                "file": error.filename, "line": error.lineno or 1, "function": "", "source": (error.text or "").strip(), "own": True,
                "column": error.offset or 0,
            })
        try:
            message = error.msg if isinstance(error, SyntaxError) else str(error)
        except Exception:
            message = "(the exception cannot be shown)"
        kind = type(error).__name__
        lines = ["Traceback (most recent call last):"] if frames else []
        for f in frames:
            lines.append(f'  File "{f["file"]}", line {f["line"]}' + (f', in {f["function"]}' if f["function"] else ""))
            if f["source"]:
                lines.append("    " + f["source"])
        lines.append(f"{kind}: {message}" if message else kind)
        cause = error.__cause__ or (None if error.__suppress_context__ else error.__context__)
        result = {"type": "error", "kind": kind, "message": message, "frames": frames[-60:], "text": "\n".join(lines)}
        if cause is not None:
            result["cause"] = f"{type(cause).__name__}: {cause}"
        return result

    # Stopping and waiting

    def _stop(self, run):
        """Raises KeyboardInterrupt in the running code. A long call inside C code notices only when it returns:
        if it does not, the app ends this whole process."""
        with self._guard:
            if self._running is None or (run is not None and run != self._running):
                return
            ctypes.pythonapi.PyThreadState_SetAsyncExc(ctypes.c_ulong(self._thread.ident), ctypes.py_object(KeyboardInterrupt))

    def _sleep(self, seconds):
        """time.sleep in short steps, because a stop is noticed only between two instructions."""
        if seconds < 0:
            raise ValueError("sleep length must be non-negative")
        end = time.monotonic() + seconds
        while True:
            left = end - time.monotonic()
            if left <= 0.05:
                if left > 0:
                    _real_sleep(left)
                return
            _real_sleep(0.05)

    def ask(self, prompt):
        self._out.flush()
        self.emit({"type": "input", "prompt": prompt})
        while True:
            try:
                return self._answers.get(timeout=0.05)
            except queue.Empty:
                continue

    def _input(self, prompt=""):
        return self.ask(str(prompt))
