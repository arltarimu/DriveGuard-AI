import unittest

import numpy as np

from pc.yolop import MEAN, STD, focus_channels, foreground, mask_iou, prepare


class YoloPSurfaceTest(unittest.TestCase):
    def test_preprocessing_preserves_image_shape_and_crops_padding(self):
        frame = np.zeros((90, 160, 3), dtype=np.uint8)
        frame[:, :, 2] = 255
        tensor, crop = prepare(frame, 320)
        self.assertEqual(tensor.shape, (3, 320, 320))
        np.testing.assert_allclose(tensor[:, 0, 0], (114 / 255 - MEAN) / STD)
        np.testing.assert_allclose(tensor[:, 70, 0], ([1, 0, 0] - MEAN) / STD)
        scores = np.zeros((2, 320, 320), dtype=np.float32)
        scores[1, :80] = 1
        result = foreground(scores, (320, 320), crop)
        self.assertEqual(result.shape, (180, 320))
        self.assertEqual(result.sum(), 10 * 320)

    def test_ncnn_focus_interleaves_pixels_in_pinned_model_order(self):
        rgb = np.arange(12).reshape(3, 2, 2)
        packed = focus_channels(rgb)
        self.assertEqual(packed.shape, (12, 1, 1))
        np.testing.assert_array_equal(packed[:, 0, 0], [0, 4, 8, 2, 6, 10, 1, 5, 9, 3, 7, 11])

    def test_mask_agreement_is_defined_only_when_one_mask_is_nonempty(self):
        empty = np.zeros((2, 2), dtype=bool)
        first = np.array([[True, True], [False, False]])
        second = np.array([[False, True], [True, False]])
        self.assertIsNone(mask_iou(empty, empty))
        self.assertEqual(mask_iou(first, second), 1 / 3)
        self.assertEqual(mask_iou(empty, second), 0)
