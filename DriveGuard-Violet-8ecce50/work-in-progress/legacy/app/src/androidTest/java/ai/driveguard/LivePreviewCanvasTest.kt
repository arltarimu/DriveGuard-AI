package ai.driveguard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.driveguard.core.Assessment
import ai.driveguard.core.CameraFrameStamp
import ai.driveguard.core.LaneBoundary
import ai.driveguard.core.LanePoint
import ai.driveguard.core.LaneReview
import ai.driveguard.core.LaneStatus
import ai.driveguard.core.MarkingColor
import ai.driveguard.core.Visibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LivePreviewCanvasTest {
    @Test fun delayedAnalysisCannotRemoveOrAnnotateTheNewerCameraImage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val view = FrameCanvas(instrumentation.targetContext)
            view.layout(0, 0, 320, 180)
            val previousColor = 0xff162737.toInt()
            val freshColor = 0xff273a4b.toInt()
            val previous = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).apply { eraseColor(previousColor) }
            val fresh = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).apply { eraseColor(freshColor) }
            val pixels = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
            try {
                val target = Canvas(pixels)
                val stamp = CameraFrameStamp(1_000_000, SystemClock.elapsedRealtime(), 320, 180, 0)
                val scene = Assessment(Visibility.NORMAL, emptyList(), emptyList())
                val lane = LaneReview(LaneStatus.BOUNDARIES_OBSERVED,
                    LaneBoundary(LanePoint(0.34, 0.4), LanePoint(0.26, 0.9), MarkingColor.WHITE, 20),
                    LaneBoundary(LanePoint(0.66, 0.4), LanePoint(0.74, 0.9), MarkingColor.WHITE, 20))
                view.showCameraPreview(previous, stamp)
                view.showCameraAnalysis(scene, lane, stamp)
                view.draw(target)
                assertNotEquals(previousColor, pixels.getPixel(160, 130))

                view.showCameraPreview(fresh, stamp.copy(sourceUs = 1_200_001))
                view.draw(target)
                assertEquals(freshColor, pixels.getPixel(160, 130))
                view.showCameraAnalysis(scene, lane, stamp)
                view.draw(target)
                assertEquals(freshColor, pixels.getPixel(160, 130))
            } finally {
                view.show(null, null)
                previous.recycle()
                fresh.recycle()
                pixels.recycle()
            }
        }
    }
}
