#!/usr/bin/env bash
set -eu
t=$1
seq=$2
decoder=$3
compare=$4
dir=tools/object-validation
assets=app/src/main/assets/models
for size in full nano; do
    model=object_yolov8n_int8.tflite
    if [ "$size" = nano ]; then model=object_yolov8n_nano_int8.tflite; fi
    base=$t/seq$seq-$size${5:-}
    python "$dir/replay.py" "$t/seq$seq.mkv" --model "$assets/$model" --labels "$assets/object_labels.txt" \
        --decoder-classpath "$decoder" "${@:5}" --max-frames 1000 --output "$base.ndjson" > "$base-run.json"
    python "$dir/track.py" "$base.ndjson" "$base-track.ndjson" --decoder-classpath "$decoder"
    read -r w h < <(python -c 'import json,sys; f=json.loads(open(sys.argv[1]).readline()); print(f["width"],f["height"])' "$base.ndjson")
    python tools/encounter-validation/tracked.py "$t" "$compare" "$seq" "$base-track.ndjson" "$w" "$h" > "$base-score.json"
    cat "$base-score.json"
done
