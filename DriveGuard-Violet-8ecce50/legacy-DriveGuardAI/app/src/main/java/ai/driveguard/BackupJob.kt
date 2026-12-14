package ai.driveguard

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import ai.driveguard.core.RecordingStore
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class BackupJob : JobService() {
    private val executor = Executors.newSingleThreadExecutor()
    private var active: AtomicBoolean? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val folder = folder(this) ?: return false
        if (!hasAccess(this, folder)) {
            setStatus(this, "자동 백업 폴더 접근 권한 없음")
            return false
        }
        val running = AtomicBoolean(true)
        active = running
        executor.execute {
            var retry = false
            val status = try {
                val recordings = RecordingStore(File(filesDir, "recordings"), Long.MAX_VALUE, 0)
                val result = LocalBackup.copy(recordings.list(), BackupFolder(contentResolver, folder)) {
                    running.get() && folder(this) == folder
                }
                val mismatch = if (result.conflicts > 0) " · 확인 필요 ${result.conflicts}개" else ""
                "자동 백업 · 새 파일 ${result.created}개 · 기존 ${result.existing}개$mismatch"
            } catch (e: IOException) {
                android.util.Log.w("DriveGuardBackup", "Backup failed", e)
                retry = true
                "자동 백업을 완료하지 못했습니다 · 다시 시도합니다"
            } catch (e: RuntimeException) {
                android.util.Log.w("DriveGuardBackup", "Backup folder error", e)
                "자동 백업 폴더를 확인하세요"
            }
            mainExecutor.execute {
                if (running.getAndSet(false)) {
                    if (folder(this) == folder) setStatus(this, status)
                    active = null
                    jobFinished(params, retry)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        active?.set(false)
        active = null
        return folder(this) != null
    }

    override fun onDestroy() {
        active?.set(false)
        executor.shutdown()
        super.onDestroy()
    }

    companion object {
        internal const val JOB_ID = 8211
        private const val PREF = "recording-backup"
        private const val FOLDER = "tree"
        private const val STATUS = "status"
        internal const val LOCAL_AUTHORITY = "com.android.externalstorage.documents"

        private fun prefs(context: Context) = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        internal fun folder(context: Context): Uri? = prefs(context).getString(FOLDER, null)?.let(Uri::parse)
        internal fun status(context: Context) = prefs(context).getString(STATUS, null)

        private fun setStatus(context: Context, status: String) {
            prefs(context).edit().putString(STATUS, status).apply()
        }

        internal fun hasAccess(context: Context, uri: Uri) = uri.authority == LOCAL_AUTHORITY &&
            context.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission && it.isWritePermission
            }

        internal fun configure(context: Context, tree: Uri?) {
            val previous = folder(context)
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (tree == previous) return
            scheduler.cancel(JOB_ID)
            prefs(context).edit().putString(FOLDER, tree?.toString()).remove(STATUS).apply()
            if (previous != null) runCatching {
                context.contentResolver.releasePersistableUriPermission(previous, GRANT_FLAGS)
            }
            if (tree != null) schedule(context)
        }

        internal fun schedule(context: Context) {
            if (folder(context) == null) return
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, BackupJob::class.java))
                .setMinimumLatency(5_000)
                .setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build()
            if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) {
                setStatus(context, "자동 백업 작업을 예약할 수 없습니다")
            }
        }

        internal const val GRANT_FLAGS = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
