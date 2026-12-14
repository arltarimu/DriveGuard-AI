import unittest

from pc.motion import Detection, MotionReviewer


def car(left, top=0.6):
    return Detection("CAR", 0.9, (left, top, left + 0.2, 0.9))


class MotionTest(unittest.TestCase):
    def test_candidate_uses_timestamped_persistent_track(self):
        reviewer = MotionReviewer()
        first, _ = reviewer.process(0, [car(0.17)], "NORMAL")
        second, _ = reviewer.process(100_000, [car(0.20)], "NORMAL")
        third, candidates = reviewer.process(200_000, [car(0.23)], "NORMAL")
        self.assertEqual(first[0]["id"], second[0]["id"])
        self.assertEqual(first[0]["id"], third[0]["id"])
        self.assertEqual(candidates[0]["type"], "LATERAL_ENTRY")

    def test_stale_and_limited_inputs_break_track_continuity(self):
        reviewer = MotionReviewer()
        first, _ = reviewer.process(0, [car(0.2)], "NORMAL")
        _, cues = reviewer.process(200_000, [car(0.2)], "LIMITED")
        fresh, _ = reviewer.process(250_000, [car(0.2)], "NORMAL")
        stale, _ = reviewer.process(1_000_000, [car(0.2)], "NORMAL")
        self.assertEqual(cues, [])
        self.assertNotEqual(first[0]["id"], fresh[0]["id"])
        self.assertNotEqual(fresh[0]["id"], stale[0]["id"])
