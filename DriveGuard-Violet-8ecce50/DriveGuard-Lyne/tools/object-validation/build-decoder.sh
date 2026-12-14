#!/usr/bin/env bash
set -euo pipefail
if [[ $# != 1 ]]; then
    printf '%s\n' 'Usage: bash tools/object-validation/build-decoder.sh output.jar' >&2
    exit 2
fi
tool_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
code="$tool_dir/../../app/src/main/java/com/lyne/adas/l1"
sources=(
    "$code/inference"/{DetectionResult,LabelMap,RiderMerge,ObjectOutputDecoder}.kt
    "$code/fusion"/{ObjectTracker,RangeEstimator,RangeKalman,ScaleRateEstimator}.kt
    "$code/calibration/CameraGeometry.kt"
    "$code/replay"/{ReplayWorldModel,ReplayTimeline,ReplayCurveEstimator}.kt
    "$tool_dir"/{DecodeObjects,ReplayTracks}.kt
)
if [[ -n "${KOTLIN_COMPILER_LIBS:-}" ]]; then
    stdlib="$(find "$KOTLIN_COMPILER_LIBS" -maxdepth 1 -name 'kotlin-stdlib-*.jar' -print -quit)"
    java -cp "$KOTLIN_COMPILER_LIBS/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
        -classpath "$stdlib" -d "$1" "${sources[@]}"
else
    kotlinc -include-runtime -d "$1" "${sources[@]}"
fi
