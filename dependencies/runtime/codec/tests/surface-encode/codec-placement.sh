#!/system/bin/sh
# Run alongside BorrowEncode. Sample only the client, never change its CPU mask.
set -eu
pid=${1:?usage: codec-placement.sh PID}
case "$pid" in *[!0-9]*) exit 2;; esac
for cpu in /sys/devices/system/cpu/cpu[0-9]*; do
    read -r capacity < "$cpu/cpu_capacity" || continue
    echo "capacity ${cpu##*/} $capacity"
done
while test -r "/proc/$pid/stat"; do
    cat /proc/uptime
    for task in /proc/"$pid"/task/*; do
        read -r name 2>/dev/null < "$task/comm" || continue
        case "$name" in
            main|block|CodecLooper|MediaCodec_loop*|app_process*) ;;
            *) continue ;;
        esac
        awk '/^Cpus_allowed_list:/{mask=$2}
             FILENAME ~ /\/stat$/ {
                 sub(/^.*\) /,"")
                 print "thread", tid, name, mask, $37, $12+$13
             }' tid="${task##*/}" name="$name" "$task/status" "$task/stat" 2>/dev/null || continue
    done
    sleep 1
done