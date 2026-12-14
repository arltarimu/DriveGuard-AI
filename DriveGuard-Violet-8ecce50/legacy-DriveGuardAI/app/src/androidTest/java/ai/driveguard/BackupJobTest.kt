package ai.driveguard

import android.app.UiAutomation
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.DocumentsContract
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.driveguard.core.RecordingStore
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class BackupJobTest {
    @Test fun systemFolderPickerAndJobPublishAReadableLocalArchive() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue(Build.FINGERPRINT.contains("generic") && BackupJob.folder(context) == null)
        val ui = instrumentation.uiAutomation
        val folderName = "DriveGuardTest${SystemClock.elapsedRealtime()}"
        val folderPath = "/sdcard/Documents/$folderName"
        val source = File(context.filesDir, "pedestrian-test.mp4")
        val store = RecordingStore(File(context.filesDir, "recordings"), Long.MAX_VALUE, 0)
        val pending = store.begin(8L * 1024 * 1024, System.currentTimeMillis())
        source.copyTo(pending.file, overwrite = true)
        val protected = store.finish(pending, true)
        val zipName = "DriveGuard-auto-${protected.id}.zip"
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                val controls = RecordingDialogUi(ui)
                controls.click("설정")
                controls.click("녹화 자동 백업 폴더")
                controls.click("폴더 선택")
                controls.click("New folder")
                controls.enterText(folderName)
                controls.click("OK", ignoreCase = true)
                controls.awaitNode(folderName)
                controls.click("Use this folder", ignoreCase = true)
                controls.click("Allow", ignoreCase = true)
                val grantDeadline = SystemClock.elapsedRealtime() + 40_000
                while (BackupJob.folder(context) == null && SystemClock.elapsedRealtime() < grantDeadline) {
                    SystemClock.sleep(200)
                }
                val folder = checkNotNull(BackupJob.folder(context))
                assertEquals("primary:Documents/$folderName", DocumentsContract.getTreeDocumentId(folder))
                assertTrue(BackupJob.hasAccess(context, folder))
                shell(ui, "cmd jobscheduler run -f ai.driveguard ${BackupJob.JOB_ID}")
                val deadline = SystemClock.elapsedRealtime() + 120_000
                val target = BackupFolder(context.contentResolver, folder)
                while (zipName !in target.names() && SystemClock.elapsedRealtime() < deadline) {
                    SystemClock.sleep(500)
                }
                assertTrue("The scheduled job wrote its final ZIP", zipName in target.names())
                val tmp = File.createTempFile("verified-automatic-backup", ".zip", context.cacheDir)
                try {
                    target.open(zipName).use { input -> tmp.outputStream().use(input::copyTo) }
                    ZipFile(tmp).use { zip ->
                        val entry = zip.getEntry("videos/${protected.file.name}")
                        assertArrayEquals(source.readBytes(), zip.getInputStream(entry).use { it.readBytes() })
                    }
                } finally {
                    tmp.delete()
                }
            }
        } finally {
            BackupJob.configure(context, null)
            store.delete(protected)
            shell(ui, "rm -rf $folderPath")
        }
    }

    private fun shell(ui: UiAutomation, command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes() }
    }
}
