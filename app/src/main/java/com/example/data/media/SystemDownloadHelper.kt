package com.example.data.media

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import com.example.domain.DownloadFormat

data class SystemDownloadProgress(
    val status: Int,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val localUri: String?,
    val reason: Int
)

/**
 * Wraps Android's privileged DownloadManager so real MP4/MP3 files download into
 * Downloads/AllInOneDownload with system notifications and zero broad storage permissions
 * on Android 10+.
 */
object SystemDownloadHelper {
    const val SUBFOLDER_NAME = "AllInOneDownload"

    fun buildSafeFileName(title: String, shortcode: String, extension: String): String {
        val cleanBase = title
            .replace(Regex("[^A-Za-z0-9 _-]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(42)
            .ifBlank { "Video_$shortcode" }
        return "${cleanBase}_${System.currentTimeMillis() % 100000}.$extension"
    }

    fun enqueueDownload(
        context: Context,
        streamUrl: String,
        title: String,
        shortcode: String,
        format: DownloadFormat,
        refererUrl: String? = null,
        userAgent: String? = null
    ): Long {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val fileName = buildSafeFileName(title, shortcode, format.extension)
        val effectiveUa = userAgent?.takeIf { it.isNotBlank() }
            ?: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        val request = DownloadManager.Request(Uri.parse(streamUrl))
            .setTitle(title.ifBlank { fileName })
            .setDescription("Downloading ${format.shortLabel} to $SUBFOLDER_NAME")
            .setMimeType(format.mimeType)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
            .addRequestHeader("User-Agent", effectiveUa)
            .addRequestHeader("Accept", "*/*")

        if (!refererUrl.isNullOrBlank()) {
            request.addRequestHeader("Referer", refererUrl)
        }

        val targetDirType = when {
            format.isAudio -> Environment.DIRECTORY_MUSIC
            format.isImage -> Environment.DIRECTORY_PICTURES
            else -> Environment.DIRECTORY_DOWNLOADS
        }
        request.setDestinationInExternalPublicDir(targetDirType, "$SUBFOLDER_NAME/$fileName")
        @Suppress("DEPRECATION")
        request.allowScanningByMediaScanner()

        return dm.enqueue(request)
    }

    fun queryProgress(context: Context, downloadId: Long): SystemDownloadProgress? {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val query = DownloadManager.Query().setFilterById(downloadId)
        dm.query(query)?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val bytesIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val uriIdx = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
            val reasonIdx = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)

            return SystemDownloadProgress(
                status = if (statusIdx >= 0) cursor.getInt(statusIdx) else DownloadManager.STATUS_FAILED,
                bytesDownloaded = if (bytesIdx >= 0) cursor.getLong(bytesIdx).coerceAtLeast(0L) else 0L,
                totalBytes = if (totalIdx >= 0) cursor.getLong(totalIdx) else -1L,
                localUri = if (uriIdx >= 0) cursor.getString(uriIdx) else null,
                reason = if (reasonIdx >= 0) cursor.getInt(reasonIdx) else 0
            )
        }
        return null
    }

    fun cancel(context: Context, downloadId: Long) {
        runCatching {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.remove(downloadId)
        }
    }

    fun humanReadableFailureReason(reason: Int): String = when (reason) {
        DownloadManager.ERROR_CANNOT_RESUME -> "Download could not be resumed. Tap Retry."
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Storage is unavailable on this device."
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "File already exists in Downloads."
        DownloadManager.ERROR_FILE_ERROR -> "Could not write video file to device storage."
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "Connection interrupted while transferring video."
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough free storage space to save this video."
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Video link redirected too many times."
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "Server rejected this video download request."
        in 400..599 -> "Media server returned HTTP $reason (link may have expired)."
        else -> "Download failed (code $reason). Tap Retry or re-open in Browser Extractor."
    }
}
