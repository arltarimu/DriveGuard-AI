package com.lyne.adas.l1.camera

import com.lyne.adas.l1.inference.Detection
import com.lyne.adas.l1.replay.ReplayTrackedObject
import com.lyne.adas.l1.replay.ReplayWorldModel

/** Single-worker scope. Sensor time is used only for differences, never as elapsedRealtime. */
internal class LiveObservationStream {
    private var world = ReplayWorldModel()
    private var epoch = -1
    private var lastCaptureUs = -1L

    fun accept(session: Int, captureNs: Long, receivedNs: Long, nowNs: Long,
               hits: List<Detection>?): List<ReplayTrackedObject> {
        val us = captureNs / 1000
        val invalid = hits == null || us <= 0 || !LiveCurveTiming.isFresh(nowNs, receivedNs)
        if (session != epoch || invalid || us < lastCaptureUs) {
            world = ReplayWorldModel()
            lastCaptureUs = -1
            epoch = session
        }
        if (invalid || us == lastCaptureUs) return emptyList()
        lastCaptureUs = us
        return world.update(us, requireNotNull(hits))
    }
}
