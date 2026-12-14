package ai.driveguard.core

/** A handset acceleration event, expressed on Android's elapsed-realtime clock. */
data class ImpactCandidate(val elapsedNanos: Long, val peakMetersPerSecondSquared: Double)

/** A conservative trigger for local video review, independent of inference frames. */
class ImpactDetector {
    private var lastSample = -1L
    private var firstHigh: ImpactCandidate? = null
    private var latched = false
    private var lastImpact: Long? = null

    fun sample(elapsedNanos: Long, magnitude: Double, nowNanos: Long): ImpactCandidate? {
        if (!magnitude.isFinite() || magnitude < 0 || elapsedNanos < 0 || elapsedNanos <= lastSample ||
            nowNanos < elapsedNanos || nowNanos - elapsedNanos > MAX_AGE) return null
        lastSample = elapsedNanos

        if (magnitude < RELEASE) latched = false
        if (magnitude < TRIGGER || latched || lastImpact?.let { elapsedNanos - it < COOLDOWN } == true) {
            firstHigh = null
            return null
        }

        val high = firstHigh
        if (high == null || elapsedNanos - high.elapsedNanos > MAX_PAIR_GAP) {
            firstHigh = ImpactCandidate(elapsedNanos, magnitude)
            return null
        }
        if (elapsedNanos - high.elapsedNanos < MIN_PAIR_GAP) {
            if (magnitude > high.peakMetersPerSecondSquared) {
                firstHigh = high.copy(peakMetersPerSecondSquared = magnitude)
            }
            return null
        }

        latched = true
        firstHigh = null
        lastImpact = elapsedNanos
        return ImpactCandidate(elapsedNanos, maxOf(high.peakMetersPerSecondSquared, magnitude))
    }

    fun reset() {
        lastSample = -1
        firstHigh = null
        latched = false
        lastImpact = null
    }

    private companion object {
        const val TRIGGER = 15.0
        const val RELEASE = 8.0
        const val MIN_PAIR_GAP = 10_000_000L
        const val MAX_PAIR_GAP = 120_000_000L
        const val MAX_AGE = 180_000_000L
        const val COOLDOWN = 10_000_000_000L
    }
}
