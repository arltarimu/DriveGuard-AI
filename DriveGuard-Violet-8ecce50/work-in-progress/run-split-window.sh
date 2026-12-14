#!/usr/bin/env bash
set -euo pipefail
# Run from project root. Input is one FFV1 window from clip.py per sequence.
dir=$1
cp=$2
secondary=$3
shift 3
assets=app/src/main/assets/models
for seq in "$@"; do
    base="$dir/seq$seq-full--triple"
    python tools/object-validation/replay.py "$dir/seq$seq.mkv" --model "$assets/object_yolov8n_int8.tflite" \
        --labels "$assets/object_labels.txt" --triple --decoder-classpath "$cp" --output "$base.ndjson" >"$base.json"
    python tools/encounter-validation/split_budget.py --gated "$dir" "$dir" "$secondary" "$seq" > "$dir/gate-$seq.json"
    for mode in triple verified; do
        base="$dir/seq$seq-full--$mode"
        python tools/object-validation/track.py "$base.ndjson" "$base-track.ndjson" --decoder-classpath "$cp"
    done
done
