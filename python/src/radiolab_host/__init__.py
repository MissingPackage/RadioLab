"""Runs the user's Python code for the RadioLab app.

The host lives in its own process and talks to the app through a stream of
frames (see `protocol`). Nothing here depends on Android, so the same code is
tested on a desktop Python.
"""
