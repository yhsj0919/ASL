#!/bin/sh
# Run inside an ASL graphics session with video codec compatibility enabled.
set -eu
video=${1:?Provide the 600-frame H.264 B-frame test clip}
baseline=${2:?Provide the feature lists captured from the stock package}
seek_probe=${3:?Provide seek-probe linked against the installed FFmpeg libraries}
work=$(mktemp -d)
echo "Validation directory: $work"

for feature in encoders decoders formats filters; do
    /usr/bin/ffmpeg -hide_banner "-$feature" > "$work/$feature"
    # New releases add codecs and change descriptions. Compare registration names.
    for side in old new; do
        source="$baseline/$feature"
        if [ "$side" = new ]; then source="$work/$feature"; fi
        awk '/^ [A-Z.]+ +/ && $2 != "=" && NF >= 2 {print $2}' "$source" | LC_ALL=C sort -u > "$work/$feature.$side"
        test -s "$work/$feature.$side"
    done
    LC_ALL=C comm -23 "$work/$feature.old" "$work/$feature.new" > "$work/$feature.missing"
    if [ -s "$work/$feature.missing" ]; then
        cat "$work/$feature.missing" >&2
        exit 1
    fi
done

/usr/bin/ffmpeg -v error -f lavfi -i testsrc2=size=320x240:rate=30     -f lavfi -i sine=frequency=440:sample_rate=48000 -t 2     -c:v libx264 -c:a aac "$work/audio-video.mp4"
/usr/bin/ffmpeg -v error -xerror -i "$work/audio-video.mp4" -map 0:v -map 0:a -f null -
echo "Stock feature lists and H.264/AAC encode/decode passed"

for loop in 0 1; do
    /usr/bin/ffmpeg -v error -xerror -stream_loop "$loop" -i "$video"         -an -fps_mode passthrough -vf format=nv12 -f framemd5 "$work/soft-$loop"
    /usr/bin/ffmpeg -v error -xerror -stream_loop "$loop"         -hwaccel vaapi -hwaccel_device /dev/mali0 -hwaccel_output_format vaapi         -i "$video" -an -fps_mode passthrough -vf hwdownload,format=nv12         -f framemd5 "$work/hard-$loop"
    grep -v '^#' "$work/soft-$loop" > "$work/soft-frames-$loop"
    grep -v '^#' "$work/hard-$loop" > "$work/hard-frames-$loop"
    expected=$((600 * (loop + 1)))
    test "$(wc -l < "$work/hard-frames-$loop")" -eq "$expected"
    cmp "$work/soft-frames-$loop" "$work/hard-frames-$loop"
    echo "$expected hardware frames match the software reference"
done

"$seek_probe" "$video" > "$work/seek-soft"
"$seek_probe" "$video" /dev/mali0 > "$work/seek-hard"
cmp "$work/seek-soft" "$work/seek-hard"
echo "Seek passed"
