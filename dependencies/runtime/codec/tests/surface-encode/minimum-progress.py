"""Estimate five-second throughput from grep -H output of FFmpeg -progress files."""
from bisect import bisect_left, bisect_right
import re
import sys
import argparse
from collections import defaultdict

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--skip-first", type=int, default=0, help="exclude windows starting before this many seconds")
args = parser.parse_args()
if args.skip_first < 0:
    parser.error("--skip-first must be nonnegative")

samples = defaultdict(list)
for line in sys.stdin:
    match = re.fullmatch(r"(.+):(?:frame|fps|progress)=.*", line.rstrip())
    if match:
        samples[match[1]].append(line.rstrip()[len(match[1])+1:])
if not samples:
    raise SystemExit("no FFmpeg progress")
for name, lines in samples.items():
    if lines[-1] != "progress=end":
        raise SystemExit(f"{name}: incomplete")
    points = [(0, 0)]
    for frame, fps in re.findall(r"frame=(\d+)\nfps=([\d.]+)", "\n".join(lines)):
        if float(fps) > 0:
            points.append((int(frame) / float(fps), int(frame)))
    # Cumulative fps is rounded by FFmpeg. Exclude short final windows.
    times = [t for t, _ in points]
    if times != sorted(times):
        raise SystemExit(f"{name}: non-monotonic progress")
    windows = []
    for start, first in points:
        if start < args.skip_first:
            continue
        lo = bisect_left(times, start + 4.95)
        hi = bisect_right(times, start + 5.05)
        for end, last in points[lo:hi]:
            windows.append(((last - first) / (end - start), start))
    if not windows:
        raise SystemExit(f"{name}: no five-second samples")
    rate, start = min(windows)
    print(f"{name}: ~{rate:.2f} fps at {start:.2f}s ({len(windows)} windows)")
