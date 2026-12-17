#!/system/bin/sh
# adb shell sh /data/local/tmp/codec-sched.sh <FFmpeg-or-native-PID> <Codec2-PID> [host-PID]
# The service PID can be found with ps -A -o PID,NAME and checked via task/*/comm.
set -eu
target=${1:?target pid}
service=${2:?Codec2 service pid}
host=${3:-}
for pid in "$target" "$service" $host; do
    case "$pid" in *[!0-9]*) exit 2;; esac
    test -r "/proc/$pid/stat" || exit 1
done
dumpsys media.resource_manager | sed -n '1,/Process Pid override/p' | grep -E 'Pid:|Name: c2[.]' || true
while test -r "/proc/$target/stat"; do
    cat /proc/uptime
    for pid in "$target" "$service" $host $(pidof kwin_wayland || true) $(pidof plasmashell || true); do
        cat "/proc/$pid/stat" 2>/dev/null || continue
    done
    # Keep /proc/PID/stat as the process total. The group leader has the
    # same numeric ID in task/ but its counters cover just that thread.
    for stat in /proc/"$service"/task/*/stat; do
        [ "$stat" != "/proc/$service/task/$service/stat" ] || continue
        read -r row 2>/dev/null < "$stat" || continue
        case "$row" in *"(XRingCodec:proc)"*) echo "$row";; esac
    done
    for f in /sys/devices/system/cpu/cpufreq/policy*/scaling_cur_freq; do
        if read -r khz 2>/dev/null < "$f"; then echo "cpu $f $khz"; fi
    done
    for f in /proc/"$service"/task/*/comm; do
        read -r name 2>/dev/null < "$f" || continue
        case "$name" in
            *encoder*|*decoder*|*coder.pre*|*coder.post*)
                read -r run wait slices 2>/dev/null < "${f%/*}/schedstat" || continue
                echo "thread ${f%/*} $name $run $wait $slices";;
        esac
    done
    sleep 1
done
