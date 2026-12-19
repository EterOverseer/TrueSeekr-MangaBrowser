package com.example.manga

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

enum class BackgroundJobKind {
    QUICK_CONVERTER,
    RE_FIX,
}

data class BackgroundWorkCheckpoint(
    val kind: String = "",
    val processed: Int = 0,
    val total: Int = 0,
    val currentLabel: String = "",
    val updatedAtMs: Long = 0L,
)

data class ActiveBackgroundJobStatus(
    val jobId: String,
    val kind: BackgroundJobKind,
    val title: String,
    val processed: Int,
    val total: Int,
    val currentLabel: String,
    val cancelRequested: Boolean = false,
)

/**
 * Coordinates mutual exclusion, progress updates, cancellation signals, and lightweight
 * checkpoint persistence for long-running CBZ conversion and Re-Fix tasks.
 */
object MangaBackgroundWorkCoordinator {
    private val lock = Any()
    private val _activeJob = MutableStateFlow<ActiveBackgroundJobStatus?>(null)
    val activeJob: StateFlow<ActiveBackgroundJobStatus?> = _activeJob.asStateFlow()

    @Volatile
    private var cancelListener: (() -> Unit)? = null

    @Volatile
    private var processCenterSummary: com.example.process.ProcessCenterNotificationSummary? = null

    @Volatile
    private var processCenterCancelListener: ((String) -> Unit)? = null

    fun syncFromProcessCenter(
        context: Context,
        summary: com.example.process.ProcessCenterNotificationSummary,
        onCancelPrimaryJob: ((String) -> Unit)? = null,
    ) {
        val shouldStart: Boolean
        val shouldStop: Boolean
        synchronized(lock) {
            processCenterSummary = summary
            processCenterCancelListener = onCancelPrimaryJob
            val hasLegacy = _activeJob.value != null
            shouldStart = summary.hasActiveJobs || hasLegacy
            shouldStop = !summary.hasActiveJobs && !hasLegacy
        }
        if (shouldStart) {
            MangaBackgroundWorkService.startOrUpdate(context)
        } else if (shouldStop) {
            MangaBackgroundWorkService.stop(context)
        }
    }

    internal fun currentProcessCenterSummary(): com.example.process.ProcessCenterNotificationSummary? =
        synchronized(lock) { processCenterSummary }

    fun isAnyJobRunning(): Boolean = synchronized(lock) {
        _activeJob.value != null || (processCenterSummary?.hasActiveJobs == true)
    }

    fun tryAcquireJob(
        context: Context,
        kind: BackgroundJobKind,
        title: String,
        total: Int,
        currentLabel: String,
        onCancelRequested: () -> Unit,
    ): String? {
        val jobId = "${kind.name}_${System.currentTimeMillis()}"
        synchronized(lock) {
            if (_activeJob.value != null) return null
            cancelListener = onCancelRequested
            val status = ActiveBackgroundJobStatus(
                jobId = jobId,
                kind = kind,
                title = title,
                processed = 0,
                total = total.coerceAtLeast(0),
                currentLabel = currentLabel,
            )
            _activeJob.value = status
            saveCheckpointLocked(context, status)
        }
        MangaBackgroundWorkService.startOrUpdate(context)
        return jobId
    }

    fun updateProgress(
        context: Context,
        jobId: String,
        processed: Int,
        total: Int,
        currentLabel: String,
    ) {
        val shouldNotify = synchronized(lock) {
            val cur = _activeJob.value
            if (cur == null || cur.jobId != jobId) return
            val next = cur.copy(
                processed = processed.coerceAtLeast(0),
                total = total.coerceAtLeast(0),
                currentLabel = currentLabel,
            )
            _activeJob.value = next
            saveCheckpointLocked(context, next)
            true
        }
        if (shouldNotify) {
            MangaBackgroundWorkService.startOrUpdate(context)
        }
    }

    fun requestCancel() {
        val legacyListener: (() -> Unit)?
        val pcJobId: String?
        val pcCancel: ((String) -> Unit)?
        synchronized(lock) {
            val cur = _activeJob.value
            if (cur != null) {
                _activeJob.value = cur.copy(cancelRequested = true)
            }
            legacyListener = cancelListener
            pcJobId = processCenterSummary?.takeIf { it.hasActiveJobs }?.primaryJobId
            pcCancel = processCenterCancelListener
        }
        legacyListener?.invoke()
        if (!pcJobId.isNullOrBlank() && pcCancel != null) {
            pcCancel(pcJobId)
        }
    }

    fun isCancelRequested(jobId: String): Boolean = synchronized(lock) {
        val cur = _activeJob.value
        cur != null && cur.jobId == jobId && cur.cancelRequested
    }

    fun releaseJob(context: Context, jobId: String) {
        var shouldStop = false
        synchronized(lock) {
            val cur = _activeJob.value
            if (cur != null && cur.jobId == jobId) {
                _activeJob.value = null
                cancelListener = null
                clearCheckpointLocked(context)
                shouldStop = processCenterSummary?.hasActiveJobs != true
            }
        }
        if (shouldStop) {
            MangaBackgroundWorkService.stop(context)
        }
    }

    fun readCheckpoint(context: Context): BackgroundWorkCheckpoint? {
        return try {
            val file = File(context.filesDir, "manga_bg_work_checkpoint.json")
            if (!file.exists()) return null
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            BackgroundWorkCheckpoint(
                kind = obj.optString("kind", ""),
                processed = obj.optInt("processed", 0),
                total = obj.optInt("total", 0),
                currentLabel = obj.optString("currentLabel", ""),
                updatedAtMs = obj.optLong("updatedAtMs", 0L),
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun saveCheckpointLocked(context: Context, status: ActiveBackgroundJobStatus) {
        try {
            val file = File(context.filesDir, "manga_bg_work_checkpoint.json")
            val obj = JSONObject().apply {
                put("kind", status.kind.name)
                put("processed", status.processed)
                put("total", status.total)
                put("currentLabel", status.currentLabel)
                put("updatedAtMs", System.currentTimeMillis())
            }
            file.writeText(obj.toString(), Charsets.UTF_8)
        } catch (_: Throwable) {
        }
    }

    private fun clearCheckpointLocked(context: Context) {
        try {
            File(context.filesDir, "manga_bg_work_checkpoint.json").delete()
        } catch (_: Throwable) {
        }
    }
}

class MangaBackgroundWorkService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                MangaBackgroundWorkCoordinator.requestCancel()
                val notification = buildCurrentNotification()
                if (notification != null) {
                    promoteForeground(notification)
                }
            }

            ACTION_STOP -> {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }

            else -> {
                val notification = buildCurrentNotification()
                if (notification == null) {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    promoteForeground(notification)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun buildCurrentNotification(): Notification? {
        val pc = MangaBackgroundWorkCoordinator.currentProcessCenterSummary()
        if (pc != null && pc.hasActiveJobs) {
            return buildProcessCenterNotification(pc)
        }
        val legacy = MangaBackgroundWorkCoordinator.activeJob.value
        return legacy?.let { buildNotification(it) }
    }

    private fun buildProcessCenterNotification(
        summary: com.example.process.ProcessCenterNotificationSummary,
    ): Notification {
        ensureNotificationChannel(this)
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            1001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelIntent = Intent(this, MangaBackgroundWorkService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            1002,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (summary.activeCount > 1) {
            "${summary.activeCount} active tasks • ${summary.primaryTitle}"
        } else {
            summary.primaryTitle.ifBlank { getString(R.string.app_name) }
        }
        val contentText = when {
            summary.stageOrFile.isNotBlank() && summary.progressPercent != null ->
                "${summary.progressPercent}% • ${summary.stageOrFile}"
            summary.stageOrFile.isNotBlank() -> summary.stageOrFile
            summary.progressPercent != null -> "${summary.progressPercent}%"
            else -> "Running in background"
        }
        val max = 100
        val progress = summary.progressPercent?.coerceIn(0, 100) ?: 0
        val indeterminate = summary.progressPercent == null
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(contentPendingIntent)
            .setProgress(max, progress, indeterminate)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.bg_work_cancel_action),
                cancelPendingIntent,
            )
            .build()
    }

    private fun promoteForeground(notification: Notification) {
        ensureNotificationChannel(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(status: ActiveBackgroundJobStatus): Notification {
        ensureNotificationChannel(this)
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            1001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = Intent(this, MangaBackgroundWorkService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            1002,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = getString(
            R.string.bg_work_running_title,
            status.title,
            status.processed,
            status.total.coerceAtLeast(1),
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(status.currentLabel.ifBlank { status.title })
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(contentPendingIntent)
            .setProgress(
                status.total.coerceAtLeast(1),
                status.processed.coerceIn(0, status.total.coerceAtLeast(1)),
                status.total <= 0,
            )
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (!status.cancelRequested) {
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.bg_work_cancel_action),
                cancelPendingIntent,
            )
        }
        return builder.build()
    }

    companion object {
        const val CHANNEL_ID = "bg_work_channel"
        const val NOTIFICATION_ID = 4201
        private const val ACTION_START_OR_UPDATE = "com.example.manga.action.BG_WORK_UPDATE"
        private const val ACTION_CANCEL = "com.example.manga.action.BG_WORK_CANCEL"
        private const val ACTION_STOP = "com.example.manga.action.BG_WORK_STOP"

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.bg_work_channel_name),
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = context.getString(R.string.bg_work_channel_desc)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        fun hasNotificationPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        fun startOrUpdate(context: Context) {
            try {
                ensureNotificationChannel(context)
                val intent = Intent(context, MangaBackgroundWorkService::class.java).apply {
                    action = ACTION_START_OR_UPDATE
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Throwable) {
                // Keep job running even if OS restricts background service start or notification permission is denied
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, MangaBackgroundWorkService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            } catch (_: Throwable) {
            }
        }
    }
}
