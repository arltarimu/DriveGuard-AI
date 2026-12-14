package ai.driveguard

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import ai.driveguard.core.CameraInputRecovery
import ai.driveguard.core.ImpactDetector
import ai.driveguard.core.LaneDisplayTracker
import ai.driveguard.core.LaneReview
import ai.driveguard.core.LaneStatus
import ai.driveguard.core.LiveLaneGate
import ai.driveguard.core.Perception
import ai.driveguard.core.RecordingStore
import ai.driveguard.core.RoadObservation
import ai.driveguard.core.evaluateFreeze
import ai.driveguard.core.UsbRecordingAutomation
import ai.driveguard.core.WorldFrame
import ai.driveguard.core.WorldSource
import ai.driveguard.core.Visibility
import ai.driveguard.core.LightingReason
import ai.driveguard.core.Preprocessing
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private enum class Mode { IDLE, REPLAY, CAMERA }
    private data class FrameAnalysis(val inference: Inference, val world: WorldFrame)
    private class CameraAnalysis(val useCase: ImageAnalysis) {
        @Volatile var lastInputMs = SystemClock.elapsedRealtime()
        @Volatile var processing = false
    }
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val perception = Perception()
    private val laneSampler = LaneSampler()
    private val laneDisplayTracker = LaneDisplayTracker()
    private var detector: FrameDetector? = null
    private var source: ReplaySource? = null
    private var log: SessionLog? = null
    private lateinit var sensors: PhoneSensors
    private val impactDetector = ImpactDetector()
    private val usbRecording = UsbRecordingAutomation()
    private var usbRecordingEnabled = false
    private var observingUsbPower = false
    private val usbPower = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = handleUsbPower(intent)
    }
    private lateinit var impactJournal: ImpactJournal
    private var recordingWasActive = false
    private val recoveryWorker = Executors.newSingleThreadExecutor()
    private var recoveringRecording = false
    private var impactProtection = false
    @Volatile private var roadObservation: RoadObservation? = null
    private var impactExport: ByteArray? = null
    private var voice: VisibilityVoice? = null
    private var voiceUnavailable = false
    private var provider: ProcessCameraProvider? = null
    private lateinit var recordingStore: RecordingStore
    private lateinit var dashcam: DashcamRecorder
    private var cameraReady = false
    private var videoBound = false
    private var cameraAnalysisActive = false
    private var recordingExport: File? = null
    private var backupSelection: Pair<List<RecordingStore.Segment>, ByteArray?>? = null
    private var mode = Mode.IDLE
    @Volatile private var generation = 0
    @Volatile private var threshold = 0.45f
    @Volatile private var review = false
    @Volatile private var laneReview = true
    @Volatile private var cameraLaneReview = false
    @Volatile private var lowLightGamma = false
    @Volatile private var cameraIntervalUs = 180_000L
    @Volatile private var cameraAnalysis: CameraAnalysis? = null
    private var lastCameraReceivedMs = 0L
    private var currentFrame = 0
    private var frameCount = 0
    private var pendingJump: Int? = null
    private var play = false
    private var playAnchorMs = 0L
    private var playAnchorUs = 0L
    private var currentTimeUs = 0L
    private var busy = false
    private var speed = 1.0
    private var exportFile: File? = null
    private lateinit var frameView: FrameCanvas
    private lateinit var worldView: WorldSceneView
    private lateinit var worldButton: Button
    private var worldRequested = false
    private var worldAllowed = false
    private lateinit var placeholder: TextView
    private lateinit var state: TextView
    private lateinit var support: TextView
    private lateinit var clock: TextView
    private lateinit var speedReadout: TextView
    private lateinit var inputToolbar: LinearLayout
    private lateinit var driveToolbar: LinearLayout
    private lateinit var libraryControls: LinearLayout
    private lateinit var recordControls: LinearLayout
    private lateinit var recordButton: Button
    private lateinit var protectButton: Button
    private lateinit var recordStatus: TextView
    private lateinit var roadCondition: TextView
    private lateinit var replayControls: LinearLayout
    private lateinit var playButton: Button
    private lateinit var speedButton: Button
    private lateinit var seek: SeekBar

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openReplay(uri)
    }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openCamera() else state.text = "카메라 권한이 필요합니다"
    }
    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { if (mode == Mode.CAMERA) startSensors() }
    private val exportPicker = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/x-ndjson")
    ) { uri ->
        val file = exportFile
        exportFile = null
        if (uri != null && file != null) worker.execute {
            try {
                if (log?.file == file) log?.flush()
                contentResolver.openOutputStream(uri, "wt")!!.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                }
                ui.post { support.text = "분석 로그를 저장했습니다" }
            } catch (_: Exception) {
                ui.post { support.text = "분석 로그를 저장할 수 없습니다" }
            }
        }
    }

    private val recordingPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        val file = recordingExport
        recordingExport = null
        if (uri != null && file != null) worker.execute {
            val message = try {
                file.inputStream().use { input ->
                    val output = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No export destination")
                    output.use { input.copyTo(it) }
                }
                "녹화 영상을 내보냈습니다"
            } catch (error: IOException) {
                "녹화 영상을 내보낼 수 없습니다"
            } catch (error: SecurityException) {
                "내보내기 파일에 접근할 수 없습니다"
            }
            ui.post { support.text = message }
        }
    }

    private val autoBackupPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        if (uri.authority != BackupJob.LOCAL_AUTHORITY) {
            support.text = "기기 저장소의 폴더를 선택하세요"
            return@registerForActivityResult
        }
        try {
            contentResolver.takePersistableUriPermission(uri, BackupJob.GRANT_FLAGS)
            BackupJob.configure(this, uri)
            support.text = "자동 백업 폴더를 설정했습니다"
        } catch (_: SecurityException) {
            support.text = "자동 백업 폴더에 쓸 수 없습니다"
        }
    }

    private val backupPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val selection = backupSelection
        backupSelection = null
        if (uri != null && selection != null) worker.execute {
            val (segments, events) = selection
            val message = try {
                val output = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No backup destination")
                output.use { RecordingBackup.write(it, segments, events) }
                "녹화 백업 ZIP을 저장했습니다"
            } catch (_: IOException) {
                "녹화 백업을 완료하지 못했습니다"
            } catch (_: SecurityException) {
                "백업 저장 위치에 접근할 수 없습니다"
            }
            ui.post { support.text = message }
        }
    }

    private val impactPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val payload = impactExport
        impactExport = null
        if (uri != null && payload != null) worker.execute {
            val message = try {
                val output = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No export destination")
                output.use { it.write(payload) }
                "충격 후보 기록을 저장했습니다"
            } catch (_: IOException) {
                "충격 후보 기록을 저장할 수 없습니다"
            } catch (_: SecurityException) {
                "내보내기 파일에 접근할 수 없습니다"
            }
            ui.post { support.text = message }
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            val current = cameraAnalysis
            val now = SystemClock.elapsedRealtime()
            if (mode == Mode.CAMERA && cameraAnalysisActive && current != null &&
                CameraInputRecovery.shouldReduceUseCases(videoBound, dashcam.status.activeFile != null,
                    current.processing, lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
                    current.lastInputMs, now)) {
                reopenAnalysisOnly(current)
            } else if (mode == Mode.CAMERA && cameraAnalysisActive && now - lastCameraReceivedMs > 2_500) {
                val reason = if (current?.processing == true) "카메라 분석 지연" else "카메라 프레임 없음"
                state.text = "$reason · 판단 불가"
                if (cameraLaneReview) support.text = "실시간 차선 보류 · $reason"
                frameView.show(null, null)
                placeholder.visibility = View.VISIBLE
            }
            if (mode == Mode.CAMERA && impactProtection &&
                dashcam.status.phase == DashcamRecorder.Phase.RECORDING) updateRecordingStatus(dashcam.status)
            if (mode == Mode.CAMERA && roadObservation != null) updateRoadCondition()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prefs = getPreferences(MODE_PRIVATE)
        threshold = prefs.getFloat("threshold", 0.45f)
        review = prefs.getBoolean("review", false)
        laneReview = prefs.getBoolean("laneReview", true)
        cameraLaneReview = prefs.getBoolean("cameraLaneReview", true)
        lowLightGamma = prefs.getBoolean("lowLightGamma", false)
        impactProtection = prefs.getBoolean("impactProtection", false)
        usbRecordingEnabled = prefs.getBoolean("usbRecording", false)
        roadObservation = decodeRoadObservation(prefs.getString("roadObservation", null))
        impactJournal = ImpactJournal.local(this)
        sensors = PhoneSensors(this, ::onAcceleration)
        recordingStore = RecordingStore(File(filesDir, "recordings"), 512L * 1024 * 1024, 32L * 1024 * 1024)
        dashcam = DashcamRecorder(this, recordingStore, ::updateRecordingStatus, impacts = impactJournal)
        buildUi()
        if (savedInstanceState == null) openExternalVideo(intent)
        ui.post(watchdog)
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xff0d141d.toInt())
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val preview = FrameLayout(this)
        frameView = FrameCanvas(this)
        preview.addView(frameView, FrameLayout.LayoutParams(-1, -1))
        worldView = WorldSceneView(this).apply {
            visibility = View.GONE
            contentDescription = "3D 영상 개요 · 거리 미측정"
        }
        preview.addView(worldView, FrameLayout.LayoutParams(-1, -1))
        placeholder = label("MP4 영상을 열거나 후면 카메라를 연결하세요", 15, 0xffa8bbcb.toInt()).apply {
            gravity = Gravity.CENTER
        }
        preview.addView(placeholder, FrameLayout.LayoutParams(-1, -1))
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        root.addView(DriveHudScrim(this), FrameLayout.LayoutParams(-1, -1))

        val overlay = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        ViewCompat.setOnApplyWindowInsetsListener(overlay) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left + dp(15), bars.top + dp(9), bars.right + dp(15), bars.bottom + dp(9))
            insets
        }
        inputToolbar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = label("DriveGuard AI", 17, 0xffeaf4fb.toInt()).apply {
            setTypeface(typeface, Typeface.BOLD)
            setShadowLayer(dp(5).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
        }
        inputToolbar.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        inputToolbar.addView(button("MP4 열기", ::pickVideo))
        inputToolbar.addView(button("카메라", ::selectCamera))
        inputToolbar.addView(button("설정", ::showSettings))
        overlay.addView(inputToolbar)

        driveToolbar = LinearLayout(this).apply {
            gravity = Gravity.TOP
            visibility = View.GONE
        }
        val speedPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = panel(0xbd0b1b26.toInt())
            setPadding(dp(16), dp(3), dp(16), dp(8))
            minimumWidth = dp(88)
            ViewCompat.setAccessibilityHeading(this, true)
        }
        speedReadout = label("—", 38, Color.WHITE).apply {
            includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
        }
        speedPanel.addView(speedReadout)
        speedPanel.addView(label("GPS · km/h", 10, 0xffb1c6d2.toInt()))
        driveToolbar.addView(speedPanel)
        driveToolbar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        recordStatus = label("녹화 대기", 12, 0xffd4e4eb.toInt()).apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
            maxWidth = dp(205)
            background = panel(0xc10b1b26.toInt())
        }
        driveToolbar.addView(recordStatus, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
        val driveMenu = button("메뉴") { }
        driveMenu.setOnClickListener { showDriveMenu(driveMenu) }
        driveToolbar.addView(driveMenu)
        overlay.addView(driveToolbar)
        overlay.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        replayControls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        playButton = button("재생") { if (play) pause() else playReplay() }
        replayControls.addView(playButton)
        replayControls.addView(button("이전 프레임") { step(-1) })
        replayControls.addView(button("다음 프레임") { step(1) })
        worldButton = button("3D 개요") {
            worldRequested = !worldRequested
            updateWorldVisibility()
        }.apply { isEnabled = false }
        replayControls.addView(worldButton)
        seek = SeekBar(this).apply {
            contentDescription = "영상 위치"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(seekBar: SeekBar) = pause()
                override fun onProgressChanged(seekBar: SeekBar, value: Int, fromUser: Boolean) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = jump(seekBar.progress)
            })
        }
        replayControls.addView(seek, LinearLayout.LayoutParams(0, -2, 1f))
        speedButton = button("1×") {
            speed = when (speed) { 0.5 -> 1.0; 1.0 -> 2.0; else -> 0.5 }
            speedButton.text = when (speed) { 0.5 -> "0.5×"; 2.0 -> "2×"; else -> "1×" }
            if (play) anchor()
        }
        replayControls.addView(speedButton)
        overlay.addView(replayControls)

        recordControls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        recordButton = button("녹화 시작") { toggleRecording() }
        recordControls.addView(recordButton)
        protectButton = button("현재 구간 보호") { dashcam.protectCurrent() }
        recordControls.addView(protectButton)
        val footer = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panel(0xc40d1a23.toInt())
            setPadding(dp(9), dp(5), dp(9), dp(5))
        }
        state = label("입력 대기 · 실험용 운전자 보조", 14, 0xffeaf4fb.toInt())
        support = label("영상과 분석 결과는 기기에서 처리합니다", 12, 0xffa8bbcb.toInt())
        clock = label("", 12, 0xff9fe5d9.toInt()).apply { visibility = View.GONE }
        info.addView(state)
        info.addView(support)
        roadCondition = label("", 12, 0xffffbd69.toInt()).apply { visibility = View.GONE }
        info.addView(roadCondition)
        footer.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        footer.addView(clock)
        footer.addView(recordControls)
        libraryControls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(button("로그 내보내기", ::exportAnalysis))
            addView(button("녹화 목록", ::showRecordings))
        }
        footer.addView(libraryControls)
        overlay.addView(footer)
        setContentView(root)
    }

    private fun panel(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(10).toFloat()
    }

    private fun pickVideo() = picker.launch(arrayOf("video/mp4", "video/*"))

    private fun selectCamera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera()
        else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun exportAnalysis() {
        worker.execute {
            val file = log?.file
            ui.post {
                if (file == null) support.text = "내보낼 분석 로그가 없습니다"
                else {
                    exportFile = file
                    exportPicker.launch("driveguard-analysis.ndjson")
                }
            }
        }
    }

    private fun showDriveMenu(anchor: View) {
        val actions = listOf<Pair<String, () -> Unit>>(
            "설정" to ::showSettings, "녹화 목록" to ::showRecordings, "MP4 열기" to ::pickVideo,
            "로그 내보내기" to ::exportAnalysis, "카메라 다시 연결" to ::selectCamera,
        )
        PopupMenu(this, anchor, Gravity.END).apply {
            actions.forEachIndexed { index, (title, _) -> menu.add(0, index, index, title) }
            setOnMenuItemClickListener { item ->
                actions[item.itemId].second()
                true
            }
        }.show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openExternalVideo(intent)
    }

    private fun openExternalVideo(intent: Intent) {
        if (intent.type?.startsWith("video/") != true) return
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (uri?.scheme == "content") openReplay(uri)
    }

    private fun openReplay(uri: Uri) {
        val token = changeInput(Mode.REPLAY, "MP4 프레임 확인 중", "시뮬레이션 · 영상 시간 기준")
        busy = true
        worker.execute {
            try {
                val replay = ReplaySource(this, uri)
                source = replay
                openLog("replay")
                ui.post {
                    if (token != generation) return@post
                    frameCount = replay.frames
                    seek.max = frameCount - 1
                    busy = false
                    renderReplay(0)
                }
            } catch (error: Exception) {
                ui.post { if (token == generation) fail("MP4 읽기 실패", error) }
            }
        }
    }

    private fun renderReplay(index: Int? = null, resetTracking: Boolean = false) {
        if (busy || mode != Mode.REPLAY) return
        busy = true
        val token = generation
        val desiredUs = playAnchorUs +
            ((SystemClock.elapsedRealtime() - playAnchorMs) * 1000.0 * speed).toLong()
        val lastIndex = currentFrame
        worker.execute {
            try {
                val replay = checkNotNull(source)
                val target = index ?: replay.nearest(desiredUs)
                if (resetTracking || target < lastIndex || target - lastIndex > 20) perception.reset()
                if (index == null && target == lastIndex) {
                    ui.post {
                        if (token != generation) return@post
                        busy = false
                        if (!applyPendingJump() && play) {
                            ui.postDelayed({ if (indexToken(token)) renderReplay() }, 65)
                        }
                    }
                    return@execute
                }
                val image = replay.frame(target)
                val result = analyze(image, replay.time(target), target, review)
                ui.post {
                    if (token != generation) return@post
                    busy = false
                    currentFrame = target
                    currentTimeUs = replay.time(target)
                    seek.progress = target
                    present(image, result, "MP4 시뮬레이션")
                    clock.text = "%d / %d   ·   %.2f초".format(target + 1, frameCount, currentTimeUs / 1e6)
                    if (target >= frameCount - 1) pause()
                    if (!applyPendingJump() && play) {
                        ui.postDelayed({ if (indexToken(token)) renderReplay() }, 45)
                    }
                }
            } catch (error: Exception) {
                ui.post { if (token == generation) fail("영상 분석 실패", error) }
            } catch (error: LinkageError) {
                ui.post { if (token == generation) fail("AI 실행 환경 오류", error) }
            }
        }
    }

    private fun openCamera() {
        val token = changeInput(Mode.CAMERA, "카메라 연결 중", "후면 기본 카메라 · 객체 인식")
        lastCameraReceivedMs = SystemClock.elapsedRealtime()
        startSensors()
        configureVoice()
        worker.execute { openLog("camera") }
        val available = ProcessCameraProvider.getInstance(this)
        available.addListener({
            if (token != generation) return@addListener
            try {
                provider = available.get()
                val combined = createCameraAnalysis(token, ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                val cameraProvider = checkNotNull(provider)
                try {
                    val video = createVideoCapture()
                    cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, combined.useCase, video)
                    videoBound = true
                    dashcam.attach(video)
                } catch (error: RuntimeException) {
                    android.util.Log.w("DriveGuard", "Combined camera use cases unavailable", error)
                    bindAnalysisOnly(cameraProvider, token)
                }
                cameraAnalysisActive = true
                cameraReady = true
                updateRecordingStatus(dashcam.status)
                if (!videoBound && dashcam.status.activeFile == null) {
                    recordStatus.text = "녹화 시작 시 녹화 전용 모드로 전환"
                }
                maybeStartUsbRecording()
            } catch (error: Exception) {
                fail("후면 카메라 연결 실패", error)
            }
        }, mainExecutor)
    }

    private fun createCameraAnalysis(token: Int, imageFormat: Int): CameraAnalysis {
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(imageFormat)
            .build()
        val session = CameraAnalysis(analysis)
        cameraAnalysis?.useCase?.clearAnalyzer()
        cameraAnalysis = session
        var lastSourceUs = Long.MIN_VALUE
        analysis.setAnalyzer(worker) { image ->
            try {
                if (token != generation || cameraAnalysis !== session) return@setAnalyzer
                val cameraReceivedMs = SystemClock.elapsedRealtime()
                session.processing = true
                session.lastInputMs = cameraReceivedMs
                val ts = image.imageInfo.timestamp / 1000
                if (lastSourceUs != Long.MIN_VALUE && ts - lastSourceUs < cameraIntervalUs) return@setAnalyzer
                lastSourceUs = ts
                val bitmap = image.toBitmap()
                val rotation = image.imageInfo.rotationDegrees
                val rotated = if (rotation == 0) bitmap else {
                    Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height,
                        Matrix().apply { postRotate(rotation.toFloat()) }, true)
                }
                val result = analyze(rotated, ts, null, false, cameraReceivedMs)
                val finished = SystemClock.elapsedRealtime()
                ui.post {
                    if (token != generation || cameraAnalysis !== session) return@post
                    if (SystemClock.elapsedRealtime() - finished > 750) return@post
                    lastCameraReceivedMs = finished
                    present(rotated, result, "후면 카메라", cameraReceivedMs)
                }
            } catch (error: Exception) {
                ui.post {
                    if (token == generation && cameraAnalysis === session) {
                        disableCameraAnalysis(analysis, "카메라 분석 실패", error)
                    }
                }
            } catch (error: LinkageError) {
                ui.post {
                    if (token == generation && cameraAnalysis === session) {
                        disableCameraAnalysis(analysis, "AI 실행 환경 오류", error)
                    }
                }
            } finally {
                session.processing = false
                image.close()
            }
        }
        return session
    }

    private fun bindAnalysisOnly(cameraProvider: ProcessCameraProvider, token: Int) {
        videoBound = false
        dashcam.attach(null)
        cameraProvider.unbindAll()
        worker.execute { perception.reset() }
        val fallback = createCameraAnalysis(token, ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
        cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, fallback.useCase)
        lastCameraReceivedMs = SystemClock.elapsedRealtime()
    }

    private fun reopenAnalysisOnly(current: CameraAnalysis) {
        val cameraProvider = provider ?: return
        if (cameraAnalysis !== current || dashcam.status.activeFile != null) return
        try {
            android.util.Log.i("DriveGuardCamera", "Combined camera delivered no analysis frames. Rebinding analysis only.")
            bindAnalysisOnly(cameraProvider, generation)
            frameView.show(null, null)
            state.text = "후면 카메라 분석 전용 연결 중"
            support.text = "카메라 프레임 수신을 다시 시도합니다"
            placeholder.visibility = View.VISIBLE
            recordStatus.text = "녹화 시작 시 녹화 전용 모드로 전환"
        } catch (error: RuntimeException) {
            fail("카메라 분석 전용 연결 실패", error)
        }
    }

    private fun createVideoCapture(): VideoCapture<Recorder> {
        val quality = QualitySelector.fromOrderedList(
            listOf(Quality.FHD, Quality.HD, Quality.SD), FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
        )
        return VideoCapture.withOutput(Recorder.Builder().setQualitySelector(quality).build())
    }

    private fun disableCameraAnalysis(analysis: ImageAnalysis, summary: String, error: Throwable) {
        android.util.Log.e("DriveGuard", summary, error)
        if (!cameraAnalysisActive) return
        cameraAnalysisActive = false
        cameraAnalysis = null
        analysis.clearAnalyzer()
        voice?.stop()
        frameView.show(null, null)
        placeholder.text = "차량 영상 분석을 사용할 수 없습니다"
        placeholder.visibility = View.VISIBLE
        state.text = "$summary · 판단 불가"
        support.text = "카메라를 다시 선택하면 분석을 재시도합니다"
    }

    private fun toggleRecording() {
        when (dashcam.status.phase) {
            DashcamRecorder.Phase.STARTING, DashcamRecorder.Phase.RECORDING -> {
                usbRecording.manualControl()
                dashcam.stop()
                return
            }
            DashcamRecorder.Phase.FINALIZING -> return
            else -> Unit
        }
        if (!cameraReady) return
        usbRecording.manualControl()
        startRecording()
    }

    private fun startRecording() {
        if (!videoBound) {
            val cameraProvider = provider ?: return
            try {
                cameraAnalysisActive = false
                cameraAnalysis?.useCase?.clearAnalyzer()
                cameraAnalysis = null
                cameraProvider.unbindAll()
                val video = createVideoCapture()
                cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, video)
                videoBound = true
                dashcam.attach(video)
                frameView.show(null, null)
                placeholder.text = "녹화 전용 모드"
                placeholder.visibility = View.VISIBLE
                state.text = "녹화 전용 · 실시간 화면 분석 제한"
            } catch (error: RuntimeException) {
                fail("녹화 카메라 연결 실패", error)
                return
            }
        }
        impactDetector.reset()
        dashcam.start()
    }

    private fun observeUsbPower() {
        if (!usbRecordingEnabled || observingUsbPower) return
        observingUsbPower = true
        val current = ContextCompat.registerReceiver(this, usbPower, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        if (current != null) handleUsbPower(current)
    }

    private fun stopObservingUsbPower() {
        if (observingUsbPower) unregisterReceiver(usbPower)
        observingUsbPower = false
        usbRecording.reset()
        updateRecordingStatus(dashcam.status)
    }

    private fun handleUsbPower(intent: Intent) {
        if (!observingUsbPower || intent.action != Intent.ACTION_BATTERY_CHANGED) return
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)
        if (plugged < 0) return
        if (usbRecording.powerChanged(plugged and BatteryManager.BATTERY_PLUGGED_USB != 0)) dashcam.stop()
        else maybeStartUsbRecording()
    }

    private fun maybeStartUsbRecording() {
        if (mode != Mode.CAMERA || !cameraReady || !observingUsbPower) return
        if (dashcam.status.phase !in setOf(DashcamRecorder.Phase.IDLE, DashcamRecorder.Phase.ERROR)) return
        if (usbRecording.claimPendingStart()) startRecording()
    }

    private fun onAcceleration(sample: PhoneSensors.Sample) {
        if (mode != Mode.CAMERA || !impactProtection || dashcam.status.phase != DashcamRecorder.Phase.RECORDING) return
        val hit = impactDetector.sample(sample.timeNanos, sample.magnitude, SystemClock.elapsedRealtimeNanos())
        if (hit != null) dashcam.recordImpact(hit)
    }

    private fun updateRecordingStatus(status: DashcamRecorder.Status) {
        val wasActive = recordingWasActive
        recordingWasActive = status.activeFile != null
        if (wasActive && !recordingWasActive) {
            BackupJob.schedule(this)
        }
        val sensorHint = if (mode == Mode.CAMERA && impactProtection &&
            status.phase == DashcamRecorder.Phase.RECORDING) {
            when {
                !sensors.accelerationListening -> " · 충격 센서 없음"
                !sensors.hasFreshAcceleration() -> " · 충격 센서 신호 없음"
                else -> ""
            }
        } else ""
        val usbHint = if (usbRecording.ownsRecording &&
            (status.phase == DashcamRecorder.Phase.STARTING || status.phase == DashcamRecorder.Phase.RECORDING)) {
            "USB 자동 녹화 · "
        } else ""
        recordStatus.text = usbHint + status.message + sensorHint
        recordStatus.setTextColor(when (status.phase) {
            DashcamRecorder.Phase.RECORDING -> 0xffffad9c.toInt()
            DashcamRecorder.Phase.ERROR -> 0xffffca86.toInt()
            else -> 0xffd4e4eb.toInt()
        })
        val running = status.phase == DashcamRecorder.Phase.STARTING ||
            status.phase == DashcamRecorder.Phase.RECORDING
        recordButton.text = if (running) "녹화 정지" else "녹화 시작"
        recordButton.isEnabled = cameraReady && status.phase != DashcamRecorder.Phase.FINALIZING
        protectButton.isEnabled = status.activeFile != null
    }

    private fun showRecordings() {
        val entries = recordingStore.list().filter { it.file.name != dashcam.status.activeFile }
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        val dialog = android.app.AlertDialog.Builder(this).setTitle("녹화 목록")
        if (impactJournal.events().isNotEmpty()) {
            dialog.setNeutralButton("충격 후보 기록") { _, _ -> showImpactEvents() }
        }
        if (entries.isEmpty()) {
            dialog.setMessage("저장된 영상이 없습니다").setPositiveButton("닫기", null).show()
            return
        }
        val names = entries.map { entry ->
            val status = when (entry.state) {
                RecordingStore.State.NORMAL -> "일반"
                RecordingStore.State.PROTECTED -> "보호"
                RecordingStore.State.INCOMPLETE -> "미완료"
            }
            "${date.format(Date(entry.startMillis))} · $status"
        }.toTypedArray()
        if (entries.any { it.state != RecordingStore.State.INCOMPLETE }) {
            dialog.setPositiveButton("백업 ZIP 저장") { _, _ -> openBackupPicker() }
        }
        dialog.setItems(names) { _, index -> showRecordingActions(entries[index]) }
            .setNegativeButton("닫기", null).show()
    }

    private fun showImpactEvents() {
        val events = impactJournal.events()
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
        val names = events.map { event ->
            if (event.timeUtcMs > 0) date.format(Date(event.timeUtcMs)) else "기록 시각 없음"
        }.toTypedArray()
        android.app.AlertDialog.Builder(this).setTitle("충격 후보 기록")
            .setItems(names) { _, index -> showImpactClips(events[index]) }
            .setNeutralButton("충격 기록 내보내기") { _, _ ->
                impactExport = impactJournal.snapshot()
                impactPicker.launch("driveguard-impacts.json")
            }.setNegativeButton("닫기", null).show()
    }

    private fun showImpactClips(event: ImpactJournal.Event) {
        val recordings = recordingStore.list().associateBy { it.id }
        val names = event.clips.map { clip ->
            val recording = recordings[clip.segmentId]
            val status = when {
                recording?.state == RecordingStore.State.PROTECTED -> "보호 영상 재생"
                recording?.state == RecordingStore.State.NORMAL -> "영상 재생"
                clip.state == "EXPECTED" || clip.state == "PENDING" -> "저장 대기"
                clip.state == "INTERRUPTED" -> "저장 중단"
                else -> "영상 없음"
            }
            "${clip.phase.title} · $status"
        }.toTypedArray()
        android.app.AlertDialog.Builder(this).setTitle("충격 후보 영상")
            .setItems(names) { _, index ->
                val clip = event.clips[index]
                val id = clip.segmentId
                if (id != null && recordings[id]?.state in PLAYABLE_STATES) playRecording(id)
                else showImpactClips(event)
            }.setNegativeButton("뒤로") { _, _ -> showImpactEvents() }.show()
    }

    private fun playRecording(id: String) {
        fun openAvailableSegment() {
            val entry = recordingStore.list().firstOrNull { it.id == id && it.state in PLAYABLE_STATES }
            if (entry == null) support.text = "저장 영상이 없거나 아직 완료되지 않았습니다"
            else openReplay(Uri.fromFile(entry.file))
        }
        when (dashcam.status.phase) {
            DashcamRecorder.Phase.STARTING, DashcamRecorder.Phase.RECORDING, DashcamRecorder.Phase.FINALIZING ->
                android.app.AlertDialog.Builder(this).setTitle("저장 영상 재생")
                    .setMessage("현재 녹화를 종료하고 선택한 영상을 열까요?")
                    .setPositiveButton("녹화 종료 후 열기") { _, _ -> openAvailableSegment() }
                    .setNegativeButton("취소", null).show()
            else -> openAvailableSegment()
        }
    }

    private fun openBackupPicker() {
        val segments = recordingStore.list().filter { it.state != RecordingStore.State.INCOMPLETE }
        if (segments.isEmpty()) {
            support.text = "백업할 완료 영상이 없습니다"
            return
        }
        backupSelection = segments to impactJournal.snapshot()
        backupPicker.launch("DriveGuard-recordings-${System.currentTimeMillis()}.zip")
    }

    private fun showRecordingActions(entry: RecordingStore.Segment) {
        val ready = entry.state != RecordingStore.State.INCOMPLETE
        val protection = if (entry.state == RecordingStore.State.PROTECTED) "보호 해제" else "보호"
        val actions = if (ready) arrayOf("영상 재생", "MP4 내보내기", protection, "삭제")
            else arrayOf("미완료 영상 복구", "미완료 파일 삭제")
        android.app.AlertDialog.Builder(this).setTitle("녹화 영상").setItems(actions) { _, action ->
            if (!ready && action == 0) {
                recoverRecording(entry)
            } else if (!ready || action == 3) {
                android.app.AlertDialog.Builder(this).setTitle("녹화 영상 삭제")
                    .setMessage("선택한 영상을 삭제할까요?")
                    .setNegativeButton("취소", null)
                    .setPositiveButton("삭제") { _, _ ->
                        try {
                            recordingStore.delete(entry)
                            support.text = "녹화 영상을 삭제했습니다"
                        } catch (_: IOException) {
                            support.text = "영상이 이미 이동되었거나 삭제할 수 없습니다"
                        }
                    }.show()
            } else if (action == 2) {
                try {
                    recordingStore.setProtected(entry, entry.state != RecordingStore.State.PROTECTED)
                    showRecordings()
                } catch (_: IOException) {
                    support.text = "영상의 보호 상태를 바꿀 수 없습니다"
                }
            } else if (action == 1) {
                recordingExport = entry.file
                recordingPicker.launch("DriveGuard-${entry.id}.mp4")
            } else {
                playRecording(entry.id)
            }
        }.setNegativeButton("닫기", null).show()
    }

    private fun recoverRecording(entry: RecordingStore.Segment) {
        if (dashcam.status.activeFile != null) {
            support.text = "녹화가 끝난 뒤 복구할 수 있습니다"
            return
        }
        if (recoveringRecording) return
        recoveringRecording = true
        support.text = "미완료 영상 검사 중"
        recoveryWorker.execute {
            val verification = RecordingRecovery.inspect(entry.file)
            ui.post {
                recoveringRecording = false
                if (isDestroyed || isFinishing) return@post
                if (!entry.file.isFile || verification?.stillMatches(entry.file) == false ||
                    dashcam.status.activeFile == entry.file.name) {
                    support.text = "복구 대상이 변경되었습니다 · 녹화 목록을 확인하세요"
                } else if (verification == null) {
                    support.text = "영상 복구 불가 · 미완료 파일을 보관합니다"
                } else {
                    try {
                        recordingStore.finish(entry, protect = true)
                        impactJournal.recovered(entry.id)
                        BackupJob.schedule(this)
                        support.text = "영상 복구 완료 · 보호 영상으로 저장"
                    } catch (_: IOException) {
                        support.text = "영상 복구 실패 · 녹화 목록을 확인하세요"
                    }
                }
            }
        }
    }

    private fun analyze(bitmap: Bitmap, timeUs: Long, index: Int?, candidates: Boolean,
                        cameraReceivedMs: Long? = null): FrameAnalysis {
        val model = detector ?: Detector(applicationContext).also { detector = it }
        val result = model.analyze(bitmap, threshold, lowLightGamma)
        val assessment = perception.process(timeUs, result.detections, result.lighting.visibility, candidates)
        val laneStart = System.nanoTime()
        val lane = when {
            cameraReceivedMs != null && cameraLaneReview ->
                laneSampler.reviewLive(bitmap, assessment.visibility, thermalLimited(), cameraReceivedMs,
                    SystemClock.elapsedRealtime())
            index != null && laneReview -> {
                if (assessment.visibility == Visibility.NORMAL) laneSampler.review(bitmap)
                else LaneReview(LaneStatus.VISIBILITY_LIMITED)
            }
            else -> null
        }
        val laneMs = lane?.let { (System.nanoTime() - laneStart) / 1_000_000.0 }
        val world = WorldFrame(timeUs, if (index == null) WorldSource.CAMERA else WorldSource.MP4_REPLAY,
            assessment, lane)
        try {
            val freeze = if (index == null) roadObservation?.let { evaluateFreeze(it, System.currentTimeMillis()) } else null
            log?.record(world, index, result.modelMs, if (index == null) sensors.snapshot() else null,
                laneMs, freeze, result.lighting.reason, result.preprocessing)
        } catch (error: java.io.IOException) {
            runCatching { log?.close() }
            log = null
            ui.post { support.text = "분석 로그 기록 실패 · 저장 공간을 확인하세요" }
        }
        return FrameAnalysis(result, world)
    }

    private fun thermalLimited(): Boolean = android.os.Build.VERSION.SDK_INT >= 29 &&
        getSystemService(PowerManager::class.java).currentThermalStatus >= 3

    private fun present(bitmap: Bitmap, result: FrameAnalysis, sourceLabel: String, cameraReceivedMs: Long? = null) {
        val (inference, world) = result
        val assessment = world.objects
        val constrained = thermalLimited()
        val lane = when {
            cameraReceivedMs == null -> world.lane
            !cameraLaneReview -> null
            else -> LiveLaneGate.hold(assessment.visibility, constrained, cameraReceivedMs,
                SystemClock.elapsedRealtime())?.let { LaneReview(it) } ?: world.lane
        }
        val expiresMs = cameraReceivedMs?.plus(LiveLaneGate.MAX_FRAME_AGE_MS)
        cameraIntervalUs = if (constrained) 400_000 else 180_000
        val displayLane = if (cameraReceivedMs != null && lane != null) {
            laneDisplayTracker.update(lane, cameraReceivedMs)
        } else lane
        frameView.show(bitmap, assessment, displayLane, expiresMs)
        worldAllowed = mode == Mode.REPLAY && !constrained
        worldView.show(if (worldAllowed) world else null)
        updateWorldVisibility()
        placeholder.visibility = View.GONE
        val visibleState = when (assessment.visibility) {
            Visibility.LIMITED -> "$sourceLabel · 시야 제한 · 판단 불가"
            Visibility.LOW_LIGHT -> "$sourceLabel · 저조도 · 판단 제한"
            Visibility.NORMAL -> "$sourceLabel · 인식 ${assessment.tracks.size}개"
        }
        state.text = visibleState
        state.setTextColor(if (assessment.visibility == Visibility.NORMAL) 0xffeaf4fb.toInt() else 0xffffca86.toInt())
        val notes = mutableListOf("모델 ${inference.modelMs.roundToInt()}ms")
        when (inference.lighting.reason) {
            LightingReason.LOW_CONTRAST -> notes += "낮은 대비"
            LightingReason.OVEREXPOSED -> notes += "과다 노출"
            LightingReason.MIXED_CLIPPING -> notes += "밝고 어두운 영역 동시 포화"
            else -> Unit
        }
        if (inference.preprocessing == Preprocessing.GAMMA) notes += "객체 분석용 저조도 보정"
        if (mode == Mode.CAMERA) {
            voice?.update(assessment.visibility)
            if (voiceUnavailable) notes += "오프라인 한국어 음성 없음"
            val gps = sensors.snapshot().location
            val speedLabel = if (gps?.hasSpeed() == true) "${(gps.speed * 3.6).roundToInt()}" else "—"
            speedReadout.text = speedLabel
            speedReadout.contentDescription = if (gps?.hasSpeed() == true) "GPS $speedLabel km/h" else "GPS 속도 없음"
        }
        val laneNote = lane?.let { when (it.status) {
            LaneStatus.BOUNDARIES_OBSERVED -> "좌우 차선 경계 후보"
            LaneStatus.INSUFFICIENT_EVIDENCE -> "차선 판단 불가 · 표식 부족"
            LaneStatus.INCONSISTENT_GEOMETRY -> "차선 판단 불가 · 경계 불일치"
            LaneStatus.VISIBILITY_LIMITED -> "차선 판단 불가 · 시야 제한"
            LaneStatus.THERMAL_LIMITED -> "실시간 차선 보류 · 과열 대응"
            LaneStatus.STALE_FRAME -> "실시간 차선 보류 · 프레임 지연"
        } }
        if (constrained) notes += "발열 대응"
        if (assessment.candidates.isNotEmpty()) notes += "검토 후보 ${assessment.candidates.size}개"
        val shown = (notes + listOfNotNull(laneNote)).joinToString(" · ")
        support.text = shown
        if (expiresMs != null) {
            val token = generation
            val renderedAt = lastCameraReceivedMs
            ui.postDelayed({
                if (generation == token && lastCameraReceivedMs == renderedAt) {
                    if (assessment.visibility == Visibility.NORMAL && state.text.toString() == visibleState) {
                        state.text = "$sourceLabel · 최신 관측 대기"
                    }
                    if (cameraLaneReview && (lane?.left != null || lane?.right != null) &&
                        support.text.toString() == shown) {
                        support.text = (notes + "실시간 차선 보류 · 프레임 지연").joinToString(" · ")
                    }
                }
            }, (expiresMs - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
    }

    private fun updateWorldVisibility() {
        val visible = worldAllowed && worldRequested
        worldView.visibility = if (visible) View.VISIBLE else View.GONE
        frameView.visibility = if (visible) View.INVISIBLE else View.VISIBLE
        worldButton.isEnabled = worldAllowed
        worldButton.text = if (visible) "영상 보기" else "3D 개요"
    }

    private fun changeInput(next: Mode, status: String, detail: String): Int {
        generation++
        mode = next
        laneDisplayTracker.reset()
        applySystemBars()
        worldRequested = false
        worldAllowed = false
        worldView.show(null)
        updateWorldVisibility()
        updateRoadCondition()
        pause()
        cameraReady = false
        videoBound = false
        cameraAnalysisActive = false
        cameraAnalysis?.useCase?.clearAnalyzer()
        cameraAnalysis = null
        usbRecording.leaveCamera()
        dashcam.attach(null)
        provider?.unbindAll()
        sensors.stop()
        voice?.stop()
        busy = false
        currentFrame = 0
        currentTimeUs = 0
        frameCount = 0
        pendingJump = null
        frameView.show(null, null)
        placeholder.text = "MP4 영상을 열거나 후면 카메라를 연결하세요"
        placeholder.visibility = View.VISIBLE
        val driving = next == Mode.CAMERA
        recordControls.visibility = if (driving) View.VISIBLE else View.GONE
        driveToolbar.visibility = recordControls.visibility
        inputToolbar.visibility = if (driving) View.GONE else View.VISIBLE
        libraryControls.visibility = inputToolbar.visibility
        speedReadout.text = "—"
        speedReadout.contentDescription = "GPS 속도 없음"
        updateRecordingStatus(dashcam.status)
        state.text = status
        state.setTextColor(0xffeaf4fb.toInt())
        support.text = detail
        clock.text = ""
        clock.visibility = if (next == Mode.REPLAY) View.VISIBLE else View.GONE
        replayControls.visibility = clock.visibility
        worker.execute {
            runCatching { source?.close() }
            source = null
            runCatching { log?.close() }
            log = null
            perception.reset()
        }
        return generation
    }

    private fun openLog(tag: String) {
        val dir = File(cacheDir, "analysis").apply { mkdirs() }
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(2)?.forEach { it.delete() }
        try {
            log = SessionLog(File.createTempFile("run-", ".ndjson", dir), tag)
        } catch (_: java.io.IOException) {
            ui.post { support.text = "분석 로그를 만들 수 없습니다" }
        }
    }

    private fun fail(summary: String, error: Throwable) {
        android.util.Log.e("DriveGuard", summary, error)
        changeInput(Mode.IDLE, "$summary · 판단 불가", "입력을 다시 선택하세요")
    }

    private fun pause() {
        play = false
        playButton.text = "재생"
    }

    private fun anchor() {
        playAnchorUs = currentTimeUs
        playAnchorMs = SystemClock.elapsedRealtime()
    }

    private fun playReplay() {
        if (mode != Mode.REPLAY || frameCount < 2 || busy) return
        val restart = currentFrame == frameCount - 1
        if (restart) currentTimeUs = 0
        anchor()
        play = true
        playButton.text = "일시정지"
        renderReplay(if (restart) 0 else null)
    }

    private fun indexToken(token: Int) = mode == Mode.REPLAY && play && token == generation
    private fun step(delta: Int) {
        if (frameCount == 0) return
        pause()
        if (!busy) renderReplay((currentFrame + delta).coerceIn(0, frameCount - 1))
    }

    private fun jump(index: Int) {
        if (frameCount == 0) return
        pause()
        val target = index.coerceIn(0, frameCount - 1)
        if (busy) pendingJump = target else renderReplay(target, resetTracking = true)
    }

    private fun applyPendingJump(): Boolean {
        val target = pendingJump ?: return false
        pendingJump = null
        renderReplay(target, resetTracking = true)
        return true
    }

    private fun updateRoadCondition() {
        val observation = roadObservation
        if (mode != Mode.CAMERA || observation == null) {
            roadCondition.visibility = View.GONE
        } else {
            roadCondition.text = freezeLabel(evaluateFreeze(observation, System.currentTimeMillis()))
            roadCondition.visibility = View.VISIBLE
        }
    }

    private fun showSettings() {
        pause()
        val gps = getPreferences(MODE_PRIVATE).getBoolean("gps", false)
        val speak = getPreferences(MODE_PRIVATE).getBoolean("voice", false)
        val options = arrayOf("인식 기준 45% / 60% 전환",
            "재생 검토 후보 표시 ${if (review) "끄기" else "켜기"}",
            "GPS 위치·속도 로그 ${if (gps) "끄기" else "켜기"}",
            "한국어 시야 제한 음성 ${if (speak) "끄기" else "켜기"}",
            "후면 카메라 지원 정보",
            "MP4 차선 검토 ${if (laneReview) "끄기" else "켜기"}",
            "충격 후보 자동 영상 보호 ${if (impactProtection) "끄기" else "켜기"}",
            "결빙 조건 수동 입력",
            "객체 분석용 저조도 보정 ${if (lowLightGamma) "끄기" else "켜기"}",
            "카메라 화면 USB 자동 녹화 ${if (usbRecordingEnabled) "끄기" else "켜기"}")
        android.app.AlertDialog.Builder(this).setTitle("분석 설정").setItems(options) { _, which ->
            when (which) {
                0 -> threshold = if (threshold < 0.5f) 0.60f else 0.45f
                1 -> review = !review
                2 -> {
                    getPreferences(MODE_PRIVATE).edit().putBoolean("gps", !gps).apply()
                    if (!gps && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                        locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION))
                    } else if (mode == Mode.CAMERA) startSensors()
                }
                3 -> {
                    getPreferences(MODE_PRIVATE).edit().putBoolean("voice", !speak).apply()
                    configureVoice()
                }
                4 -> {
                    val summary = runCatching { cameraCapabilities(this) }
                        .getOrDefault("카메라 지원 정보를 읽을 수 없습니다")
                    android.app.AlertDialog.Builder(this).setTitle("카메라 지원 정보")
                        .setMessage(summary).setPositiveButton("닫기", null).show()
                }
                5 -> {
                    laneReview = !laneReview
                    getPreferences(MODE_PRIVATE).edit().putBoolean("laneReview", laneReview).apply()
                    if (mode == Mode.REPLAY && frameCount > 0 && !busy) renderReplay(currentFrame)
                }
                6 -> {
                    impactProtection = !impactProtection
                    impactDetector.reset()
                    getPreferences(MODE_PRIVATE).edit().putBoolean("impactProtection", impactProtection).apply()
                    if (mode == Mode.CAMERA) startSensors()
                    updateRecordingStatus(dashcam.status)
                }
                7 -> showRoadConditions(this, roadObservation) { observation ->
                    roadObservation = observation
                    getPreferences(MODE_PRIVATE).edit().putString("roadObservation", observation?.encode()).apply()
                    updateRoadCondition()
                }
                8 -> {
                    lowLightGamma = !lowLightGamma
                    getPreferences(MODE_PRIVATE).edit().putBoolean("lowLightGamma", lowLightGamma).apply()
                    if (mode == Mode.REPLAY && frameCount > 0 && !busy) renderReplay(currentFrame)
                }
                9 -> {
                    usbRecordingEnabled = !usbRecordingEnabled
                    getPreferences(MODE_PRIVATE).edit().putBoolean("usbRecording", usbRecordingEnabled).apply()
                    if (usbRecordingEnabled) observeUsbPower() else stopObservingUsbPower()
                }
            }
            getPreferences(MODE_PRIVATE).edit().putFloat("threshold", threshold).putBoolean("review", review).apply()
            support.text = "인식 기준 ${(threshold * 100).roundToInt()}% · 검토 후보 ${if (review) "켜짐" else "꺼짐"}"
        }.setNeutralButton("녹화 자동 백업 폴더") { _, _ -> showAutoBackup() }
            .setPositiveButton("카메라 차선 ${if (cameraLaneReview) "끄기" else "켜기"}") { _, _ ->
                cameraLaneReview = !cameraLaneReview
                getPreferences(MODE_PRIVATE).edit().putBoolean("cameraLaneReview", cameraLaneReview).apply()
                if (!cameraLaneReview && mode == Mode.CAMERA) {
                    laneDisplayTracker.reset()
                    frameView.clearLane()
                }
            }.setNegativeButton("닫기", null).show()
    }

    private fun showAutoBackup() {
        val folder = BackupJob.folder(this)
        val information = if (folder == null) "기기 저장소 폴더를 선택하면 완료 영상만 복사합니다."
            else BackupJob.status(this) ?: "백업할 완료 영상을 기다리고 있습니다."
        val dialog = android.app.AlertDialog.Builder(this).setTitle("녹화 자동 백업")
            .setMessage(information)
            .setPositiveButton("폴더 선택") { _, _ ->
                val documents = android.provider.DocumentsContract.buildDocumentUri(BackupJob.LOCAL_AUTHORITY,
                    "primary:Documents")
                autoBackupPicker.launch(folder ?: documents)
            }
            .setNegativeButton("닫기", null)
        if (folder != null) dialog.setNeutralButton("끄기") { _, _ ->
            BackupJob.configure(this, null)
            support.text = "녹화 자동 백업을 껐습니다"
        }
        dialog.show()
    }

    private fun configureVoice() {
        val enabled = getPreferences(MODE_PRIVATE).getBoolean("voice", false)
        if (enabled && voice == null) {
            voice = VisibilityVoice(this) { available ->
                ui.post { voiceUnavailable = !available && voice != null }
            }
        } else if (!enabled) {
            voice?.close()
            voice = null
            voiceUnavailable = false
        }
    }

    private fun startSensors() {
        sensors.stop()
        val allowed = getPreferences(MODE_PRIVATE).getBoolean("gps", false) &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        sensors.start(allowed, frequentAcceleration = impactProtection)
    }

    override fun onStart() {
        super.onStart()
        BackupJob.schedule(this)
        observeUsbPower()
        if (mode == Mode.CAMERA) startSensors()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars()
    }

    private fun applySystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (mode == Mode.IDLE) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onStop() {
        stopObservingUsbPower()
        dashcam.stop()
        sensors.stop()
        voice?.stop()
        pause()
        super.onStop()
    }

    override fun onDestroy() {
        changeInput(Mode.IDLE, "", "")
        voice?.close()
        voice = null
        ui.removeCallbacksAndMessages(null)
        worker.execute { detector?.close() }
        worker.shutdown()
        recoveryWorker.shutdown()
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun label(text: String, size: Int, color: Int) = TextView(this).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(color)
    }
    private fun button(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = 12f
        isAllCaps = false
        setTextColor(Color.WHITE)
        val states = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(Color.WHITE, 0xffa3abb2.toInt())
        )
        setTextColor(states)
        backgroundTintList = null
        background = android.graphics.drawable.InsetDrawable(
            android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x507ae8dc), panel(0xd9233945.toInt()), null),
            dp(3), dp(4), dp(3), dp(4)
        )
        minimumHeight = dp(48)
        minWidth = dp(54)
        setPadding(dp(13), 0, dp(13), 0)
        setOnClickListener { action() }
    }

    private companion object {
        val PLAYABLE_STATES = setOf(RecordingStore.State.NORMAL, RecordingStore.State.PROTECTED)
    }

}
