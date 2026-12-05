"""Validate the ASL MediaCodec transport with a complete HEVC MP4 bitstream."""
import array
import fcntl
import json
import mmap
import os
import socket
import struct
import subprocess
import sys
import time
from fractions import Fraction

START_CODE = b"\0\0\0\1"


def unhex(dump):
    return bytes.fromhex(" ".join(line.split(": ", 1)[1].split("  ", 1)[0]
                                  for line in dump.splitlines() if ": " in line))


def read_mp4(path):
    probe = json.loads(subprocess.check_output([
        "ffprobe", "-v", "error", "-select_streams", "v:0", "-show_streams",
        "-show_packets", "-show_data", "-of", "json", path]))
    video = probe["streams"][0]
    config = unhex(video["extradata"])
    length_size = (config[21] & 3) + 1
    headers = bytearray()
    pos = 23
    for _ in range(config[22]):
        count = int.from_bytes(config[pos + 1:pos + 3], "big")
        pos += 3
        for _ in range(count):
            size = int.from_bytes(config[pos:pos + 2], "big")
            pos += 2
            headers += START_CODE + config[pos:pos + size]
            pos += size
    packets = []
    for packet in probe["packets"]:
        data = unhex(packet["data"])
        pos = 0
        unit = bytearray(headers if not packets else b"")
        while pos < len(data):
            size = int.from_bytes(data[pos:pos + length_size], "big")
            pos += length_size
            unit += START_CODE + data[pos:pos + size]
            pos += size
        pts = round(int(packet["pts"]) * Fraction(video["time_base"]) * 1_000_000)
        packets.append((pts, unit))
    return video, packets


def send_fd(channel, message, fd):
    channel.sendmsg([message], [(socket.SOL_SOCKET, socket.SCM_RIGHTS, array.array("i", [fd]))])


def decode(path, output):
    video, packets = read_mp4(path)
    width, height = video["width"], video["height"]
    p010 = video["pix_fmt"] == "yuv420p10le"
    stride = width * (2 if p010 else 1)
    frame_bytes = stride * height * 3 // 2
    allocation = bytearray(struct.pack("=QIIQ", frame_bytes, 0, os.O_RDWR | os.O_CLOEXEC, 0))
    with open("/dev/dma_heap/system", "rb") as heap:
        fcntl.ioctl(heap.fileno(), 0xc0184800, allocation, True)
    capture = struct.unpack("=QIIQ", allocation)[1]
    staging = os.memfd_create("asl-hevc-probe", os.MFD_CLOEXEC)
    capacity = max(len(unit) for _, unit in packets)
    os.ftruncate(staging, capacity)
    try:
        with socket.socket(socket.AF_UNIX, socket.SOCK_SEQPACKET) as channel, \
                mmap.mmap(capture, frame_bytes, access=mmap.ACCESS_READ) as pixels, \
                open(output, "wb") as decoded:
            channel.settimeout(5)
            channel.connect(os.environ["DD_VENC_SOCKET"])
            send_fd(channel, struct.pack("=8I", 6, 2 if p010 else 1, width, height,
                                         stride, height, 1, capacity), staging)
            assert struct.unpack("=IiI", channel.recv(12)) == (9, 0, 0)
            send_fd(channel, struct.pack("=3I", 7, 0, frame_bytes), capture)
            pts_out = []
            eos = False

            def exchange(message):
                channel.sendall(message)
                kind, status, flags, _, pts = struct.unpack("=IiIIq", channel.recv(24))
                assert kind == 14 and status >= 0, (kind, status, flags, pts)
                return status, flags, pts

            def receive():
                nonlocal eos
                _, flags, pts = exchange(struct.pack("=II", 11, 0))
                if flags & 1:
                    fcntl.ioctl(capture, 0x40086200, struct.pack("=Q", 1))
                    try:
                        decoded.write(pixels[:])
                    finally:
                        fcntl.ioctl(capture, 0x40086200, struct.pack("=Q", 5))
                    pts_out.append(pts)
                eos = bool(flags & 2)

            def run(packets_to_send, drain):
                deadline = time.monotonic() + 45
                for pts, unit in packets_to_send:
                    os.pwrite(staging, unit, 0)
                    request = struct.pack("=IIIIq", 10, 0, len(unit), 0, pts)
                    while exchange(request)[0] != 0:
                        assert time.monotonic() < deadline, "submission timed out"
                        receive()
                    receive()
                if drain:
                    while exchange(struct.pack("=I", 12))[0] != 0:
                        assert time.monotonic() < deadline, "drain submission timed out"
                        receive()
                    while not eos:
                        assert time.monotonic() < deadline, "EOS timed out"
                        receive()
                    assert pts_out == sorted(pts for pts, _ in packets_to_send), (
                        len(pts_out), len(packets_to_send))

            run(packets[:len(packets) // 2], drain=False)
            assert pts_out, "seek precondition: no decoded frames"
            assert exchange(struct.pack("=I", 13))[0] == 0
            pts_out.clear()
            decoded.seek(0)
            decoded.truncate()
            run(packets, drain=True)
            print(f"{path}: {len(pts_out)} frames after reset, ordered PTS and EOS, "
                  f"{'P010' if p010 else 'NV12'}")
    finally:
        os.close(capture)
        os.close(staging)


if __name__ == "__main__":
    decode(*sys.argv[1:])
