"""Check identity continuity at manually identified frames, using class and IoU."""
import argparse
import csv
import json
from collections import defaultdict
from pathlib import Path

from score import iou


def compare(annotations, predictions):
    by_identity = defaultdict(list)
    for mark in annotations:
        pts = float(mark["pts_ms"])
        if pts not in predictions:
            raise ValueError(f"Missing analyzed timestamp: {pts}")
        box = [int(mark[key]) / scale for key, scale in
               (("left_px", 480), ("top_px", 270), ("right_px", 480), ("bottom_px", 270))]
        candidates = (
            (iou(box, hit["box"]), hit)
            for hit in predictions[pts]
            if hit["class"] == mark["class"] and hit["confirmed"]
        )
        overlap, found = max(candidates, default=(0, None), key=lambda item: item[0])
        matched = found if overlap >= 0.50 else None
        by_identity[mark["reference_id"]].append({
            "pts_ms": pts,
            "track_id": matched["id"] if matched else None,
            "iou": round(overlap, 4) if matched else None,
        })
    return {
        identity: {
            "anchors": len(details),
            "confirmed_matches": sum(d["track_id"] is not None for d in details),
            "ids": sorted({d["track_id"] for d in details if d["track_id"] is not None}),
            "detail": details,
        }
        for identity, details in by_identity.items()
    }


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("anchors", type=Path)
    p.add_argument("tracks", type=Path)
    p.add_argument("--clip", required=True)
    a = p.parse_args()
    frames = {row["pts_ms"]: row["tracks"] for row in map(json.loads, a.tracks.read_text().splitlines())}
    with a.anchors.open(newline="") as f:
        marks = [row for row in csv.DictReader(f) if row["clip"] == a.clip]
    if not marks:
        p.error("No anchors for the requested clip")
    print(json.dumps(compare(marks, frames), indent=2))
