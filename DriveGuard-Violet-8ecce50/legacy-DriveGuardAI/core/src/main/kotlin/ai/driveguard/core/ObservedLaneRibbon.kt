package ai.driveguard.core

/** Display-only center strip bounded by the markings observed in this frame. */
object ObservedLaneRibbon {
    data class Slice(val y: Double, val left: Double, val right: Double,
                     val ribbonLeft: Double, val ribbonRight: Double)

    fun slices(review: LaneReview): List<Slice> {
        if (review.status != LaneStatus.BOUNDARIES_OBSERVED) return emptyList()
        val left = review.left ?: return emptyList()
        val right = review.right ?: return emptyList()
        val top = maxOf(left.top.y, right.top.y)
        val bottom = minOf(left.bottom.y, right.bottom.y)
        if (bottom <= top) return emptyList()
        val rows = (left.points.map { it.y } + right.points.map { it.y } + top + bottom)
            .filter { it in top..bottom }.distinct().sorted()
        return rows.map { y ->
            val l = left.xAt(y)
            val r = right.xAt(y)
            if (l !in 0.0..1.0 || r !in 0.0..1.0 || l >= r) return emptyList()
            val center = (l + r) / 2
            val half = (r - l) * 0.12
            Slice(y, l, r, center - half, center + half)
        }
    }
}
