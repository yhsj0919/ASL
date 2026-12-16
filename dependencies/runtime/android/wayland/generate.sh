#!/usr/bin/env bash
# Run in a clean ARM64 Ubuntu directory with gcc, libexpat1-dev, git and curl.
# Build generated files here, then run build.ps1 in the same directory with NDK r29.
set -euo pipefail
curl -fSL https://github.com/libffi/libffi/releases/download/v3.8.3/libffi-3.8.3.tar.gz -o libffi-3.8.3.tar.gz
echo 'ec4eced49619165c5a18a66b00a0a501250e74eb1b0e7b6547c8beabf95a98e2  libffi-3.8.3.tar.gz' | sha256sum -c -
tar xf libffi-3.8.3.tar.gz
git clone --depth 1 --branch 1.26.0 https://gitlab.freedesktop.org/wayland/wayland.git wl126
test "$(git -C wl126 rev-parse HEAD)" = 87cc8a8728a923fc57938faa81ba0e74f34ecdc7
(cd libffi-3.8.3 && ./configure --host=aarch64-linux-android CC=gcc --disable-docs --disable-static)
mkdir -p gen
cp libffi-3.8.3/aarch64-unknown-linux-android/{fficonfig.h,include/ffi.h} gen/
sed 's/@WAYLAND_VERSION_MAJOR@/1/g;s/@WAYLAND_VERSION_MINOR@/26/g;s/@WAYLAND_VERSION_MICRO@/0/g;s/@WAYLAND_VERSION@/1.26.0/g' wl126/src/wayland-version.h.in >gen/wayland-version.h
touch gen/config.h
gcc -Igen -Iwl126/src wl126/src/scanner.c wl126/src/wayland-util.c -lexpat -o scanner
./scanner --version
./scanner server-header wl126/protocol/wayland.xml gen/wayland-server-protocol.h
./scanner server-header -c wl126/protocol/wayland.xml gen/wayland-server-protocol-core.h
./scanner public-code wl126/protocol/wayland.xml gen/wayland-protocol.c

cat >gen/config.h <<'CONFIG'
#define PACKAGE "wayland"
#define PACKAGE_VERSION "1.26.0"
#define HAVE_SYS_PRCTL_H 1
#define HAVE_ACCEPT4 1
#define HAVE_MKOSTEMP 1
#define HAVE_POSIX_FALLOCATE 1
#define HAVE_PRCTL 1
#define HAVE_MEMFD_CREATE 1
#define HAVE_MREMAP 1
#define HAVE_STRNDUP 1
#define HAVE_GETTID 1
CONFIG
