#!/usr/bin/env bash
set -eu

mode=${1:-copy}
case "$mode" in
  copy) export ASL_VA_ENCODE_SURFACE=0 ;;
  va) unset ASL_VA_ENCODE_SURFACE ;;
  *) exit 2 ;;
esac
for p in high main main10;do
src=/data/local/tmp/asl-surf60; codec=hevc
[ "$p" = high ] && codec=h264
[ "$p" = main10 ] && src=$src-ten
echo starting-$p
ffmpeg -nostats -v info -benchmark -nostdin -hwaccel vaapi -hwaccel_device /dev/mali0 -hwaccel_output_format vaapi -i "$src.mp4" -an -c:v ${codec}_vaapi -profile:v $p -bf 0 -g 60 -b:v 40M -rc_mode CBR -fps_mode passthrough -y /data/local/tmp/asl-surf60-$mode-$p.ts >$mode-$p.log 2>&1

tail -5 $mode-$p.log
sleep 1
done
