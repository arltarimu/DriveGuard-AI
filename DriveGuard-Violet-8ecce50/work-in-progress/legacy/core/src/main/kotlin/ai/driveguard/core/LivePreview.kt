package ai.driveguard.core

data class CameraFrameStamp(val sourceUs: Long, val receivedMs: Long, val width: Int, val height: Int,
                            val rotationDegrees: Int)

object LivePreview {
    const val PREVIEW_INTERVAL_MS = 83L
    const val THERMAL_PREVIEW_INTERVAL_MS = 150L
    private const val MAX_OVERLAY_LAG_US = 200_000L

    fun canOverlay(preview: CameraFrameStamp, analysis: CameraFrameStamp, nowMs: Long): Boolean =
        nowMs - analysis.receivedMs in 0 until LiveLaneGate.MAX_FRAME_AGE_MS &&
            preview.receivedMs >= analysis.receivedMs &&
            preview.sourceUs - analysis.sourceUs in 0..MAX_OVERLAY_LAG_US &&
            preview.width == analysis.width && preview.height == analysis.height &&
            preview.rotationDegrees == analysis.rotationDegrees
}

/** Producers replace pending work while the consumer is busy. Only one delivery needs to be queued. */
class LatestFrameSlot<T : Any> {
    private var pending: T? = null

    @Synchronized fun offer(frame: T): Boolean {
        val schedule = pending == null
        pending = frame
        return schedule
    }

    @Synchronized fun take(): T? = pending.also { pending = null }
}
