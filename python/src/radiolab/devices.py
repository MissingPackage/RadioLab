"""The devices you have registered in the app as your own."""

from collections import namedtuple

from radiolab_host import bridge

__all__ = ["OwnDevice", "own", "flippers"]

#: `addresses` lists every address the device has been seen using.
OwnDevice = namedtuple("OwnDevice", "name flipper addresses")


def own():
    """All your devices, in the order of registration."""
    return [OwnDevice(**d) for d in bridge.call("devices.list")[0]]


def flippers():
    """Only the Flippers among them."""
    return [d for d in own() if d.flipper]
