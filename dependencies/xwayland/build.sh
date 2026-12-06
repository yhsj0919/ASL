#!/usr/bin/env bash
set -euo pipefail

root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
out="${1:-$root/build}"
mkdir -p -- "$out"
out=$(cd -- "$out" && pwd)
stage=$(mktemp -d)
trap 'rm -rf -- "$stage"' EXIT
cp -a "$root/xwayland-24.1.10" "$stage/source"

for patch in 0001-* 0003-* 0004-* 0005-* 0006-* 0007-* 0008-* 0009-* 0010-* 0011-* 0012-* 0013-*; do
    # The globs expand against the dedicated patch directory.
    for file in "$root"/patches/$patch; do
        patch -d "$stage/source" -p1 < "$file"
    done
done

if [[ "${ASL_PATCH_CHECK_ONLY:-0}" == 1 ]]; then exit 0; fi

meson setup "$stage/build" "$stage/source" -Dglamor=true -Ddri3=true
ninja -C "$stage/build" hw/xwayland/Xwayland
cc "$root/tools/x11-redirect-probe.c" -o "$stage/redirect" $(pkg-config --cflags --libs x11 xcomposite)
install -m 755 "$stage/build/hw/xwayland/Xwayland" "$stage/redirect" "$out/"
