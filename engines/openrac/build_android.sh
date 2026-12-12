#!/usr/bin/env bash
# Builds OpenRAC's Android game libraries and setup bundle with OpenRAC's own tool
# (tools/build_android.py --no-apk), then hands Bolt what it needs:
#   engines-out/jniLibs/arm64-v8a/libopenrac-*.so, libopenrac-python.so, libpython*.so, ...
#   engines-out/assets/engines/openrac.zip     (OpenRAC's bundle, read by EngineInstaller)
#   engines-out/assets/engines/mods/bolt-companion.zip   (Bolt's companion mod, android-arm64)
#
# Excluded on purpose (Bolt ships its own, one copy per APK): libSDL3.so, libc++_shared.so and
# libadrenotools' hook libraries.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME (NDK r27+)}"
openrac="$root/external/openrac"
out_libs="$root/engines-out/jniLibs/arm64-v8a"
out_assets="$root/engines-out/assets/engines"
mkdir -p "$out_libs" "$out_assets/mods"

# OpenRAC builds every playable disc by default (rac1 pal/ntsc/pal1/jp, rac2 ntsc/pal/ntsc2).
games="${OPENRAC_GAMES:-}"

# Maven Central often answers python-urllib with 429. Pre-fetch Chaquopy's Python into the folder
# build_android.py checks first (it verifies the SHA-256 itself), trying Google's mirror of Maven
# Central before the origin, with curl's own backoff.
dl="$openrac/build/android/downloads"; mkdir -p "$dl"
pkg=$(python3 -c 'import re,sys; print(re.search(r"PYTHON_PACKAGE = \"([^\"]+)\"", open(sys.argv[1]).read())[1])' "$openrac/tools/build_android.py")
for name in arm64-v8a stdlib; do
  f="target-$pkg-$name.zip"; [ -s "$dl/$f" ] && continue
  cache="${BOLT_DL_CACHE:-$HOME/.cache/bolt-downloads}"; mkdir -p "$cache"
  [ -s "$cache/$f" ] && { cp "$cache/$f" "$dl/$f"; continue; }
  for base in https://maven-central.storage-download.googleapis.com/maven2 https://repo1.maven.org/maven2; do
    curl -fsSL --retry 5 --retry-delay 20 --retry-all-errors -A "bolt-native-ci" \
      -o "$dl/$f.part" "$base/com/chaquo/python/target/$pkg/$f" && mv "$dl/$f.part" "$dl/$f" && cp "$dl/$f" "$cache/$f" && break
  done
done
( cd "$openrac" && python3 tools/build_android.py $games --no-apk --release )

gen="$openrac/launcher/src-tauri/gen/android/app/src/main"
shopt -s nullglob
for so in "$gen"/jniLibs/arm64-v8a/*.so; do
  case "$(basename "$so")" in
    libSDL3.so|libc++_shared.so|libhook_impl.so|libmain_hook.so|libfile_redirect_hook.so|libgsl_alloc_hook.so) continue ;;
  esac
  cp -f "$so" "$out_libs/"
done
bundle="$(find "$gen" -name openrac.zip -print -quit)"
[ -n "$bundle" ] || { echo "OpenRAC bundle (openrac.zip) not produced" >&2; exit 1; }
cp -f "$bundle" "$out_assets/openrac.zip"

# Bolt's companion mod, built for android-arm64 against this OpenRAC's SDK and packaged by its tool.
mod="$root/engines/openrac/mods/bolt-companion"
mb="$root/build/android/bolt-companion"
cmake -S "$mod" -B "$mb" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_shared -DCMAKE_BUILD_TYPE=Release \
  -DOpenRACMod_DIR="$openrac/sdk/cmake" -DBOLT_INCLUDE="$root/app/src/main/cpp/include"
cmake --build "$mb"
python3 "$openrac/sdk/tools/package_mod.py" "$mb/package/bolt_companion" -o "$mb/dist"
cp -f "$(ls "$mb"/dist/bolt-companion-*.zip | head -1)" "$out_assets/mods/bolt-companion.zip"

echo "OpenRAC: $(ls "$out_libs"/libopenrac-*.so | wc -l) libraries, bundle and companion mod ready"
