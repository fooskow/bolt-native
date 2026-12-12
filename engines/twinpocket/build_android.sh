#!/usr/bin/env bash
# Builds TwinPocket (Crash Twinsanity, native Android ARM64 port) for Bolt:
#   libbolt-twinsanity.so   TwinPocket's runner + NativeEE engine + game module (upstream libmain.so),
#                           entered through SDL_main by EngineActivity
#   libSDL2.so              sdl2-compat: the SDL2 API TwinPocket is written against, forwarding to the
#                           one libSDL3.so every Bolt engine shares (one SDLActivity for all engines)
#
# The upstream recipe is followed step for step (TwinPocket's .github/workflows/android-game-arm64.yml):
# the pinned wasm toolchain, FFmpeg (static, LGPL recipe), then the android-arm64-game preset. The only
# difference is the SDL2 package: sdl2-compat over Bolt's SDL3 instead of a separate SDL2.
#
# The runner takes the disc as `--te-iso <path>` and keeps its files in the app's storage
# (files/game for ps2r.ini and memory cards), exactly as in the TwinPocket app.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME}"
ext="$root/external"
src="$ext/twinpocket"
compat="$ext/sdl2-compat"
deps="$root/build/android/twinpocket-deps"
out="$root/engines-out/jniLibs/arm64-v8a"
mkdir -p "$deps" "$out"

# 1. sdl2-compat for arm64-v8a, against Bolt's SDL3 headers (it loads libSDL3.so at run time).
cmake -S "$compat" -B "$deps/sdl2compat.build" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$deps/sdl2" \
  -DSDL3_INCLUDE_DIRS="$ext/SDL/include" -DSDL2COMPAT_TESTS=OFF -DSDL2COMPAT_X11=OFF
cmake --build "$deps/sdl2compat.build"
cmake --install "$deps/sdl2compat.build"
test -f "$deps/sdl2/lib/libSDL2.so"
sdl2_cmake="$(dirname "$(find "$deps/sdl2" -name SDL2Config.cmake | head -1)")"

# 2. The pinned wasm toolchain (wasi-sdk + wabt, checked by sha256) and FFmpeg, as upstream does.
( cd "$src" && tools/fetch_toolchain.sh )
ANDROID_API=24 bash "$src/tools/android/ffmpeg_android.sh" "$deps/ffmpeg"

# 3. The game: the upstream preset, with sdl2-compat as its SDL2 package.
( cd "$src" && cmake --preset android-arm64-game \
    -DTE_ANDROID_SDL2_DIR="$sdl2_cmake" -DTE_ANDROID_FFMPEG_PREFIX="$deps/ffmpeg" )
( cd "$src" && cmake --build --preset android-arm64-game -- -k 0 )

lib="$src/build-android-arm64-game/libmain.so"
test -f "$lib"
strip="$(ls "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip | head -1)"
cp -f "$lib" "$out/libbolt-twinsanity.so"
cp -f "$deps/sdl2/lib/libSDL2.so" "$out/libSDL2.so"
"$strip" --strip-unneeded "$out/libbolt-twinsanity.so" "$out/libSDL2.so"
echo "TwinPocket: libbolt-twinsanity.so ($(du -h "$out/libbolt-twinsanity.so" | cut -f1)) and sdl2-compat ready"
