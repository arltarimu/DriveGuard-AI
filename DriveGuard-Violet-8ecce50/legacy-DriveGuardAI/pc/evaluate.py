"""Score DriveGuard object detections on independently annotated MP4 frames."""
import argparse
from collections import defaultdict
import json
import math
from pathlib import Path

from pc.analyze import CLASSES
from pc.motion import iou

LABELS = set(CLASSES.values())


def read_frames(path, predictions, *, roi_review=False):
    frames = {}
    with path.open(encoding="utf-8") as stream:
        for line_number, line in enumerate(stream, 1):
            try:
                row = json.loads(line)
                index = row["frameIndex"]
                if type(index) is not int or index < 0 or index in frames:
                    raise ValueError("frameIndex must be a unique nonnegative integer")
                entries = []
                source = row["roiReview"] if roi_review else row
                for item in source["detections"]:
                    label, box = item["class"], tuple(item["box"])
                    if label not in LABELS or len(box) != 4 or any(
                        not isinstance(value, (int, float)) or not math.isfinite(value) for value in box
                    ):
                        raise ValueError("invalid label or coordinates")
                    left, top, right, bottom = box
                    if not (0 <= left < right <= 1 and 0 <= top < bottom <= 1):
                        raise ValueError("box must be a nonempty normalized rectangle")
                    score = item["score"] if predictions else 1
                    if not isinstance(score, (int, float)) or not 0 <= score <= 1:
                        raise ValueError("score must be inside [0, 1]")
                    entries.append((label, box, score))
                frames[index] = entries
            except (TypeError, ValueError, KeyError) as error:
                raise ValueError(f"{path}:{line_number}: {error}") from error
    return frames


def evaluate(reference, predictions, match_iou, *, label=None, min_box_width=0, center_x_min=0,
             include_frame_details=False):
    if not reference:
        raise ValueError("At least one annotated frame is needed.")
    missing = reference.keys() - predictions.keys()
    if missing:
        raise ValueError(f"{len(missing)} annotated frames were not processed. Use the same source and sample rate.")

    def in_scope(entry):
        kind, (left, _, right, _), _ = entry
        return ((label is None or kind == label) and right - left >= min_box_width - 1e-12
                and (left + right) / 2 >= center_x_min)

    def empty_counts():
        return {"tp": 0, "fp": 0, "fn": 0}

    totals = defaultdict(empty_counts)
    if label is not None:
        totals[label] = empty_counts()
    frame_details = []
    for index, truth in reference.items():
        outstanding = [entry for entry in truth if in_scope(entry)]
        detected = (entry for entry in predictions[index] if in_scope(entry))
        items = []
        for kind, box, confidence in sorted(detected, key=lambda item: item[2], reverse=True):
            alternatives = [(iou(box, candidate_box), i) for i, (candidate_label, candidate_box, _) in
                            enumerate(outstanding) if candidate_label == kind]
            score, match = max(alternatives, default=(0, -1))
            if score >= match_iou:
                outstanding.pop(match)
                outcome = "tp"
            else:
                outcome = "fp"
            totals[kind][outcome] += 1
            if include_frame_details:
                items.append({"class": kind, "box": box, "score": confidence, "outcome": outcome})
        for kind, box, _ in outstanding:
            totals[kind]["fn"] += 1
            if include_frame_details:
                items.append({"class": kind, "box": box, "outcome": "fn"})
        if include_frame_details:
            frame_details.append({"frameIndex": index, "objects": items})
    reports = {}
    for kind, counts in sorted(totals.items()):
        tp, fp, fn = (counts[key] for key in ("tp", "fp", "fn"))
        reports[kind] = dict(counts, precision=tp/(tp+fp) if tp+fp else None,
                             recall=tp/(tp+fn) if tp+fn else None,
                             falseDiscoveryRate=fp/(tp+fp) if tp+fp else None,
                             missRate=fn/(tp+fn) if tp+fn else None)
    report = {"annotatedFrames": len(reference), "excludedUnannotatedFrames": len(predictions) - len(reference),
              "matchIou": match_iou, "scope": {"class": label, "minBoxWidth": min_box_width,
                                               "centerXMin": center_x_min}, "classes": reports}
    if include_frame_details:
        report["frames"] = frame_details
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    parser.add_argument("predictions", type=Path)
    parser.add_argument("--iou", type=float, default=0.50)
    parser.add_argument("--class", dest="label", choices=sorted(LABELS))
    parser.add_argument("--min-box-width", type=float, default=0, help="Minimum normalized box width")
    parser.add_argument("--center-x-min", type=float, default=0, help="Minimum normalized box center x")
    parser.add_argument("--include-frame-details", action="store_true", help="Include positions for visual review")
    parser.add_argument("--roi-review", action="store_true", help="Score the combined offline ROI detections")
    args = parser.parse_args()
    if not 0 < args.iou <= 1:
        parser.error("IoU must be in (0, 1].")
    if not 0 <= args.min_box_width <= 1 or not 0 <= args.center_x_min <= 1:
        parser.error("Scope limits must be in [0, 1].")
    try:
        report = evaluate(read_frames(args.reference, False),
                          read_frames(args.predictions, True, roi_review=args.roi_review), args.iou,
                          label=args.label, min_box_width=args.min_box_width, center_x_min=args.center_x_min,
                          include_frame_details=args.include_frame_details)
    except (OSError, ValueError) as error:
        parser.exit(1, f"{error}\n")
    if args.roi_review:
        report["predictionSource"] = "roiReview"
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
