#!/bin/sh
# Run from project root with a clean libsndfile checkout and Android NDK r29.
set -eu
src=$(realpath "${1:?libsndfile source checkout}")
test "$(git -C "$src" rev-parse HEAD)" = 72f6af15e8f85157bd622ed45b979025828b7001
git -C "$src" diff --quiet HEAD --
out=build/snd-android
cmake -G Ninja -S "$src" -B "$out" \
 -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
 -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-35 -DCMAKE_BUILD_TYPE=Release \
 -DBUILD_SHARED_LIBS=ON -DENABLE_EXTERNAL_LIBS=OFF -DENABLE_MPEG=OFF \
 -DBUILD_TESTING=OFF -DBUILD_PROGRAMS=OFF -DBUILD_EXAMPLES=OFF -DENABLE_CPACK=OFF -DINSTALL_MANPAGES=OFF
cmake --build "$out" --target sndfile
"$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip --strip-unneeded -o "$out/libsndfile-release.so" "$out/libsndfile.so"
