import gi

gi.require_version("Gtk", "3.0")
from gi.repository import Gdk, Gtk

Gdk.set_allowed_backends("x11")
window = Gtk.Window(title="ASL X11 窗口测试")
window.set_default_size(640, 480)
window.connect("destroy", Gtk.main_quit)

content = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
content.set_border_width(16)
content.pack_start(Gtk.Label(label="ASL 独立 X11 窗口"), True, True, 0)
close = Gtk.Button(label="关闭")
close.connect("clicked", lambda button: window.close())
content.pack_end(close, False, False, 0)
window.add(content)
window.show_all()
Gtk.main()
