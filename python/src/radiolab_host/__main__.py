"""Entry point for tests on a computer: frames on standard input and output."""

import os
import sys

from .host import Host
from .protocol import Channel


def main():
    reader = os.fdopen(os.dup(0), "rb")
    writer = os.fdopen(os.dup(1), "wb")
    # Anything C code writes to the real standard output must not corrupt the frames.
    os.dup2(2, 1)
    Host(Channel(reader, writer), sys.argv[1] if len(sys.argv) > 1 else os.getcwd()).serve()
    os._exit(0)


if __name__ == "__main__":
    main()
