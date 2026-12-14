"""Daylight lane-marking review on a fixed grid in source-image coordinates."""

from dataclasses import dataclass

import numpy as np

WIDTH = 192
HEIGHT = 108
FIRST_ROW = 66
LAST_ROW = 98
SLOPES = (6, 10, 14, 18, 22, 26, 30, 34)


@dataclass(frozen=True)
class Boundary:
    top: tuple[float, float]
    bottom: tuple[float, float]
    color: str
    supportRows: int


@dataclass(frozen=True)
class LaneReview:
    status: str
    left: Boundary | None = None
    right: Boundary | None = None


def grid_from_bgr(frame):
    ys = (np.arange(HEIGHT) * 2 + 1) * frame.shape[0] // (2 * HEIGHT)
    xs = (np.arange(WIDTH) * 2 + 1) * frame.shape[1] // (2 * WIDTH)
    return frame[ys[:, None], xs][:, :, ::-1]


def marking_points(rgb):
    red, green, blue = rgb.astype(np.int32).transpose(2, 0, 1)
    luma = (red * 77 + green * 150 + blue * 29) // 256
    white = (np.minimum(np.minimum(red, green), blue) >= 156) & (
        np.maximum(np.maximum(red, green), blue) - np.minimum(np.minimum(red, green), blue) <= 46
    )
    yellow = (red >= 143) & (green >= 113) & (red + 12 >= green) & (green - blue >= 38)
    colors = np.where(yellow, 2, np.where(white, 1, 0))
    points = []
    for y in range(FIRST_ROW, LAST_ROW + 1):
        row = colors[y]
        boundaries = np.flatnonzero(np.diff(row, prepend=0, append=0))
        for start, end in zip(boundaries, boundaries[1:]):
            length = end - start
            if not 1 <= length <= 11 or row[start] == 0 or start < 4 or end + 3 >= WIDTH:
                continue
            x = (int(start) + int(end) - 1) // 2
            if luma[y, x] - max(luma[y, start - 4], luma[y, end + 3]) >= 25:
                points.append((int(x), y, int(row[start])))
    return points


def shift(slope, y):
    return (slope * (LAST_ROW - y) + 8) // 16


def fit_boundary(points, right):
    center = WIDTH // 2
    low, high = (center + 13, WIDTH - 7) if right else (7, center - 13)
    direction = 1 if right else -1
    votes = [dict() for _ in SLOPES]
    for x, y, _ in points:
        for i, slope in enumerate(SLOPES):
            base = x + direction * shift(slope, y)
            for b in (base - 1, base, base + 1):
                if low <= b <= high:
                    votes[i][b] = votes[i].get(b, 0) | (1 << (y - FIRST_ROW))
    best = None
    best_key = None
    for i, slope in enumerate(SLOPES):
        for base, rows in votes[i].items():
            count = rows.bit_count()
            span = rows.bit_length() - ((rows & -rows).bit_length())
            if count < 7 or span < 10:
                continue
            key = (count * 2 + min(span, 22), count, -abs(base - center), -i, -base)
            if best_key is None or key > best_key:
                best_key = key
                best = (slope, base)
    if best is None:
        return None
    slope, base = best
    matched = {}
    for x, y, color in points:
        distance = abs(x + direction * shift(slope, y) - base)
        if distance <= 1 and (y not in matched or distance < matched[y][0]):
            matched[y] = (distance, x, color)
    first, last = min(matched), max(matched)
    x_first = base - direction * shift(slope, first)
    x_last = base - direction * shift(slope, last)
    yellow = sum(color == 2 for _, _, color in matched.values())
    return Boundary((x_first / (WIDTH - 1), first / (HEIGHT - 1)), (x_last / (WIDTH - 1), last / (HEIGHT - 1)),
                    "YELLOW" if yellow * 2 > len(matched) else "WHITE", len(matched))


def edge_x(edge, y):
    x0, y0 = edge.top
    x1, y1 = edge.bottom
    return x0 + (x1 - x0) * (y - y0) / (y1 - y0)


def review_lanes(rgb, visibility):
    if visibility != "NORMAL":
        return LaneReview("VISIBILITY_LIMITED")
    points = marking_points(rgb)
    left = fit_boundary(points, False)
    right = fit_boundary(points, True)
    if left is None or right is None:
        return LaneReview("INSUFFICIENT_EVIDENCE", left, right)
    top = max(left.top[1], right.top[1])
    bottom = min(left.bottom[1], right.bottom[1])
    narrow = edge_x(right, top) - edge_x(left, top)
    wide = edge_x(right, bottom) - edge_x(left, bottom)
    if bottom - top < 0.07 or not 0.08 <= narrow <= wide <= 0.77 or wide - narrow < 0.03:
        return LaneReview("INCONSISTENT_GEOMETRY")
    return LaneReview("BOUNDARIES_OBSERVED", left, right)
