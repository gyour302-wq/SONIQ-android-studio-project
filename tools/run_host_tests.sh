#!/usr/bin/env bash
# Builds and runs the three host-side test suites (no Android SDK needed; needs g++ and a JDK).
#   1. C++ DSP engine self-test (15 measured checks at 48 kHz and 44.1 kHz)
#   2. C++ offline Studio processor (tempo, pitch, trim, effect render)
#   3. Kotlin separation logic (segmenting / overlap-add / resampling), if a Gradle install is found
# Usage: tools/run_host_tests.sh [path-to-gradle-lib-dir, e.g. /opt/gradle/lib]
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
CPP="$HERE/app/src/main/cpp"
OUT="$(mktemp -d)"
CXX="${CXX:-g++}"

echo "== DSP engine self-test =="
"$CXX" -O2 -std=c++17 -I"$CPP/dsp" "$CPP/test/host_main.cpp" "$CPP/dsp/engine.cpp" "$CPP/dsp/selftest.cpp" -o "$OUT/dsp_selftest"
"$OUT/dsp_selftest"

echo "== Offline processor test =="
"$CXX" -O2 -std=c++17 -I"$CPP/dsp" "$CPP/test/offline_test.cpp" "$CPP/dsp/engine.cpp" "$CPP/dsp/offline.cpp" -o "$OUT/offline_test"
"$OUT/offline_test"

LIB="${1:-}"
if [ -z "$LIB" ]; then
  for c in /opt/gradle/lib /opt/gradle-*/lib; do [ -f "$c/kotlin-compiler-embeddable-2.0.21.jar" ] && LIB="$c" && break; done
fi
if [ -n "$LIB" ]; then
  echo "== Separation logic check (Kotlin, JVM) =="
  "$HERE/tools/check_separation.sh" "$LIB"
else
  echo "(skipping Kotlin separation check: pass the lib/ directory of a Gradle 8.14 install containing kotlin-compiler-embeddable-2.0.21.jar)"
fi
