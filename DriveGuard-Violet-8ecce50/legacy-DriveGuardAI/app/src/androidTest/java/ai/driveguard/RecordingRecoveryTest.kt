package ai.driveguard

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.driveguard.core.ImpactCandidate
import ai.driveguard.core.RecordingStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.text.DateFormat
import java.util.Date

@RunWith(AndroidJUnit4::class)
class RecordingRecoveryTest {
    @Test fun readablePendingIsProtectedAndTruncatedFileRemainsPending() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val media = File(context.filesDir, "pedestrian-test.mp4").readBytes()
        val recordings = File(context.filesDir, "recordings")
        val store = RecordingStore(recordings, Long.MAX_VALUE, 0)
        val time = System.currentTimeMillis() + 10 * 60_000L
        val broken = store.begin(16L * 1024 * 1024, time)
        val valid = store.begin(16L * 1024 * 1024, time + 60_000L)
        val cut = media.copyOf(media.size / 2)
        broken.file.writeBytes(cut)
        valid.file.writeBytes(media)
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        try {
            instrumentation.runOnMainSync {
                val journal = ImpactJournal.local(context)
                journal.add(ImpactCandidate(SystemClock.elapsedRealtimeNanos(), 20.0), time,
                    previousId = null, previousProtected = false, currentId = valid.id)
                journal.finished(valid.id, protected = false)
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                val ui = RecordingDialogUi(instrumentation.uiAutomation)
                ui.click("녹화 목록")
                ui.click("${date.format(Date(broken.startMillis))} · 미완료")
                ui.click("미완료 영상 복구")
                ui.awaitNode("영상 복구 불가 · 미완료 파일을 보관합니다")
                assertArrayEquals(cut, broken.file.readBytes())

                ui.click("녹화 목록")
                ui.click("${date.format(Date(valid.startMillis))} · 미완료")
                ui.click("미완료 영상 복구")
                ui.awaitNode("영상 복구 완료 · 보호 영상으로 저장")
                assertFalse(valid.file.exists())
                val recovered = store.list().first { it.id == valid.id }
                assertEquals(RecordingStore.State.PROTECTED, recovered.state)
                assertArrayEquals(media, recovered.file.readBytes())
                instrumentation.runOnMainSync {
                    val link = ImpactJournal.local(context).events().flatMap { it.clips }
                        .first { it.segmentId == valid.id }
                    assertEquals("PROTECTED", link.state)
                }
            }
        } finally {
            store.list().filter { it.id == broken.id || it.id == valid.id }.forEach { store.delete(it) }
        }
    }
}
