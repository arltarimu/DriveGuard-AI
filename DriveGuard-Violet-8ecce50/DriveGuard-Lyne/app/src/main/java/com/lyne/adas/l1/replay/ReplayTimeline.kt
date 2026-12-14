package com.lyne.adas.l1.replay

import kotlin.math.abs

/** The requested time is a hint to the video decoder, in milliseconds. */
internal object ReplayTimeline {
    const val STEP_MS = 250L
    const val MAX_DURATION_MS = 24 * 60 * 60 * 1000L
    private const val TRACK_SAMPLE_US = 150_000L

    fun timeInClip(requestedMs: Long, durationMs: Long): Long {
        require(durationMs in 1..MAX_DURATION_MS)
        return requestedMs.coerceIn(0, durationMs - 1)
    }

    fun timeUs(requestedMs: Long, durationMs: Long): Long = timeInClip(requestedMs, durationMs) * 1_000

    fun nextPlaybackTime(requestedMs: Long, durationMs: Long): Long? =
        timeInClip(requestedMs + STEP_MS, durationMs).takeIf { it > requestedMs }

    fun continuesTracking(previousUs: Long, currentUs: Long): Boolean =
        currentUs - previousUs in 1..(2 * STEP_MS * 1_000)

    /** Select distinct source timestamps, rather than feeding one held frame into the tracker. */
    fun trackingTimes(availableUs: Collection<Long>, requestedUs: Long): List<Long> {
        val current = availableUs.minWithOrNull(compareBy<Long> { abs(it - requestedUs) }.thenBy { it })
            ?: return emptyList()
        val earlier = availableUs.filter { it < current }
        val history = (6 downTo 1).mapNotNull { step ->
            val target = current - TRACK_SAMPLE_US * step
            earlier.minWithOrNull(compareBy<Long> { abs(it - target) }.thenBy { it })
        }
        return history.distinct().sorted() + current
    }
}
