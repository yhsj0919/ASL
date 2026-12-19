param(
    [Parameter(Mandatory)][string]$NativeSource,
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$OutputRoot
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path "$PSScriptRoot/../..").Path
$patchDir = "$repo/dependencies/patches/native"
$patches = @("asl-native-verified-baseline.patch", "asl-dmabuf-gpu-acquire.patch", "asl-compositor-lifetime.patch", "asl-hdr-sdr-fallback.patch", "asl-display-p3-sdr.patch")
$revision = 'c6169cba808d82f4d247b00bf01827506c1db54d'
if (!$OutputRoot) {
    $OutputRoot = "$repo/app/src/main/jniLibs/arm64-v8a"
    $manifestPath = "$PSScriptRoot/compositor-build.json"
} else {
    $manifestPath = "$OutputRoot/compositor-build.json"
}
$ndk = "$Sdk/ndk/30.0.16248370"
$cmake = "$Sdk/cmake/3.22.1/bin"
$work = "$repo/build/asl-native/$([guid]::NewGuid())"
$source = "$work/source"
New-Item -ItemType Directory -Path $source -Force | Out-Null
function Get-Sha256([string]$Path) {
    $stream = [IO.File]::OpenRead($Path)
    $algorithm = [Security.Cryptography.SHA256]::Create()
    try { return ([BitConverter]::ToString($algorithm.ComputeHash($stream))).Replace('-', '').ToLowerInvariant() }
    finally { $stream.Dispose(); $algorithm.Dispose() }
}
function Invoke-Checked($Program, [string[]]$Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE) { throw "$Program failed ($LASTEXITCODE)" }
}
Invoke-Checked git @('-C', $NativeSource, 'archive', '--format=zip', "--output=$work/source.zip",
    $revision, 'app/src/main/cpp', 'tools/gpuload/src')
Invoke-Checked tar.exe @('-xf', "$work/source.zip", '-C', $source)
Invoke-Checked git @('-C', $source, 'init', '--quiet')
foreach ($patch in $patches) {
    Invoke-Checked git @('-C', $source, 'apply', '--whitespace=nowarn', "$patchDir/$patch")
}
# This standalone target does not use the OpenXR package wired by upstream Gradle.
$cmakelists = "$source/app/src/main/cpp/CMakeLists.txt"
$text = [IO.File]::ReadAllText($cmakelists)
if (!$text.Contains('add_subdirectory(questxr)')) { throw 'Unexpected upstream CMake layout' }
[IO.File]::WriteAllText($cmakelists, $text.Replace('add_subdirectory(questxr)', ''))
Invoke-Checked "$cmake/cmake.exe" @('-S', "$source/app/src/main/cpp", '-B', "$work/obj", '-G', 'Ninja',
    "-DCMAKE_MAKE_PROGRAM=$cmake/ninja.exe", "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake",
    '-DANDROID_ABI=arm64-v8a', '-DANDROID_PLATFORM=android-26', '-DANDROID_STL=c++_shared', '-DCMAKE_BUILD_TYPE=Debug')
Invoke-Checked "$cmake/cmake.exe" @('--build', "$work/obj", '--target', 'droiddeckwayland', '--parallel', '6')
$library = "$work/obj/waylandcomp/libdroiddeckwayland.so"
$nm = "$ndk/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-nm.exe"
$symbols = & $nm -D --defined-only $library
if ($LASTEXITCODE -or !($symbols -match 'WaylandCompositor_nativeSetSessionDpi$') -or
        !($symbols -match 'WaylandCompositor_nativeHostPresented$') -or
        !($symbols -match 'WaylandCompositor_nativeFinish$')) { throw 'ASL compositor JNI exports are missing' }
if (!(Select-String -Quiet -LiteralPath "$source/app/src/main/cpp/waylandcomp/src/compositor.c" -Pattern 'DMA_BUF_IOCTL_EXPORT_SYNC_FILE')) {
    throw 'Ordinary compositor acquire-fence patch is missing'
}
New-Item -ItemType Directory -Path $OutputRoot -Force | Out-Null
Copy-Item -LiteralPath $library -Destination "$OutputRoot/libdroiddeckwayland.so"
$manifest = [ordered]@{ revision = $revision; patches = [ordered]@{}; library = (Get-Sha256 $library) }
foreach ($patch in $patches) { $manifest.patches[$patch] = (Get-Sha256 "$patchDir/$patch") }
[IO.File]::WriteAllText($manifestPath, ($manifest | ConvertTo-Json) + [char]10)
