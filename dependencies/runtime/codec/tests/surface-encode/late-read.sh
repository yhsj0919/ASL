#!/usr/bin/env bash
# Run in a disposable working directory with the same sources as baseline.sh.
set -eu
export ASL_VA_TRACE_SURFACE=1
for p in high main main10; do
src=/data/local/tmp/asl-surf60; codec=hevc; fmt=nv12
[ "$p" = high ] && codec=h264
if [ "$p" = main10 ]; then src=$src-ten; fmt=p010le;fi
ffmpeg -v error -hwaccel vaapi -hwaccel_device /dev/mali0 -hwaccel_output_format vaapi -i "$src.mp4" -filter_complex "[0:v]trim=end_frame=12,split=2[a][b];[b]reverse,hwdownload,format=$fmt[c]" -map '[a]' -c:v ${codec}_vaapi -profile:v $p -bf 0 -g 60 -b:v 40M -rc_mode CBR -fps_mode passthrough -y $p-split.ts -map '[c]' -f framecrc $p.hw 2>$p.trace || { tail -6 $p.trace; exit 1; }
ffmpeg -v error -i "$src.mp4" -vf trim=end_frame=12,reverse -pix_fmt $fmt -frames:v 12 -f framecrc -y $p.sw
echo $p; cmp $p.hw $p.sw;  grep -c encode-done $p.trace
done
python3 - <<'PY'
from pathlib import Path
for p in ['high','main','main10']:
 groups={}
 for line in open(p+'.trace'):
    if not line.startswith('ASL VA ns='):continue
    d=dict(x.split('=') for x in line.split()[2:])
    if d['token']=='0':continue
    key=tuple(d[k] for k in ('surface','gen','token'))
    groups.setdefault(key,{})[d['event']]=(int(d['ns']),d['inode'])
 a=[v for v in groups.values() if 'encode-done' in v]
 print(p,len(a),list(a[0].keys()),sum('readback' in v for v in a),sum(v.get('readback',(0,))[0]>v['encode-done'][0] for v in a))
 assert len(a)==12
 assert all(v['readback'][1]==v['encode-done'][1]==v['encode-begin'][1] for v in a)
 assert all(v['readback'][0]>v['encode-done'][0] for v in a)
 print('max readback delay ms',max((v['readback'][0]-v['encode-done'][0])/1e6 for v in a))
 assert Path(p+'.hw').read_bytes()==Path(p+'.sw').read_bytes()
PY
