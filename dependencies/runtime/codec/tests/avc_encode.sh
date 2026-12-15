#!/usr/bin/env bash
# Run in an ASL session with video compatibility enabled.
set -eu
work=$(mktemp -d)
trap 'rm -f "$work"/{test.ts,packets.json,check.log,p.log,sw.crc,hw.crc}; rmdir "$work"' EXIT
cd "$work"
profile=${1:-high}
format=nv12
pix=yuv420p
codec=hevc
case "$profile" in
  high) codec=h264 ;;
  main) ;;
  main10) format=p010le; pix=yuv420p10le ;;
  *) exit 2 ;;
esac
echo "$codec $profile $format"
ffmpeg -version |head -1
for n in 1 2 3 4 5; do
  ffmpeg -v error -vaapi_device /dev/mali0 -f lavfi -i testsrc2=s=1920x1080:r=30,format=$pix -frames:v 150 -vf format=$format,hwupload -c:v ${codec}_vaapi -profile:v $profile -bf 0 -g 30 -b:v 8M -rc_mode CBR -y test.ts
  ffprobe -v error -show_packets -show_entries packet=pts,size,flags -of json test.ts >packets.json
  python3 - <<'PY'
import json
p=json.load(open("packets.json"))["packets"]
assert len(p)==150 and all(int(x["pts"])==int(p[0]["pts"])+3000*i for i,x in enumerate(p))
assert abs(sum(int(x['size']) for x in p)*8/5-8000000)<800000
assert [i for i,x in enumerate(p) if 'K' in x['flags']]==list(range(0,150,30))
print(len(p),p[0]["pts"],p[-1]["pts"],sum(int(x["size"]) for x in p)*8/5,[i for i,x in enumerate(p) if 'K' in x["flags"]])
PY
done
ffmpeg -xerror -v info -i test.ts -f lavfi -i testsrc2=s=1920x1080:r=30:d=5,format=$pix -lavfi '[0:v]setpts=PTS-STARTPTS[a];[a][1:v]psnr=stats_file=p.log:shortest=1' -f null - 2>check.log
grep PSNR check.log
wc -l p.log
tail -1 p.log
ffprobe -v error -show_entries stream=profile,width,height,pix_fmt -of compact test.ts
ffprobe -v error -select_streams v:0 -show_entries stream=pix_fmt -of csv=p=0 test.ts |grep -Fx "$pix"
awk '{for (i=1;i<=NF;i++) if ($i ~ /^psnr_[yuv]:/) {split($i,a,":"); if (a[2]!="inf" && a[2]+0<32) bad=1}} END {exit (bad || NR!=150)}' p.log
ffmpeg -v error -xerror -hwaccel vaapi -hwaccel_device /dev/mali0 -hwaccel_output_format vaapi -i test.ts -vf hwdownload,format=$format -f framecrc hw.crc
ffmpeg -v error -xerror -i test.ts -pix_fmt $format -f framecrc sw.crc
cmp hw.crc sw.crc
test "$(grep -vc '^#' hw.crc)" = 150
echo "PASS: 150 matching $format frames"
