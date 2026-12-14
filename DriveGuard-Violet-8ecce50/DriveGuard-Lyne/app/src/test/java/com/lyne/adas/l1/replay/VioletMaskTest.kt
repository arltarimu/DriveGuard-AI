package com.lyne.adas.l1.replay

import org.junit.Test
import org.junit.Assert.*
import java.io.File

class VioletMaskTest {
    @Test fun onlyObservedSpanAndMonotoneGrowth() {
        val edge=listOf(ReplayPoint(.44,.6),ReplayPoint(.4,.7),ReplayPoint(.31,.8),ReplayPoint(.23,.9))
        val lane=ReplayLaneGeometry(left=edge)
        val polygon=lane.violetMasks().single()
        val widths=polygon.take(polygon.size/2).mapIndexed { i,a ->
            val b=polygon[polygon.lastIndex-i]
            assertEquals(a.y,b.y,1e-8)
            assertTrue(a.y in .6.. .9)
            assertTrue(a.x<b.x)
            b.x-a.x
        }
        assertTrue(widths.zipWithNext().all { it.first<it.second })
        assertTrue(lane.copy(limit=VisibilityLimit.DARK).violetMasks().isEmpty())
        assertTrue(lane.copy(left=listOf(edge.first(),edge.last())).violetMasks().isEmpty())
        assertTrue(lane.copy(left=edge.reversed()).violetMasks().isEmpty())
    }

    @Test fun damagedArchiveIsRejected() {
        assertThrows(Exception::class.java) {
            VioletArchive.read(ByteArray(32).inputStream(),ByteArray(0).inputStream()) {}
        }
    }

    @Test fun externalVideoAndMaskAlignment() {
        val dir=System.getenv("DG_VIOLET_TEST")
        org.junit.Assume.assumeNotNull(dir)
        val video=File(dir,"bend.mp4").readBytes()
        val mask=File(dir,"bend.dgv").readBytes()
        fun read()=VioletArchive.read(mask.inputStream(),video.inputStream()) {}
        val archive=read()
        for (i in 0 until 20) {
            val px=requireNotNull(archive.pixels(i*200000L,960,540))
            assertTrue(px.any { it ushr 24 > 0 })
            assertTrue(px.any { it ushr 24 == 0 })
        }
        assertNull(archive.pixels(12000L,960,540))
        assertNull(archive.pixels(0L,540,960))
        video[0]++
        assertThrows(IllegalArgumentException::class.java) { read() }
        video[0]--
        mask[70]++
        assertThrows(IllegalArgumentException::class.java) { read() }
    }
}
