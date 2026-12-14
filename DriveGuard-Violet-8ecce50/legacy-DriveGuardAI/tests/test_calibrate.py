import unittest

import cv2
import numpy as np

from pc.calibrate import fit_ground_plane


class GroundCalibrationTest(unittest.TestCase):
    def setUp(self):
        self.camera = np.array([[450., 0., 320.], [0., 460., 240.], [0., 0., 1.]])
        self.distortion = np.array([0.08, -0.03, 0.002, 0.001, 0.])
        self.intrinsics = {"schema": 1, "model": "opencv_pinhole", "width": 640, "height": 480,
                           "cameraMatrix": self.camera.tolist(), "distortion": self.distortion.tolist()}
        self.measurements = {
            "width": 640, "height": 480,
            "fit": [self.point(x, y) for x, y in (
                (-0.5, 0.0), (0.5, 0.0), (0.5, 0.4), (-0.5, 0.4), (0.0, 0.0), (0.2, 0.4))],
            "check": [self.point(x, y) for x, y in (
                (-0.3, 0.1), (0.3, 0.1), (0.2, 0.3), (-0.2, 0.3))]
        }

    def point(self, x, y):
        pixel, _ = cv2.projectPoints(np.array([[x, y, 1.]]), np.zeros(3), np.zeros(3),
                                     self.camera, self.distortion)
        scale = 1 + 2 * y
        return {"pixel": pixel.ravel().tolist(), "groundM": [4 * x / scale, 12 / scale]}

    def test_checks_separate_points_after_lens_undistortion(self):
        report = fit_ground_plane(self.intrinsics, self.measurements, 0.02)
        self.assertTrue(report["passed"])
        self.assertLess(report["heldOutGroundErrorM"]["max"], 0.001)
        self.assertEqual(len(report["supportedNormalizedPolygon"]), 4)

    def test_failing_holdout_withholds_mapping(self):
        self.measurements["check"][1]["groundM"][1] += 0.25
        report = fit_ground_plane(self.intrinsics, self.measurements, 0.02)
        self.assertFalse(report["passed"])
        self.assertIsNone(report["normalizedImageToGroundM"])

    def test_rejects_out_of_region_and_duplicate_holdout(self):
        out_of_region = self.point(0.6, 0.2)
        original = self.measurements["check"][0]
        self.measurements["check"][0] = out_of_region
        with self.assertRaisesRegex(ValueError, "inside the fit region"):
            fit_ground_plane(self.intrinsics, self.measurements, 0.02)
        self.measurements["check"][0] = self.measurements["fit"][0]
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            fit_ground_plane(self.intrinsics, self.measurements, 0.02)
        self.measurements["check"][0] = original
        self.measurements["width"] = 1920
        with self.assertRaisesRegex(ValueError, "different image sizes"):
            fit_ground_plane(self.intrinsics, self.measurements, 0.02)
