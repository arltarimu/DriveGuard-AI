package com.lyne.adas.l1.replay

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.lyne.adas.l1.inference.ObjectClass
import com.lyne.adas.l1.ui.ButtonStyle
import com.lyne.adas.l1.ui.LyneButton
import com.lyne.adas.l1.ui.palette
import com.lyne.adas.l1.ui.theme.LyneTheme
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.min
import kotlin.math.roundToLong

class ReplayActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window,false)
        WindowCompat.getInsetsController(window,window.decorView).apply {
            systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        setContent { LyneTheme(night = true) { ReplayScreen(lifecycle, onClose = ::finish) } }
    }
}

@Composable
private fun ReplayScreen(lifecycle: Lifecycle, onClose: () -> Unit) {
    val p = palette()
    val context = LocalContext.current.applicationContext
    val decoder = remember(context) { ReplayDecoder(context) }
    val objects = remember { ReplayObjectRuntime() }
    DisposableEffect(objects) { onDispose { objects.close() } }
    var source by remember { mutableStateOf<Uri?>(null) }
    var selectedModel by remember { mutableStateOf<LocalFileRequest?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen ->
        if (chosen != null) source = chosen
    }
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen ->
        if (chosen != null) selectedModel = LocalFileRequest(chosen)
    }
    val request = selectedModel
    val modelState = key(request) {
        val selection by produceState<Result<VerifiedReplayModel>?>(null) {
            if (request == null) return@produceState
            value = try {
                Result.success(withContext(Dispatchers.IO) {
                    val active = currentCoroutineContext()
                    val stream = requireNotNull(context.contentResolver.openInputStream(request.uri))
                    stream.use { VerifiedReplayModel.read(it) { active.ensureActive() } }
                })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
        selection
    }
    val model = modelState?.getOrNull()
    LaunchedEffect(model, objects) { if (model == null) objects.clear() }
    val status = when {
        model != null -> "Lyne ${model.spec.inputPixels}px · 객체 후보 · 실시간 경고 꺼짐"
        request == null -> "차선 검토 · 객체 모델 선택 가능"
        modelState == null -> "모델 파일 확인 중"
        else -> "지원 모델 확인 실패 · 차선 검토 가능"
    }
    var immersive by remember(source) { mutableStateOf(false) }
    BackHandler(immersive) { immersive=false }
    val canvas = Modifier.fillMaxSize().background(p.background)
    Column(if (immersive) canvas else canvas.safeDrawingPadding().padding(12.dp)) {
        if (!immersive) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("MP4 도로 검토", color = p.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(status, color = p.textDim, fontSize = 12.sp)
            }
            LyneButton("영상 선택", { picker.launch(arrayOf("video/mp4")) })
            LyneButton("모델 선택", { modelPicker.launch(arrayOf("*/*")) })
            if (request != null) LyneButton("모델 해제", { selectedModel = null }, style = ButtonStyle.TEXT)
            LyneButton("닫기", onClose, style = ButtonStyle.TEXT)
        }
        val uri = source
        if (uri == null) {
            ReplayMessage("검토할 MP4 영상을 선택하세요.", Modifier.weight(1f))
        } else {
            key(uri) { SelectedVideo(decoder, uri, lifecycle, model, objects, immersive) { immersive=it } }
        }
    }
}

private class LocalFileRequest(val uri: Uri)
private class PersonHistory {
    var last:SplitReview? = null
    var time:Long = -1
    var hits:List<com.lyne.adas.l1.inference.Detection> = emptyList()
}
private data class ReviewedFrame(val image: ReplayFrame, val tracks: List<ReplayTrackedObject>?, val split: String, val mask:android.graphics.Bitmap?)
private data class RequestedFrame(
    val timeMs: Long,
    val model: VerifiedReplayModel?,
    val segment: Int,
    val result: Result<ReviewedFrame>,
)

@Composable
private fun ColumnScope.SelectedVideo(
    decoder: ReplayDecoder,
    uri: Uri,
    lifecycle: Lifecycle,
    model: VerifiedReplayModel?,
    objects: ReplayObjectRuntime,
    immersive: Boolean,
    setImmersive: (Boolean) -> Unit,
) {
    val p = palette()
    val description by produceState<Result<ReplayVideo>?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { decoder.describe(uri) } }
    }
    val video = description?.getOrNull()
    if (video == null) {
        ReplayMessage(if (description == null) "영상 정보를 읽는 중입니다." else "이 MP4 영상을 열 수 없습니다.",
            Modifier.weight(1f))
        return
    }
    var requested by remember { mutableLongStateOf(0) }
    var views by remember(model) { mutableIntStateOf(1) }
    var trackSegment by remember { mutableIntStateOf(0) }
    val resolver=LocalContext.current.contentResolver
    var layerFile by remember { mutableStateOf<LocalFileRequest?>(null) }
    val layerPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it!=null) layerFile=LocalFileRequest(it)
    }
    val selectedLayer=layerFile
    val layerResult=key(selectedLayer) {
        val result by produceState<Result<VioletArchive>?>(null) {
            if (selectedLayer!=null) value=try {
                Result.success(withContext(Dispatchers.IO) {
                    val job=currentCoroutineContext()
                    requireNotNull(resolver.openInputStream(selectedLayer.uri)).use { input ->
                        requireNotNull(resolver.openInputStream(uri)).use { videoStream ->
                            VioletArchive.read(input,videoStream) { job.ensureActive() }
                        }
                    }
                })
            } catch (cancel:CancellationException) {
                throw cancel
            } catch (failure:Exception) {
                Result.failure(failure)
            }
        }
        result
    }
    val archive=layerResult?.getOrNull()
    var splitFile by remember(model) { mutableStateOf<LocalFileRequest?>(null) }
    val splitPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file!=null) splitFile=LocalFileRequest(file)
    }
    val file=splitFile
    val weightsResult=key(file) {
        val result by produceState<Result<PersonWeights>?>(null) {
            if (file!=null) value=try {
                Result.success(withContext(Dispatchers.IO) {
                    val job=currentCoroutineContext()
                    requireNotNull(resolver.openInputStream(file.uri)).use { stream ->
                        PersonWeights.read(stream) { job.ensureActive() }
                    }
                })
            } catch (cancel:CancellationException) {
                throw cancel
            } catch (failure:Exception) {
                Result.failure(failure)
            }
        }
        result
    }
    val weights=weightsResult?.getOrNull()
    DisposableEffect(weights) { onDispose { objects.dropPeople() } }
    LaunchedEffect(weights,archive) { trackSegment++ }
    val history=remember(model, trackSegment) { PersonHistory() }
    val world = remember(model, trackSegment) { ReplayWorldModel() }
    var delivered by remember { mutableStateOf<RequestedFrame?>(null) }
    var playing by remember { mutableStateOf(false) }
    var foreground by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val lastMs = video.durationMs - 1
    fun pause() {
        requested = delivered?.timeMs ?: requested
        playing = false
        setImmersive(false)
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) foreground = true
            if (event == Lifecycle.Event.ON_PAUSE) {
                foreground = false
                if (playing) pause()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(foreground, requested, playing, model, trackSegment) {
        val segment = trackSegment
        if (!foreground || (!playing && delivered?.timeMs == requested && delivered?.model === model &&
            delivered?.segment == segment)) {
            return@LaunchedEffect
        }
        val session = decoder.session(uri, video)
        val start = requested
        val autoplay = playing
        var time = start
        do {
            val started = SystemClock.elapsedRealtime()
            val result = try {
                val image = withContext(Dispatchers.IO) { session.frame(time) }
                // Publish the mask and the source frame together so a seek never flashes an old mask.
                val mask=if (archive!=null && !image.lanes.objectsUnavailable) withContext(Dispatchers.Default) {
                    archive.pixels(image.frameUs,image.bitmap.width,image.bitmap.height)?.let {
                        android.graphics.Bitmap.createBitmap(it,archive.width,archive.height,android.graphics.Bitmap.Config.ARGB_8888)
                    }
                } else null
                val detections = if (model != null && !image.lanes.objectsUnavailable) objects.analyze(model, image.bitmap, views) else null
                currentCoroutineContext().ensureActive()
                if (!foreground || playing != autoplay || requested != start || trackSegment != segment) break
                val extra=when {
                    weights==null || detections==null -> null
                    image.frameUs==history.time && history.last!=null -> history.last
                    else -> objects.refine(weights,image.bitmap,image.frameUs-history.time,history.hits,detections)
                }
                currentCoroutineContext().ensureActive()
                if (!foreground || playing != autoplay || requested != start || trackSegment != segment) break
                history.hits=extra?.hits ?: detections.orEmpty()
                history.last=extra
                history.time=image.frameUs
                if (detections == null) world.invalidate()
                val tracks = detections?.let { world.update(image.frameUs, history.hits) }
                Result.success(ReviewedFrame(image, tracks, extra?.let { " · 분리 ${it.status}" }.orEmpty(),mask))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
            if (!foreground || playing != autoplay || requested != start || trackSegment != segment) break
            delivered = RequestedFrame(time, model, segment, result)
            if (!playing) break
            val next = ReplayTimeline.nextPlaybackTime(time, video.durationMs)
            if (result.isFailure || next == null) {
                pause()
                break
            }
            // Slow decoding stretches playback. A seek wakes a new session instead of queuing frames.
            delay((next - time - (SystemClock.elapsedRealtime() - started)).coerceAtLeast(0))
            time = next
        } while (playing)
    }
    val display = delivered?.takeIf {
        it.model === model && it.segment == trackSegment && (playing || it.timeMs == requested)
    }
    val current = display?.result
    val review = current?.getOrNull()
    val image = review?.image
    val layer=if (archive!=null) review?.mask else null
    var calibration by remember { mutableStateOf<Double?>(null) }
    val activity = LocalContext.current
    var sensorFile by remember { mutableStateOf<LocalFileRequest?>(null) }
    val sensorPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected ->
        if (selected != null) sensorFile = LocalFileRequest(selected)
    }
    val logRequest = sensorFile
    val logResult = key(logRequest) {
        val state by produceState<Result<EgoLog>?>(null) {
            if (logRequest == null) return@produceState
            value = try {
                Result.success(withContext(Dispatchers.IO) {
                    requireNotNull(activity.contentResolver.openInputStream(logRequest.uri)).use { EgoLog.read(it) }
                })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
        state
    }
    val lanes = image?.lanes
    var testTurn by remember(logRequest, playing) { mutableStateOf(false) }
    val experiment = testTurn && !playing && !immersive
    val projection = remember(image, logResult, experiment) {
        if (image == null || image.lanes.objectsUnavailable) null
        else logResult?.getOrNull()?.project(image.frameUs, experiment)
    }
    val forecast = projection?.points.orEmpty()
    // Paused diagnostic only. Never enter the live alert pipeline.
    val diagnostic = remember(playing, review, logResult, image, experiment) {
        val log = logResult?.getOrNull()
        if (playing || experiment || log == null || review?.tracks == null || forecast.size < 2) null
        else {
            val eligible = review.tracks.filter { it.confirmed && (it.cls.isVehicle || it.cls.isVru) }
            val rates = mutableListOf<Pair<Double,String>>()
            val estimates = eligible.mapNotNull { hit ->
                val points = hit.samples.mapNotNull { s ->
                    if (s.box.left <= .01f || s.box.right >= .99f) null
                    else log.ground(s.point)?.let { Observation(s.us, it) }
                }
                if (points.size != hit.samples.size || points.lastOrNull()?.us != image?.frameUs) null
                else {
                    if (hit.samples.all { it.box.top > .01f && it.box.bottom < .99f }) {
                        val heights = hit.samples.map { (it.box.bottom-it.box.top).toDouble() }
                        ClosingRate.estimate(points, heights)?.let { speed ->
                            val value = String.format(java.util.Locale.ROOT,"%+.1f",speed)
                            rates.add(points.last().point.forward to "#${hit.id} $value m/s")
                        }
                    }
                    PathEncounter.compare(points, log::sampleAt)?.let { hit.id to it }
                }
            }
            val ids = estimates.filter { it.second.entrySeconds != null }.joinToString { "#${it.first}" }
            val rate = rates.minByOrNull { it.first }?.second ?: "보류"
            if (eligible.isEmpty()) null else "실험용 · 비교 ${estimates.size}/${eligible.size} · 진입 가설 ${ids.ifEmpty { "—" }} · 미검증\n접근 추정(+) $rate"
        }
    }
    val last = lastMs.coerceAtLeast(1).toDouble()
    val position = if (playing) display?.timeMs ?: requested else requested
    var segment by remember(position, playing) { mutableFloatStateOf((position / last).toFloat()) }
    if (image == null) {
        ReplayMessage(if (current == null) "프레임을 분석하는 중입니다." else "이 시각의 프레임을 읽을 수 없습니다.",
            Modifier.weight(1f))
    } else {
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)
            .clickable(onClickLabel=if (immersive) "조작부 표시" else "전체화면") {
                setImmersive(!immersive)
            }) {
            val bitmap = remember(image) { image.bitmap.asImageBitmap() }
            Image(bitmap, contentDescription = "차선 검토 영상", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            val external=selectedLayer!=null
            if (layer!=null) {
                Canvas(Modifier.fillMaxSize()) {
                    val fit=min(size.width/image.bitmap.width,size.height/image.bitmap.height)
                    val w=(image.bitmap.width*fit).roundToInt()
                    val h=(image.bitmap.height*fit).roundToInt()
                    drawImage(layer.asImageBitmap(),
                        dstOffset=androidx.compose.ui.unit.IntOffset(((size.width-w)/2).roundToInt(),((size.height-h)/2).roundToInt()),
                        dstSize=androidx.compose.ui.unit.IntSize(w,h),
                        filterQuality=androidx.compose.ui.graphics.FilterQuality.Medium)
                }
            }
            if (!external || !immersive) ReplayOverlay(calibration, image, forecast,
                review.tracks.orEmpty(), Modifier.fillMaxSize(), !external)
            if (immersive) {
                val laneText = when {
                    external && layer==null -> "마스크 보류"
                    external -> "YOLOP  /  차선 후보"
                    image.lanes.visibilityLimited -> "시야 제한"
                    image.lanes.boosted -> "저조도 · 차선 후보"
                    image.lanes.left.isNotEmpty() || image.lanes.right.isNotEmpty() -> "차선 후보"
                    else -> "차선 판단 보류"
                }
                val objText = when {
                    model==null -> "객체 꺼짐"
                    review.tracks==null -> "객체 보류"
                    else -> "객체 후보 ${review.tracks.size}"
                }
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xAC090812),Color.Transparent)))
                    .safeDrawingPadding().padding(horizontal=18.dp,vertical=12.dp),
                    horizontalArrangement=Arrangement.SpaceBetween) {
                    Text("MP4  ·  ${formatMs(image.frameUs/1000)}  ·  경고 꺼짐",
                        Modifier.padding(vertical=8.dp), color=Color.White,fontSize=12.sp)
                    Text(if (external) laneText else "$laneText  ·  $objText${review.split}",Modifier.padding(vertical=8.dp),
                        color=Color.White,fontSize=12.sp)
                }
            }
            if (!immersive && diagnostic != null) Text(diagnostic, modifier = Modifier.align(Alignment.BottomStart)
                .background(Color(0xDD111B25)).padding(6.dp), color = Color.White, fontSize = 12.sp)
            if (!immersive && (logRequest != null || !playing)) {
                Row(Modifier.align(Alignment.TopStart).background(Color(0xD0111922))
                    .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (!playing) LyneButton(when {
                        !external -> "YOLOP 마스크"
                        layerResult==null -> "확인 취소"
                        layerResult.isFailure -> "파일 불일치 · 해제"
                        layer==null -> "마스크 보류 · 해제"
                        else -> "마스크 해제"
                    }, {
                        if (external) layerFile=null else layerPicker.launch(arrayOf("*/*"))
                    })
                    if (!playing && model != null &&
                        image.bitmap.width >= 2.5*image.bitmap.height) {
                        LyneButton(when (views) { 1 -> "기본 → 2분할"
                            2 -> "2분할 → 3분할"
                            else -> "3분할 → 기본"
                        }, {
                            views = views % 3 + 1
                            trackSegment++
                        })
                    }
                    if (!playing && model!=null) LyneButton(when {
                        file==null -> "분리 Lite0"
                        weightsResult==null -> "로드 취소"
                        weights==null -> "파일 오류 · 해제"
                        else -> "분리 끄기"
                    }, {
                        if (file==null) splitPicker.launch(arrayOf("*/*")) else splitFile=null
                    })
                    if (!playing) LyneButton(if (logRequest == null) "센서 CSV" else "센서 해제", {
                        if (logRequest == null) sensorPicker.launch(arrayOf("*/*")) else sensorFile = null
                    })
                    if (!playing && logResult?.isSuccess == true) {
                        LyneButton(if (experiment) "기본 진로로" else "회전 실험", { testTurn = !testTurn })
                    }
                    if (logRequest != null) Text(when {
                        logResult == null -> "센서 확인 중"
                        logResult.isFailure -> "CSV 형식 오류"
                        projection == null -> "영상 분석 제한 · 진로 보류"
                        forecast.size < 2 -> "진로 보류 · ${projection.mode.label}"
                        experiment -> "${projection.mode.label} · 교차 판단 끔"
                        else -> "센서 모의 · 자차 예상 진로 (1초)"
                    }, color = Color(0xFFE1BBFF), fontSize = 12.sp)
                }
            }
        }
    }
    if (immersive) return
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        LyneButton(when {
            playing -> "일시정지"
            requested == lastMs -> "처음부터"
            else -> "재생"
        }, {
            if (playing) pause() else {
                if (requested == lastMs) {
                    trackSegment++
                    requested = 0
                }
                setImmersive(true)
                playing = true
            }
        }, enabled = playing || (image != null && lastMs > 0))
        LyneButton("−0.25초", { requested = ReplayTimeline.timeInClip(requested - ReplayTimeline.STEP_MS, video.durationMs) },
            enabled = !playing && requested > 0)
        if (model != null) LyneButton(if (calibration == null) "거리 설정" else "거리 추정", {
            val input = android.widget.EditText(activity).apply {
                hint = "예) 960 1920 1.8"
            }
            android.app.AlertDialog.Builder(activity).setTitle("승용차 가정값 · 실측 불가")
                .setMessage("원본 영상의 보정 초점거리 fx(px), 가로 픽셀 수, 가정 차량 폭(m)을 공백으로 구분하세요. 정면·후면만 유효하며 측면과 회전 시 오차가 큽니다. +는 접근, −는 멀어짐입니다.")
                .setView(input).setNegativeButton("끄기") { _,_ -> calibration = null }
                .setPositiveButton("적용") { _,_ ->
                    val a = input.text.toString().trim().split(" ").map { it.toDoubleOrNull() ?: Double.NaN }
                    calibration = if (a.size == 3 && a[1] in 100.0..16000.0 && a[0]/a[1] in .2..3.0 && a[2] in 1.2..2.5)
                        a[2]*a[0]/a[1] else null
                }.show()
        }, enabled = !playing)
        Slider(segment, { segment = it }, modifier = Modifier.weight(1f), enabled = !playing && lastMs > 0,
            onValueChangeFinished = {
                val seek = ReplayTimeline.timeInClip((segment * last).roundToLong(), video.durationMs)
                if (seek != requested) {
                    trackSegment++
                    requested = seek
                }
            })
        LyneButton("+0.25초", { requested = ReplayTimeline.timeInClip(requested + ReplayTimeline.STEP_MS, video.durationMs) },
            enabled = !playing && requested < lastMs)
    }
    val frameTime = image?.let { " · 표시 ${formatMs(it.frameUs / 1_000)}" }.orEmpty()
    val laneStatus = when {
        lanes == null -> ""
        lanes.boosted -> " · 저조도 보정 차선 후보"
        lanes.visibilityLimited -> " · ${lanes.limit?.label} · 차선 판단 보류"
        lanes.left.isNotEmpty() && lanes.right.isNotEmpty() -> " · 양쪽 차선 후보"
        lanes.left.isNotEmpty() -> " · 왼쪽 차선 후보"
        lanes.right.isNotEmpty() -> " · 오른쪽 차선 후보"
        else -> " · 차선 보류"
    }
    val replayMode = if (playing) "표본 재생 · " else ""
    val objectStatus = when {
        model == null || review == null -> ""
        lanes?.objectsUnavailable == true -> " · 객체 판단 보류"
        review.tracks == null -> " · 객체 분석 실패"
        else -> " · 객체 후보 ${review.tracks.size}개${review.split}"
    }
    Text("${replayMode}요청 ${formatMs((segment * last).roundToLong())} / ${formatMs(video.durationMs)}$frameTime$laneStatus$objectStatus",
        color = p.textDim, fontSize = 12.sp)
}

@Composable
private fun ReplayMessage(message: String, modifier: Modifier) {
    Box(modifier.fillMaxWidth().background(palette().surface), contentAlignment = Alignment.Center) {
        Text(message, color = palette().textDim)
    }
}

@Composable
private fun ReplayOverlay(calibration: Double?, frame: ReplayFrame, forecast: List<ReplayPoint>, objects: List<ReplayTrackedObject>, modifier: Modifier, showGeometry:Boolean) {
    val labels = rememberTextMeasurer()
    Canvas(modifier) {
        val scale = min(size.width / frame.bitmap.width, size.height / frame.bitmap.height)
        val w = frame.bitmap.width * scale
        val h = frame.bitmap.height * scale
        val origin = Offset((size.width - w) / 2, (size.height - h) / 2)
        val lines = frame.lanes
        fun observedPath(points: List<ReplayPoint>): Path {
            val path = Path()
            var connected = false
            for ((x, y) in points) {
                if (x !in 0.0..1.0 || y !in 0.0..1.0) {
                    connected = false
                    continue
                }
                val px = origin.x + x.toFloat() * w
                val py = origin.y + y.toFloat() * h
                if (connected) path.lineTo(px, py) else path.moveTo(px, py)
                connected = true
            }
            return path
        }
        clipRect(origin.x, origin.y, origin.x + w, origin.y + h) {
            if (showGeometry) drawViolet(lines,::observedPath)
            if (forecast.size >= 2) {
                val arc = observedPath(forecast)
                drawPath(arc, Color(0xAA261B34), style = Stroke(5.dp.toPx()))
                drawPath(arc, Color(0xFFE1BBFF), style = Stroke(2.5.dp.toPx()))
            }
            for (hit in objects) {
                val box = hit.box
                val x = origin.x + box.left * w
                val y = origin.y + box.top * h
                val color = if (hit.cls.isVru) Color(0xFFB8F2D3) else Color(0xFFFFD697)
                if (hit.confirmed && hit.trail.size >= 2) {
                    drawPath(observedPath(hit.trail), color.copy(alpha = 0.68f), style = Stroke(1.8.dp.toPx()))
                }
                drawRect(color, Offset(x, y), androidx.compose.ui.geometry.Size(box.width * w, box.height * h),
                    style = Stroke(1.5.dp.toPx()))
                val motion = hit.motion
                motion?.future?.takeIf { it.x in 0.0..1.0 && it.y in 0.0..1.0 }?.let { point ->
                    drawPath(observedPath(listOf(hit.trail.last(), point)), Color.Cyan,
                        style = Stroke(2.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f,5f))))
                }
                val range = if (calibration != null && hit.cls == ObjectClass.CAR && motion?.inverseWidth != null) {
                    String.format(Locale.KOREA, " 추정 %.0fm", calibration*motion.inverseWidth) +
                        (motion.approach?.let { String.format(Locale.KOREA," %+.1fm/s", calibration*it) } ?: "")
                } else ""
                val name = if (hit.confirmed) "${hit.cls.replayLabel()} #${hit.id}$range" else hit.cls.replayLabel()
                val label = labels.measure(name, TextStyle(color = Color.White, fontSize = 11.sp))
                val labelY = (y - label.size.height).coerceAtLeast(origin.y)
                drawRect(Color(0xDD1C2933), Offset(x, labelY),
                    androidx.compose.ui.geometry.Size(label.size.width.toFloat(), label.size.height.toFloat()))
                drawText(label, topLeft = Offset(x, labelY))
            }
        }
    }
}

internal fun ObjectClass.replayLabel() = when (this) {
    ObjectClass.CAR -> "승용차"
    ObjectClass.TRUCK -> "트럭"
    ObjectClass.BUS -> "버스"
    ObjectClass.MOTORCYCLE -> "오토바이"
    ObjectClass.BICYCLE -> "자전거"
    ObjectClass.PEDESTRIAN -> "보행자"
    ObjectClass.AUTORICKSHAW -> "삼륜차"
    ObjectClass.ANIMAL -> "동물 후보"
    ObjectClass.STOP_SIGN -> "정지 표지"
    ObjectClass.UNKNOWN -> "미분류"
}

private fun formatMs(ms: Long): String = String.format(Locale.KOREA, "%d:%02d.%03d", ms / 60_000, ms / 1_000 % 60, ms % 1_000)
