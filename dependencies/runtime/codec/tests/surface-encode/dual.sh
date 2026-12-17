#!/usr/bin/env bash
set -eu
export ASL_VA_TRACE_SURFACE=1 ASL_VA_ENCODE_BORROW=1
ffmpeg -nostdin -v error -i /data/local/tmp/asl-surf60.mp4 -vf trim=end_frame=12,reverse -pix_fmt nv12 -frames:v 12 -f framecrc -y dual.sw
ffmpeg -nostdin -v error -hwaccel vaapi -hwaccel_device /dev/mali0 -hwaccel_output_format vaapi -i /data/local/tmp/asl-surf60.mp4 -filter_complex '[0:v]trim=end_frame=12,split=3[a][b][c];[c]reverse,hwdownload,format=nv12[d]' -map '[a]' -c:v h264_vaapi -profile:v high -bf 0 -b:v 40M -rc_mode CBR -y dual-avc.ts -map '[b]' -c:v hevc_vaapi -profile:v main -bf 0 -b:v 40M -rc_mode CBR -y dual-hevc.ts -map '[d]' -f framecrc -y dual.hw 2>dual.trace || { tail -8 dual.trace; exit 1; }
cmp dual.hw dual.sw
python3 - <<'PY'
from collections import defaultdict
events=defaultdict(list)
for line in open("dual.trace"):
    if not line.startswith("ASL VA ns="): continue
    d=dict(x.split("=",1) for x in line.split()[2:])
    if d["event"] in ("encode-done","readback"):
        events[tuple(d[k] for k in ("surface","gen","token","inode"))].append(d["event"])
assert len(events)==12 and all(v==["encode-done","encode-done","readback"] for v in events.values()),events
PY
for f in dual-avc.ts dual-hevc.ts; do
    frames=$(ffprobe -v error -count_frames -show_entries stream=nb_read_frames -of csv=p=0 "$f" | head -1)
    test "$frames" = 12
done
echo DONE
