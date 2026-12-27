# Implementation status

State at version 2.5.0. "Emulator" means that an automatic test exercises the real app; "computer" that the code is tested outside Android; "simulated devices" that real programs were run against a radio and a Flipper that exist only in the tests.

## Code section

| Feature | State | Verified |
|---|---|---|
| Projects: create, duplicate, rename, delete, ZIP import and export | done | computer; ZIP through the system picker not tested automatically |
| Editor: colouring, line numbers, indentation, bracket pairs, undo, search, replace, tabs, autosave, file history | done | emulator |
| Suggestions for `radiolab`, NumPy, SciPy, Matplotlib and names of the file | done | computer, emulator |
| Row of symbols above the keyboard, shortcuts for external keyboards | done | shortcuts on the emulator |
| CPython with NumPy, SciPy, pandas, Matplotlib, SymPy | done | emulator (x86_64) |
| Run a file, a selection, a cell, a console line; persistent variables | done | computer, emulator |
| Stop, forced stop, time limit, crash of the interpreter, restart | done | computer, emulator |
| Interactive plots, full screen, CSV and SVG export; Matplotlib as pictures | done | computer, emulator |
| Panels, tabs, polar and logarithmic axes, waterfalls, inspection of points | done | computer; touch gestures not tested automatically |
| Export of a plot as PNG | done | drawing on a computer; saving through the system picker not tested automatically |
| Learning notebooks, their list, reopening the user's copy | done | computer in both languages with every control at its ends; emulator. Optional parts with simulated devices; **not yet with real ones** |
| `experiment.record`: programs, parameters, seed, versions, origin of the data, checksums, ZIP | done | computer; used by a notebook on the emulator |
| Export of a project with versions and checksums | done | computer; ZIP through the system picker not tested automatically |
| Notebooks: cells, Markdown, formulas, tables, errors, running, restoring | done | computer, emulator |
| Controls: slider, range, menu, checkbox, button, number, text, file, registered device | done | computer; slider on the emulator |
| `.ipynb` files read and written, `.py` export | done | computer, written files validated with Jupyter's `nbformat` |
| Library guide in two languages, packages installed | done | emulator |
| `radiolab.signals`, `dsp`, `stats`, `plot`, `widgets`, `subghz`, `protocols`, `files` | done | computer |
| `radiolab.ble`: listening, recording, connecting, reading, writing, notifications, `async` | done | simulated devices; **not yet on a phone** |
| `radiolab.flipper`: information, battery, files, apps | done | simulated Flipper; **not yet with a real one** |
| `radiolab.devices`, `radiolab.archive` | done | computer, emulator |
| Questions before a program touches a device | done | computer, emulator |
| `radiolab.experiment`: parameters, start, progress, cancellation, results, recovery of a script on the Flipper | done | simulated Flipper; the scripts with the mJS interpreter compiled for a computer; **not yet with a real one** |
| `radiolab.propagation`: beacon at several powers, analysis, simulated data | done | computer, simulated Flipper and radio; **not yet with a real one** |
| JavaScript for the Flipper: check, suggestions, parameters, guide | done | computer; the verdicts on the grammar were compared with the mJS interpreter compiled for a computer |
| Upload to the Flipper, run, instructions to start by hand | done | simulated Flipper, computer and emulator; **not yet with a real one** |
| Live display and keys of the Flipper | done | simulated Flipper; **not yet with a real one**, vertical orientation included |
| Files of the Flipper: list, copy, folders, rename, delete | done | simulated Flipper; **not yet with a real one** |

## Size, start and memory

Measured on 2026-12-27 on the emulator of GitHub Actions (Android 16, x86_64, no graphics card), which is slower than a phone: the comparisons are worth more than the values. **Not yet measured on a phone.**

| | Before, debuggable build | 2.5.0 |
|---|---|---|
| APK for phones (arm64-v8a) | 99.8 MB | 95.2 MB |
| Cold start, median of 18 at three screen sizes | 4.0 s | 2.8 s |
| Memory of the app after the start (PSS) | 81 MB | 60 MB |
| Memory of the app after the twenty notebooks | not measured | 80 to 84 MB |
| Memory of the Python process, with NumPy, SciPy and the results of the twenty notebooks | not measured | 231 to 237 MB |

The times change with the load of the machine: a second run of 2.5.0 gave about 2.2 s.

Python starts only when a program is run, in a process of its own, so those who do not use it do not pay for its memory.

## Known limits

- Python on a real ARM phone is not covered by the automatic tests, which use an x86_64 emulator.
- Programs run while the app is open. If Android closes the app in the background, the program ends with it.
- Notebooks do not run Jupyter's own widgets (`ipywidgets`), HTML or JavaScript output: these are kept in the file and shown as text. Jupyter's own commands, such as `%timeit` or `!ls`, are skipped with a notice.
- The formulas cover the usual LaTeX mathematics, not packages or macros.
- Programs listen while the screen is on: Android delivers no advertisements when it is off, so the app keeps the screen on while a program listens.
- One program at a time, and one connection to each Flipper, shared by programs and screens.
- Suggestions for Python do not know the type of variables. Those for the Flipper follow the first value of a variable.
- A script on the Flipper cannot send its output to the phone, and the Flipper does not report how it ended. What it prints is visible on the live display; data have to go through a file.
- During an experiment the phone knows how a script is doing from a file that the script writes. A script that stops with an error says nothing, and is taken as failed after 20 seconds without news.
- The scripts have no clock: the time they write is the sum of their waits, a little less than the true one. The experiment on propagation uses the clock of the phone.
- If the Flipper refuses to start a beacon, its firmware may leave the script runner blocked. Closing it with the Back key, or restarting the Flipper, may be needed.
- The number of packets received is not a loss rate: the phone listens only part of the time, and nobody counts what the Flipper transmits.
- The powers of the beacon are the nominal ones of the chip. What leaves the antenna is not known.
- The check of the scripts knows version 1.0 of the JavaScript SDK. Alternative firmwares add or remove modules: a script without problems here may still stop on the Flipper.
- Packages written in C cannot be added on the phone; `pip` is not available. Modules in pure Python can be copied into a project.
- The interpreter is isolated from crashes, not from malicious code: see [ARCHITECTURE.md](ARCHITECTURE.md#python).
- Phones with 16 kB memory pages rely on Android's compatibility mode, not tried yet.

## Radio

| Feature | State | Verified |
|---|---|---|
| BLE scanning | done | on a phone |
| Device registry, comparison of modes | done | emulator with recorded sessions |
| GATT client, advertising, GATT server | done | not yet on a phone |
| Pairing with a Flipper and its remote control protocol | done | follows the sources of the official firmware and of RogueMaster; not yet with a real Flipper |
| Transmission below 1 GHz | impossible on a phone | |

- An emulator has no real BLE radio.
- The virtual peripheral needs a second device: the Flipper cannot act as a generic central.
- Not every phone supports advertising. The app checks and reports it.
