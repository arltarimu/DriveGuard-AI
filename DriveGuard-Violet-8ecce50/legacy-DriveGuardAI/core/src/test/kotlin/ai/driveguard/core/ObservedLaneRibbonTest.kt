package ai.driveguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservedLaneRibbonTest {
    private fun edge(vararg points: LanePoint) = LaneBoundary(points.first(), points.last(), MarkingColor.WHITE,
        supportRows = 15, points = points.toList())

    @Test fun sharesOnlyObservedRowsAndFollowsBentCenter() {
        val left = edge(LanePoint(0.5, 0.5), LanePoint(0.36, 0.7), LanePoint(0.1, 0.9))
        val right = edge(LanePoint(0.68, 0.6), LanePoint(0.64, 0.7), LanePoint(0.63, 1.0))
        val slices = ObservedLaneRibbon.slices(LaneReview(LaneStatus.BOUNDARIES_OBSERVED, left, right))
        assertEquals(listOf(0.6, 0.7, 0.9), slices.map { it.y })
        assertEquals(0.5, (slices[1].ribbonLeft + slices[1].ribbonRight) / 2, 0.0001)
        assertTrue(slices.all { it.left < it.ribbonLeft && it.ribbonRight < it.right })
    }

    @Test fun limitedVisibilityIncompleteEdgesAndCrossingsDoNotShowRibbon() {
        val left = edge(LanePoint(0.2, 0.5), LanePoint(0.6, 0.8))
        val right = edge(LanePoint(0.7, 0.5), LanePoint(0.4, 0.8))
        assertTrue(ObservedLaneRibbon.slices(LaneReview(LaneStatus.BOUNDARIES_OBSERVED, left, right)).isEmpty())
        assertTrue(ObservedLaneRibbon.slices(LaneReview(LaneStatus.INSUFFICIENT_EVIDENCE, left)).isEmpty())
        assertTrue(ObservedLaneRibbon.slices(LaneReview(LaneStatus.VISIBILITY_LIMITED)).isEmpty())
    }
}
