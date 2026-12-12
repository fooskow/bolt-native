#!/usr/bin/env bash
# Builds every engine for Android and records which ones made it into this build.
#
#   scripts/build_engines.sh              all engines
#   scripts/build_engines.sh sdl openrac  only these
#
# An engine that fails does not stop the others: the APK is still built, the failed engine's
# games show "motore non incluso in questa build", and engines-out/assets/engines/manifest.json
# plus the CI summary say exactly what is in the APK. SDL is required (every engine needs it).
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
all=(sdl openrac opengoal)
wanted=("$@")
[ ${#wanted[@]} -eq 0 ] && wanted=("${all[@]}")

mkdir -p "$root/engines-out/assets/engines" "$root/engines-out/jniLibs/arm64-v8a" "$root/build/logs"
declare -A status
for e in "${wanted[@]}"; do
  script="$root/engines/$e/build_android.sh"
  log="$root/build/logs/engine-$e.log"
  if [ ! -x "$script" ]; then status[$e]="missing"; continue; fi
  echo "::group::engine $e"
  if "$script" 2>&1 | tee "$log"; then status[$e]="ok"; else status[$e]="failed"; fi
  echo "::endgroup::"
done

{
  echo '{ "format": 1, "engines": {'
  first=1
  for e in "${!status[@]}"; do
    [ $first -eq 1 ] || echo ','
    first=0
    printf '  "%s": "%s"' "$e" "${status[$e]}"
  done
  echo ''
  echo '} }'
} > "$root/engines-out/assets/engines/manifest.json"

echo "Engines:"
for e in "${!status[@]}"; do echo "  $e: ${status[$e]}"; done
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  { echo "### Motori in questa build"; for e in "${!status[@]}"; do echo "- **$e**: ${status[$e]}"; done; } >> "$GITHUB_STEP_SUMMARY"
fi
[ "${status[sdl]:-ok}" = "ok" ] || { echo "SDL failed: no engine can run" >&2; exit 1; }
exit 0
