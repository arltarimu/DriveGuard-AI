package com.lyne.adas.l1.camera

import com.lyne.adas.l1.inference.*
import org.junit.Assert.*
import org.junit.Test

class LiveObservationStreamTest {
    private val stream = LiveObservationStream()
    private val car = listOf(Detection(ObjectClass.CAR,.9f,BBox(.3f,.4f,.6f,.7f)))
    private fun read(t: Long, epoch: Int = 0, delay: Long = 10, valid: Boolean = true) =
        stream.accept(epoch,t*250000000L,70000000000L,70000000000L+delay,if(valid) car else null)

    @Test fun duplicateDoesNotCountAndSessionChangeClears() {
        assertFalse(read(1).single().confirmed)
        assertTrue(read(1).isEmpty())
        assertFalse(read(2).single().confirmed)
        assertTrue(read(3).single().confirmed)
        assertFalse(read(4,1).single().confirmed)
    }

    @Test fun invalidAndStaleFramesInvalidateHistory() {
        read(1); read(2)
        assertTrue(read(3,delay=450000001).isEmpty())
        assertEquals(1,read(4).single().trail.size)
        assertTrue(read(5,valid=false).isEmpty())
        assertEquals(1,read(6).single().trail.size)
        assertEquals(1,read(2).single().trail.size)
        assertTrue(read(0).isEmpty())
    }
}
