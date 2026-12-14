#!/usr/bin/env bash
set -euo pipefail
tools=$(cd "$(dirname "$0")" && pwd)
data=$1
stdlib=$(find "${KOTLIN_COMPILER_LIBS:?Gradle lib directory}" -name 'kotlin-stdlib-*.jar' -print -quit)
for id in 00 01 02 03 04 05 06 07 08 09 10; do
    out="$data/$id"
    mkdir -p "$out"
    unzip -p "$data/gt.zip" "dataset/poses/$id.txt" > "$out/poses.txt"
    unzip -p "$data/times.zip" "dataset/sequences/$id/times.txt" > "$out/times.txt"
    if [[ "$id" == 00 ]]; then
        bash "$tools/run.sh" "$out/poses.txt" "$out/times.txt" "$out"
    else
        java -cp "$data/00/ego.jar:$stdlib" com.lyne.adas.l1.replay.EvaluateKt "$out/poses.txt" "$out/times.txt" > "$out/positions.csv"
    fi
done
python3 "$tools/summary.py" "$data"
