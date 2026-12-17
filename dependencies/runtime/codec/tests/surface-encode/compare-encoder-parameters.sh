#!/system/bin/sh
# Run as adb shell with a DEX containing BorrowEncode and SurfaceEncode.
# Arguments: dex, perfetto config, fresh output directory in /data/local/tmp.
set -eu
export CLASSPATH="${1:?missing dex}"
config=${2:?missing perfetto config}
out=${3:?missing output directory}
test -r "$CLASSPATH" && test -r "$config" || exit 2
mkdir "$out"
i=0
sample() {
    i=$((i+1))
    prefix="$out/$i"
    echo "$i $*" >> "$out/order"
    timeout 90 app_process /system/bin BorrowEncode high 120 sampled 2 5 "$prefix" 0 120 "$@" >"$prefix.log" 2>&1 &
    job=$!
    sleep 3
    if kill -0 "$job" 2>/dev/null; then
        # stdout keeps the Perfetto daemon independent of shell directory permissions.
        if ! cat "$config" | perfetto --txt -c - -o - >"$prefix.pf" 2>"$prefix.err"; then
            wait "$job" || true
            exit 3
        fi
    fi
    wait "$job"
    test -s "$prefix.pf"
    grep -q '^ids=0$' "$prefix.log"
    grep -q '^count=1800 pending=0$' "$prefix.log"
    grep -E '^(input|output|min5|fps)=' "$prefix.log"
}
# Keep vendor changes isolated to a single codec instance.
priority=vendor.x.venc.priority.value
sample 1 "$priority" 1
sample 1
sample 1
sample 1 "$priority" 1
sample 1
sample 1 "$priority" 1
sample 0
