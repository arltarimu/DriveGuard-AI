"""Score selected, human-marked objects in replay output, preserving misses by class."""
import argparse
import csv
import json
from collections import Counter, defaultdict
from pathlib import Path


def iou(a, b):
    w = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    h = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - w * h
    return w * h / union if union > 0 else 0.0


def score_frames(labels, frames):
    results = []
    for key, references in labels.items():
        if key not in frames:
            raise ValueError(f"No analyzed video frame for label {key}")
        predictions = frames[key]["detections"]
        pairs = []
        for index, (cls, box) in enumerate(references):
            for hit, prediction in enumerate(predictions):
                if cls == prediction["class"]:
                    overlap = iou(box, prediction["box"])
                    if overlap >= 0.50:
                        pairs.append((overlap, index, hit))
        used = set()
        matched = {}
        for overlap, label, hit in sorted(pairs, reverse=True):
            if label not in matched and hit not in used:
                matched[label] = overlap, hit
                used.add(hit)
        for index, (cls, box) in enumerate(references):
            result = {"clip": key[0], "pts_ms": key[1], "class": cls, "reference": box}
            if index in matched:
                overlap, hit = matched[index]
                result.update(iou=round(overlap, 4), match=predictions[hit])
            else:
                result.update(iou=None, match=None)
            results.append(result)
    return results


def evaluate(label_path, sources):
    all_labels = defaultdict(list)
    with label_path.open(newline="") as annotations:
        for row in csv.DictReader(annotations):
            key = (row["clip"], float(row["pts_ms"]))
            box = [int(row[f"{edge}_px"]) / limit for edge, limit in
                   (("left", 480), ("top", 270), ("right", 480), ("bottom", 270))]
            if not (0 <= box[0] < box[2] <= 1 and 0 <= box[1] < box[3] <= 1):
                raise ValueError(f"Invalid manual box: {row}")
            all_labels[key].append((row["class"], box))
    frames = {}
    candidates = Counter()
    for name, path in sources:
        with path.open() as predictions:
            for row in map(json.loads, predictions):
                key = (name, row["pts_ms"])
                if key in frames:
                    raise ValueError(f"Duplicated frame: {key}")
                frames[key] = row
                candidates.update(hit["class"] for hit in row["detections"])
    details = score_frames(all_labels, frames)
    summary = {}
    for row in details:
        stats = summary.setdefault(row["class"], Counter())
        stats["labeled"] += 1
        stats["matched" if row["match"] else "missed"] += 1
    return {"evaluated_frames": len(frames), "annotated_frames": len(all_labels),
            "partial_annotation_iou_threshold": 0.50, "summary": summary, "candidate_counts": candidates, "details": details}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("labels", type=Path)
    p.add_argument("sources", nargs="+", help="Each source is clip=prediction.ndjson")
    a = p.parse_args()
    names_and_paths = [(key, Path(path)) for key, path in (option.split("=", 1) for option in a.sources)]
    print(json.dumps(evaluate(a.labels, names_and_paths), indent=2))


if __name__ == "__main__":
    main()
