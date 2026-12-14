package ai.driveguard

import ai.driveguard.core.RecordingStore
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Backs up one finalized recording per archive, prioritizing protected clips. */
internal object LocalBackup {
    interface Target {
        fun names(): Set<String>
        fun open(name: String): InputStream
        fun publish(name: String, write: (OutputStream) -> Unit, verify: (InputStream) -> Boolean,
                    continueWork: () -> Boolean)
    }

    data class Result(val created: Int, val existing: Int, val conflicts: Int)

    fun copy(
        segments: List<RecordingStore.Segment>, target: Target, continueWork: () -> Boolean = { true },
    ): Result {
        val existing = target.names()
        var copied = 0
        var skipped = 0
        var conflicts = 0
        for (entry in segments.filter { it.state != RecordingStore.State.INCOMPLETE }
            .sortedByDescending { it.state == RecordingStore.State.PROTECTED }) {
            if (!continueWork()) throw IOException("Backup cancelled")
            val name = "DriveGuard-auto-${entry.id}.zip"
            val content = entry.file.inputStream().use { digest(it, MAX_BYTES, continueWork) }
            val verify: (InputStream) -> Boolean = { matches(it, entry.id, content, continueWork) }
            if (name in existing) {
                val verified = try {
                    target.open(name).use(verify)
                } catch (error: IOException) {
                    if (!continueWork()) throw error
                    false
                }
                if (verified) skipped++ else conflicts++
            } else {
                target.publish(name, { destination ->
                    RecordingBackup.write(destination, listOf(entry), null, continueWork)
                }, verify, continueWork)
                copied++
            }
        }
        return Result(copied, skipped, conflicts)
    }

    private data class Digest(val bytes: Long, val sha256: String)

    private fun matches(
        archive: InputStream, id: String, expected: Digest, continueWork: () -> Boolean,
    ): Boolean {
        return try {
            ZipInputStream(archive).use { zip ->
                val video = zip.nextEntry ?: return false
                if (video.name !in setOf("videos/dg-$id.mp4", "videos/dg-$id.protected.mp4")) return false
                if (digest(zip, expected.bytes, continueWork) != expected) return false
                if (zip.nextEntry?.name != "manifest.json") return false
                val buffer = ByteArray(MAX_MANIFEST + 1)
                var size = 0
                while (size < buffer.size) {
                    val count = zip.read(buffer, size, buffer.size - size)
                    if (count < 0) break
                    size += count
                }
                if (size > MAX_MANIFEST) return false
                val manifest = JSONObject(String(buffer, 0, size, Charsets.UTF_8))
                val entries = manifest.getJSONArray("files")
                if (manifest.getInt("schema") != 1 || entries.length() != 1) return false
                val entry = entries.getJSONObject(0)
                entry.getString("path") == video.name && entry.getLong("size") == expected.bytes &&
                    entry.getString("sha256") == expected.sha256 && zip.nextEntry == null
            }
        } catch (_: org.json.JSONException) {
            false
        }
    }

    private fun digest(input: InputStream, maxBytes: Long, continueWork: () -> Boolean): Digest {
        val sha = MessageDigest.getInstance("SHA-256")
        val block = ByteArray(64 * 1024)
        var size = 0L
        while (continueWork()) {
            val count = input.read(block)
            if (count < 0) return Digest(size, sha.digest().joinToString("") { "%02x".format(it) })
            size += count
            if (size > maxBytes) throw IOException("Backup entry exceeds the expected size")
            sha.update(block, 0, count)
        }
        throw IOException("Backup cancelled")
    }

    private const val MAX_BYTES = 128L * 1024 * 1024
    private const val MAX_MANIFEST = 4096
}
