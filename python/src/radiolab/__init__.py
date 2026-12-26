"""RadioLab: radio signals, statistics and interactive plots from Python.

    from radiolab import signals, dsp, plot

Modules
    signals    generate and modulate signals, add noise
    dsp        spectra, filters, correlation, demodulation, bit error rate
    stats      intervals, regression, path loss, bootstrap, ROC curves
    plot       interactive plots drawn by the app
    subghz     Flipper .sub recordings and teaching protocols
    protocols  BLE advertisements and BTHome data
    files      results of the current project
    widgets    sliders, menus and buttons inside a notebook

Units are written in the names of the arguments or in the documentation: hertz,
seconds, decibels, degrees when a name ends in `_deg`. Everything these modules
produce is computed by the phone: no signal is transmitted.
"""

from . import dsp, files, plot, protocols, signals, stats, subghz, widgets

__all__ = ["dsp", "files", "plot", "protocols", "signals", "stats", "subghz", "widgets"]
__version__ = "2.1.0"
