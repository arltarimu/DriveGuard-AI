import unittest

import cv2
import numpy as np

from pc.ego_motion import EgoMotionReviewer, background_mask


class EgoMotionTest(unittest.TestCase):
    def setUp(self):
        pattern = np.random.default_rng(710).integers(0, 255, (216, 384), dtype=np.uint8)
        pattern = cv2.GaussianBlur(pattern, (5, 5), 0)
        self.frame = cv2.cvtColor(pattern, cv2.COLOR_GRAY2BGR)

    def test_known_camera_shift_is_removed_from_tracked_object(self):
        shift = np.float32([[1, 0, 8], [0, 1, -3]])
        moved = cv2.warpAffine(self.frame, shift, (384, 216))
        original_box = (0.40, 0.41, 0.54, 0.63)
        dx, dy = 8 / 384 + 0.04, -3 / 216
        new_box = (original_box[0] + dx, original_box[1] + dy,
                   original_box[2] + dx, original_box[3] + dy)
        cv2.rectangle(moved, (int(new_box[0] * 384), int(new_box[1] * 216)),
                      (int(new_box[2] * 384), int(new_box[3] * 216)), (30, 210, 60), -1)
        track = lambda box: {"id": 5, "class": "CAR", "box": box}
        reviewer = EgoMotionReviewer()
        self.assertEqual(reviewer.process(0, self.frame, [track(original_box)], "NORMAL")["status"], "FIRST_FRAME")
        result = reviewer.process(200_000, moved, [track(new_box)], "NORMAL")
        self.assertEqual(result["status"], "ESTIMATE", result)
        self.assertAlmostEqual(result["previousToCurrent"][0][2], 8 / 384, delta=0.004)
        self.assertAlmostEqual(result["previousToCurrent"][1][2], -3 / 216, delta=0.004)
        self.assertEqual(len(result["trackResiduals"]), 1)
        residual = result["trackResiduals"][0]
        self.assertEqual(residual["trackId"], 5)
        self.assertAlmostEqual(residual["imageResidualPerSecond"][0], 0.2, delta=0.025)
        self.assertAlmostEqual(residual["imageResidualPerSecond"][1], 0, delta=0.025)

    def test_low_visibility_and_timestamp_gaps_do_not_reuse_old_pose(self):
        reviewer = EgoMotionReviewer()
        reviewer.process(0, self.frame, [], "NORMAL")
        self.assertEqual(reviewer.process(800_000, self.frame, [], "NORMAL"), {"status": "FRAME_GAP"})
        self.assertEqual(reviewer.process(820_000, self.frame, [], "LOW_LIGHT"), {"status": "VISIBILITY_LIMITED"})
        self.assertEqual(reviewer.process(850_000, self.frame, [], "NORMAL"), {"status": "FIRST_FRAME"})

    def test_textureless_frames_and_object_exclusion(self):
        reviewer = EgoMotionReviewer()
        blank = np.zeros_like(self.frame)
        reviewer.process(0, blank, [], "NORMAL")
        self.assertEqual(reviewer.process(150_000, blank, [], "NORMAL"), {"status": "INSUFFICIENT_BACKGROUND"})
        mask = background_mask((216, 384), [{"box": (0.41, 0.41, 0.59, 0.59)}])
        self.assertEqual(mask[108, 192], 0)
        self.assertEqual(mask[5, 5], 255)
