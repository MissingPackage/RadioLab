# Changelog

## 2.5.0

### Added
- **Twenty learning notebooks**, in English and Italian, reached from **Code** and from **Course**. Each starts from something observed with the phone or the Flipper and gets to the theory: explanation, maths, code to change, sliders, what to expect, limits. The app makes a copy of your own, which you can edit; delete it and the original comes back. All of them run without other devices, on data labelled as simulated. Sixteen also say what to do with a real one; where that takes code, a cell is ready and stays off until you turn it on.
- **Plots**: several panels in one figure, panels in tabs, logarithmic horizontal axis, polar plots, stems, bands, waterfalls that scroll while data arrive, cumulative and density functions with the data over them, `plot.domains` for time, frequency and both. In the app: the values of the nearest point under the finger, axes switched between linear and logarithmic, export as PNG besides CSV and SVG.
- **Experiments that can be repeated**: `experiment.record` keeps in one folder the programs, the parameters, the seed, the versions of everything, the devices, the data and the figures. Each value says where it comes from: measured, simulated, computed, declared or entered. Nothing recorded is overwritten, and `altered()` finds the files changed later.
- Projects are also exported as a ZIP with the versions of the libraries and the checksum of every file.

### Changed
- The published app is a release build instead of a debuggable one: it starts sooner and draws more smoothly. It installs over the previous versions as usual.
- Long names under the bars of a plot are cut instead of covering one another.

### Fixed
- Empty space under some results of a notebook, and rows of a table out of line when a cell wrapped.
- The summary of a path loss model failed when power hardly fell with distance.

The notebooks were run on a computer and on emulators in both languages, their optional parts with a simulated radio and a simulated Flipper, and their two scripts with the mJS interpreter compiled for a computer.

## 2.4.0

### Added
- **Experiments made of two programs**, one in Python on the phone and a script on the Flipper. `device.script("file.js")` sets the parameters, uploads, starts, follows, cancels and collects the results of a script, and `save` keeps everything about a run: script, parameters, raw results, firmware, versions.
  - Every run has its own identifier and its own folders, so nothing is overwritten. `clean` deletes only that run.
  - If Bluetooth drops, the script goes on and the phone finds it again. `experiment.recover` collects the results of a run even after the app was closed.
  - If the firmware does not let the phone start scripts, the experiment waits for you to start it by hand.
- `radiolab.js`, a small library for the scripts that take part in an experiment, uploaded by the app when needed.
- **Propagation of a beacon**, the first complete experiment: the Flipper transmits a Bluetooth beacon at several powers, the phone measures how much of it arrives. Received power over time, histograms, densities, box plots, a straight line with its uncertainty, residuals and autocorrelation. It can be tried first on simulated data, which are labelled as such. Trials at several distances give the path loss exponent.
- Two examples: *Python guides the Flipper* and *From the Flipper to the phone*.
- `plot.boxes`, and `screen()` for a Flipper: its display as an array.

### Fixed
- The guide and the beacon script said that the address of a beacon started by a script could be random. The firmware always declares it public.

The scripts were run with the mJS interpreter compiled for a computer, and the experiments against a simulated Flipper and a simulated radio. None of this has been tried on a real Flipper yet.

## 2.3.0

### Added
- **Scripts for the Flipper**: `.js` files are written on the phone and run on the Flipper, with its own JavaScript interpreter (mJS).
  - Three separate actions: save on the phone, upload to the Flipper, run on the Flipper. Each says what is known about its result. An upload is compared with the original by checksum and never starts anything.
  - Files that a script loads with `load(__dirname + "/other.js")` are uploaded with it. A file changed on the Flipper since the last upload is replaced only after a question.
  - If the firmware does not let the phone start a script, the app says so and explains how to do it by hand.
- A check of the scripts while they are being written: syntax that mJS does not have, names, types, modules loaded twice or in the wrong order, arguments out of range. Suggestions that follow the type of a variable, and the parameters of the function under the cursor.
- A guide to the JavaScript modules of the Flipper, in English and Italian, and six starting points for a script.
- **BLE → Flipper**: the display of the connected Flipper, live, with its keys, and its files: browse, copy in both directions, new folder, rename, delete.

### Changed
- When a device is found only as a beacon, connecting says so instead of failing.
- Messages of the Flipper connection follow the language of the app.

The Flipper does not tell the phone whether a script succeeded: the app shows its display and the files it writes, and claims nothing more. All of this is tested with a simulated Flipper and has not been tried on a real one yet.

## 2.2.0

### Added
- `radiolab.ble`: programs listen to advertisements as they arrive, record the RSSI of a device, connect, list services, read, write and receive notifications. Everything also works with `async` and `await`.
- `radiolab.flipper`: the Flipper Zero over Bluetooth, with no computer and no cable. Information about hardware and firmware, version of the protocol, battery, space, folders, reading and writing files with a comparison of the checksums, starting apps.
- `radiolab.devices` and `radiolab.archive`: the registered devices and the saved measurements, as arrays. Programs can add measurements of their own, marked as measured or computed.
- `plot.live`: a plot that follows the data while they arrive.
- `widgets.Device`: a menu of the registered devices.
- Questions on the screen before a program connects to a device that is not registered, writes to a device, or creates files and starts apps on a Flipper. Replacing and deleting files is asked every time.
- `await` directly in cells and in the console.
- Two examples: *Live RSSI* and *My Flipper*.

### Changed
- Text printed by a program appears at once, even while the program waits.
- The screens and the programs use the same connection code, with retries on the errors that Android gives at random.

The communication with the Flipper follows the sources of the firmware and is tested with a simulated Flipper. It has not been tried on a real one yet.

## 2.1.0

### Added
- **Notebooks**: cells of text, formulas and code in one page, each with its results below it.
  - Run one cell, all of them or from one on; add, move, duplicate, divide, merge, collapse, delete and restore cells; number and duration of each execution; variables that stay from one cell to the next and can be forgotten.
  - Markdown with headings, lists, tables, code and LaTeX formulas, drawn on the phone without a browser.
  - Results in place: text, tables, formulas from SymPy, interactive plots, Matplotlib figures, errors with a link to the line.
  - Files are standard `.ipynb`: they open in Jupyter with their results, and notebooks from Jupyter open here. Export as a `.py` program with `# %%` cells.
- `radiolab.widgets`: sliders, ranges, menus, checkboxes, buttons, numbers, texts and files of the project that run a function again while they move. Only the latest position is computed.
- Plots exported as SVG drawings.
- Example with an interactive notebook, copies of single files.

### Fixed
- A stop that arrived in the instant a program started could leave it waiting for ever.

## 2.0.0

### Added
- **Code** section to write and run Python on the phone, offline.
  - Projects with several files, seven examples, ZIP import and export, earlier versions of each file.
  - Editor with syntax colouring, line numbers, automatic indentation, bracket pairs, suggestions, undo, search and replace, tabs, automatic saving, adjustable font, a row of symbols above the keyboard and shortcuts for external keyboards.
  - CPython 3.10 with NumPy, SciPy, pandas, Matplotlib and SymPy, in a process of its own.
  - Running a file, a selection, a `# %%` cell or a line in the console, on variables that stay between runs. Stop, optional time limit, restart, `input()`.
  - Errors with links to the line of the program.
  - Interactive plots with zoom, cursors, full screen and CSV export. Matplotlib figures appear as pictures.
  - List of the variables and of the installed packages.
- `radiolab` Python library: signals, modulation, filters, spectra, statistics for measurements, plots, Sub-GHz recordings, BLE and BTHome parsing. Searchable guide inside the app.
- The whole app and the course in English, next to Italian. The language follows the phone and can be changed in the information page.

### Changed
- The APK is larger, about 100 MB, because it contains Python and the scientific libraries. Downloads are for 64-bit ARM phones.

## 1.1.0

- Names resolved from the packet, Android's memory or the user's alias, with their source.
- Registry of own devices with several addresses, filters for own Flippers and beacons.
- Advertising metadata, statistics per device, sorting and search.
- Labelled RSSI sessions and comparison of two operating modes with confidence intervals.

## 1.0.0

- BLE scanner, GATT client, virtual peripheral, packet explanation and diff.
- Signal lab, Sub-GHz lab, statistics, archive, course of 18 lessons.
