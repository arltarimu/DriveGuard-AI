package ai.driveguard.core

import org.junit.Assert.assertEquals
import org.junit.Test

class LaneDisplayTrackerTest {
    private fun pair(shift: Double, top: Double = 0.58): LaneReview {
        val left = LaneBoundary(LanePoint(0.34 + shift, top), LanePoint(0.22 + shift, 0.86),
            MarkingColor.YELLOW, 20)
        val right = LaneBoundary(LanePoint(0.62 + shift, top), LanePoint(0.78 + shift, 0.86),
            MarkingColor.WHITE, 20)
        return LaneReview(LaneStatus.BOUNDARIES_OBSERVED, left, right)
    }

    @Test fun filtersSmallPositionChangesButDoesNotExtendCurrentSupport() {
        val tracker = LaneDisplayTracker()
        tracker.update(pair(0.0), 1_000)
        val current = pair(0.03, 0.63)
        val displayed = tracker.update(current, 1_180)
        assertEquals(0.63, displayed.left!!.top.y, 0.0)
        assertEquals(0.2416, displayed.left!!.bottom.x, 0.00001)
        assertEquals(current.left!!.supportRows, displayed.left!!.supportRows)
    }

    @Test fun discardsHistoryAcrossMissingFramesOrLongGaps() {
        val tracker = LaneDisplayTracker()
        val next = pair(0.025)
        tracker.update(pair(0.0), 1_000)
        val hold = LaneReview(LaneStatus.STALE_FRAME)
        assertEquals(hold, tracker.update(hold, 1_180))
        assertEquals(next, tracker.update(next, 1_360))
        assertEquals(pair(0.02), tracker.update(pair(0.02), 1_900))
    }

    @Test fun doesNotEaseAcrossAChangeToASeparateLane() {
        val tracker = LaneDisplayTracker()
        tracker.update(pair(0.0), 1_000)
        assertEquals(pair(0.16), tracker.update(pair(0.16), 1_180))
    }
}
