#!/usr/bin/env bash
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
out=$3
mkdir -p "$out"
lib=${KOTLIN_COMPILER_LIBS:?Gradle lib directory}
stdlib=$(find "$lib" -name 'kotlin-stdlib-*.jar' -print -quit)
d="$root/app/src/main/java/com/lyne/adas/l1/replay"
java -cp "$lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$stdlib" -d "$out/ego.jar" "$d"/{ReplayTimeline,ReplayCurveEstimator,EgoForecast}.kt "$root/tools/ego-validation/Evaluate.kt" "$root/tools/ego-validation/ProjectionAudit.kt"
java -cp "$out/ego.jar:$stdlib" com.lyne.adas.l1.replay.EvaluateKt "$1" "$2" > "$out/positions.csv"
