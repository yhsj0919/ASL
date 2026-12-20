import json
import os
import socket
import subprocess
import sys
from pathlib import Path
from urllib.parse import urlsplit

application = "" if sys.argv[1] == "-" else bytes.fromhex(sys.argv[1]).decode()
target = sys.argv[2]
if target.startswith("/"):
    target = Path(target).as_uri()

if not application:
    scheme = urlsplit(target).scheme.lower()
    # Look up the Linux preference without the ASL-specific relay association.
    environment = dict(os.environ, XDG_CURRENT_DESKTOP="")
    result = subprocess.run(
        ["/usr/bin/xdg-mime", "query", "default", f"x-scheme-handler/{scheme}"],
        env=environment, stdout=subprocess.PIPE, text=True, check=False,
    )
    application = result.stdout.strip()
    if application.startswith("asl-open-"):
        application = ""

with socket.socket(socket.AF_UNIX) as connection:
    connection.connect("\0" + os.environ["ASL_OPEN_SOCKET"])
    connection.sendall(json.dumps({"id": application, "target": target}).encode() + b"\n")
