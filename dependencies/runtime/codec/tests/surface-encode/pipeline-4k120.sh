#!/usr/bin/env bash
# Run in a scratch directory on the tablet. Input is 360 frames at 120 fps.
set -eu
export ASL_VA_ENCODE_BORROW=1
for mode in 1 0;do
export ASL_VA_ENCODE_ASYNC=$mode
echo "start $mode $(date +%s.%N)"
ffmpeg -nostats -v info -stream_loop 9 -nostdin -benchmark -hwaccel vaapi -hwaccel_device /dev/mali0 -hwaccel_output_format vaapi -i /data/local/tmp/asl-3840x2160.mp4 -frames:v 3600 -an -c:v h264_vaapi -profile:v high -bf 0 -g 120 -b:v 40M -rc_mode CBR -fps_mode passthrough -y run$mode.ts >run$mode.log 2>&1 || { tail -8 run$mode.log; exit 1; }
tail -4 run$mode.log
echo "stop $mode $(date +%s.%N)"
sleep 2
done
echo TIMED
src=/data/local/tmp/asl-3840x2160.mp4
for m in 1 0; do
f=run$m.ts
ffprobe -v error -select_streams v:0 -show_entries stream=profile,width,height,time_base,pix_fmt,color_space:packet=pts,size -of json "$f" >probe.json
python3 - <<'PY'
import json
from fractions import Fraction
d=json.load(open("probe.json"))
s=d['streams'][0]
p=d['packets']
a=[int(i['pts']) for i in p]
print(s,len(a),sum(int(i['size']) for i in p)*8/30e6,'Mb/s')
assert s.get("color_space")=="bt709"
assert len(a)==3600 and s["width"]==3840 and s["height"]==2160 and s["pix_fmt"]=="yuv420p"
err=max(abs((t-a[0])*Fraction(s['time_base'])-Fraction(i,120)) for i,t in enumerate(a))
print('max PTS error',float(err))
assert err<=Fraction(1,90000)
PY
ffmpeg -nostdin -nostats -xerror -i "$f" -stream_loop 9 -i "$src" -lavfi "[0:v]setparams=colorspace=bt709:color_primaries=bt709:color_trc=bt709,settb=1/120,setpts=N[a];[1:v]setparams=colorspace=bt709:color_primaries=bt709:color_trc=bt709,settb=1/120,setpts=N[b];[a][b]psnr=stats_file=scores$m:shortest=1" -f null - 2>psnr$m.log
grep PSNR psnr$m.log
awk '{for(i=1;i<=NF;i++)if($i~/^psnr_[yuv]:/){split($i,a,":");if(a[2]!="inf"&&a[2]+0<30)bad++}}END{print NR,"frames",bad+0,"low scores"; if(NR!=3600||bad)exit 1}' scores$m
done
echo DONE
