#!/usr/bin/env bash
set -eu
root=$1
model=$2
cp=$3
shift 3
view=letterbox
extra=()
if [[ ${1:-} == --triple ]]; then
    view=triple
    extra=(--triple)
    shift
fi
if [[ ${1:-} == --one ]]; then
    budget=(--one)
    shift
else
    budget=()
fi
assets=app/src/main/assets/models
obj=tools/object-validation
validation=tools/encounter-validation
for seq in "$@"; do
    base="$root/seq$seq-full--$view"
    python "$obj/replay.py" "$root/seq$seq.mkv" --model "$assets/object_yolov8n_int8.tflite" \
        --labels "$assets/object_labels.txt" --decoder-classpath "$cp" "--$view" \
        --max-frames 1000 --output "$base.ndjson" > "$base-run.json"
    python "$obj/track.py" "$base.ndjson" "$base-track.ndjson" --decoder-classpath "$cp"
    python "$validation/vru_probe.py" "$root" "$model" "$seq" "${extra[@]}" "${budget[@]}"
    python "$validation/vru_check.py" "$root" "$seq"
    base="$root/seq$seq-full--verified"
    python "$obj/track.py" "$base.ndjson" "$base-track.ndjson" --decoder-classpath "$cp"
done
python "$validation/vru_score.py" "$root" "$@" "${extra[@]}"
