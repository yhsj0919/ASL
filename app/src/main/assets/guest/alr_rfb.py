"""Small private RFB 3.8 server for one Composite window, not the desktop framebuffer."""
import struct
import time
from Xlib import error
from alr_x11 import WindowSurface

FORMAT = struct.pack('>BBBBHHHBBBxxx', 32, 24, 0, 1, 255, 255, 255, 16, 8, 0)


def read_exact(connection, count):
    data = bytearray()
    while len(data) < count:
        part = connection.recv(count - len(data))
        if not part:
            raise EOFError('Viewer disconnected')
        data.extend(part)
    return bytes(data)


def rectangle(x, y, width, height, encoding):
    return struct.pack('>HHHHi', x, y, width, height, encoding)


def serve(connection, xid):
    surface = None
    try:
        surface = WindowSurface(xid)
        size, _, _ = surface.frame()
        connection.sendall(b'RFB 003.008\n')
        if read_exact(connection, 12) != b'RFB 003.008\n':
            raise ValueError('Unsupported RFB version')
        connection.sendall(b'\x01\x01')
        if read_exact(connection, 1) != b'\x01':
            raise ValueError('Private transport requires None security')
        connection.sendall(struct.pack('>I', 0))
        read_exact(connection, 1)
        name = b'ALR Linux window'
        connection.sendall(struct.pack('>HH', *size) + FORMAT + struct.pack('>I', len(name)) + name)
        encodings = {0}
        cursor_state = None
        while True:
            kind = read_exact(connection, 1)[0]
            if kind == 0:
                data = read_exact(connection, 19)
                if data[3:] != FORMAT:
                    raise ValueError('Unsupported pixel format')
            elif kind == 2:
                _, count = struct.unpack('>BH', read_exact(connection, 3))
                if count > 64:
                    raise ValueError('Too many encodings')
                encodings = set(struct.unpack('>' + 'i' * count, read_exact(connection, 4 * count)))
            elif kind == 3:
                request = read_exact(connection, 9)
                time.sleep(.04)
                size, resized, pixels = surface.frame(full=request[0] == 0)
                rectangles = []
                if resized:
                    rectangles.append(rectangle(0, 0, *size, -223))
                if pixels is not None:
                    rectangles.append(rectangle(0, 0, *size, 0) + pixels)
                if -239 in encodings:
                    x, y, width, height, hot_x, hot_y, serial, argb = surface.cursor.image()
                    origin = surface.root.translate_coords(surface.window, 0, 0)
                    x, y = x - origin.x, y - origin.y
                    inside = 0 <= x < size[0] and 0 <= y < size[1]
                    state = (serial, inside)
                    if state != cursor_state and not inside:
                        rectangles.append(rectangle(0, 0, 0, 0, -239))
                    elif state != cursor_state:
                        color = b''.join(struct.pack('<I', pixel & 0xffffffff) for pixel in argb)
                        stride = (width + 7) // 8
                        mask = bytearray(stride * height)
                        for index, pixel in enumerate(argb):
                            if pixel >> 24 >= 128:
                                row, col = divmod(index, width)
                                mask[row * stride + col // 8] |= 128 >> (col % 8)
                        rectangles.append(rectangle(hot_x, hot_y, width, height, -239) + color + mask)
                    cursor_state = state
                    if inside and -232 in encodings:
                        rectangles.append(rectangle(x, y, 0, 0, -232))
                connection.sendall(struct.pack('>BBH', 0, 0, len(rectangles)))
                for data in rectangles:
                    connection.sendall(data)
            elif kind == 4:
                down, symbol = struct.unpack('>BxxI', read_exact(connection, 7))
                surface.key(symbol, bool(down))
            elif kind == 5:
                buttons, x, y = struct.unpack('>BHH', read_exact(connection, 5))
                surface.pointer(x, y, buttons)
            elif kind == 6:
                count = struct.unpack('>xxxI', read_exact(connection, 7))[0]
                if count > 1048576:
                    raise ValueError('Clipboard payload is too large')
                read_exact(connection, count)
            elif kind == 251:
                _, width, height, screens, _ = struct.unpack('>BHHBB', read_exact(connection, 7))
                if screens != 1:
                    raise ValueError('Only one screen per window is supported')
                read_exact(connection, 16)
                surface.resize(width, height)
            else:
                raise ValueError(f'Unsupported RFB message {kind}')
    except (OSError, EOFError, error.XError):
        pass  # Destroying a window or disconnecting the viewer ends only this stream.
    finally:
        if surface:
            surface.close()
        connection.close()
