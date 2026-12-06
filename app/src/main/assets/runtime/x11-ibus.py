import os
import socket
import signal
import subprocess
import sys
import time

import gi
gi.require_version("IBus", "1.0")
from gi.repository import Gio, GLib, IBus

address = "unix:abstract=" + os.environ["ASL_IBUS_SOCKET"] + "-bus"
os.environ["IBUS_ADDRESS"] = address
os.environ.pop("IBUS_USE_PORTAL", None)
IBus.init()
daemon = subprocess.Popen(["ibus-daemon", "--xim", "--panel=disable", "--config=disable",
                           "--address=" + address, "--cache=none"])
bridge = None
try:
    for _ in range(60):
        try:
            connection = Gio.DBusConnection.new_for_address_sync(
                address, Gio.DBusConnectionFlags.AUTHENTICATION_CLIENT, None, None)
            connection.close_sync(None)
            break
        except GLib.Error as error:
            last_error = error
        if daemon.poll() is not None:
            raise RuntimeError("IBus daemon exited")
        time.sleep(.05)
    else:
        raise RuntimeError(f"IBus bus unavailable: {last_error}")
    bus = IBus.Bus.new()
    if not bus.is_connected():
        raise RuntimeError("IBus client rejected the configured bus")

    bridge = socket.socket(socket.AF_UNIX)
    bridge.connect("\0" + os.environ["ASL_IBUS_SOCKET"])
    pending = b""
    focused = None
    component_name = "org.freedesktop.IBus.ASL"
    engine_name = "asl-android"
    loop = GLib.MainLoop()

    def stop():
        loop.quit()
        return GLib.SOURCE_REMOVE

    GLib.unix_signal_add(GLib.PRIORITY_DEFAULT, signal.SIGTERM, stop)
    with open(sys.argv[2], "w", encoding="ascii") as pid:
        pid.write(str(os.getpid()))

    def focus(engine):
        global focused
        if focused is engine:
            return
        focused = engine
        bridge.sendall(b"focus\n" if engine else b"blur\n")

    class Engine(IBus.Engine):
        def do_focus_in(self):
            focus(self)

        def do_focus_out(self):
            if focused is self:
                focus(None)

        def do_set_cursor_location(self, x, y, width, height):
            if focused is self and height > 0:
                bridge.sendall(f"cursor {x} {y} {width} {height}\n".encode("ascii"))

        def do_process_key_event(self, keyval, keycode, state):
            return False

    factory = IBus.Factory.new(bus.get_connection())
    factory.add_engine(engine_name, Engine.__gtype__)
    component = IBus.Component.new(component_name, "ASL Android text input", "1", "MIT",
                                    "ASL", "", "", "")
    component.add_engine(IBus.EngineDesc.new(engine_name, "Android keyboard", "ASL text input",
                                             "zh", "MIT", "ASL", "", "default"))
    if not bus.register_component(component):
        raise RuntimeError("ASL IBus engine could not be registered")

    # The private session bus keeps accessibility hit tests scoped to this window.
    try:
        gi.require_version("Atspi", "2.0")
        from gi.repository import Atspi
        accessibility_bus = Gio.bus_get_sync(Gio.BusType.SESSION, None).call_sync(
            "org.a11y.Bus", "/org/a11y/bus", "org.a11y.Bus", "GetAddress",
            None, GLib.VariantType.new("(s)"), Gio.DBusCallFlags.NONE, 2000, None
        ).unpack()[0]
        os.environ["AT_SPI_BUS_ADDRESS"] = accessibility_bus
        # Clients may enable their accessibility tree lazily when a focus listener exists.
        Atspi.init()
        focus_listener = Atspi.EventListener.new(lambda event, data: None, None)
        focus_listener.register("object:state-changed:focused")
        Atspi.set_timeout(250, 1000)
    except (ImportError, ValueError, GLib.Error) as error:
        print("Accessibility hit testing unavailable:", error, file=sys.stderr, flush=True)
        accessibility_bus = ""

    def editable_at(fx, fy):
        desktop = Atspi.get_desktop(0)
        visible = []
        active = None
        for i in range(desktop.get_child_count()):
            app = desktop.get_child_at_index(i)
            for j in range(app.get_child_count()):
                window = app.get_child_at_index(j)
                states = window.get_state_set()
                if states.contains(Atspi.StateType.ACTIVE):
                    active = window
                if states.contains(Atspi.StateType.SHOWING):
                    visible.append(window)

        # Wayland clients can expose their editor before marking the frame active.
        window = active if active else visible[0] if len(visible) == 1 else None
        if window is None:
            return "unknown"
        coords = Atspi.CoordType.WINDOW
        extent = window.get_extents(coords)
        if extent.width <= 0 or extent.height <= 0:
            return "unknown"
        x, y = int(fx * extent.width), int(fy * extent.height)
        def hit(node, depth, x, y):
            if node.get_role() == Atspi.Role.DOCUMENT_WEB:
                bounds = node.get_extents(coords)
                # Embedded web documents can expose device pixels under a
                # native frame whose bounds are in toolkit logical pixels.
                if bounds.width > extent.width and bounds.height > extent.height:
                    sx = bounds.width / extent.width
                    sy = bounds.height / extent.height
                    if abs(sx - sy) < 0.05:
                        x = int(x * sx)
                        y = int(y * sy)
            states = node.get_state_set()
            if states.contains(Atspi.StateType.EDITABLE) and node.get_role() != Atspi.Role.DOCUMENT_WEB:
                return node.contains(x, y, coords)
            if depth >= 32:
                return False
            # Walk direct children so coordinate changes at web document
            # boundaries are applied before testing a descendant.
            # GTK notebook page accessibles can have empty tab bounds while
            # their visible content occupies the rest of the window.
            for index in range(node.get_child_count()):
                child = node.get_child_at_index(index)
                if not child:
                    continue
                page = child.get_role() == Atspi.Role.PAGE_TAB
                if page and not child.get_state_set().contains(Atspi.StateType.SELECTED):
                    continue
                if page or child.contains(x, y, coords):
                    if hit(child, depth + 1, x, y):
                        return True
            return False

        return "yes" if hit(window, 0, x, y) else "no"

    def receive(fd, condition):
        global pending
        chunk = bridge.recv(65536)
        if not chunk:
            loop.quit()
            return False
        pending += chunk
        while b"\n" in pending:
            line, pending = pending.split(b"\n", 1)
            action, _, payload = line.partition(b" ")
            if action == b"hit":
                serial, x, y = payload.split()
                try:
                    result = editable_at(float(x), float(y)) if accessibility_bus else "unknown"
                except GLib.Error as error:
                    print(error, file=sys.stderr, flush=True)
                    result = "unknown"
                bridge.sendall(b"hit " + serial + b" " + result.encode() + b"\n")
                continue
            engine = focused
            if engine is None:
                continue
            if action == b"commit":
                engine.hide_preedit_text()
                engine.commit_text(IBus.Text.new_from_string(bytes.fromhex(payload.decode()).decode()))
            elif action == b"preedit":
                text = bytes.fromhex(payload.decode()).decode()
                engine.update_preedit_text(IBus.Text.new_from_string(text), len(text), bool(text))
        return True

    GLib.io_add_watch(bridge.fileno(), GLib.PRIORITY_DEFAULT, GLib.IO_IN | GLib.IO_HUP, receive)
    def selected(bus, result, _):
        if not bus.set_global_engine_async_finish(result):
            loop.quit()
            return
        with open(sys.argv[1] + ".tmp", "w", encoding="ascii") as ready:
            ready.write(address + "\n" + accessibility_bus)
        os.replace(sys.argv[1] + ".tmp", sys.argv[1])

    bus.set_global_engine_async(engine_name, 3000, None, selected, None)
    loop.run()
finally:
    if bridge:
        bridge.close()
    if daemon.poll() is None:
        daemon.terminate()
    daemon.wait()
