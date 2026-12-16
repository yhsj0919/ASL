#!/usr/bin/env bash
# Ubuntu ARM64, Mesa build deps, LLVM 21 development files, libudev-dev, libglvnd-dev and patchelf.
# Supply the tarball and unpacked protocol directories in a fresh working directory.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
tools="$here/../../patches/native/tools"
bridge="$here/malibridge/experimental-zink-malibridge-wayland-present-sync.patch"
echo 'a517285df253e605b5f5cb3ed600c2b2d44540e32ce46aa118d244bec89b103d  mesa-26.3.2.tar.xz' | sha256sum -c -
test ! -e mesa-26.3.2 && test ! -e distro && test ! -e debs || exit 1
tar xf mesa-26.3.2.tar.xz
(
 cd mesa-26.3.2
 ln -s ../../venus-protocol-v1.1.3 subprojects/venus-protocol-1.1.3
 ln -s ../../wayland-protocols-1.49 subprojects/wayland-protocols-1.49
 # 0005 is already upstream.
 grep -Fq 'sv->ivci.subresourceRange.aspectMask & (VK_IMAGE_ASPECT_DEPTH_BIT | VK_IMAGE_ASPECT_STENCIL_BIT)' src/gallium/drivers/zink/zink_context.c
 for p in "$tools"/ubuntu/patches/mesa/00{04,06,07,08,09,10,11}-*.patch \
          "$tools"/venus/mesa-26.3.1-venus-vtest.patch "$tools"/venus/mesa-wsi-cached-types.patch \
          "$tools"/venus/mesa-26.3.1-{vtest-import-dmabuf,zink-preserve-dmabuf-modifier,zink-va-carrier-no-kms}.patch \
          "$tools"/venus/mesa-wsi-readback-lock.patch; do
   sed 's/\r$//' "$p" | patch -p1 -f
 done
 sed 's/\r$//' "$bridge" | patch -p1 -f
)
meson setup --prefix=/usr --libdir=lib/aarch64-linux-gnu distro mesa-26.3.2 --buildtype=release -Db_ndebug=true \
 -Dvulkan-drivers=virtio,swrast -Dgallium-drivers=zink,softpipe,llvmpipe -Dplatforms=x11,wayland \
 -Dllvm=enabled -Dglx=dri -Degl=enabled -Dgbm=enabled -Dgles1=enabled -Dgles2=enabled \
 -Dglvnd=enabled -Dvideo-codecs= -Dvulkan-layers= -Dtools= -Dbuild-tests=false \
 -Dvalgrind=disabled -Dlibunwind=disabled -Dzstd=enabled -Dshared-glapi=disabled \
 --wrap-mode=nodownload -Ddisplay-info=disabled
ninja -C distro -j6 src/virtio/vulkan/{virtio_icd.aarch64.json,libvulkan_virtio.so} src/gallium/targets/lavapipe/{libvulkan_lvp.so,lvp_icd.aarch64.json} src/glx/libGLX_mesa.so.0.0.0 src/gallium/targets/dril/libdril_dri.so src/gallium/targets/dri/libgallium-26.3.2.so src/egl/libEGL_mesa.so.0.0.0 src/gbm/libgbm.so.1.0.0 src/gbm/backends/dri/dri_gbm.so
bash "$here/package-mesa.sh"
