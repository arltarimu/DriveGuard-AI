package ai.driveguard.core

enum class WorldSource { CAMERA, MP4_REPLAY }

/** One source-time observation. Tracks are session-local, and boxes use normalized image coordinates. */
data class WorldFrame(
    val timeUs: Long,
    val source: WorldSource,
    val objects: Assessment,
    val lane: LaneReview?,
) {
    /** Severe visibility loss suppresses geometry in the schematic, while preserving diagnostics. */
    val canDrawScene: Boolean get() = objects.visibility != Visibility.LIMITED
}
