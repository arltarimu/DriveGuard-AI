package ai.driveguard

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.driveguard.core.RecordingStore
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class RecordingBackupTest {
    @Test fun packagesExistingMp4AndJournalWithIndependentHashes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(context.filesDir, "pedestrian-test.mp4")
        require(fixture.isFile)
        val temporary = File(context.cacheDir, "verified-backup-test-${System.nanoTime()}").apply { mkdirs() }
        val store = RecordingStore(File(temporary, "segments"), 32 * 1024 * 1024L, 0)
        val active = store.begin(4 * 1024 * 1024L, System.currentTimeMillis())
        fixture.inputStream().use { input -> active.file.outputStream().use(input::copyTo) }
        val closed = store.finish(active, protect = true)
        val journal = """{"schema":1,"events":[]}""".encodeToByteArray()
        val backup = File(context.cacheDir, "driveguard-verification-backup.zip")

        backup.outputStream().use { RecordingBackup.write(it, listOf(closed), journal) }

        ZipFile(backup).use { zip ->
            val manifest = zip.getInputStream(zip.getEntry("manifest.json")).bufferedReader().use { JSONObject(it.readText()) }
            assertEquals(1, manifest.getInt("schema"))
            val entries = manifest.getJSONArray("files")
            assertEquals(2, entries.length())
            val movie = entries.getJSONObject(0)
            val path = movie.getString("path")
            assertTrue(path.endsWith(".protected.mp4"))
            assertEquals(fixture.length(), movie.getLong("size"))
            val bytes = zip.getInputStream(zip.getEntry(path)).use { it.readBytes() }
            assertArrayEquals(fixture.readBytes(), bytes)
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            assertEquals(hash, movie.getString("sha256"))
            assertArrayEquals(journal, zip.getInputStream(zip.getEntry("events/impacts.json")).use { it.readBytes() })
        }
        temporary.deleteRecursively()
    }
}
