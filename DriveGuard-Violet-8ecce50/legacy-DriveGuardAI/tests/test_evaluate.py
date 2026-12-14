import unittest

from pc.evaluate import evaluate


class EvaluationTest(unittest.TestCase):
    def test_matching_is_one_to_one_and_unannotated_frames_are_excluded(self):
        a = ("CAR", (0.2, 0.2, 0.4, 0.4), 0.9)
        b = ("PERSON", (0.6, 0.6, 0.8, 0.8), 0.9)
        result = evaluate({0: [a, b], 1: []}, {0: [a, a], 1: [a], 2: [b]}, 0.5)
        self.assertEqual(result["excludedUnannotatedFrames"], 1)
        self.assertEqual(result["classes"]["CAR"]["precision"], 1 / 3)
        self.assertEqual(result["classes"]["PERSON"]["fn"], 1)

    def test_reports_missing_aligned_frames(self):
        with self.assertRaisesRegex(ValueError, "not processed"):
            evaluate({2: []}, {1: []}, 0.5)

    def test_scope_and_error_rates_include_empty_annotated_frames(self):
        car = ("CAR", (0.6, 0.2, 0.8, 0.4), 0.9)
        out_of_scope = [("CAR", (0.0, 0.2, 0.2, 0.4), 0.9),
                        ("CAR", (0.6, 0.2, 0.65, 0.4), 0.9),
                        ("TRUCK", car[1], 0.9)]
        report = evaluate({0: [car], 1: [car], 2: []},
                          {0: [car, *out_of_scope], 1: out_of_scope, 2: [car]},
                          0.5, label="CAR", min_box_width=0.1, center_x_min=0.5,
                          include_frame_details=True)
        self.assertEqual(report["classes"], {"CAR": {"tp": 1, "fp": 1, "fn": 1,
                                                    "precision": 0.5, "recall": 0.5,
                                                    "falseDiscoveryRate": 0.5, "missRate": 0.5}})
        self.assertEqual([frame["objects"][0]["outcome"] for frame in report["frames"]], ["tp", "fn", "fp"])
        empty = evaluate({0: []}, {0: []}, 0.5, label="CAR")
        self.assertIsNone(empty["classes"]["CAR"]["missRate"])
