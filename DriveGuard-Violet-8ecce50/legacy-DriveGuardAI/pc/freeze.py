"""Time-bounded review of user-supplied road observations, without network inputs."""

import json
import math
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from pathlib import Path


@dataclass(frozen=True)
class RoadObservation:
    observed_utc_ms: int
    valid_for_minutes: int
    air_c: float | None
    surface_c: float | None
    moisture: str
    recent_precipitation: bool | None
    exposed_segment: bool


def read_observation(path: Path) -> RoadObservation:
    def temperature(value):
        if value is None:
            return None
        if type(value) not in (int, float) or not -100 <= value <= 120 or not math.isfinite(value):
            raise ValueError("Observation temperatures must be finite temperatures in Celsius.")
        return float(value)

    with path.open(encoding="utf-8-sig") as source:
        text = source.read(32_769)
    if len(text) > 32_768:
        raise ValueError("Road observation file exceeds 32,768 characters.")
    payload = json.loads(text)
    if not isinstance(payload, dict):
        raise ValueError("Road observation must be a JSON object.")
    observed = payload.get("observedUtcMs")
    minutes = payload.get("validForMinutes")
    moisture = payload.get("moisture", "UNKNOWN")
    recent = payload.get("recentPrecipitation")
    exposed = payload.get("exposedSegment", False)
    if type(observed) is not int or observed < 0 or type(minutes) is not int or not 1 <= minutes <= 120:
        raise ValueError("Use observedUtcMs and a validForMinutes integer between 1 and 120.")
    if moisture not in ("UNKNOWN", "DRY", "WET", "SNOW"):
        raise ValueError("Unknown moisture observation.")
    if (recent is not None and type(recent) is not bool) or type(exposed) is not bool:
        raise ValueError("Use true/false for recentPrecipitation and exposedSegment.")
    return RoadObservation(observed, minutes, temperature(payload.get("airC")),
                           temperature(payload.get("surfaceC")), moisture, recent, exposed)


def video_start_ms(text: str) -> int:
    timestamp = datetime.fromisoformat(text.replace("Z", "+00:00"))
    if timestamp.tzinfo is None:
        raise ValueError("Video start must be an ISO 8601 date and time with an explicit offset.")
    delta = timestamp - datetime(1970, 1, 1, tzinfo=timezone.utc)
    return delta // timedelta(milliseconds=1)


def evaluate_freeze(observation: RoadObservation, at_utc_ms: int) -> tuple[str, str]:
    if at_utc_ms < observation.observed_utc_ms:
        return "UNAVAILABLE", "INVALID_OBSERVATION"
    if at_utc_ms - observation.observed_utc_ms >= observation.valid_for_minutes * 60_000:
        return "UNAVAILABLE", "EXPIRED_OBSERVATION"
    surface, air = observation.surface_c, observation.air_c
    if surface is None and air is None:
        return "UNAVAILABLE", "TEMPERATURE_UNKNOWN"
    if observation.moisture == "DRY":
        return "NO_INDICATION", "DRY_REPORTED"
    wet_observed = observation.moisture in ("WET", "SNOW")
    if not wet_observed and observation.recent_precipitation is not True:
        return "UNAVAILABLE", "MOISTURE_UNKNOWN"
    if surface is not None:
        if surface <= 0 and wet_observed:
            return "ELEVATED", "COLD_WET_SURFACE"
        if surface <= 2:
            return "WATCH", "NEAR_FREEZING_AND_MOISTURE"
        return "NO_INDICATION", "SURFACE_ABOVE_THRESHOLD"
    if air <= (3 if observation.exposed_segment else 2):
        return "WATCH", "NEAR_FREEZING_AND_MOISTURE"
    return "NO_INDICATION", "NO_NEAR_FREEZING_SIGNAL"
