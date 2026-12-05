import os
import socket
import sys

try:
    with socket.socket(socket.AF_UNIX) as camera:
        camera.settimeout(5)
        camera.connect("\0" + os.environ["ASL_CAMERA_SOCKET"])
        while data := camera.recv(65536):
            sys.stdout.buffer.write(data)
            sys.stdout.buffer.flush()
except BrokenPipeError:
    pass
except OSError as error:
    sys.exit(f"ASL camera: {error}")
