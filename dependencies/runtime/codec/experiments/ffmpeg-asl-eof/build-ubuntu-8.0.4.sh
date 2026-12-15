#!/bin/sh
# Rebase the Ubuntu 8.0.1 packaging on FFmpeg 8.0.4.
set -eu
here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
ubuntu_source=$(realpath -- "${1:-$here/source}")
archive="$ubuntu_source/ffmpeg-8.0.4.tar.xz"
test "$(dpkg --print-architecture)" = arm64
printf '%s  %s\n' 4ac09a40b68b0d5328c195b264ed92021d821bfc26dfba80c3be25c47aec2e3a "$archive" | sha256sum -c -

work=$(mktemp -d "$PWD/asl-ffmpeg-8.0.4.XXXXXX")
cd "$work"
dpkg-source --require-strong-checksums -x "$ubuntu_source/ffmpeg_8.0.1-3ubuntu2.dsc" ubuntu-baseline
test "$(dpkg-parsechangelog -lubuntu-baseline/debian/changelog -SVersion)" = '7:8.0.1-3ubuntu2'
cp "$archive" ffmpeg_8.0.4.orig.tar.xz
tar -xf ffmpeg_8.0.4.orig.tar.xz
cp -a ubuntu-baseline/debian ffmpeg-8.0.4/
cd ffmpeg-8.0.4
dpkg-checkbuilddeps
patch --batch --forward --fuzz=0 -p1 < "$here/ffmpeg-8.0.4-explicit-drain.patch"
patch --batch --forward --fuzz=0 -p1 < "$here/ffmpeg-8.0.4-hevc-explicit-drain.patch"
patch --batch --forward --fuzz=0 -p1 < "$here/ffmpeg-8.0.4-hevc-parameter-sets.patch"
patch --batch --forward --fuzz=0 -p1 < "$here/ffmpeg-8.0.4-av1-original-obu.patch"
{
    printf '%s\n\n' 'ffmpeg (7:8.0.4-3ubuntu2+asl4) resolute; urgency=medium'
    printf '%s\n\n' '  * Pass AV1 OBUs to capable VA drivers and drain delayed frames at EOF.'
    printf ' -- ASL <asl@localhost>  %s\n\n' "$(LC_ALL=C date -R)"
    cat debian/changelog
} > debian/changelog.asl
mv debian/changelog.asl debian/changelog
dpkg-buildpackage -b -us -uc
printf 'Packages: %s\n' "$work"
