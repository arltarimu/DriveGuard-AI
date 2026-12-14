package com.lyne.adas.l1.replay

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.lyne.adas.l1.inference.LaneLineDetector
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.roundToInt

internal data class ReplayVideo(val durationMs: Long, val width: Int, val height: Int)
internal data class ReplayFrame(val bitmap: Bitmap, val lanes: ReplayLaneGeometry, val frameUs: Long)

internal class ReplayDecoder(private val context: Context) {
    fun describe(uri: Uri): ReplayVideo = usingRetriever(uri) { reader ->
        val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        val width = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
        val height = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
        require(duration != null && duration in 1..ReplayTimeline.MAX_DURATION_MS) { "영상 길이를 확인할 수 없습니다." }
        require(width != null && height != null && width > 0 && height > 0 && width.toLong() * height <= 16_800_000L) {
            "영상 해상도를 확인하세요."
        }
        val rotation = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
        if (rotation == 90 || rotation == 270) ReplayVideo(duration, height, width) else ReplayVideo(duration, width, height)
    }

    fun session(uri: Uri, video: ReplayVideo): Session = Session(uri, video)

    // Each review action owns its session. A seek or cancellation discards its tracking history.
    inner class Session(private val uri: Uri, private val video: ReplayVideo) {
        private var tracker = LaneLineDetector()
        private val curveHistory = CurveHistory()
        private var previous: ReplayFrame? = null
        private val curvePixels = IntArray(ReplayCurveEstimator.WIDTH * ReplayCurveEstimator.HEIGHT)

        suspend fun frame(requestedMs: Long): ReplayFrame {
            val coroutine = currentCoroutineContext()
            val times = trackTimes(uri, ReplayTimeline.timeUs(requestedMs, video.durationMs))
            val frameUs = requireNotNull(times.lastOrNull()) { "이 시각의 프레임을 찾을 수 없습니다." }
            coroutine.ensureActive()
            val last = previous
            if (last?.frameUs == frameUs) return last
            return usingRetriever(uri) { reader ->
                if (last == null || !ReplayTimeline.continuesTracking(last.frameUs, frameUs)) {
                    tracker = LaneLineDetector()
                    for (timeUs in times.dropLast(1)) {
                        coroutine.ensureActive()
                        val prior = readFrame(reader, video, timeUs, 320) ?: continue
                        try {
                            tracker.detect(prior)
                        } finally {
                            prior.recycle()
                        }
                    }
                }
                coroutine.ensureActive()
                val preview = requireNotNull(readFrame(reader, video, frameUs, 960)) {
                    "이 시각의 프레임을 읽을 수 없습니다."
                }
                val frame = analyze(preview, frameUs)
                previous = frame
                frame
            }
        }

        private fun analyze(preview: Bitmap, frameUs: Long): ReplayFrame {
            try {
                val sample = downsize(preview, 320)
                try {
                    val lines = tracker.detect(sample)
                    val curves = curveHistory.update(frameUs, reviewCurves(sample))
                    return ReplayFrame(preview, ReplayLaneGeometry.from(curves, lines), frameUs)
                } finally {
                    if (sample !== preview) sample.recycle()
                }
            } catch (error: Exception) {
                preview.recycle()
                throw error
            }
        }

        private fun reviewCurves(sample: Bitmap): ReplayCurveReview {
            val width = ReplayCurveEstimator.WIDTH
            val height = ReplayCurveEstimator.HEIGHT
            val grid = Bitmap.createScaledBitmap(sample, width, height, false)
            try {
                grid.getPixels(curvePixels, 0, width, 0, 0, width, height)
                return ReplayCurveEstimator.review(curvePixels, useLowContrast = true)
            } finally {
                if (grid !== sample) grid.recycle()
            }
        }
    }

    private fun trackTimes(uri: Uri, requestedUs: Long): List<Long> {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val videoTracks = (0 until extractor.trackCount).filter { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            require(videoTracks.size == 1) { "영상 트랙이 하나인 MP4를 사용하세요." }
            extractor.selectTrack(videoTracks.single())
            val startUs = (requestedUs - 1_250_000).coerceAtLeast(0)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val samples = mutableSetOf<Long>()
            // B-frames are read in decode order; collect a short lookahead, then order by PTS.
            for (sample in 0 until 600) {
                val timestamp = extractor.sampleTime
                if (timestamp < 0 || timestamp > requestedUs + 1_000_000) break
                if (timestamp >= startUs && timestamp <= requestedUs + 250_000) samples += timestamp
                if (!extractor.advance()) break
            }
            return ReplayTimeline.trackingTimes(samples, requestedUs)
        } finally {
            extractor.release()
        }
    }

    private fun readFrame(reader: MediaMetadataRetriever, video: ReplayVideo, timeUs: Long, limit: Int): Bitmap? {
        val (w, h) = dimensions(video.width, video.height, limit)
        val decoded = if (Build.VERSION.SDK_INT >= 27) {
            reader.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
        } else reader.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
        if (decoded == null) return null
        val preview = downsize(decoded, limit)
        if (preview !== decoded) decoded.recycle()
        return preview
    }

    private fun downsize(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val (w, h) = dimensions(bitmap.width, bitmap.height, maxDimension)
        return if (w == bitmap.width && h == bitmap.height) bitmap else Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private fun dimensions(w: Int, h: Int, limit: Int): Pair<Int, Int> {
        val scale = (limit.toDouble() / maxOf(w, h)).coerceAtMost(1.0)
        return (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
    }

    private inline fun <T> usingRetriever(uri: Uri, block: (MediaMetadataRetriever) -> T): T {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            return block(retriever)
        } finally {
            retriever.release()
        }
    }
}
