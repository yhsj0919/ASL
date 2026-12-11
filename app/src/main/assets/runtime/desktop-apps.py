import json
import os
import socket
from pathlib import Path

import gi

gi.require_version('Gtk', '3.0')
from gi.repository import Gio, GLib, Gtk


def focus_existing(app_id):
    address = os.environ.get('ASL_OPEN_SOCKET')
    if not address or not app_id:
        return False
    try:
        with socket.socket(socket.AF_UNIX) as connection:
            connection.settimeout(0.5)
            connection.connect('\0' + address)
            request = {'action': 'focus-existing', 'id': app_id}
            connection.sendall(json.dumps(request).encode() + b'\n')
            return connection.recv(1) == b'\x01'
    except OSError:
        return False

def activate(_app):
    window = Gtk.ApplicationWindow(application=application, title='Linux 应用')
    display = window.get_display()
    monitor = display.get_primary_monitor() or display.get_monitor(0)
    workarea = monitor.get_workarea()
    scale = int(os.environ.get('ASL_X11_DPI', '96')) / (96 * monitor.get_scale_factor())

    def scaled(value):
        return max(1, round(value * scale))

    window.set_default_size(min(scaled(460), workarea.width * 4 // 5),
                            min(scaled(520), workarea.height * 4 // 5))
    content = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=scaled(8), margin=scaled(12))
    window.add(content)
    search = Gtk.SearchEntry(placeholder_text='搜索应用')
    content.pack_start(search, False, False, 0)
    scroll = Gtk.ScrolledWindow()
    content.pack_start(scroll, True, True, 0)
    entries = Gtk.ListBox()
    scroll.add(entries)

    def launch(_list, row):
        if focus_existing(row.app_info.get_id()):
            window.close()
            return
        try:
            app_id = row.app_info.get_id()
            context = Gio.AppLaunchContext()
            if app_id:
                context.setenv('ASL_DESKTOP_LAUNCH_ID', app_id)

                def record_launch(_context, _info, details):
                    if details is None:
                        return
                    pid = details.lookup_value('pid', None)
                    if pid is not None and pid.unpack() > 0:
                        state = Path(os.environ['XDG_RUNTIME_DIR']) / 'desktop-apps'
                        state.mkdir(mode=0o700, exist_ok=True)
                        (state / str(pid.unpack())).write_text(app_id, encoding='utf-8')

                context.connect('launched', record_launch)
            row.app_info.launch([], context)
        except GLib.Error as error:
            dialog = Gtk.MessageDialog(transient_for=window, modal=True,
                                       message_type=Gtk.MessageType.ERROR,
                                       buttons=Gtk.ButtonsType.CLOSE,
                                       text=str(error))
            dialog.run()
            dialog.destroy()
        else:
            window.close()

    for info in sorted(Gio.AppInfo.get_all(), key=lambda item: item.get_display_name().casefold()):
        if not info.should_show():
            continue
        row = Gtk.ListBoxRow()
        row.app_info = info
        item = Gtk.Box(spacing=scaled(10), margin=scaled(6))
        if info.get_icon():
            icon = Gtk.Image.new_from_gicon(info.get_icon(), Gtk.IconSize.DND)
            icon.set_pixel_size(scaled(24))
            item.pack_start(icon, False, False, 0)
        item.pack_start(Gtk.Label(label=info.get_display_name(), xalign=0), True, True, 0)
        row.add(item)
        entries.add(row)

    entries.set_filter_func(lambda row: search.get_text().casefold() in
                            row.app_info.get_display_name().casefold())
    search.connect('search-changed', lambda *_: entries.invalidate_filter())
    entries.connect('row-activated', launch)
    window.show_all()
    first_row = entries.get_row_at_index(0)
    if first_row is not None:
        first_row.grab_focus()


application = Gtk.Application(application_id='org.asl.DesktopApps',
                              flags=Gio.ApplicationFlags.NON_UNIQUE)
application.connect('activate', activate)
application.run()
