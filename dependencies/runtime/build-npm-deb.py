"""Repackage the registry's verified npm 10.9.4 tarball as one Debian package."""
import gzip
import hashlib
import io
from pathlib import Path, PurePosixPath
import sys
import tarfile

version = "10.9.4"
source_sha256 = "4bfba8a0c823024d1926ec9d97a37a00eb60fd2adf44b3d34a686fc32e8f51e4"
source, output = map(Path, sys.argv[1:])
if hashlib.sha256(source.read_bytes()).hexdigest() != source_sha256:
    raise SystemExit("Unexpected npm source checksum")

def tar_data(fill):
    raw = io.BytesIO()
    with tarfile.open(fileobj=raw, mode="w", format=tarfile.GNU_FORMAT) as archive:
        fill(archive)
    return gzip.compress(raw.getvalue(), mtime=0)

def add_text(archive, name, contents):
    data = contents.encode()
    member = tarfile.TarInfo(name)
    member.size = len(data)
    member.mode = 0o644
    archive.addfile(member, io.BytesIO(data))

def control(archive):
    add_text(archive, "./control", f"""Package: npm
Version: {version}+asl1
Architecture: all
Maintainer: ASL Runtime <asl-runtime@users.noreply.github.com>
Depends: nodejs (>= 20.5.0), ca-certificates
Section: javascript
Priority: optional
Description: npm CLI for the ASL Ubuntu runtime
 Canonical npm CLI distribution with bundled dependencies.
""")

def payload(archive):
    with tarfile.open(source, "r:gz") as upstream:
        members = upstream.getmembers()
        paths = [PurePosixPath(member.name).relative_to("package") for member in members]
        directories = {"./usr", "./usr/lib", "./usr/lib/asl-npm", "./usr/bin"}
        for path in paths:
            for parent in path.parents:
                if parent.parts:
                    directories.add(f"./usr/lib/asl-npm/{parent}")
        for directory in sorted(directories):
            entry = tarfile.TarInfo(directory)
            entry.type = tarfile.DIRTYPE
            entry.mode = 0o755
            archive.addfile(entry)
        for member in members:
            if member.isdir():
                continue
            parts = PurePosixPath(member.name).parts
            if not parts or parts[0] != "package" or ".." in parts:
                raise ValueError(f"Unexpected npm path: {member.name}")
            if not member.isfile() and not member.isdir():
                raise ValueError(f"Unexpected npm entry: {member.name}")
            member.name = "./usr/lib/asl-npm/" + "/".join(parts[1:])
            member.uid = member.gid = member.mtime = 0
            member.uname = member.gname = "root"
            member.pax_headers = {}
            archive.addfile(member, upstream.extractfile(member) if member.isfile() else None)
    for name in ("npm", "npx"):
        link = tarfile.TarInfo(f"./usr/bin/{name}")
        link.type = tarfile.SYMTYPE
        link.mode = 0o777
        link.linkname = f"../lib/asl-npm/bin/{name}-cli.js"
        archive.addfile(link)

with output.open("wb") as deb:
    deb.write(b"!<arch>\n")
    for name, body in (("debian-binary", b"2.0\n"), ("control.tar.gz", tar_data(control)), ("data.tar.gz", tar_data(payload))):
        deb.write(f"{name:<16}{0:<12}{0:<6}{0:<6}{'100644':<8}{len(body):<10}`\n".encode())
        deb.write(body)
        if len(body) % 2:
            deb.write(b"\n")