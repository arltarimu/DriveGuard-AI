"""Estimate dominant background motion for offline, image-coordinate review."""

from dataclasses import dataclass

import cv2
import numpy as np

MAX_GAP_US = 650_000
MIN_POINTS = 16


def analysis_image(frame):
    height, width = frame.shape[:2]
    scale = min(1.0, 384 / max(width, height))
    size = (max(1, round(width * scale)), max(1, round(height * scale)))
    gray = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
    return cv2.resize(gray, size, interpolation=cv2.INTER_AREA)


def background_mask(shape, tracks):
    height, width = shape
    mask = np.full(shape, 255, dtype=np.uint8)
    for track in tracks:
        left, top, right, bottom = track["box"]
        x0, x1 = max(0, int(left * width) - 8), min(width, int(np.ceil(right * width)) + 8)
        y0, y1 = max(0, int(top * height) - 8), min(height, int(np.ceil(bottom * height)) + 8)
        mask[y0:y1, x0:x1] = 0
    return mask


def matches(previous, current, old_background, background):
    points = cv2.goodFeaturesToTrack(previous, 240, 0.01, 7, mask=old_background)
    if points is None or len(points) < MIN_POINTS:
        return None
    new_points, forward, _ = cv2.calcOpticalFlowPyrLK(previous, current, points, None)
    if new_points is None or forward is None:
        return None
    usable = forward.ravel().astype(bool) & np.isfinite(new_points).all(axis=(1, 2))
    old = points[usable]
    new = new_points[usable]
    if len(old) < MIN_POINTS:
        return None
    reverse, back, _ = cv2.calcOpticalFlowPyrLK(current, previous, new, None)
    if reverse is None or back is None:
        return None
    good = back.ravel().astype(bool) & (np.linalg.norm(reverse[:, 0] - old[:, 0], axis=1) <= 1.25)
    old, new = old[good, 0], new[good, 0]
    height, width = previous.shape
    inside = (new[:, 0] >= 0) & (new[:, 0] <= width - 1) & (new[:, 1] >= 0) & (new[:, 1] <= height - 1)
    old, new = old[inside], new[inside]
    x, y = np.rint(new).astype(np.intp).T
    background_only = background[y, x] != 0
    return old[background_only], new[background_only]


def estimate_affine(points, new_points, shape):
    matrix, mask = cv2.estimateAffinePartial2D(points, new_points, method=cv2.RANSAC,
                                               ransacReprojThreshold=2, maxIters=1200)
    if matrix is None or mask is None or not np.isfinite(matrix).all():
        return None
    inliers = mask.reshape(-1).astype(bool)
    good = points[inliers]
    height, width = shape
    scale = np.hypot(*matrix[:, 0])
    spread = np.ptp(good, axis=0) if len(good) else (0, 0)
    if (len(good) < MIN_POINTS or inliers.mean() < 0.55 or spread[0] < width * 0.32
            or spread[1] < height * 0.25 or not 0.75 <= scale <= 1.25
            or np.linalg.norm(matrix[:, 2]) > np.hypot(width, height) * 0.30):
        return None
    predicted = good @ matrix[:, :2].T + matrix[:, 2]
    median_error = float(np.median(np.linalg.norm(predicted - new_points[inliers], axis=1)))
    to_pixels = np.array([[width, 0, -0.5], [0, height, -0.5], [0, 0, 1.0]])
    affine = np.vstack((matrix, (0, 0, 1)))
    normalized = np.linalg.solve(to_pixels, affine @ to_pixels)[:2]
    return normalized, len(good), median_error


def contacts(tracks):
    return {
        track["id"]: ((box[0] + box[2]) / 2, box[3])
        for track in tracks
        if track["class"] != "LIGHT"
        and (box := track["box"])[0] > 0 and box[2] < 1 and box[3] < 1
    }


@dataclass(frozen=True)
class BackgroundFrame:
    time_us: int
    gray: np.ndarray
    mask: np.ndarray
    contacts: dict


class EgoMotionReviewer:
    """Frame-to-frame diagnostic only. This result never changes hazard cues."""

    def __init__(self):
        self.previous = None

    def process(self, time_us, frame, tracks, visibility):
        previous = self.previous
        if visibility != "NORMAL":
            self.previous = None
            return {"status": "VISIBILITY_LIMITED"}
        current = analysis_image(frame)
        mask = background_mask(current.shape, tracks)
        anchors = contacts(tracks)
        self.previous = BackgroundFrame(time_us, current, mask, anchors)
        if previous is None:
            return {"status": "FIRST_FRAME"}
        delta_us = time_us - previous.time_us
        if not 0 < delta_us <= MAX_GAP_US or previous.gray.shape != current.shape:
            return {"status": "FRAME_GAP"}

        try:
            tracked = matches(previous.gray, current, previous.mask, mask)
            if tracked is None or len(tracked[0]) < MIN_POINTS:
                return {"status": "INSUFFICIENT_BACKGROUND"}
            points, new_points = tracked
            result = estimate_affine(points, new_points, current.shape)
        except (cv2.error, np.linalg.LinAlgError):
            return {"status": "MODEL_REJECTED"}
        if result is None:
            return {"status": "MODEL_REJECTED", "backgroundMatches": len(points)}

        transform, inliers, error = result
        residuals = []
        for track_id in sorted(anchors.keys() & previous.contacts.keys()):
            old_point = (*previous.contacts[track_id], 1.0)
            observed = np.array(anchors[track_id])
            predicted_by_camera = transform @ old_point
            velocity = (observed - predicted_by_camera) / (delta_us / 1_000_000)
            residuals.append({"trackId": track_id, "imageResidualPerSecond": velocity.tolist()})
        return {"status": "ESTIMATE", "coordinates": "NORMALIZED_IMAGE",
                "previousSourceTimeUs": previous.time_us, "backgroundMatches": len(points),
                "inliers": inliers, "medianInlierErrorPx": error,
                "analysisSize": list(current.shape[::-1]), "previousToCurrent": transform.tolist(),
                "trackResiduals": residuals}
