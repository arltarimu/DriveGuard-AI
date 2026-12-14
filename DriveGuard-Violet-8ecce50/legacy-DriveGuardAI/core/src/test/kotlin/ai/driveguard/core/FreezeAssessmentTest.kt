package ai.driveguard.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FreezeAssessmentTest {
    private val fresh = RoadObservation(1000, 30, -1.0, -0.2, SurfaceMoisture.WET, null, false)

    @Test fun distinguishesMeasuredWetColdSurfaceFromAirTemperature() {
        assertEquals(FreezeLevel.ELEVATED, evaluateFreeze(fresh, 1000).level)
        assertEquals(FreezeLevel.WATCH, evaluateFreeze(fresh.copy(surfaceC = null), 1000).level)
        assertEquals(FreezeLevel.NO_INDICATION, evaluateFreeze(fresh.copy(surfaceC = 3.0), 1000).level)
    }

    @Test fun recentPrecipitationIsNotDirectWetSurfaceEvidence() {
        val unknown = fresh.copy(moisture = SurfaceMoisture.UNKNOWN)
        assertEquals(FreezeReason.MOISTURE_UNKNOWN, evaluateFreeze(unknown, 1000).reason)
        assertEquals(FreezeLevel.WATCH, evaluateFreeze(unknown.copy(recentPrecipitation = true), 1000).level)
        assertEquals(FreezeReason.DRY_REPORTED, evaluateFreeze(fresh.copy(moisture = SurfaceMoisture.DRY,
            recentPrecipitation = true), 1000).reason)
    }

    @Test fun invalidFutureAndStaleObservationsDoNotProduceWarnings() {
        assertEquals(FreezeReason.MISSING_OBSERVATION, evaluateFreeze(null, 1000).reason)
        assertEquals(FreezeReason.INVALID_OBSERVATION, evaluateFreeze(fresh, 999).reason)
        assertEquals(FreezeReason.EXPIRED_OBSERVATION, evaluateFreeze(fresh, 1_801_000).reason)
        assertEquals(FreezeReason.INVALID_OBSERVATION, evaluateFreeze(fresh.copy(surfaceC = Double.NaN), 1000).reason)
        assertEquals(FreezeReason.TEMPERATURE_UNKNOWN, evaluateFreeze(fresh.copy(airC = null, surfaceC = null), 1000).reason)
    }

    @Test fun exposureOnlyChangesTheNearFreezingAirThreshold() {
        val borderline = fresh.copy(surfaceC = null, airC = 2.6)
        assertEquals(FreezeLevel.NO_INDICATION, evaluateFreeze(borderline, 1000).level)
        assertEquals(FreezeLevel.WATCH, evaluateFreeze(borderline.copy(exposedSegment = true), 1000).level)
    }
}
