import argparse
import json
import os
from pathlib import Path
import tempfile
import unittest

import numpy as np

from pc.analyze import Detection, MODEL, additional_roi_detections, map_to_frame, postprocess, run, visibility


class PerceptionTests(unittest.TestCase):
    def test_model_boxes_mapping_and_filtering(self):
        boxes = np.array([[0.1, -0.2, 0.8, 1.2], [0.6, 0.1, 0.2, 0.4],
                          [0.1, 0.2, 0.4, 0.5], [0.1, 0.2, 0.4, 0.5]])
        found = postprocess(boxes, [0, 2, 9, 4], [0.8, 0.9, 0.1, 0.9], 4, 0.45)
        self.assertEqual(len(found), 1)
        self.assertEqual(found[0].label, "PERSON")
        self.assertEqual(found[0].box, (0.0, 0.1, 1.0, 0.8))

    def test_cropped_boxes_map_to_source_frame(self):
        detection = Detection("CAR", 0.9, (0.25, 0.5, 0.75, 1.0))
        results = map_to_frame([detection], (0.25, 0.25, 0.75, 0.75))
        self.assertEqual(results[0].box, (0.375, 0.5, 0.625, 0.75))

    def test_flat_image_has_limited_visibility(self):
        self.assertEqual(visibility(np.zeros((320, 320, 3), np.uint8)), "LIMITED")

    def test_additional_roi_boxes_exclude_duplicates_and_crop_fragments(self):
        baseline = [Detection("CAR", 0.5, (0.45, 0.45, 0.55, 0.55))]
        crop = (0.25, 0.25, 0.75, 0.75)
        repeated = Detection("CAR", 0.9, (0.4, 0.4, 0.6, 0.6))
        clipped = Detection("CAR", 0.95, (0, 0.2, 0.1, 0.5))
        new = Detection("CAR", 0.7, (0.125, 0.125, 0.25, 0.25))
        actual = additional_roi_detections(baseline, [repeated, clipped, new, new], crop)
        self.assertEqual(actual, [Detection("CAR", 0.7, (0.3125, 0.3125, 0.375, 0.375))])
        self.assertEqual(len(additional_roi_detections([], [clipped], (0, 0, 1, 1))), 1)

    @unittest.skipUnless(os.environ.get("DRIVEGUARD_FIXTURE"), "real MP4 fixture path is required")
    def test_actual_model_on_real_mp4(self):
        with tempfile.TemporaryDirectory() as root:
            output = Path(root) / "output.ndjson"
            args = argparse.Namespace(input=Path(os.environ["DRIVEGUARD_FIXTURE"]), model=MODEL, output=output,
                                      preview=None, fps=5.0, threshold=0.45, max_frames=5, threads=2, low_light_gamma=False, roi=None)
            results = run(args)
            self.assertEqual(results["analyzed_frames"], 5)
            self.assertGreater(results["detection_observations"]["PERSON"], 0)
            frames = [json.loads(line) for line in output.read_text().splitlines()]
            positions = [item["sourceTimeUs"] for item in frames]
            self.assertEqual(positions, sorted(set(positions)))
            self.assertEqual(positions[0], 0)
            self.assertTrue(all(f["modelMs"] > 0 for f in frames))


    @unittest.skipUnless(os.environ.get("DRIVEGUARD_ROAD_FIXTURE"), "road MP4 fixture path is required")
    def test_actual_mp4_reports_lane_candidates_and_writes_preview(self):
        with tempfile.TemporaryDirectory() as root:
            output = Path(root) / "output.ndjson"
            preview = Path(root) / "preview.mp4"
            args = argparse.Namespace(input=Path(os.environ["DRIVEGUARD_ROAD_FIXTURE"]), model=MODEL, output=output,
                                      preview=preview, fps=5.0, threshold=0.45, max_frames=12, threads=2,
                                      low_light_gamma=False, roi=None, lanes=True,
                                      roi_review=(0.25, 0.42, 0.75, 0.72))
            summary = run(args)
            self.assertGreater(summary["lane_observations"]["BOUNDARIES_OBSERVED"], 0)
            self.assertGreater(preview.stat().st_size, 0)
            rows = [json.loads(line) for line in output.read_text().splitlines()]
            self.assertTrue(any(row["roiReview"]["status"] == "ANALYZED" for row in rows))
            for row in rows:
                combined = row["roiReview"]["detections"]
                self.assertEqual(combined[:len(row["detections"])], row["detections"])
            self.assertTrue(any(row["lane"]["status"] == "BOUNDARIES_OBSERVED" and
                                row["lane"]["left"]["color"] == "YELLOW" and
                                row["lane"]["right"]["color"] == "WHITE" for row in rows))


if __name__ == "__main__":
    unittest.main()
