package ai.driveguard

import android.content.Context
import android.os.SystemClock
import androidx.annotation.MainThread
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import ai.driveguard.core.ImpactCandidate
import ai.driveguard.core.RecordingStore
import java.io.IOException

@MainThread
class DashcamRecorder(
    context: Context,
    private val store: RecordingStore,
    private val onStatus: (Status) -> Unit,
    private val segmentDurationMs: Long = 60_000,
    private val segmentLimitBytes: Long = 64L * 1024 * 1024,
    private val impacts: ImpactJournal? = null,
) {
    enum class Phase { IDLE, STARTING, RECORDING, FINALIZING, ERROR }

    data class Status(val phase: Phase, val message: String, val activeFile: String? = null)

    private data class Active(
        val segment: RecordingStore.Segment,
        var recording: Recording? = null,
        var protect: Boolean = false,
        var hasStarted: Boolean = false,
        var startedNanos: Long = 0,
    )

    private val app = context.applicationContext
    private val callbackExecutor = ContextCompat.getMainExecutor(app)
    private var capture: VideoCapture<Recorder>? = null
    private var active: Active? = null
    private var continuing = false
    private var previousId: String? = null
    private val pendingNext = mutableListOf<String>()

    var status = Status(Phase.IDLE, "녹화 대기")
        private set

    fun attach(video: VideoCapture<Recorder>?) {
        capture = video
        if (video == null) stop()
    }

    fun start() {
        if (active != null) return
        val video = capture ?: return update(Phase.ERROR, "녹화 카메라에 연결할 수 없습니다")
        previousId = null
        continuing = true
        startSegment(video)
    }

    fun stop() {
        continuing = false
        clearPendingNext()
        val current = active ?: return
        if (status.phase != Phase.FINALIZING) {
            update(Phase.FINALIZING, "영상 저장 중")
            current.recording?.stop()
        }
    }

    fun protectCurrent(): Boolean {
        val current = active ?: return false
        current.protect = true
        update(status.phase, if (status.phase == Phase.FINALIZING) "보호 영상 저장 중" else "현재 구간 보호 예정")
        return true
    }

    internal fun recordImpact(hit: ImpactCandidate): Boolean {
        val journal = impacts ?: return false
        val current = active ?: return false
        val now = SystemClock.elapsedRealtimeNanos()
        if (!continuing || status.phase != Phase.RECORDING || hit.elapsedNanos < current.startedNanos ||
            hit.elapsedNanos > now || now - hit.elapsedNanos > 180_000_000L ||
            !hit.peakMetersPerSecondSquared.isFinite()) return false

        current.protect = true
        val previous = previousId?.let { id -> store.list().firstOrNull { it.id == id } }
        val savedPrevious = if (previous == null) false else try {
            store.setProtected(previous, true)
            true
        } catch (error: IOException) {
            android.util.Log.w("DriveGuardRecorder", "Previous segment could not be protected", error)
            false
        }
        val utcMillis = System.currentTimeMillis() - (now - hit.elapsedNanos) / 1_000_000L
        pendingNext.add(journal.add(hit, utcMillis, previousId, savedPrevious, current.segment.id))
        update(Phase.RECORDING, "녹화 중 · 충격 후보 구간 보호")
        return true
    }

    private fun clearPendingNext() {
        impacts?.noNext(pendingNext)
        pendingNext.clear()
    }

    private fun startSegment(video: VideoCapture<Recorder>) {
        val segment = try {
            store.begin(segmentLimitBytes, System.currentTimeMillis())
        } catch (error: IOException) {
            android.util.Log.w("DriveGuardRecorder", "Recording storage unavailable", error)
            continuing = false
            clearPendingNext()
            return update(Phase.ERROR, "녹화 저장 공간을 확인하세요")
        }

        val session = Active(segment, protect = pendingNext.isNotEmpty())
        active = session
        impacts?.nextStarted(pendingNext, segment.id)
        pendingNext.clear()
        update(Phase.STARTING, "녹화 시작 중")
        try {
            val options = FileOutputOptions.Builder(segment.file)
                .setDurationLimitMillis(segmentDurationMs)
                .setFileSizeLimit(segmentLimitBytes)
                .build()
            session.recording = video.output.prepareRecording(app, options).start(callbackExecutor) { event ->
                if (active !== session) return@start
                when (event) {
                    is VideoRecordEvent.Start -> {
                        session.hasStarted = true
                        session.startedNanos = SystemClock.elapsedRealtimeNanos()
                        if (continuing) update(Phase.RECORDING,
                            if (session.protect) "녹화 중 · 현재 구간 보호" else "녹화 중")
                    }
                    is VideoRecordEvent.Finalize -> finish(session, event)
                }
            }
        } catch (error: RuntimeException) {
            android.util.Log.w("DriveGuardRecorder", "Cannot start CameraX recording", error)
            removeEmpty(segment)
            active = null
            continuing = false
            impacts?.finished(segment.id, false)
            clearPendingNext()
            update(Phase.ERROR, "녹화를 시작할 수 없습니다")
        }
    }

    private fun finish(session: Active, result: VideoRecordEvent.Finalize) {
        val limit = result.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED ||
            result.error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED
        val saved = if (!result.hasError() || limit) {
            try {
                store.finish(session.segment, session.protect)
                true
            } catch (error: IOException) {
                android.util.Log.w("DriveGuardRecorder", "Cannot publish recording", error)
                false
            }
        } else false
        if (!saved) {
            android.util.Log.w("DriveGuardRecorder", "Recording finalization code ${result.error}", result.cause)
            removeEmpty(session.segment)
        }

        active = null
        impacts?.finished(session.segment.id, saved && session.protect)
        if (saved) previousId = session.segment.id
        val video = capture
        if (saved && limit && continuing && video != null) {
            startSegment(video)
        } else {
            continuing = false
            clearPendingNext()
            update(
                if (saved) Phase.IDLE else Phase.ERROR,
                if (saved && session.protect) "보호 구간 저장 완료"
                else if (saved) "영상 저장 완료"
                else if (session.segment.file.exists()) "녹화 중단 · 미완료 영상 보관"
                else if (!session.hasStarted) "녹화에 사용할 프레임이 없습니다"
                else "영상 저장에 실패했습니다",
            )
        }
    }

    private fun removeEmpty(segment: RecordingStore.Segment) {
        if (segment.file.isFile && segment.file.length() == 0L) {
            try {
                store.delete(segment)
            } catch (error: IOException) {
                android.util.Log.w("DriveGuardRecorder", "Cannot remove empty recording", error)
            }
        }
    }

    private fun update(phase: Phase, message: String) {
        status = Status(phase, message, active?.segment?.file?.name)
        onStatus(status)
    }
}
