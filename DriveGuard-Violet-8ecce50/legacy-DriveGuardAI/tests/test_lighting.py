import unittest

import numpy as np

from pc.lighting import GAMMA, measure_lighting


class LightingTest(unittest.TestCase):
    def test_source_lighting_reports_limited_cases(self):
        def measure(*levels):
            values = np.repeat(levels, 4).astype(np.uint8)
            return measure_lighting(np.broadcast_to(values[None, :, None], (4, len(values), 3)))

        self.assertEqual(measure(20, 60), ("LOW_LIGHT", "LOW_LIGHT"))
        self.assertEqual(measure(20, 21), ("LIMITED", "LOW_CONTRAST"))
        self.assertEqual(measure(0, 0, 255, 100), ("LIMITED", "MIXED_CLIPPING"))
        self.assertEqual(measure(250, 255), ("LIMITED", "OVEREXPOSED"))
        self.assertEqual(measure(45, 100), ("NORMAL", "NONE"))

    def test_gamma_matches_shared_reference_levels(self):
        self.assertEqual(GAMMA[[0, 28, 255]].tolist(), [0, 54, 255])
