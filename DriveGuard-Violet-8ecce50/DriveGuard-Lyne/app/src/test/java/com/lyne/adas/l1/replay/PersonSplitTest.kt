package com.lyne.adas.l1.replay

import com.lyne.adas.l1.inference.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PersonSplitTest {
    private fun person(l:Float,r:Float) = Detection(ObjectClass.PEDESTRIAN,.8f,BBox(l,.2f,r,.8f))
    private val prior=listOf(person(.3f,.46f),person(.44f,.6f))
    private val parent=listOf(person(.3f,.6f))

    @Test fun failureKeepsPrimaryBoxesAndGapsSkipInference() {
        val fail=PersonSplit.review(960,480,250000,prior,parent) { error("failed") }
        assertSame(parent,fail.hits)
        assertTrue(fail.status.contains("실패"))
        for (elapsed in listOf(0L,350001L)) {
            assertSame(parent,PersonSplit.review(960,480,elapsed,prior,parent) { throw AssertionError() }.hits)
        }
        assertEquals(prior,PersonSplit.review(960,480,250000,prior,parent) { prior }.hits)
        assertSame(parent,PersonSplit.review(960,480,250000,prior,parent) { prior.take(1) }.hits)
    }

    @Test fun rejectInvalidModelBeforeOpeningInterpreter() {
        for (size in listOf(12,4563519,4563520)) {
            assertThrows(IllegalArgumentException::class.java) {
                PersonWeights.read(ByteArray(size).inputStream()) {}
            }
        }
    }

    @Test fun localReplayParity() {
        val path=System.getenv("DG_SPLIT_FIXTURE")
        org.junit.Assume.assumeNotNull(path)
        val model=File(requireNotNull(System.getenv("DG_SPLIT_MODEL")))
        model.inputStream().use { assertEquals(4563519,PersonWeights.read(it) {}.buffer.remaining()) }
        fun decode(s:String)=s.split(';').filter { it.isNotEmpty() }.map {
            val v=it.split(',').map(String::toFloat)
            Detection(ObjectClass.PEDESTRIAN,v[0],BBox(v[1],v[2],v[3],v[4]))
        }
        var priorHits=emptyList<Detection>()
        var calls=0
        var changes=0
        val rows=File(requireNotNull(path)).readLines()
        for ((i,line) in rows.withIndex()) {
            val f=line.split('\t')
            val hits=decode(f[3])
            var crop="-"
            val result=PersonSplit.review(f[0].toInt(),f[1].toInt(),f[2].toLong(),priorHits,hits) {
                crop="${it.x},${it.y},${it.size}"
                calls++
                decode(f[5])
            }
            assertEquals("crop row $i",f[4],crop)
            assertEquals("detections row $i",decode(f[6]),result.hits)
            if (hits!=result.hits) changes++
            priorHits=result.hits
        }
        assertEquals(95,rows.size)
        assertEquals(7,calls)
        assertEquals(3,changes)
    }
}
