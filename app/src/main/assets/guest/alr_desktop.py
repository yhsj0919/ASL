"""Installed application discovery and launching through GLib's desktop-entry implementation."""
import base64
import gi
import os
from pathlib import Path

gi.require_version('Gtk', '3.0')
from gi.repository import Gio, Gtk, Gdk, GLib


class Clipboard:
    def __init__(self):
        self.selection = Gtk.Clipboard.get(Gdk.SELECTION_CLIPBOARD)
        self.text = None
        self.generation = 0
        self.selection.connect('owner-change', self.owner_changed)
        self.owner_changed(self.selection)

    def owner_changed(self, selection, *_):
        self.generation += 1
        generation = self.generation
        def received(_, text):
            if generation == self.generation:
                self.text = text if text is not None and len(text.encode()) <= 256 * 1024 else None
        selection.request_text(received)

    def set_text(self, text):
        self.generation += 1
        self.text = text
        self.selection.set_text(text, -1)


class Applications:
    def __init__(self):
        if not Gtk.init_check([])[0]:
            raise RuntimeError('Cannot open the application display')
        self.entries = {}

    def list(self):
        self.entries = {app.get_id(): app for app in Gio.AppInfo.get_all()
                        if isinstance(app, Gio.DesktopAppInfo) and app.should_show()}
        theme = Gtk.IconTheme.get_default()
        result = []
        for app in self.entries.values():
            icon = None
            if app.get_icon() and theme:
                info = theme.lookup_by_gicon(app.get_icon(), 128, Gtk.IconLookupFlags.FORCE_SIZE)
                if info:
                    try:
                        image = info.load_icon()
                        ok, data = image.save_to_bufferv('png', [], [])
                        if ok:
                            icon = base64.b64encode(data).decode()
                    except GLib.Error:
                        pass  # Broken or unsupported icons do not hide an installed application.
            result.append({'id': app.get_id(), 'title': app.get_display_name(),
                           'description': app.get_description() or '', 'icon': icon})
        return sorted(result, key=lambda app: app['title'].casefold())

    def entry(self, app_id):
        if app_id not in self.entries:
            self.list()
        app = self.entries.get(app_id)
        if not app or not app.should_show():
            raise ValueError('Application is no longer installed or is hidden')
        return app

    def existing_window(self, app_id, windows):
        self.entry(app_id)
        return next((window['id'] for window in reversed(self.identify_windows(windows))
                     if window['desktopId'] == app_id and not window['popup'] and window.get('parentId') is None
                     and not window['dialog'] and not window['modal']), None)

    def identify_windows(self, windows):
        classes = {}
        for identifier, app in self.entries.items():
            wm_class = (app.get_string('StartupWMClass') or Path(app.get_executable()).name).casefold()
            if wm_class:
                classes.setdefault(wm_class, identifier)
        for window in windows:
            desktop_id = (window.get('appId') or '') + '.desktop'
            window['desktopId'] = desktop_id if desktop_id in self.entries else next(
                (classes[item.casefold()] for item in reversed(window['wmClass']) if item.casefold() in classes), None)
        return windows

    def open_shared_file(self, name, env):
        path = Path("/mnt/android") / name
        if name != path.name or not path.is_file() or path.is_symlink():
            raise ValueError("Shared file is unavailable")
        context = Gio.AppLaunchContext()
        for key, value in env.items():
            context.setenv(key, value)
        file = Gio.File.new_for_path(str(path))
        mime_type, _ = Gio.content_type_guess(name, None)
        app = Gio.AppInfo.get_default_for_type(mime_type, False)
        if app is None:
            if not self.entries:
                self.list()
            app = next((entry for entry in self.entries.values()
                        if mime_type in (entry.get_supported_types() or [])), None)
        if app is None:
            raise ValueError("Debian 没有安装支持此文件类型的应用")
        app.launch([file], context)

    def launch(self, app_id, env, new_window=False):
        app = self.entry(app_id)
        context = Gio.AppLaunchContext()
        for key, value in env.items():
            context.setenv(key, value)
        if new_window:
            for action in app.list_actions():
                if action.casefold().replace("-", "").replace("_", "") == "newwindow":
                    app.launch_action(action, context)
                    return
            if app_id == "org.xfce.mousepad.desktop":
                # Mousepad delegates ordinary launches to its running D-Bus instance.
                command = GLib.shell_quote(app.get_executable()) + " --disable-server"
                Gio.AppInfo.create_from_commandline(command, None, Gio.AppInfoCreateFlags.NONE).launch([], context)
                return
        app.launch([], context)
