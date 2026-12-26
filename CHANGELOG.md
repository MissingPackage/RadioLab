# Changelog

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
