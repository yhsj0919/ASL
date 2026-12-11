#!/usr/bin/env bash
set -euo pipefail
umask 022

build=${1:?Xwayland build output directory}
out=${2:?Debian package output directory}
version=2:24.1.15-0ubuntu0+droiddeck1+asl1
stage=$(mktemp -d)
trap 'rm -rf -- "$stage"' EXIT
install -Dm755 "$build/Xwayland" "$stage/usr/bin/Xwayland"
install -Dm755 "$build/redirect" "$stage/opt/asl-x11/redirect"
install -Dm644 "$(dirname "$0")/COPYING" "$stage/usr/share/doc/xwayland/copyright"
install -d -m 755 "$stage/DEBIAN" "$out"
cat > "$stage/DEBIAN/control" <<EOF
Package: xwayland
Version: $version
Architecture: arm64
Section: x11
Priority: optional
Maintainer: ASL <asl@users.noreply.github.com>
Depends: xserver-common, libc6 (>= 2.43), libdecor-0-0, libdrm2 (>= 2.4.116), libbsd0, libmd0, libepoxy0, libgbm1, libgl1, libpixman-1-0, libtirpc3t64, libwayland-client0, libxau6, libxcvt0, libxdmcp6, libxfont2, libxshmfence1, libx11-6, libxcomposite1
Description: Xwayland with ASL graphics integration
EOF
cat > "$stage/DEBIAN/preinst" <<'EOF'
#!/bin/sh
set -eu
path=/usr/bin/Xwayland
owner=$(dpkg-divert --listpackage "$path")
if [ -n "$owner" ]; then
    if [ "$owner" != LOCAL ] ||
       [ "$(dpkg-divert --truename "$path")" != "$path.distrib" ] ||
       ! grep -qxF 'exec /opt/asl-x11/Xwayland -extension MIT-SHM "$@"' "$path"; then
        echo "Xwayland has a diversion that is not managed by ASL" >&2
        exit 1
    fi
    touch /var/lib/dpkg/asl-xwayland-migration
    dpkg-divert --local --no-rename --remove --divert "$path.distrib" "$path"
fi
EOF
cat > "$stage/DEBIAN/postinst" <<'EOF'
#!/bin/sh
set -eu
if [ "$1" = configure ] && [ -f /var/lib/dpkg/asl-xwayland-migration ]; then
    test -x /usr/bin/Xwayland
    rm -f /usr/bin/Xwayland.distrib /opt/asl-x11/Xwayland /var/lib/dpkg/asl-xwayland-migration
fi
EOF
chmod 755 "$stage/DEBIAN/preinst" "$stage/DEBIAN/postinst"
find $stage -type d -exec chmod 755 {} +
dpkg-deb --root-owner-group --build "$stage" "$out/xwayland_${version#*:}_arm64.deb"
