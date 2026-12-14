package com.lyne.adas.l1.replay

import com.lyne.adas.l1.fusion.ObjectTracker
import com.lyne.adas.l1.inference.BBox
import com.lyne.adas.l1.inference.Detection
import com.lyne.adas.l1.inference.ObjectClass

/** Immutable image-space observations for a single recorded frame. */
internal data class ReplayTrackedObject(
    val id: Int,
    val confirmed: Boolean,
    val cls: ObjectClass,
    val box: BBox,
    val motion: Motion?,
    val trail: List<ReplayPoint>,
    val samples: List<Sample>,
)

/** Reuses Lyne's association, separately from live fusion and range estimation. */
internal class ReplayWorldModel {
    private val tracker = ObjectTracker(maxMisses = 3)
    private val trails = mutableMapOf<Int, ArrayDeque<Sample>>()
    // Keep replay identities separate from internal association across a merge.
    private val identities = mutableMapOf<Int, Int>()
    private val pending = mutableSetOf<Int>()
    private var serial = 0
    private var lastUs: Long? = null
    private var displayed: List<ReplayTrackedObject> = emptyList()

    fun invalidate() {
        tracker.reset()
        trails.clear()
        identities.clear()
        pending.clear()
        lastUs = null
        displayed = emptyList()
    }

    fun update(frameUs: Long, detections: List<Detection>): List<ReplayTrackedObject> {
        val previous = lastUs
        if (frameUs == previous) return displayed
        if (previous != null && !ReplayTimeline.continuesTracking(previous, frameUs)) {
            invalidate()
        }

        val active = tracker.update(detections, SPAWN_SCORE, frameUs * 1_000)
        identities.keys.retainAll(active.mapTo(HashSet()) { it.id })
        pending.retainAll(identities.keys)
        for (track in active) identities.getOrPut(track.id) { ++serial }
        val visible = active.filter { it.misses == 0 }
            .sortedByDescending { it.score }.take(14)
        val visibleIds = visible.mapTo(HashSet()) { it.id }
        trails.keys.retainAll(visibleIds)
        val current = visibleIds.mapTo(HashSet()) { identities.getValue(it) }
        displayed = visible.map { track ->
            val trail = trails.getOrPut(track.id) { ArrayDeque() }
            val box = track.rawBox
            // A merged pedestrian box can inherit the other walker's ID.
            // Do not transfer motion, scale or encounter samples across that ambiguity.
            var id = identities.getValue(track.id)
            if (track.cls == ObjectClass.PEDESTRIAN && trail.isNotEmpty() &&
                box.width > 1.5f * trail.last().box.width &&
                displayed.any { other ->
                    other.id != id && other.cls == ObjectClass.PEDESTRIAN &&
                        other.box.cx in box.left..box.right && other.box.cy in box.top..box.bottom
                }) {
                trail.clear()
                if (displayed.any { other ->
                        other.id !in current && other.cls == ObjectClass.PEDESTRIAN &&
                            other.box.cx in box.left..box.right && other.box.cy in box.top..box.bottom
                    }) {
                    id = ++serial
                    identities[track.id] = id
                    pending.add(track.id)
                }
            }
            if (trail.size == TRAIL_LENGTH) trail.removeFirst()
            trail.addLast(Sample(frameUs,box))
            val history = trail.toList()
            if (history.size >= 3) pending.remove(track.id)
            val confirmed = track.confirmed && track.id !in pending
            ReplayTrackedObject(id, confirmed, track.cls, box,
                if (confirmed) estimate(history) else null, history.map { it.point }, history)
        }
        lastUs = frameUs
        return displayed
    }

    private companion object {
        const val SPAWN_SCORE = 0.40f
        const val TRAIL_LENGTH = 5
    }
}

internal data class Sample(val us: Long, val box: BBox) {
    val point = ReplayPoint(box.cx.toDouble(), box.bottom.toDouble())
    val width = (box.right - box.left).toDouble()
}

internal data class Motion(val future: ReplayPoint?, val inverseWidth: Double?, val approach: Double?)

// Robust slopes in image coordinates. Multiply reciprocal width by assumed width * fx/imageWidth.
internal fun estimate(samples: List<Sample>): Motion? {
    if (samples.size < 4 || samples.last().us - samples.first().us < 600000) return null
    val last = samples.last()
    fun fit(value: (Sample) -> Double, tolerance: Double): Double? {
        val slopes = samples.flatMapIndexed { i,a -> samples.drop(i+1).map { b ->
            (value(b)-value(a))*1e6/(b.us-a.us)
        }}.sorted()
        val v = (slopes[(slopes.size-1)/2]+slopes[slopes.size/2])/2
        return v.takeIf { samples.all { s ->
            kotlin.math.abs(value(s)-value(last)-v*(s.us-last.us)/1e6) <= tolerance
        }}
    }
    val dx = fit({it.point.x}, .014)
    val dy = fit({it.point.y}, .014)
    val future = if (dx != null && dy != null && dx*dx+dy*dy <= .16 && kotlin.math.hypot(dx*480,dy*270) >= 4.0)
        ReplayPoint(last.point.x+dx*.5,last.point.y+dy*.5) else null
    if (samples.any { it.width < .06 || it.box.left <= .01 || it.box.right >= .99 })
        return Motion(future,null,null)
    val z = 1/last.width
    val v = fit({1/it.width}, .04*z)
    return Motion(future, if(v!=null) z else null,
        v?.takeIf { kotlin.math.abs(it) in (.06*z)..(.65*z) }?.let { -it })
}
