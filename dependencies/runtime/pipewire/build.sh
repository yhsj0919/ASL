#!/bin/bash
# SPDX-License-Identifier: MIT
# Run in a clean Ubuntu 26.04 arm64 build directory with build-deps installed.
set -euo pipefail
git -c core.autocrlf=false clone --depth 1 --branch 1.6.12 https://github.com/PipeWire/pipewire.git upstream
test "$(git -C upstream rev-parse HEAD)" = d3069f761fe7d6e54980d55d59de22ce8cdf6bb4
curl -fLSs https://ports.ubuntu.com/pool/main/p/pipewire/pipewire_1.6.2-1ubuntu1.4.debian.tar.xz -o ubuntu.tar.xz
echo 'b2e22b078b8190f86a851b904c3a709028e6c08d061a31dc98eb8441ea548020  ubuntu.tar.xz' | sha256sum -c
mkdir pkg
git -C upstream archive HEAD | tar -xf - -C pkg
tar -xf ubuntu.tar.xz -C pkg
cd pkg
# Ubuntu's MIDI proxy cleanup is still needed on the 1.6 branch.
p=bluez5-midi-chain-up-finalize-in-GDBusProxy-subclasses.patch
echo "$p" >debian/patches/series
patch -p1 <"debian/patches/$p"
sed -i '1i pipewire (1.6.12-0ubuntu1+asl1) resolute; urgency=medium\n\n  * Rebase on upstream 1.6.12 for ASL.\n\n -- ASL <dev@localhost.invalid>  Wed, 16 Dec 2026 12:00:00 +0800\n' debian/changelog
sed -i '/^override_dh_installman:/,/^$/ { /mkdir -p/i ifeq (,$(filter nodoc,$(DEB_BUILD_PROFILES)))
/man7\/$/a endif
}' debian/rules
sed -i '/^ pw_thread_loop_signal@Base/i\ pw_thread_loop_set_thread_utils@Base 1.6.12' debian/libpipewire-0.3-0t64.symbols
export DEB_BUILD_PROFILES=nodoc
export DEB_BUILD_OPTIONS="nodoc parallel=6"
dpkg-buildpackage -b -us -uc -nc
