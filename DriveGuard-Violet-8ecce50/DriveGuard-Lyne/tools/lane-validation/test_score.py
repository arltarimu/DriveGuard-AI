import unittest

from score import classify, compare, image_x, summarize


class LaneScoringTest(unittest.TestCase):
    def test_interpolates_only_the_displayed_span(self):
        self.assertAlmostEqual(239.5, image_x("0.4:0.65;0.6:0.85", 201.75))
        self.assertIsNone(image_x("0.4:0.65;0.6:0.85", 250))
        self.assertIsNone(image_x("0.4:0.65;nan:0.75;0.6:0.85", 201.75))

    def test_does_not_mix_missing_points_with_large_errors(self):
        self.assertEqual(("missing", None), classify(None, 80))
        self.assertEqual(("within_tolerance", 10), classify(90, 80))
        self.assertEqual(("outside_tolerance", 11), classify(91, 80))

    def test_never_scores_a_different_source_frame(self):
        label = dict(clip="curves", request_us="1000", selected_pts_us="1200", y_px="213",
                     left_x_px="125", right_x_px="")
        output = dict(clip="curves.rgb", request_us="1000", selected_pts_us="1300",
                      baseline_left="", candidate_left="")
        with self.assertRaisesRegex(ValueError, "Source frame mismatch"):
            compare([label], [output])
        output["selected_pts_us"] = "1200"
        result = summarize(compare([label], [output]))
        self.assertEqual(1, result["versions"]["baseline"]["all"]["left"]["missing"])
        self.assertNotIn("right", result["versions"]["baseline"]["all"])


if __name__ == "__main__":
    unittest.main()
