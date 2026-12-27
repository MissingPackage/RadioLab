# Roadmap

RadioLab is growing from an interactive course into a programmable lab: Python on the phone, JavaScript on the Flipper Zero, and experiments that use both. Every milestone leaves a working app with its tests, its documents and a published APK.

| Version | Content | Status |
|---|---|---|
| 1.0 | BLE, signals, Sub-GHz, statistics, course, archive | released |
| 1.1 | Device registry, advertising metadata, scanner statistics, comparison of operating modes | released |
| 2.0 | Code section: projects, editor, Python with the scientific libraries, console, `radiolab` library, interactive plots. App and course in Italian and English | released |
| 2.1 | Notebooks with cells, widgets, persistence and `.ipynb` export | released |
| 2.2 | Python access to BLE scanning and GATT, live acquisition, RPC client for the Flipper over BLE | released |
| 2.3 | JavaScript editor with the mJS documentation, deployment to the Flipper, file management, live display | released |
| 2.4 | Experiments that coordinate phone and Flipper, first one on BLE propagation | released |
| 2.5 | Advanced plots, twenty learning notebooks, reproducible experiments and exports, measures of start-up and memory | released |

What exists today, piece by piece, is in [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md).

## Out of scope

C and C++ compilers, ARM cross-compilation, development of `.fap` apps, LLVM, WebAssembly, MicroPython on the Flipper, installing firmware. The app stays usable with a phone and a Flipper alone, without a computer.

## Next

The milestones above are complete. What is missing most is use on real hardware: the parts that talk to a Flipper have only met a simulated one. Corrections that come from there have precedence over new functions.

## Smaller ideas

- Decrypting encrypted BTHome packets with a key supplied by the user.
- Comparing several `.sub` recordings.
- Guided RSSI calibration with measured distances.
