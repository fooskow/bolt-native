#!/usr/bin/env bash
# Builds OpenGOAL for Android (Jak 1/2/3) for Bolt:
#   libbolt-og-gk.so          the game (SDL_main), loaded by EngineActivity
#   libbolt-og-extractor.so   decompiler + GOAL compiler, run on the Thor at setup with
#                             --instruction-set arm64
#
# Source tree: OpenGOAL at Ottsel's pin + Ottsel's patch (OpenGL ES renderer, ARM64 work), then
# Bolt's hooks and ARM64 emitter fixes (apply_bolt_hooks.py, verified on this tree), then Bolt's
# pinned SDL in place of the vendored one. Android-specific CMake comes from android.cmake.
#
# STATUS: experimental. The pieces are verified separately (hooks compile in OpenGOAL's own build,
# emitter fixes pass OpenGOAL's ARM64 emitter tests, Ottsel's GLES renderer runs on iOS), but
# the Android build as a whole needs iteration on a device: see docs/MOTORI.md, "OpenGOAL".
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME (NDK r27+)}"
ext="$root/external"
work="$ext/opengoal-android"
out="$root/engines-out/jniLibs/arm64-v8a"
mkdir -p "$out"

OTTSEL_BASE=641fb572e876750d8618434d9f7c1a531b43b366   # ottsel/patches/README.md
if [ ! -f "$work/.bolt-ready" ]; then
  rm -rf "$work"
  git init -q "$work"
  git -C "$work" remote add origin https://github.com/open-goal/jak-project
  git -C "$work" fetch -q --depth 1 origin "$OTTSEL_BASE"
  git -C "$work" checkout -q FETCH_HEAD
  git -C "$work" apply --binary "$ext/ottsel/patches/ottsel-jak-project.patch"
  python3 "$root/engines/opengoal/apply_bolt_hooks.py" "$work"
  # OpenGOAL forces curl onto OpenSSL off Windows; Android has no system OpenSSL and the game
  # needs no HTTPS, so on Android curl is built without SSL.
  python3 - "$work/CMakeLists.txt" <<'PY'
import sys
p = sys.argv[1]
s = open(p).read()
old = "    set(CURL_USE_OPENSSL ON)\n"
assert s.count(old) == 1, "OpenGOAL CMakeLists: curl OpenSSL anchor not found"
s = s.replace(old, "    if(ANDROID)\n        set(CURL_ENABLE_SSL OFF)\n        set(CURL_USE_OPENSSL OFF)\n    else()\n        set(CURL_USE_OPENSSL ON)\n    endif()\n")
open(p, "w").write(s)
PY
  rm -rf "$work/third-party/SDL"
  cp -a "$ext/SDL" "$work/third-party/SDL"
  touch "$work/.bolt-ready"
fi
# Android adaptations (native GLES context, ARM64 stubs, static link with shared SDL). Idempotent,
# so it also brings an older cached tree up to date.
python3 "$root/engines/opengoal/patch_android.py" "$work"

# OpenGOAL vendors libcurl (update checks, Discord); Android has no system OpenSSL, and the game
# needs no HTTPS, so curl is built without SSL.
# Host tools OpenGOAL generates code with are built by its CMake for the host automatically only
# in native builds; the Android build compiles the runtime and the extractor, and the GOAL game
# code itself is compiled on the device by the extractor (--compile --instruction-set arm64).
build="$root/build/android/opengoal"
cmake -S "$work" -B "$build" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_shared \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_PROJECT_INCLUDE="$root/engines/opengoal/android.cmake" \
  -DSDL_X11=OFF -DSDL_WAYLAND=OFF \
  -DCURL_ENABLE_SSL=OFF -DCURL_USE_OPENSSL=OFF -DCURL_USE_LIBPSL=OFF -DCURL_USE_LIBSSH2=OFF -DUSE_LIBIDN2=OFF
cmake --build "$build" --target bolt-og-gk extractor -- -k 0

strip="$(ls "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip | head -1)"
cp -f "$build/libbolt-og-gk.so" "$out/libbolt-og-gk.so"
cp -f "$(find "$build" -name extractor -type f -perm -u+x | head -1)" "$out/libbolt-og-extractor.so"
"$strip" --strip-unneeded "$out/libbolt-og-gk.so" "$out/libbolt-og-extractor.so"
# The project folder (--proj-path) the extractor and gk read at run time: the decompiled GOAL
# source it compiles on the device, the decompiler configs, and the files gk loads from the tree
# (renderer shaders, fonts, custom assets). Unpacked by EngineInstaller into ${ENGINE_DIR}.
assets="$root/engines-out/assets/engines"
mkdir -p "$assets"
# The renderer's shaders go in as GLSL ES 3.00, translated at build time with Ottsel's script
# (glslang + SPIRV-Cross, every result validated as ES); gk reads them via BOLT_OG_SHADER_ROOT or
# the project folder (game/bolt_android_glue.cpp).
stage="$root/build/android/opengoal-shaders"
rm -rf "$stage" && mkdir -p "$stage/game/graphics/opengl_renderer/shaders"
python3 "$ext/ottsel/scripts/translate-gl-shaders.py" "$work/game/graphics/opengl_renderer/shaders" \
  "$stage/game/graphics/opengl_renderer/shaders"
( cd "$work" && rm -f "$assets/opengoal-project.zip" && \
  zip -qr "$assets/opengoal-project.zip" goal_src decompiler/config custom_assets game/assets \
      -x "*.git*" )
( cd "$stage" && zip -qr "$assets/opengoal-project.zip" game/graphics/opengl_renderer/shaders )
echo "OpenGOAL: gk, extractor and project bundle ($(du -h "$assets/opengoal-project.zip" | cut -f1)) ready"
