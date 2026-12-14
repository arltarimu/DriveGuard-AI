package ai.driveguard.core

/** The camera lane review may use geometry only from the image currently being shown. */
object LiveLaneGate {
    const val MAX_FRAME_AGE_MS = 450L

    fun hold(visibility: Visibility, thermalLimited: Boolean, receivedMs: Long, nowMs: Long): LaneStatus? =
        when {
            thermalLimited -> LaneStatus.THERMAL_LIMITED
            nowMs - receivedMs !in 0 until MAX_FRAME_AGE_MS -> LaneStatus.STALE_FRAME
            visibility != Visibility.NORMAL -> LaneStatus.VISIBILITY_LIMITED
            else -> null
        }
}
