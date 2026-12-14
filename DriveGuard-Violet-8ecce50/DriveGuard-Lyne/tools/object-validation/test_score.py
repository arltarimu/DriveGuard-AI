import unittest

from score import iou, score_frames


class ObjectScoringTest(unittest.TestCase):
    def test_nonoverlapping_boxes_are_zero(self):
        self.assertEqual(0, iou([0, 0, 0.3, 0.4], [0.5, 0.5, 1, 1]))

    def test_requires_class_match_and_assigns_each_prediction_once(self):
        key = ("road", 250)
        same_car = ("CAR", [0, 0, 0.4, 0.4])
        labels = {key: [same_car, same_car, ("PEDESTRIAN", same_car[1])]}
        result = score_frames(labels, {key: {"detections": [{"class": "CAR", "box": same_car[1]}]}})
        self.assertEqual(1, sum(p["match"] is not None for p in result))
        self.assertIsNone(result[-1]["match"])

    def test_missing_video_timestamp_is_an_error(self):
        with self.assertRaisesRegex(ValueError, "No analyzed video frame"):
            score_frames({("road", 250): []}, {})


if __name__ == "__main__":
    unittest.main()
