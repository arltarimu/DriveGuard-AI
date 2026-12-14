import unittest

from pc.evaluate_lighting import GROUPS, SCENES, reference_boxes, select_samples


class EvaluateLightingTest(unittest.TestCase):
    def test_selection_is_stable_and_excludes_repeated_prefixes(self):
        rows = []
        for i, (group, scene) in enumerate((group, scene) for group in GROUPS for scene in SCENES):
            for filename, weather in [('00000000-00000001.jpg', 'clear'),
                                      (f'{i + 1:08x}-00000001.jpg', 'clear'),
                                      (f'{i + 8:08x}-00000001.jpg', 'rainy')]:
                rows.append({'timeofday': {'label': group}, 'scene': {'label': scene},
                             'weather': {'label': weather}, 'filepath': f'data/{filename}'})
        actual = select_samples(rows, 1)
        self.assertEqual(actual, select_samples(list(reversed(rows)), 1))
        self.assertEqual(len(actual), len(GROUPS) * len(SCENES))
        self.assertEqual(len({row['filepath'][5:13] for row in actual}), len(actual))
        self.assertTrue(all(row['weather']['label'] == 'clear' for row in actual))

    def test_reference_boxes_map_supported_classes_and_clip_to_image(self):
        row = {'filepath': 'data/example.jpg', 'detections': {'detections': [
            {'label': 'rider', 'bounding_box': [0.75, 0.5, 0.5, 0.25]},
            {'label': 'traffic sign', 'bounding_box': [0.5, 0.5, 0.25, 0.25]},
        ]}}
        self.assertEqual(reference_boxes(row), [('PERSON', (0.75, 0.5, 1.0, 0.75), 1.0)])
