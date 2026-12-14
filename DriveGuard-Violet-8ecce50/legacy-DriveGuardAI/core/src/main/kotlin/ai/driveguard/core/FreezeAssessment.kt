package ai.driveguard.core

enum class SurfaceMoisture { UNKNOWN, DRY, WET, SNOW }
enum class FreezeLevel { UNAVAILABLE, NO_INDICATION, WATCH, ELEVATED }
enum class FreezeReason {
    MISSING_OBSERVATION, INVALID_OBSERVATION, EXPIRED_OBSERVATION,
    TEMPERATURE_UNKNOWN, MOISTURE_UNKNOWN, DRY_REPORTED, SURFACE_ABOVE_THRESHOLD,
    NO_NEAR_FREEZING_SIGNAL, COLD_WET_SURFACE, NEAR_FREEZING_AND_MOISTURE,
}

data class RoadObservation(
    val observedUtcMs: Long,
    val validForMinutes: Int,
    val airC: Double?,
    val surfaceC: Double?,
    val moisture: SurfaceMoisture,
    val recentPrecipitation: Boolean?,
    val exposedSegment: Boolean,
) {
    fun isValid() = observedUtcMs >= 0 && validForMinutes in 1..120 &&
        listOfNotNull(airC, surfaceC).all { it.isFinite() && it in -100.0..120.0 }
}

data class FreezeAssessment(val level: FreezeLevel, val reason: FreezeReason)

fun evaluateFreeze(observation: RoadObservation?, atUtcMs: Long): FreezeAssessment {
    if (observation == null) return FreezeAssessment(FreezeLevel.UNAVAILABLE, FreezeReason.MISSING_OBSERVATION)
    if (!observation.isValid() || atUtcMs < observation.observedUtcMs) {
        return FreezeAssessment(FreezeLevel.UNAVAILABLE, FreezeReason.INVALID_OBSERVATION)
    }
    if (atUtcMs - observation.observedUtcMs >= observation.validForMinutes * 60_000L) {
        return FreezeAssessment(FreezeLevel.UNAVAILABLE, FreezeReason.EXPIRED_OBSERVATION)
    }
    val surface = observation.surfaceC
    val air = observation.airC
    if (surface == null && air == null) {
        return FreezeAssessment(FreezeLevel.UNAVAILABLE, FreezeReason.TEMPERATURE_UNKNOWN)
    }
    if (observation.moisture == SurfaceMoisture.DRY) {
        return FreezeAssessment(FreezeLevel.NO_INDICATION, FreezeReason.DRY_REPORTED)
    }
    val wetObserved = observation.moisture == SurfaceMoisture.WET || observation.moisture == SurfaceMoisture.SNOW
    if (!wetObserved && observation.recentPrecipitation != true) {
        return FreezeAssessment(FreezeLevel.UNAVAILABLE, FreezeReason.MOISTURE_UNKNOWN)
    }
    if (surface != null) {
        if (surface <= 0 && wetObserved) {
            return FreezeAssessment(FreezeLevel.ELEVATED, FreezeReason.COLD_WET_SURFACE)
        }
        if (surface <= 2) return FreezeAssessment(FreezeLevel.WATCH, FreezeReason.NEAR_FREEZING_AND_MOISTURE)
        return FreezeAssessment(FreezeLevel.NO_INDICATION, FreezeReason.SURFACE_ABOVE_THRESHOLD)
    }
    val airThreshold = if (observation.exposedSegment) 3.0 else 2.0
    return if (checkNotNull(air) <= airThreshold) {
        FreezeAssessment(FreezeLevel.WATCH, FreezeReason.NEAR_FREEZING_AND_MOISTURE)
    } else {
        FreezeAssessment(FreezeLevel.NO_INDICATION, FreezeReason.NO_NEAR_FREEZING_SIGNAL)
    }
}
