"""Entry point inside the app: frames on a socket handed over by the interface process."""

import os
import socket

from .host import Host
from .protocol import Channel


def serve(descriptor, home):
    os.makedirs(home, exist_ok=True)
    os.environ["HOME"] = home
    link = socket.socket(fileno=descriptor)
    Host(Channel(link.makefile("rb"), link.makefile("wb")), home).serve()
