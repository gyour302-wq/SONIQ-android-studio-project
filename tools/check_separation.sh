#!/usr/bin/env bash
# Compiles and runs the pure-Kotlin separation logic check using the Kotlin compiler bundled with Gradle.
# Usage: tools/check_separation.sh [path-to-gradle-lib-dir]
set -euo pipefail
LIB="${1:-/opt/gradle/lib}"
HERE="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(mktemp -d)"
CP="$LIB/kotlin-compiler-embeddable-2.0.21.jar:$LIB/kotlin-stdlib-2.0.21.jar:$LIB/kotlin-script-runtime-2.0.21.jar:$LIB/kotlin-reflect-2.0.21.jar:$LIB/kotlin-daemon-embeddable-2.0.21.jar:$LIB/trove4j-1.0.20200330.jar:$LIB/annotations-24.0.1.jar:$LIB/kotlinx-coroutines-core-jvm-1.6.4.jar"
java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$LIB/kotlin-stdlib-2.0.21.jar" -d "$OUT" \
  "$HERE/separation/src/main/java/com/soniq/separation/SegmentedSeparator.kt" "$HERE/tools/SegmentedSeparatorCheck.kt"
java -cp "$OUT:$LIB/kotlin-stdlib-2.0.21.jar" SegmentedSeparatorCheckKt
