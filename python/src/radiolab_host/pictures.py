"""Matplotlib backend: plt.show() sends the open figures to the app as pictures."""

import io

from matplotlib.backend_bases import FigureManagerBase, _Backend
from matplotlib.backends.backend_agg import FigureCanvasAgg
from matplotlib._pylab_helpers import Gcf

from . import bridge


def _title(figure):
    titles = [figure._suptitle.get_text() if figure._suptitle else ""] + [a.get_title() for a in figure.axes]
    return next((t for t in titles if t), "")


def send(figure):
    buffer = io.BytesIO()
    figure.savefig(buffer, format="png", dpi=max(150, figure.dpi))
    width, height = figure.get_size_inches()
    bridge.emit({"type": "image", "mime": "image/png", "aspect": float(width / height), "title": _title(figure)}, buffer.getvalue())


class FigureManager(FigureManagerBase):
    def show(self):
        send(self.canvas.figure)


class FigureCanvas(FigureCanvasAgg):
    manager_class = FigureManager


@_Backend.export
class _BackendRadioLab(_Backend):
    FigureCanvas = FigureCanvas
    FigureManager = FigureManager

    @staticmethod
    def show(*args, **kwargs):
        for manager in Gcf.get_all_fig_managers():
            manager.show()
        # Shown figures are closed, as in a notebook: running again starts clean.
        Gcf.destroy_all()
