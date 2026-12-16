#!/bin/sh
# Rebase the Ubuntu 8.0.1 packaging on FFmpeg 8.1.4.
set -eu
here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
ubuntu_source=$(realpath -- "${1:-$here/source}")
# git archive --prefix=ffmpeg-8.1.4/ b591b1fc0f69af869a2462963b96ef8aeeb456b6 (n8.1.4)
archive="$ubuntu_source/ffmpeg-8.1.4.tar.xz"
printf '%s  %s\n' 2c5b2bb8bb5f5794180a1882a4e1e18e0b2b49bbe3200c077a40d7ba659c9933 "$archive" | sha256sum -c -
test "$(dpkg --print-architecture)" = arm64
work=$(mktemp -d "$PWD/asl-ffmpeg-8.1.4.XXXXXX")
cd "$work"
dpkg-source --require-strong-checksums -x "$ubuntu_source/ffmpeg_8.0.1-3ubuntu2.dsc" ubuntu-baseline
test "$(dpkg-parsechangelog -lubuntu-baseline/debian/changelog -SVersion)" = '7:8.0.1-3ubuntu2'
tar xf "$archive"
cp -a ubuntu-baseline/debian ffmpeg-8.1.4/
cd ffmpeg-8.1.4
# The graphical session prepends /opt/asl-codec. Resolve build dependencies via dpkg.
unset LD_LIBRARY_PATH
dpkg-checkbuilddeps
# FFmpeg 8.1 compiles several Vulkan shaders at build time.
command -v glslang >/dev/null || { echo 'Install glslang-tools before building FFmpeg.' >&2; exit 1; }
patch --batch --forward --fuzz=0 -p1 < "$here/ffmpeg-8.1.4-asl.patch"
{
    printf '%s\n\n' 'ffmpeg (7:8.1.4-3ubuntu2+asl2) resolute; urgency=medium'
    printf '%s\n\n' '  * Pass AV1 OBUs to capable VA drivers and drain delayed frames at EOF.'
    printf ' -- ASL <asl@localhost>  %s\n\n' "$(LC_ALL=C date -R)"
    cat debian/changelog
} > debian/changelog.asl
mv debian/changelog.asl debian/changelog
# Perl does not load relative init scripts through @INC in a separate build tree.
sed -i 's@--init-file=$(SRC_PATH)/doc/t2h.pm@--init-file=$(abspath $(SRC_PATH)/doc/t2h.pm)@g' doc/Makefile
# Out-of-tree builds can schedule graph.html.gz before the resource directory exists.
sed -i '/^build_%: prebuild_%$/a\	mkdir -p debian/$*/fftools/resources' debian/rules
grep -Fq 'mkdir -p debian/$*/fftools/resources' debian/rules
dpkg-buildpackage -b -us -uc
printf 'Packages: %s\n' "$work"
