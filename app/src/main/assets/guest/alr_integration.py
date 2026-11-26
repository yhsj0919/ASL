"""Guest endpoints for Android capture streams and desktop notifications."""

from collections import deque
from base64 import b64encode
import errno
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import select
import socket
import threading
import struct
import subprocess
import tempfile
import time

from gi.repository import GdkPixbuf, Gio, GLib


class PipeWireCamera:
    def __init__(self):
        self.server = None
        self.manager = None
        self.publisher = None
        self.subscriber = None

    def is_running(self):
        return (self.publisher is not None and self.publisher.poll() is None
                and self.subscriber is not None and self.subscriber.poll() is None)

    def stop(self):
        for process in (self.publisher, self.subscriber):
            if process is not None:
                process.terminate()
        for process in (self.publisher, self.subscriber):
            if process is not None:
                process.wait()
        self.publisher = None
        self.subscriber = None

    def publish(self):
        self.stop()
        runtime = os.environ['PIPEWIRE_RUNTIME_DIR']
        if self.server is None or self.server.poll() is not None:
            self.server = subprocess.Popen(['/usr/bin/pipewire'])
        for _ in range(30):
            if Path(runtime, 'pipewire-0').is_socket():
                break
            if self.server.poll() is not None:
                raise OSError('PipeWire exited during startup')
            time.sleep(.1)
        else:
            raise OSError('PipeWire socket unavailable')
        if self.manager is None or self.manager.poll() is not None:
            self.manager = subprocess.Popen(['/usr/bin/wireplumber'])
        self.publisher = subprocess.Popen([
            '/usr/bin/gst-launch-1.0', '-q', 'souphttpsrc',
            'location=http://127.0.0.1:8765/camera.mjpeg', 'is-live=true', 'do-timestamp=true',
            '!', 'multipartdemux', '!', 'image/jpeg,framerate=10/1',
            '!', 'jpegdec', '!', 'videoconvert', '!', 'video/x-raw,format=I420',
            '!', 'pipewiresink', 'mode=provide', 'sync=false', 'use-bufferpool=false',
            'stream-properties="properties,media.class=Video/Source,media.role=Camera,'
            r'node.name=asl_android_camera,node.description=\"Android Camera\""',
        ])
        # GStreamer 1.26 tears down this node when its last reader disconnects.
        # Firefox disconnects its preview reader before opening the actual camera.
        for _ in range(30):
            if self.publisher.poll() is not None:
                break
            try:
                objects = json.loads(subprocess.check_output(['/usr/bin/pw-dump'], timeout=1))
            except subprocess.SubprocessError:
                time.sleep(.1)
                continue
            if any(obj.get('info', {}).get('props', {}).get('node.name') == 'asl_android_camera'
                   for obj in objects):
                self.subscriber = subprocess.Popen([
                    '/usr/bin/gst-launch-1.0', '-q', 'pipewiresrc', 'target-object=asl_android_camera',
                    '!', 'video/x-raw,format=I420,framerate=10/1', '!', 'fakesink',
                    'sync=false', 'async=false',
                ], stdout=subprocess.DEVNULL)
                return
            time.sleep(.1)
        self.stop()
        raise OSError('PipeWire camera node did not appear')


def stream_playback(connection):
    sink = 'asl_android_output'
    module = None
    recorder = None
    previous = None

    def pulse(*args):
        return subprocess.check_output(['/usr/bin/pactl', *args], text=True, timeout=5).strip()

    with connection:
        try:
            subprocess.run(['/usr/bin/pulseaudio', '--start', '--exit-idle-time=-1'],
                           check=True, timeout=5)
            previous = pulse('get-default-sink')
            module = pulse('load-module', 'module-null-sink', f'sink_name={sink}',
                           'sink_properties=device.description=Android', 'format=s16le',
                           'rate=48000', 'channels=2')
            pulse('set-default-sink', sink)
            recorder = subprocess.Popen([
                '/usr/bin/parec', '--raw', f'--device={sink}.monitor',
                '--format=s16le', '--rate=48000', '--channels=2', '--latency-msec=40',
            ], stdout=subprocess.PIPE)
            connection.sendall(b'K')
            while True:
                readable, _, _ = select.select([connection, recorder.stdout], [], [])
                if connection in readable:
                    break
                chunk = os.read(recorder.stdout.fileno(), 4096)
                if not chunk:
                    break
                connection.sendall(chunk)
        except (BrokenPipeError, ConnectionResetError):
            pass
        except (OSError, subprocess.SubprocessError) as error:
            print(f'ASL audio playback unavailable: {error}', flush=True)
        finally:
            if recorder is not None:
                recorder.terminate()
                recorder.wait()
                recorder.stdout.close()
            if module is not None:
                try:
                    if previous and pulse('get-default-sink') == sink:
                        # auto_null is recreated by PulseAudio when the last real sink disappears.
                        if previous != 'auto_null':
                            pulse('set-default-sink', previous)
                except subprocess.SubprocessError:
                    pass
                finally:
                    try:
                        pulse('unload-module', module)
                    except (OSError, subprocess.SubprocessError) as error:
                        print(f'ASL audio output cleanup failed: {error}', flush=True)


def receive_microphone(connection, directory):
    # PulseAudio owns its FIFO; keep the existing raw stream available for diagnostics.
    writers = {}
    paths = [directory / 'microphone.pcm']
    module = None
    with connection, tempfile.TemporaryDirectory(prefix='pulse-', dir=directory) as temporary:
        path = Path(temporary) / 'input'
        try:
            subprocess.run(['/usr/bin/pulseaudio', '--start', '--exit-idle-time=-1'],
                           check=True, timeout=5)
            module = subprocess.check_output([
                '/usr/bin/pactl', 'load-module', 'module-pipe-source', f'file={path}',
                'source_name=asl_android_mic', 'source_properties="device.description=\'Android 麦克风\'"',
                'format=s16le', 'rate=48000', 'channels=1',
            ], text=True, timeout=5).strip()
            paths.append(path)
        except (OSError, subprocess.SubprocessError) as error:
            print(f'ASL microphone source unavailable: {error}', flush=True)

        try:
            pending = b''
            while chunk := connection.recv(4096):
                data = pending + chunk
                size = len(data) & ~1
                pending = data[size:]
                if not size:
                    continue
                for output in paths:
                    try:
                        if output not in writers:
                            writers[output] = os.open(output, os.O_WRONLY | os.O_NONBLOCK)
                        os.write(writers[output], data[:size])
                    except OSError as error:
                        if error.errno == errno.EPIPE:
                            os.close(writers.pop(output))
                        elif error.errno not in (errno.ENXIO, errno.EAGAIN):
                            raise
        except OSError:
            pass
        finally:
            for writer in writers.values():
                os.close(writer)
            if module is not None:
                try:
                    subprocess.run(['/usr/bin/pactl', 'unload-module', module], timeout=5, check=True)
                except (OSError, subprocess.SubprocessError) as error:
                    print(f'ASL microphone source cleanup failed: {error}', flush=True)


def serve_media(listener):
    directory = Path(f'/dev/shm/alr-{os.getuid()}')
    directory.mkdir(mode=0o700, exist_ok=True)
    latest = directory / 'camera.jpg'
    latest.unlink(missing_ok=True)
    raw_microphone = directory / 'microphone.pcm'
    if not raw_microphone.exists():
        os.mkfifo(raw_microphone, 0o600)
    microphone_lock = threading.Lock()
    playback_lock = threading.Lock()
    camera_lock = threading.Lock()
    pipewire_camera = PipeWireCamera()

    def microphone(connection):
        with microphone_lock:
            receive_microphone(connection, directory)

    def playback(connection):
        with playback_lock:
            stream_playback(connection)

    class Preview(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def do_GET(self):
            if self.path != '/camera.mjpeg' or not latest.exists():
                self.send_error(404)
                return
            self.connection.settimeout(3)
            self.send_response(200)
            self.send_header('Cache-Control', 'no-store')
            self.send_header('Content-Type', 'multipart/x-mixed-replace; boundary=alr')
            self.end_headers()
            previous = 0
            try:
                while latest.exists():
                    stamp = latest.stat().st_mtime_ns
                    if stamp != previous:
                        frame = latest.read_bytes()
                        self.wfile.write(b'--alr\r\nContent-Type: image/jpeg\r\n' +
                                         f'Content-Length: {len(frame)}\r\n\r\n'.encode() + frame + b'\r\n')
                        previous = stamp
                    time.sleep(.1)
            except OSError:
                pass

    try:
        preview = ThreadingHTTPServer(('127.0.0.1', 8765), Preview)
        threading.Thread(target=preview.serve_forever, daemon=True).start()
    except OSError as error:
        print(f'ALR camera preview: {error}', flush=True)

    def receive_camera(connection):
        path = latest
        temporary = directory / 'camera.tmp'
        retry_publish_at = 0
        with camera_lock, connection, connection.makefile('rb') as stream:
            try:
                while header := stream.read(4):
                    if len(header) != 4:
                        break
                    size, = struct.unpack('>I', header)
                    if not 1 <= size <= 2 * 1024 * 1024:
                        break
                    frame = stream.read(size)
                    if len(frame) != size:
                        break
                    temporary.write_bytes(frame)
                    temporary.replace(path)
                    if not pipewire_camera.is_running() and time.monotonic() >= retry_publish_at:
                        # Trixie can stop the GStreamer publisher when its last client disconnects.
                        retry_publish_at = time.monotonic() + 1
                        try:
                            pipewire_camera.publish()
                        except OSError as error:
                            print(f'ASL PipeWire camera unavailable: {error}', flush=True)
                            retry_publish_at = float('inf')
            except OSError:
                pass
            finally:
                pipewire_camera.stop()
                temporary.unlink(missing_ok=True)
                path.unlink(missing_ok=True)

    while True:
        connection, peer = listener.accept()
        if peer[0] != socket.VMADDR_CID_HOST:
            connection.close()
            continue
        connection.settimeout(3)
        try:
            source = connection.recv(1)
        except OSError:
            source = None
        if source == b'M':
            connection.settimeout(None)
            threading.Thread(target=microphone, args=(connection,), daemon=True).start()
        elif source == b'C':
            connection.settimeout(None)
            threading.Thread(target=receive_camera, args=(connection,), daemon=True).start()
        elif source == b'P':
            threading.Thread(target=playback, args=(connection,), daemon=True).start()
        else:
            connection.close()


class Notifications:
    def __init__(self):
        self.pending = deque(maxlen=32)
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
                self.pending.append({'id': identifier, 'app': app[:120], 'title': title[:200],
                                     'body': body[:2048], 'desktop': hints.get('desktop-entry', ''),
                                     'urgency': hints.get('urgency', 1), 'progress': hints.get('value', -1),
                                     'timeout': timeout,
                                     'actions': [{'key': key, 'label': label[:64]} for key, label in entries]})
            invocation.return_value(GLib.Variant('(u)', (identifier,)))
        elif method == 'CloseNotification':
            identifier, = params.unpack()
            self.actions.pop(identifier, None)
            if self.enabled:
                self.pending.append({'id': identifier, 'close': True})
            invocation.return_value(None)
        elif method == 'GetCapabilities':
            invocation.return_value(GLib.Variant('(as)', (['body', 'actions'],)))
        elif method == 'GetServerInformation':
            invocation.return_value(GLib.Variant('(ssss)', ('ALR', 'ALR', '1', '1.2')))

    def take(self, enabled):
        self.enabled = enabled
        events = list(self.pending) if enabled else []
        self.pending.clear()
        if not enabled:
            self.actions.clear()
        return events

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

    def artwork(self, uri):
        if not uri.startswith('file://'):
            return None
        filename = Gio.File.new_for_uri(uri).get_path()
        if not filename:
            return None
        path = Path(filename)
        if not path.is_file() or path.stat().st_size > 8 * 1024 * 1024:
            return None
        try:
            picture = GdkPixbuf.Pixbuf.new_from_file_at_scale(str(path), 256, 256, True)
            _, encoded = picture.save_to_bufferv('png', [], [])
            return b64encode(encoded).decode('ascii')
        except GLib.Error:
            return None

    def control(self, name, command):
        if not name.startswith(self.interface + '.') or command not in ('Play', 'Pause', 'Previous', 'Next'):
            raise ValueError('Invalid MPRIS command')
        self.call(name, self.path, self.interface + '.Player', command)

    def seek(self, name, track, position):
        if not name.startswith(self.interface + '.') or not GLib.Variant.is_object_path(track) or position < 0:
            raise ValueError('Invalid MPRIS position')
        self.call(name, self.path, self.interface + '.Player', 'SetPosition',
                  GLib.Variant('(ox)', (track, position)))
