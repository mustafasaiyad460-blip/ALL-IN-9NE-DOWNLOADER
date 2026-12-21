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
    private val onGallerySaved: (title: String, success: Boolean, message: String) -> Unit = { _, _, _ -> },
    private val freshMetadataRefresher: (suspend (ReelMetadata, DownloadFormat, Set<String>) -> ReelMetadata?)? = null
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

    private fun isHttp403Error(error: Throwable): Boolean {
        val msg = error.message.orEmpty()
        return msg.contains("HTTP 403", ignoreCase = true) ||
            msg.contains("returned 403", ignoreCase = true) ||
            msg.contains("forbidden", ignoreCase = true)
    }

    private suspend fun runDownloadTask(task: DownloadTask) {
        updateTask(task.id) {
            it.copy(status = DownloadStatus.DOWNLOADING, errorMessage = null)
        }
        try {
            // Always fetch a fresh stream URL right before starting download to avoid expired tokens
            // and automatically route through a backend proxy if configured in Settings.
            val canRefresh = freshMetadataRefresher != null &&
                !task.metadata.isDemo &&
                !task.metadata.isDirectMedia &&
                !task.metadata.isImagePost
            var activeMeta = if (canRefresh) {
                runCatching {
                    freshMetadataRefresher?.invoke(task.metadata, task.format, emptySet())
                }.getOrNull() ?: task.metadata
            } else {
                task.metadata
            }

            val triedClients = mutableSetOf<String>()
            var savedEntity: SavedReelEntity? = null
            var lastError: Exception? = null

            for (attempt in 0..2) {
                val activeTask = task.copy(metadata = activeMeta)
                try {
                    savedEntity = executeSingleAttempt(activeTask)
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    val isDirectGoogleVideo = !activeMeta.isProxiedByBackend &&
                        (activeMeta.mediaUrlFor(task.format)?.contains("googlevideo.com", ignoreCase = true) == true ||
                            e.message.orEmpty().contains("YouTube", ignoreCase = true))

                    if (isHttp403Error(e) && isDirectGoogleVideo) {
                        activeMeta.sourceClientName?.let { triedClients.add(it) }
                        val rotatedMeta = if (attempt < 2 && freshMetadataRefresher != null) {
                            runCatching {
                                freshMetadataRefresher?.invoke(activeMeta, task.format, triedClients.toSet())
                            }.getOrNull()
                        } else null

                        val rotatedUrl = rotatedMeta?.mediaUrlFor(task.format)
                        val changedClientOrProxy = rotatedMeta != null && (
                            rotatedMeta.isProxiedByBackend ||
                                rotatedMeta.sourceClientName !in triedClients ||
                                rotatedUrl != activeMeta.mediaUrlFor(task.format)
                            )
                        if (changedClientOrProxy && rotatedMeta != null) {
                            activeMeta = rotatedMeta
                            continue
                        }

                        throw IllegalStateException(
                            "YouTube blocked direct download (HTTP 403). Connect a yt-dlp or Cobalt backend proxy in Settings to stream videos from the same IP."
                        )
                    }
                    throw e
                }
            }

            val finalEntity = savedEntity
                ?: throw (lastError ?: IllegalStateException("Download failed. Tap Retry."))

            val insertedId = repository.saveReel(finalEntity)
            val savedToGallery = !finalEntity.galleryUri.isNullOrBlank()
            updateTask(task.id) {
                it.copy(
                    status = DownloadStatus.COMPLETED,
                    progress = 1f,
                    bytesDownloaded = finalEntity.fileSizeBytes,
                    totalBytes = finalEntity.fileSizeBytes,
                    speedBytesPerSec = 0L,
                    savedReelId = insertedId,
                    savedToGallery = savedToGallery
                )
            }
            if (savedToGallery) {
                onGallerySaved(
                    finalEntity.title,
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

    private suspend fun executeSingleAttempt(task: DownloadTask): SavedReelEntity {
        val streamUrl = task.metadata.mediaUrlFor(task.format)
        if (streamUrl.isNullOrBlank()) {
            // Never generate fake/simulated downloads for missing streams!
            throw IllegalStateException(
                if (task.metadata.isDemo) {
                    "Demo sample items have no real video stream. Paste a real video link or open it in the Browser Extractor."
                } else {
                    "No direct playable video stream URL found for this link. Connect a yt-dlp / Cobalt backend proxy in Settings or open the Browser Extractor."
                }
            )
        }
        if (!streamUrl.startsWith("https://", ignoreCase = true) &&
            !streamUrl.startsWith("http://", ignoreCase = true)
        ) {
            throw IllegalStateException("Unsupported video URL scheme.")
        }

        val isGoogleVideoStream = streamUrl.contains("googlevideo.com", ignoreCase = true)
        return when {
            task.metadata.isProxiedByBackend -> {
                // Backend proxy handles same-IP fetching and server-side audio+video merging cleanly.
                runRealHttpDownloadWithRetry(task, streamUrl)
            }
            task.metadata.needsAdaptiveMux(task.format) -> {
                try {
                    runAdaptiveMuxedDownload(task)
                } catch (e: CancellationException) {
                    throw e
                } catch (muxErr: Exception) {
                    if (isHttp403Error(muxErr)) throw muxErr
                    val fallbackUrl = task.metadata.progressiveVideoUrl
                    if (!fallbackUrl.isNullOrBlank()) {
                        runRealHttpDownloadWithRetry(task, fallbackUrl)
                    } else {
                        throw IllegalStateException(
                            muxErr.message ?: "Failed to merge YouTube video and audio streams."
                        )
                    }
                }
            }
            isGoogleVideoStream -> {
                // Use OkHttp directly for googlevideo.com so client-matched User-Agent & chunked Range work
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
            val opt = task.metadata.optionFor(task.format)
            val videoUrl = task.metadata.adaptiveVideoUrlFor(task.format)
                ?: throw IllegalStateException("Adaptive video URL missing for ${task.format.shortLabel}.")
            val audioUrl = task.metadata.adaptiveAudioUrlFor(task.format)
                ?: throw IllegalStateException("Adaptive audio URL missing for ${task.format.shortLabel}.")
            val isWebm = opt?.containerExt.equals("webm", ignoreCase = true)
            val outExt = if (isWebm) "webm" else "mp4"
            val outMime = if (isWebm) "video/webm" else "video/mp4"

            val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
            val tempDir = File(context.cacheDir, "mux_tmp").apply { mkdirs() }
            val token = "${task.metadata.shortcode}_${System.currentTimeMillis() % 100000}"
            val tempVideo = File(tempDir, "${token}_video.$outExt")
            val tempAudio = File(tempDir, if (isWebm) "${token}_audio.webm" else "${token}_audio.m4a")
            val safeName = SystemDownloadHelper.buildSafeFileName(
                task.metadata.title,
                task.metadata.shortcode,
                outExt
            )
            val outputFile = File(downloadsDir, safeName)

            try {
                // Phase 1: Download adaptive video (0% -> 76%)
                streamUrlWithFallback(
                    task = task,
                    streamUrl = videoUrl,
                    targetFile = tempVideo,
                    progressStart = 0f,
                    progressEnd = 0.76f,
                    label = "video"
                )
                // Phase 2: Download adaptive audio (76% -> 94%)
                streamUrlWithFallback(
                    task = task,
                    streamUrl = audioUrl,
                    targetFile = tempAudio,
                    progressStart = 0.76f,
                    progressEnd = 0.94f,
                    label = "audio"
                )
                // Phase 3: Lossless native MP4/WebM mux (94% -> 99%)
                updateTask(task.id) {
                    it.copy(progress = 0.96f, speedBytesPerSec = 0L)
                }
                val muxResult = MediaMuxerHelper.muxVideoAndAudio(
                    videoFile = tempVideo,
                    audioFile = tempAudio,
                    outputFile = outputFile,
                    useWebmContainer = isWebm
                )
                if (!muxResult.success) {
                    throw IllegalStateException(
                        "Merge failed: ${muxResult.error ?: "unsupported stream format"}"
                    )
                }

                var exportedGalleryUri: String? = null
                if (autoSaveToGalleryProvider()) {
                    GallerySaver.saveToGallery(
                        context = context,
                        sourceFile = outputFile,
                        displayTitle = task.metadata.title,
                        format = task.format,
                        extensionOverride = outExt,
                        mimeTypeOverride = outMime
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

    private fun buildStreamRequest(
        task: DownloadTask,
        streamUrl: String,
        rangeHeader: String? = null
    ): Request {
        val isGoogleVideo = streamUrl.contains("googlevideo.com", ignoreCase = true)
        val effectiveUa = task.metadata.downloadUserAgent?.takeIf { it.isNotBlank() }
            ?: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        val isMobileAppUa = effectiveUa.startsWith("com.google.", ignoreCase = true)

        val requestBuilder = Request.Builder()
            .url(streamUrl)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", effectiveUa)
            .get()

        // Mobile YouTube app clients must NOT send a web Referer to googlevideo.com (triggers HTTP 403)
        if (!task.metadata.refererUrl.isNullOrBlank() && !(isGoogleVideo && isMobileAppUa)) {
            requestBuilder.header("Referer", task.metadata.refererUrl)
        }
        if (!rangeHeader.isNullOrBlank()) {
            requestBuilder.header("Range", rangeHeader)
        }
        return requestBuilder.build()
    }

    private fun streamUrlWithFallback(
        task: DownloadTask,
        streamUrl: String,
        targetFile: File,
        progressStart: Float,
        progressEnd: Float,
        label: String
    ): Long {
        return try {
            streamUrlToFile(task, streamUrl, targetFile, progressStart, progressEnd, label)
        } catch (firstErr: Exception) {
            // For googlevideo.com throttling or HTTP 403 on unbounded GET, retry in 4 MB Range chunks
            if (streamUrl.contains("googlevideo.com", ignoreCase = true)) {
                streamGoogleVideoInChunks(task, streamUrl, targetFile, progressStart, progressEnd, label, firstErr)
            } else {
                throw firstErr
            }
        }
    }

    private fun streamGoogleVideoInChunks(
        task: DownloadTask,
        streamUrl: String,
        targetFile: File,
        progressStart: Float,
        progressEnd: Float,
        label: String,
        originalError: Exception
    ): Long {
        val clen = Regex("[?&]clen=([0-9]+)").find(streamUrl)?.groupValues?.getOrNull(1)?.toLongOrNull()
            ?: throw originalError
        if (clen < 1024L) throw originalError

        val chunkSize = 4L * 1024L * 1024L // 4 MB chunks
        var offset = 0L
        var lastTick = System.currentTimeMillis()
        var windowBytes = 0L

        runCatching { targetFile.delete() }
        BufferedOutputStream(FileOutputStream(targetFile), 64 * 1024).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (offset < clen) {
                val end = minOf(offset + chunkSize - 1L, clen - 1L)
                val req = buildStreamRequest(task, streamUrl, rangeHeader = "bytes=$offset-$end")
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        throw IllegalStateException("YouTube $label stream returned HTTP ${resp.code}.")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty YouTube $label chunk.")
                    var readThisChunk = 0L
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            readThisChunk += read
                            windowBytes += read
                            val downloaded = offset + readThisChunk
                            val now = System.currentTimeMillis()
                            val elapsed = now - lastTick
                            if (elapsed >= 150L) {
                                val speed = (windowBytes * 1000L) / elapsed.coerceAtLeast(1L)
                                val frac = (downloaded.toFloat() / clen.toFloat()).coerceIn(0f, 1f)
                                val scaled = progressStart + (progressEnd - progressStart) * frac
                                updateTask(task.id) {
                                    it.copy(
                                        progress = scaled.coerceIn(0f, 0.98f),
                                        bytesDownloaded = downloaded,
                                        totalBytes = clen,
                                        speedBytesPerSec = speed
                                    )
                                }
                                windowBytes = 0L
                                lastTick = now
                            }
                        }
                    }
                    if (readThisChunk <= 0L) {
                        throw IllegalStateException("YouTube $label download stalled.")
                    }
                    offset += readThisChunk
                }
            }
            output.flush()
        }
        return offset
    }

    private fun streamUrlToFile(
        task: DownloadTask,
        streamUrl: String,
        targetFile: File,
        progressStart: Float,
        progressEnd: Float,
        label: String = "media"
    ): Long {
        val request = buildStreamRequest(task, streamUrl)

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Media server returned HTTP ${response.code} for $label stream.")
            }
            val body = response.body ?: throw IllegalStateException("Empty response body from $label server.")
            val contentType = body.contentType()?.toString().orEmpty()
            if (contentType.contains("text/html", ignoreCase = true)) {
                throw IllegalStateException("Server returned a web page instead of a $label file.")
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
                throw IllegalStateException("Downloaded $label file was too small to be valid.")
            }
            return downloaded
        }
    }

    private suspend fun runRealHttpDownload(
        task: DownloadTask,
        streamUrl: String
    ): SavedReelEntity = withContext(Dispatchers.IO) {
        val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
        val opt = task.metadata.optionFor(task.format)
        val isM4aAudio = task.format.isAudio &&
            (opt?.containerExt.equals("m4a", true) ||
                streamUrl.contains("mime=audio%2fmp4", true) ||
                streamUrl.contains("mime=audio/mp4", true) ||
                streamUrl.contains(".m4a", true))
        val isWebmAudio = task.format.isAudio &&
            (opt?.containerExt.equals("webm", true) ||
                streamUrl.contains("mime=audio%2fwebm", true) ||
                streamUrl.contains("mime=audio/webm", true))
        val effectiveExt = when {
            isM4aAudio -> "m4a"
            isWebmAudio -> "webm"
            else -> task.format.extension
        }
        val effectiveMime = when {
            isM4aAudio -> "audio/mp4"
            isWebmAudio -> "audio/webm"
            else -> task.format.mimeType
        }

        val safeName = SystemDownloadHelper.buildSafeFileName(
            task.metadata.title,
            task.metadata.shortcode,
            effectiveExt
        )
        val targetFile = File(downloadsDir, safeName)

        val downloaded = streamUrlWithFallback(
            task = task,
            streamUrl = streamUrl,
            targetFile = targetFile,
            progressStart = 0f,
            progressEnd = 0.96f,
            label = if (task.format.isAudio) "audio" else "video"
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
