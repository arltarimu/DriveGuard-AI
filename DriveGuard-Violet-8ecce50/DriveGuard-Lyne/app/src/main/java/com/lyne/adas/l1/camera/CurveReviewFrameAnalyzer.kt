package com.lyne.adas.l1.camera

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.lyne.adas.l1.logging.Log

/** Supplies the camera-only validation build with the same source transform as the normal HUD. */
internal class CurveReviewFrameAnalyzer(private val curves: LiveCurveAnalyzer) : ImageAnalysis.Analyzer, AutoCloseable {
    private val converter = FrameConverter()
    private var sample: Bitmap? = null
    private var closed = false

    @Synchronized
    override fun analyze(image: ImageProxy) {
        try {
            val received = SystemClock.elapsedRealtimeNanos()
            if (closed || !curves.wantsFrame(received)) return
            val dst = sample ?: Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888).also { sample = it }
            converter.convert(image, dst, image.imageInfo.rotationDegrees)
            curves.offer(dst, received, image.imageInfo.timestamp) { converter.normalizedToSensor(image, dst.width) }
        } catch (error: Exception) {
            Log.w("CurveReviewFrameAnalyzer", "camera review frame failed", error)
        } finally {
            image.close()
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        sample?.recycle()
        sample = null
        converter.recycle()
    }
}
