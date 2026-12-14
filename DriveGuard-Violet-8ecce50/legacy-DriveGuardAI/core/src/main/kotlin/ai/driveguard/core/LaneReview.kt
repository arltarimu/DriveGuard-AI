package ai.driveguard.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class LaneStatus {
    BOUNDARIES_OBSERVED, INSUFFICIENT_EVIDENCE, INCONSISTENT_GEOMETRY, VISIBILITY_LIMITED,
    THERMAL_LIMITED, STALE_FRAME,
}
enum class MarkingColor { WHITE, YELLOW }

data class LanePoint(val x: Double, val y: Double)

data class LaneBoundary(val top: LanePoint, val bottom: LanePoint, val color: MarkingColor, val supportRows: Int,
                        val points: List<LanePoint> = listOf(top, bottom)) {
    fun xAt(y: Double): Double {
        if (y <= top.y) return top.x
        if (y >= bottom.y) return bottom.x
        val index = points.indexOfFirst { it.y >= y }
        val start = points[index - 1]
        val end = points[index]
        return start.x + (end.x - start.x) * (y - start.y) / (end.y - start.y)
    }
}

data class LaneReview(val status: LaneStatus, val left: LaneBoundary? = null, val right: LaneBoundary? = null)

/** Camera-space marking review. Coordinates stay aligned with the full source image. */
object LaneEstimator {
    const val WIDTH = 192
    const val HEIGHT = 108
    private const val FIRST_ROW = 61
    private const val LAST_ROW = 98
    private val slips = intArrayOf(0, -8, 8, -16, 16, -24, 24, -32, 32)
    private val slopes = intArrayOf(2, 6, 10, 14, 18, 22, 26, 30, 34)
    private data class Shape(val offsets: IntArray, val bend: Int)
    private val shapes = slips.flatMap { bend -> slopes.map { slope ->
        Shape(IntArray(LAST_ROW - FIRST_ROW + 1) { row ->
            val distance = LAST_ROW - FIRST_ROW - row
            (slope * distance + 8) / 16 + (bend * distance * distance) / ((LAST_ROW - FIRST_ROW) * (LAST_ROW - FIRST_ROW))
        }, bend)
    } }
    private data class Mark(val x: Int, val y: Int, val color: MarkingColor)
    private data class Fit(val shape: Int, val base: Int, val score: Int)
    private val comparisonRows = intArrayOf(0, (LAST_ROW - FIRST_ROW) / 2, LAST_ROW - FIRST_ROW)

    fun review(rgb: IntArray): LaneReview {
        require(rgb.size == WIDTH * HEIGHT)
        val luma = IntArray(rgb.size)
        var sum = 0L
        var square = 0L
        for (i in rgb.indices) {
            val pixel = rgb[i]
            val value = ((pixel shr 16 and 255) * 77 + (pixel shr 8 and 255) * 150 + (pixel and 255) * 29) / 256
            luma[i] = value
            sum += value
            square += value * value
        }
        val mean = sum.toDouble() / rgb.size
        val deviation = sqrt((square.toDouble() / rgb.size - mean * mean).coerceAtLeast(0.0))
        if (classifyVisibility(mean, deviation) != Visibility.NORMAL) return LaneReview(LaneStatus.VISIBILITY_LIMITED)

        val marks = markingPoints(rgb, luma)
        val left = fit(marks, right = false)
        val right = fit(marks, right = true)
        if (left.isEmpty() || right.isEmpty()) {
            return LaneReview(LaneStatus.INSUFFICIENT_EVIDENCE, left.firstOrNull(), right.firstOrNull())
        }
        for (rank in 0..left.lastIndex + right.lastIndex) {
            for (i in left.indices) {
                val j = rank - i
                if (j in right.indices && compatible(left[i], right[j])) {
                    return LaneReview(LaneStatus.BOUNDARIES_OBSERVED, left[i], right[j])
                }
            }
        }
        return LaneReview(LaneStatus.INCONSISTENT_GEOMETRY)
    }

    private fun compatible(left: LaneBoundary, right: LaneBoundary): Boolean {
        val top = max(left.top.y, right.top.y)
        val bottom = min(left.bottom.y, right.bottom.y)
        val narrow = right.xAt(top) - left.xAt(top)
        val wide = right.xAt(bottom) - left.xAt(bottom)
        val invalidInterior = (1..5).any { step ->
            val y = top + (bottom - top) * step / 6
            right.xAt(y) - left.xAt(y) !in 0.055..0.82
        }
        return bottom - top >= 0.085 && narrow >= 0.068 && wide <= 0.82 && wide - narrow >= 0.025 && !invalidInterior
    }

    private fun color(pixel: Int): MarkingColor? {
        val red = pixel shr 16 and 255
        val green = pixel shr 8 and 255
        val blue = pixel and 255
        if (red >= 143 && green >= 113 && red + 9 >= green && green - blue >= 38) return MarkingColor.YELLOW
        val minimum = minOf(red, green, blue)
        if (minimum >= 151 && maxOf(red, green, blue) - minimum <= 42) return MarkingColor.WHITE
        return null
    }

    private fun markingPoints(rgb: IntArray, luma: IntArray): List<Mark> = buildList {
        for (y in FIRST_ROW..LAST_ROW) {
            val rowOffset = y * WIDTH
            var start = 0
            var previous = color(rgb[rowOffset])
            for (end in 1..WIDTH) {
                val current = if (end == WIDTH) null else color(rgb[rowOffset + end])
                if (current == previous) continue
                if (previous != null && end - start in 1..12 && start >= 4 && end + 3 < WIDTH) {
                    val x = (start + end - 1) / 2
                    val neighbors = max(luma[rowOffset + start - 4], luma[rowOffset + end + 3])
                    if (luma[rowOffset + x] - neighbors >= 21) add(Mark(x, y, previous))
                }
                start = end
                previous = current
            }
        }
    }

    private fun fit(marks: List<Mark>, right: Boolean): List<LaneBoundary> {
        if (marks.size < 7) return emptyList()
        val center = WIDTH / 2
        val possible = if (right) center + 13..WIDTH - 7 else 7..center - 13
        val direction = if (right) 1 else -1
        val votes = Array(shapes.size) { LongArray(WIDTH) }
        for (mark in marks) {
            val row = 1L shl (mark.y - FIRST_ROW)
            for (i in shapes.indices) {
                val base = mark.x + direction * shapes[i].offsets[mark.y - FIRST_ROW]
                for (candidate in base - 1..base + 1) {
                    if (candidate in possible) votes[i][candidate] = votes[i][candidate] or row
                }
            }
        }

        val fits = mutableListOf<Fit>()
        for (i in shapes.indices) {
            for (base in possible) {
                val rows = votes[i][base]
                val count = java.lang.Long.bitCount(rows)
                if (count < 8) continue
                val span = 63 - java.lang.Long.numberOfLeadingZeros(rows) - java.lang.Long.numberOfTrailingZeros(rows)
                if (span < 12) continue
                // Prefer broad, repeated support before tie-breaking toward the adjacent marking.
                val score = count * 3 + min(span, 25) - abs(shapes[i].bend) / 6
                fits.add(Fit(i, base, score))
            }
        }
        fits.sortWith(compareByDescending<Fit> { it.score }.thenBy { abs(it.base - center) })
        val selected = mutableListOf<Fit>()
        for (candidate in fits) {
            if (candidate.score < fits.first().score * 0.68) break
            val offsets = shapes[candidate.shape].offsets
            val repeated = selected.any { previous ->
                val oldOffsets = shapes[previous.shape].offsets
                comparisonRows.all { row ->
                    abs(candidate.base - previous.base - direction * (offsets[row] - oldOffsets[row])) <= 3
                }
            }
            if (!repeated) selected.add(candidate)
            if (selected.size == 7) break
        }
        return selected.map { boundary(marks, it, direction) }
    }

    private fun boundary(marks: List<Mark>, fit: Fit, direction: Int): LaneBoundary {
        val offsets = shapes[fit.shape].offsets
        val matched = arrayOfNulls<Mark>(LAST_ROW - FIRST_ROW + 1)
        fun distance(mark: Mark) = abs(mark.x + direction * offsets[mark.y - FIRST_ROW] - fit.base)
        for (mark in marks) {
            val index = mark.y - FIRST_ROW
            val old = matched[index]
            val d = distance(mark)
            if (d <= 1 && (old == null || d < distance(old))) matched[index] = mark
        }
        val support = matched.filterNotNull()
        fun point(y: Int) = LanePoint(
            (fit.base - direction * offsets[y - FIRST_ROW]).toDouble() / (WIDTH - 1),
            y.toDouble() / (HEIGHT - 1)
        )
        val color = if (support.count { it.color == MarkingColor.YELLOW } * 2 > support.size) {
            MarkingColor.YELLOW
        } else MarkingColor.WHITE
        val top = support.first().y
        val bottom = support.last().y
        val points = ((top until bottom step 4).map(::point) + point(bottom))
        return LaneBoundary(points.first(), points.last(), color, support.size, points)
    }
}
