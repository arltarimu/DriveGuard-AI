package ai.driveguard

import ai.driveguard.core.WorldFrame
import ai.driveguard.core.FreezeAssessment
import ai.driveguard.core.LaneBoundary
import ai.driveguard.core.LightingReason
import ai.driveguard.core.Preprocessing
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File

class SessionLog(val file: File, private val source: String) : Closeable {
    private val output = file.bufferedWriter()
    private var frames = 0

    fun record(world: WorldFrame, frameIndex: Int?, modelMs: Double,
               sensors: PhoneSensors.Snapshot?, laneMs: Double? = null,
               freeze: FreezeAssessment? = null, lightingReason: LightingReason? = null,
               preprocessing: Preprocessing = Preprocessing.RAW) {
        if (frames >= MAX_FRAMES) return
        val result = world.objects
        val tracks = JSONArray()
        result.tracks.forEach { track ->
            val detection = track.detection
            val b = detection.box
            tracks.put(JSONObject().put("id", track.id).put("class", detection.kind.name)
                .put("score", detection.score).put("box", JSONArray(listOf(b.left, b.top, b.right, b.bottom))))
        }
        val cues = JSONArray()
        result.candidates.forEach { candidate ->
            cues.put(JSONObject().put("type", candidate.type.name).put("trackId", candidate.trackId)
                .put("detectionScore", candidate.detectionScore))
        }
        val telemetry = JSONObject()
        if (sensors != null) {
            telemetry.put("accelerationMps2", sensors.acceleration ?: JSONObject.NULL)
            telemetry.put("rotationRadPerSec", sensors.rotation ?: JSONObject.NULL)
            sensors.location?.let { location ->
                telemetry.put("gps", JSONObject().put("latitude", location.latitude)
                    .put("longitude", location.longitude)
                    .put("speedMps", if (location.hasSpeed()) location.speed else JSONObject.NULL)
                    .put("horizontalAccuracyMeters", if (location.hasAccuracy()) location.accuracy else JSONObject.NULL))
            }
        }
        val laneJson = world.lane?.let {
            JSONObject().put("status", it.status.name).put("left", boundaryJson(it.left))
                .put("right", boundaryJson(it.right))
        }
        val freezeJson = freeze?.let { JSONObject().put("level", it.level.name).put("reason", it.reason.name) }
        output.appendLine(JSONObject().put("schema", 1).put("source", source)
            .put("sourceTimeUs", world.timeUs)
            .put("worldCoordinates", "NORMALIZED_IMAGE").put("worldInput", world.source.name).put("frameIndex", frameIndex ?: JSONObject.NULL)
            .put("modelMs", modelMs).put("visibility", result.visibility.name)
            .put("lightingReason", lightingReason?.name ?: JSONObject.NULL).put("preprocessing", preprocessing.logName)
            .put("lane", laneJson ?: JSONObject.NULL).put("laneMs", laneMs ?: JSONObject.NULL)
            .put("freeze", freezeJson ?: JSONObject.NULL)
            .put("telemetry", if (sensors == null) JSONObject.NULL else telemetry)
            .put("tracks", tracks).put("candidates", cues).toString())
        frames++
    }

    private fun boundaryJson(boundary: LaneBoundary?): Any = boundary?.let {
        JSONObject().put("top", JSONArray(listOf(it.top.x, it.top.y)))
            .put("bottom", JSONArray(listOf(it.bottom.x, it.bottom.y)))
            .put("points", JSONArray(it.points.map { point -> JSONArray(listOf(point.x, point.y)) }))
            .put("color", it.color.name).put("supportRows", it.supportRows)
    } ?: JSONObject.NULL

    fun flush() = output.flush()
    override fun close() = output.close()

    companion object {
        const val MAX_FRAMES = 30_000
    }
}
