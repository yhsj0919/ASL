"""Check an Android playback recording for abrupt A-B-A image reversals."""
import argparse
import subprocess


THUMBNAIL_WIDTH = 80
THUMBNAIL_HEIGHT = 44
FRAME_BYTES = THUMBNAIL_WIDTH * THUMBNAIL_HEIGHT


def difference(left, right):
    return sum(abs(a - b) for a, b in zip(left, right)) / FRAME_BYTES


def inspect_recording(ffmpeg, recording, crop):
    command = [
        ffmpeg, "-v", "error", "-i", recording,
        "-vf", f"crop={crop},scale={THUMBNAIL_WIDTH}:{THUMBNAIL_HEIGHT},format=gray,setpts=N",
        "-fps_mode", "passthrough", "-enc_time_base", "filter", "-an", "-f", "rawvideo", "-",
    ]
    frame_count = 0
    changed_frames = 0
    changes = []
    reversals = []
    with subprocess.Popen(command, stdout=subprocess.PIPE) as decoder:
        while pixels := decoder.stdout.read(FRAME_BYTES):
            if len(pixels) != FRAME_BYTES:
                raise ValueError("Truncated grayscale video frame")
            frame_count += 1
            if changes and difference(changes[-1][1], pixels) <= 0.6:
                continue
            changed_frames += 1
            changes.append((frame_count - 1, pixels))
            if len(changes) < 3:
                continue
            (a_index, a), (b_index, b), (c_index, c) = changes
            edge = min(difference(a, b), difference(b, c))
            if edge > 5 and difference(a, c) < min(3, edge * 0.4):
                reversals.append((a_index, b_index, c_index, round(edge, 2)))
            changes.pop(0)
        if decoder.wait():
            raise RuntimeError("FFmpeg could not read the recording")
    return frame_count, changed_frames, reversals


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("recording")
    parser.add_argument("--crop", required=True, help="Video area in FFmpeg width:height:x:y form")
    parser.add_argument("--ffmpeg", default="ffmpeg")
    args = parser.parse_args()
    frame_count, changed_frames, reversals = inspect_recording(args.ffmpeg, args.recording, args.crop)
    print(f"{frame_count} recorded frames, {changed_frames} changed frames, {len(reversals)} reversal candidates")
    for first, middle, last, edge in reversals:
        print(f"{first}, {middle}, {last}: luma change {edge}")
    if changed_frames < 3:
        return 2
    return int(bool(reversals))


if __name__ == "__main__":
    raise SystemExit(main())
