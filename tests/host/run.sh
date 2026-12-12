#!/usr/bin/env bash
# Builds and runs Bolt's host tests (disc reader + telemetry) with the system compiler.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
out="${TMPDIR:-/tmp}/bolt-host-tests"
mkdir -p "$out/discs"

crc="$(python3 "$here/make_test_discs.py" "$out/discs")"
cpp="$root/app/src/main/cpp"
cc -std=c11 -O2 -Wall -Wextra -Werror -I"$cpp/include" -c "$cpp/telemetry/telemetry.c" -o "$out/telemetry.o"
c++ -std=c++20 -O2 -Wall -Wextra -Werror -I"$cpp" -I"$cpp/include" \
    "$here/test_disc.cpp" "$cpp/disc/disc.cpp" "$out/telemetry.o" -lz -o "$out/test_disc"
"$out/test_disc" "$out/discs" "$crc"
