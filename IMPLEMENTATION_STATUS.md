# Implementation status

State at version 2.1.0. "Emulator" means that an automatic test exercises the real app; "computer" that the code is tested outside Android.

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
| Notebooks: cells, Markdown, formulas, tables, errors, running, restoring | done | computer, emulator |
| Controls: slider, range, menu, checkbox, button, number, text, file | done | computer; slider on the emulator |
| `.ipynb` files read and written, `.py` export | done | computer, written files validated with Jupyter's `nbformat` |
| Library guide in two languages, packages installed | done | emulator |
| `radiolab.signals`, `dsp`, `stats`, `plot`, `widgets`, `subghz`, `protocols`, `files` | done | computer |
| `radiolab.ble`, `flipper`, `archive`, `experiment`, `devices` | not started | 2.2 to 2.4 |
| JavaScript for the Flipper | not started | 2.3; files can be edited, with colouring, but not sent |
| Control that chooses a BLE device | not started | 2.2, with the BLE functions |

## Known limits

- Python on a real ARM phone is not covered by the automatic tests, which use an x86_64 emulator.
- Programs run while the app is open. If Android closes the app in the background, the program ends with it.
- Notebooks do not run Jupyter's own widgets (`ipywidgets`), HTML or JavaScript output: these are kept in the file and shown as text. Jupyter's own commands, such as `%timeit` or `!ls`, are skipped with a notice.
- The formulas cover the usual LaTeX mathematics, not packages or macros.
- Suggestions do not know the type of variables.
- Packages written in C cannot be added on the phone; `pip` is not available. Modules in pure Python can be copied into a project.
- The interpreter is isolated from crashes, not from malicious code: see [ARCHITECTURE.md](ARCHITECTURE.md#python).
- Phones with 16 kB memory pages rely on Android's compatibility mode, not tried yet.

## Radio

| Feature | State | Verified |
|---|---|---|
| BLE scanning | done | on a phone |
| Device registry, comparison of modes | done | emulator with recorded sessions |
| GATT client, advertising, GATT server | done | not yet on a phone |
| Transmission below 1 GHz | impossible on a phone | |

- An emulator has no real BLE radio.
- The virtual peripheral needs a second device: the Flipper cannot act as a generic central.
- Not every phone supports advertising. The app checks and reports it.
