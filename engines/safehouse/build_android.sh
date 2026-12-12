#!/usr/bin/env bash
# Builds SafeHouse (Sly Cooper 1, 2 and 3: native ports) for Bolt, following SafeHouse's own Android
# recipe (scripts/android/build-package.py) with Bolt's NDK:
#   libsafehouse.so            the SafeHouse launcher program (used headless by Bolt: --install / --play)
#   libcane-extractor.so       the disc installer
#   libSly1/2/3-Release.so     the games
#   libav*.so, libswscale.so   FFmpeg (LGPL, shared, as upstream ships it)
#   libSDL2.so                 sdl2-compat over Bolt's libSDL3.so (SafeHouse's native code is written
#                              against SDL2; one SDL Java glue, SDL3's, serves the whole APK)
# and SafeHouse's Java layer, prepared for Bolt's package (prepare_java.py), under engines-out/safehouse.
#
# Bentley's Hackpack (a PS3 game) is left out. The OpenXR loader (VR on Meta Quest only) is left out.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME}"
ext="$root/external"
src="$ext/safehouse"
compat="$ext/sdl2-compat"
work="$root/build/android/safehouse"
deps="$work/deps"
native="$work/native"
out="$root/engines-out/jniLibs/arm64-v8a"
mkdir -p "$work" "$out"
jobs="$(nproc 2>/dev/null || echo 4)"

# Sly 1's level tools live in SafeHouse's Sly1/ submodule (FridiNaTor1/Sly1-safehouse).
if [ ! -f "$src/Sly1/File Extractor GUI/NativeTools/PalExtractor/PalIsoExtractor.cpp" ]; then
  git -C "$src" submodule update --init --recursive --depth 1
fi
# Bolt's adaptations (install progress for the game page).
python3 "$root/engines/safehouse/patch_android.py" "$src"

# 1. SafeHouse's pinned dependencies (FFmpeg, SDL2 2.30.11 for its headers and CMake package, FAudio),
#    checked by sha256, built by its own script for this NDK.
python3 "$src/scripts/android/bootstrap-dependencies.py" --sdk "${ANDROID_HOME:-$ANDROID_SDK_ROOT}" \
  --ndk "$ANDROID_NDK_HOME" --abi arm64-v8a --prefix "$deps" --parallel "$jobs"
install="$deps/arm64-v8a/install"

# 2. sdl2-compat in place of the real libSDL2.so: SafeHouse compiles against SDL2's headers (stable
#    ABI) and runs on sdl2-compat, which forwards to Bolt's shared libSDL3.so.
cmake -S "$compat" -B "$work/sdl2compat.build" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DCMAKE_BUILD_TYPE=Release \
  -DSDL3_INCLUDE_DIRS="$ext/SDL/include" -DSDL2COMPAT_TESTS=OFF -DSDL2COMPAT_INSTALL=OFF -DSDL2COMPAT_X11=OFF
cmake --build "$work/sdl2compat.build" --target SDL2
compat_so="$(find "$work/sdl2compat.build" -maxdepth 2 -name 'libSDL2.so' -print -quit)"
test -n "$compat_so"

# 3. SafeHouse itself, configured as build-package.py does (c++_shared, like every Bolt engine).
cmake -S "$src" -B "$native" -G Ninja -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_shared \
  -DCANE_ANDROID_DEPENDENCY_ROOT="$install" -DCANE_BUILD_BENTLEY=OFF \
  -DCANE_BUILD_SLY1=ON -DCANE_BUILD_SLY3=ON
cmake --build "$native" --parallel "$jobs" -- -k 0

strip="$(ls "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip | head -1)"
for lib in libsafehouse.so libcane-extractor.so libSly1-Release.so libSly2-Release.so libSly3-Release.so; do
  test -f "$native/lib/$lib" || { echo "SafeHouse: $lib not built" >&2; exit 1; }
  cp -f "$native/lib/$lib" "$out/$lib"
done
for lib in libavcodec.so libavformat.so libavutil.so libswscale.so; do
  cp -f "$install/lib/$lib" "$out/$lib"
done
cp -f "$compat_so" "$out/libSDL2.so"
for lib in libsafehouse.so libcane-extractor.so libSly1-Release.so libSly2-Release.so libSly3-Release.so \
           libavcodec.so libavformat.so libavutil.so libswscale.so libSDL2.so; do
  "$strip" --strip-unneeded "$out/$lib"
done

# 4. The Java layer and its two resources, for Gradle (app/build.gradle.kts picks engines-out/safehouse up).
python3 "$root/engines/safehouse/prepare_java.py" "$src" "$root/engines-out/safehouse"
mkdir -p "$root/engines-out/assets/safehouse-licenses"
cp -a "$src/licenses/." "$root/engines-out/assets/safehouse-licenses/"
cp -f "$src/THIRD_PARTY_NOTICES.md" "$root/engines-out/assets/safehouse-licenses/"
echo "SafeHouse: launcher, extractor, Sly 1-3 and the Java layer ready"
