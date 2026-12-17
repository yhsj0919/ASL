"""Check BorrowEncode 4K120 output(s) with PyAV. Use --period 360 for live."""
import argparse
import hashlib
import math
from pathlib import Path

import av

parser = argparse.ArgumentParser()
parser.add_argument("source", type=Path)
parser.add_argument("outputs", nargs="+", type=Path)
parser.add_argument("--period", type=int, choices=(8, 360), default=8)
parser.add_argument("--order", choices=("cycle", "blocks", "permute", "blocks-idr"), default="cycle")
parser.add_argument("--frames", type=int, default=7200)
args = parser.parse_args()


if args.period != 8 and args.order != "cycle":
    parser.error("blocks and permute need an eight-image pool")


def source_index(i):
    if args.order == 'blocks-idr':
        return 0
    if args.order == "blocks":
        return i // 24 % 8
    if args.order == "permute":
        return (i * 3 + i // 8) % 8
    return i % args.period


def samples(path, reference=False):
    with av.open(str(path)) as container:
        container.streams.video[0].codec_context.thread_count = 6
        for i, frame in enumerate(container.decode(video=0)):
            if reference and i >= args.period:
                break
            if reference or i < 8 or i % 29 == 0 or i % 360 == 359 or i == args.frames-1:
                small = frame.reformat(width=320, height=180, format="yuv420p")
                yield i, [b"".join(memoryview(p)[r*p.line_size:r*p.line_size+p.width]
                                   for r in range(p.height)) for p in small.planes]


source = dict(samples(args.source, True))
known = set()
for path in args.outputs:
    digest = hashlib.sha256()
    count = 0
    with av.open(str(path)) as container:
        video = container.streams.video[0]
        if (video.codec_context.width, video.codec_context.height) != (3840, 2160):
            raise ValueError(f"{path}: not UHD")
        digest.update(video.codec_context.extradata or b"")
        for packet in container.demux(video=0):
            if not packet.size:
                continue
            if packet.pts is None or abs(float(packet.pts*packet.time_base)-count/120) >= 0.0001:
                raise ValueError(f"{path}: PTS at packet {count}")
            digest.update(bytes(packet))
            count += 1
    if count != args.frames:
        raise ValueError(f"{path}: got {count} packets")
    print(path, count, digest.hexdigest())
    if digest.digest() in known:
        continue
    mins = [math.inf]*3
    last = -1
    for last, planes in samples(path):
        for k, (actual, expected) in enumerate(zip(planes, source[source_index(last)])):
            mse = sum((a-b)**2 for a, b in zip(actual, expected))/len(actual)
            mins[k] = min(mins[k], 10*math.log10(65025/max(mse, 1e-9)))
    if last != count-1 or min(mins) <= 30:
        raise ValueError(f"{path}: last sampled frame {last}, PSNR {mins}")
    print("minimum sampled YUV PSNR", mins)
    known.add(digest.digest())
