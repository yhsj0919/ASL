#!/usr/bin/env bash
set -euo pipefail

: "${NDK:?set NDK to the Android NDK root}"
upstream=${1:?usage: build-static-elf.sh ASL-Native-checkout output-directory}
out=$(mkdir -p "${2:?specify an output directory}" && cd "$2" && pwd)
here=$(cd "$(dirname "$0")" && pwd)
revision=c6169cba808d82f4d247b00bf01827506c1db54d
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

git -C "$upstream" archive "$revision" tools/proot | tar -xf - -C "$work"
cp "$here/nativeguest-static-elf-cross-process-unix-socket.patch" "$work/tools/proot/patches/0900-cross-process-unix-socket.patch"
cp "$here/nativeguest-static-elf-command-exit.patch" "$work/tools/proot/patches/0901-command-exit.patch"
bash "$work/tools/proot/build.sh" "$out"

case "$(uname -s):$(uname -m)" in
    Linux:x86_64) host=linux-x86_64 ;;
    Linux:aarch64|Linux:arm64) host=linux-aarch64 ;;
    Darwin:*) host=darwin-x86_64 ;;
    *) printf 'Unsupported NDK host\n' >&2; exit 1 ;;
esac
toolchain="$NDK/toolchains/llvm/prebuilt/$host/bin"
"$toolchain/aarch64-linux-android26-clang" -Os -nostdlib -static-pie \
    -fno-builtin -fno-stack-protector -Wl,-e,_start \
    "$here/ddexec.c" -o "$out/libddexec.so"
