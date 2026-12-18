#!/usr/bin/env bash
set -euo pipefail

here=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
panvk="$here/panvk-g2-3c468a7.tar.gz"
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

# freefrank/mali-g2-panvk 3c468a7, and the WSI subset of Mesa cad5ef5.
check_archive 6be8b96e492ca216ab13a00cb4e9499f123909d651b4c3c71f87bf09e23fc162 "$panvk"
check_archive ba000a02b6ba483af9d7280e187060e9d690c876fa7b27ddc0e9a53a90c3be68 "$platform"
mkdir -p -- "$destination"
destination=$(cd -- "$destination" && pwd)
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT

tar -xf "$panvk" -C "$work"
tar -xf "$platform" -C "$work/driver"
cd "$work/driver"
sed -i 's/\r$//' meson.build src/panfrost/compiler/bifrost/IR_pseudo.xml src/panfrost/genxml/v15.xml src/panfrost/vulkan/meson.build src/compiler/nir/nir_intrinsics.py src/compiler/spirv/meson.build
find src include -type f \( -name "*.c" -o -name "*.h" -o -name "*.cl" \) -exec sed -i 's/\r$//' {} +

# This Mesa checkout uses the unstable copy of linux-dmabuf.xml.
sed -i "s/'linux-dmabuf-v1': mod_wl.find_protocol('linux-dmabuf', state : 'stable'/'linux-dmabuf-unstable-v1': mod_wl.find_protocol('linux-dmabuf', state : 'unstable'/" src/loader/meson.build

for change in \
    panvk-g2-xfb-integration \
    panvk-g2-dual-queue \
    panvk-g2-point-padding \
    panvk-g2-shader-rate \
    panvk-g2-stats-indirect \
    panvk-g2-msrtss \
    panvk-g2-idvs-global-writes \
    panvk-v15-clper-lane-selector \
    panvk-wsi-signaled-fence \
    panvk-g2-wsi-platform-headers \
    panvk-g2-dmabuf-present-blit \
    panvk-g2-qualified-device-defaults \
    panvk-kbase-native-fence \
    panvk-kbase-local-import \
    panvk-g2-viewport \
    panvk-g2-bfloat16 \
    panvk-g2-float8 \
    panvk-g2-cmat-v15 \
    deferred-sync \
    panvk-g2-deferred \
    panvk-g2-region \
    panvk-g2-instrumentation panvk-g2-tensors panvk-g2-rt panvk-g2-vrs; do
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
driver=build/src/panfrost/vulkan/libvulkan_panfrost.so
# Static XCB can allocate extension IDs independently of the GLX client's
# connection. Native XCB still works, but Zink fails to create its swapchain.
needed=$(readelf -d "$driver")
for lib in libxcb.so.1 libxcb-dri3.so.0 libX11-xcb.so.1; do
    if [[ "$needed" != *"[$lib]"* ]]; then
        echo "Missing shared $lib dependency. Check X11 and XCB development symlinks." >&2
        exit 1
    fi
done
if command -v patchelf >/dev/null; then
    patchelf --remove-rpath "$driver"
else
    echo 'file(RPATH_REMOVE FILE "${driver}")' > "$work/remove-rpath.cmake"
    cmake -Ddriver="$work/driver/$driver" -P "$work/remove-rpath.cmake"
fi
install -m 0644 build/src/panfrost/vulkan/libvulkan_panfrost.so "$destination/libvulkan_panvk_g2.so"
