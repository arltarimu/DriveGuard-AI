package ai.driveguard.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    fun iou(other: Box): Float {
        val intersection = max(0f, min(right, other.right) - max(left, other.left)) *
            max(0f, min(bottom, other.bottom) - max(top, other.top))
        return intersection / (width * height + other.width * other.height - intersection)
    }

    companion object {
        fun fromModel(ymin: Float, xmin: Float, ymax: Float, xmax: Float): Box? {
            if (!listOf(ymin, xmin, ymax, xmax).all { it.isFinite() }) return null
            val box = Box(xmin.coerceIn(0f, 1f), ymin.coerceIn(0f, 1f),
                xmax.coerceIn(0f, 1f), ymax.coerceIn(0f, 1f))
            return box.takeIf { it.width > 0f && it.height > 0f }
        }
    }
}

enum class RoadClass(val modelId: Int, val ko: String) {
    PERSON(0, "보행자"), BICYCLE(1, "자전거"), CAR(2, "승용차"),
    MOTORCYCLE(3, "오토바이"), BUS(5, "버스"), TRUCK(7, "트럭"), LIGHT(9, "신호등");

    val motorVehicle get() = this == CAR || this == BUS || this == TRUCK
    companion object {
        private val byId = entries.associateBy { it.modelId }
        fun get(id: Int) = byId[id]
    }
}

data class Detection(val kind: RoadClass, val score: Float, val box: Box)
data class Track(val id: Long, val detection: Detection, val hits: Int,
                 val lateralPerSecond: Float, val heightPerSecond: Float)
enum class Visibility { NORMAL, LOW_LIGHT, LIMITED }
enum class Cue { APPROACH, LATERAL_ENTRY, VULNERABLE_ROAD_USER }
data class Candidate(val type: Cue, val trackId: Long, val detectionScore: Float)
data class Assessment(val visibility: Visibility, val tracks: List<Track>, val candidates: List<Candidate>)

fun classifyVisibility(mean: Double, deviation: Double): Visibility = when {
    !mean.isFinite() || !deviation.isFinite() || deviation < 8.0 || mean > 245.0 -> Visibility.LIMITED
    mean < 52.0 -> Visibility.LOW_LIGHT
    else -> Visibility.NORMAL
}

/** Time is source time. The candidates are image-space heuristics for replay review. */
class Perception {
    private data class History(val track: Track, val timeUs: Long)
    private val history = mutableMapOf<Long, History>()
    private var nextId = 1L
    private var lastTimeUs: Long? = null

    fun reset() {
        history.clear()
        nextId = 1L
        lastTimeUs = null
    }

    fun process(timeUs: Long, detections: List<Detection>, visibility: Visibility,
                reviewCandidates: Boolean): Assessment {
        if (lastTimeUs?.let { timeUs < it } == true) reset()
        lastTimeUs = timeUs
        history.entries.removeAll { timeUs - it.value.timeUs > 700_000 }
        if (visibility == Visibility.LIMITED) history.clear()
        val used = mutableSetOf<Long>()
        val visible = detections.sortedByDescending { it.score }.map { detection ->
            val previous = history.values.asSequence()
                .filter { it.track.id !in used && it.track.detection.kind == detection.kind }
                .map { it to it.track.detection.box.iou(detection.box) }
                .filter { it.second >= 0.25f }
                .maxByOrNull { it.second }?.first
            val track = if (previous == null) {
                Track(nextId++, detection, 1, 0f, 0f)
            } else {
                val dt = (timeUs - previous.timeUs) / 1_000_000f
                val old = previous.track
                when {
                    dt == 0f -> old.copy(detection = detection)
                    dt < 0.03f -> old.copy(detection = detection, hits = old.hits + 1)
                    else -> Track(old.id, detection, old.hits + 1,
                        0.5f * (old.lateralPerSecond +
                            (detection.box.centerX - old.detection.box.centerX) / dt),
                        0.5f * (old.heightPerSecond +
                            (detection.box.height - old.detection.box.height) / dt))
                }
            }
            used.add(track.id)
            if (visibility != Visibility.LIMITED) history[track.id] = History(track, timeUs)
            track
        }
        val cues = if (reviewCandidates && visibility == Visibility.NORMAL) {
            visible.mapNotNull(::assess)
        } else emptyList()
        return Assessment(visibility, visible, cues)
    }

    private fun assess(track: Track): Candidate? {
        val detection = track.detection
        val box = detection.box
        if (track.hits < 3 || detection.score < 0.5f || box.bottom < 0.53f) return null
        val x = box.centerX
        val projected = x + track.lateralPerSecond * 0.8f
        val enters = x !in 0.37f..0.63f && projected in 0.37f..0.63f &&
            abs(track.lateralPerSecond) >= 0.08f
        val cue = when {
            !detection.kind.motorVehicle && detection.kind != RoadClass.LIGHT && enters ->
                Cue.VULNERABLE_ROAD_USER
            detection.kind.motorVehicle && enters -> Cue.LATERAL_ENTRY
            detection.kind.motorVehicle && x in 0.38f..0.62f && box.bottom > 0.65f &&
                track.heightPerSecond / box.height > 0.32f -> Cue.APPROACH
            else -> return null
        }
        return Candidate(cue, track.id, detection.score)
    }
}
