$ErrorActionPreference = 'Stop'
# Run from a clean staging directory. NDK r29, Android ARM64, API 35.
$archive = 'libtool-2.6.2.tar.xz'
if (!(Test-Path -LiteralPath $archive)) {
    curl.exe -fsSL "https://mirrors.kernel.org/gnu/libtool/$archive" -o $archive
}
if ((Get-FileHash $archive).Hash -ne '2EF1067C16C97DB930FD740CC9BC3D3BA9A583804AE5AC42CC3E8719E49E191E') {throw 'Invalid GNU Libtool archive'}
tar xf $archive
if ($LASTEXITCODE) { throw 'Extraction failed' }
Push-Location libtool-2.6.2/libltdl
try {
    Copy-Item "$PSScriptRoot/config.h","$PSScriptRoot/preload.c" .
    Copy-Item libltdl/lt__argz_.h libltdl/lt__argz.h
    $cc="$env:ANDROID_HOME/ndk/29.0.14206865/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe"
    & $cc --target=aarch64-linux-android35 -fPIC -shared -O2 -s '-Wl,-soname,libltdl.so,-z,defs,-z,max-page-size=16384' -DHAVE_CONFIG_H -DLTDL -Derror_t=int -DLTDLOPEN=libltdl -I. -Ilibltdl lt__alloc.c lt_dlloader.c lt_error.c ltdl.c slist.c loaders/dlopen.c loaders/preopen.c lt__argz.c preload.c -ldl -o libltdl.so
    if ($LASTEXITCODE) { throw 'NDK build failed' }
} finally {
    Pop-Location
}
