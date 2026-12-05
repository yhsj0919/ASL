#!/bin/sh
# Run on an ARM64 Ubuntu build environment with the source package build dependencies.
set -eu

if [ "$#" -ne 1 ]; then
    echo "Usage: $0 /path/to/ffmpeg_8.0.1-3ubuntu2.dsc" >&2
    exit 2
fi

script_dir=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
source_descriptor=$(realpath -- "$1")
if [ "$(dpkg --print-architecture)" != arm64 ]; then
    echo "Build the ASL runtime packages on ARM64 Ubuntu." >&2
    exit 2
fi

build_dir=$(mktemp -d "$PWD/asl-ffmpeg-build.XXXXXX")
cd "$build_dir"
dpkg-source --require-strong-checksums -x "$source_descriptor" source
cd source

if [ "$(dpkg-parsechangelog -SVersion)" != '7:8.0.1-3ubuntu2' ]; then
    echo "The ASL patch requires Ubuntu FFmpeg 7:8.0.1-3ubuntu2." >&2
    exit 2
fi

dpkg-checkbuilddeps
mkdir -p debian/patches
install -m 644 "$script_dir/ffmpeg-8.0.1-explicit-drain.patch" debian/patches/asl-explicit-drain.patch
printf '\n%s\n' asl-explicit-drain.patch >> debian/patches/series
{
    printf '%s\n\n' 'ffmpeg (7:8.0.1-3ubuntu2+asl1) resolute; urgency=medium'
    printf '%s\n\n' '  * Send explicit VA-API drain and reset to the ASL driver.'
    printf ' -- ASL <asl@localhost>  %s\n\n' "$(LC_ALL=C date -R)"
    cat debian/changelog
} > debian/changelog.asl
mv debian/changelog.asl debian/changelog
dpkg-buildpackage -b -us -uc
printf 'Packages: %s\n' "$build_dir"
