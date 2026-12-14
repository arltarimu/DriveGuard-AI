package ai.driveguard

import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
class ExternalVideoTest {
    @Test fun androidVideoIntentOpensRealMp4AndDisplaysAnalysisResult() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(context.filesDir, "pedestrian-test.mp4")
        require(fixture.isFile)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "driveguard-entry-test-${System.nanoTime()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/DriveGuardTests")
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { out -> fixture.inputStream().use { it.copyTo(out) } }
            val intent = Intent(Intent.ACTION_VIEW).setClass(context, MainActivity::class.java)
                .setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                val rendered = AtomicBoolean()
                val deadline = SystemClock.elapsedRealtime() + 60_000
                while (SystemClock.elapsedRealtime() < deadline && !rendered.get()) {
                    scenario.onActivity { activity ->
                        rendered.set(textPresent(activity.window.decorView))
                    }
                    if (!rendered.get()) SystemClock.sleep(250)
                }
                assertTrue("Replay should show the decoded video analysis", rendered.get())
                scenario.onActivity { activity ->
                    val root = activity.window.decorView
                    val openOverview = checkNotNull(viewWithLabel(root, "3D 개요")) as Button
                    assertTrue(openOverview.isEnabled && openOverview.performClick())
                    assertTrue(viewWithLabel(root, "3D 영상 개요 · 거리 미측정") is WorldSceneView)
                    val showVideo = checkNotNull(viewWithLabel(root, "영상 보기")) as Button
                    assertTrue(showVideo.performClick())
                    assertTrue(viewWithLabel(root, "3D 영상 개요 · 거리 미측정") == null)
                }
            }
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    private fun viewWithLabel(view: View, label: String): View? {
        if (view.isShown && ((view is TextView && view.text == label) || view.contentDescription == label)) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            viewWithLabel(view.getChildAt(index), label)?.let { return it }
        }
        return null
    }

    private fun textPresent(view: View): Boolean {
        if (view is TextView && view.text.toString().startsWith("MP4 시뮬레이션 · 인식")) return true
        if (view !is ViewGroup) return false
        return (0 until view.childCount).any { textPresent(view.getChildAt(it)) }
    }
}
