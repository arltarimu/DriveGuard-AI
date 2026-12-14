#!/usr/bin/env bash
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
lib=${KOTLIN_COMPILER_LIBS:?Gradle lib directory}
stdlib=$(find "$lib" -name 'kotlin-stdlib-*.jar' -print -quit)
d="$root/app/src/main/java/com/lyne/adas/l1/replay"
java -cp "$lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$stdlib" -d "$1" "$d"/{ReplayTimeline,ReplayCurveEstimator,EgoForecast,ClosingRate,PathEncounter}.kt "$root/tools/encounter-validation/Compare.kt"
