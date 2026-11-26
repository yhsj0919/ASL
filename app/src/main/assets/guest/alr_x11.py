"""X11 metadata, Composite capture and input. Openbox owns normal window-management policy."""
import ctypes
import os
import time
from Xlib import X, XK, display, error
from Xlib.ext import composite, damage, xtest
from Xlib.protocol import event


def property_value(window, atom, default=None):
    value = window.get_full_property(atom, X.AnyPropertyType)
    return value.value if value is not None else default


class Windows:
    def __init__(self):
        self.display = display.Display()
        self.root = self.display.screen().root
        self.atoms = {name: self.display.intern_atom(name) for name in
                      ['_NET_CLIENT_LIST', '_NET_ACTIVE_WINDOW', '_NET_WM_NAME', 'UTF8_STRING',
                       '_NET_WM_WINDOW_TYPE', '_NET_WM_WINDOW_TYPE_TOOLTIP', '_NET_WM_WINDOW_TYPE_DIALOG', '_NET_WM_PID',
                       'WM_PROTOCOLS', 'WM_DELETE_WINDOW', '_GTK_APPLICATION_ID', '_NET_WM_STATE', '_NET_WM_STATE_MODAL']}

    def list(self):
        clients = list(property_value(self.root, self.atoms['_NET_CLIENT_LIST'], []))
        active = property_value(self.root, self.atoms['_NET_ACTIVE_WINDOW'], [0])[0]
        result = []
        for child in self.root.query_tree().children:
            try:
                attrs = child.get_attributes()
                if attrs.override_redirect and attrs.map_state == X.IsViewable and attrs.win_class == X.InputOutput:
                    clients.append(child.id)
            except error.XError:
                continue
        for xid in dict.fromkeys(clients):
            window = self.display.create_resource_object('window', int(xid))
            try:
                attrs = window.get_attributes()
                if attrs.map_state != X.IsViewable:
                    continue
                types = property_value(window, self.atoms['_NET_WM_WINDOW_TYPE'], [])
                if self.atoms['_NET_WM_WINDOW_TYPE_TOOLTIP'] in types:
                    continue
                geometry = window.get_geometry()
                if geometry.width < 2 or geometry.height < 2:
                    continue
                title = property_value(window, self.atoms['_NET_WM_NAME'])
                if title is not None:
                    title = bytes(title).decode('utf-8', errors='replace')
                title = title or window.get_wm_name() or 'Linux application'
                parent = window.get_wm_transient_for()
                position = self.root.translate_coords(window, 0, 0)
                states = property_value(window, self.atoms['_NET_WM_STATE'], [])
                app = property_value(window, self.atoms['_GTK_APPLICATION_ID'])
                wm_class = window.get_wm_class() or ()
                result.append({'id': int(xid), 'title': title, 'width': geometry.width, 'height': geometry.height,
                               'parentId': parent.id if parent else (int(active) if attrs.override_redirect and active else None),
                               'popup': bool(attrs.override_redirect), 'x': position.x, 'y': position.y,
                               'modal': self.atoms['_NET_WM_STATE_MODAL'] in states,
                               'dialog': self.atoms['_NET_WM_WINDOW_TYPE_DIALOG'] in types,
                               'pid': int(property_value(window, self.atoms['_NET_WM_PID'], [0])[0]),
                               'wmClass': list(wm_class),
                               'appId': bytes(app).decode('utf-8', errors='replace') if app is not None else None})
            except error.XError:
                continue  # A window may disappear while its metadata is being read.
        return result

    def close(self, xid):
        window = self.display.create_resource_object('window', xid)
        try:
            attrs = window.get_attributes()
            if attrs.map_state != X.IsViewable:
                return
            if attrs.override_redirect:
                xtest.fake_input(self.display, X.KeyPress, self.display.keysym_to_keycode(XK.XK_Escape))
                xtest.fake_input(self.display, X.KeyRelease, self.display.keysym_to_keycode(XK.XK_Escape))
            elif self.atoms['WM_DELETE_WINDOW'] in (window.get_wm_protocols() or []):
                window.send_event(event.ClientMessage(window=window, client_type=self.atoms['WM_PROTOCOLS'],
                                  data=(32, [self.atoms['WM_DELETE_WINDOW'], X.CurrentTime, 0, 0, 0])))
            else:
                window.kill_client()
            self.display.flush()
        except error.XError:
            pass  # Already closed is a successful close operation.


class CursorImage(ctypes.Structure):
    _fields_ = [('x', ctypes.c_short), ('y', ctypes.c_short),
                ('width', ctypes.c_ushort), ('height', ctypes.c_ushort),
                ('xhot', ctypes.c_ushort), ('yhot', ctypes.c_ushort),
                ('serial', ctypes.c_ulong), ('pixels', ctypes.POINTER(ctypes.c_ulong))]


class Cursor:
    def __init__(self):
        self.x = ctypes.CDLL('libX11.so.6')
        self.fixes = ctypes.CDLL('libXfixes.so.3')
        self.x.XOpenDisplay.argtypes = [ctypes.c_char_p]
        self.x.XOpenDisplay.restype = ctypes.c_void_p
        self.handle = self.x.XOpenDisplay(None)
        self.fixes.XFixesGetCursorImage.argtypes = [ctypes.c_void_p]
        self.fixes.XFixesGetCursorImage.restype = ctypes.POINTER(CursorImage)
        self.x.XFree.argtypes = [ctypes.c_void_p]
        self.x.XCloseDisplay.argtypes = [ctypes.c_void_p]

    def image(self):
        pointer = self.fixes.XFixesGetCursorImage(self.handle)
        value = pointer.contents
        result = (value.x, value.y, value.width, value.height, value.xhot, value.yhot, value.serial,
                  [value.pixels[index] for index in range(value.width * value.height)])
        self.x.XFree(pointer)
        return result

    def close(self):
        self.x.XCloseDisplay(self.handle)


class WindowSurface:
    def __init__(self, xid):
        self.display = display.Display()
        self.display.composite_query_version()
        self.display.damage_query_version()
        self.window = self.display.create_resource_object('window', xid)
        self.root = self.display.screen().root
        self.window.change_attributes(event_mask=X.StructureNotifyMask)
        self.window.composite_redirect_window(composite.RedirectAutomatic)
        self.damage = self.window.damage_create(damage.DamageReportNonEmpty)
        self.display.sync()
        self.pixmap = None
        self.size = (0, 0)
        self.dirty = True
        self.buttons = 0
        self.keys = set()
        self.shifted = set()
        self.cursor = Cursor()

    def focus(self):
        if not self.window.get_attributes().override_redirect:
            atom = self.display.intern_atom('_NET_ACTIVE_WINDOW')
            active = property_value(self.root, atom, [0])[0]
            if active == self.window.id:
                return
            self.root.send_event(event.ClientMessage(window=self.window, client_type=atom,
                                 data=(32, [2, X.CurrentTime, 0, 0, 0])),
                                 event_mask=X.SubstructureRedirectMask | X.SubstructureNotifyMask)
            self.display.flush()
            for _ in range(5):
                if property_value(self.root, atom, [0])[0] == self.window.id:
                    break
                time.sleep(.01)
        self.display.flush()

    def resize(self, width, height):
        if not (1 <= width <= 8192 and 1 <= height <= 8192 and width * height <= 32000000):
            raise ValueError('Invalid window size')
        if self.window.get_attributes().override_redirect or self.window.get_wm_transient_for():
            return
        types = property_value(self.window, self.display.intern_atom('_NET_WM_WINDOW_TYPE'), [])
        if self.display.intern_atom('_NET_WM_WINDOW_TYPE_DIALOG') in types:
            return
        self.window.configure(width=width, height=height)
        self.display.flush()

    def frame(self, full=False):
        while self.display.pending_events():
            item = self.display.next_event()
            if item.type == X.DestroyNotify or item.type == X.UnmapNotify:
                raise EOFError('Window closed')
            if getattr(item, 'damage', None) == self.damage or item.type == X.ConfigureNotify:
                self.dirty = True
            if item.type == X.MappingNotify:
                self.display.refresh_keyboard_mapping(item)
        geometry = self.window.get_geometry()
        size = (geometry.width, geometry.height)
        resized = size != self.size
        if resized or self.pixmap is None:
            if self.pixmap:
                self.pixmap.free()
            self.pixmap = self.window.composite_name_window_pixmap()
            geometry = self.pixmap.get_geometry()
            size = (geometry.width, geometry.height)
            resized = size != self.size
            self.size = size
            self.dirty = True
        data = None
        if full or self.dirty:
            # Clear before the synchronous capture so a concurrent redraw remains pending.
            self.display.damage_subtract(self.damage)
            data = self.pixmap.get_image(0, 0, *size, X.ZPixmap, 0xffffffff).data
            self.dirty = False
        return size, resized, data

    def pointer(self, x, y, buttons):
        if buttons and not self.buttons:
            self.focus()
        location = self.root.translate_coords(self.window, x, y)
        xtest.fake_input(self.display, X.MotionNotify, x=location.x, y=location.y)
        for bit in range(8):
            flag = 1 << bit
            if bool(buttons & flag) != bool(self.buttons & flag):
                xtest.fake_input(self.display, X.ButtonPress if buttons & flag else X.ButtonRelease, bit + 1)
        self.buttons = buttons
        self.display.flush()

    def key(self, symbol, down):
        self.focus()
        code = self.display.keysym_to_keycode(symbol)
        if not code:
            code = 254
            self.display.change_keyboard_mapping(code, [(symbol,)])
            self.display.sync()
        mapping = self.display.get_keyboard_mapping(code, 1)[0]
        shift = self.display.keysym_to_keycode(XK.XK_Shift_L)
        if down and len(mapping) > 1 and mapping[1] == symbol and shift not in self.keys:
            xtest.fake_input(self.display, X.KeyPress, shift)
            self.shifted.add(code)
        xtest.fake_input(self.display, X.KeyPress if down else X.KeyRelease, code)
        if down:
            self.keys.add(code)
        else:
            self.keys.discard(code)
            if code in self.shifted:
                xtest.fake_input(self.display, X.KeyRelease, shift)
                self.shifted.discard(code)
        self.display.flush()

    def close(self):
        for key in self.keys:
            xtest.fake_input(self.display, X.KeyRelease, key)
        for bit in range(8):
            if self.buttons & (1 << bit):
                xtest.fake_input(self.display, X.ButtonRelease, bit + 1)
        self.display.flush()
        self.cursor.close()
        self.display.close()
