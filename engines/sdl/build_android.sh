#!/usr/bin/env bash
# Builds the one shared libSDL3.so every engine in Bolt's ":game" process uses (version pinned in
# engines/engines.lock.json, matching the Java glue compiled into the APK).
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME (NDK r27+)}"
src="$root/external/SDL"
build="$root/build/android/sdl"
out="$root/engines-out/jniLibs/arm64-v8a"
mkdir -p "$out"

cmake -S "$src" -B "$build" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_shared \
  -DCMAKE_BUILD_TYPE=Release \
  -DSDL_SHARED=ON -DSDL_STATIC=OFF -DSDL_TEST_LIBRARY=OFF -DSDL_TESTS=OFF -DSDL_EXAMPLES=OFF
cmake --build "$build" --target SDL3-shared
cp -f "$build/libSDL3.so" "$out/"
"$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip --strip-unneeded "$out/libSDL3.so"
echo "SDL3: $(grep -E 'define SDL_(MAJOR|MINOR|MICRO)_VERSION' "$src/include/SDL3/SDL_version.h" | awk '{print $3}' | paste -sd.) -> $out/libSDL3.so"
