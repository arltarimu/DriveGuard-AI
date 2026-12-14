package ai.driveguard

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.driveguard.core.ImpactCandidate
import ai.driveguard.core.ImpactDetector
import ai.driveguard.core.RecordingStore
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class ImpactRecordingTest {
    @Test fun injectedImpactProtectsThreeAdjacentRealRecordingSegments() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assertTrue(context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA))
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        val fixture = File(context.cacheDir, "impact-${SystemClock.elapsedRealtimeNanos()}").apply { mkdirs() }
        val store = RecordingStore(File(fixture, "video"), 48L * 1024 * 1024, 0)
        val journal = ImpactJournal(File(fixture, "events.json"))
        val provider = ProcessCameraProvider.getInstance(context).get(30, TimeUnit.SECONDS)
        val armed = AtomicBoolean()

        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            val video = VideoCapture.withOutput(Recorder.Builder().build())
            lateinit var recorder: DashcamRecorder
            recorder = DashcamRecorder(context, store, { status ->
                if (status.phase == DashcamRecorder.Phase.RECORDING &&
                    store.list().any { it.state == RecordingStore.State.NORMAL } &&
                    armed.compareAndSet(false, true)) {
                    val now = SystemClock.elapsedRealtimeNanos()
                    val detector = ImpactDetector()
                    assertNull(detector.sample(now - 20_000_000, 17.0, now))
                    val trigger = checkNotNull(detector.sample(now, 19.0, now))
                    assertTrue(recorder.recordImpact(trigger))
                }
            }, segmentDurationMs = 3_500, segmentLimitBytes = 8L * 1024 * 1024, impacts = journal)
            activity.onActivity { screen ->
                provider.bindToLifecycle(screen, CameraSelector.DEFAULT_BACK_CAMERA, video)
                recorder.attach(video)
                recorder.start()
            }
            try {
                await("three protected CameraX clips") {
                    store.list().count { it.state == RecordingStore.State.PROTECTED && it.file.length() > 0 } == 3
                }
                activity.onActivity {
                    val entry = JSONObject(checkNotNull(journal.snapshot()).toString(Charsets.UTF_8))
                        .getJSONArray("events").getJSONObject(0)
                    val ids = listOf("previous", "current", "next").map { role ->
                        val link = entry.getJSONObject(role)
                        assertEquals(role, "PROTECTED", link.getString("state"))
                        link.getString("segmentId")
                    }
                    assertEquals(3, ids.distinct().size)
                    assertEquals(ids.toSet(), store.list().filter { it.state == RecordingStore.State.PROTECTED }
                        .map { it.id }.toSet())
                }
            } finally {
                activity.onActivity { recorder.stop() }
                await("stopped recording") {
                    val stopped = AtomicBoolean()
                    activity.onActivity { stopped.set(recorder.status.activeFile == null) }
                    stopped.get()
                }
                activity.onActivity {
                    recorder.attach(null)
                    provider.unbind(video)
                }
            }
        }
    }

    @Test fun journalDistinguishesStoppedAndInterruptedSuccessors() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "impact-journal-${SystemClock.elapsedRealtimeNanos()}.json")
        val journal = ImpactJournal(file)
        val first = journal.add(ImpactCandidate(100_000_000, 20.0), 50, null, false, "first")
        journal.noNext(listOf(first))
        journal.finished("first", true)
        val second = journal.add(ImpactCandidate(300_000_000, 21.0), 100, "first", true, "second")
        journal.nextStarted(listOf(second), "third")
        val restored = ImpactJournal(file)
        val rows = JSONObject(checkNotNull(restored.snapshot()).toString(Charsets.UTF_8)).getJSONArray("events")
        assertEquals("UNAVAILABLE", rows.getJSONObject(0).getJSONObject("next").getString("state"))
        assertEquals("PROTECTED", rows.getJSONObject(0).getJSONObject("current").getString("state"))
        assertEquals("INTERRUPTED", rows.getJSONObject(1).getJSONObject("next").getString("state"))
        assertEquals("third", rows.getJSONObject(1).getJSONObject("next").getString("segmentId"))
    }

    private fun await(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 110_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(250)
        }
        fail("Timed out waiting for $description")
    }
}
