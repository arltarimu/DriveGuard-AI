import hashlib
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

import numpy as np

from pc.ground_projection import GroundProjection
from pc.motion import Detection


class GroundProjectionTest(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.profile = Path(directory.name) / "intrinsics.json"
        self.report_path = Path(directory.name) / "ground.json"
        self.profile.write_text(json.dumps({
            "schema": 1, "model": "opencv_pinhole", "width": 640, "height": 480,
            "cameraMatrix": [[500, 0, 320], [0, 500, 240], [0, 0, 1]],
            "distortion": [0, 0, 0, 0, 0],
        }))
        self.report = {
            "schema": 1, "model": "fixed_camera_flat_plane", "width": 640, "height": 480,
            "passed": True, "maxAllowedErrorM": 0.2, "heldOutGroundErrorM": {"max": 0.1},
            "intrinsicsSha256": hashlib.sha256(self.profile.read_bytes()).hexdigest(),
            "normalizedImageToGroundM": [[4, 0, 0], [0, 0, 12], [0, 2, 1]],
            "supportedNormalizedPolygon": [[-0.25, 0], [0.25, 0], [0.25, 0.3], [-0.25, 0.3]],
        }

    def load(self):
        self.report_path.write_text(json.dumps(self.report))
        return GroundProjection(self.profile, self.report_path)

    def test_ground_contact_projects_only_in_supported_conditions(self):
        ground = self.load()
        centered = Detection("CAR", 0.9, (0.4, 0.3, 0.6, 0.75))
        estimate = ground.estimate(centered, "NORMAL")
        self.assertEqual(estimate["status"], "ESTIMATE")
        self.assertAlmostEqual(estimate["rightM"], -0.004 / 1.478)
        self.assertAlmostEqual(estimate["forwardM"], 12 / 1.478)
        self.assertEqual(ground.estimate(centered, "LOW_LIGHT"), {"status": "VISIBILITY_LIMITED"})
        self.assertEqual(ground.estimate(Detection("CAR", 0.9, (0.03, 0.3, 0.1, 0.75)), "NORMAL"),
                         {"status": "OUTSIDE_CALIBRATION"})
        self.assertEqual(ground.estimate(Detection("CAR", 0.9, (0.4, 0.3, 0.6, 1)), "NORMAL"),
                         {"status": "CLIPPED_BOX"})
        self.assertEqual(ground.estimate(Detection("LIGHT", 0.9, centered.box), "NORMAL"),
                         {"status": "UNSUPPORTED_CLASS"})

    def test_wrong_profile_or_video_size_refuses_projection(self):
        ground = self.load()
        ground.verify_frame(np.zeros((480, 640, 3), dtype=np.uint8))
        with self.assertRaisesRegex(ValueError, "size differs"):
            ground.verify_frame(np.zeros((720, 1280, 3), dtype=np.uint8))
        self.report["intrinsicsSha256"] = "changed"
        with self.assertRaisesRegex(ValueError, "different intrinsics"):
            self.load()
        self.report["passed"] = False
        with self.assertRaisesRegex(ValueError, "passing ground validation"):
            self.load()
