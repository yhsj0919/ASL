"""Track real consumers of the ASL PipeWire source, excluding its keepalive."""
import json
from pathlib import Path
import subprocess
import sys
import time

marker = Path(sys.argv[1])
while True:
    requested = False
    try:
        data = json.loads(subprocess.check_output(["pw-dump"], timeout=1))
        nodes = {
            item["id"]: item.get("info", {}).get("props", {})
            for item in data if item["type"] == "PipeWire:Interface:Node"
        }
        cameras = {key for key, value in nodes.items() if value.get("node.name") == "asl_camera"}
        for item in data:
            if item["type"] != "PipeWire:Interface:Link":
                continue
            link = item.get("info", {})
            target = nodes.get(link.get("input-node-id"))
            if (link.get("output-node-id") in cameras and target is not None
                    and link.get("state") == "active"
                    and target.get("node.name") != "asl_camera_keepalive"):
                requested = True
                break
    except (OSError, subprocess.SubprocessError, ValueError):
        pass
    if requested:
        marker.touch()
    else:
        marker.unlink(missing_ok=True)
    time.sleep(0.5)
