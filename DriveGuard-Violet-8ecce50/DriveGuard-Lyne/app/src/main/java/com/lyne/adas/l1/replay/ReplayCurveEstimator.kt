package com.lyne.adas.l1.replay

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

internal data class ReplayPoint(val x: Double, val y: Double)

internal data class ReplayCurveBoundary(val points: List<ReplayPoint>) {
    val top get() = points.first()
    val bottom get() = points.last()

    fun xAt(y: Double): Double {
        if (y <= top.y) return top.x
        if (y >= bottom.y) return bottom.x
        val index = points.indexOfFirst { it.y >= y }
        val start = points[index - 1]
        val end = points[index]
        return start.x + (end.x - start.x) * (y - start.y) / (end.y - start.y)
    }
}

internal enum class VisibilityLimit(val label: String) {
    DARK("저조도"), BRIGHT("과다 노출"), FLAT("대비 부족"), REFLECTION("반사 의심")
}

internal data class ReplayCurveReview(
    val left: ReplayCurveBoundary? = null,
    val right: ReplayCurveBoundary? = null,
    val limit: VisibilityLimit? = null,
    val boosted: Boolean = false,
) {
    val visibilityLimited get() = limit != null
}

// Adapted from DriveGuardAI's LaneEstimator (df38cbc) for offline review.
/** Camera-space marking review. Coordinates stay aligned with the full source image. */
internal object ReplayCurveEstimator {
    const val WIDTH = 192
    const val HEIGHT = 108
    private const val FIRST_ROW = 61
    private const val LAST_ROW = 98
    private val slips = intArrayOf(0, -8, 8, -16, 16, -24, 24, -32, 32, -40, -48, -56, -64)
    private val slopes = intArrayOf(2, 6, 10, 14, 18, 22, 26, 30, 34)
    private data class Shape(val offsets: IntArray, val bend: Int)
    private val shapes = slips.flatMap { bend -> slopes.map { slope ->
        Shape(IntArray(LAST_ROW - FIRST_ROW + 1) { row ->
            val distance = LAST_ROW - FIRST_ROW - row
            (slope * distance + 8) / 16 + (bend * distance * distance) / ((LAST_ROW - FIRST_ROW) * (LAST_ROW - FIRST_ROW))
        }, bend)
    } }
    private enum class MarkingColor { WHITE, YELLOW }
    private data class Mark(val x: Int, val y: Int, val color: MarkingColor = MarkingColor.WHITE)
    private data class Fit(val shape: Int, val base: Int, val score: Int)
    private val comparisonRows = intArrayOf(0, (LAST_ROW - FIRST_ROW) / 2, LAST_ROW - FIRST_ROW)

    fun review(rgb: IntArray, useLowContrast: Boolean = false): ReplayCurveReview {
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
        val limit = when {
            mean < 52.0 -> VisibilityLimit.DARK
            mean > 245.0 -> VisibilityLimit.BRIGHT
            deviation < 8.0 -> VisibilityLimit.FLAT
            useLowContrast && broadReflection(luma) -> VisibilityLimit.REFLECTION
            else -> null
        }
        if (limit == VisibilityLimit.DARK && useLowContrast && mean >= 26 && deviation >= 14) {
            // Bounded linear gain on existing pixels, without lifting the black level.
            val boosted = IntArray(rgb.size) { i ->
                val pixel = rgb[i]
                (min(255, (pixel shr 16 and 255) * 2) shl 16) or
                    (min(255, (pixel shr 8 and 255) * 2) shl 8) or min(255, (pixel and 255) * 2)
            }
            val review = review(boosted, false)
            if (review.left != null && review.right != null &&
                review.left.bottom.y > 0.85 && review.right.bottom.y > 0.85 && !broadReflection(luma)) return review.copy(boosted = true)
        }
        if (limit != null) return ReplayCurveReview(limit = limit)

        val base = markingPoints(rgb, luma)
        val marks = if (useLowContrast) base + shadedYellow(rgb, luma) else base
        val left = fit(marks, right = false, separate = useLowContrast)
        val secondary = mutableListOf<Mark>()
        val extra = if (useLowContrast && left.isNotEmpty()) contrastRidges(rgb, luma, secondary) else emptyList()
        val right = fit(if (extra.isEmpty()) marks else marks + extra, right = true, separate = useLowContrast)
        // A short stripe confined to the image edge can be a guardrail. Keep the
        // observed opposite marking, but never form a corridor with this stripe.
        fun peripheral(edge: ReplayCurveBoundary) = useLowContrast &&
            edge.bottom.y < .82 && edge.points.all { it.x > .90 }
        if (left.isEmpty() && right.isEmpty() && useLowContrast) {
            return ReplayCurveReview(left = crossingYellow(rgb))
        }
        if (left.isEmpty()) return ReplayCurveReview(right = right.firstOrNull()?.takeUnless(::peripheral))
        val pair = compatiblePair(left, right)
        if (pair?.right != null && !peripheral(pair.right)) {
            if (!useLowContrast || pair.left == null) return pair
            val far = traceFar(pair.left, rgb, luma)
            return if (far !== pair.left && compatible(far, pair.right)) pair.copy(left = far) else pair
        }
        val observedLeft = pair?.left ?: left.first().takeIf { right.isEmpty() }
        // A blue cast or bright asphalt may hide white paint. Never replace a valid pair.
        if (observedLeft != null && secondary.size >= 3) {
            val alternatives = fit(marks + extra + secondary, right = true, separate = true)
            val recovered = alternatives.firstOrNull {
                !peripheral(it) && it.bottom.y >= .85 && compatible(observedLeft,it)
            }
            if (recovered != null) {
                // Do not extend a recovered pair toward the horizon on one-sided evidence.
                val first = max(observedLeft.top.y, recovered.top.y)
                fun trim(edge: ReplayCurveBoundary) = ReplayCurveBoundary(
                    listOf(ReplayPoint(edge.xAt(first), first)) + edge.points.filter { it.y > first }
                )
                return ReplayCurveReview(trim(observedLeft), trim(recovered))
            }
        }
        return if (observedLeft != null) ReplayCurveReview(left = observedLeft)
        else ReplayCurveReview(left = if (useLowContrast) crossingYellow(rgb) else null)
    }

    // Follow a continuous paint ridge beyond the global template's last vote.
    // The tangent restricts search only. Every appended vertex is a measured peak.
    private fun traceFar(edge: ReplayCurveBoundary, rgb: IntArray, luma: IntArray): ReplayCurveBoundary {
        val start = Math.round(edge.top.y * (HEIGHT - 1)).toInt()
        if (start < FIRST_ROW + 3) return edge
        val origin = edge.top.x * (WIDTH - 1)
        val slope = (origin - edge.xAt((start + 8.0)/(HEIGHT - 1)) * (WIDTH - 1)) / 8
        var x = origin
        var skipped = false
        val observed = mutableListOf<ReplayPoint>()
        for (y in start - 1 downTo max(FIRST_ROW, start - 12)) {
            val expected = x + slope
            val center = Math.round(expected).toInt()
            var best = -1
            var score = 0.0
            for (p in center - 2..center + 2) {
                if (p !in 4 until WIDTH - 4 || abs(p - expected) > 1.6 ||
                    abs(p - origin - slope * (start - y)) > 4) continue
                val i = y * WIDTH + p
                val v = luma[i]
                if (v < 70 || v < luma[i-1] || v < luma[i+1]) continue
                val contrast = v - max(luma[i-4], luma[i+4])
                if (contrast < 13) continue
                val pixel = rgb[i]
                val r = pixel shr 16 and 255
                val g = pixel shr 8 and 255
                val b = pixel and 255
                if (min(r,g) - b < 12 && maxOf(r,g,b) - minOf(r,g,b) > 35) continue
                val strength = contrast - 6 * abs(p - expected)
                if (strength > score) {
                    best = p
                    score = strength
                }
            }
            if (best < 0) {
                if (skipped) break
                skipped = true
                x = expected
                continue
            }
            x = best.toDouble()
            observed.add(ReplayPoint(x/(WIDTH - 1), y.toDouble()/(HEIGHT - 1)))
        }
        if (observed.size < 3) return edge
        return ReplayCurveBoundary(observed.asReversed() + edge.points)
    }

    // Trace a steep left stripe across the optical center from near to far.
    // Never mirror a single observed boundary into a lane corridor.
    private fun crossingYellow(rgb: IntArray): ReplayCurveBoundary? {
        val chain = ArrayList<Mark>()
        var slope = 3.0
        for (y in LAST_ROW downTo FIRST_ROW) {
            val last = chain.lastOrNull()
            val gap = if (last == null) 0 else last.y - y
            if (gap > 5 || (last == null && y < 94)) break
            val expected = if (last == null) 78.0 else last.x + slope * gap
            var best = if (last == null) 19.0 else 4.0 + gap
            var match: Mark? = null
            var first = -1
            for (x in 45..WIDTH-2) {
                val p = rgb[y*WIDTH+x]
                val r = p shr 16 and 255
                val g = p shr 8 and 255
                val b = p and 255
                if (g > 65 && r >= g-9 && min(r,g)-b >= 15) {
                    if (first < 0) first = x
                } else if (first >= 0) {
                    val mid = (first+x-1)/2
                    val distance = abs(mid-expected)
                    if (x-first in 2..18 && distance < best &&
                        (last == null || mid-last.x in 0..7*gap)) {
                        match = Mark(mid,y,MarkingColor.YELLOW)
                        best = distance
                    }
                    first = -1
                }
            }
            if (match != null) {
                if (last != null) slope = (.7*slope + .3*(match.x-last.x)/gap).coerceIn(1.5,5.5)
                chain.add(match)
            }
        }
        if (chain.size < 14 || chain.first().x >= WIDTH/2 || chain.last().x < WIDTH/2+20 ||
            chain.last().x-chain.first().x < 2*(chain.first().y-chain.last().y)) return null
        return ReplayCurveBoundary(chain.asReversed().map {
            ReplayPoint(it.x.toDouble()/(WIDTH-1), it.y.toDouble()/(HEIGHT-1))
        })
    }

    // A dashboard reflection can form a bright horizontal band across a washed-out road.
    // Require a trough, rise and fall across most of the width, not a single shadow edge.
    private fun broadReflection(luma: IntArray): Boolean {
        val blocks = 12
        val step = WIDTH / blocks
        val profile = IntArray(HEIGHT)
        val votes = IntArray(HEIGHT)
        for (block in 0 until blocks) {
            for (y in 59..98) {
                val start = y * WIDTH + block * step
                var sum = 0
                for (x in start until start + step) sum += luma[x]
                profile[y] = sum / step
            }
            for (y in 66..83) {
                val low = minOf(profile[y], profile[y+1], profile[y+2])
                if (low <= 75) continue
                var before = 0
                var peak = 0
                var after = 255
                for (i in y-7..y-4) before = max(before, profile[i])
                for (i in y+5..y+9) peak = max(peak, profile[i])
                for (i in y+11..y+15) after = min(after, profile[i])
                if (before-low > 10 && peak-low > 27 && peak-after > 14 && ++votes[y] >= 8) return true
            }
        }
        return false
    }

    private fun compatiblePair(left: List<ReplayCurveBoundary>, right: List<ReplayCurveBoundary>): ReplayCurveReview? {
        for (rank in 0..left.lastIndex + right.lastIndex) {
            for (i in left.indices) {
                val j = rank - i
                if (j in right.indices && compatible(left[i], right[j])) {
                    return ReplayCurveReview(left[i], right[j])
                }
            }
        }
        return null
    }

    internal fun compatible(left: ReplayCurveBoundary, right: ReplayCurveBoundary): Boolean {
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

    // Compare both chroma and brightness with asphalt on each side to reject broad sunlit areas.
    private fun shadedYellow(rgb: IntArray, luma: IntArray): List<Mark> = buildList {
        fun warmth(p: Int) = min(p shr 16 and 255, p shr 8 and 255) - (p and 255)
        for (y in FIRST_ROW..LAST_ROW) {
            val offset = y * WIDTH
            val arm = if (y < 76) 4 else 6
            for (x in arm until WIDTH / 2 + 22) {
                val i = offset + x
                val value = luma[i]
                val warm = warmth(rgb[i])
                if (value !in 55..180 || warm < 12) continue
                if (warm - max(warmth(rgb[i-arm]), warmth(rgb[i+arm])) < 17) continue
                if (value - max(luma[i-arm], luma[i+arm]) < 9) continue
                if (value < luma[i-1] || value < luma[i+1]) continue
                add(Mark(x, y, MarkingColor.YELLOW))
            }
        }
    }

    /**
     * Recover a dim neutral stripe only when both sides are darker asphalt of similar brightness.
     * A one-sided step (for example the edge of a shadow) cannot form a ridge.
     */
    private fun contrastRidges(rgb: IntArray, luma: IntArray, secondary: MutableList<Mark>): List<Mark> = buildList {
        for (y in FIRST_ROW..LAST_ROW) {
            val offset = y * WIDTH
            val arm = if (y < 76) 2 else 3
            for (x in WIDTH / 2 - 12 until WIDTH - arm) {
                val i = offset + x
                val value = luma[i]
                val low = luma[i - arm]
                val high = luma[i + arm]
                val strong = value - max(low, high) >= 42
                if (value < 65 || max(low, high) > (if (strong) 213 else 190) || abs(low - high) > 20) continue
                if (value - max(low, high) < 12 || value < luma[i - 1] || value < luma[i + 1]) continue
                val pixel = rgb[i]
                val r = pixel shr 16 and 255
                val g = pixel shr 8 and 255
                val b = pixel and 255
                val spread = maxOf(r,g,b) - minOf(r,g,b)
                if (max(low, high) <= 190 && spread <= 22) add(Mark(x,y))
                else if (strong && (spread <= 22 || (b >= r && spread <= 48))) secondary.add(Mark(x,y))
            }
        }
    }

    private fun fit(marks: List<Mark>, right: Boolean, separate: Boolean): List<ReplayCurveBoundary> {
        if (marks.size < 7) return emptyList()
        if (!separate || !right && marks.none { it.y > 80 && it.x < WIDTH / 2 && it.color == MarkingColor.YELLOW }) {
            return ranked(marks, right).map { boundary(marks, it, if (right) 1 else -1) }
        }
        val (yellow, white) = marks.partition { it.color == MarkingColor.YELLOW }
        return listOf(yellow, white).mapNotNull { group ->
            if (group.size < 8) return@mapNotNull null
            val fits = ranked(group, right)
            if (fits.isEmpty()) null else group to fits
        }.flatMap { (group, fits) -> fits.map { group to it } }
            .sortedByDescending { it.second.score }.take(7)
            .map { (group, candidate) -> boundary(group, candidate, if (right) 1 else -1) }
    }

    private fun ranked(marks: List<Mark>, right: Boolean): List<Fit> {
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
        return selected
    }

    private fun boundary(marks: List<Mark>, fit: Fit, direction: Int): ReplayCurveBoundary {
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
        fun point(y: Int) = ReplayPoint(
            (fit.base - direction * offsets[y - FIRST_ROW]).toDouble() / (WIDTH - 1),
            y.toDouble() / (HEIGHT - 1)
        )
        val top = support.first().y
        val bottom = support.last().y
        val points = ((top until bottom step 4).map(::point) + point(bottom))
        return ReplayCurveBoundary(points)
    }
}

/** Blend only overlapping observations. A missing measurement never produces a line. */
internal class CurveHistory {
    private var lastUs: Long? = null
    private var epoch = -1
    private var previous: ReplayCurveReview? = null

    fun update(us: Long, raw: ReplayCurveReview, session: Int = 0): ReplayCurveReview {
        val time = lastUs
        val old = previous
        val previousEpoch = epoch
        epoch = session
        lastUs = us
        previous = raw.takeUnless { it.visibilityLimited || it.boosted }
        if (time == null || old == null || previousEpoch != session ||
            !ReplayTimeline.continuesTracking(time, us) || previous == null) return raw

        fun smooth(edge: ReplayCurveBoundary?, prior: ReplayCurveBoundary?): ReplayCurveBoundary? {
            if (edge == null || prior == null) return edge
            val overlap = prior.top.y..prior.bottom.y
            val shared = edge.points.filter { it.y in overlap }
            if (shared.size < 3 || shared.any { abs(it.x - prior.xAt(it.y)) > .018 }) return edge
            return ReplayCurveBoundary(edge.points.map {
                if (it.y in overlap) it.copy(x = .75*it.x + .25*prior.xAt(it.y)) else it
            })
        }
        val left = smooth(raw.left, old.left)
        val right = smooth(raw.right, old.right)
        if (left != null && right != null && !ReplayCurveEstimator.compatible(left,right)) return raw
        return raw.copy(left = left, right = right)
    }
}
