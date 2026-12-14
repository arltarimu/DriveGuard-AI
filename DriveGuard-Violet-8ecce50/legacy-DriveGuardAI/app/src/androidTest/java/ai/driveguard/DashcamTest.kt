package ai.driveguard

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.driveguard.core.RecordingStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class DashcamTest {
    @Test fun recordsAndProtectsPlayableRearCameraVideo() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assertTrue(context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA))
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        val directory = File(context.filesDir, "recordings")
        val existing = directory.list().orEmpty().toSet()

        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            click(activity, "카메라")
            await("record button ready") { enabled(activity, "녹화 시작") }
            click(activity, "녹화 시작")
            await("recording started") { enabled(activity, "녹화 정지") && enabled(activity, "현재 구간 보호") }
            await("video data written") {
                directory.listFiles().orEmpty().any { it.name !in existing && it.length() > 1024 }
            }
            click(activity, "현재 구간 보호")
            click(activity, "녹화 정지")

            fun newProtected() = directory.listFiles().orEmpty().firstOrNull {
                it.name !in existing && it.name.endsWith(".protected.mp4")
            }
            await("protected recording finalized") { newProtected() != null }
            val output = checkNotNull(newProtected())
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(output.absolutePath)
                val formats = (0 until extractor.trackCount).map(extractor::getTrackFormat)
                val video = formats.single()
                val mime = video.getString(MediaFormat.KEY_MIME).orEmpty()
                val durationUs = video.getLong(MediaFormat.KEY_DURATION)
                assertTrue(mime, mime.startsWith("video/"))
                assertTrue("Recorded duration $durationUs", durationUs > 0)
                extractor.selectTrack(0)
                assertTrue("Recorded track has a sample", extractor.sampleTime >= 0)
                android.util.Log.i("DriveGuardRecorderTest",
                    "Protected recording: codec=$mime durationUs=$durationUs bytes=${output.length()} " +
                        "width=${video.getInteger(MediaFormat.KEY_WIDTH)} height=${video.getInteger(MediaFormat.KEY_HEIGHT)}")
            } finally {
                extractor.release()
            }
        }
    }

    @Test fun startsNextMp4WhenSegmentDurationIsReached() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assertTrue(context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA))
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        val directory = File(context.cacheDir, "recording-smoke-${SystemClock.elapsedRealtimeNanos()}")
        val store = RecordingStore(directory, 24L * 1024 * 1024, 0)
        val provider = ProcessCameraProvider.getInstance(context).get(25, TimeUnit.SECONDS)

        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            val video = VideoCapture.withOutput(Recorder.Builder().build())
            val recorder = DashcamRecorder(context, store, {}, segmentDurationMs = 1_600,
                segmentLimitBytes = 8L * 1024 * 1024)
            activity.onActivity { screen ->
                provider.bindToLifecycle(screen, CameraSelector.DEFAULT_BACK_CAMERA, video)
                recorder.attach(video)
                recorder.start()
            }

            try {
                await("two complete recording segments") {
                    store.list().count { it.state == RecordingStore.State.NORMAL } >= 2
                }
                val completed = store.list().filter { it.state == RecordingStore.State.NORMAL }
                assertTrue(completed.all { it.file.length() > 1024 })
            } finally {
                activity.onActivity { recorder.stop() }
                await("recording finalized after stop") {
                    val idle = AtomicBoolean()
                    activity.onActivity { idle.set(recorder.status.activeFile == null) }
                    idle.get()
                }
                activity.onActivity {
                    recorder.attach(null)
                    provider.unbind(video)
                }
            }
        }
    }

    private fun enabled(activity: ActivityScenario<MainActivity>, text: String): Boolean {
        val enabled = AtomicBoolean()
        activity.onActivity { screen -> enabled.set(button(screen.window.decorView, text)?.isEnabled == true) }
        return enabled.get()
    }

    private fun click(activity: ActivityScenario<MainActivity>, text: String) {
        activity.onActivity { screen ->
            val target = checkNotNull(button(screen.window.decorView, text)) { "Missing button $text" }
            assertTrue("Disabled button $text", target.isEnabled)
            target.performClick()
        }
    }

    private fun button(view: View, text: String): Button? {
        if (view is Button && view.text.toString() == text && view.isShown) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            button(view.getChildAt(index), text)?.let { return it }
        }
        return null
    }

    private fun await(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 45_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(250)
        }
        fail("Timed out waiting for $description")
    }
}
