#!/usr/bin/env bash
set -euo pipefail

here=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
source_repo=${1:?ASL-Native repository path}
mkdir -p "${2:?output directory}"
output=$(cd -- "$2" && pwd)
revision=c6169cba808d82f4d247b00bf01827506c1db54d
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT

for variant in base graphical; do
    mkdir -p "$work/$variant"
    git -C "$source_repo" archive "$revision" tools/nativeguest |
        tar -xf - --strip-components=2 -C "$work/$variant"
    (
        cd "$work/$variant"
        find . -type f \( -name '*.c' -o -name '*.h' -o -name '*.sh' \) -exec sed -i 's/\r$//' {} +
        if [[ "$variant" = graphical ]]; then
            patch -p1 < "$here/nativeguest-ordinary-user.patch"
            patch -p1 < "$here/nativeguest-exec-root-alias.patch"
            name=libddnatv-graphical.so
        else
            # Build the same base hook with current GCC and glibc headers.
            sed -i 's/-Wextra -Werror /-Wextra -Werror -Wno-error=unterminated-string-initialization /' build-gosys.sh
            sed -i '/^#include <fcntl.h>/i #define openat2 glibc_header_openat2' ddnatv-hook.c
            sed -i '/^#include <fcntl.h>/a #undef openat2' ddnatv-hook.c
            name=libddnatv-hook.so
        fi
        patch -p1 < "$here/nativeguest-unix-socket-root-alias.patch"
        patch -p1 < "$here/nativeguest-early-readlink.patch"
        patch -p1 < "$here/nativeguest-spawn-shell.patch"
        bash build.sh "$output/$name" aarch64-linux-gnu-gcc
    )
done
sha256sum "$output/libddnatv-hook.so" "$output/libddnatv-graphical.so"
