"""RadioLab: radio signals, statistics and interactive plots from Python.

    from radiolab import signals, dsp, plot

Modules
    signals    generate and modulate signals, add noise
    dsp        spectra, filters, correlation, demodulation, bit error rate
    stats      intervals, regression, path loss, bootstrap, ROC curves
    plot       interactive plots drawn by the app
    subghz     Flipper .sub recordings and teaching protocols
    protocols  BLE advertisements and BTHome data
    ble        Bluetooth devices: listening, connecting, reading and writing
    flipper    your Flipper Zero: information, battery, files and apps
    experiment a Python program and a script on the Flipper, together
    propagation  received power of a beacon at several transmitted powers
    devices    the devices you registered as yours
    archive    measurements saved in the app
    files      results of the current project
    widgets    sliders, menus and buttons inside a notebook

Units are written in the names of the arguments or in the documentation: hertz,
seconds, decibels, degrees when a name ends in `_deg`. Signals made by `signals` and
`subghz` are computed by the phone and never transmitted. Only `ble` and `flipper`
use a radio, the Bluetooth of the phone.
"""

from . import archive, ble, devices, dsp, experiment, files, flipper, plot, propagation, protocols, signals, stats, subghz, widgets

__all__ = ["archive", "ble", "devices", "dsp", "experiment", "files", "flipper", "plot", "propagation", "protocols", "signals", "stats", "subghz", "widgets"]
__version__ = "2.4.0"
