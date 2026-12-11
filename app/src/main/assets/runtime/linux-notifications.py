# Adapted from ALR app/src/main/assets/guest/alr_integration.py.
import json
import os
import re
from pathlib import Path
import sys
import time

from gi.repository import Gio, GLib

def send(event):
    print(json.dumps(event), flush=True)

class Notifications:
    def __init__(self):
        self.actions = {}
        self.next_id = 1
        self.enabled = False
        interface = Gio.DBusNodeInfo.new_for_xml('''
        <node><interface name="org.freedesktop.Notifications">
          <method name="GetCapabilities"><arg type="as" direction="out"/></method>
          <method name="GetServerInformation"><arg type="s" direction="out"/><arg type="s" direction="out"/><arg type="s" direction="out"/><arg type="s" direction="out"/></method>
          <method name="Notify">
            <arg type="s" direction="in"/><arg type="u" direction="in"/><arg type="s" direction="in"/>
            <arg type="s" direction="in"/><arg type="s" direction="in"/><arg type="as" direction="in"/>
            <arg type="a{sv}" direction="in"/><arg type="i" direction="in"/><arg type="u" direction="out"/>
          </method>
          <method name="CloseNotification"><arg type="u" direction="in"/></method>
          <signal name="ActionInvoked"><arg type="u"/><arg type="s"/></signal>
        </interface></node>''').interfaces[0]
        self.bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
        self.bus.register_object('/org/freedesktop/Notifications', interface, self.call)
        self.owner = Gio.bus_own_name_on_connection(self.bus, 'org.freedesktop.Notifications',
                                                    Gio.BusNameOwnerFlags.NONE, None, None)

    def call(self, _bus, sender, _path, _interface, method, params, invocation):
        if method == 'Notify':
            app, replaces, _, title, body, buttons, hints, timeout = params.unpack()
            identifier = replaces or self.next_id
            if not replaces:
                self.next_id += 1
            if self.enabled:
                entries = list(zip(buttons[::2], buttons[1::2]))[:12]
                self.actions.pop(identifier, None)
                if entries:
                    if len(self.actions) >= 128:
                        self.actions.pop(next(iter(self.actions)))
                    expires = time.monotonic() + timeout / 1000 if timeout > 0 else None
                    self.actions[identifier] = sender, dict(entries), expires
                send({'id': identifier, 'app': app[:120], 'title': title[:200],
                                     'body': body[:2048], 'desktop': hints.get('desktop-entry', ''),
                                     'urgency': hints.get('urgency', 1), 'progress': hints.get('value', -1),
                                     'timeout': timeout, 'silent': hints.get('suppress-sound', False),
                                     'actions': [{'key': key, 'label': label[:64]} for key, label in entries]})
            invocation.return_value(GLib.Variant('(u)', (identifier,)))
        elif method == 'CloseNotification':
            identifier, = params.unpack()
            self.actions.pop(identifier, None)
            if self.enabled:
                send({'id': identifier, 'close': True})
            invocation.return_value(None)
        elif method == 'GetCapabilities':
            invocation.return_value(GLib.Variant('(as)', (['body', 'actions'],)))
        elif method == 'GetServerInformation':
            invocation.return_value(GLib.Variant('(ssss)', ('ASL', 'ASL', '1', '1.2')))

    def tray_attention(self, desktop):
        identifier = self.next_id
        self.next_id += 1
        send({'id': identifier, 'desktop': desktop, 'tray': True, 'actions': []})

    def invoke(self, identifier, key):
        sender, buttons, expires = self.actions.get(identifier, (None, {}, None))
        if not self.enabled or key not in buttons:
            return False
        self.actions.pop(identifier)
        if expires is not None and time.monotonic() >= expires:
            return False
        self.bus.emit_signal(sender, '/org/freedesktop/Notifications', 'org.freedesktop.Notifications',
                             'ActionInvoked', GLib.Variant('(us)', (identifier, key)))
        return True



class TrayAttention:
    watchers = ('org.kde.StatusNotifierWatcher', 'org.freedesktop.StatusNotifierWatcher')
    items = ('org.kde.StatusNotifierItem', 'org.freedesktop.StatusNotifierItem')

    def __init__(self, bus, attention):
        self.bus = bus
        self.attention = attention
        self.paths = {}
        self.sessions = {}
        self.enabled = False
        self.notified = {}
        self.bursts = {}
        xml = """
        <node><interface name="WATCHER">
          <method name="RegisterStatusNotifierItem"><arg type="s" direction="in"/></method>
          <method name="RegisterStatusNotifierHost"><arg type="s" direction="in"/></method>
          <property name="RegisteredStatusNotifierItems" type="as" access="read"/>
          <property name="IsStatusNotifierHostRegistered" type="b" access="read"/>
          <property name="ProtocolVersion" type="i" access="read"/>
          <signal name="StatusNotifierItemRegistered"><arg type="s"/></signal>
          <signal name="StatusNotifierItemUnregistered"><arg type="s"/></signal>
        </interface></node>"""
        self.owners = []
        for name in self.watchers:
            interface = Gio.DBusNodeInfo.new_for_xml(xml.replace('WATCHER', name)).interfaces[0]
            bus.register_object('/StatusNotifierWatcher', interface, self.register, self.property, None)
            self.owners.append(Gio.bus_own_name_on_connection(
                bus, name, Gio.BusNameOwnerFlags.NONE, None, None))
        bridge = Gio.DBusNodeInfo.new_for_xml("""
        <node><interface name="org.asl.TrayBridge">
          <method name="IconChanged"><arg type="u" direction="in"/></method>
          <method name="ActivateSessionItem"><arg type="b" direction="out"/></method>
          <method name="ContextMenuSessionItem"><arg type="b" direction="out"/></method>
        </interface></node>""").interfaces[0]
        bus.register_object('/org/asl/TrayBridge', bridge, self.bridge_call)
        for interface in self.items:
            for signal in ('NewIcon', 'NewStatus'):
                bus.signal_subscribe(None, interface, signal, None, None,
                                     Gio.DBusSignalFlags.NONE, self.changed)
        bus.signal_subscribe('org.freedesktop.DBus', 'org.freedesktop.DBus', 'NameOwnerChanged',
                             '/org/freedesktop/DBus', None, Gio.DBusSignalFlags.NONE, self.disconnected)

    def peer(self, method, name, result):
        return self.bus.call_sync('org.freedesktop.DBus', '/org/freedesktop/DBus',
                                  'org.freedesktop.DBus', method, GLib.Variant('(s)', (name,)),
                                  GLib.VariantType.new(result), Gio.DBusCallFlags.NONE, 1000, None).unpack()[0]

    def register(self, _bus, sender, _path, _interface, method, args, reply):
        if method == 'RegisterStatusNotifierItem':
            service, = args.unpack()
            path = service if service.startswith('/') else '/StatusNotifierItem'
            try:
                if not service.startswith('/') and self.peer('GetNameOwner', service, '(s)') != sender:
                    raise ValueError('Tray item belongs to another connection')
                pid = self.peer('GetConnectionUnixProcessID', sender, '(u)')
            except (GLib.Error, ValueError) as exc:
                reply.return_dbus_error('org.freedesktop.DBus.Error.InvalidArgs', str(exc))
                return
            key = sender, path
            if key not in self.paths:
                desktop, session = self.identity(pid)
                self.paths[key] = desktop
                if desktop and session:
                    self.sessions[key] = (desktop, session, _interface.replace('Watcher', 'Item'))
                    (Path(session) / 'tray-sni-active').touch()
                self.emit('StatusNotifierItemRegistered', sender + path)
        reply.return_value(None)

    def emit(self, signal, name):
        for interface in self.watchers:
            self.bus.emit_signal(None, '/StatusNotifierWatcher', interface, signal,
                                 GLib.Variant('(s)', (name,)))

    def property(self, _bus, _sender, _path, _interface, name):
        return {
            'RegisteredStatusNotifierItems': GLib.Variant('as', [s + p for s, p in self.paths]),
            'IsStatusNotifierHostRegistered': GLib.Variant('b', True),
            'ProtocolVersion': GLib.Variant('i', 0),
        }[name]

    def disconnected(self, _bus, _sender, _path, _interface, _signal, args):
        name, _, owner = args.unpack()
        if owner or not name.startswith(':'):
            return
        for key in [key for key in self.paths if key[0] == name]:
            self.paths.pop(key)
            item = self.sessions.pop(key, None)
            if item and not any(value[1] == item[1] for value in self.sessions.values()):
                (Path(item[1]) / 'tray-sni-active').unlink(missing_ok=True)
            self.emit('StatusNotifierItemUnregistered', ''.join(key))
        for entries in (self.bursts, self.notified):
            for key in [key for key in entries if key[0] == name]:
                del entries[key]

    @staticmethod
    def identity(pid):
        desktop, session = '', ''
        try:
            with open(f'/proc/{pid}/environ', 'rb') as process:
                for entry in process.read().split(b'\0'):
                    if entry.startswith(b'ASL_DESKTOP_ID='):
                        desktop = entry.partition(b'=')[2].decode('utf-8', errors='replace')
                    elif entry.startswith(b'XDG_RUNTIME_DIR='):
                        candidate = entry.partition(b'=')[2].decode('ascii', errors='ignore')
                        if re.fullmatch(r'/run/asl-wayland-[0-9]+', candidate):
                            session = candidate
        except OSError:
            pass
        return desktop, session

    def bridge_call(self, _bus, sender, _path, _interface, method, args, reply):
        if method in ('ActivateSessionItem', 'ContextMenuSessionItem'):
            self.activate_session_item(sender, reply,
                                       'ContextMenu' if method == 'ContextMenuSessionItem' else 'Activate')
            return
        reply.return_value(None)
        if not self.enabled:
            return
        key = sender, args.unpack()[0]
        now = time.monotonic()
        if self.icon_burst(key, now):
            try:
                pid = self.peer('GetConnectionUnixProcessID', sender, '(u)')
            except GLib.Error:
                return
            desktop, _session = self.identity(pid)
            if desktop:
                self.report(key, desktop, now)

    def activate_session_item(self, sender, reply, method):
        try:
            pid = self.peer('GetConnectionUnixProcessID', sender, '(u)')
        except GLib.Error:
            reply.return_value(GLib.Variant('(b)', (False,)))
            return
        desktop, session = self.identity(pid)
        entry = next(((key, value[2]) for key, value in self.sessions.items()
                      if desktop and session and value[:2] == (desktop, session)), None)
        if entry is None:
            reply.return_value(GLib.Variant('(b)', (False,)))
            return
        (owner, path), interface = entry

        def complete(connection, result, remaining=None):
            try:
                connection.call_finish(result)
                reply.return_value(GLib.Variant('(b)', (True,)))
            except GLib.Error as error:
                remote = Gio.DBusError.get_remote_error(error)
                if remaining and remote in ('org.freedesktop.DBus.Error.UnknownInterface',
                                            'org.freedesktop.DBus.Error.UnknownMethod'):
                    activate(remaining, None)
                else:
                    reply.return_value(GLib.Variant('(b)', (False,)))

        def activate(name, remaining):
            self.bus.call(owner, path, name, method, GLib.Variant('(ii)', (0, 0)),
                          None, Gio.DBusCallFlags.NO_AUTO_START, 600, None, complete, remaining)

        alternate = next(name for name in self.items if name != interface)
        activate(interface, alternate)

    def icon_burst(self, key, now):
        first, count = self.bursts.get(key, (now, 0))
        count = count + 1 if now - first <= 4 else 1
        self.bursts[key] = (now if count == 1 else first, count)
        return count == 3

    def changed(self, _bus, sender, path, _interface, signal, args):
        key = sender, path
        desktop = self.paths.get(key)
        if not self.enabled or not desktop:
            return
        now = time.monotonic()
        if signal == 'NewStatus':
            if args.unpack() != ('NeedsAttention',):
                return
        elif not self.icon_burst(key, now):
            return
        self.report(key, desktop, now)

    def report(self, key, desktop, now):
        if now - self.notified.get(key, float('-inf')) >= 20:
            self.notified[key] = now
            self.attention(desktop)


class MediaPlayers:
    interface = 'org.mpris.MediaPlayer2'
    path = '/org/mpris/MediaPlayer2'

    def __init__(self, bus):
        self.bus = bus

    def call(self, name, path, interface, method, args=None):
        return self.bus.call_sync(name, path, interface, method, args, None,
                                  Gio.DBusCallFlags.NO_AUTO_START, 500, None)

    def properties(self, name, interface):
        return self.call(name, self.path, 'org.freedesktop.DBus.Properties',
                         'GetAll', GLib.Variant('(s)', (interface,))).unpack()[0]

    def current(self):
        dbus = 'org.freedesktop.DBus'
        names, = self.call(dbus, '/org/freedesktop/DBus', dbus, 'ListNames').unpack()
        paused = None
        for name in sorted(names):
            if not name.startswith(self.interface + '.'):
                continue
            try:
                player = self.properties(name, self.interface + '.Player')
                status = player.get('PlaybackStatus')
                if status not in ('Playing', 'Paused'):
                    continue
                root = self.properties(name, self.interface)
            except GLib.Error:
                continue
            track = player.get('Metadata', {})
            controls = player.get('CanControl', False)
            state = {
                'name': name, 'app': root.get('Identity', name),
                'desktop': root.get('DesktopEntry', ''),
                'title': track.get('xesam:title', ''), 'artist': ', '.join(track.get('xesam:artist', [])),
                'album': track.get('xesam:album', ''), 'playing': status == 'Playing',
                'position_us': player.get('Position', -1), 'duration_us': track.get('mpris:length', -1),
                'artwork': track.get('mpris:artUrl', ''),
                'track': track.get('mpris:trackid', ''),
                'seek': controls and player.get('CanSeek', False),
                'play': controls and player.get('CanPlay', False),
                'pause': controls and player.get('CanPause', False),
                'previous': controls and player.get('CanGoPrevious', False),
                'next': controls and player.get('CanGoNext', False),
            }
            if state['playing']:
                return state
            if paused is None:
                paused = state
        return paused

class AppearanceSettings:
    path = '/org/freedesktop/portal/desktop'
    interface = 'org.freedesktop.impl.portal.Settings'
    namespace = 'org.freedesktop.appearance'
    key = 'color-scheme'

    def __init__(self, bus):
        self.bus = bus
        self.file = Gio.File.new_for_path('/opt/asl-x11/gtk/color-scheme')
        self.scheme = self.read_scheme()
        info = Gio.DBusNodeInfo.new_for_xml('''
        <node><interface name="org.freedesktop.impl.portal.Settings">
          <method name="ReadAll"><arg type="as" direction="in"/><arg type="a{sa{sv}}" direction="out"/></method>
          <method name="Read"><arg type="s" direction="in"/><arg type="s" direction="in"/><arg type="v" direction="out"/></method>
          <signal name="SettingChanged"><arg type="s"/><arg type="s"/><arg type="v"/></signal>
          <property name="version" type="u" access="read"/>
        </interface></node>''').interfaces[0]
        self.bus.register_object(self.path, info, self.call, self.property)
        self.owner = Gio.bus_own_name_on_connection(bus, 'org.freedesktop.impl.portal.desktop.asl',
                                                    Gio.BusNameOwnerFlags.NONE, None, None)
        self.monitor = self.file.monitor_file(Gio.FileMonitorFlags.WATCH_MOVES, None)
        self.monitor.connect('changed', self.changed)

    def read_scheme(self):
        try:
            _, contents, _ = self.file.load_contents(None)
        except GLib.Error:
            return 0
        return {b'prefer-dark': 1, b'prefer-light': 2}.get(contents.strip(), 0)

    def changed(self, *_):
        value = self.read_scheme()
        if value == self.scheme:
            return
        self.scheme = value
        self.bus.emit_signal(None, self.path, self.interface, 'SettingChanged',
                             GLib.Variant('(ssv)', (self.namespace, self.key, GLib.Variant('u', value))))

    def property(self, *_):
        return GLib.Variant('u', 1)

    def call(self, _bus, _sender, _path, _interface, method, params, invocation):
        scheme = GLib.Variant('u', self.read_scheme())
        if method == 'ReadAll':
            namespaces, = params.unpack()
            matches = not namespaces or any(
                not name or name == self.namespace or
                (name.endswith('*') and self.namespace.startswith(name[:-1]))
                for name in namespaces
            )
            data = {self.namespace: {self.key: scheme}} if matches else {}
            invocation.return_value(GLib.Variant('(a{sa{sv}})', (data,)))
        elif params.unpack() == (self.namespace, self.key):
            invocation.return_value(GLib.Variant('(v)', (scheme,)))
        else:
            invocation.return_dbus_error('org.freedesktop.portal.Error.NotFound', 'Setting not found')


service = Notifications()
tray = TrayAttention(service.bus, service.tray_attention)
appearance = AppearanceSettings(service.bus)
players = MediaPlayers(service.bus)
media_enabled = False

def poll_media():
    if media_enabled:
        send({"media": players.current()})
    return GLib.SOURCE_CONTINUE

loop = GLib.MainLoop()

pending = b""

def receive(fd, _condition):
    global pending, media_enabled
    chunk = os.read(fd, 65536)
    if not chunk:
        loop.quit()
        return GLib.SOURCE_REMOVE
    pending += chunk
    while b"\n" in pending:
        line, pending = pending.split(b"\n", 1)
        message = json.loads(line)
        if "enabled" in message:
            service.enabled = message["enabled"]
            if not service.enabled:
                service.actions.clear()
        elif "trayEnabled" in message:
            tray.enabled = message["trayEnabled"]
            tray.bursts.clear()
            tray.notified.clear()
        elif "mediaEnabled" in message:
            media_enabled = message["mediaEnabled"]
            poll_media()
        elif media_enabled and "player" in message:
            command = message["command"]
            args = None
            if command == "SetPosition":
                args = GLib.Variant("(ox)", (message["track"], message["position"]))
            try:
                players.call(message["player"], players.path, players.interface + ".Player", command, args)
                poll_media()
            except GLib.Error as error:
                print(error, file=sys.stderr)
        elif "action" in message:
            service.invoke(message["id"], message["action"])
    return GLib.SOURCE_CONTINUE

GLib.io_add_watch(sys.stdin.fileno(), GLib.PRIORITY_DEFAULT, GLib.IO_IN | GLib.IO_HUP, receive)
GLib.timeout_add_seconds(1, poll_media)
loop.run()
