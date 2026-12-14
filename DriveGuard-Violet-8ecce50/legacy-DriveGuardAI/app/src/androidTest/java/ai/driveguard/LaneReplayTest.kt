package ai.driveguard

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.driveguard.core.LaneStatus
import ai.driveguard.core.MarkingColor
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class LaneReplayTest {
    @Test fun samplesWhiteAndYellowMarkingsFromRealRoadMp4() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(context.filesDir, "road-test.mp4")
        check(fixture.isFile) { "Provide DRIVEGUARD_ROAD_FIXTURE to scripts/android-smoke.sh." }
        ReplaySource(context, Uri.fromFile(fixture)).use { source ->
            val sampler = LaneSampler()
            val observations = listOf(1L, 2L, 3L).map { second ->
                val bitmap = source.frame(source.nearest(second * 1_000_000))
                try { sampler.review(bitmap) } finally { bitmap.recycle() }
            }
            assertTrue(observations.toString(), observations.any {
                it.status == LaneStatus.BOUNDARIES_OBSERVED &&
                    it.left?.color == MarkingColor.YELLOW && it.right?.color == MarkingColor.WHITE
            })
        }
    }
}
