"""Check one isolated FFmpeg AHB transcode series against a validated bitstream."""
import argparse
import re
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("report", type=Path)
parser.add_argument("trace", type=Path)
parser.add_argument("--sha256", required=True, help="reference TS already checked for pixels and PTS")
parser.add_argument("--frames", type=int, required=True)
args = parser.parse_args()
report = args.report.read_text()
trace = args.trace.read_text()
outputs = re.findall(r"^([a-f0-9]{64})  (.+\.ts)$", report, re.M)
metrics = re.findall(r"bench: utime=([\d.]+)s stime=([\d.]+)s rtime=([\d.]+)s\s+bench: maxrss=(\d+)KiB", report)
returns = re.findall(r"VA AHB returned=(\d+) staged=(\d+)", trace)
decoded = re.findall(r"NV12 output summary direct=(\d+) transferred=(\d+) held=(\d+)", trace)
if not outputs or not len(outputs) == len(metrics) == len(returns) == len(decoded):
    raise SystemExit("incomplete or mixed session logs")
for (digest, name), times, counts, layout in zip(outputs, metrics, returns, decoded):
    user, system, elapsed, rss = map(float, times)
    returned, staged = map(int, counts)
    direct, copied, held = map(int, layout)
    if digest != args.sha256 or returned != args.frames or held or copied != staged or direct + staged != returned:
        raise SystemExit(f"{name}: reference or lease mismatch")
    print(f"{name}: {returned/elapsed:.2f} fps, {direct/returned:.2%} direct, "
          f"CPU {100*(user+system)/elapsed:.2f}%, peak {rss/1024:.2f} MiB")
