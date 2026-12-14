package ai.driveguard.core

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun rotatesOnlyTheOldestOwnedUnprotectedSegment() {
        val directory = temporary.newFolder()
        val store = RecordingStore(directory, 20, 2) { 100 }
        val protected = store.finish(store.begin(5, 1).apply { file.writeBytes(ByteArray(5)) }, true)
        val oldest = store.finish(store.begin(6, 2).apply { file.writeBytes(ByteArray(6)) }, false)
        val newer = store.finish(store.begin(6, 3).apply { file.writeBytes(ByteArray(6)) }, false)
        val other = File(directory, "user.mp4").apply { writeBytes(ByteArray(30)) }

        store.begin(8, 4)

        assertFalse(oldest.file.exists())
        assertTrue(newer.file.exists())
        assertTrue(protected.file.exists())
        assertTrue(other.exists())
        assertEquals(3, store.list().size)
    }

    @Test fun protectionSurvivesAReopenAndCanBeToggled() {
        val directory = temporary.newFolder()
        val store = RecordingStore(directory, 20, 2) { 100 }
        val pending = store.begin(5, 1).apply { file.writeBytes(ByteArray(4) { 17 }) }
        val ready = store.finish(pending, false)
        assertFalse(pending.file.exists())
        val protected = store.setProtected(ready, true)
        val reopened = RecordingStore(directory, 20, 2) { 100 }
        assertEquals(listOf(protected), reopened.list())
        val normal = reopened.setProtected(protected, false)
        assertArrayEquals(ByteArray(4) { 17 }, normal.file.readBytes())
        assertFalse(protected.file.exists())
    }

    @Test fun refusesToRotateProtectedAndIncompleteFiles() {
        val directory = temporary.newFolder()
        val store = RecordingStore(directory, 20, 2) { 100 }
        val protected = store.finish(store.begin(12, 1).apply { file.writeBytes(ByteArray(12)) }, true)
        val incomplete = store.begin(7, 2).apply { file.writeBytes(ByteArray(6)) }
        val error = assertThrows(IOException::class.java) { store.begin(4, 3) }
        assertTrue(error.message.orEmpty().contains("space"))
        assertTrue(protected.file.exists())
        assertTrue(incomplete.file.exists())
        assertEquals(RecordingStore.State.INCOMPLETE, store.list().first().state)
    }

    @Test fun reservesDiskHeadroomAndAvoidsDeletingIfEvenThatCannotHelp() {
        val directory = temporary.newFolder()
        var free = 100L
        val store = RecordingStore(directory, 20, 6) { free }
        val ready = store.finish(store.begin(4, 1).apply { file.writeBytes(ByteArray(4)) }, false)
        free = 4
        assertThrows(IOException::class.java) { store.begin(5, 2) }
        assertTrue(ready.file.exists())
    }

    @Test fun emptyOutputIsNeverPublishedAndCanBeRemoved() {
        val store = RecordingStore(temporary.newFolder(), 20, 2) { 100 }
        val pending = store.begin(5, 1)
        assertThrows(IOException::class.java) { store.finish(pending, false) }
        store.delete(pending)
        assertTrue(store.list().isEmpty())
    }
}
