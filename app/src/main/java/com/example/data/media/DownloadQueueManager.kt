package com.example.data.media

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import com.example.data.ReelRepository
import com.example.data.local.SavedReelEntity
import com.example.domain.DownloadFormat
import com.example.domain.DownloadStatus
import com.example.domain.DownloadTask
import com.example.domain.ReelMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

class DownloadQueueManager(
    private val context: Context,
    private val repository: ReelRepository,
    private val scope: CoroutineScope,
    private val onGallerySaved: (title: String, success: Boolean, message: String) -> Unit = { _, _, _ -> }
) {
    // High-throughput pooled OkHttp client used if system DownloadManager cannot handle a stream
    private val httpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private var activeJob: Job? = null
    private var activeTaskId: String? = null
    private val activeSystemDownloadIds = mutableMapOf<String, Long>()
    private var autoSaveToGalleryProvider: () -> Boolean = { true }

    fun setAutoSaveToGalleryProvider(provider: () -> Boolean) {
        autoSaveToGalleryProvider = provider
    }

    fun enqueue(metadata: ReelMetadata, format: DownloadFormat): DownloadTask {
        val task = DownloadTask(
            id = UUID.randomUUID().toString(),
            metadata = metadata,
            format = format,
            status = DownloadStatus.QUEUED,
            totalBytes = metadata.estimatedSizeBytes(format)
        )
        _tasks.update { listOf(task) + it }
        kickQueue()
        return task
    }

    fun cancel(taskId: String) {
        activeSystemDownloadIds.remove(taskId)?.let { dmId ->
            SystemDownloadHelper.cancel(context, dmId)
        }
        if (activeTaskId == taskId) {
            activeJob?.cancel()
            activeJob = null
            activeTaskId = null
        }
        updateTask(taskId) {
            it.copy(status = DownloadStatus.CANCELLED, speedBytesPerSec = 0L)
        }
        kickQueue()
    }

    fun retry(taskId: String) {
        updateTask(taskId) {
            it.copy(
                status = DownloadStatus.QUEUED,
                progress = 0f,
                bytesDownloaded = 0L,
                speedBytesPerSec = 0L,
                errorMessage = null
            )
        }
        kickQueue()
    }

    fun remove(taskId: String) {
        activeSystemDownloadIds.remove(taskId)?.let { dmId ->
            SystemDownloadHelper.cancel(context, dmId)
        }
        if (activeTaskId == taskId) {
            activeJob?.cancel()
            activeJob = null
            activeTaskId = null
        }
        _tasks.update { list -> list.filterNot { it.id == taskId } }
        kickQueue()
    }

    fun clearFinished() {
        _tasks.update { list ->
            list.filter { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING }
        }
    }

    private fun kickQueue() {
        if (activeJob?.isActive == true) return
        val next = _tasks.value.lastOrNull { it.status == DownloadStatus.QUEUED } ?: return
        activeTaskId = next.id
        activeJob = scope.launch {
            runDownloadTask(next)
            activeJob = null
            activeTaskId = null
            kickQueue()
        }
    }

    private suspend fun runDownloadTask(task: DownloadTask) {
        updateTask(task.id) {
            it.copy(status = DownloadStatus.DOWNLOADING, errorMessage = null)
        }
        try {
            val streamUrl = task.metadata.mediaUrlFor(task.format)
            if (streamUrl.isNullOrBlank()) {
                // Never generate fake/simulated downloads for missing streams!
                throw IllegalStateException(
                    if (task.metadata.isDemo) {
                        "Demo sample items have no real video stream. Paste a real video link or open it in the Browser Extractor."
                    } else {
                        "No direct playable video stream URL found for this link. Open the page in the Browser Extractor or connect an Extractor API in Settings."
                    }
                )
            }
            if (!streamUrl.startsWith("https://", ignoreCase = true) &&
                !streamUrl.startsWith("http://", ignoreCase = true)
            ) {
                throw IllegalStateException("Unsupported video URL scheme.")
            }

            val isGoogleVideoStream = streamUrl.contains("googlevideo.com", ignoreCase = true)
            val savedEntity = when {
                task.metadata.needsAdaptiveMux(task.format) -> {
                    try {
                        runAdaptiveMuxedDownload(task)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        val fallbackUrl = task.metadata.progressiveVideoUrl
                            ?: throw IllegalStateException("Could not merge high-quality YouTube video & audio streams.")
                        runRealHttpDownloadWithRetry(task, fallbackUrl)
                    }
                }
                isGoogleVideoStream -> {
                    // Use OkHttp directly for googlevideo.com so client-matched User-Agent is guaranteed
                    runRealHttpDownloadWithRetry(task, streamUrl)
                }
                else -> {
                    // Primary real pipeline: Android DownloadManager (notification + Downloads/AllInOneDownload + MediaStore Gallery copy).
                    // Fallback real pipeline: OkHttp direct streaming + GallerySaver (if DownloadManager rejects the CDN or throws).
                    try {
                        runSystemDownloadManager(task, streamUrl)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        runRealHttpDownloadWithRetry(task, streamUrl)
                    }
                }
            }

            val insertedId = repository.saveReel(savedEntity)
            val savedToGallery = !savedEntity.galleryUri.isNullOrBlank()
            updateTask(task.id) {
                it.copy(
                    status = DownloadStatus.COMPLETED,
                    progress = 1f,
                    bytesDownloaded = savedEntity.fileSizeBytes,
                    totalBytes = savedEntity.fileSizeBytes,
                    speedBytesPerSec = 0L,
                    savedReelId = insertedId,
                    savedToGallery = savedToGallery
                )
            }
            if (savedToGallery) {
                onGallerySaved(
                    savedEntity.title,
                    true,
                    "Saved to Downloads & Gallery (AllInOneDownload)"
                )
            }
        } catch (_: CancellationException) {
            activeSystemDownloadIds.remove(task.id)?.let { dmId ->
                SystemDownloadHelper.cancel(context, dmId)
            }
            updateTask(task.id) {
                if (it.status == DownloadStatus.DOWNLOADING) {
                    it.copy(status = DownloadStatus.CANCELLED, speedBytesPerSec = 0L)
                } else it
            }
        } catch (e: Exception) {
            updateTask(task.id) {
                it.copy(
                    status = DownloadStatus.FAILED,
                    speedBytesPerSec = 0L,
                    errorMessage = e.localizedMessage ?: "Download failed. Tap Retry."
                )
            }
        }
    }

    private suspend fun runSystemDownloadManager(
        task: DownloadTask,
        streamUrl: String
    ): SavedReelEntity = withContext(Dispatchers.IO) {
        val downloadId = SystemDownloadHelper.enqueueDownload(
            context = context,
            streamUrl = streamUrl,
            title = task.metadata.title,
            shortcode = task.metadata.shortcode,
            format = task.format,
            refererUrl = task.metadata.refererUrl,
            userAgent = task.metadata.downloadUserAgent
        )
        activeSystemDownloadIds[task.id] = downloadId

        var lastBytes = 0L
        var lastTick = System.currentTimeMillis()
        val deadline = System.currentTimeMillis() + 10 * 60 * 1000L // 10 min safety cap

        try {
            while (System.currentTimeMillis() < deadline) {
                val info = SystemDownloadHelper.queryProgress(context, downloadId)
                    ?: throw IllegalStateException("Download was removed from system manager.")

                val now = System.currentTimeMillis()
                val elapsed = (now - lastTick).coerceAtLeast(1L)
                val speed = if (info.bytesDownloaded > lastBytes) {
                    ((info.bytesDownloaded - lastBytes) * 1000L) / elapsed
                } else 0L
                val total = if (info.totalBytes > 0L) info.totalBytes else task.metadata.estimatedSizeBytes(task.format)
                val progress = if (total > 0L) {
                    (info.bytesDownloaded.toFloat() / total.toFloat()).coerceIn(0f, 0.99f)
                } else 0f

                when (info.status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        val localUriString = info.localUri
                            ?: throw IllegalStateException("Downloaded file URI missing.")
                        val parsedUri = Uri.parse(localUriString)
                        val filePath = if (parsedUri.scheme == "file") parsedUri.path else null
                        val finalSize = (filePath?.let { File(it).length() } ?: info.bytesDownloaded)
                            .coerceAtLeast(info.bytesDownloaded)

                        var exportedGalleryUri: String? = localUriString
                        if (autoSaveToGalleryProvider()) {
                            GallerySaver.saveUriToGallery(
                                context = context,
                                sourceUri = parsedUri,
                                displayTitle = task.metadata.title,
                                format = task.format
                            ).onSuccess { mediaStoreUri ->
                                exportedGalleryUri = mediaStoreUri
                            }.onFailure { err ->
                                onGallerySaved(
                                    task.metadata.title,
                                    false,
                                    err.localizedMessage ?: "Saved in Downloads folder (Gallery copy skipped)"
                                )
                            }
                        }

                        return@withContext SavedReelEntity(
                            canonicalUrl = task.metadata.canonicalUrl,
                            originalUrl = task.metadata.originalUrl,
                            shortcode = task.metadata.shortcode,
                            title = task.metadata.title,
                            creatorHandle = task.metadata.creatorHandle,
                            caption = task.metadata.caption,
                            durationSeconds = task.metadata.durationSeconds,
                            formatId = task.format.id,
                            fileSizeBytes = finalSize,
                            localFilePath = filePath,
                            galleryUri = exportedGalleryUri,
                            thumbnailUrl = task.metadata.thumbnailUrl,
                            thumbnailResName = task.metadata.thumbnailResName,
                            isDemo = false,
                            categoryTag = task.metadata.suggestedCategory ?: "Uncategorized",
                            downloadedAt = System.currentTimeMillis()
                        )
                    }
                    DownloadManager.STATUS_FAILED -> {
                        throw IllegalStateException(
                            SystemDownloadHelper.humanReadableFailureReason(info.reason)
                        )
                    }
                    DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED -> {
                        updateTask(task.id) {
                            it.copy(
                                progress = progress,
                                bytesDownloaded = info.bytesDownloaded,
                                totalBytes = total.coerceAtLeast(info.bytesDownloaded),
                                speedBytesPerSec = speed
                            )
                        }
                        if (elapsed >= 350L) {
                            lastBytes = info.bytesDownloaded
                            lastTick = now
                        }
                    }
                }
                delay(400L)
            }
            throw IllegalStateException("Download timed out waiting for server response.")
        } finally {
            activeSystemDownloadIds.remove(task.id)
        }
    }

    private suspend fun runRealHttpDownloadWithRetry(
        task: DownloadTask,
        streamUrl: String
    ): SavedReelEntity {
        var lastError: Exception? = null
        repeat(2) { attempt ->
            try {
                return runRealHttpDownload(task, streamUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                if (attempt == 0) delay(500L)
            }
        }
        throw lastError ?: IllegalStateException("Download failed after retry.")
    }

    private suspend fun runAdaptiveMuxedDownload(task: DownloadTask): SavedReelEntity =
        withContext(Dispatchers.IO) {
            val videoUrl = task.metadata.adaptiveVideoUrlFor(task.format)
                ?: throw IllegalStateException("Adaptive video URL missing.")
            val audioUrl = task.metadata.adaptiveAudioUrlM4a
                ?: throw IllegalStateException("Adaptive audio URL missing.")

            val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
            val tempDir = File(context.cacheDir, "mux_tmp").apply { mkdirs() }
            val token = "${task.metadata.shortcode}_${System.currentTimeMillis() % 100000}"
            val tempVideo = File(tempDir, "${token}_video.mp4")
            val tempAudio = File(tempDir, "${token}_audio.m4a")
            val safeName = SystemDownloadHelper.buildSafeFileName(
                task.metadata.title,
                task.metadata.shortcode,
                "mp4"
            )
            val outputFile = File(downloadsDir, safeName)

            try {
                // Phase 1: Download adaptive H.264 video (0% -> 76%)
                streamUrlToFile(
                    task = task,
                    streamUrl = videoUrl,
                    targetFile = tempVideo,
                    progressStart = 0f,
                    progressEnd = 0.76f
                )
                // Phase 2: Download adaptive AAC audio (76% -> 94%)
                streamUrlToFile(
                    task = task,
                    streamUrl = audioUrl,
                    targetFile = tempAudio,
                    progressStart = 0.76f,
                    progressEnd = 0.94f
                )
                // Phase 3: Lossless native MP4 mux (94% -> 99%)
                updateTask(task.id) {
                    it.copy(progress = 0.96f, speedBytesPerSec = 0L)
                }
                val muxed = MediaMuxerHelper.muxVideoAndAudio(tempVideo, tempAudio, outputFile)
                if (!muxed) {
                    throw IllegalStateException("Failed to merge video and audio tracks on device.")
                }

                var exportedGalleryUri: String? = null
                if (autoSaveToGalleryProvider()) {
                    GallerySaver.saveToGallery(
                        context = context,
                        sourceFile = outputFile,
                        displayTitle = task.metadata.title,
                        format = task.format,
                        extensionOverride = "mp4",
                        mimeTypeOverride = "video/mp4"
                    ).onSuccess { uri ->
                        exportedGalleryUri = uri
                    }.onFailure { err ->
                        onGallerySaved(
                            task.metadata.title,
                            false,
                            err.localizedMessage ?: "Saved in app library (Gallery export skipped)"
                        )
                    }
                }

                SavedReelEntity(
                    canonicalUrl = task.metadata.canonicalUrl,
                    originalUrl = task.metadata.originalUrl,
                    shortcode = task.metadata.shortcode,
                    title = task.metadata.title,
                    creatorHandle = task.metadata.creatorHandle,
                    caption = task.metadata.caption,
                    durationSeconds = task.metadata.durationSeconds,
                    formatId = task.format.id,
                    fileSizeBytes = outputFile.length(),
                    localFilePath = outputFile.absolutePath,
                    galleryUri = exportedGalleryUri,
                    thumbnailUrl = task.metadata.thumbnailUrl,
                    thumbnailResName = task.metadata.thumbnailResName,
                    isDemo = false,
                    categoryTag = task.metadata.suggestedCategory ?: "Uncategorized",
                    downloadedAt = System.currentTimeMillis()
                )
            } finally {
                runCatching { tempVideo.delete() }
                runCatching { tempAudio.delete() }
            }
        }

    private fun streamUrlToFile(
        task: DownloadTask,
        streamUrl: String,
        targetFile: File,
        progressStart: Float,
        progressEnd: Float
    ): Long {
        val effectiveUa = task.metadata.downloadUserAgent?.takeIf { it.isNotBlank() }
            ?: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        val requestBuilder = Request.Builder()
            .url(streamUrl)
            .header("Accept", "*/*")
            .header("User-Agent", effectiveUa)
            .get()
        if (!task.metadata.refererUrl.isNullOrBlank()) {
            requestBuilder.header("Referer", task.metadata.refererUrl)
        }

        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Media server returned HTTP ${response.code} while downloading video.")
            }
            val body = response.body ?: throw IllegalStateException("Empty response body from media server.")
            val contentType = body.contentType()?.toString().orEmpty()
            if (contentType.contains("text/html", ignoreCase = true)) {
                throw IllegalStateException("Server returned a web page instead of a media file.")
            }
            val contentLength = body.contentLength().takeIf { it > 0L }
                ?: task.metadata.estimatedSizeBytes(task.format)

            var downloaded = 0L
            var windowBytes = 0L
            var lastTick = System.currentTimeMillis()

            body.byteStream().use { input ->
                BufferedOutputStream(FileOutputStream(targetFile), 64 * 1024).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        windowBytes += read

                        val now = System.currentTimeMillis()
                        val elapsed = now - lastTick
                        if (elapsed >= 150L) {
                            val speed = (windowBytes * 1000L) / elapsed.coerceAtLeast(1L)
                            val frac = (downloaded.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                            val scaled = progressStart + (progressEnd - progressStart) * frac
                            updateTask(task.id) {
                                it.copy(
                                    progress = scaled.coerceIn(0f, 0.98f),
                                    bytesDownloaded = downloaded,
                                    totalBytes = contentLength.coerceAtLeast(downloaded),
                                    speedBytesPerSec = speed
                                )
                            }
                            windowBytes = 0L
                            lastTick = now
                        }
                    }
                    output.flush()
                }
            }

            if (downloaded < 1024L) {
                targetFile.delete()
                throw IllegalStateException("Downloaded file was too small to be a valid media stream.")
            }
            return downloaded
        }
    }

    private suspend fun runRealHttpDownload(
        task: DownloadTask,
        streamUrl: String
    ): SavedReelEntity = withContext(Dispatchers.IO) {
        val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
        val isM4aAudio = task.format.isAudio &&
            (streamUrl.contains("mime=audio%2fmp4", true) ||
                streamUrl.contains("mime=audio/mp4", true) ||
                streamUrl.contains(".m4a", true))
        val effectiveExt = if (isM4aAudio) "m4a" else task.format.extension
        val effectiveMime = if (isM4aAudio) "audio/mp4" else task.format.mimeType

        val safeName = SystemDownloadHelper.buildSafeFileName(
            task.metadata.title,
            task.metadata.shortcode,
            effectiveExt
        )
        val targetFile = File(downloadsDir, safeName)

        val downloaded = streamUrlToFile(
            task = task,
            streamUrl = streamUrl,
            targetFile = targetFile,
            progressStart = 0f,
            progressEnd = 0.96f
        )

        var exportedGalleryUri: String? = null
        if (autoSaveToGalleryProvider()) {
            GallerySaver.saveToGallery(
                context = context,
                sourceFile = targetFile,
                displayTitle = task.metadata.title,
                format = task.format,
                extensionOverride = effectiveExt,
                mimeTypeOverride = effectiveMime
            ).onSuccess { uri ->
                exportedGalleryUri = uri
            }.onFailure { err ->
                onGallerySaved(
                    task.metadata.title,
                    false,
                    err.localizedMessage ?: "Saved in app library (Gallery export skipped)"
                )
            }
        }

        SavedReelEntity(
            canonicalUrl = task.metadata.canonicalUrl,
            originalUrl = task.metadata.originalUrl,
            shortcode = task.metadata.shortcode,
            title = task.metadata.title,
            creatorHandle = task.metadata.creatorHandle,
            caption = task.metadata.caption,
            durationSeconds = task.metadata.durationSeconds,
            formatId = task.format.id,
            fileSizeBytes = targetFile.length().coerceAtLeast(downloaded),
            localFilePath = targetFile.absolutePath,
            galleryUri = exportedGalleryUri,
            thumbnailUrl = task.metadata.thumbnailUrl,
            thumbnailResName = task.metadata.thumbnailResName,
            isDemo = false,
            categoryTag = task.metadata.suggestedCategory ?: "Uncategorized",
            downloadedAt = System.currentTimeMillis()
        )
    }

    private fun updateTask(taskId: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list ->
            list.map { if (it.id == taskId) transform(it) else it }
        }
    }
}
