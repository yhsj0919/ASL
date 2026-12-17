"""Audit a single FFmpeg transcode with ASL_VA_TRACE_SURFACE and ASL_VA_TRACE_RAW."""
import argparse
from collections import Counter
from statistics import median

parser = argparse.ArgumentParser()
parser.add_argument("trace")
parser.add_argument("--frames", type=int, required=True)
parser.add_argument("--loop-size", type=int)
args = parser.parse_args()

live = {}
leases = set()
rows = {}
pressure = Counter()
copies = []
peak = 0
with open(args.trace, errors="replace") as stream:
    for line in stream:
        if line.startswith("ASL RAW lease "):
            token = int(line.split("token=")[1])
            if token in leases:
                raise SystemExit("duplicate token: use one decoder per trace")
            leases.add(token)
        if not line.startswith("ASL VA ns="):
            continue
        data = dict(field.split("=", 1) for field in line.split()[2:])
        token = int(data["token"])
        key = data["pid"], data["surface"], token, data["gen"]
        event = data["event"]
        row = rows.setdefault(key, {})
        row[event] = int(data["ns"])
        if event == "ready":
            if token not in leases:
                copies.append(token)
                raw = [item for k, item in live.items() if k[2] in leases]
                pressure[len(raw), sum("encode-done" in item for item in raw)] += 1
            live[key] = row
            peak = max(peak, len(live))
        elif event in ("reuse-request", "detach-context", "destroy"):
            live.pop(key, None)

frames = [row for row in rows.values() if "ready" in row]
if len(frames) != args.frames or live or len(leases) + len(copies) != args.frames:
    raise SystemExit("incomplete or mixed lease trace")
for row in frames:
    if not row["ready"] <= row["encode-send"] <= row["encode-done"]:
        raise SystemExit("invalid encode order")
    if row.get("reuse-request", row["encode-done"]) < row["encode-done"]:
        raise SystemExit("surface reused before encoder completion")
print("direct", len(leases), "copy", len(copies), "peak surfaces", peak)
print("copy pressure (live raw, already encoded)", pressure)
if args.loop_size:
    print("copy position (one-based token)", Counter((t-1) % args.loop_size + 1 for t in copies))
for start, end in [("encode-send", "encode-done"), ("encode-done", "reuse-request"),
                   ("reuse-request", "release")]:
    times = [(r[end] - r[start]) / 1e6 for r in frames if start in r and end in r]
    if times:
        print(start, end, "samples", len(times), "median ms", round(median(times), 3))
