#!/usr/bin/env bash
# Rebuild from the pinned, clean Manet checkout in a disposable ARM64 workspace.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
src=$(cd "${1:?Manet checkout required}" && pwd)
dest=$(realpath -m "${2:?output directory required}")
rev=c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
git -C "$src" archive "$rev" | tar -x -C "$work"
cd "$work"
if [[ -d "$src/subprojects/packagecache" ]]; then
    cp -r "$src/subprojects/packagecache" subprojects/
fi
for file in "$here/../../patches/native/tools/ubuntu/patches/mesa/manet-kbase-disable-msrtss.patch" \
            "$here/diagnostics/manet-g2-robust-query.patch" \
            "$here/diagnostics/manet-g2-byte-count.patch" \
            "$here/diagnostics/manet-g2-gs-capture.patch" \
            "$here/diagnostics/manet-g2-streams.patch" \
            "$here/diagnostics/manet-msrtss.patch" \
            "$here/diagnostics/manet-descriptor-heap.patch" \
            "$here/diagnostics/manet-integer-functions.patch" \
            "$here/diagnostics/manet-maintenance11.patch" \
            "$here/diagnostics/manet-bfloat16.patch" \
            "$here/diagnostics/deferred-sync.patch" \
            "$here/diagnostics/manet-pipeline-stats.patch"; do
    sed 's/\r$//' "$file" | patch --batch --fuzz=0 -p1
done
meson setup build -Dbuildtype=release -Dvulkan-drivers=panfrost \
    -Dpanfrost-kmds=kbase -Dpanfrost-rust=true -Dgallium-drivers= \
    -Dplatforms=x11,wayland -Dllvm=enabled -Dmesa-clc=enabled \
    -Dprecomp-compiler=enabled -Dgles1=disabled -Dgles2=disabled \
    -Degl=disabled -Dglx=disabled -Dgbm=disabled -Dtools= -Dvideo-codecs=
target=src/panfrost/vulkan/libvulkan_manet.so
ninja -C build -j "${ASL_GPU_BUILD_JOBS:-4}" "$target"
patchelf --remove-rpath "build/$target"
install -Dm644 "build/$target" "$dest/libvulkan_manet.so"
