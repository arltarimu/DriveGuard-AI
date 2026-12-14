package ai.driveguard

import android.Manifest
import android.app.UiAutomation
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class UsbRecordingTest {
    @Test fun systemUsbPowerStartsAndStopsCameraScreenRecording() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue(Build.FINGERPRINT.contains("generic") || Build.MODEL.contains("sdk_gphone"))
        val ui = instrumentation.uiAutomation
        val prefs = context.getSharedPreferences(MainActivity::class.java.simpleName, 0)
        val existing = prefs.all["usbRecording"] as? Boolean
        val recordings = File(context.filesDir, "recordings")
        val before = recordings.list().orEmpty().toSet()
        ui.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        prefs.edit().putBoolean("usbRecording", true).commit()
        try {
            shell(ui, "dumpsys battery unplug")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var initialLabels: List<String>
                scenario.onActivity {
                    initialLabels = texts(it.window.decorView).map { view -> view.text.toString() }.toList()
                    val button = texts(it.window.decorView).filterIsInstance<Button>()
                        .first { view -> view.text == "카메라" && view.isShown }
                    assertTrue(button.performClick())
                }
                assertTrue(initialLabels.none { it.startsWith("USB 자동 녹화") })
                await(scenario, "camera recording button") { views ->
                    views.filterIsInstance<Button>().any { it.text == "녹화 시작" && it.isEnabled }
                }
                shell(ui, "dumpsys battery set usb 1")
                await(scenario, "USB-started recording and encoded video data") { views ->
                    views.any { it.text.startsWith("USB 자동 녹화") } &&
                        recordings.listFiles().orEmpty().any { it.name !in before && it.length() > 1024 }
                }
                shell(ui, "dumpsys battery unplug")
                await(scenario, "finalized video after USB unplug") { views ->
                    views.filterIsInstance<Button>().any { it.text == "녹화 시작" && it.isEnabled } &&
                        recordings.listFiles().orEmpty().any {
                            it.name !in before && !it.name.endsWith(".pending.mp4") && it.length() > 1024
                        }
                }
            }
        } finally {
            shell(ui, "dumpsys battery reset")
            val edit = prefs.edit()
            if (existing == null) edit.remove("usbRecording") else edit.putBoolean("usbRecording", existing)
            edit.commit()
        }
    }

    private fun shell(ui: UiAutomation, cmd: String) {
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(cmd)).use { it.readBytes() }
    }

    private fun await(
        scenario: ActivityScenario<MainActivity>, description: String, check: (List<TextView>) -> Boolean,
    ) {
        val deadline = SystemClock.elapsedRealtime() + 120_000
        while (SystemClock.elapsedRealtime() < deadline) {
            var reached = false
            scenario.onActivity { reached = check(texts(it.window.decorView).filter(TextView::isShown).toList()) }
            if (reached) return
            SystemClock.sleep(200)
        }
        error("Timed out waiting for $description")
    }

    private fun texts(view: View): Sequence<TextView> = sequence {
        if (view is TextView) yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(texts(view.getChildAt(index)))
    }
}
