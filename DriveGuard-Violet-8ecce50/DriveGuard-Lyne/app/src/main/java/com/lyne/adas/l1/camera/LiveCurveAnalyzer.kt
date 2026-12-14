package com.lyne.adas.l1.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.os.SystemClock
import com.lyne.adas.l1.inference.LaneLines
import com.lyne.adas.l1.logging.Log
import com.lyne.adas.l1.perf.ThermalPolicy
import com.lyne.adas.l1.replay.ReplayCurveEstimator
import com.lyne.adas.l1.replay.CurveHistory
import com.lyne.adas.l1.replay.ReplayLaneGeometry
import java.util.concurrent.Executors
import com.lyne.adas.l1.replay.ReplayTrackedObject
import com.lyne.adas.l1.replay.ReplayObjectRuntime
import com.lyne.adas.l1.replay.VerifiedReplayModel
import kotlinx.coroutines.runBlocking

internal data class LiveCurveFrame(
    val lane: ReplayLaneGeometry,
    val normalizedToSensor: Matrix,
    val receivedNs: Long,
    val tracks: List<ReplayTrackedObject> = emptyList(),
    val modelStatus: String? = null,
)

internal object LiveCurveTiming {
    const val INTERVAL_NS = 250_000_000L
    const val MAX_AGE_NS = 450_000_000L

    fun isFresh(nowNs: Long, receivedNs: Long) = nowNs - receivedNs in 0..MAX_AGE_NS
}

/** Best-effort visualization on a separate thread. It owns one grid and never queues a second one. */
internal class LiveCurveAnalyzer(private val useLowContrast: Boolean = false) : AutoCloseable {
    private val width = ReplayCurveEstimator.WIDTH
    private val height = ReplayCurveEstimator.HEIGHT
    private val destination = Rect(0, 0, width, height)
    private val pixels = IntArray(width * height)
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "driveguard-curve").apply { priority = Thread.MIN_PRIORITY }
    }
    private var scratch: Bitmap? = null
    private var canvas: Canvas? = null
    private var busy = false
    private var lastOfferNs: Long? = null
    private var closed = false
    private var heatLimited = false
    private var epoch = 0
    private var selected: VerifiedReplayModel? = null
    private var runtime: ReplayObjectRuntime? = null
    private val observations = LiveObservationStream()
    private val curveHistory = CurveHistory()

    @Synchronized
    fun useModel(model: VerifiedReplayModel?) {
        if (closed) return
        selected = model
        epoch++
        latest = null
        worker.execute {
            runtime?.close()
            runtime = null
        }
    }

    @Synchronized
    fun invalidate() {
        epoch++
        latest = null
    }
    @Volatile var latest: LiveCurveFrame? = null
        private set

    @Synchronized
    fun wantsFrame(receivedNs: Long): Boolean = !closed && !heatLimited && !busy &&
        (lastOfferNs?.let { receivedNs - it >= LiveCurveTiming.INTERVAL_NS } ?: true)

    @Synchronized
    fun offer(source: Bitmap, receivedNs: Long, captureNs: Long = receivedNs, mapToSensor: () -> Matrix?) {
        if (!wantsFrame(receivedNs) || !LiveCurveTiming.isFresh(SystemClock.elapsedRealtimeNanos(), receivedNs)) return
        lastOfferNs = receivedNs
        try {
            val transform = mapToSensor() ?: return
            val grid = scratch ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                scratch = it
                canvas = Canvas(it)
            }
            canvas!!.drawBitmap(source, null, destination, null)
            grid.getPixels(pixels, 0, width, 0, 0, width, height)
            val stamp = epoch
            val model = selected
            val input = model?.let { source.copy(Bitmap.Config.ARGB_8888, false) }
            busy = true
            worker.execute {
                try {
                    val raw = ReplayCurveEstimator.review(pixels, useLowContrast)
                    val result = if (useLowContrast) curveHistory.update(captureNs / 1000, raw, stamp) else raw
                    val geometry = ReplayLaneGeometry.from(result, LaneLines.NONE)
                    var frame = if (geometry.boosted)
                        LiveCurveFrame(geometry, transform, receivedNs, modelStatus = "저조도 보정 차선 후보 · 객체 판단 보류")
                    else if (geometry.visibilityLimited)
                        LiveCurveFrame(geometry, transform, receivedNs, modelStatus = "${geometry.limit?.label} · 판단 불가")
                    else if (geometry.left.isEmpty() && geometry.right.isEmpty()) null
                        else LiveCurveFrame(geometry, transform, receivedNs)
                    if (model != null) {
                        publish(stamp, frame)
                        val hits = if (geometry.objectsUnavailable || input == null) null else try {
                            val engine = runtime ?: ReplayObjectRuntime().also { runtime = it }
                            runBlocking { engine.analyze(model, input) }
                        } catch (failure: Exception) {
                            Log.w(TAG, "live detection failed", failure)
                            null
                        }
                        val tracks = observations.accept(stamp, captureNs, receivedNs, SystemClock.elapsedRealtimeNanos(), hits)
                        val label = when {
                            geometry.boosted -> "저조도 보정 차선 후보 · 객체 판단 보류"
                            geometry.visibilityLimited -> "${geometry.limit?.label} · 판단 불가"
                            hits == null -> "객체 분석 실패"
                            else -> "객체 후보 ${tracks.size} · 경고 꺼짐"
                        }
                        frame = LiveCurveFrame(geometry, transform, receivedNs, tracks, label)
                    }
                    publish(stamp, frame)
                } catch (error: Exception) {
                    publish(stamp, null)
                    Log.w(TAG, "curve review failed", error)
                } finally {
                    input?.recycle()
                    synchronized(this) { busy = false }
                }
            }
        } catch (error: Exception) {
            busy = false
            latest = null
            Log.w(TAG, "curve frame sampling failed", error)
        }
    }

    @Synchronized
    private fun publish(stamp: Int, frame: LiveCurveFrame?) {
        if (!closed && stamp == epoch) latest = frame
    }

    @Synchronized
    fun setThermalStatus(status: Int) {
        val limited = status >= ThermalPolicy.STATUS_MODERATE
        if (limited == heatLimited) return
        heatLimited = limited
        epoch++
        latest = null
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        worker.execute { runtime?.close() }
        latest = null
        worker.shutdown()
        canvas = null
        scratch?.recycle()
        scratch = null
    }

    private companion object { const val TAG = "LiveCurveAnalyzer" }
}
