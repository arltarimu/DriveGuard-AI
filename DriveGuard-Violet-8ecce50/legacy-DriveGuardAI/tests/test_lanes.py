import unittest

import numpy as np

from pc.lanes import HEIGHT, WIDTH, LaneReview, review_lanes


def grid(left=True, right=True, right_base=145):
    rgb = np.full((HEIGHT, WIDTH, 3), 74, dtype=np.uint8)
    rgb[:64] = 118
    for y in range(66, 99):
        shift = (18 * (98-y) + 8) // 16
        if left:
            rgb[y, 50+shift:53+shift] = (244, 214, 46)
        if right and y % 12 < 8:
            x = right_base - shift
            rgb[y, x-1:x+2] = (245, 243, 239)
    return rgb


class LaneTests(unittest.TestCase):
    def test_both_markings_match_source_geometry(self):
        result = review_lanes(grid(), "NORMAL")
        self.assertEqual(result.status, "BOUNDARIES_OBSERVED")
        self.assertEqual(result.left.color, "YELLOW")
        self.assertEqual(result.right.color, "WHITE")
        self.assertAlmostEqual(result.left.bottom[0], 51/191, delta=0.006)
        self.assertAlmostEqual(result.right.bottom[0], 144/191, delta=0.006)

    def test_partial_and_blank_frames_have_no_confirmed_pair(self):
        result = review_lanes(grid(right=False), "NORMAL")
        self.assertEqual(result.status, "INSUFFICIENT_EVIDENCE")
        self.assertIsNotNone(result.left)
        self.assertIsNone(result.right)
        self.assertEqual(review_lanes(grid(False, False), "NORMAL"), LaneReview("INSUFFICIENT_EVIDENCE"))

    def test_visibility_limited_suppresses_otherwise_plausible_markings(self):
        self.assertEqual(review_lanes(grid(), "LOW_LIGHT"), LaneReview("VISIBILITY_LIMITED"))

    def test_crossing_geometry_is_rejected(self):
        self.assertEqual(review_lanes(grid(right_base=110), "NORMAL"), LaneReview("INCONSISTENT_GEOMETRY"))
