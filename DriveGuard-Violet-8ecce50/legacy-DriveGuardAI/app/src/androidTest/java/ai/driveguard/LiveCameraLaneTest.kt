package ai.driveguard

import android.Manifest
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.driveguard.core.LaneStatus
import ai.driveguard.core.Visibility
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiveCameraLaneTest {
    @Test fun cameraReportsLaneReviewResultOrHoldAfterOptIn() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val expectRecovery = InstrumentationRegistry.getArguments().getString("expectCameraRecovery") == "true"
        val prefs = context.getSharedPreferences(MainActivity::class.java.simpleName, 0)
        val original = prefs.all["cameraLaneReview"] as? Boolean
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        prefs.edit().putBoolean("cameraLaneReview", false).commit()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val ui = RecordingDialogUi(instrumentation.uiAutomation)
                ui.click("설정")
                ui.click("카메라 차선 켜기")
                val toggleDeadline = SystemClock.elapsedRealtime() + 20_000
                while (!prefs.getBoolean("cameraLaneReview", false) && SystemClock.elapsedRealtime() < toggleDeadline) {
                    SystemClock.sleep(150)
                }
                assertTrue("Camera lane preference was enabled", prefs.getBoolean("cameraLaneReview", false))
                ui.click("카메라")
                var note: String? = null
                var reducedUseCasesAt: Long? = null
                val deadline = SystemClock.elapsedRealtime() + 125_000
                while (note == null && SystemClock.elapsedRealtime() < deadline) {
                    scenario.onActivity {
                        val state = labels(it.window.decorView).filter { view -> view.isShown }.map { view ->
                            view.text.toString()
                        }.toList()
                        if (state.any { text -> text == "녹화 시작 시 녹화 전용 모드로 전환" } &&
                            reducedUseCasesAt == null) {
                            reducedUseCasesAt = SystemClock.elapsedRealtime()
                        }
                        val fallbackSettled = reducedUseCasesAt?.let { SystemClock.elapsedRealtime() - it >= 25_000 }
                        if ((!expectRecovery || fallbackSettled == true) &&
                            state.any { text -> text == "카메라 프레임 없음 · 판단 불가" ||
                                text == "카메라 분석 지연 · 판단 불가" }) {
                            note = state.firstOrNull { text -> text == "실시간 차선 보류 · 카메라 프레임 없음" ||
                                text == "실시간 차선 보류 · 카메라 분석 지연" }
                        } else if (state.any { text -> text.startsWith("후면 카메라 ·") }) {
                            note = state.firstOrNull { text ->
                                text.startsWith("모델 ") && (text.contains("차선 보류") ||
                                    text.contains("차선 판단 불가") || text.contains("차선 경계 후보"))
                            }
                        }
                    }
                    if (note == null) SystemClock.sleep(250)
                }
                val observed = checkNotNull(note) { "Camera did not report lane analysis or a hold reason." }
                if (expectRecovery) assertTrue("Analysis-only fallback was shown", reducedUseCasesAt != null)
                instrumentation.sendStatus(0, android.os.Bundle().apply {
                    putString("live_lane_status", observed)
                    putString("camera_analysis_only", (reducedUseCasesAt != null).toString())
                })
            }
        } finally {
            val editor = prefs.edit()
            if (original == null) editor.remove("cameraLaneReview") else editor.putBoolean("cameraLaneReview", original)
            editor.commit()
        }
    }

    @Test fun freshRoadFramesUseSameLaneSamplerAsLiveCamera() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val video = File(context.filesDir, "road-test.mp4")
        require(video.isFile)
        val sampler = LaneSampler()
        ReplaySource(context, Uri.fromFile(video)).use { replay ->
            val results = (1..3).map { second ->
                val frame = replay.frame(replay.nearest(second * 1_000_000L))
                try {
                    assertEquals(LaneStatus.STALE_FRAME,
                        sampler.reviewLive(frame, Visibility.NORMAL, false, 1_000, 1_450).status)
                    sampler.reviewLive(frame, Visibility.NORMAL, false, 1_000, 1_100)
                } finally {
                    frame.recycle()
                }
            }
            assertTrue(results.toString(), results.any { it.status == LaneStatus.BOUNDARIES_OBSERVED })
        }
    }

    private fun labels(view: View): Sequence<TextView> = sequence {
        if (view is TextView) yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(labels(view.getChildAt(index)))
    }
}
