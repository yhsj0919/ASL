#!/usr/bin/env bash
# Compare both pixel planes and timestamps against the software decoder.
set -eu
if (( $# != 2 )); then
    echo "usage: $0 main8.mp4 main10.mp4" >&2
    exit 2
fi
av1=$(realpath "$1")
av110=$(realpath "$2")
work=$(mktemp -d)
echo "Validation logs in $work"
cd "$work"
for p in av1 av110;do
 fmt=nv12
 [ "$p" = av1 ] || fmt=p010le
 f=${!p}
 for op in once loop seek;do
  arg=()
  case "$op" in loop) arg=(-stream_loop 1);;seek) arg=(-ss 0.3);;esac
  for kind in sw hw;do
    opts=()
    filter=format=$fmt
    if [ "$kind" = hw ];then
      opts=(-hwaccel vaapi -hwaccel_device /dev/mali0 -hwaccel_output_format vaapi)
      filter=hwdownload,format=$fmt
    fi
    ASL_VA_TRACE_RAW=1 timeout 30 ffmpeg -nostdin -y -loglevel error "${opts[@]}" "${arg[@]}" -i "$f" -vf "$filter" -fps_mode passthrough -f framemd5 "$p.$op.$kind" 2>"$p.$op.$kind.log"
  done
  python3 - "$p.$op" <<'PY'
import sys
def read(k):return [s for s in open(sys.argv[1]+'.'+k) if not s.startswith('#') or s.startswith('#tb')]
a,b=read('hw'),read('sw')
print(sys.argv[1],len(a)-1,a==b,a[-1].strip())
assert a == b and len(a) > 1
if sys.argv[1].endswith('.loop'):
    with open(sys.argv[1].replace('.loop','.once.hw')) as f:
        assert len(a)-1 == 2*sum(not s.startswith('#') for s in f)
PY
 done
done
