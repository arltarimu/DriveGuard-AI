import json
from dataclasses import replace
from pathlib import Path
import tempfile
import unittest

from pc.freeze import RoadObservation, evaluate_freeze, read_observation, video_start_ms


class FreezeTest(unittest.TestCase):
    observation = RoadObservation(1000, 30, -1.0, -0.2, "WET", None, False)

    def test_distinguishes_surface_temperature_from_air_only(self):
        self.assertEqual(evaluate_freeze(self.observation, 1000), ("ELEVATED", "COLD_WET_SURFACE"))
        self.assertEqual(evaluate_freeze(replace(self.observation, surface_c=None), 1000)[0], "WATCH")
        self.assertEqual(evaluate_freeze(replace(self.observation, surface_c=3), 1000)[0], "NO_INDICATION")

    def test_recent_precipitation_and_unknown_moisture(self):
        unknown = replace(self.observation, moisture="UNKNOWN")
        self.assertEqual(evaluate_freeze(unknown, 1000), ("UNAVAILABLE", "MOISTURE_UNKNOWN"))
        self.assertEqual(evaluate_freeze(replace(unknown, recent_precipitation=True), 1000)[0], "WATCH")

    def test_expiry_future_timestamp_exposure_and_utc_alignment(self):
        self.assertEqual(evaluate_freeze(self.observation, 999)[1], "INVALID_OBSERVATION")
        self.assertEqual(evaluate_freeze(self.observation, 1_801_000)[1], "EXPIRED_OBSERVATION")
        borderline = replace(self.observation, surface_c=None, air_c=2.6)
        self.assertEqual(evaluate_freeze(borderline, 1000)[0], "NO_INDICATION")
        self.assertEqual(evaluate_freeze(replace(borderline, exposed_segment=True), 1000)[0], "WATCH")
        self.assertEqual(video_start_ms("1970-01-01T09:00:01+09:00"), 1000)
        with self.assertRaises(ValueError):
            video_start_ms("2026-12-11T09:00:00")

    def test_parser_validates_temperature_age_and_boolean_type(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "observation.json"
            data = dict(observedUtcMs=1000, validForMinutes=30, airC=-1, surfaceC=-0.2, moisture="WET")
            path.write_text(json.dumps(data))
            self.assertEqual(read_observation(path), self.observation)
            for substitute in ({"airC": True}, {"validForMinutes": 121}, {"exposedSegment": "false"}):
                path.write_text(json.dumps(dict(data, **substitute)))
                with self.assertRaises(ValueError):
                    read_observation(path)
