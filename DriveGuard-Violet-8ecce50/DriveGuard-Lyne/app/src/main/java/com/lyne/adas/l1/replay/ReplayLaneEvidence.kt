package com.lyne.adas.l1.replay

import com.lyne.adas.l1.inference.LaneLines

/** Per-side visual review. Live alert thresholds stay in the Lyne driving pipeline. */
internal data class ReplayLaneEvidence(val left: Boolean, val right: Boolean) {
    companion object {
        fun from(lines: LaneLines) = ReplayLaneEvidence(
            left = lines.hasLeft && lines.leftConf >= 0.35f,
            right = lines.hasRight && lines.rightConf >= 0.35f,
        )
    }
}

internal data class ReplayLaneGeometry(
    val left: List<ReplayPoint> = emptyList(),
    val right: List<ReplayPoint> = emptyList(),
    val band: List<ReplayPoint> = emptyList(),
    val limit: VisibilityLimit? = null,
    val boosted: Boolean = false,
) {
    val objectsUnavailable get() = boosted || visibilityLimited
    val visibilityLimited get() = limit != null
    // A visual center stripe, deliberately bounded by the observed shared band.
    fun centerStripe(): List<ReplayPoint> {
        if (objectsUnavailable || band.size<4 || band.size%2!=0) return emptyList()
        val n=band.size/2
        for (i in 0 until n) {
            val a=band[i]
            val b=band[band.lastIndex-i]
            if (a.y!=b.y || a.y !in 0.0..1.0 || a.x !in 0.0..1.0 || b.x !in 0.0..1.0 ||
                a.x>=b.x || (i>0 && a.y<=band[i-1].y)) return emptyList()
        }
        return band.mapIndexed { i,a ->
            val b=band[band.lastIndex-i]
            ReplayPoint(a.x*.56+b.x*.44,a.y)
        }
    }

    fun laneFollowingPath() = band.take(band.size / 2).mapIndexed { i, left ->
        val right = band[band.lastIndex - i]
        ReplayPoint((left.x + right.x) / 2, left.y)
    }
    companion object {
        fun from(curves: ReplayCurveReview, lines: LaneLines): ReplayLaneGeometry {
            if (curves.visibilityLimited) return ReplayLaneGeometry(limit = curves.limit)
            val left = curves.left
            val right = curves.right
            if (left != null || right != null) {
                val band = if (left != null && right != null) sharedBand(left, right) else emptyList()
                return ReplayLaneGeometry(left?.points.orEmpty(), right?.points.orEmpty(), if (curves.boosted) emptyList() else band, boosted = curves.boosted)
            }
            val fallback = ReplayLaneEvidence.from(lines)
            fun points(values: FloatArray) = lines.rows.mapIndexed { index, row ->
                ReplayPoint(values[index].toDouble(), row.toDouble())
            }
            return ReplayLaneGeometry(
                left = if (fallback.left) points(lines.leftX) else emptyList(),
                right = if (fallback.right) points(lines.rightX) else emptyList(),
            )
        }

        private fun sharedBand(left: ReplayCurveBoundary, right: ReplayCurveBoundary): List<ReplayPoint> {
            val first = maxOf(left.top.y, right.top.y)
            val last = minOf(left.bottom.y, right.bottom.y)
            if (last <= first) return emptyList()
            val rows = (left.points.map { it.y } + right.points.map { it.y } + first + last)
                .filter { it in first..last }.distinct().sorted()
            if (rows.any { right.xAt(it) <= left.xAt(it) }) return emptyList()
            return rows.map { ReplayPoint(left.xAt(it), it) } +
                rows.asReversed().map { ReplayPoint(right.xAt(it), it) }
        }
    }
}
