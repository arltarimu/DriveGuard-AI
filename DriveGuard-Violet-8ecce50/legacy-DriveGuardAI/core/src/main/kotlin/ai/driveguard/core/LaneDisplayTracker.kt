package ai.driveguard.core

import kotlin.math.abs

/** Stabilizes nearby camera markings for presentation, using only currently observed rows. */
class LaneDisplayTracker {
    private var previous: LaneReview? = null
    private var observedAtMs = 0L

    fun update(review: LaneReview, nowMs: Long): LaneReview {
        val old = previous
        if (review.status != LaneStatus.BOUNDARIES_OBSERVED || review.left == null || review.right == null) {
            reset()
            return review
        }
        val next = if (old?.left != null && old.right != null && nowMs - observedAtMs in 1L..420L) {
            val filtered = review.copy(left = blend(review.left, old.left), right = blend(review.right, old.right))
            if (ObservedLaneRibbon.slices(filtered).isEmpty()) review else filtered
        } else review
        previous = next
        observedAtMs = nowMs
        return next
    }

    fun reset() {
        previous = null
    }

    private fun blend(current: LaneBoundary, previous: LaneBoundary): LaneBoundary {
        val top = maxOf(current.top.y, previous.top.y)
        val bottom = minOf(current.bottom.y, previous.bottom.y)
        if (current.color != previous.color || bottom - top < 0.08 ||
            abs(current.xAt(top) - previous.xAt(top)) > 0.052 ||
            abs(current.xAt(bottom) - previous.xAt(bottom)) > 0.052) return current

        val points = current.points.map { point ->
            if (point.y in top..bottom) point.copy(x = point.x * 0.72 + previous.xAt(point.y) * 0.28)
            else point
        }
        return current.copy(top = points.first(), bottom = points.last(), points = points)
    }
}
