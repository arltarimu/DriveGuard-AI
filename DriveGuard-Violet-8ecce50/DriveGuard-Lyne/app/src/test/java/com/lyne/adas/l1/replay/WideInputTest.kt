package com.lyne.adas.l1.replay

import com.lyne.adas.l1.inference.BBox
import org.junit.Assert.*
import org.junit.Test

class WideInputTest {
    @Test fun restoreAndClip() {
        val fit = WideInput.forFrame(1242,376,320)!!
        assertEquals(97,fit.rows)
        assertEquals(111,fit.top)
        assertNull(fit.restore(BBox(.1f,.1f,.2f,.3f)))
        assertNull(fit.restore(BBox(.1f,.7f,.2f,.9f)))
        val clipped = fit.restore(BBox(.1f,.1f,.2f,159.5f/320))!!
        assertEquals(0f,clipped.top,0f)
        assertEquals(.5f,clipped.bottom,1e-5f)
    }

    @Test fun preserveConventionalInputs() {
        assertNull(WideInput.forFrame(1920,1080,320))
        assertNull(WideInput.forFrame(640,480,256))
        assertEquals(78,WideInput.forFrame(1242,376,256)!!.rows)
    }

    @Test fun restoreSeamAndRejectPartialBoxes() {
        val (left,right) = ReplayTile.split(1000)
        assertNull(left.restore(BBox(.5f,.1f,1f,.8f)))
        assertNull(right.restore(BBox(.0f,.1f,.5f,.8f)))
        val a = left.restore(BBox(.75f,.1f,11f/12,.8f))!!
        val b = right.restore(BBox(1f/12,.1f,.25f,.8f))!!
        assertEquals(.45f,a.left,.0001f)
        assertEquals(1f,a.iou(b),.0001f)
        val hit = com.lyne.adas.l1.inference.Detection(com.lyne.adas.l1.inference.ObjectClass.CAR,.8f,a)
        assertEquals(listOf(hit),ReplayTile.merge(listOf(hit.copy(score=.5f,box=b),hit)))
    }

    @Test fun tripleViewRestoresCenterAndRejectsBothSeams() {
        val tiles = ReplayTile.split(1000,3)
        assertEquals(listOf(0,280,560), tiles.map { it.start })
        assertEquals(listOf(440,720,1000), tiles.map { it.end })
        val middle=tiles[1]
        assertNull(middle.restore(BBox(0f,.2f,.6f,.7f)))
        assertNull(middle.restore(BBox(.4f,.2f,1f,.7f)))
        assertEquals(.5f,middle.restore(BBox(.2f,.2f,.8f,.7f))!!.cx,.0001f)
        assertTrue(runCatching { ReplayTile.split(640,4) }.isFailure)
    }
}
