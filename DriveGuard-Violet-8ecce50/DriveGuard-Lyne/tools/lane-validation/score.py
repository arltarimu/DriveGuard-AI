"""Score both sides of a lane overlay at manually labeled visible road markings."""
import argparse
import csv
import json
from collections import Counter, defaultdict
from math import isfinite
from pathlib import Path
from statistics import median

WIDTH = 480
HEIGHT = 270
TOLERANCE_PX = 10
SIDES = ("left", "right")
VERSIONS = ("baseline", "candidate")


def image_x(path, image_y):
    """Interpolate across drawable, consecutive vertices, without extending the observed span."""
    y = image_y / (HEIGHT - 1)
    points = [tuple(map(float, vertex.split(":"))) for vertex in path.split(";") if vertex]
    for (x0, y0), (x1, y1) in zip(points, points[1:]):
        if not all(isfinite(v) and 0 <= v <= 1 for v in (x0, y0, x1, y1)):
            continue
        if y0 <= y <= y1 and y1 > y0:
            return (x0 + (x1 - x0) * (y - y0) / (y1 - y0)) * (WIDTH - 1)
    return None


def classify(actual, expected):
    if actual is None:
        return "missing", None
    error = abs(actual - expected)
    return ("within_tolerance" if error <= TOLERANCE_PX else "outside_tolerance"), error


def compare(labels, predictions):
    overlay_by_frame = {}
    for row in predictions:
        key = (row["clip"].removesuffix(".rgb"), int(row["request_us"]))
        if key in overlay_by_frame:
            raise ValueError(f"Duplicate prediction {key}")
        overlay_by_frame[key] = row
    seen = set()
    points = []
    for row in labels:
        clip = row["clip"]
        request, stamp, y = (int(row[key]) for key in ("request_us", "selected_pts_us", "y_px"))
        key = (clip, request, y)
        if key in seen or y not in range(HEIGHT):
            raise ValueError(f"Invalid or repeated annotation {key}")
        seen.add(key)
        frame = overlay_by_frame[clip, request]
        if int(frame["selected_pts_us"]) != stamp:
            raise ValueError(f"Source frame mismatch for {key}")
        for side in SIDES:
            label = row[f"{side}_x_px"]
            if not label:
                continue
            expected = int(label)
            if expected not in range(WIDTH):
                raise ValueError(f"Invalid annotation coordinate for {key}: {expected}")
            for version in VERSIONS:
                actual = image_x(frame[f"{version}_{side}"], y)
                result, error = classify(actual, expected)
                points.append(dict(clip=clip, request_us=request, selected_pts_us=stamp, y_px=y, side=side,
                                   version=version, expected_x_px=expected, actual_x_px=actual,
                                   outcome=result, absolute_error_px=error))
    return points


def summarize(points):
    cases = defaultdict(list)
    for point in points:
        cases[point["version"], point["clip"], point["side"]].append(point)
        cases[point["version"], "all", point["side"]].append(point)
    summary = {version: {} for version in VERSIONS}
    for (version, clip, side), group in cases.items():
        status = Counter(p["outcome"] for p in group)
        errors = [p["absolute_error_px"] for p in group if p["absolute_error_px"] is not None]
        summary[version].setdefault(clip, {})[side] = {
            "labeled": len(group),
            "within_tolerance": status["within_tolerance"],
            "outside_tolerance": status["outside_tolerance"],
            "missing": status["missing"],
            "median_error_px_when_drawn": round(median(errors), 2) if errors else None,
        }
    return {"tolerance_px": TOLERANCE_PX, "label_size_px": [WIDTH, HEIGHT], "versions": summary}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("labels", type=Path)
    parser.add_argument("predictions", type=Path)
    parser.add_argument("--details", type=Path, required=True)
    args = parser.parse_args()
    with args.labels.open(newline="") as labels, args.predictions.open(newline="") as predictions:
        points = compare(csv.DictReader(labels), csv.DictReader(predictions))
    if not points:
        raise ValueError("At least one visible marking must be labeled")
    with args.details.open("w", newline="") as output:
        writer = csv.DictWriter(output, fieldnames=list(points[0]))
        writer.writeheader()
        writer.writerows(points)
    print(json.dumps(summarize(points), indent=2))


if __name__ == "__main__":
    main()
