package ai.driveguard

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.Closeable
import kotlin.math.abs

class ReplaySource(context: Context, uri: Uri) : Closeable {
    private val retriever = MediaMetadataRetriever()
    private val timestampsUs: LongArray
    val frames get() = timestampsUs.size
    val durationUs: Long

    init {
        try {
            retriever.setDataSource(context, uri)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toLongOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toLongOrNull() ?: 0
            require(width > 0 && height > 0 && width * height <= 9_000_000) { "최대 4K 영상까지 지원합니다." }
            val count = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
                ?.toIntOrNull() ?: 0
            require(count in 1..250_000) { "영상 프레임 인덱스를 읽을 수 없습니다." }
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                val videos = (0 until extractor.trackCount).filter { index ->
                    extractor.getTrackFormat(index).getString("mime")?.startsWith("video/") == true
                }
                require(videos.size == 1) { "영상 트랙이 1개인 파일을 선택하세요." }
                extractor.selectTrack(videos.single())
                timestampsUs = LongArray(count) {
                    val timestamp = extractor.sampleTime
                    check(timestamp >= 0) { "영상 프레임 수와 시간 정보가 일치하지 않습니다." }
                    extractor.advance()
                    timestamp
                }
                check(extractor.sampleTime < 0) { "영상 프레임 수와 시간 정보가 일치하지 않습니다." }
            } finally {
                extractor.release()
            }
            timestampsUs.sort()
            val origin = timestampsUs[0]
            for (index in timestampsUs.indices) timestampsUs[index] -= origin
            durationUs = timestampsUs.last()
        } catch (error: Exception) {
            retriever.release()
            throw error
        }
    }

    fun time(index: Int) = timestampsUs[index]
    fun frame(index: Int): Bitmap = retriever.getFrameAtIndex(index)
        ?: error("영상 프레임을 디코딩할 수 없습니다.")

    fun nearest(positionUs: Long): Int {
        val result = timestampsUs.binarySearch(positionUs)
        if (result >= 0) return result
        val upper = (-result - 1).coerceAtMost(frames - 1)
        val lower = (upper - 1).coerceAtLeast(0)
        return if (abs(time(lower) - positionUs) < abs(time(upper) - positionUs)) lower else upper
    }

    override fun close() = retriever.release()
}
