"""The best form in which the app can show a value: a table, a formula, a figure or its text."""

import sys

from . import inspection

_ROWS = 200
_COLUMNS = 40


def _text(value):
    text = str(value)
    return text if len(text) <= 200 else text[:200] + "…"


def _cell(value):
    """Numbers stay numbers, so that the app can align them and export them."""
    kind = getattr(getattr(value, "dtype", None), "kind", "")
    if kind == "f" or isinstance(value, float):
        value = float(value)
        return value if value - value == 0 else _text(value)
    if kind in "iu" and kind or isinstance(value, int) and not isinstance(value, bool):
        value = int(value)
        return value if abs(value) < 2 ** 53 else str(value)
    return _text(value)


def _table(value):
    import pandas as pd
    frame = value.to_frame(value.name if value.name is not None else "value") if isinstance(value, pd.Series) else value
    part = frame.iloc[:_ROWS, :_COLUMNS]
    # By columns: a row with whole and decimal numbers would turn them all into decimals.
    columns = [[_cell(v) for v in part.iloc[:, c]] for c in range(part.shape[1])]
    return {
        "type": "value", "text": inspection.full_repr(value),
        "table": {
            "columns": [_text(c) for c in part.columns],
            "index": [_text(i) for i in part.index],
            "rows": [[c[r] for c in columns] for r in range(len(part))],
            "total": [int(n) for n in frame.shape],
        },
    }


def open_figures():
    """Matplotlib figures left open: a cell shows them at its end, as in Jupyter."""
    if "matplotlib.pyplot" in sys.modules:
        sys.modules["matplotlib.pyplot"].show()


def describe(value):
    """The message for the app, or None if the value shows itself."""
    pandas = sys.modules.get("pandas")
    if pandas is not None and isinstance(value, (pandas.DataFrame, pandas.Series)):
        return _table(value)
    module = type(value).__module__
    if module == "radiolab.plot" and type(value).__name__ in ("Figure", "Panels"):
        if not value._shown:
            value.show()
        return None
    if module.startswith("matplotlib.") and hasattr(value, "savefig"):
        from . import pictures
        pictures.send(value)
        return None
    message = {"type": "value", "text": inspection.full_repr(value)}
    if module.startswith("sympy."):
        import sympy
        message["latex"] = sympy.latex(value)
    return message
