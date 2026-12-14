import unittest

import numpy as np

from pc.depth_review import MEAN, STD, camera_tensor, display_normalize


class DepthReviewTest(unittest.TestCase):
    def test_rgb_normalization_and_aspect_ratio(self):
        image = np.zeros((180, 320, 3), dtype=np.uint8)
        image[:, :, 2] = 255
        value = camera_tensor(image, 280)
        self.assertEqual(value.shape, (1, 3, 154, 280))
        self.assertEqual(value.dtype, np.float32)
        np.testing.assert_allclose(value[0, :, 0, 0], ([1, 0, 0] - MEAN) / STD)

    def test_relative_preview_scales_each_frame_without_metric_claim(self):
        raw = np.arange(100, dtype=np.float32).reshape(10, 10)
        first = display_normalize(raw)
        second = display_normalize(raw * 2 + 30)
        self.assertEqual((first.min(), first.max()), (0, 1))
        np.testing.assert_allclose(first, second, atol=1e-6)

    def test_rejects_flat_and_nonfinite_maps(self):
        with self.assertRaisesRegex(ValueError, "flat"):
            display_normalize(np.ones((4, 4)))
        with self.assertRaisesRegex(ValueError, "invalid"):
            display_normalize(np.array([[1, np.nan]]))
