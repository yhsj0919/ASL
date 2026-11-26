"""Run as the Guest user after opening an application: python3 guest-window-smoke.py."""
import os
import sys
import time
from pathlib import Path

os.environ.update(DISPLAY=':1', XAUTHORITY=str(Path.home() / '.local/state/alr-windows/Xauthority'))
sys.path.insert(0, '/usr/local/lib/alr')
from Xlib import X, display
from alr_x11 import WindowSurface

client = display.Display()
root = client.screen().root
window = root.create_window(10, 10, 64, 64, 0, client.screen().root_depth,
                            override_redirect=True, background_pixel=0)
window.map()
window.configure(stack_mode=X.Above)
client.sync()
surface = WindowSurface(window.id)
try:
    size, _, first = surface.frame(full=True)
    assert size == (64, 64) and len(first) == 64 * 64 * 4
    gc = window.create_gc(foreground=0xffffff)
    window.fill_rectangle(gc, 0, 0, 32, 32)
    client.sync()
    for _ in range(20):
        _, _, changed = surface.frame()
        if changed is not None and changed != first:
            break
        time.sleep(.01)
    else:
        raise AssertionError('XDamage did not deliver the redraw')
    print('ALR_WINDOW_SMOKE_OK: Composite pixels and Damage redraw')
finally:
    surface.close()
    window.destroy()
    client.sync()
    client.close()
