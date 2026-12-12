#!/usr/bin/env bash
# Builds Jak II and Jak 3 for Android (Bolt engine "opengoal2"):
#   libbolt-og2-gk.so          the game (SDL_main), loaded by EngineActivity
#   libbolt-og2-extractor.so   decompiler + GOAL compiler, run on the Thor with --instruction-set arm64
#
# Source tree: OpenGOAL's Switch port (jak-project-switch: ARM64 GOAL bridges and mips2c trampolines
# for all three games, jak2/jak3 fixes found on real hardware) built as Linux AArch64, plus Ottsel's
# additive OpenGL ES layer (compat macros, ES shims, GLSL ES shader translation) and a native
# OpenGL ES 3.2 context (patch_android.py). Jak 1 stays on the Ottsel-based engine ("opengoal").
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME}"
ext="$root/external"
work="$ext/opengoal2-android"
out="$root/engines-out/jniLibs/arm64-v8a"
mkdir -p "$out"

if [ ! -f "$work/.bolt-ready" ]; then
  rm -rf "$work"
  cp -a "$ext/jak-project-switch" "$work"
  rm -rf "$work/.git"
  rm -rf "$work/third-party/SDL"
  cp -a "$ext/SDL" "$work/third-party/SDL"
  touch "$work/.bolt-ready"
fi
python3 "$root/engines/opengoal2/patch_android.py" "$work" "$ext/ottsel/patches/ottsel-jak-project.patch"

build="$root/build/android/opengoal2"
cmake -S "$work" -B "$build" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_shared \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_PROJECT_INCLUDE="$root/engines/opengoal2/android.cmake" \
  -DSDL_X11=OFF -DSDL_WAYLAND=OFF \
  -DCURL_ENABLE_SSL=OFF -DCURL_USE_OPENSSL=OFF -DCURL_USE_LIBPSL=OFF -DCURL_USE_LIBSSH2=OFF -DUSE_LIBIDN2=OFF
cmake --build "$build" --target bolt-og-gk extractor -- -k 0

strip="$(ls "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip | head -1)"
cp -f "$build/libbolt-og-gk.so" "$out/libbolt-og2-gk.so"
cp -f "$(find "$build" -name extractor -type f -perm -u+x | head -1)" "$out/libbolt-og2-extractor.so"
"$strip" --strip-unneeded "$out/libbolt-og2-gk.so" "$out/libbolt-og2-extractor.so"

# Shaders as GLSL ES 3.00 with Jak II / Jak 3 constants (Shader.cpp substitutes them on desktop).
assets="$root/engines-out/assets/engines"
mkdir -p "$assets"
tool="$root/build/android/translate-gl-shaders-jak2.py"
python3 - "$ext/ottsel/scripts/translate-gl-shaders.py" "$tool" <<'PY'
import sys
src = open(sys.argv[1]).read()
old = 'JAK1 = {"HEIGHT_SCALE": "1.0", "SCISSOR_HEIGHT": "448.0", "SCISSOR_ADJUST": "(512.0 / 448.0)"}'
assert old in src, "translate-gl-shaders.py: constants line changed"
src = src.replace(old, 'JAK1 = {"HEIGHT_SCALE": "0.5", "SCISSOR_HEIGHT": "416.0", "SCISSOR_ADJUST": "(512.0 / 416.0)"}')
open(sys.argv[2], "w").write(src)
PY
stage="$root/build/android/opengoal2-shaders"
rm -rf "$stage" && mkdir -p "$stage/game/graphics/opengl_renderer/shaders"
python3 "$tool" "$work/game/graphics/opengl_renderer/shaders" "$stage/game/graphics/opengl_renderer/shaders"
( cd "$work" && rm -f "$assets/opengoal2-project.zip" && \
  zip -qr "$assets/opengoal2-project.zip" goal_src decompiler/config custom_assets game/assets -x "*.git*" )
( cd "$stage" && zip -qr "$assets/opengoal2-project.zip" game/graphics/opengl_renderer/shaders )
echo "OpenGOAL (Jak II / Jak 3): gk, extractor and project bundle ($(du -h "$assets/opengoal2-project.zip" | cut -f1)) ready"
