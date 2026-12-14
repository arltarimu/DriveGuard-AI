package ai.driveguard

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.driveguard.core.ImpactCandidate
import ai.driveguard.core.RecordingStore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.text.DateFormat
import java.util.Date

@RunWith(AndroidJUnit4::class)
class RecordingReplayTest {
    @Test fun playsProtectedClipFromImpactHistoryAndShowsMissingNeighbors() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val fixture = File(context.filesDir, "pedestrian-test.mp4")
        require(fixture.isFile)
        val store = RecordingStore(File(context.filesDir, "recordings"), Long.MAX_VALUE, 0)
        val timestamp = System.currentTimeMillis()
        val reserved = store.begin(16L * 1024 * 1024, timestamp)
        fixture.copyTo(reserved.file, overwrite = true)
        val clip = store.finish(reserved, protect = true)
        instrumentation.runOnMainSync {
            val journal = ImpactJournal.local(context)
            val event = journal.add(ImpactCandidate(SystemClock.elapsedRealtimeNanos(), 20.0),
                timestamp, previousId = null, previousProtected = false, currentId = clip.id)
            journal.finished(clip.id, protected = true)
            journal.noNext(listOf(event))
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                val ui = RecordingDialogUi(instrumentation.uiAutomation)
                ui.click("녹화 목록")
                ui.click("충격 후보 기록")
                val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
                ui.click(date.format(Date(timestamp)))
                ui.awaitNode("직전 구간 · 영상 없음")
                ui.awaitNode("다음 구간 · 영상 없음")
                ui.click("충격 시점 구간 · 보호 영상 재생")
                ui.awaitNode("MP4 시뮬레이션 · 인식", prefix = true)
                assertEquals(RecordingStore.State.PROTECTED, store.list().first { entry -> entry.id == clip.id }.state)
            }
        } finally {
            store.delete(clip)
        }
    }
}
