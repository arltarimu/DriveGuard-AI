package ai.driveguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePreviewTest {
    private val observed = CameraFrameStamp(1_000_000, 1_000, 640, 480, 0)

    @Test fun boundedSourceLagAndWallClockAgeBothMatter() {
        val preview = observed.copy(sourceUs = 1_200_000, receivedMs = 1_200)
        assertTrue(LivePreview.canOverlay(preview, observed, 1_449))
        assertFalse(LivePreview.canOverlay(preview, observed, 1_450))
        assertFalse(LivePreview.canOverlay(preview.copy(sourceUs = 1_200_001), observed, 1_250))
    }

    @Test fun futureOrBackdatedResultsAreHeld() {
        val preview = observed.copy(sourceUs = observed.sourceUs - 1)
        assertFalse(LivePreview.canOverlay(preview, observed, 1_100))
        assertFalse(LivePreview.canOverlay(observed.copy(receivedMs = 999), observed, 1_100))
        assertFalse(LivePreview.canOverlay(observed, observed, 999))
    }

    @Test fun matchingTimesDoNotPermitAnOverlayInDifferentGeometry() {
        assertFalse(LivePreview.canOverlay(observed.copy(width = 1280), observed, 1_001))
        assertFalse(LivePreview.canOverlay(observed.copy(height = 720), observed, 1_001))
        assertFalse(LivePreview.canOverlay(observed.copy(rotationDegrees = 180), observed, 1_001))
    }

    @Test fun slowDisplayReceivesOnlyTheNewestPendingFrame() {
        val frames = LatestFrameSlot<Int>()
        assertNull(frames.take())
        assertTrue(frames.offer(1))
        for (frame in 2..100) assertFalse(frames.offer(frame))
        assertEquals(100, frames.take())
        assertNull(frames.take())
        assertTrue(frames.offer(101))
        assertEquals(101, frames.take())
    }
}
