import json
from pathlib import Path
import tempfile
import unittest

from pc.evaluate_events import TimedEvent, read_episodes, score


class EventReviewTest(unittest.TestCase):
    def test_collapses_duplicates_and_keeps_signed_lead_time(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "predictions.ndjson"
            def frame(time, with_cue):
                return {"sourceTimeUs": time,
                        "candidates": [{"type": "APPROACH", "trackId": 1}] if with_cue else []}
            path.write_text("\n".join(json.dumps(row) for row in [
                frame(0, False), frame(500_000, True), frame(800_000, True),
                frame(1_700_000, False), frame(2_200_000, True), frame(3_000_000, False)]))
            episodes = read_episodes(path, 0, 3_000_000)
            self.assertEqual(len(episodes), 2)
            results = score([TimedEvent("APPROACH", 700_000, 950_000),
                             TimedEvent("APPROACH", 2_100_000, 2_600_000)], episodes, 400_000)
            self.assertEqual(results["APPROACH"]["lead_times_ms"], [200, -100])

    def test_unannotated_prediction_and_missed_event_are_separate(self):
        results = score([TimedEvent("LATERAL_ENTRY", 2_000_000, 2_500_000)],
                        [TimedEvent("LATERAL_ENTRY", 600_000, 700_000)], 200_000)
        self.assertEqual(results["LATERAL_ENTRY"]["missed"], 1)
        self.assertEqual(results["LATERAL_ENTRY"]["unmatched_predictions"], 1)

    def test_requires_a_prediction_interval_and_candidate_field(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "predictions.ndjson"
            path.write_text('{"sourceTimeUs":100,"candidates":[]}\n')
            with self.assertRaisesRegex(ValueError, "span"):
                read_episodes(path, 0, 500)
            path.write_text('{"sourceTimeUs":100}\n')
            with self.assertRaisesRegex(ValueError, "candidates"):
                read_episodes(path, 0, 500)

    def test_nested_windows_do_not_lose_matches(self):
        truth = [TimedEvent("APPROACH", 500_000, 2_500_000),
                 TimedEvent("APPROACH", 700_000, 1_000_000)]
        predictions = [TimedEvent("APPROACH", 900_000, 950_000),
                       TimedEvent("APPROACH", 2_200_000, 2_300_000)]
        results = score(truth, predictions, 0)["APPROACH"]
        self.assertEqual(results["true_positives"], 2)
        self.assertEqual(results["missed"], 0)
        self.assertEqual(results["unmatched_predictions"], 0)
        self.assertEqual(results["lead_times_ms"], [-1700, -200])

    def test_requires_frame_cadence_inside_verified_interval(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "predictions.ndjson"
            rows = [
                {"sourceTimeUs": time, "candidates": []}
                for time in (0, 200_000, 1_400_000, 1_600_000)
            ]
            path.write_text("\n".join(map(json.dumps, rows)))
            with self.assertRaisesRegex(ValueError, "frame gap"):
                read_episodes(path, 100_000, 1_500_000, 1_000_000)
            self.assertEqual(read_episodes(path, 800_000, 1_500_000, 1_000_000), [])
            with self.assertRaisesRegex(ValueError, "No analyzed frames"):
                read_episodes(path, 300_000, 500_000, 1_000_000)
