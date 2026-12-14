package com.lyne.adas.l1.replay

import com.lyne.adas.l1.inference.LaneLines
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayCurveEstimatorTest {
    private val width = ReplayCurveEstimator.WIDTH
    private val height = ReplayCurveEstimator.HEIGHT

    @Test fun followsPaintedCurvesAndFillsOnlyTheirSharedExtent() {
        val result = ReplayCurveEstimator.review(road(includeRight = true))
        assertNotNull(result.left)
        assertNotNull(result.right)
        val left = requireNotNull(result.left)
        val right = requireNotNull(result.right)
        val mid = (left.top.y + left.bottom.y) / 2
        val chordDeviation = abs(left.xAt(mid) - (left.top.x + left.bottom.x) / 2)
        val expectedX = expectedLeft(mid * (height - 1)) / (width - 1)
        assertTrue("midpoint differs from the painted curve: ${left.points}", abs(left.xAt(mid) - expectedX) < 0.02)
        assertTrue("the fitted boundary is nearly straight: ${left.points}", chordDeviation > 0.008)
        val geometry = ReplayLaneGeometry.from(result, LaneLines.NONE)
        assertTrue(geometry.band.isNotEmpty())
        for (point in geometry.laneFollowingPath()) {
            assertEquals((left.xAt(point.y) + right.xAt(point.y))/2, point.x, 1e-6)
        }
        assertEquals(maxOf(left.top.y, right.top.y), geometry.band.minOf { it.y }, 1e-6)
        assertEquals(minOf(left.bottom.y, right.bottom.y), geometry.band.maxOf { it.y }, 1e-6)
    }

    @Test fun singleVisibleLineDoesNotFillAnUnobservedBoundary() {
        val result = ReplayCurveEstimator.review(road(includeRight = false))
        assertNotNull(result.left)
        assertNull(result.right)
        assertTrue(ReplayLaneGeometry.from(result, LaneLines.NONE).band.isEmpty())
    }

    @Test fun recoversNeutralPaintFromLocalContrastOnDarkerAsphalt() {
        val darker = road(includeRight = true, rightPaint = 0x777777)
        assertNull(ReplayCurveEstimator.review(darker).right)
        val result = ReplayCurveEstimator.review(darker, useLowContrast = true)
        val right = requireNotNull(result.right)
        val y = 88.0
        assertEquals(expectedRight(y) / (width - 1), right.xAt(y / (height - 1)), 0.02)
        assertTrue(ReplayLaneGeometry.from(result, LaneLines.NONE).band.isNotEmpty())
    }

    @Test fun oneSidedShadowEdgeDoesNotSupplyARightLane() {
        val result = ReplayCurveEstimator.review(road(includeRight = false, shadowEdge = true), useLowContrast = true)
        assertNotNull(result.left)
        assertNull(result.right)
    }

    @Test fun flatDarkFrameSuppressesAStraightLineFallback() {
        val result = ReplayCurveEstimator.review(IntArray(width * height) { 0x222222 })
        val earlier = LaneLines(floatArrayOf(0.7f, 0.9f), floatArrayOf(0.3f, 0.2f),
            floatArrayOf(0.7f, 0.8f), 0.8f, 0.8f, 0.8f, 0f, -1.7f, 1.7f, 3.4f, 0f)
        val geometry = ReplayLaneGeometry.from(result, earlier)
        assertTrue(geometry.visibilityLimited)
        assertFalse(geometry.left.isNotEmpty() || geometry.right.isNotEmpty() || geometry.band.isNotEmpty())
    }

    @Test fun detectsDimYellowOnlyWithTwoSidedContrast() {
        val image = road(includeRight = true)
        for (i in image.indices) if (image[i] == 0xDEC82D) image[i] = 0x807639
        assertNull(ReplayCurveEstimator.review(image).left)
        val review = ReplayCurveEstimator.review(image, useLowContrast = true)
        assertNotNull(review.right)
        val y = 86.0
        assertEquals(expectedLeft(y)/(width-1), requireNotNull(review.left).xAt(y/(height-1)), .025)
        for (i in image.indices) {
            val row = i / width
            if (row >= 61 && i % width < expectedLeft(row.toDouble())+3) image[i] = 0x807639
        }
        assertNull(ReplayCurveEstimator.review(image, useLowContrast = true).left)
    }

    @Test fun broadReflectionsSuppressGeometryButLocalGlareAndTunnelEdgesDoNot() {
        fun sample(columns: Int, singleEdge: Boolean = false): ReplayCurveReview {
            val rgb = road(includeRight = true)
            for (y in 64..98) for (x in 0 until columns) {
                val level = when {
                    y <= 70 -> 145
                    singleEdge || y <= 78 -> 95
                    y <= 85 -> 170
                    else -> 125
                }
                rgb[y*width+x] = level * 0x010101
            }
            return ReplayCurveEstimator.review(rgb, useLowContrast = true)
        }
        val suppressed = sample(width)
        assertEquals(VisibilityLimit.REFLECTION, suppressed.limit)
        assertTrue(suppressed.visibilityLimited)
        assertNull(suppressed.left)
        assertNull(suppressed.right)
        assertFalse(sample(width/3).visibilityLimited)
        assertFalse(sample(width, singleEdge = true).visibilityLimited)
        assertFalse(ReplayCurveEstimator.review(road(true), useLowContrast = true).visibilityLimited)
    }

    @Test fun exposureAndContrastReasonsSurviveLaneFallback() {
        for ((pixel, reason) in listOf(0x101010 to VisibilityLimit.DARK,
                0xFFFFFF to VisibilityLimit.BRIGHT, 0x888888 to VisibilityLimit.FLAT)) {
            val result = ReplayCurveEstimator.review(IntArray(width*height) { pixel }, true)
            assertEquals(reason, ReplayLaneGeometry.from(result, LaneLines.NONE).limit)
        }
    }

    @Test fun rightBoundaryCanTurnBackAcrossTheImage() {
        val rgb = road(includeRight = false)
        for (y in 61..98) {
            val t = (98-y)/37.0
            val x = (166 - 61*t + 58*t*t).toInt()
            for (j in x-1..x+1) rgb[y*width+j] = 0xE3E3E3
        }
        val right = requireNotNull(ReplayCurveEstimator.review(rgb, true).right)
        val middle = right.xAt(79.0/(height-1))
        assertTrue(right.top.y < 66.0/(height-1))
        assertTrue(right.top.x > middle + .04)
        assertTrue(right.bottom.x > middle + .04)
    }

    @Test fun dimPairMayShowOnlyObservedEdgesWithoutPathOrObjects() {
        val rgb = road(true)
        for (i in rgb.indices) rgb[i] = when (rgb[i]) {
            0xDEC82D -> 0x706417
            0xE3E3E3 -> 0x727272
            0xA7BACD -> 0x30373F
            else -> 0x181818
        }
        val result = ReplayCurveEstimator.review(rgb, true)
        assertTrue(result.boosted)
        val lane = ReplayLaneGeometry.from(result, LaneLines.NONE)
        assertTrue(lane.objectsUnavailable)
        assertTrue(lane.left.isNotEmpty() && lane.right.isNotEmpty())
        assertTrue(lane.band.isEmpty() && lane.laneFollowingPath().isEmpty())
    }

    @Test fun rejectsPeripheralStripeEndingAboveNearRoad() {
        val rgb = road(false)
        for (y in 62..82) for (x in 177..180) rgb[y*width+x] = 0xF1F1F1
        val result = ReplayCurveEstimator.review(rgb,true)
        assertNotNull(result.left)
        assertNull(result.right)
    }

    @Test fun strongCoolTintRequiresOppositeMarkAndTwoSidedContrast() {
        val image = road(true, rightPaint = 0x8496AE)
        val pair = ReplayCurveEstimator.review(image, true)
        assertNotNull(pair.left)
        val edge = requireNotNull(pair.right)
        assertEquals(expectedRight(88.0)/(width-1), edge.xAt(88.0/(height-1)), .02)
        val isolated = image.map { if (it == 0xDEC82D) 0x585858 else it }.toIntArray()
        assertNull(ReplayCurveEstimator.review(isolated, true).right)
        val step = image.clone()
        for (y in 61..98) for (x in expectedRight(y.toDouble()).toInt() until width) {
            step[y*width+x] = 0x8496AE
        }
        assertNull(ReplayCurveEstimator.review(step, true).right)
    }

    @Test fun farCurveRequiresRepeatedRidgesAndStopsAtBlankRoad() {
        fun top(rows: IntRange, shadow: Boolean = false): Int {
            val image = road(includeRight = true)
            for (y in 61..73) {
                val center = expectedLeft(y.toDouble()).toInt()
                for (x in 0..center + 4) {
                    image[y*width+x] = if (y in rows && (x == center || shadow && x < center))
                        0x808080 else 0x585858
                }
            }
            val edge = requireNotNull(ReplayCurveEstimator.review(image, true).left)
            return Math.round(edge.top.y * (height - 1)).toInt()
        }
        assertEquals(74, top(IntRange.EMPTY))
        assertEquals(74, top(72..73))
        assertEquals(74, top(65..73, shadow = true))
        // A conservative stop one row short is acceptable. Never cross the blank edge.
        assertTrue(top(65..73) in 65..66)
    }

    private fun expectedLeft(y: Double): Double {
        val t = (98 - y) / 37.0
        return 39 + 75 * t - 24 * t * t
    }

    private fun expectedRight(y: Double): Double {
        val t = (98 - y) / 37.0
        return 167 - 37 * t - 24 * t * t
    }

    private fun road(
        includeRight: Boolean,
        rightPaint: Int = 0xE3E3E3,
        shadowEdge: Boolean = false,
    ): IntArray = IntArray(width * height) { index ->
        val y = index / width
        val x = index % width
        val left = expectedLeft(y.toDouble())
        val right = expectedRight(y.toDouble())
        when {
            y < 57 -> 0xA7BACD
            y !in 61..98 -> 0x585858
            abs(x - left) < 2 -> 0xDEC82D
            includeRight && abs(x - right) < 2 -> rightPaint
            shadowEdge && x > right -> 0x7A7A7A
            else -> 0x585858
        }
    }
}
