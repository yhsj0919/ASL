"""Build an ARM64, 16 KB-aligned JNI replacement for the stock Termux AAR."""
from pathlib import Path
from subprocess import run
from sys import argv
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile

if len(argv) != 4:
    raise SystemExit("usage: rebuild.py <NDK clang> <stock emulator AAR> <output AAR>")
clang, stock, output = argv[1:]
source = Path(__file__).with_name("termux.c")
with TemporaryDirectory() as directory:
    library = Path(directory) / "libtermux.so"
    run([
        clang, "--target=aarch64-linux-android24", "-O2", "-fPIC", "-shared",
        "-Wl,-z,max-page-size=16384", "-Wl,-soname,libtermux.so",
        str(source), "-o", str(library), "-llog",
    ], check=True)
    with ZipFile(stock) as original, ZipFile(output, "w", ZIP_DEFLATED) as rebuilt:
        for entry in original.infolist():
            if not entry.filename.startswith("jni/"):
                rebuilt.writestr(entry, original.read(entry))
        rebuilt.write(library, "jni/arm64-v8a/libtermux.so")
