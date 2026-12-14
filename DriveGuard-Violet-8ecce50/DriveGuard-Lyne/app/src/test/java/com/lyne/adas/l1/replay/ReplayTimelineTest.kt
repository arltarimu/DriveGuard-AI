package com.lyne.adas.l1.replay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayTimelineTest {
    @Test fun playsToTheLastValidInstantAndThenStops() {
        assertEquals(250L, ReplayTimeline.nextPlaybackTime(0, 620))
        assertEquals(619L, ReplayTimeline.nextPlaybackTime(500, 620))
        assertEquals(null, ReplayTimeline.nextPlaybackTime(619, 620))
        assertEquals(null, ReplayTimeline.nextPlaybackTime(0, 1))
    }

    @Test fun carriesTrackingOnlyAcrossNearbyDistinctForwardSamples() {
        assertTrue(ReplayTimeline.continuesTracking(250_000L, 500_000L))
        assertTrue(ReplayTimeline.continuesTracking(0L, 500_000L))
        assertFalse(ReplayTimeline.continuesTracking(250_000L, 250_000L))
        assertFalse(ReplayTimeline.continuesTracking(250_000L, 100_000L))
        assertFalse(ReplayTimeline.continuesTracking(250_000L, 750_001L))
    }

    @Test fun seeksToAValidInstantBeforeEndOfStream() {
        assertEquals(0L, ReplayTimeline.timeInClip(-500, 1_000))
        assertEquals(999L, ReplayTimeline.timeInClip(1_500, 1_000))
        assertEquals(123_000L, ReplayTimeline.timeUs(123, 1_000))
    }

    @Test fun warmupUsesRealDistinctTimestampsInPresentationOrder() {
        val available = listOf(990_000L, 500_000L, 250_000L, 500_000L, 0L, 750_000L, 1_030_000L)
        assertEquals(listOf(0L, 250_000L, 500_000L, 750_000L, 990_000L),
            ReplayTimeline.trackingTimes(available, 1_000_000))
        assertEquals(listOf(0L, 250_000L), ReplayTimeline.trackingTimes(available, 260_000))
        assertEquals(listOf(0L), ReplayTimeline.trackingTimes(available, 0))
    }
}
