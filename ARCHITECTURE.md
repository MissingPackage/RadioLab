# Architecture

## Modules

- `core`: pure Kotlin, no Android. Signal processing, statistics, BLE parsers, `.sub` analysis, export, and the parts of the Code section that need no screen: workspace, syntax colouring, completion, Python session and its protocol.
- `app`: Compose interface in `ui`, which does not import Android classes and talks to interfaces (`ui/Services.kt`). The implementations are in `radio` (Bluetooth), `data` (Room, files) and `code` (Python service, editor view).
- `python/src/radiolab`: the library offered to user programs.
- `python/src/radiolab_host`: the program that executes them.

Everything that can be verified with numbers lives in `core` or in `python` and is tested on a computer. The interface is tested on an emulator at three screen sizes.

## Python

```
app process                                   :python process
┌──────────────────────────────┐              ┌──────────────────────────┐
│ CodeScreen ─ PythonLab       │              │ PythonService            │
│                │             │   socket     │   Chaquopy, CPython 3.10 │
│          PythonSession ◄─────┼── frames ────┼─► radiolab_host          │
│                │             │              │      user program        │
│          AppFunctions        │              │      import radiolab     │
└──────────────────────────────┘              └──────────────────────────┘
```

- **Separate process.** A crash in a native library, an endless loop or a full memory ends the interpreter and not the app. `PythonService` gets one end of a socket pair when it is bound and ends its own process when the socket closes.
- **Not a sandbox.** Both processes belong to the same app: programs have the same permissions and can read and change the same private files. Run only code you trust. Imported projects are never executed by themselves. The app has no Internet permission, so programs have no network access either.
- **Protocol.** Each frame is two lengths, a JSON header and a binary block (`Frames.kt`, `protocol.py`). Arrays of a plot travel as doubles in the block. Long series are reduced to the extremes of each interval before being sent.
- **Stop.** The host raises `KeyboardInterrupt` in the program. If it has not ended after 2.5 seconds the process is killed; the next run starts a new one and the variables are lost, which the console says.
- **One implementation for each parser.** BLE, BTHome, `.sub` and synthetic protocols exist only in Kotlin. From Python they are reached with calls over the same socket (`AppFunctions.kt`), so a packet reads the same in the scanner and in a program. NumPy does the arrays and the signal processing on the Python side.
- **Devices.** `DeviceFunctions.kt` carries out what programs ask of the radio, of a Flipper and of the archive. It knows only interfaces: `LabRadio`, `UserGate` and `LabArchive`. The app implements them with Android, the tests with simulated devices. What a program has opened is closed when it ends or is stopped.
- **Testable without Android.** `PythonConnector` hides how the process starts. In the tests it is an ordinary Python on the computer, with the same host and the same protocol.

### Permission to act

| Action | Question to the user |
|---|---|
| Listening | none: nothing is sent |
| Connecting to a registered device | none |
| Connecting to another device | once for each program |
| Writing to a characteristic, creating files, starting an app | once for each program and device, for each app |
| Replacing, renaming or deleting a file that the program did not create | every time |

A question that waits does not count towards the time limit, and stopping the program withdraws it. The questions protect from mistakes. They are no barrier against a hostile program, which runs with the permissions of the app.

### Flipper Zero

`core/flipper` holds the remote control protocol: messages written by hand from the published `.proto` files (`Proto.kt`, `Rpc.kt`), the serial service with its flow control (`FlipperPort.kt`) and the operations (`FlipperClient.kt`). `FlipperScripts.kt` sends and starts scripts. `FlipperHub` keeps one connection for each Flipper and shares it.

- The phone may send only as many bytes as the Flipper has declared free. The Flipper declares its buffer again only when it is empty, so the client spends exactly the credit received.
- A message is always sent whole, even if the program that asked for it is stopped, or the next one could not be read.
- The answers arrive on the same stream as the pictures of the display, which have no request of their own: the client gives those to a listener and keeps waiting for the answer.
- A file is written under a temporary name, compared by MD5 and only then renamed: an interrupted transfer never leaves half a file in place of a good one.

`FlipperDesk` (`app/ui/flipper`) is what the screens use: one task at a time on its own thread, with progress and cancellation, over the same `FlipperHub` as the programs. It does not import Android classes and is tested with the simulated Flipper of `core/src/simulated`, which the emulator tests share.

### Scripts for the Flipper

`core/mjs` reads mJS, the JavaScript interpreter of the Flipper. The app does not contain mJS itself: it has its own tokeniser, parser (`MjsParser.kt`) and checks (`MjsCheck.kt`), written to reach the same verdicts. `flipper_api.txt` describes modules, functions and parameters in two languages and feeds the check, the suggestions and the guide. `python/tools/check_flipper_api.py` compares its names with the type definitions of a firmware.

A script is started by asking the Flipper to open its *JS Runner* on the file. The runner does not speak the remote control protocol. The phone knows that it opened, and by asking periodically that it is still open. It does not know whether the script succeeded, and the interface says no more than that.

### Experiments of two programs

`radiolab.experiment` (Python) guides a script on the Flipper. Between the two there are only files, because a script can neither print to the phone nor receive messages:

| File | Written by | Content |
|---|---|---|
| `config.js` | phone | identifier of the run, folder, parameters. It is JavaScript, since mJS cannot read JSON |
| `status.json` | script | state, rows written, seconds, message; rewritten about every two seconds |
| `results.csv` | script | one row at a time, only appended |
| `stop` | phone | its presence asks the script to end |

The script goes to `/ext/apps/Scripts/RadioLab/runs/<id>`, its results to `/ext/apps_data/radiolab/<id>`. `radiolab.js` (`core/mjs/library`) hides these files from the script. It tries again when a file is in use, which happens when the phone is reading it.

The state shown to the user comes from `status.json`: the phone never deduces success from the fact that the script runner is still open. No news for `silence` seconds means failure, and the display of the Flipper is kept as evidence. A lost connection is not a failure: the phone connects again and goes on reading.

In `radiolab.propagation` the beacon carries the tag of the run and the number of the step, so the phone knows from the packet itself at which power it was sent, with no need for the two clocks to agree. The phone first tries to listen while connected. If no packet arrives, it disconnects during the measurement and collects the results afterwards.

`SimulatedScript.kt` plays the part of the two scripts in the tests: it reads the same files and writes the same ones.

### Notebooks

A cell is one more way of running code (`RunMode.CELL`): the host keeps a namespace for each notebook. `Outputs.kt` turns the events of a run into the results of the cell, `Notebook.kt` reads and writes them as `.ipynb`. Results that Jupyter does not know, such as interactive plots, are stored twice: in the app's own type, and as SVG, HTML or text for other programs. Whatever the app does not know in a file is kept as it was.

`widgets.interact` registers a function and its controls with the host. A movement on the screen becomes a request to call that function with the new values. `PythonSession` sends only the latest position: if a computation has already become useless it gets 300 ms to finish and is then stopped, without ever ending the process.

Markdown and LaTeX are read by small parsers in `core` (`Markdown.kt`, `Tex.kt`) and drawn with Compose, so there is no web view. Only the cell being edited contains an editor view; the others are plain text.

### Learning notebooks

`LearningNotebook.kt` lists them; their sources are the `.py` files in `core/src/main/resources/app/radiolab/core/learning`. A cell starts with `# %%`; text cells are written once for each language (`# %% [it]`, `# %% [en]`), and inside the code the parts that change are written `«italian|English»`. The app turns a source into an `.ipynb` in the language in use when the copy is made. From then on it is an ordinary project.

`LearningNotebookTest` runs every cell of every notebook in both languages, moves every control to its ends, and turns on the optional parts with simulated devices.

### Recorded experiments

`experiment.record` (`_record.py`) makes `results/<time>-<name>`:

| Path | Content |
|---|---|
| `experiment.json` | parameters, seed, single values with unit and origin, devices, notes, versions, and for each file its origin and SHA-256 |
| `source/` | the programs of the project as they were at the start |
| `data/`, `figures/`, `inputs/` | columns as CSV, plots, files brought from outside |

`experiment.json` is written again after each addition, so an interrupted experiment is still readable. An analysis made later goes to an experiment of its own that names the first, so raw data are never rewritten. The app version, the Android version and the phone model come from the app; they stay in these files and go nowhere else.

### Why Python 3.10

SciPy, pandas and Matplotlib must be compiled for Android. Python 3.10 is the newest version for which all of them are published for Chaquopy, as NumPy 1.23.3, SciPy 1.8.1, pandas 1.5.0 and Matplotlib 3.6.0. Its upstream security support ended in October 2026. The app runs local programs, without network and without parsing remote input, so the scientific stack was preferred to a newer interpreter; this is to be reviewed when newer builds appear.

### Memory pages

The numerical libraries are aligned to pages of 4 kB. On phones with 16 kB pages the app asks Android for its compatibility mode (`android:pageSizeCompat`). This has not been tried on such a phone.

## Editor

[sora-editor](https://github.com/Rosemoe/sora-editor) draws and edits the text. The app adds its colours, its tokenisers (`Syntax.kt`) and its suggestions (`Completion.kt`), which know the functions of `radiolab` and of the scientific libraries. Suggestions come from a description of the libraries generated by `python/tools/describe_api.py`, not from running the program: the type of a variable is not known.

The text and the undo history belong to `Document`, not to the view. Changing file, layout or activity does not lose them.

## Files

Projects are folders in the private storage of the app, `code/projects/<name>`, with `main.py`, `config.json`, `README.md` and `results/`. Earlier versions of each file are in `code/history`. Files are written to a temporary file and then renamed, so an interrupted write does not damage them. ZIP import refuses paths that leave the project.

## Layout

Two panes from 660 dp of usable width, navigation rail from 600 dp. In the Code section narrow screens show one view at a time and wide ones the editor next to a second view, with a movable divider. Which view is open is state and not layout, so unfolding a phone moves the panes and leaves the running program alone.

## Languages

Every text of the interface is written as a pair, `tr("Italian", "English")`, at the point where it is used. There is no way to add one language and forget the other. The Python library is documented in English in its source, with the Italian text in `python/tools/api_it.json`; a test fails when a translation is missing.

## Principles

- **No fake data in place of real data.** If the radio is not available the app says so. Simulated signals are labelled and never presented as transmitted.
- **Origin of values.** Measured, declared, computed and simulated values are told apart.
- **Explicit actions.** Running programs, writing outside the app and deleting are always started by the user.

## Release build

The APK holds one architecture, chosen with `-Pabi`: `arm64-v8a` for phones, `x86_64` for the emulator. Each architecture carries its own copy of Python and of the libraries, about 70 MB compressed.
