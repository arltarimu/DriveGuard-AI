package ai.driveguard.core

/** An idle combined camera session can yield to a single analysis use case. */
object CameraInputRecovery {
    const val INPUT_TIMEOUT_MS = 8_000L

    fun shouldReduceUseCases(combined: Boolean, recordingActive: Boolean, processing: Boolean,
                             visible: Boolean, lastInputMs: Long, nowMs: Long): Boolean =
        combined && !recordingActive && !processing && visible &&
            nowMs - lastInputMs >= INPUT_TIMEOUT_MS
}
