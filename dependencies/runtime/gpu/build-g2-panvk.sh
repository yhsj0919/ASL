#!/usr/bin/env bash
set -euo pipefail

here=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
panvk="$here/panvk-g2-079c7bf-asl.tar.gz"
destination=${1:?output directory}

check_archive() {
    local expected=$1 actual
    actual=$(sha256sum < "$2")
    if [[ ${actual%% *} != "$expected" ]]; then
        printf 'Unexpected source archive: %s\n' "$2" >&2
        exit 1
    fi
}

# freefrank/mali-g2-panvk 079c7bf with the ASL compatibility patches and Mesa WSI.
check_archive d3bd093696e4b9fd3f156c8edf71e57b93664b7bd196d12354bcb2efcdd08926 "$panvk"
mkdir -p -- "$destination"
destination=$(cd -- "$destination" && pwd)
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT

tar -xf "$panvk" -C "$work"
cd "$work/driver"
sed -i 's/\r$//' meson.build src/panfrost/compiler/bifrost/IR_pseudo.xml src/panfrost/genxml/v15.xml src/panfrost/vulkan/meson.build src/compiler/nir/nir_intrinsics.py src/compiler/spirv/meson.build
find src include -type f \( -name "*.c" -o -name "*.h" -o -name "*.cl" \) -exec sed -i 's/\r$//' {} +

# This Mesa checkout uses the unstable copy of linux-dmabuf.xml.
sed -i "s/'linux-dmabuf-v1': mod_wl.find_protocol('linux-dmabuf', state : 'stable'/'linux-dmabuf-unstable-v1': mod_wl.find_protocol('linux-dmabuf', state : 'unstable'/" src/loader/meson.build

if [[ "${ASL_PANVK_FAULT_TRACE:-0}" == 1 ]]; then
    echo 'Fault trace patch requires rebasing for G2 PanVK 079c7bf.' >&2
    exit 1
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
