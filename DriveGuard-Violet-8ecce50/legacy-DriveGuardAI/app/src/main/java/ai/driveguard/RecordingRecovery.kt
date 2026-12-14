package ai.driveguard

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** A read-only check of an interrupted recording before it is admitted to the library. */
internal object RecordingRecovery {
    data class VerifiedFile(private val bytes: Long, private val modified: Long) {
        fun stillMatches(file: File): Boolean = file.isFile && file.length() == bytes && file.lastModified() == modified
    }

    fun inspect(file: File): VerifiedFile? {
        val size = file.length()
        if (size !in 1..MAX_FILE_BYTES) return null
        val verified = VerifiedFile(size, file.lastModified())
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val videoTracks = (0 until extractor.trackCount).filter {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            val track = videoTracks.singleOrNull() ?: return null
            val format = extractor.getTrackFormat(track)
            val width = format.getInteger(MediaFormat.KEY_WIDTH)
            val height = format.getInteger(MediaFormat.KEY_HEIGHT)
            if (width <= 0 || height <= 0 || width.toLong() * height > 9_000_000) return null
            extractor.selectTrack(track)
            var buffer = ByteBuffer.allocateDirect(0)
            var samples = 0
            var first = -1L
            var last = -1L
            while (extractor.sampleTrackIndex == track) {
                val time = extractor.sampleTime
                val sampleBytes = extractor.sampleSize
                if (time < 0 || sampleBytes !in 1..MAX_SAMPLE_BYTES || samples >= MAX_SAMPLES) return null
                if (samples == 0) {
                    if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC == 0) return null
                    first = time
                }
                if (sampleBytes > buffer.capacity()) buffer = ByteBuffer.allocateDirect(sampleBytes.toInt())
                buffer.clear()
                if (extractor.readSampleData(buffer, 0).toLong() != sampleBytes) return null
                samples++
                last = maxOf(last, time)
                if (!extractor.advance()) break
            }
            if (samples == 0 || !verifyDecoding(file, samples, first, last) || !verified.stillMatches(file)) return null
            return verified
        } catch (error: IOException) {
            android.util.Log.w("DriveGuardRecovery", "Cannot read recording container", error)
            return null
        } catch (error: RuntimeException) {
            android.util.Log.w("DriveGuardRecovery", "Cannot recover recording", error)
            return null
        } finally {
            extractor.release()
        }
    }

    private fun verifyDecoding(file: File, samples: Int, first: Long, last: Long): Boolean {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val reportedSamples = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
                ?.toIntOrNull()
            if (reportedSamples != samples) return false
            for (time in listOf(first, last).distinct()) {
                val frame = retriever.getScaledFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST, 128, 72)
                    ?: return false
                frame.recycle()
            }
            return true
        } finally {
            retriever.release()
        }
    }

    private const val MAX_FILE_BYTES = 128L * 1024 * 1024
    private const val MAX_SAMPLE_BYTES = 8L * 1024 * 1024
    private const val MAX_SAMPLES = 10_000
}
