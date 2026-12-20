import ctypes as C
import os
from pathlib import Path
import socket
import struct
import sys
from threading import Thread
import time

from gi.repository import Gio, GLib

Window = C.c_ulong
Display = C.c_void_p
Int = C.c_int

class ClientMessage(C.Structure):
    _fields_ = [
        ('type', Int), ('serial', C.c_ulong), ('send_event', Int), ('display', Display),
        ('window', Window), ('atom', Window), ('format', Int), ('data', C.c_long * 5),
    ]

class XErrorEvent(C.Structure):
    _fields_ = [
        ('type', Int), ('display', Display), ('resource', Window), ('serial', C.c_ulong),
        ('error_code', C.c_ubyte), ('request_code', C.c_ubyte), ('minor_code', C.c_ubyte),
    ]

class StructuralEvent(C.Structure):
    _fields_ = ClientMessage._fields_[:4] + [('receiver', Window), ('window', Window)]

class DamageEvent(C.Structure):
    _fields_ = ClientMessage._fields_[:4] + [('drawable', Window), ('damage', Window)]

class Event(C.Union):
    _fields_ = [('type', Int), ('client', ClientMessage), ('structure', StructuralEvent),
                ('damage', DamageEvent), ('pad', C.c_long * 24)]

class WindowAttributes(C.Structure):
    _fields_ = [
        (name, Int) for name in ('x', 'y', 'width', 'height', 'border_width', 'depth')
    ] + [
        ('visual', C.c_void_p), ('root', Window), ('window_class', Int),
        ('bit_gravity', Int), ('win_gravity', Int), ('backing_store', Int),
        ('backing_planes', Window), ('backing_pixel', Window), ('save_under', Int),
        ('colormap', Window), ('map_installed', Int), ('map_state', Int),
        ('all_event_masks', C.c_long), ('your_event_mask', C.c_long),
        ('do_not_propagate_mask', C.c_long), ('override_redirect', Int), ('screen', C.c_void_p),
    ]

class Attributes(C.Structure):
    _fields_ = [
        ('background_pixmap', Window), ('background_pixel', Window),
        ('border_pixmap', Window), ('border_pixel', Window), ('bit_gravity', Int),
        ('win_gravity', Int), ('backing_store', Int), ('backing_planes', Window),
        ('backing_pixel', Window), ('save_under', Int), ('event_mask', C.c_long),
        ('do_not_propagate_mask', C.c_long), ('override_redirect', Int),
        ('colormap', Window), ('cursor', Window),
    ]

def bind(library, name, result, *args):
    fn = getattr(library, name)
    fn.restype, fn.argtypes = result, args
    return fn

def notify_single_instance(window_pid):
    # Chromium/Electron publish the socket in their profile. Match both the
    # profile lock and connected peer to the process that owned this window.
    config = Path(os.environ.get('XDG_CONFIG_HOME') or Path.home() / '.config')
    try:
        process = Path(f'/proc/{window_pid}')
        environment = (process / 'environ').read_bytes().split(b'\0')
        for key in ('DISPLAY', 'ASL_DESKTOP_ID'):
            value = os.environ.get(key)
            if not value or os.fsencode(f'{key}={value}') not in environment:
                return
        program = (process / 'cmdline').read_bytes().split(b'\0', 1)[0]
        if not program:
            return
        for profile in config.iterdir():
            try:
                lock_pid = int(os.readlink(profile / 'SingletonLock').rsplit('-', 1)[-1])
                if lock_pid != window_pid:
                    continue
                address = os.readlink(profile / 'SingletonSocket')
                with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as client:
                    client.settimeout(1.0)
                    client.connect(address)
                    peer_pid, peer_uid, _ = struct.unpack(
                        '3i', client.getsockopt(
                            socket.SOL_SOCKET, socket.SO_PEERCRED, struct.calcsize('3i')))
                    if peer_pid != window_pid or peer_uid != os.getuid():
                        continue
                    client.sendall(b'\0'.join((b'START', os.fsencode(Path.home()), program)))
                    client.shutdown(socket.SHUT_WR)
                    if client.recv(3, socket.MSG_WAITALL) == b'ACK':
                        print('XEmbed tray activation acknowledged by the existing instance',
                              file=sys.stderr, flush=True)
                    return
            except (OSError, ValueError):
                continue
    except OSError:
        return


def run():
    x11 = C.CDLL('libX11.so.6')
    xd = C.CDLL('libXdamage.so.1')
    xf = C.CDLL('libXfixes.so.3')
    def x(name, result, *args):
        return bind(x11, 'X' + name, result, Display, *args)

    display = bind(x11, 'XOpenDisplay', Display, C.c_char_p)(None)
    if not display:
        raise RuntimeError('X11 tray display is unavailable')
    @C.CFUNCTYPE(Int, Display, C.POINTER(XErrorEvent))
    def error_handler(_display, event):
        error = event.contents
        if error.error_code != 3:
            print(f'XEmbed tray X11 error {error.error_code} '
                  f'for request {error.request_code}.{error.minor_code}', file=sys.stderr, flush=True)
        return 0
    bind(x11, 'XSetErrorHandler', C.c_void_p, type(error_handler))(error_handler)

    intern = x('InternAtom', Window, C.c_char_p, Int)
    def atom(name):
        return intern(display, name, 0)

    selection = atom(b'_NET_SYSTEM_TRAY_S0')
    selection_owner = x('GetSelectionOwner', Window, Window)
    if selection_owner(display, selection):
        return
    opcode, manager, embed = map(atom, (b'_NET_SYSTEM_TRAY_OPCODE', b'MANAGER', b'_XEMBED'))
    root = x('DefaultRootWindow', Window)(display)
    owner = x('CreateSimpleWindow', Window, Window, Int, Int, C.c_uint, C.c_uint,
              C.c_uint, C.c_ulong, C.c_ulong)(display, root, 0, 0, 32, 32, 0, 0, 0)
    marker = C.c_ulong(1)
    x('ChangeProperty', Int, Window, Window, Window, Int, Int,
      C.c_void_p, Int)(display, owner, atom(b'_ASL_X11_TRAY_HOST'),
                       atom(b'CARDINAL'), 32, 0, C.byref(marker), 1)
    attributes = Attributes(override_redirect=1)
    x('ChangeWindowAttributes', Int, Window, C.c_ulong, C.POINTER(Attributes))(
        display, owner, 1 << 9, C.byref(attributes))
    major, minor = Int(), Int()
    if not bind(xf, 'XFixesQueryVersion', Int, Display, C.POINTER(Int), C.POINTER(Int))(
            display, C.byref(major), C.byref(minor)) or major.value < 2:
        raise RuntimeError('XFixes 2 is unavailable')
    # A fully off-screen host clips plug drawing. Xwayland suppresses its
    # surface, and an empty XFixes input region leaves application clicks alone.
    region = bind(xf, 'XFixesCreateRegion', Window, Display, C.c_void_p, Int)(display, None, 0)
    set_shape = bind(xf, 'XFixesSetWindowShapeRegion', None, Display, Window, Int, Int, Int, Window)
    set_shape(display, owner, 2, 0, 0, region)
    map_window = x('MapWindow', Int, Window)
    map_window(display, owner)
    x('SetSelectionOwner', Int, Window, Window, Window)(display, selection, owner, 0)
    if selection_owner(display, selection) != owner:
        return
    send_event = x('SendEvent', Int, Window, Int, C.c_long, C.POINTER(Event))
    flush = x('Flush', Int)

    def message(window, message_type, payload, mask=0):
        event = Event()
        event.client = ClientMessage(33, 0, 1, display, window, message_type, 32,
                                     (C.c_long * 5)(*payload))
        send_event(display, window, 0, mask, C.byref(event))
        flush(display)

    event_base, error_base = Int(), Int()
    if not bind(xd, 'XDamageQueryExtension', Int, Display, C.POINTER(Int), C.POINTER(Int))(
            display, C.byref(event_base), C.byref(error_base)):
        raise RuntimeError('XDamage is unavailable')
    if not bind(xd, 'XDamageQueryVersion', Int, Display, C.POINTER(Int), C.POINTER(Int))(
            display, C.byref(major), C.byref(minor)):
        raise RuntimeError('XDamage version negotiation failed')
    damage_create = bind(xd, 'XDamageCreate', Window, Display, Window, Int)
    damage_subtract = bind(xd, 'XDamageSubtract', None, Display, Window, Window, Window)
    damage_destroy = bind(xd, 'XDamageDestroy', None, Display, Window)
    select = x('SelectInput', Int, Window, C.c_long)
    save = x('AddToSaveSet', Int, Window)
    reparent = x('ReparentWindow', Int, Window, Window, Int, Int)
    resize = x('ResizeWindow', Int, Window, C.c_uint, C.c_uint)
    pending = x('Pending', Int)
    next_event = x('NextEvent', Int, C.POINTER(Event))
    bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
    icons = {}
    loop = GLib.MainLoop()

    state_path = Path(sys.argv[1]).parents[1] / 'host-window-state'
    tray_active = state_path.with_name('tray-active')
    net_active, net_state, net_hidden, wm_pid, atom_type, window_type = map(atom, (
        b'_NET_ACTIVE_WINDOW', b'_NET_WM_STATE', b'_NET_WM_STATE_HIDDEN',
        b'_NET_WM_PID', b'ATOM', b'WINDOW'))
    set_focus = x('SetInputFocus', Int, Window, Int, Window)
    get_focus = x('GetInputFocus', Int, C.POINTER(Window), C.POINTER(Int))
    get_property = x('GetWindowProperty', Int, Window, Window, C.c_long, C.c_long,
                     Int, Window, C.POINTER(Window), C.POINTER(Int),
                     C.POINTER(Window), C.POINTER(Window), C.POINTER(C.c_void_p))
    change_property = x('ChangeProperty', Int, Window, Window, Window, Int, Int, C.c_void_p, Int)
    query_tree = x('QueryTree', Int, Window, C.POINTER(Window), C.POINTER(Window),
                   C.POINTER(C.POINTER(Window)), C.POINTER(C.c_uint))
    free = bind(x11, 'XFree', Int, C.c_void_p)
    focused = 0
    saved = 0
    application_window_pid = None
    hidden_windows = set()
    panel = 0
    panel_marker = state_path.with_name('tray-panel-visible')
    tray_request = state_path.with_name('open-tray')
    last_request = ''
    unmap = x('UnmapWindow', Int, Window)
    store_name = x('StoreName', Int, Window, C.c_char_p)
    create_window = x('CreateSimpleWindow', Window, Window, Int, Int, C.c_uint, C.c_uint,
                      C.c_uint, C.c_ulong, C.c_ulong)
    get_attributes = x('GetWindowAttributes', Int, Window, C.POINTER(WindowAttributes))
    wm_type, dialog_type, size_hints, normal_hints, wm_protocols, wm_delete = map(atom, (
        b'_NET_WM_WINDOW_TYPE', b'_NET_WM_WINDOW_TYPE_DIALOG', b'WM_SIZE_HINTS',
        b'WM_NORMAL_HINTS', b'WM_PROTOCOLS', b'WM_DELETE_WINDOW'))
    icon_extent = max(32, int(os.environ.get('ASL_X11_DPI', '96')) * 52 // 96)
    host_state = ''

    def property_values(window, prop):
        actual, length, remaining, fmt, raw = Window(), Window(), Window(), Int(), C.c_void_p()
        rc = get_property(display, window, prop, 0, 128, 0, 0, C.byref(actual), C.byref(fmt),
                          C.byref(length), C.byref(remaining), C.byref(raw))
        try:
            if rc == 0 and fmt.value == 32 and raw.value:
                return list(C.cast(raw, C.POINTER(Window))[:length.value])
            return []
        finally:
            if raw.value:
                free(raw)

    def set_values(window, prop, value_type, values):
        data = (Window * len(values))(*values)
        change_property(display, window, prop, value_type, 32, 0, data, len(values))

    def toplevel(window):
        while window not in (0, 1, root):
            root_id, parent, count = Window(), Window(), C.c_uint()
            children = C.POINTER(Window)()
            valid = query_tree(display, window, C.byref(root_id), C.byref(parent),
                               C.byref(children), C.byref(count))
            if children:
                free(children)
            if not valid:
                return 0
            if parent.value == root:
                return window if window != owner and property_values(window, wm_pid) else 0
            window = parent.value
        return 0

    def managed_windows():
        root_id, parent, count = Window(), Window(), C.c_uint()
        children = C.POINTER(Window)()
        if not query_tree(display, root, C.byref(root_id), C.byref(parent),
                          C.byref(children), C.byref(count)):
            return
        try:
            for window in children[:count.value]:
                if window in (owner, panel):
                    continue
                attrs = WindowAttributes()
                if (get_attributes(display, window, C.byref(attrs)) and attrs.map_state == 2
                        and not attrs.override_redirect and property_values(window, wm_pid)):
                    yield window
        finally:
            if children:
                free(children)

    def place_icon(window, parent, offset, extent):
        damage, previous, _ready = icons[window]
        icons[window] = (damage, previous, time.monotonic() + 1)
        reparent(display, window, parent, offset, extent // 2 if parent == panel else 0)
        resize(display, window, extent, extent)
        message(window, embed, (0, 0, 0, parent, 0))
        map_window(display, window)

    def close_panel():
        if not panel or not panel_marker.is_file():
            return
        for window in icons:
            place_icon(window, owner, 0, 24)
        unmap(display, panel)
        flush(display)
        panel_marker.unlink(missing_ok=True)

    def show_panel():
        nonlocal panel
        if not icons:
            return
        count = min(len(icons), 8)
        width, height = icon_extent * (count * 2 + 1), icon_extent * 2
        if not panel:
            panel = create_window(display, root, 0, 0, width, height, 0, 0, 0xebedf0)
            store_name(display, panel, b'Linux Tray')
            set_values(panel, wm_type, atom_type, [dialog_type])
            set_values(panel, wm_protocols, atom_type, [wm_delete])
        resize(display, panel, width, height)
        set_values(panel, normal_hints, size_hints, [48, 0, 0, 0, 0, width, height, width, height])
        panel_marker.write_text(f'{width} {height}', encoding='ascii')
        map_window(display, panel)
        for index, window in enumerate(list(icons)[:count]):
            offset = icon_extent + index * 2 * icon_extent
            place_icon(window, panel, offset, icon_extent)
        flush(display)

    def activate_xembed():
        if not icons:
            return
        # Like Plasma's XEmbed proxy, forward an explicit host activation to
        # the actual plug through X11 pointer routing, not to a fabricated menu.
        try:
            xtst = C.CDLL('libXtst.so.6')
        except OSError as error:
            print(f'XEmbed tray activation unavailable: {error}', file=sys.stderr, flush=True)
            return
        motion = bind(xtst, 'XTestFakeMotionEvent', Int, Display, Int, Int, Int, Window)
        button = bind(xtst, 'XTestFakeButtonEvent', Int, Display, C.c_uint, Int, Window)
        sync = x('Sync', Int, Int)
        pointer = x('QueryPointer', Int, Window, C.POINTER(Window), C.POINTER(Window),
                    C.POINTER(Int), C.POINTER(Int), C.POINTER(Int), C.POINTER(Int),
                    C.POINTER(C.c_uint))
        root_id, child = Window(), Window()
        root_x, root_y, local_x, local_y, buttons = Int(), Int(), Int(), Int(), C.c_uint()

        def query(window):
            return pointer(display, window, C.byref(root_id), C.byref(child),
                           C.byref(root_x), C.byref(root_y), C.byref(local_x),
                           C.byref(local_y), C.byref(buttons))

        if not query(root) or buttons.value & 0x1f00:
            return
        previous = root_x.value, root_y.value
        close_panel()
        try:
            set_shape(display, owner, 2, 0, 0, 0)
            motion(display, 0, 8, 8, 0)
            sync(display, 0)
            if query(owner) and child.value in icons:
                button(display, 1, 1, 0)
                button(display, 1, 0, 0)
                sync(display, 0)
        finally:
            set_shape(display, owner, 2, 0, 0, region)
            motion(display, 0, *previous, 0)
            flush(display)

    def activate_complete(connection, result, _data=None):
        try:
            handled, = connection.call_finish(result).unpack()
        except GLib.Error:
            handled = False
        if not handled:
            show_panel()

    def open_tray(*_):
        nonlocal last_request
        try:
            request = tray_request.read_text(encoding='ascii')
        except OSError:
            return
        if request == last_request:
            return
        last_request = request
        if request.startswith('close:'):
            close_panel()
            return
        if icons:
            if request.startswith('activate:'):
                activate_xembed()
                if application_window_pid is not None:
                    def restore_unmapped_window():
                        if request == last_request and not any(managed_windows()):
                            Thread(target=notify_single_instance, args=(application_window_pid,),
                                   daemon=True).start()
                        return GLib.SOURCE_REMOVE

                    GLib.timeout_add(500, restore_unmapped_window)
            else:
                show_panel()
        else:
            method = 'ContextMenuSessionItem' if request.startswith('menu:') else 'ActivateSessionItem'
            bus.call('org.kde.StatusNotifierWatcher', '/org/asl/TrayBridge', 'org.asl.TrayBridge',
                     method, None, GLib.VariantType.new('(b)'),
                     Gio.DBusCallFlags.NO_AUTO_START, 1600, None, activate_complete, None)

    def update_host_state(*_):
        nonlocal focused, saved, host_state
        try:
            state = state_path.read_text(encoding='ascii')
        except OSError:
            return
        if state == host_state:
            return
        host_state = state
        current, revert = Window(), Int()
        get_focus(display, C.byref(current), C.byref(revert))
        if state in ('inactive', 'hidden'):
            root_child = toplevel(current.value)
            if root_child:
                focused = root_child
                saved = current.value
            set_focus(display, 1, 1, 0)
            set_values(root, net_active, window_type, [0])
            if state == 'hidden':
                close_panel()
                for window in managed_windows():
                    states = property_values(window, net_state)
                    if net_hidden not in states:
                        set_values(window, net_state, atom_type, states + [net_hidden])
                        hidden_windows.add(window)
        elif state == 'active':
            for window in hidden_windows:
                states = property_values(window, net_state)
                set_values(window, net_state, atom_type,
                           [value for value in states if value != net_hidden])
            hidden_windows.clear()
            if saved and toplevel(saved):
                set_focus(display, saved, 1, 0)
                set_values(root, net_active, window_type, [focused])
        flush(display)

    monitor = Gio.File.new_for_path(str(state_path)).monitor_file(
        Gio.FileMonitorFlags.WATCH_MOVES, None)
    monitor.connect('changed', update_host_state)
    requests = Gio.File.new_for_path(str(tray_request)).monitor_file(Gio.FileMonitorFlags.WATCH_MOVES, None)
    requests.connect('changed', open_tray)
    select(display, root, 1 << 19)
    update_host_state()

    def changed(window):
        damage, previous, ready = icons[window]
        now = time.monotonic()
        if now < ready or now - previous < .12:
            return
        icons[window] = (damage, now, ready)
        print(f'XEmbed tray icon changed: 0x{window:x}', file=sys.stderr, flush=True)
        bus.call('org.kde.StatusNotifierWatcher', '/org/asl/TrayBridge', 'org.asl.TrayBridge',
                 'IconChanged', GLib.Variant('(u)', (window,)), None,
                 Gio.DBusCallFlags.NO_AUTO_START, 500, None, None, None)

    def receive(_fd, condition):
        nonlocal application_window_pid
        if condition & (GLib.IO_HUP | GLib.IO_ERR):
            loop.quit()
            return GLib.SOURCE_REMOVE
        while pending(display):
            event = Event()
            next_event(display, C.byref(event))
            if (event.type == 33 and event.client.window == panel
                    and event.client.atom == wm_protocols and event.client.data[0] == wm_delete):
                close_panel()
            elif event.type == 33 and event.client.atom == opcode and event.client.format == 32:
                window = event.client.data[2]
                if event.client.data[1] != 0 or window <= 0 or window == owner or window in icons:
                    continue
                save(display, window)
                select(display, window, 1 << 17)
                reparent(display, window, owner, 0, 0)
                resize(display, window, 24, 24)
                message(window, embed, (0, 0, 0, owner, 0))
                damage = damage_create(display, window, 3)
                icons[window] = (damage, 0, time.monotonic() + 1)
                map_window(display, window)
                tray_active.touch()
                print(f'XEmbed tray icon docked: 0x{window:x}', file=sys.stderr, flush=True)
            elif event.type == event_base.value:
                damage_subtract(display, event.damage.damage, 0, 0)
                if event.damage.drawable in icons:
                    changed(event.damage.drawable)
            elif (event.type == 19 and event.structure.receiver == root
                  and event.structure.window in managed_windows()):
                if application_window_pid is None:
                    application_window_pid = next(
                        (pid for pid in property_values(event.structure.window, wm_pid) if pid > 0), None)
                if panel_marker.is_file():
                    close_panel()
            elif event.type in (18, 19) and event.structure.window in icons:
                changed(event.structure.window)
            elif event.type == 17 and event.structure.window in icons:
                damage_destroy(display, icons.pop(event.structure.window)[0])
                if not icons:
                    close_panel()
                    tray_active.unlink(missing_ok=True)
            elif event.type == 29:
                loop.quit()
                return GLib.SOURCE_REMOVE
        flush(display)
        return GLib.SOURCE_CONTINUE

    fd = x('ConnectionNumber', Int)(display)
    GLib.io_add_watch(fd, GLib.PRIORITY_DEFAULT, GLib.IO_IN | GLib.IO_HUP | GLib.IO_ERR, receive)
    message(root, manager, (0, selection, owner, 0, 0), 1 << 17)
    with open(sys.argv[1], 'w'):
        pass
    # Selection owner checks can already have queued a client message in Xlib.
    receive(fd, GLib.IO_IN)
    try:
        loop.run()
    finally:
        tray_active.unlink(missing_ok=True)
        panel_marker.unlink(missing_ok=True)

if __name__ == '__main__':
    run()

