package com.example.browser

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import com.example.data.db.DownloadEntity

enum class DownloadStatus {
    PENDING,
    RUNNING,
    PAUSED,
    SUCCESSFUL,
    FAILED,
}

data class DownloadItemUi(
    val id: Long,
    val fileName: String,
    val url: String,
    val mimeType: String,
    val status: DownloadStatus,
    val progressPercent: Int?,
    val downloadedBytes: Long,
    val totalBytes: Long,
)

sealed interface EnqueueDownloadResult {
    data class Started(val downloadId: Long, val fileName: String) : EnqueueDownloadResult
    data class UnsupportedScheme(val scheme: String) : EnqueueDownloadResult
    data object Failed : EnqueueDownloadResult
}

class DownloadController(private val context: Context) {
    private val downloadManager: DownloadManager?
        get() = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager

    fun enqueueDownload(
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?,
    ): EnqueueDownloadResult {
        if (!UrlUtils.isHttpOrHttps(url)) {
            val scheme = url.substringBefore(':', "unknown")
            return EnqueueDownloadResult.UnsupportedScheme(scheme)
        }
        val manager = downloadManager ?: return EnqueueDownloadResult.Failed

        return try {
            val guessedName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                .ifBlank { "download_${System.currentTimeMillis()}" }
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(guessedName)
                setDescription(UrlUtils.displayHostOrUrl(url))
                if (!mimeType.isNullOrBlank()) {
                    setMimeType(mimeType)
                }
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookies)
                }
                if (userAgent.isNotBlank()) {
                    addRequestHeader("User-Agent", userAgent)
                }
                setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, guessedName)
                } else {
                    setDestinationInExternalFilesDir(
                        context,
                        Environment.DIRECTORY_DOWNLOADS,
                        guessedName,
                    )
                }
            }
            val downloadId = manager.enqueue(request)
            EnqueueDownloadResult.Started(downloadId = downloadId, fileName = guessedName)
        } catch (_: Exception) {
            EnqueueDownloadResult.Failed
        }
    }

    fun queryDownloadStatuses(records: List<DownloadEntity>): List<DownloadItemUi> {
        if (records.isEmpty()) return emptyList()
        val manager = downloadManager
        val statusMap = HashMap<Long, Triple<DownloadStatus, Long, Long>>()

        if (manager != null) {
            val ids = records.map { it.downloadManagerId }.toLongArray()
            val query = DownloadManager.Query().setFilterById(*ids)
            manager.query(query)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DownloadManager.COLUMN_ID)
                val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val downloadedIdx =
                    cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                while (cursor.moveToNext()) {
                    if (idIdx < 0 || statusIdx < 0) continue
                    val id = cursor.getLong(idIdx)
                    val rawStatus = cursor.getInt(statusIdx)
                    val downloaded = if (downloadedIdx >= 0) cursor.getLong(downloadedIdx) else 0L
                    val total = if (totalIdx >= 0) cursor.getLong(totalIdx) else -1L
                    val status = when (rawStatus) {
                        DownloadManager.STATUS_PENDING -> DownloadStatus.PENDING
                        DownloadManager.STATUS_RUNNING -> DownloadStatus.RUNNING
                        DownloadManager.STATUS_PAUSED -> DownloadStatus.PAUSED
                        DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus.SUCCESSFUL
                        DownloadManager.STATUS_FAILED -> DownloadStatus.FAILED
                        else -> DownloadStatus.FAILED
                    }
                    statusMap[id] = Triple(status, downloaded, total)
                }
            }
        }

        return records.map { record ->
            val info = statusMap[record.downloadManagerId]
            val status = info?.first ?: DownloadStatus.FAILED
            val downloaded = info?.second ?: 0L
            val total = info?.third ?: -1L
            val percent = if (total > 0L && downloaded >= 0L) {
                ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
            } else {
                null
            }
            DownloadItemUi(
                id = record.downloadManagerId,
                fileName = record.fileName,
                url = record.url,
                mimeType = record.mimeType,
                status = status,
                progressPercent = percent,
                downloadedBytes = downloaded,
                totalBytes = total,
            )
        }
    }

    fun openDownload(downloadId: Long, mimeType: String): Boolean {
        val manager = downloadManager ?: return false
        return try {
            val uri = manager.getUriForDownloadedFile(downloadId) ?: return false
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
