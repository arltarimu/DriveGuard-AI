package com.lyne.adas.l1.replay

import org.junit.Assert.*
import org.junit.Test

class ClosingRateTest {
    private val points = (0..3).map { Observation(it*200000L,GroundPoint(.0,15.0-it)) }
    private val sizes = points.map { 1.0/it.point.forward }

    @Test fun signedAndStationary() {
        assertEquals(5.0,ClosingRate.estimate(points,sizes)!!,1e-8)
        assertEquals(-5.0,ClosingRate.estimate(points.mapIndexed { i,p ->
            p.copy(point=points[3-i].point)
        }, sizes.reversed())!!,1e-8)
        assertEquals(0.0,ClosingRate.estimate(points,List(4){.08})!!,1e-8)
    }

    @Test fun oneGroundErrorAndInvalidData() {
        val noisy = points.toMutableList()
        noisy[0] = noisy[0].copy(point=GroundPoint(.0,16.5))
        assertEquals(5.0,ClosingRate.estimate(noisy,sizes)!!,1e-8)
        assertNull(ClosingRate.estimate(points,sizes.drop(1)))
        assertNull(ClosingRate.estimate(points,List(4){Double.NaN}))
        assertNull(ClosingRate.estimate(points,sizes.take(3)+.2))
        assertNull(ClosingRate.estimate(points.reversed(),sizes))
    }
}
