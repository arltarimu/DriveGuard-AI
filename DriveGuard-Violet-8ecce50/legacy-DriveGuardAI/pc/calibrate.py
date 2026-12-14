"""Estimate pinhole camera intrinsics and validate a fixed, flat ground-plane mapping."""

import argparse
import hashlib
import json
from pathlib import Path

import cv2
import numpy as np


def error_summary(errors):
    if not np.isfinite(errors).all():
        raise ValueError("The calibration produced non-finite errors.")
    return {"rms": float(np.sqrt(np.mean(np.square(errors)))), "max": float(np.max(errors))}


def board_points(columns, rows):
    points = np.zeros((columns * rows, 3), dtype=np.float32)
    points[:, :2] = np.mgrid[:columns, :rows].T.reshape(-1, 2)
    return points


def measure_intrinsics(fit_paths, check_paths, columns, rows):
    if min(columns, rows) < 4 or len(fit_paths) < 6 or len(check_paths) < 2:
        raise ValueError("Use at least 6 fit images, 2 check images, and a board of 4×4 or more inner corners.")
    board = (columns, rows)
    world = board_points(columns, rows)
    size = None
    seen = set()
    corners_by_view = []
    for path in [*fit_paths, *check_paths]:
        gray = cv2.imread(str(path), cv2.IMREAD_GRAYSCALE | cv2.IMREAD_IGNORE_ORIENTATION)
        if gray is None or (size is not None and size != gray.shape[::-1]):
            raise ValueError(f"Unreadable image or inconsistent image size: {path}")
        size = gray.shape[::-1]
        checksum = hashlib.sha256(gray).hexdigest()
        if checksum in seen:
            raise ValueError(f"Duplicate decoded image: {path}")
        seen.add(checksum)
        found, corners = cv2.findChessboardCornersSB(gray, board)
        if not found:
            raise ValueError(f"Could not detect {columns}×{rows} inner corners in {path}.")
        corners_by_view.append(corners)

    fit = corners_by_view[:len(fit_paths)]
    check = corners_by_view[len(fit_paths):]
    fit_rms, camera, distortion, _, _ = cv2.calibrateCamera([world] * len(fit), fit, size, None, None)
    if not np.isfinite(camera).all() or not np.isfinite(distortion).all() or min(camera[0, 0], camera[1, 1]) <= 0:
        raise ValueError("Calibration produced invalid pinhole camera parameters.")

    # Use alternate cells in the held-out views for pose, and the remaining
    # cells for error, so coordinates scored here did not fit the view pose.
    pose_points = world[:, :2].sum(axis=1) % 2 == 0
    error_vectors = []
    for corners in check:
        found, rotation, translation = cv2.solvePnP(world[pose_points], corners[pose_points],
                                                    camera, distortion)
        if not found:
            raise ValueError("Could not estimate a check image's board pose.")
        projected, _ = cv2.projectPoints(world[~pose_points], rotation, translation, camera, distortion)
        error_vectors.extend(np.linalg.norm((projected - corners[~pose_points]).reshape(-1, 2), axis=1))

    return {
        "schema": 1, "model": "opencv_pinhole", "width": size[0], "height": size[1],
        "cameraMatrix": camera.tolist(), "distortion": distortion.ravel().tolist(),
        "fitViews": len(fit), "checkViews": len(check), "fitRmsPx": float(fit_rms),
        "heldOutPixelError": error_summary(np.array(error_vectors)),
    }


def read_ground_points(rows, width, height, minimum):
    if not isinstance(rows, list) or len(rows) < minimum:
        raise ValueError(f"At least {minimum} ground correspondences are required.")
    image = np.array([row["pixel"] for row in rows], dtype=np.float64)
    ground = np.array([row["groundM"] for row in rows], dtype=np.float64)
    expected_shape = (len(rows), 2)
    if image.shape != expected_shape or ground.shape != expected_shape:
        raise ValueError("Every correspondence needs a pixel pair and a groundM pair.")
    if not np.isfinite(image).all() or not np.isfinite(ground).all():
        raise ValueError("Correspondences must have finite coordinates.")
    if np.any(image < 0) or np.any(image[:, 0] >= width) or np.any(image[:, 1] >= height):
        raise ValueError("A ground correspondence pixel falls outside the calibration image.")
    return image, ground


def pinhole_parameters(intrinsics):
    if intrinsics["schema"] != 1 or intrinsics["model"] != "opencv_pinhole":
        raise ValueError("A pinhole intrinsics file from this tool is required.")
    width, height = intrinsics["width"], intrinsics["height"]
    if any(type(value) is not int or value <= 0 for value in (width, height)):
        raise ValueError("Calibration image dimensions must be positive integers.")
    camera = np.asarray(intrinsics["cameraMatrix"], dtype=np.float64)
    distortion = np.asarray(intrinsics["distortion"], dtype=np.float64)
    if (camera.shape != (3, 3) or distortion.shape != (5,) or not np.isfinite(camera).all()
            or not np.isfinite(distortion).all() or min(camera[0, 0], camera[1, 1]) <= 0):
        raise ValueError("Invalid camera matrix or distortion coefficients.")
    return width, height, camera, distortion


def fit_ground_plane(intrinsics, measurements, max_error_m):
    if not np.isfinite(max_error_m) or max_error_m <= 0:
        raise ValueError("The held-out error limit must be positive and finite.")
    width, height, camera, distortion = pinhole_parameters(intrinsics)
    if measurements["width"] != width or measurements["height"] != height:
        raise ValueError("Ground measurements and camera intrinsics have different image sizes.")

    fit_pixels, fit_ground = read_ground_points(measurements["fit"], width, height, 6)
    check_pixels, check_ground = read_ground_points(measurements["check"], width, height, 4)
    pixels = np.vstack((fit_pixels, check_pixels))
    ground = np.vstack((fit_ground, check_ground))
    if len(np.unique(pixels, axis=0)) != len(pixels) or len(np.unique(ground, axis=0)) != len(ground):
        raise ValueError("Duplicate pixel or ground coordinates across fit and check points.")
    normalized = cv2.undistortPoints(pixels.reshape(-1, 1, 2), camera, distortion).reshape(-1, 2)
    if not np.isfinite(normalized).all():
        raise ValueError("Lens correction produced non-finite coordinates.")
    fit = normalized[:len(fit_pixels)]
    check = normalized[len(fit_pixels):]
    hull = cv2.convexHull(fit.astype(np.float32))
    if cv2.contourArea(hull) < 1e-6 or np.linalg.matrix_rank(fit_ground - fit_ground.mean(axis=0)) != 2:
        raise ValueError("Fit points must cover an area of the image and ground.")
    if any(cv2.pointPolygonTest(hull, tuple(point), True) < -1e-6 for point in check):
        raise ValueError("Check points must be inside the fit region.")

    matrix, _ = cv2.findHomography(fit, fit_ground, method=0)
    if matrix is None or not np.isfinite(matrix).all() or np.linalg.matrix_rank(matrix) != 3:
        raise ValueError("The ground correspondences do not define an invertible planar mapping.")
    hull_denominators = hull.reshape(-1, 2) @ matrix[2, :2] + matrix[2, 2]
    if not (np.all(hull_denominators > 1e-9) or np.all(hull_denominators < -1e-9)):
        raise ValueError("The mapping has a projection singularity inside its supported region.")
    predicted = cv2.perspectiveTransform(check.reshape(-1, 1, 2), matrix).reshape(-1, 2)
    errors = error_summary(np.linalg.norm(predicted - check_ground, axis=1))
    passed = errors["max"] <= max_error_m
    return {
        "schema": 1, "model": "fixed_camera_flat_plane", "width": width, "height": height,
        "fitPoints": len(fit), "checkPoints": len(check), "heldOutGroundErrorM": errors,
        "maxAllowedErrorM": max_error_m, "passed": passed,
        "normalizedImageToGroundM": matrix.tolist() if passed else None,
        "supportedNormalizedPolygon": hull.reshape(-1, 2).tolist() if passed else None,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    intrinsics = commands.add_parser("intrinsics")
    intrinsics.add_argument("--board", nargs=2, type=int, required=True, metavar=("COLUMNS", "ROWS"))
    intrinsics.add_argument("--fit", nargs="+", type=Path, required=True)
    intrinsics.add_argument("--check", nargs="+", type=Path, required=True)
    intrinsics.add_argument("--output", type=Path, required=True)
    ground = commands.add_parser("ground")
    ground.add_argument("--intrinsics", type=Path, required=True)
    ground.add_argument("--measurements", type=Path, required=True)
    ground.add_argument("--max-error-m", type=float, required=True)
    ground.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        if args.output.exists():
            raise ValueError("Output already exists. Use a new path.")
        if args.command == "intrinsics":
            report = measure_intrinsics(args.fit, args.check, *args.board)
        else:
            profile = args.intrinsics.read_bytes()
            points = args.measurements.read_bytes()
            report = fit_ground_plane(json.loads(profile), json.loads(points), args.max_error_m)
            report["intrinsicsSha256"] = hashlib.sha256(profile).hexdigest()
            report["measurementsSha256"] = hashlib.sha256(points).hexdigest()
        payload = json.dumps(report, indent=2, allow_nan=False)
        with args.output.open("x", encoding="utf-8") as output:
            output.write(payload + "\n")
    except (KeyError, TypeError, ValueError, OSError, cv2.error, np.linalg.LinAlgError) as error:
        parser.exit(1, f"Calibration failed: {error}\n")
    if args.command == "ground" and not report["passed"]:
        parser.exit(2, "Ground check error exceeded the limit. Diagnostic report saved without a mapping.\n")


if __name__ == "__main__":
    main()
