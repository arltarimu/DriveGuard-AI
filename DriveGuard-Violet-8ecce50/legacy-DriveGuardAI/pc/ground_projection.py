"""Project an approximate ground-contact pixel within a checked planar region."""

import hashlib
import json

import cv2
import numpy as np

from pc.calibrate import pinhole_parameters


class GroundProjection:
    def __init__(self, intrinsics_path, report_path):
        intrinsics_bytes = intrinsics_path.read_bytes()
        report_bytes = report_path.read_bytes()
        self.digest = hashlib.sha256(report_bytes).hexdigest()
        self.width, self.height, self.camera, self.distortion = pinhole_parameters(json.loads(intrinsics_bytes))
        report = json.loads(report_bytes)
        if (report["schema"] != 1 or report["model"] != "fixed_camera_flat_plane"
                or report["passed"] is not True):
            raise ValueError("A passing ground validation report is required.")
        if report["intrinsicsSha256"] != hashlib.sha256(intrinsics_bytes).hexdigest():
            raise ValueError("Ground report was made with different intrinsics.")
        if (report["width"], report["height"]) != (self.width, self.height):
            raise ValueError("Ground report and intrinsics have different dimensions.")

        maximum = report["heldOutGroundErrorM"]["max"]
        limit = report["maxAllowedErrorM"]
        if not np.isfinite((maximum, limit)).all() or not 0 <= maximum <= limit or limit <= 0:
            raise ValueError("Ground report has invalid validation errors.")
        self.held_out_max_m = maximum
        self.matrix = np.asarray(report["normalizedImageToGroundM"], dtype=np.float64)
        polygon = np.asarray(report["supportedNormalizedPolygon"], dtype=np.float32)
        if (self.matrix.shape != (3, 3) or not np.isfinite(self.matrix).all()
                or np.linalg.matrix_rank(self.matrix) != 3 or polygon.ndim != 2
                or polygon.shape[1] != 2 or len(polygon) < 3 or not np.isfinite(polygon).all()):
            raise ValueError("Ground report has an invalid matrix or supported polygon.")
        self.polygon = polygon.reshape(-1, 1, 2)
        denominator = polygon @ self.matrix[2, :2] + self.matrix[2, 2]
        if (not cv2.isContourConvex(self.polygon) or cv2.contourArea(self.polygon) < 1e-6
                or not (np.all(denominator > 1e-9) or np.all(denominator < -1e-9))):
            raise ValueError("Ground report has an invalid or singular supported region.")

    def verify_frame(self, frame):
        if frame.shape[:2] != (self.height, self.width):
            raise ValueError(f"Video frame size differs from calibration ({self.width}×{self.height}).")

    def estimate(self, detection, visibility):
        if visibility != "NORMAL":
            return {"status": "VISIBILITY_LIMITED"}
        if detection.label not in {"PERSON", "BICYCLE", "CAR", "MOTORCYCLE", "BUS", "TRUCK"}:
            return {"status": "UNSUPPORTED_CLASS"}

        left, top, right, bottom = detection.box
        if not (0 < left < right < 1 and 0 < top < bottom < 1):
            return {"status": "CLIPPED_BOX"}
        pixel = np.array([[[self.width * (left + right) / 2 - 0.5, self.height * bottom - 0.5]]])
        point = cv2.undistortPoints(pixel, self.camera, self.distortion).ravel()
        if not np.isfinite(point).all() or cv2.pointPolygonTest(self.polygon, tuple(point), False) < 0:
            return {"status": "OUTSIDE_CALIBRATION"}
        projected = self.matrix @ np.append(point, 1.0)
        if abs(projected[2]) <= 1e-9 or not np.isfinite(projected).all():
            return {"status": "INVALID_PROJECTION"}
        right_m, forward_m = projected[:2] / projected[2]
        if not np.isfinite((right_m, forward_m)).all() or forward_m <= 0:
            return {"status": "INVALID_PROJECTION"}
        return {"status": "ESTIMATE", "rightM": float(right_m), "forwardM": float(forward_m)}
