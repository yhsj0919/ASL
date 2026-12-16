#!/bin/sh
# Rebase the Ubuntu 8.0.1 packaging on FFmpeg 8.1.4.
set -eu
here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
ubuntu_source=$(realpath -- "${1:-$here/source}")
upstream=$(realpath -- "${2:?provide FFmpeg Git checkout containing n8.1.4}")
commit=b591b1fc0f69af869a2462963b96ef8aeeb456b6
test "$(git -C "$upstream" rev-parse 'n8.1.4^{commit}')" = "$commit"
test "$(dpkg --print-architecture)" = arm64
work=$(mktemp -d "$PWD/asl-ffmpeg-8.1.4.XXXXXX")
cd "$work"
dpkg-source --require-strong-checksums -x "$ubuntu_source/ffmpeg_8.0.1-3ubuntu2.dsc" ubuntu-baseline
test "$(dpkg-parsechangelog -lubuntu-baseline/debian/changelog -SVersion)" = '7:8.0.1-3ubuntu2'
git -C "$upstream" -c core.autocrlf=false archive --prefix=ffmpeg-8.1.4/ "$commit" -o "$work/ffmpeg_8.1.4.orig.tar"
tar xf ffmpeg_8.1.4.orig.tar
cp -a ubuntu-baseline/debian ffmpeg-8.1.4/
cd ffmpeg-8.1.4
dpkg-checkbuilddeps
patch --batch --forward --fuzz=0 -p1 < "$here/ffmpeg-8.1.4-asl.patch"
{
    printf '%s\n\n' 'ffmpeg (7:8.1.4-3ubuntu2+asl1) resolute; urgency=medium'
    printf '%s\n\n' '  * Pass AV1 OBUs to capable VA drivers and drain delayed frames at EOF.'
    printf ' -- ASL <asl@localhost>  %s\n\n' "$(LC_ALL=C date -R)"
    cat debian/changelog
} > debian/changelog.asl
mv debian/changelog.asl debian/changelog
dpkg-buildpackage -b -us -uc
printf 'Packages: %s\n' "$work"
