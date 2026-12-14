package com.lyne.adas.l1.replay

import org.junit.Assert.*
import org.junit.Test

class CenterStripeTest {
    private val band=listOf(ReplayPoint(.45,.6),ReplayPoint(.25,.75),ReplayPoint(.1,.9),
        ReplayPoint(.7,.9),ReplayPoint(.6,.75),ReplayPoint(.55,.6))

    @Test fun followObservedCurveWithoutExtrapolation() {
        val g=ReplayLaneGeometry(band=band)
        val stripe=g.centerStripe()
        assertEquals(band.size,stripe.size)
        for (i in 0..2) {
            val a=stripe[i]
            val b=stripe[stripe.lastIndex-i]
            assertEquals(band[i].y,a.y,0.0)
            assertEquals(g.laneFollowingPath()[i].x,(a.x+b.x)/2,1e-10)
            assertEquals(.12*(band[5-i].x-band[i].x),b.x-a.x,1e-10)
        }
    }

    @Test fun rejectIncompleteOrUnsafeGeometry() {
        assertTrue(ReplayLaneGeometry(left=band.take(3)).centerStripe().isEmpty())
        assertTrue(ReplayLaneGeometry(band=band,boosted=true).centerStripe().isEmpty())
        assertTrue(ReplayLaneGeometry(band=band,limit=VisibilityLimit.DARK).centerStripe().isEmpty())
        for (bad in listOf(band.drop(1),band.reversed(),band.drop(1)+band.first(),
                listOf(ReplayPoint(Double.NaN,.6))+band.drop(1))) {
            assertTrue(ReplayLaneGeometry(band=bad).centerStripe().isEmpty())
        }
    }
}
