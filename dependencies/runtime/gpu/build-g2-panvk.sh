#!/usr/bin/env bash
set -euo pipefail

here=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
panvk="$here/panvk-g2-6c81aa8.tar.gz"
platform="$here/mesa-wsi-cad5ef5.tar.gz"
destination=${1:?output directory}

check_archive() {
    local expected=$1 actual
    actual=$(sha256sum < "$2")
    if [[ ${actual%% *} != "$expected" ]]; then
        printf 'Unexpected source archive: %s\n' "$2" >&2
        exit 1
    fi
}

# freefrank/mali-g2-panvk 6c81aa8, and the WSI subset of Mesa cad5ef5.
check_archive f8a9d26ed48ca81b47c7a6fb0f8f21c40bfaf2cccce61cfe2c630d590a68b99d "$panvk"
check_archive ba000a02b6ba483af9d7280e187060e9d690c876fa7b27ddc0e9a53a90c3be68 "$platform"
mkdir -p -- "$destination"
destination=$(cd -- "$destination" && pwd)
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT

tar -xf "$panvk" -C "$work"
tar -xf "$platform" -C "$work/driver"
cd "$work/driver"
find src include -type f \( -name "*.c" -o -name "*.h" -o -name "*.cl" \) -exec sed -i 's/\r$//' {} +

# This Mesa checkout uses the unstable copy of linux-dmabuf.xml.
sed -i "s/'linux-dmabuf-v1': mod_wl.find_protocol('linux-dmabuf', state : 'stable'/'linux-dmabuf-unstable-v1': mod_wl.find_protocol('linux-dmabuf', state : 'unstable'/" src/loader/meson.build

for change in \
    panvk-g2-xfb-integration \
    panvk-v15-clper-lane-selector \
    panvk-wsi-signaled-fence \
    panvk-g2-wsi-platform-headers \
    panvk-g2-dmabuf-present-blit \
    panvk-g2-qualified-device-defaults \
    panvk-kbase-native-fence \
    panvk-kbase-local-import; do
    sed 's/\r$//' "$here/diagnostics/$change.patch" | patch -p1 --batch --forward --fuzz=0
done

if [[ "${ASL_PANVK_FAULT_TRACE:-0}" == 1 ]]; then
    sed 's/\r$//' "$here/diagnostics/panvk-kbase-fault-trace.patch" | patch -p1 --batch --forward --fuzz=0
fi

meson setup build -Dbuildtype=release -Dvulkan-drivers=panfrost \
    -Dgallium-drivers= -Dplatforms=x11,wayland -Dllvm=enabled \
    -Dmesa-clc=enabled -Dprecomp-compiler=enabled -Dgles1=disabled \
    -Dgles2=disabled -Degl=disabled -Dglx=disabled -Dgbm=disabled \
    -Dtools= -Dvideo-codecs=
ninja -C build -j "${ASL_GPU_BUILD_JOBS:-4}" src/panfrost/vulkan/libvulkan_panfrost.so
echo 'file(RPATH_REMOVE FILE "${driver}")' > "$work/remove-rpath.cmake"
cmake -Ddriver="$work/driver/build/src/panfrost/vulkan/libvulkan_panfrost.so" -P "$work/remove-rpath.cmake"
install -m 0644 build/src/panfrost/vulkan/libvulkan_panfrost.so "$destination/libvulkan_panvk_g2.so"
