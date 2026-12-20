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

    pending = b""
    focused = None
    native_focus = False
    component_name = "org.freedesktop.IBus.ASL"
    engine_name = "asl-android"
    loop = GLib.MainLoop()

    def stop():
        loop.quit()
        return GLib.SOURCE_REMOVE

    GLib.unix_signal_add(GLib.PRIORITY_DEFAULT, signal.SIGTERM, stop)
    with open(sys.argv[2], "w", encoding="ascii") as pid:
        pid.write(str(os.getpid()))

    def focus_message():
        return b"native-focus\n" if native_focus else b"focus\n" if focused else b"blur\n"

    def focus(engine, native=False):
        global focused, native_focus
        if focused is engine and native_focus == native:
            return
        focused, native_focus = engine, native
        send_bridge(focus_message())

    class Engine(IBus.Engine):
        def do_focus_in(self):
            focus(self)

        def do_focus_out(self):
            if focused is self:
                focus(None)

        def do_focus_in_id(self, path, client):
            self.active_path = path
            focus(None if client == "fake" else self, client.lower().startswith("wayland"))

        def do_focus_out_id(self, path):
            if focused is self and self.active_path == path:
                focus(None)

        def do_set_cursor_location(self, x, y, width, height):
            if focused is self and height > 0:
                send_bridge(f"cursor {x} {y} {width} {height}\n".encode("ascii"))

        def do_process_key_event(self, keyval, keycode, state):
            return False

    if os.environ.get("ASL_DESKTOP_SIZE"):
        class DesktopFactory(IBus.Factory):
            next_id = 0

            def do_create_engine(self, name):
                if name != engine_name:
                    return None
                self.next_id += 1
                return Engine(connection=bus.get_connection(), engine_name=name,
                              object_path=f"/org/freedesktop/IBus/Engine/ASL/{self.next_id}",
                              has_focus_id=True)

        factory = DesktopFactory(connection=bus.get_connection(), object_path="/org/freedesktop/IBus/Factory")
    else:
        factory = IBus.Factory.new(bus.get_connection())
        factory.add_engine(engine_name, Engine.__gtype__)
    component = IBus.Component.new(component_name, "ASL Android text input", "1", "MIT",
                                    "ASL", "", "", "")
    component.add_engine(IBus.EngineDesc.new(engine_name, "Android keyboard", "ASL text input",
                                             "zh", "MIT", "ASL", "", "default"))
    if not bus.register_component(component):
        raise RuntimeError("ASL IBus engine could not be registered")

    focused_accessible = None

    def text_focus(event, _):
        global focused_accessible
        if event.detail1:
            focused_accessible = event.source
        elif focused_accessible == event.source:
            focused_accessible = None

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
        focus_listener = Atspi.EventListener.new(text_focus, None)
        focus_listener.register("object:state-changed:focused")
        Atspi.set_timeout(250, 1000)
    except (ImportError, ValueError, GLib.Error) as error:
        print("Accessibility hit testing unavailable:", error, file=sys.stderr, flush=True)
        accessibility_bus = ""

    desktop_size = os.environ.get("ASL_DESKTOP_SIZE")
    desktop_extent = None
    if desktop_size:
        width, height = map(int, desktop_size.split("x"))
        scale = int(os.environ.get("ASL_X11_DPI", "96")) / 96
        desktop_extent = (width / scale, height / scale)

    active_geometry = None
    if desktop_extent:
        geometry_bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
        geometry_interface = Gio.DBusNodeInfo.new_for_xml(
            '<node><interface name="dev.asl.DesktopGeometry"><method name="Changed">'
            + '<arg type="i" direction="in"/>' * 5 + '</method></interface></node>'
        ).interfaces[0]

        def geometry_changed(_bus, _sender, _path, _iface, _method, params, invocation):
            global active_geometry
            active_geometry = params.unpack()
            invocation.return_value(None)

        geometry_bus.register_object("/dev/asl/DesktopGeometry", geometry_interface, geometry_changed)
        geometry_name = Gio.bus_own_name_on_connection(
            geometry_bus, "dev.asl.DesktopGeometry", Gio.BusNameOwnerFlags.NONE, None, None)

    def editable_at(fx, fy):
        desktop = Atspi.get_desktop(0)
        if desktop is None:
            return "unknown"
        visible = []
        active = None
        for i in range(desktop.get_child_count()):
            app = desktop.get_child_at_index(i)
            if app is None:
                continue
            for j in range(app.get_child_count()):
                window = app.get_child_at_index(j)
                if window is None:
                    continue
                if desktop_extent:
                    window.clear_cache_single()
                states = window.get_state_set()
                if states is None:
                    continue
                if states.contains(Atspi.StateType.ACTIVE):
                    active = window
                if states.contains(Atspi.StateType.SHOWING):
                    visible.append(window)

        # Wayland clients can expose their editor before marking the frame active.
        window = active if active else visible[0] if len(visible) == 1 else None
        if desktop_extent and focused_accessible is not None:
            # KDE can expose several active frames. The client that reported
            # actual keyboard focus owns the target, including its dialogs.
            owner = focused_accessible
            for _ in range(32):
                if owner is None:
                    break
                if owner.get_role() in (Atspi.Role.FRAME, Atspi.Role.DIALOG, Atspi.Role.WINDOW):
                    owner.clear_cache_single()
                    states = owner.get_state_set()
                    if states and states.contains(Atspi.StateType.SHOWING):
                        window = owner
                    break
                owner = owner.get_parent()
        if window is None:
            return "unknown"

        # A new accessibility client sees the current editor immediately.
        # Refresh the active tree for this click, including newly focused descendants.
        if desktop_extent:
            window.clear_cache()

        def hit(node, depth, x, y, coords, extent, require_focus):
            role = node.get_role()
            if role == Atspi.Role.DOCUMENT_WEB:
                bounds = node.get_extents(coords)
                # Some embedded web trees report device pixels inside a logical native frame.
                if bounds and bounds.width > extent.width and bounds.height > extent.height:
                    sx = bounds.width / extent.width
                    sy = bounds.height / extent.height
                    if abs(sx - sy) < 0.05:
                        x = bounds.x + int((x - extent.x) * sx)
                        y = bounds.y + int((y - extent.y) * sy)
                    elif desktop_extent and abs(sx - scale) < 0.15 and 1 < sy <= scale:
                        # A browser page is smaller than its frame because the toolbar is outside it.
                        x, y = int(x * scale), int(y * scale)
                    if not (bounds.x <= x < bounds.x + bounds.width and
                            bounds.y <= y < bounds.y + bounds.height):
                        return False
            states = node.get_state_set()
            if states is None or states.contains(Atspi.StateType.DEFUNCT):
                return False
            if role != Atspi.Role.DOCUMENT_WEB:
                editable = states.contains(Atspi.StateType.EDITABLE)
                # Custom editors can expose EditableText without the editable
                # state. Require focus for this path and still hit the editor.
                focused_editor = (
                    states.contains(Atspi.StateType.FOCUSED)
                    and (node.get_editable_text_iface() is not None or role == Atspi.Role.TERMINAL)
                ) if not editable else False
                if (editable or focused_editor) and (
                    not require_focus or states.contains(Atspi.StateType.FOCUSED)
                ):
                    if node.contains(x, y, coords):
                        return True
            if depth >= 32:
                return False
            for index in range(node.get_child_count()):
                child = node.get_child_at_index(index)
                if child is None:
                    continue
                child_role = child.get_role()
                page = child_role == Atspi.Role.PAGE_TAB
                if page:
                    child_states = child.get_state_set()
                    if child_states is None or not child_states.contains(Atspi.StateType.SELECTED):
                        continue
                try:
                    bounds = child.get_extents(coords)
                except GLib.Error:
                    bounds = None
                # An accessibility container can group editor components
                # without publishing its own rectangle.
                if (page or child_role == Atspi.Role.DOCUMENT_WEB or not bounds or
                        bounds.width <= 0 or bounds.height <= 0 or child.contains(x, y, coords)):
                    if hit(child, depth + 1, x, y, coords, extent, require_focus):
                        return True
            return False

        # Java ATK's WINDOW implementation walks accessible parents on the
        # event thread. SCREEN avoids that traversal for synthetic Swing nodes.
        application = window.get_application()
        toolkit = application.get_toolkit_name().casefold() if application else ""
        java_toolkit = any(name in toolkit for name in ("java", "j2se", "swing", "atk-wrapper", "atk wrapper"))
        coordinate_spaces = (Atspi.CoordType.SCREEN,) if java_toolkit else (
            Atspi.CoordType.WINDOW, Atspi.CoordType.SCREEN
        )
        if desktop_extent:
            coordinate_spaces = (Atspi.CoordType.SCREEN,)
        measured = False
        # Panels can mark themselves active while keyboard focus stays in an
        # editor. In a desktop, only consider focused editors in other frames.
        windows = [window] + [other for other in visible if other != window] if desktop_extent else [window]
        for target in windows:
            for coords in coordinate_spaces:
                try:
                    extent = target.get_extents(coords)
                    if not extent or extent.width <= 0 or extent.height <= 0:
                        continue
                    if desktop_extent:
                        x, y = int(fx * desktop_extent[0]), int(fy * desktop_extent[1])
                        geometry = active_geometry
                        if geometry and target == window:
                            pid, gx, gy, gw, gh = geometry
                            if (target.get_process_id() == pid and
                                    abs(extent.width - gw) <= 2 and abs(extent.height - gh) <= 2):
                                # Align the client area with the toolkit clipping and coordinate origin.
                                x += extent.x - gx
                                y += extent.y - gy
                    else:
                        x = extent.x + int(fx * extent.width)
                        y = extent.y + int(fy * extent.height)
                    found = hit(target, 0, x, y, coords, extent, target != window)
                    measured = True
                    if found:
                        return "yes"
                except GLib.Error:
                    # Some toolkits implement only one of the coordinate spaces.
                    continue
        return "no" if measured else "unknown"

    def receive(fd, condition):
        global pending
        try:
            chunk = bridge.recv(65536)
        except OSError:
            chunk = b""
        if not chunk:
            disconnect_bridge()
            GLib.timeout_add(250, connect_bridge)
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
                send_bridge(b"hit " + serial + b" " + result.encode() + b"\n")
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

    def disconnect_bridge():
        global bridge, pending
        if bridge is not None:
            bridge.close()
            bridge = None
        pending = b""

    def send_bridge(message):
        if bridge is not None:
            try:
                bridge.sendall(message)
            except OSError:
                # The watch handles EOF and reconnects when the display returns.
                pass

    def connect_bridge():
        global bridge
        client = socket.socket(socket.AF_UNIX)
        try:
            client.connect("\0" + os.environ["ASL_IBUS_SOCKET"])
        except OSError:
            client.close()
            return True
        bridge = client
        GLib.io_add_watch(client.fileno(), GLib.PRIORITY_DEFAULT,
                          GLib.IO_IN | GLib.IO_HUP | GLib.IO_ERR, receive)
        send_bridge(focus_message())
        return False

    if connect_bridge():
        GLib.timeout_add(250, connect_bridge)
    def selected(bus, result, _):
        if not bus.set_global_engine_async_finish(result):
            loop.quit()
            return
        with open(sys.argv[1] + ".tmp", "w", encoding="ascii") as ready:
            ready.write(address + "\n" + accessibility_bus)
        os.replace(sys.argv[1] + ".tmp", sys.argv[1])

    if os.environ.get("ASL_DESKTOP_SIZE"):
        # The hosted IBus Wayland panel can select a keyboard layout at startup.
        # Android owns composition in this private bus, so keep its engine selected.
        def restore_engine(bus, name):
            if name != engine_name:
                bus.set_global_engine_async(engine_name, 3000, None, None, None)

        bus.set_watch_ibus_signal(True)
        bus.connect("global-engine-changed", restore_engine)

    bus.set_global_engine_async(engine_name, 3000, None, selected, None)
    loop.run()
finally:
    if bridge:
        bridge.close()
    if daemon.poll() is None:
        daemon.terminate()
    daemon.wait()
