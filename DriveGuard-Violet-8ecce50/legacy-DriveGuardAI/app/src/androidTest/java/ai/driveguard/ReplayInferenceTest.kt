package ai.driveguard

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.driveguard.core.LightingReason
import ai.driveguard.core.Preprocessing
import ai.driveguard.core.RoadClass
import ai.driveguard.core.Visibility
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ReplayInferenceTest {
    @Test fun packagedModelDecodesAndRecognizesPeopleInRealMp4() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(context.filesDir, "pedestrian-test.mp4")
        require(fixture.isFile) { "Run scripts/android-smoke.sh with a fixture from scripts/fixture.py." }
        ReplaySource(context, Uri.fromFile(fixture)).use { source ->
            assertTrue(source.frames > 10)
            assertEquals(0L, source.time(0))
            assertTrue(source.time(5) > source.time(4))
            assertEquals(5, source.nearest(source.time(5)))
            Detector(context).use { detector ->
                val image = source.frame(0)
                val output = try { detector.analyze(image, 0.45f) } finally { image.recycle() }
                assertTrue(output.modelMs > 0)
                assertTrue(output.detections.toString(), output.detections.any { it.kind == RoadClass.PERSON })
            }
        }
    }

    @Test fun gammaOnlyAppliesToLowLightModelInput() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val image = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
        fun setHalves(first: Int, second: Int) {
            val pixels = IntArray(320 * 320) {
                val level = if (it % 320 < 160) first else second
                Color.rgb(level, level, level)
            }
            image.setPixels(pixels, 0, 320, 0, 0, 320, 320)
        }
        try {
            Detector(context).use { detector ->
                setHalves(10, 70)
                val raw = detector.analyze(image, 0.45f)
                val improved = detector.analyze(image, 0.45f, lowLightGamma = true)
                assertEquals(Visibility.LOW_LIGHT, raw.lighting.visibility)
                assertEquals(raw.lighting, improved.lighting)
                assertEquals(Preprocessing.RAW, raw.preprocessing)
                assertEquals(Preprocessing.GAMMA, improved.preprocessing)
                setHalves(0, 255)
                val clipped = detector.analyze(image, 0.45f, lowLightGamma = true)
                assertEquals(Visibility.LIMITED, clipped.lighting.visibility)
                assertEquals(LightingReason.MIXED_CLIPPING, clipped.lighting.reason)
                assertEquals(Preprocessing.RAW, clipped.preprocessing)
            }
        } finally {
            image.recycle()
        }
    }

}
