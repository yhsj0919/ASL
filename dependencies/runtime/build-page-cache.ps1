param([string]$Ndk = "$env:ANDROID_HOME/ndk/30.0.16248370")
$ErrorActionPreference = 'Stop'
$cc = Join-Path $Ndk 'toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe'
$out = Join-Path $PSScriptRoot '../../app/src/main/jniLibs/arm64-v8a/libaslpagecache.so'
& $cc --target=aarch64-linux-android35 -shared -fPIC -Wall -Werror -O2 '-Wl,-z,max-page-size=16384' -o $out "$PSScriptRoot/page-cache.c"
if ($LASTEXITCODE) { throw "Android page cache build failed ($LASTEXITCODE)" }
