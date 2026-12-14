#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 ]]; then
    printf '%s\n' "Usage: bash tools/lane-validation/run.sh CLIP_DIRECTORY OUTPUT_DIRECTORY" >&2
    exit 2
fi
clips="$(cd "$1" && pwd)"
mkdir -p "$2"
output="$(cd "$2" && pwd)"
tool_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
source_dir="$tool_dir/../../app/src/main/java/com/lyne/adas/l1"

clips_to_review=(curves yellow challenge)
if [[ -f "$clips/holdout-12s.mp4" ]]; then
    clips_to_review+=(holdout)
fi
if [[ -f "$clips/hard-12s.mp4" ]]; then clips_to_review+=(hard); fi
if [[ -f "$clips/bendnext-12s.mp4" ]]; then clips_to_review+=(bendnext); fi
if [[ -f "$clips/bendfinal-12s.mp4" ]]; then clips_to_review+=(bendfinal); fi
if [[ -f "$clips/bendend-12s.mp4" ]]; then clips_to_review+=(bendend); fi
inputs=()
for clip in "${clips_to_review[@]}"; do
    video="$clips/$clip-12s.mp4"
    raw="$output/$clip.rgb"
    ffmpeg -nostdin -v error -y -i "$video" -map 0:v:0 \
        -vf "select='not(mod(n,5))',scale=192:108" -fps_mode passthrough -pix_fmt rgb24 -f rawvideo "$raw"
    ffprobe -v error -select_streams v:0 -show_entries frame=best_effort_timestamp_time -of json "$video" |
        python3 -c 'import json, sys; from decimal import Decimal; print(*(int(Decimal(f["best_effort_timestamp_time"]) * 1000000) for f in json.load(sys.stdin)["frames"][::5]), sep="\n")' > "$raw.us"
    inputs+=("$raw")
done

sources=(
    "$source_dir/inference/LaneLineCore.kt" "$source_dir/inference/LaneLines.kt"
    "$source_dir/replay/ReplayTimeline.kt" "$source_dir/replay/ReplayLaneEvidence.kt"
    "$source_dir/replay/ReplayCurveEstimator.kt" "$tool_dir/ProbeCurves.kt"
)
if [[ -n "${KOTLIN_COMPILER_LIBS:-}" ]]; then
    kotlin_stdlib="$(find "$KOTLIN_COMPILER_LIBS" -maxdepth 1 -name 'kotlin-stdlib-*.jar' -print -quit)"
    java -cp "$KOTLIN_COMPILER_LIBS/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
        -classpath "$kotlin_stdlib" -d "$output/probe.jar" "${sources[@]}"
    runtime="$output/probe.jar:$kotlin_stdlib"
else
    kotlinc -include-runtime -d "$output/probe.jar" "${sources[@]}"
    runtime="$output/probe.jar"
fi

header=clip,request_us,selected_pts_us,baseline_left,baseline_right,candidate_left,candidate_right,band,visibility_limited,limit_reason,boosted,center_path
printf '%s\n' "$header" > "$output/comparison.csv"
args=()
if [[ "${COMPARE_LOW_CONTRAST:-0}" = 1 ]]; then args+=(--compare-low-contrast); fi
java -cp "$runtime" com.lyne.adas.l1.replay.ProbeCurvesKt "${args[@]}" "${inputs[@]}" >> "$output/comparison.csv"
python3 "$tool_dir/score.py" "$tool_dir/public-road-labels.csv" "$output/comparison.csv" \
    --details "$output/point-results.csv" > "$output/score.json"
if [[ -f "$clips/holdout-12s.mp4" ]]; then
    python3 "$tool_dir/score.py" "$tool_dir/white-right-labels.csv" "$output/comparison.csv" \
        --details "$output/holdout-point-results.csv" > "$output/holdout-score.json"
fi
if [[ -f "$clips/hard-12s.mp4" ]]; then
    python3 "$tool_dir/score.py" "$tool_dir/hard-labels.csv" "$output/comparison.csv" \
        --details "$output/hard-point-results.csv" > "$output/hard-score.json"
fi
if [[ -f "$clips/bendnext-12s.mp4" ]]; then
    python3 "$tool_dir/score.py" "$tool_dir/bend-next-labels.csv" "$output/comparison.csv" \
        --details "$output/next-point-results.csv" > "$output/next-score.json"
fi
if [[ -f "$clips/bendfinal-12s.mp4" ]]; then
    python3 "$tool_dir/score.py" "$tool_dir/bend-final-labels.csv" "$output/comparison.csv" \
        --details "$output/final-point-results.csv" > "$output/final-score.json"
fi
if [[ -f "$clips/bendend-12s.mp4" ]]; then
    python3 "$tool_dir/score.py" "$tool_dir/bend-end-labels.csv" "$output/comparison.csv" \
        --details "$output/end-point-results.csv" > "$output/end-score.json"
fi
