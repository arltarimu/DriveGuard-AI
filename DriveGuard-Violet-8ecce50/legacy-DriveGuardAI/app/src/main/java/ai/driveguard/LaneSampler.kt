package ai.driveguard

import android.graphics.Bitmap
import ai.driveguard.core.LaneEstimator
import ai.driveguard.core.LaneReview
import ai.driveguard.core.LiveLaneGate
import ai.driveguard.core.Visibility

class LaneSampler {
    private val grid = IntArray(LaneEstimator.WIDTH * LaneEstimator.HEIGHT)

    fun reviewLive(bitmap: Bitmap, visibility: Visibility, thermalLimited: Boolean,
                   receivedMs: Long, nowMs: Long): LaneReview {
        val hold = LiveLaneGate.hold(visibility, thermalLimited, receivedMs, nowMs)
        return if (hold == null) review(bitmap) else LaneReview(hold)
    }

    fun review(bitmap: Bitmap): LaneReview {
        val scaled = Bitmap.createScaledBitmap(bitmap, LaneEstimator.WIDTH, LaneEstimator.HEIGHT, false)
        try {
            scaled.getPixels(grid, 0, LaneEstimator.WIDTH, 0, 0, LaneEstimator.WIDTH, LaneEstimator.HEIGHT)
            return LaneEstimator.review(grid)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }
}
