$ErrorActionPreference='Stop'
$cc="$env:ANDROID_HOME/ndk/29.0.14206865/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe"
New-Item -ItemType Directory -Force gen/src|Out-Null
$c=@('--target=aarch64-linux-android35','-shared','-fPIC','-O2','-s','-Wl,-z,defs,-z,max-page-size=16384','-Igen')
$f='libffi-3.8.3'
& $cc @c "-I$f/include" "-I$f/src/aarch64" "-I$f/src" "$f/src/prep_cif.c" "$f/src/types.c" "$f/src/raw_api.c" "$f/src/java_raw_api.c" "$f/src/closures.c" "$f/src/tramp.c" "$f/src/aarch64/ffi.c" "$f/src/aarch64/sysv.S" '-Wl,-soname,libffi.so' -o gen/libffi.so
if($LASTEXITCODE){exit 1}
& $cc @c "-I$f/src/aarch64" -fvisibility=hidden -Iwl126/src -Igen/src wl126/src/wayland-util.c wl126/src/connection.c wl126/src/wayland-os.c wl126/src/wayland-server.c wl126/src/wayland-shm.c wl126/src/event-loop.c gen/wayland-protocol.c -Lgen -lffi '-Wl,-soname,libwayland-server.so' -o gen/libwayland-server.so
if($LASTEXITCODE){exit 1}
