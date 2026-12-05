import json
import os
import socket
import sys
from pathlib import Path

application = bytes.fromhex(sys.argv[1]).decode()
target = sys.argv[2]
if target.startswith("/"):
    target = Path(target).as_uri()

with socket.socket(socket.AF_UNIX) as connection:
    connection.connect("\0" + os.environ["ASL_OPEN_SOCKET"])
    connection.sendall(json.dumps({"id": application, "target": target}).encode() + b"\n")
