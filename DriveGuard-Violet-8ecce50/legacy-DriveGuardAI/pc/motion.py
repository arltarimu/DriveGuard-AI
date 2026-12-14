"""Image-space object tracking and candidate review for local videos."""

from dataclasses import dataclass, replace


@dataclass(frozen=True)
class Detection:
    label: str
    score: float
    box: tuple[float, float, float, float]


@dataclass(frozen=True)
class Track:
    id: int
    detection: Detection
    time_us: int
    hits: int = 1
    lateral_per_second: float = 0.0
    height_per_second: float = 0.0

    def export(self):
        detection = self.detection
        return dict(id=self.id, box=detection.box, score=detection.score, hits=self.hits,
                    lateralPerSecond=self.lateral_per_second, heightPerSecond=self.height_per_second,
                    **{"class": detection.label})


def iou(first, second):
    l1, t1, r1, b1 = first
    l2, t2, r2, b2 = second
    intersection = max(0.0, min(r1, r2) - max(l1, l2)) * max(0.0, min(b1, b2) - max(t1, t2))
    return intersection / ((r1-l1)*(b1-t1) + (r2-l2)*(b2-t2) - intersection)


def center(box):
    return (box[0] + box[2]) / 2


def height(box):
    return box[3] - box[1]


def candidate(track):
    detection = track.detection
    if track.hits < 3 or detection.score < 0.5 or detection.box[3] < 0.53:
        return None
    x = center(detection.box)
    projected = x + track.lateral_per_second * 0.8
    enters = (not 0.37 <= x <= 0.63 and 0.37 <= projected <= 0.63
              and abs(track.lateral_per_second) >= 0.08)
    vehicle = detection.label in {"CAR", "BUS", "TRUCK"}
    if enters and detection.label != "LIGHT":
        return "LATERAL_ENTRY" if vehicle else "VULNERABLE_ROAD_USER"
    if vehicle and 0.38 <= x <= 0.62 and detection.box[3] > 0.65:
        if track.height_per_second / height(detection.box) > 0.32:
            return "APPROACH"
    return None


class MotionReviewer:
    def __init__(self):
        self.history = {}
        self.next_id = 1
        self.last_us = -1

    def process(self, time_us, detections, visibility):
        if time_us < self.last_us:
            self.history.clear()
            self.next_id = 1
        self.last_us = time_us
        history = {} if visibility == "LIMITED" else {
            key: item for key, item in self.history.items() if time_us - item.time_us <= 700_000
        }

        used = set()
        visible = []
        candidates = []
        for detection in sorted(detections, key=lambda item: item.score, reverse=True):
            match, similarity = None, 0.25
            for key, old in history.items():
                if key in used or old.detection.label != detection.label:
                    continue
                overlap = iou(old.detection.box, detection.box)
                if overlap >= 0.25 and (match is None or overlap > similarity):
                    match, similarity = old, overlap
            if match is None:
                track = Track(self.next_id, detection, time_us)
                self.next_id += 1
            else:
                dt = (time_us - match.time_us) / 1_000_000
                track = replace(match, detection=detection, time_us=time_us, hits=match.hits + int(dt > 0))
                if dt >= 0.03:
                    track = replace(track,
                        lateral_per_second=0.5 * (match.lateral_per_second +
                            (center(detection.box) - center(match.detection.box)) / dt),
                        height_per_second=0.5 * (match.height_per_second +
                            (height(detection.box) - height(match.detection.box)) / dt))
            used.add(track.id)
            if visibility != "LIMITED":
                history[track.id] = track
            visible.append(track.export())
            cue = candidate(track) if visibility == "NORMAL" else None
            if cue:
                candidates.append(dict(type=cue, trackId=track.id, detectionScore=detection.score))
        self.history = history
        return visible, candidates
