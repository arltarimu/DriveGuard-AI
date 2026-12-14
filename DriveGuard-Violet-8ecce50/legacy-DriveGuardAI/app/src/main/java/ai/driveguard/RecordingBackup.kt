package ai.driveguard

import ai.driveguard.core.RecordingStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object RecordingBackup {
    /** A manifest is written last so an interrupted output can be detected by a verifier. */
    fun write(output: OutputStream, segments: List<RecordingStore.Segment>, impactJournal: ByteArray?,
              continueWork: () -> Boolean = { true }) {
        ZipOutputStream(output).use { zip ->
            val files = JSONArray()
            for (segment in segments) {
                require(segment.state != RecordingStore.State.INCOMPLETE)
                val name = segment.file.name
                require(name == segment.file.nameWithoutExtension + ".mp4" && '\\' !in name && '/' !in name)
                segment.file.inputStream().use { input ->
                    files.put(writeEntry(zip, "videos/$name", input, continueWork))
                }
            }
            if (impactJournal != null) {
                impactJournal.inputStream().use { files.put(writeEntry(zip, "events/impacts.json", it, continueWork)) }
            }
            val manifest = JSONObject().put("schema", 1).put("files", files).toString()
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifest.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    private fun writeEntry(zip: ZipOutputStream, path: String, input: InputStream,
                           continueWork: () -> Boolean): JSONObject {
        val digest = MessageDigest.getInstance("SHA-256")
        val block = ByteArray(64 * 1024)
        var size = 0L
        zip.putNextEntry(ZipEntry(path))
        while (true) {
            if (!continueWork()) throw IOException("Backup cancelled")
            val count = input.read(block)
            if (count < 0) break
            digest.update(block, 0, count)
            zip.write(block, 0, count)
            size += count
        }
        zip.closeEntry()
        if (size == 0L) throw IOException("Empty backup entry")
        return JSONObject().put("path", path).put("size", size)
            .put("sha256", digest.digest().joinToString("") { "%02x".format(it) })
    }
}
