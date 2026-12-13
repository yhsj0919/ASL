"""Present two known colors through the normal GTK/X11 window path."""

import ctypes as c
import os
from pathlib import Path
import sys
import time

import gi

gi.require_version("Gtk", "3.0")
from gi.repository import Gdk, GLib, Gtk


def main(directory):
    Gdk.set_allowed_backends("x11")
    gl = c.CDLL("libGLESv2.so.2")
    gl.glGetString.argtypes = [c.c_uint]
    gl.glGetString.restype = c.c_char_p
    gl.glClearColor.argtypes = [c.c_float] * 4
    gl.glClear.argtypes = [c.c_uint]

    window = Gtk.Window(title="ASL graphics probe")
    window.set_default_size(800, 480)
    area = Gtk.GLArea()
    area.set_use_es(True)
    area.set_required_version(3, 0)
    window.add(area)
    colors = [(255, 0, 255), (0, 255, 255)]
    request, reply = directory / "gpu-probe-request", directory / "gpu-probe-reply"
    phase, token, started, result = 0, None, 0.0, 1

    def render(*_args):
        nonlocal token, started
        if token is None:
            renderer = gl.glGetString(0x1F01)
            if not renderer or b"zink" not in renderer.lower() or b"llvmpipe" in renderer.lower():
                print(f"ASL graphics probe: not hardware Zink ({renderer!r})", flush=True)
                Gtk.main_quit()
                return False
            token = f"{os.getpid()}:{bytes(colors[phase]).hex()}"
            request.write_text(token)
            started = time.monotonic()
        gl.glClearColor(*(channel / 255 for channel in colors[phase]), 1)
        gl.glClear(0x4000)
        return True

    def tick():
        nonlocal phase, token, result
        error = area.get_error()
        if error:
            print(f"ASL graphics probe: {error.message}", flush=True)
            Gtk.main_quit()
            return False
        if token and reply.exists() and reply.read_text() == token:
            phase += 1
            if phase == len(colors):
                result = 0
                Gtk.main_quit()
                return False
            token = None
        elif token and time.monotonic() - started > 1.5:
            Gtk.main_quit()
            return False
        area.queue_render()
        return True

    area.connect("render", render)
    window.connect("destroy", Gtk.main_quit)
    window.show_all()
    GLib.timeout_add(50, tick)
    Gtk.main()
    return result


sys.exit(main(Path(sys.argv[1])))
