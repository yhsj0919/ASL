#!/usr/bin/env bash
set -eu
# Run with bash inside the guest after collecting all nine outputs.
work=$(mktemp -d)
trap 'rm -f "$work"/{probe.json,input.json,score.log,score.txt}; rmdir "$work"' EXIT
cd "$work"
if [ "$#" -eq 0 ]; then set -- direct copy writer; fi
rate=${RATE:-60}
case "$rate" in 60) suffix= ;; 120) suffix=-120 ;; *) exit 2 ;; esac
for mode in "$@"; do
for p in high main main10; do
base=/data/local/tmp/asl-surf60
src=$base.mp4; pix=yuv420p; ext=mp4
if [ "$p" = main10 ];then src=$base-ten.mp4; pix=yuv420p10le; fi
if [ "$mode" = copy ] || [ "$mode" = va ];then ext=ts; fi
if [ "$rate" = 120 ] && [ "$p" != main10 ]; then src=/data/local/tmp/asl-3840x2160.mp4; fi
out=$base$suffix-$mode-$p.$ext
echo $mode $p
ffprobe -v error -select_streams v:0 -show_entries stream=profile,width,height,time_base,pix_fmt:packet=pts,size -of json "$out" >probe.json
ffprobe -v error -select_streams v:0 -show_entries stream=time_base:packet=pts -of json "$src" >input.json
python3 - "$pix" "$rate" <<'PY'
from fractions import Fraction
import sys,json
def read(f):
 d=json.load(open(f+'.json')); s=d['streams'][0]; a=sorted(int(p['pts']) for p in d['packets'])
 return s,[(i-a[0])*Fraction(s['time_base']) for i in a]
s,a=read('probe')
_,b=read('input')
if sys.argv[2]=="120" and sys.argv[1]=="yuv420p10le": b=[t/2 for t in b]
assert abs(b[-1]-Fraction(359,int(sys.argv[2])))<Fraction(1,30000)
print(s,len(a),float(max(abs(i-j) for i,j in zip(a,b))))
assert s['pix_fmt']==sys.argv[1] and len(a)==len(b)==360 and s['width']==3840 and s['height']==2160
assert all(abs(i-j)<Fraction(1,30000) for i,j in zip(a,b))
assert all(int(y['pts'])>int(x['pts']) for x,y in zip(json.load(open('probe.json'))['packets'],json.load(open('probe.json'))['packets'][1:]))
PY
# Compare sample values without an automatic matrix conversion. Report tags separately.
ffprobe -v error -select_streams v:0 -show_entries stream=color_range,color_space,color_transfer,color_primaries -of compact "$out"
ffmpeg -nostdin -nostats -xerror -i "$out" -i "$src" -lavfi '[0:v]setparams=colorspace=bt709:color_primaries=bt709:color_trc=bt709,settb=1/60,setpts=N[a];[1:v]setparams=colorspace=bt709:color_primaries=bt709:color_trc=bt709,settb=1/60,setpts=N[b];[a][b]psnr=stats_file=score.log:shortest=1' -f null - 2>score.txt
grep PSNR score.txt
awk '{for(i=1;i<=NF;i++)if($i~/^psnr_[yuv]:/){split($i,a,":");if(a[2]!="inf"&&a[2]+0<30)bad++}}END{print NR,"frames",bad+0,"low scores"; if(NR!=360||bad)exit 1}' score.log
done
done
