package ai.driveguard

import android.Manifest
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DriveHudTest {
    @Test fun drivingHudKeepsRecordingVisibleAndPlacesSecondaryActionsInMenu() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext.packageName
        instrumentation.uiAutomation.grantRuntimePermission(target, Manifest.permission.CAMERA)
        val ui = RecordingDialogUi(instrumentation.uiAutomation)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ui.click("카메라")
            ui.awaitNode("GPS 속도 없음")
            scenario.onActivity { activity ->
                val root = activity.findViewById<View>(android.R.id.content)
                val visible = views(root).filter { it.isShown }.toList()
                val canvas = visible.filterIsInstance<FrameCanvas>().single()
                assertTrue(canvas.width == root.width && canvas.height == root.height)
                val labels = visible.filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue("녹화 시작" in labels && "현재 구간 보호" in labels)
                assertFalse(listOf("설정", "녹화 목록", "MP4 열기", "로그 내보내기").any(labels::contains))
            }
            ui.click("메뉴")
            ui.awaitNode("녹화 목록")
            ui.awaitNode("MP4 열기")
        }
    }

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(views(view.getChildAt(index)))
    }
}
