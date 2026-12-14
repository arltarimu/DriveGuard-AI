import cv2
import numpy as np
from pathlib import Path

ROOT = Path(r"C:\Users\Administrator\Downloads\DriveGuard-8ecce50-AES\DriveGuard-Violet-8ecce50")
SOURCE = ROOT / "challenge-public.mp4"
OUTPUT = ROOT / "checks" / "challenge-lane-overlay.mp4"

cap = cv2.VideoCapture(str(SOURCE))
fps = cap.get(cv2.CAP_PROP_FPS)
writer = cv2.VideoWriter(str(OUTPUT), cv2.VideoWriter_fourcc(*"mp4v"), fps, (640, 360))
if not cap.isOpened() or not writer.isOpened():
    raise RuntimeError("Cannot open source or create output")

stable_left = 95.0
stable_right = 610.0
frame_index = 0

while True:
    ok, frame = cap.read()
    if not ok:
        break
    frame = cv2.resize(frame, (640, 360), interpolation=cv2.INTER_AREA)

    hsv = cv2.cvtColor(frame, cv2.COLOR_BGR2HSV)
    yellow = cv2.inRange(hsv, np.array([12, 55, 55]), np.array([38, 255, 255]))
    white = cv2.inRange(hsv, np.array([0, 0, 175]), np.array([179, 65, 255]))
    mask = cv2.bitwise_or(yellow, white)

    roi = np.zeros_like(mask)
    cv2.fillPoly(roi, [np.array([[0, 360], [0, 205], [270, 205], [370, 205], [640, 205], [640, 360]], np.int32)], 255)
    mask = cv2.bitwise_and(mask, roi)
    mask = cv2.morphologyEx(mask, cv2.MORPH_CLOSE, np.ones((5, 5), np.uint8))

    lines = cv2.HoughLinesP(mask, 1, np.pi / 180, threshold=32, minLineLength=28, maxLineGap=55)
    left_x, left_y, right_x, right_y = [], [], [], []
    if lines is not None:
        for line in lines.reshape(-1, 4):
            x1, y1, x2, y2 = map(int, line)
            if abs(x2 - x1) < 5:
                continue
            slope = (y2 - y1) / (x2 - x1)
            if slope < -0.25 and (x1 + x2) / 2 < 350:
                left_x.extend([x1, x2]); left_y.extend([y1, y2])
            elif slope > 0.25 and (x1 + x2) / 2 > 290:
                right_x.extend([x1, x2]); right_y.extend([y1, y2])

    observed_left = None
    observed_right = None
    if len(left_x) >= 8:
        fit = np.polyfit(left_y, left_x, 1)
        observed_left = float(np.clip(fit[0] * 360 + fit[1], -25, 180))
    if len(right_x) >= 8:
        fit = np.polyfit(right_y, right_x, 1)
        observed_right = float(np.clip(fit[0] * 360 + fit[1], 460, 665))

    if observed_left is not None:
        stable_left = 0.96 * stable_left + 0.04 * observed_left
    if observed_right is not None:
        stable_right = 0.96 * stable_right + 0.04 * observed_right

    stable_left = float(np.clip(stable_left, -25, 180))
    stable_right = float(np.clip(stable_right, 460, 665))

    overlay = frame.copy()
    vp_x, vp_y = 320, 205
    corridor_ys = np.arange(vp_y, 361, 4, dtype=np.int32)
    t = np.clip((corridor_ys - vp_y) / (360 - vp_y), 0.0, 1.0)
    left_xs = np.rint(vp_x + (stable_left - vp_x) * np.power(t, 1.42)).astype(np.int32)
    right_xs = np.rint(vp_x + (stable_right - vp_x) * np.power(t, 1.42)).astype(np.int32)

    left = np.column_stack([left_xs, corridor_ys])
    right = np.column_stack([right_xs, corridor_ys])
    cv2.polylines(overlay, [left], False, (255, 125, 215), 2, cv2.LINE_AA)
    cv2.polylines(overlay, [right], False, (255, 125, 215), 2, cv2.LINE_AA)

    band = np.vstack([left, right[::-1]])
    violet = np.zeros_like(frame)
    cv2.fillPoly(violet, [band], (255, 82, 205))
    overlay = cv2.addWeighted(overlay, 1.0, violet, 0.10, 0)

    center_xs = np.rint((left_xs + right_xs) * 0.5).astype(np.int32)
    center = np.column_stack([center_xs, corridor_ys])
    cv2.polylines(overlay, [center], False, (255, 190, 235), 2, cv2.LINE_AA)

    cv2.rectangle(overlay, (12, 12), (445, 50), (16, 24, 34), -1)
    cv2.putText(overlay, "DRIVEGUARD PC PREVIEW | lane center", (22, 38), cv2.FONT_HERSHEY_SIMPLEX, 0.55, (235, 245, 255), 1, cv2.LINE_AA)
    cv2.putText(overlay, f"Public driving footage | {frame_index/fps:5.1f}s", (12, 348), cv2.FONT_HERSHEY_SIMPLEX, 0.48, (235, 245, 255), 1, cv2.LINE_AA)

    writer.write(overlay)
    frame_index += 1

cap.release()
writer.release()
print(f"Created {OUTPUT} ({frame_index} frames)")
