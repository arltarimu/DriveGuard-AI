package ai.driveguard

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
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

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
class PublicRoadReplayTest {
    @Test fun yellowLineRoad() = replay("yellow")
    @Test fun changingLightRoad() = replay("challenge")
    @Test fun curvedRoad() = replay("curves")

    private fun replay(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val fixture = File(context.filesDir, "public-road-$name.mp4")
        require(fixture.isFile) { "Stage public-road-$name.mp4 before running this review." }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "driveguard-$name-${System.nanoTime()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/DriveGuardTests")
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { out -> fixture.inputStream().use { it.copyTo(out) } }
            val intent = Intent(Intent.ACTION_VIEW).setClass(context, MainActivity::class.java)
                .setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ActivityScenario.launch<MainActivity>(intent).use { activity ->
                for (frame in 1..3) {
                    val result = awaitFrame(activity, frame)
                    activity.onActivity { screen ->
                        val video = views(screen.window.decorView).filterIsInstance<FrameCanvas>().single()
                        val content = screen.findViewById<View>(android.R.id.content)
                        assertTrue("Video canvas must fill the app content", video.width == content.width &&
                            video.height == content.height && video.width > video.height)
                    }
                    instrumentation.sendStatus(0, Bundle().apply {
                        putString("driveguard_public_road", "$name $result")
                    })
                    if (name == "curves" && frame == 3 &&
                        InstrumentationRegistry.getArguments().getString("captureRoadUi") == "true") {
                        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
                        try {
                            File(context.cacheDir, "road-ui-screen.png").outputStream().use {
                                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                            }
                        } finally {
                            image.recycle()
                        }
                    }
                    if (frame != 3) activity.onActivity { screen ->
                        val next = views(screen.window.decorView).filterIsInstance<Button>()
                            .first { it.text == "다음 프레임" && it.isShown }
                        assertTrue(next.performClick())
                    }
                }
            }
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    private fun awaitFrame(activity: ActivityScenario<MainActivity>, frame: Int): String {
        val deadline = SystemClock.elapsedRealtime() + 60_000
        while (SystemClock.elapsedRealtime() < deadline) {
            var result: String? = null
            activity.onActivity { screen ->
                val strings = views(screen.window.decorView).filterIsInstance<TextView>()
                    .filter { it.isShown }.map { it.text.toString() }.toList()
                val clock = strings.firstOrNull { it.startsWith("$frame / ") }
                val state = strings.firstOrNull { it.startsWith("MP4 시뮬레이션 ·") }
                val detail = strings.firstOrNull { it.startsWith("모델 ") }
                if (clock != null && state != null && detail != null) result = "$clock | $state | $detail"
            }
            result?.let { return it }
            SystemClock.sleep(200)
        }
        error("The production replay UI did not render frame $frame.")
    }

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(views(view.getChildAt(index)))
    }
}
