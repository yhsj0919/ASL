#!/usr/bin/env bash
# Run in an empty staging directory adjacent to the patched Mesa source and build.
set -euo pipefail
src=$(realpath "${1:-mesa-26.3.2}")
out=$(realpath "${2:-distro}")
dest=$(realpath -m "${3:-debs}")
mkdir -p "$dest"
version=26.3.2-0ubuntu0+asl1
lib=usr/lib/aarch64-linux-gnu
gallium="mesa-libgallium (= $version)"
gbm="libgbm1 (= $version)"
xcb="libxcb1, libxcb-dri3-0, libx11-xcb1, libwayland-client0"
llvm="libllvm21, libstdc++6, libgcc-s1, libzstd1, libxshmfence1"
begin() {
    name=$1
    dir=$(mktemp -d)
    mkdir -p "$dir/DEBIAN" "$dir/usr/share/doc/$name"
    cp "$src/docs/license.rst" "$dir/usr/share/doc/$name/copyright"
    cat >"$dir/DEBIAN/control" <<EOF
Package: $name
Source: mesa
Version: $version
Architecture: arm64
Maintainer: ASL <asl@localhost>
Section: libs
Priority: optional
Multi-Arch: same
Depends: $2
Description: Mesa $name for ASL ARM64 sessions
EOF
}
binary() {
    install -Dm755 "$out/src/$1" "$dir/$lib/$2"
    strip --strip-unneeded "$dir/$lib/$2"
    patchelf --remove-rpath "$dir/$lib/$2"
}
finish() {
    chmod 755 "$dir" "$dir/DEBIAN"
    dpkg-deb --root-owner-group -Zxz -z3 -b "$dir" "$dest/${name}_${version}_arm64.deb"
}
begin mesa-libgallium "libc6, $llvm, libxcb1, libxcb-dri3-0"
binary gallium/targets/dri/libgallium-26.3.2.so libgallium-26.3.2.so
finish
begin libgbm1 "libc6, $gallium"
binary gbm/libgbm.so.1.0.0 libgbm.so.1.0.0
ln -s libgbm.so.1.0.0 "$dir/$lib/libgbm.so.1"
binary gbm/backends/dri/dri_gbm.so gbm/dri_gbm.so
finish
begin libgbm-dev "$gbm"
install -Dm644 "$src/src/gbm/main/gbm.h" "$dir/usr/include/gbm.h"
install -Dm644 "$out/meson-private/gbm.pc" "$dir/$lib/pkgconfig/gbm.pc"
ln -s libgbm.so.1 "$dir/$lib/libgbm.so"
finish
begin libgl1-mesa-dri "libc6, $gbm, $gallium, libvulkan1"
binary gallium/targets/dril/libdril_dri.so dri/libdril_dri.so
for driver in zink swrast kms_swrast; do ln -s libdril_dri.so "$dir/$lib/dri/${driver}_dri.so"; done
install -Dm644 "$src/src/util/00-mesa-defaults.conf" "$dir/usr/share/drirc.d/00-mesa-defaults.conf"
finish
begin libegl-mesa0 "libc6, $gbm, $gallium, $xcb, libx11-6"
binary egl/libEGL_mesa.so.0.0.0 libEGL_mesa.so.0.0.0
ln -s libEGL_mesa.so.0.0.0 "$dir/$lib/libEGL_mesa.so.0"
install -Dm644 "$out/src/egl/50_mesa.json" "$dir/usr/share/glvnd/egl_vendor.d/50_mesa.json"
finish
begin libglx-mesa0 "libc6, $gallium, libgl1-mesa-dri (= $version), $xcb, libx11-6, libxcb-glx0, libxext6, libxxf86vm1"
binary glx/libGLX_mesa.so.0.0.0 libGLX_mesa.so.0.0.0
ln -s libGLX_mesa.so.0.0.0 "$dir/$lib/libGLX_mesa.so.0"
finish
begin mesa-vulkan-drivers "libc6, libudev1, libvulkan1, $xcb, $llvm"
echo 'Provides: vulkan-icd' >>"$dir/DEBIAN/control"
binary virtio/vulkan/libvulkan_virtio.so libvulkan_virtio.so
binary gallium/targets/lavapipe/libvulkan_lvp.so libvulkan_lvp.so
install -Dm644 "$out/src/virtio/vulkan/virtio_icd.aarch64.json" "$dir/usr/share/vulkan/icd.d/virtio_icd.json"
install -Dm644 "$out/src/gallium/targets/lavapipe/lvp_icd.aarch64.json" "$dir/usr/share/vulkan/icd.d/lvp_icd.json"
# The image's KGSL driver belongs to droiddeck-runtime via dpkg-divert.
printf '%s\n' '{"file_format_version":"1.0.1","ICD":{"api_version":"1.4.335","library_path":"libvulkan_freedreno.so"}}' >"$dir/usr/share/vulkan/icd.d/freedreno_icd.json"
finish
