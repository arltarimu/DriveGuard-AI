package ai.driveguard.core

import org.junit.Assert.*
import org.junit.Test

class LaneEstimatorTest {
    @Test fun returnsBothObservedMarkingsWithSourceCoordinates() {
        val result = LaneEstimator.review(grid(left = true, right = true))
        assertEquals(LaneStatus.BOUNDARIES_OBSERVED, result.status)
        val left = checkNotNull(result.left)
        val right = checkNotNull(result.right)
        assertEquals(MarkingColor.YELLOW, left.color)
        assertEquals(MarkingColor.WHITE, right.color)
        assertEquals(0.0, left.bottom.x - 51.0 / 191, 0.006)
        assertEquals(0.0, right.bottom.x - 144.0 / 191, 0.006)
        assertTrue(left.supportRows >= 29 && right.supportRows >= 17)
    }

    @Test fun oneMarkingDoesNotCreateAPair() {
        val result = LaneEstimator.review(grid(left = true, right = false))
        assertEquals(LaneStatus.INSUFFICIENT_EVIDENCE, result.status)
        assertNotNull(result.left)
        assertNull(result.right)
    }

    @Test fun darkAndBlankFramesHaveNoBoundaries() {
        assertEquals(LaneReview(LaneStatus.VISIBILITY_LIMITED),
            LaneEstimator.review(IntArray(LaneEstimator.WIDTH * LaneEstimator.HEIGHT)))
        assertEquals(LaneReview(LaneStatus.INSUFFICIENT_EVIDENCE),
            LaneEstimator.review(grid(left = false, right = false)))
    }

    @Test fun projectedCrossingRejectsBothCandidates() {
        val result = LaneEstimator.review(grid(left = true, right = true, rightBase = 110))
        assertEquals(LaneReview(LaneStatus.INCONSISTENT_GEOMETRY), result)
    }

    @Test fun dashedCurveRetainsMeasuredBendInBothBoundaries() {
        val result = LaneEstimator.review(grid(left = true, right = true, bend = 30))
        assertEquals(LaneStatus.BOUNDARIES_OBSERVED, result.status)
        for (lane in listOf(checkNotNull(result.left), checkNotNull(result.right))) {
            assertTrue(lane.points.size > 2)
            val middle = (lane.top.y + lane.bottom.y) / 2
            val chord = (lane.top.x + lane.bottom.x) / 2
            assertTrue("Curve must not collapse to its straight chord", chord - lane.xAt(middle) > 0.011)
        }
    }

    private fun grid(left: Boolean, right: Boolean, rightBase: Int = 145, bend: Int = 0): IntArray {
        val width = LaneEstimator.WIDTH
        val height = LaneEstimator.HEIGHT
        val rgb = IntArray(width * height) { i ->
            val level = if (i / width < 64) 118 else 74
            (level shl 16) or (level shl 8) or level
        }
        for (y in 66..98) {
            val offset = (18 * (98 - y) + 8) / 16
            val shift = bend * (98 - y) * (98 - y) / (37 * 37)
            if (left) for (x in (51 + offset + shift - 1)..(51 + offset + shift + 1)) rgb[y * width + x] = 0xf4d62e
            if (right && y % 12 < 8) for (x in (rightBase - offset + shift - 1)..(rightBase - offset + shift + 1)) {
                rgb[y * width + x] = 0xf5f3ef
            }
        }
        return rgb
    }
}
