"""Host-only application and window bridge. The desktop itself is never streamed."""
import json
import os
from pathlib import Path
import secrets
import select
import socket
import subprocess
import threading
import time
from Xlib import threaded
from alr_desktop import Applications, Clipboard, GLib
from alr_x11 import Windows
from alr_rfb import serve
from alr_integration import MediaPlayers, Notifications, serve_media

os.umask(0o077)


class Desktop:
    def __init__(self):
        self.processes = []
        self.windows = None
        self.apps = None
        self.clipboard = None
        self.env = None
        self.dpi = None
        self.directory = Path.home() / '.local/state/alr-windows'
        self.directory.mkdir(parents=True, exist_ok=True, mode=0o700)
        self.log = (self.directory / 'session.log').open('a')

    def start(self, width, height, dpi):
        if self.windows:
            if dpi != self.dpi:
                self.configure_density(dpi)
            return
        if not (1 <= width <= 8192 and 1 <= height <= 8192 and width * height <= 32000000 and 72 <= dpi <= 480):
            raise ValueError('Invalid display configuration')
        auth = self.directory / 'Xauthority'
        auth.touch(mode=0o600, exist_ok=True)
        self.env = dict(os.environ, DISPLAY=':1', XAUTHORITY=str(auth), LANG='zh_CN.UTF-8', LANGUAGE='zh_CN:zh',
                        XDG_CURRENT_DESKTOP='ALR', XCURSOR_THEME='whiteglass', XCURSOR_SIZE=str(round(24*dpi/96)),
                        XCURSOR_THEME_CORE='1', XCURSOR_RESIZED='1', QT_FONT_DPI=str(dpi))
        os.environ.update(self.env)
        subprocess.run(['xauth', '-f', str(auth)], text=True, check=True,
                       input=f'add :1 MIT-MAGIC-COOKIE-1 {secrets.token_hex(16)}\n')
        vnc_socket = self.directory / 'server.sock'
        vnc_socket.unlink(missing_ok=True)
        server = subprocess.Popen(['Xtigervnc', ':1', '-geometry', f'{width}x{height}', '-dpi', str(dpi),
                                   '-depth', '24', '-rfbport', '-1', '-rfbunixpath', str(vnc_socket),
                                   '-rfbunixmode', '0600', '-SecurityTypes', 'None', '-nolisten', 'tcp',
                                   '-auth', str(auth), '-rendernode', ''], env=self.env, stdout=self.log, stderr=self.log)
        self.processes.append(server)
        for _ in range(100):
            if server.poll() is not None:
                raise RuntimeError('X server exited; see ~/.local/state/alr-windows/session.log')
            if Path('/tmp/.X11-unix/X1').exists():
                break
            time.sleep(.05)
        else:
            raise TimeoutError('X server did not create its local socket')
        self.configure_density(dpi)
        config = self.directory / 'openbox.xml'
        config.write_text('<openbox_config xmlns="http://openbox.org/3.4/rc"><focus><focusNew>yes</focusNew></focus>'
                          '<applications><application class="*"><decor>no</decor></application></applications></openbox_config>')
        manager = subprocess.Popen(['openbox', '--config-file', str(config)], env=self.env, stdout=self.log, stderr=self.log)
        self.processes.append(manager)
        self.windows = Windows()
        for _ in range(100):
            if self.windows.root.get_full_property(self.windows.display.intern_atom('_NET_SUPPORTING_WM_CHECK'), 0):
                break
            time.sleep(.03)
        self.apps = Applications()
        self.clipboard = Clipboard()

    def configure_density(self, dpi):
        self.env.update(XCURSOR_SIZE=str(round(24*dpi/96)), QT_FONT_DPI=str(dpi))
        os.environ.update(self.env)
        subprocess.run(['xrandr', '--dpi', str(dpi)], env=self.env, check=True, stdout=self.log, stderr=self.log)
        # These are ordinary X resources, shared by toolkit clients on this display.
        resources = f'Xft.dpi: {dpi}\nXcursor.theme: whiteglass\nXcursor.size: {round(24*dpi/96)}\nXcursor.theme_core: true\n'
        for terminal in ('XTerm', 'UXTerm'):
            resources += (f'{terminal}.cursorTheme: whiteglass\n'
                          f'{terminal}*faceName: DejaVu Sans Mono\n'
                          f'{terminal}*faceNameDoublesize: WenQuanYi Micro Hei Mono\n'
                          f'{terminal}*faceSize: 14\n'
                          f'{terminal}*renderFont: true\n'
                          f'{terminal}*background: #101010\n'
                          f'{terminal}*foreground: #eaeaea\n')
        subprocess.run(['xrdb', '-merge'], input=resources, text=True, env=self.env, check=True)
        subprocess.run(['xsetroot', '-xcf', '/usr/share/icons/whiteglass/cursors/left_ptr', self.env['XCURSOR_SIZE']],
                       env=self.env, check=True)
        self.dpi = dpi

    def command(self, request):
        action = request['action']
        if action in ['applications', 'launch', 'open-shared-file']:
            self.start(int(request['width']), int(request['height']), int(request['dpi']))
        if action == 'applications':
            return {'applications': self.apps.list()}
        if action == 'launch':
            if request.get('reuse'):
                existing = self.apps.existing_window(request['app'], self.windows.list())
                if existing is not None:
                    return {'window': existing}
            self.apps.launch(request['app'], self.env, new_window=request.get('newWindow', False))
            return {}
        if action == 'open-shared-file':
            self.apps.open_shared_file(request['name'], self.env)
            return {}
        if action == 'windows':
            return {'windows': self.apps.identify_windows(self.windows.list()) if self.apps else []}
        if action == 'clipboard':
            if 'text' in request:
                self.clipboard.set_text(request['text'])
            return {'text': self.clipboard.text if self.clipboard else None}
        if action == 'notifications':
            player = media_players.current() if request.get('music') else None
            return {'events': notifications.take(request['enabled']), 'player': player}
        if action == 'media-control':
            media_players.control(request['player'], request['command'])
            return {}
        if action == 'media-artwork':
            return {'artwork': media_players.artwork(request['uri'])}
        if action == 'media-seek':
            media_players.seek(request['player'], request['track'], request['position_us'])
            return {}
        if action == 'notification-action':
            return {'handled': notifications.invoke(request['id'], request['key'])}
        if action == 'close':
            if self.windows:
                self.windows.close(int(request['window']))
            return {}
        raise ValueError('Unknown graphics command')


def listener(port):
    server = socket.socket(socket.AF_VSOCK, socket.SOCK_STREAM)
    server.bind((socket.VMADDR_CID_ANY, port))
    server.listen(8)
    return server


def read_request(connection, limit=4096, buffering=0):
    # Keep the following RFB handshake bytes on the socket.
    with connection.makefile('rb', buffering=buffering) as stream:
        data = stream.readline(limit + 1)
    if not data.endswith(b'\n') or len(data) > limit:
        raise ValueError('Missing or oversized request')
    return json.loads(data)


def frames(server):
    while True:
        connection, peer = server.accept()
        if peer[0] != socket.VMADDR_CID_HOST:
            connection.close()
            continue
        try:
            connection.settimeout(10)
            request = read_request(connection)
            xid = int(request['window'])
            connection.settimeout(None)
            threading.Thread(target=serve, args=(connection, xid), daemon=True).start()
        except (OSError, ValueError, KeyError, EOFError):
            connection.close()


control = listener(4060)
threading.Thread(target=frames, args=(listener(4061),), daemon=True).start()
threading.Thread(target=serve_media, args=(listener(4062),), daemon=True).start()
notifications = Notifications()
media_players = MediaPlayers(notifications.bus)
desktop = Desktop()
print('ALR_GRAPHICS_READY', flush=True)
while True:
    context = GLib.MainContext.default()
    while context.pending():
        context.iteration(False)
    if not select.select([control], [], [], .05)[0]:
        continue
    connection, peer = control.accept()
    with connection:
        if peer[0] != socket.VMADDR_CID_HOST:
            continue
        connection.settimeout(15)
        try:
            request = read_request(connection, 2 * 1024 * 1024, buffering=-1)
            result = {'ok': True, **desktop.command(request)}
        except (OSError, ValueError, KeyError, RuntimeError, EOFError, subprocess.SubprocessError, GLib.Error) as error:
            result = {'ok': False, 'error': str(error)}
        try:
            connection.sendall((json.dumps(result) + '\n').encode())
        except OSError:
            pass  # The owner may leave the screen while a request is running.
