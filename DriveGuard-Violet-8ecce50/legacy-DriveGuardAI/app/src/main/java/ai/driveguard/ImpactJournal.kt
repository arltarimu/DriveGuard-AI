package ai.driveguard

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.annotation.MainThread
import ai.driveguard.core.ImpactCandidate
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** Small local journal. Video protection remains independent of journal availability. */
@MainThread
class ImpactJournal(val file: File) {
    enum class Phase(val key: String, val title: String) {
        PREVIOUS("previous", "직전 구간"), CURRENT("current", "충격 시점 구간"), NEXT("next", "다음 구간")
    }

    data class Clip(val phase: Phase, val segmentId: String?, val state: String)

    data class Event(val timeUtcMs: Long, val clips: List<Clip>)

    private val atomic = AtomicFile(file)
    private val entries = linkedMapOf<String, JSONObject>()

    init {
        if (atomic.baseFile.exists() || File(file.path + ".bak").exists()) {
            try {
                val array = JSONObject(atomic.readFully().toString(Charsets.UTF_8)).getJSONArray("events")
                for (i in maxOf(0, array.length() - LIMIT) until array.length()) {
                    val item = array.getJSONObject(i)
                    entries[item.getString("id")] = item
                    for (role in arrayOf("current", "next")) {
                        val link = item.optJSONObject(role) ?: continue
                        if (link.optString("state") in setOf("PENDING", "EXPECTED")) {
                            link.put("state", "INTERRUPTED")
                        }
                    }
                }
            } catch (error: IOException) {
                Log.w(TAG, "Cannot read impact journal", error)
            } catch (error: JSONException) {
                Log.w(TAG, "Cannot parse impact journal", error)
            }
        }
    }

    fun add(hit: ImpactCandidate, utcMillis: Long, previousId: String?, previousProtected: Boolean,
            currentId: String): String {
        val id = UUID.randomUUID().toString()
        entries[id] = JSONObject().put("id", id).put("type", "PHONE_IMPACT_CANDIDATE")
            .put("elapsedRealtimeNanos", hit.elapsedNanos).put("timeUtcMs", utcMillis)
            .put("peakMps2", hit.peakMetersPerSecondSquared)
            .put("previous", link(previousId, if (previousProtected) "PROTECTED" else "UNAVAILABLE"))
            .put("current", link(currentId, "PENDING"))
            .put("next", link(null, "EXPECTED"))
        while (entries.size > LIMIT) entries.remove(entries.keys.first())
        save()
        return id
    }

    fun nextStarted(events: List<String>, segmentId: String) {
        if (events.isEmpty()) return
        for (id in events) entries[id]?.put("next", link(segmentId, "PENDING"))
        save()
    }

    fun noNext(events: List<String>) {
        if (events.isEmpty()) return
        for (id in events) entries[id]?.put("next", link(null, "UNAVAILABLE"))
        save()
    }

    fun finished(segmentId: String, protected: Boolean) =
        updateLinks(segmentId, setOf("PENDING"), if (protected) "PROTECTED" else "UNAVAILABLE")

    fun recovered(segmentId: String) =
        updateLinks(segmentId, setOf("PENDING", "INTERRUPTED", "UNAVAILABLE"), "PROTECTED")

    private fun updateLinks(segmentId: String, previousStates: Set<String>, targetState: String) {
        var changed = false
        for (entry in entries.values) {
            for (role in listOf(Phase.CURRENT, Phase.NEXT)) {
                val link = entry.optJSONObject(role.key) ?: continue
                if (link.optString("segmentId") == segmentId && link.optString("state") in previousStates) {
                    link.put("state", targetState)
                    changed = true
                }
            }
        }
        if (changed) save()
    }

    private fun link(id: String?, state: String) =
        JSONObject().put("segmentId", id ?: JSONObject.NULL).put("state", state)

    fun events(): List<Event> = entries.values.toList().asReversed().map { item ->
        Event(item.optLong("timeUtcMs", 0), Phase.entries.map { role ->
            val value = item.optJSONObject(role.key)
            val segmentId = value?.takeUnless { it.isNull("segmentId") }?.optString("segmentId")
                ?.takeIf { it.isNotBlank() }
            Clip(role, segmentId, value?.optString("state").orEmpty())
        })
    }

    fun snapshot(): ByteArray? = if (entries.isEmpty()) null else encode()

    private fun encode() = JSONObject().put("schema", 1).put("events", JSONArray(entries.values.toList()))
        .toString().toByteArray(Charsets.UTF_8)

    private fun save() {
        val data = encode()
        try {
            val output = atomic.startWrite()
            try {
                output.write(data)
                atomic.finishWrite(output)
            } catch (error: IOException) {
                atomic.failWrite(output)
                throw error
            }
        } catch (error: IOException) {
            Log.w(TAG, "Cannot save impact journal", error)
        }
    }

    companion object {
        private var shared: ImpactJournal? = null

        fun local(context: Context): ImpactJournal = shared ?: ImpactJournal(
            File(context.applicationContext.filesDir, "recording-impacts.json")
        ).also { shared = it }

        private const val TAG = "DriveGuardImpact"
        private const val LIMIT = 128
    }
}
