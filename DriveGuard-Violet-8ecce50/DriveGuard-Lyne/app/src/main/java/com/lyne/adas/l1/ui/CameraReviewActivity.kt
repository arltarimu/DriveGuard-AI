package com.lyne.adas.l1.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.clickable
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.lyne.adas.l1.camera.CameraController
import com.lyne.adas.l1.camera.CurveReviewFrameAnalyzer
import com.lyne.adas.l1.camera.LiveCurveAnalyzer
import com.lyne.adas.l1.replay.VerifiedReplayModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.lyne.adas.l1.perf.ThermalManager
import com.lyne.adas.l1.replay.ReplayActivity
import com.lyne.adas.l1.ui.theme.LyneTheme

/** Camera-alignment review build. Only the camera and the shared visualization are started. */
class CameraReviewActivity : ComponentActivity() {
    private val curves = LiveCurveAnalyzer(useLowContrast = true)
    private val analyzer = CurveReviewFrameAnalyzer(curves)
    private lateinit var camera: CameraController
    private lateinit var preview: PreviewView
    private lateinit var thermal: ThermalManager
    private var status by mutableStateOf("카메라 검토를 시작하려면 권한을 허용하세요.")
    private var ready by mutableStateOf(false)
    private var requestedCamera by mutableStateOf(false)
    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else status = "카메라 권한이 필요합니다. MP4 검토는 열 수 있습니다."
    }

    private var modelLabel by mutableStateOf("객체 모델 선택")
    private var loadGeneration = 0
    private val pickModel = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val generation = ++loadGeneration
            curves.useModel(null)
            modelLabel = "모델 확인 중"
            lifecycleScope.launch {
                val selected = withContext(Dispatchers.IO) {
                    runCatching {
                        requireNotNull(contentResolver.openInputStream(uri)).use {
                            VerifiedReplayModel.read(it) {}
                        }
                    }.getOrNull()
                }
                if (generation == loadGeneration) {
                    curves.useModel(selected)
                    modelLabel = selected?.let { "${it.spec.inputPixels}px 해제" } ?: "모델 오류 · 재선택"
                }
            }
        }
    }

    override fun onPause() {
        curves.invalidate()
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        camera = CameraController(this, this)
        thermal = ThermalManager(this)
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        setContent {
            LyneTheme(night = true) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AndroidView({ preview }, modifier = Modifier.fillMaxSize())
                    HudOverlay(null, 4f / 3f, palette(), Modifier.fillMaxSize(),
                        curvePreview = preview, readLiveCurve = { curves.latest }, allowLiveCurve = ready)
                    var controls by remember(ready) { mutableStateOf(!ready) }
                    BackHandler(ready && controls) { controls=false }
                    if (ready) Box(Modifier.fillMaxSize().clickable(
                        onClickLabel=if (controls) "메뉴 숨기기" else "메뉴 표시"
                    ) { controls=!controls })
                    Column(Modifier.safeDrawingPadding().padding(12.dp)
                        .background(Color(0xDD10212A)).padding(12.dp)) {
                        if (controls) Text("카메라 차선 검토", color = Color.White)
                        Text(status, color = Color(0xFFAFC5CD))
                    }
                    if (controls) Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!requestedCamera) {
                            LyneButton("카메라 켜기", {
                                if (ContextCompat.checkSelfPermission(this@CameraReviewActivity, Manifest.permission.CAMERA)
                                    == PackageManager.PERMISSION_GRANTED) startCamera()
                                else requestCamera.launch(Manifest.permission.CAMERA)
                            })
                        }
                        LyneButton(modelLabel, {
                            if (modelLabel.endsWith("해제")) {
                                loadGeneration++
                                curves.useModel(null)
                                modelLabel = "객체 모델 선택"
                            } else pickModel.launch(arrayOf("*/*"))
                        })
                        LyneButton("MP4 열기", { startActivity(Intent(this@CameraReviewActivity, ReplayActivity::class.java)) })
                    }
                }
            }
        }
    }

    private fun startCamera() {
        requestedCamera = true
        status = "카메라 연결 중"
        thermal.start { severity, _ -> curves.setThermalStatus(severity) }
        camera.start(preview, analyzer,
            onReady = { ready = true; status = "차선 후보 · 주행 경고 꺼짐" },
            onError = {
                ready = false
                requestedCamera = false
                thermal.stop()
                status = "후면 카메라를 열 수 없습니다."
            },
        )
    }

    override fun onDestroy() {
        thermal.stop()
        camera.shutdown()
        analyzer.close()
        curves.close()
        super.onDestroy()
    }
}
