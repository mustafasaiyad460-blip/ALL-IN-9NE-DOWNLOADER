package com.example.data.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.domain.DownloadFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

/**
 * Saves downloaded MP4 videos directly into the device Gallery (Movies/AllInOneDownload)
 * and MP3 audio into Music/AllInOneDownload using MediaStore with zero broad permissions
 * on Android 10+ (API 29+), and safe fallback scanning on Android 7-9.
 */
object GallerySaver {
    private const val FOLDER_NAME = "AllInOneDownload"

    suspend fun saveToGallery(
        context: Context,
        sourceFile: File,
        displayTitle: String,
        format: DownloadFormat,
        extensionOverride: String? = null,
        mimeTypeOverride: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() == 0L) {
            return@withContext Result.failure(
                IllegalArgumentException("Media file is missing or empty.")
            )
        }

        val effectiveExt = extensionOverride?.takeIf { it.isNotBlank() } ?: format.extension
        val effectiveMime = mimeTypeOverride?.takeIf { it.isNotBlank() } ?: format.mimeType
        val cleanBase = displayTitle
            .replace(Regex("[^A-Za-z0-9 _-]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(48)
            .ifBlank { "Reel_${System.currentTimeMillis()}" }
        val fileName = "${cleanBase}_${System.currentTimeMillis() % 10000}.$effectiveExt"

        return@withContext try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveViaMediaStoreApi29(context, sourceFile, fileName, format, effectiveMime)
            } else {
                saveViaLegacyDirectory(context, sourceFile, fileName, format, effectiveMime)
            }
        } catch (e: SecurityException) {
            Result.failure(IllegalStateException("Storage permission denied on this device version."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Publishes a completed DownloadManager URI (content:// or file://) into the Gallery
     * (Movies/AllInOneDownload or Music/AllInOneDownload) using MediaStore on Android 10+.
     */
    suspend fun saveUriToGallery(
        context: Context,
        sourceUri: Uri,
        displayTitle: String,
        format: DownloadFormat
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanBase = displayTitle
            .replace(Regex("[^A-Za-z0-9 _-]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(48)
            .ifBlank { "Video_${System.currentTimeMillis()}" }
        val fileName = "${cleanBase}_${System.currentTimeMillis() % 10000}.${format.extension}"

        return@withContext try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val isAudio = format.isAudio
                val isImage = format.isImage
                val collection: Uri = when {
                    isAudio -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    isImage -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    else -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                }
                val relativePath = when {
                    isAudio -> "${Environment.DIRECTORY_MUSIC}/$FOLDER_NAME"
                    isImage -> "${Environment.DIRECTORY_PICTURES}/$FOLDER_NAME"
                    else -> "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME"
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, format.mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val destUri = resolver.insert(collection, values)
                    ?: return@withContext Result.failure(IllegalStateException("Could not create Gallery entry."))
                try {
                    val inputStream = resolver.openInputStream(sourceUri)
                        ?: throw IllegalStateException("Could not read downloaded file.")
                    val outStream = resolver.openOutputStream(destUri)
                        ?: throw IllegalStateException("Could not open Gallery output stream.")
                    inputStream.use { input ->
                        outStream.use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                            }
                            output.flush()
                        }
                    }
                    resolver.update(destUri, ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }, null, null)
                    Result.success(destUri.toString())
                } catch (e: Exception) {
                    runCatching { resolver.delete(destUri, null, null) }
                    Result.failure(e)
                }
            } else {
                val filePath = sourceUri.path
                if (!filePath.isNullOrBlank() && File(filePath).exists()) {
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(filePath),
                        arrayOf(format.mimeType),
                        null
                    )
                    Result.success(sourceUri.toString())
                } else {
                    Result.failure(IllegalStateException("Downloaded file path is unavailable."))
                }
            }
        } catch (e: SecurityException) {
            Result.failure(IllegalStateException("Storage permission denied while saving to Gallery."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun saveViaMediaStoreApi29(
        context: Context,
        sourceFile: File,
        fileName: String,
        format: DownloadFormat,
        mimeType: String = format.mimeType
    ): Result<String> {
        val resolver = context.contentResolver
        val isAudio = format.isAudio
        val isImage = format.isImage
        val collection: Uri = when {
            isAudio -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            isImage -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relativePath = when {
            isAudio -> "${Environment.DIRECTORY_MUSIC}/$FOLDER_NAME"
            isImage -> "${Environment.DIRECTORY_PICTURES}/$FOLDER_NAME"
            else -> "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = resolver.insert(collection, values)
            ?: return Result.failure(IllegalStateException("Could not create Gallery entry."))

        return try {
            val outStream = resolver.openOutputStream(uri)
                ?: throw IllegalStateException("Could not open Gallery output stream.")
            outStream.use { output ->
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, publishValues, null, null)
            Result.success(uri.toString())
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            Result.failure(e)
        }
    }

    @Suppress("DEPRECATION")
    private fun saveViaLegacyDirectory(
        context: Context,
        sourceFile: File,
        fileName: String,
        format: DownloadFormat,
        mimeType: String = format.mimeType
    ): Result<String> {
        val baseDir = Environment.getExternalStoragePublicDirectory(
            when {
                format.isAudio -> Environment.DIRECTORY_MUSIC
                format.isImage -> Environment.DIRECTORY_PICTURES
                else -> Environment.DIRECTORY_MOVIES
            }
        )
        val targetDir = File(baseDir, FOLDER_NAME).apply { mkdirs() }
        val targetFile = File(targetDir, fileName)
        sourceFile.copyTo(targetFile, overwrite = true)

        MediaScannerConnection.scanFile(
            context,
            arrayOf(targetFile.absolutePath),
            arrayOf(mimeType),
            null
        )
        return Result.success(Uri.fromFile(targetFile).toString())
    }
}
