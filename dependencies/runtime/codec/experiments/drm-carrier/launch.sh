#!/bin/bash
# Use a private nativeguest mapping for an explicit graphics experiment.
set -euo pipefail
if [[ $# -lt 2 || -z "${DDNATV_ROOT:-}" || "${LIBVA_DRIVER_NAME:-}" != asl ]]; then
    printf '%s\n' 'Usage inside an ASL VA session: bash launch.sh /host/path/carrier.so command [args...]' >&2
    exit 2
fi
library=$1
shift
if [[ ! -c /dev/mali0 || ! -r /dev/mali0 || ! -w /dev/mali0 || ! -f "$library" ]]; then
    printf '%s\n' 'Mali VA carrier or compatibility library is unavailable' >&2
    exit 1
fi
if compgen -G '/dev/dri/renderD*' >/dev/null; then
    exec "$@"
fi

guest_dir=$(mktemp -d /tmp/asl-va-drm.XXXXXXXX)
trap 'rm -rf -- "$guest_dir"' EXIT
mkdir "$guest_dir/dri" "$guest_dir/device" "$guest_dir/device/drm"
ln -s /dev/mali0 "$guest_dir/dri/renderD128"
ln -s /sys/bus/platform "$guest_dir/device/subsystem"
printf 'MODALIAS=platform:asl-va-carrier\n' > "$guest_dir/device/uevent"

rdev=$(stat -Lc '%t:%T' /dev/mali0)
major=$((16#${rdev%:*}))
minor=$((16#${rdev#*:}))
host_dir="$DDNATV_ROOT$guest_dir"
export DDNATV_BINDS="$host_dir/dri:/dev/dri|$host_dir/device:/sys/dev/char/$major:$minor/device${DDNATV_BINDS:+|$DDNATV_BINDS}"
export LD_PRELOAD="$library${LD_PRELOAD:+:$LD_PRELOAD}"
"$@"
