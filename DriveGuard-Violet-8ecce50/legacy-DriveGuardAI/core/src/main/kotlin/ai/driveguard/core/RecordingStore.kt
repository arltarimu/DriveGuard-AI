package ai.driveguard.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID

/** Only files owned by the recorder participate in the recording budget. */
class RecordingStore(
    private val directory: File,
    private val quotaBytes: Long,
    private val reserveBytes: Long,
    private val usableBytes: (File) -> Long = { it.usableSpace },
) {
    enum class State(val suffix: String) {
        NORMAL("mp4"), PROTECTED("protected.mp4"), INCOMPLETE("pending.mp4")
    }

    data class Segment(val file: File, val id: String, val startMillis: Long, val state: State)

    init {
        require(quotaBytes > 0 && reserveBytes >= 0)
    }

    fun list(): List<Segment> = directory.listFiles().orEmpty()
        .mapNotNull(::recognize)
        .sortedWith(compareByDescending<Segment> { it.startMillis }.thenByDescending { it.id })

    fun begin(segmentLimitBytes: Long, nowMillis: Long): Segment {
        require(segmentLimitBytes in 1..quotaBytes && nowMillis >= 0)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create recording directory")
        val entries = list()
        val replaceable = entries.asReversed().filter { it.state == State.NORMAL }
        var storedBytes = entries.sumOf { it.file.length() }
        val replaceableBytes = replaceable.sumOf { it.file.length() }
        if (storedBytes - replaceableBytes > quotaBytes - segmentLimitBytes ||
            usableBytes(directory) - reserveBytes + replaceableBytes < segmentLimitBytes) {
            throw IOException("Insufficient space for a recording segment")
        }
        val expired = replaceable.iterator()
        while (storedBytes > quotaBytes - segmentLimitBytes || usableBytes(directory) - reserveBytes < segmentLimitBytes) {
            if (!expired.hasNext()) throw IOException("Insufficient space for a recording segment")
            val old = expired.next()
            val length = old.file.length()
            delete(old)
            storedBytes -= length
        }
        val id = "$nowMillis-${UUID.randomUUID()}"
        val segment = segment(id, nowMillis, State.INCOMPLETE)
        if (!segment.file.createNewFile()) throw IOException("Cannot reserve recording destination")
        return segment
    }

    fun finish(handle: Segment, protect: Boolean): Segment {
        val pending = current(handle)
        if (pending.state != State.INCOMPLETE || pending.file.length() == 0L) {
            throw IOException("No recording data to finalize")
        }
        return rename(pending, if (protect) State.PROTECTED else State.NORMAL)
    }

    fun setProtected(handle: Segment, protect: Boolean): Segment {
        val existing = current(handle)
        if (existing.state == State.INCOMPLETE) throw IOException("Recording is incomplete")
        val target = if (protect) State.PROTECTED else State.NORMAL
        return if (existing.state == target) existing else rename(existing, target)
    }

    fun delete(handle: Segment) {
        val existing = current(handle)
        if (!existing.file.delete()) throw IOException("Cannot delete recording")
    }

    private fun rename(existing: Segment, target: State): Segment {
        val destination = segment(existing.id, existing.startMillis, target)
        Files.move(existing.file.toPath(), destination.file.toPath())
        return destination
    }

    private fun current(handle: Segment) = recognize(handle.file)
        ?.takeIf { it.id == handle.id && it.state == handle.state }
        ?: throw IOException("Recording no longer available")

    private fun segment(id: String, startMillis: Long, state: State) =
        Segment(File(directory, "dg-$id.${state.suffix}"), id, startMillis, state)

    private fun recognize(file: File): Segment? {
        if (file.parentFile != directory || !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
        val match = FILENAME.matchEntire(file.name) ?: return null
        val start = match.groupValues[2].toLongOrNull() ?: return null
        return Segment(file, match.groupValues[1], start, states.getValue(match.groupValues[3]))
    }

    private companion object {
        val FILENAME = Regex("dg-(([0-9]{1,19})-[0-9a-f-]{36})\\.(mp4|protected\\.mp4|pending\\.mp4)")
        val states = State.entries.associateBy { it.suffix }
    }
}
