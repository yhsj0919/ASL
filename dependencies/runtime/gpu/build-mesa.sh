#!/usr/bin/env bash
# Ubuntu ARM64, Mesa build deps, libudev-dev, libglvnd-dev and patchelf.
# Supply the tarball and unpacked protocol directories in a fresh working directory.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
tools="$here/../../patches/native/tools"
bridge="$here/malibridge/experimental-zink-malibridge-wayland-present-sync.patch"
echo 'a517285df253e605b5f5cb3ed600c2b2d44540e32ce46aa118d244bec89b103d  mesa-26.3.2.tar.xz' | sha256sum -c -
test ! -e mesa-26.3.2 && test ! -e out && test ! -e stage || exit 1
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
)
meson setup out mesa-26.3.2 --buildtype=release -Db_ndebug=true \
 -Dvulkan-drivers=virtio -Dgallium-drivers=zink,softpipe -Dplatforms=x11,wayland \
 -Dllvm=disabled -Dglx=dri -Degl=enabled -Dgbm=enabled -Dgles1=enabled -Dgles2=enabled \
 -Dglvnd=enabled -Dvideo-codecs= -Dvulkan-layers= -Dtools= -Dbuild-tests=false \
 -Dvalgrind=disabled -Dlibunwind=disabled -Dzstd=enabled -Dshared-glapi=disabled \
 --wrap-mode=nodownload -Ddisplay-info=disabled
gallium=src/gallium/targets/dri/libgallium-26.3.2.so
ninja -C out -j6 src/virtio/vulkan/libvulkan_virtio.so "$gallium" src/glx/libGLX_mesa.so.0.0.0 src/egl/libEGL_mesa.so.0.0.0 src/gbm/libgbm.so.1.0.0 src/gbm/backends/dri/dri_gbm.so
mkdir -p stage/malibridge
cp "out/$gallium" stage/
cp out/src/glx/libGLX_mesa.so.0.0.0 stage/libGLX_mesa.so.0
cp out/src/egl/libEGL_mesa.so.0.0.0 stage/
cp out/src/gbm/libgbm.so.1.0.0 stage/libgbm.so.1
cp out/src/gbm/backends/dri/dri_gbm.so out/src/virtio/vulkan/libvulkan_virtio.so stage/
(cd mesa-26.3.2 && sed 's/\r$//' "$bridge"|patch -f -p1)
ninja -C out -j6 "$gallium"
cp "out/$gallium" stage/malibridge/
cd stage
for f in *.so *.so.0 *.so.1 *.so.0.0.0 malibridge/*.so; do
 strip --strip-unneeded "$f"
 patchelf --remove-rpath "$f"
 sha256sum "$f"
done
grep -aq libudev.so.1 libvulkan_virtio.so
grep -aq ASL_MALIBRIDGE_WSI_SYNC malibridge/libgallium-26.3.2.so
