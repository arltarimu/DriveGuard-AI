package com.lyne.adas.l1.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveCurveTimingTest {
    @Test fun acceptsFreshFramesAndRejectsStaleOrFutureFrames() {
        val received = 2_000_000_000L
        assertTrue(LiveCurveTiming.isFresh(received, received))
        assertTrue(LiveCurveTiming.isFresh(received + LiveCurveTiming.MAX_AGE_NS, received))
        assertFalse(LiveCurveTiming.isFresh(received + LiveCurveTiming.MAX_AGE_NS + 1, received))
        assertFalse(LiveCurveTiming.isFresh(received - 1, received))
    }
}
