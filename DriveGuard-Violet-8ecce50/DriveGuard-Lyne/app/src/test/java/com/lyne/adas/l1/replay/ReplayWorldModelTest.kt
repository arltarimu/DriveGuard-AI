package com.lyne.adas.l1.replay

import com.lyne.adas.l1.inference.BBox
import com.lyne.adas.l1.inference.Detection
import com.lyne.adas.l1.inference.ObjectClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayWorldModelTest {
    @Test fun onlyDistinctObservationsConfirmAnIdAndExtendItsTrail() {
        val world = ReplayWorldModel()
        val first = world.update(0, listOf(car(0.31f))).single()
        val sameFrame = world.update(0, listOf(car(0.34f))).single()
        assertEquals(first, sameFrame)
        assertFalse(first.confirmed)
        world.update(250_000, listOf(car(0.33f)))
        val third = world.update(500_000, listOf(car(0.35f, score = 0.30f))).single()
        assertEquals(first.id, third.id)
        assertTrue(third.confirmed)
        assertEquals(3, third.trail.size)
        assertEquals(1, first.trail.size)
    }

    @Test fun missingFrameHidesItsBoxAndBreaksTheTrail() {
        val world = ReplayWorldModel()
        val first = world.update(0, listOf(car(0.31f))).single()
        world.update(250_000, listOf(car(0.33f)))
        world.update(500_000, listOf(car(0.35f)))
        assertTrue(world.update(750_000, emptyList()).isEmpty())
        val returned = world.update(1_000_000, listOf(car(0.37f))).single()
        assertEquals(first.id, returned.id)
        assertTrue(returned.confirmed)
        assertEquals(1, returned.trail.size)
    }

    @Test fun jumpsAndReverseSeekStartNewTrackHistory() {
        val world = ReplayWorldModel()
        val first = world.update(100_000, listOf(car(0.31f))).single()
        val afterGap = world.update(900_000, listOf(car(0.31f))).single()
        val afterRewind = world.update(0, listOf(car(0.31f))).single()
        assertNotEquals(first.id, afterGap.id)
        assertNotEquals(afterGap.id, afterRewind.id)
        assertEquals(1, afterGap.trail.size)
        assertEquals(1, afterRewind.trail.size)
        assertFalse(afterRewind.confirmed)
    }

    @Test fun weakObservationsDoNotCreateNewTracks() {
        assertTrue(ReplayWorldModel().update(0, listOf(car(0.31f, score = 0.30f))).isEmpty())
    }

    @Test fun invalidationDropsPreviousFrameEvenAtSameTimestamp() {
        val world = ReplayWorldModel()
        for (i in 1..3) world.update(i*250000L, listOf(car(.4f)))
        world.invalidate()
        val next = world.update(750000L, listOf(car(.45f))).single()
        assertFalse(next.confirmed)
        assertEquals(1, next.trail.size)
        assertEquals(.45f, next.box.cx, .001f)
    }

    private fun car(x: Float, score: Float = 0.8f) =
        Detection(ObjectClass.CAR, score, BBox(x - 0.07f, 0.35f, x + 0.07f, 0.54f))
    @Test fun approachingCarAndLateralMotion() {
        val observations = (0..4).map {
            val x = .4f+.01f*it
            val r = .5f/(10-it)
            Sample(250000L*it, BBox(x-r,.3f,x+r,.6f))
        }
        val m = estimate(observations)!!
        assertEquals(.46,m.future!!.x,.001)
        assertEquals(6.0,m.inverseWidth!!,.001)
        assertTrue(m.approach == null) // rate above 65% per second
        val slower = observations.map { it.copy(us = it.us * 2) }
        assertEquals(2.0,estimate(slower)!!.approach!!,.001)
        assertTrue(estimate(observations.take(3)) == null)
        assertTrue(estimate(observations + Sample(1250000,BBox(0f,.3f,.2f,.6f)))!!.inverseWidth == null)
    }

    @Test fun slowMotionMustExceedTwoReferencePixelsInHalfASecond() {
        fun prediction(step: Float) = estimate((0..4).map {
            val x = .4f + step*it
            Sample(250000L*it, BBox(x-.07f,.3f,x+.07f,.6f))
        })!!.future
        assertTrue(prediction(0f) == null)
        assertTrue(prediction(.001f) == null)
        assertEquals(.418,prediction(.003f)!!.x,.0001)
        assertEquals(.382,prediction(-.003f)!!.x,.0001)
    }

    @Test fun mergedWalkersDiscardHistoryButSingleWalkerKeepsIt() {
        fun person(l: Float, r: Float) =
            Detection(ObjectClass.PEDESTRIAN,.95f,BBox(l,.25f,r,.75f))
        for (pair in listOf(false,true)) {
            val world = ReplayWorldModel()
            val first = person(.4f,.46f)
            val boxes = if (pair) listOf(first,person(.47f,.53f)) else listOf(first)
            repeat(4) { world.update(it*200000L,boxes) }
            val original = world.update(600000L,boxes).map { it.id }
            val merged = world.update(800000L,listOf(person(.4f,.53f))).single()
            assertEquals(!pair,merged.confirmed)
            assertEquals(!pair,merged.id in original)
            if (pair) {
                val combined = listOf(person(.4f,.53f))
                assertFalse(world.update(1000000L,combined).single().confirmed)
                val stable = world.update(1200000L,combined).single()
                assertTrue(stable.confirmed)
                assertEquals(merged.id,stable.id)
            }
            assertEquals(if (pair) 1 else 5,merged.samples.size)
            if (pair) assertEquals(null,merged.motion)
        }
    }

    @Test fun ordinaryPedestrianGapDoesNotImplyMergedIdentity() {
        val world = ReplayWorldModel()
        val person = listOf(Detection(ObjectClass.PEDESTRIAN,.95f,BBox(.4f,.25f,.46f,.75f)))
        val first = world.update(0,person).single()
        world.update(200000,person)
        world.update(400000,person)
        world.update(600000,emptyList())
        val returned = world.update(800000,person).single()
        assertEquals(first.id,returned.id)
        assertTrue(returned.confirmed)
        assertEquals(1,returned.samples.size)
    }
}
