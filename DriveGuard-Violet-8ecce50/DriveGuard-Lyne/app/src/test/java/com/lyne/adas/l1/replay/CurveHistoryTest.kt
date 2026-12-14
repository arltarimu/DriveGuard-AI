package com.lyne.adas.l1.replay

import org.junit.Assert.*
import org.junit.Test

class CurveHistoryTest {
    private fun edge(x: Double) = ReplayCurveReview(left = ReplayCurveBoundary(
        listOf(.65, .75, .85).map { ReplayPoint(x,it) }))

    @Test fun onlySmallCurrentObservationsBlend() {
        val h = CurveHistory()
        h.update(0,edge(.3))
        assertEquals(.3075,h.update(250000,edge(.31)).left!!.top.x,1e-6)
        assertEquals(edge(.38),h.update(500000,edge(.38)))
        assertNull(h.update(750000,ReplayCurveReview()).left)
        assertEquals(edge(.39),h.update(1000000,edge(.39)))
    }

    @Test fun timeGapsAndLimitsReset() {
        val h = CurveHistory()
        h.update(0,edge(.3))
        assertEquals(edge(.31),h.update(500001,edge(.31)))
        assertEquals(edge(.30),h.update(0,edge(.30)))
        assertEquals(edge(.31),h.update(200000,edge(.31),1))
        h.update(400000,ReplayCurveReview(limit=VisibilityLimit.REFLECTION),1)
        assertEquals(edge(.30),h.update(600000,edge(.30),1))
        assertEquals(edge(.31).copy(boosted=true),h.update(800000,edge(.31).copy(boosted=true),1))
    }

    @Test fun steepYellowDoesNotGenerateOppositeEdge() {
        val grid = IntArray(192*108) { if (it/192 < 56) 0xBBBBBB else 0x555555 }
        for (y in 72..98) {
            val center = 74 + 4*(98-y)
            for (x in center-3..center+3) grid[y*192+x] = 0x907B43
        }
        val detected = ReplayCurveEstimator.review(grid,true)
        val lane = requireNotNull(detected.left)
        assertTrue(lane.top.x > .7 && lane.bottom.x < .5)
        assertNull(detected.right)
        assertTrue(ReplayLaneGeometry.from(detected,com.lyne.adas.l1.inference.LaneLines.NONE).band.isEmpty())
    }
}
