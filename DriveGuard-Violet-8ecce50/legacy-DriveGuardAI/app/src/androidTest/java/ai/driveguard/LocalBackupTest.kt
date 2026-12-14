package ai.driveguard

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.driveguard.core.RecordingStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream

@RunWith(AndroidJUnit4::class)
class LocalBackupTest {
    @Test fun copiesProtectedFirstDeduplicatesAndLeavesConflictsInPlace() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = File(context.filesDir, "pedestrian-test.mp4").readBytes()
        val temporary = File(context.cacheDir, "automatic-backup-${System.nanoTime()}")
        val store = RecordingStore(temporary, Long.MAX_VALUE, 0)
        fun clip(stamp: Long, protect: Boolean): RecordingStore.Segment {
            val pending = store.begin(10_000_000L, stamp)
            pending.file.writeBytes(input)
            return store.finish(pending, protect)
        }
        try {
            val normal = clip(100, false)
            val protected = clip(200, true)
            val pending = store.begin(10_000_000, 300)
            pending.file.writeBytes(input)
            val target = InMemoryBackupTarget()
            assertEquals(LocalBackup.Result(2, 0, 0), LocalBackup.copy(store.list(), target))
            val first = "DriveGuard-auto-${protected.id}.zip"
            assertEquals(first, target.files.keys.first())
            val changed = store.setProtected(normal, true)
            assertEquals(LocalBackup.Result(0, 2, 0), LocalBackup.copy(store.list(), target))

            val third = clip(400, false)
            target.files[first] = byteArrayOf(1, 2, 3)
            assertEquals(LocalBackup.Result(1, 1, 1), LocalBackup.copy(store.list(), target))
            assertArrayEquals(byteArrayOf(1, 2, 3), target.files.getValue(first))
            assertTrue(target.files.containsKey("DriveGuard-auto-${third.id}.zip"))
            assertFalse(target.files.containsKey("DriveGuard-auto-${pending.id}.zip"))
            assertArrayEquals(input, changed.file.readBytes())
        } finally {
            temporary.deleteRecursively()
        }
    }

    private class InMemoryBackupTarget : LocalBackup.Target {
        val files = linkedMapOf<String, ByteArray>()
        override fun names() = files.keys.toSet()
        override fun open(name: String): InputStream = files.getValue(name).inputStream()
        override fun publish(
            name: String, write: (OutputStream) -> Unit, verify: (InputStream) -> Boolean, continueWork: () -> Boolean,
        ) {
            assertTrue(continueWork())
            val bytes = ByteArrayOutputStream().also(write).toByteArray()
            assertTrue(bytes.inputStream().use(verify))
            assertFalse(files.containsKey(name))
            files[name] = bytes
        }
    }
}
