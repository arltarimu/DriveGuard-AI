"""Compare replay-review cue episodes with explicit, time-bounded event annotations."""

import argparse
from bisect import bisect_left
from dataclasses import dataclass
import json
from pathlib import Path
import statistics

TYPES = {"APPROACH", "LATERAL_ENTRY", "VULNERABLE_ROAD_USER"}
EPISODE_GAP_US = 700_000


@dataclass(frozen=True)
class TimedEvent:
    kind: str
    start_us: int
    end_us: int


def read_annotations(path):
    root = json.loads(path.read_text(encoding="utf-8-sig"))
    start, end = root["startUs"], root["endUs"]
    if type(start) is not int or type(end) is not int or not 0 <= start < end:
        raise ValueError("Annotation coverage needs positive source-time duration.")
    events = []
    for row in root["events"]:
        kind, begin, finish = row["type"], row["startUs"], row["endUs"]
        if kind not in TYPES or type(begin) is not int or type(finish) is not int or not start <= begin <= finish <= end:
            raise ValueError("An event has an unknown type or lies outside the annotated interval.")
        events.append(TimedEvent(kind, begin, finish))
    return start, end, sorted(events, key=lambda event: event.start_us)


def read_episodes(path, start, end, max_frame_gap_us=None):
    open_events = {}
    episodes = []
    previous = -1
    first = None
    covered_frames = 0
    with path.open(encoding="utf-8-sig") as file:
        for line in file:
            row = json.loads(line)
            time = row["sourceTimeUs"]
            if type(time) is not int or time <= previous or time < 0:
                raise ValueError("Prediction rows must have unique, increasing source microseconds.")
            if first is None:
                first = time
            if max_frame_gap_us is not None and previous >= 0:
                covered_gap = min(time, end) - max(previous, start)
                if covered_gap > max_frame_gap_us:
                    raise ValueError(f"Prediction frame gap inside the annotation interval: {covered_gap} µs.")
            previous = time
            if not start <= time <= end:
                continue
            covered_frames += 1
            if "candidates" not in row or not isinstance(row["candidates"], list):
                raise ValueError("Predictions have no candidates field. Run analysis with --motion-review.")
            open_events, expired = advance_episodes(open_events, row["candidates"], time)
            episodes.extend(expired)
    if first is None or first > start or previous < end:
        raise ValueError("Prediction frames do not span the annotated interval.")
    if covered_frames == 0:
        raise ValueError("No analyzed frames fall inside the annotation interval.")
    return sorted(episodes + list(open_events.values()), key=lambda event: event.start_us)


def advance_episodes(active, cues, time):
    expired = []
    for key in list(active):
        if time - active[key].end_us > EPISODE_GAP_US:
            expired.append(active.pop(key))
    for cue in cues:
        kind, track = cue["type"], cue["trackId"]
        if kind not in TYPES or type(track) is not int or track < 1:
            raise ValueError("Candidate type or track ID is invalid.")
        key = (kind, track)
        current = active.get(key)
        active[key] = TimedEvent(kind, time if current is None else current.start_us, time)
    return active, expired


def score(reference, episodes, lead_window_us):
    results = {}
    for kind in sorted(TYPES):
        expected = sorted((item for item in reference if item.kind == kind),
                          key=lambda event: (event.start_us, event.end_us))
        available = sorted(item.start_us for item in episodes if item.kind == kind)
        lead_by_event = {}
        # Tightest end times go first. Assign the earliest available onset in
        # each window so that any later onset stays available to later windows.
        for index in sorted(range(len(expected)), key=lambda index: expected[index].end_us):
            event = expected[index]
            candidate = bisect_left(available, event.start_us - lead_window_us)
            if candidate < len(available) and available[candidate] <= event.end_us:
                lead_by_event[index] = round((event.start_us - available.pop(candidate)) / 1000, 3)
        if expected or available:
            lead = [lead_by_event[index] for index in sorted(lead_by_event)]
            results[kind] = dict(true_positives=len(lead), missed=len(expected) - len(lead),
                                 unmatched_predictions=len(available), lead_times_ms=lead,
                                 median_lead_ms=statistics.median(lead) if lead else None)
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("annotations", type=Path)
    parser.add_argument("review", type=Path)
    parser.add_argument("--lead-window-ms", type=int, default=1000)
    parser.add_argument("--max-frame-gap-ms", type=int, default=1000,
                        help="Reject annotation intervals with a longer gap between analyzed frames")
    args = parser.parse_args()
    if not 0 <= args.lead_window_ms <= 10_000:
        parser.error("Lead window must be between 0 and 10,000 ms.")
    if args.max_frame_gap_ms < 1:
        parser.error("Maximum frame gap must be at least 1 ms.")
    try:
        start, end, truth = read_annotations(args.annotations)
        predictions = read_episodes(args.review, start, end, args.max_frame_gap_ms * 1000)
        print(json.dumps(dict(annotated_start_us=start, annotated_end_us=end,
                              lead_window_ms=args.lead_window_ms, max_frame_gap_ms=args.max_frame_gap_ms,
                              classes=score(truth, predictions, args.lead_window_ms * 1000)), indent=2))
    except (OSError, TypeError, KeyError, ValueError) as error:
        parser.exit(1, f"Cannot evaluate review: {error}\n")


if __name__ == "__main__":
    main()
