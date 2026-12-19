package com.example.data.media

import android.content.Context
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
    // High-throughput pooled OkHttp client for fast, resilient HD downloads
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
            val savedEntity = if (task.metadata.isDemo || streamUrl.isNullOrBlank()) {
                runDemoDownload(task)
            } else {
                runRealHttpDownloadWithRetry(task, streamUrl)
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
                    "Saved directly to Gallery (AllInOneDownload)"
                )
            }
        } catch (_: CancellationException) {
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
                    errorMessage = e.localizedMessage ?: "Download interrupted. Tap Retry to resume."
                )
            }
        }
    }

    private suspend fun runDemoDownload(task: DownloadTask): SavedReelEntity {
        val total = task.metadata.estimatedSizeBytes(task.format)
        val steps = 12
        for (i in 1..steps) {
            delay(90L)
            val fraction = i.toFloat() / steps.toFloat()
            val downloaded = (total * fraction).toLong()
            val speed = (6_400_000L + (i * 350_000L) % 3_200_000L)
            updateTask(task.id) {
                it.copy(
                    status = DownloadStatus.DOWNLOADING,
                    progress = fraction,
                    bytesDownloaded = downloaded,
                    totalBytes = total,
                    speedBytesPerSec = speed
                )
            }
        }
        return SavedReelEntity(
            canonicalUrl = task.metadata.canonicalUrl,
            originalUrl = task.metadata.originalUrl,
            shortcode = task.metadata.shortcode,
            title = task.metadata.title,
            creatorHandle = task.metadata.creatorHandle,
            caption = task.metadata.caption,
            durationSeconds = task.metadata.durationSeconds,
            formatId = task.format.id,
            fileSizeBytes = total,
            localFilePath = null,
            galleryUri = null,
            thumbnailUrl = task.metadata.thumbnailUrl,
            thumbnailResName = task.metadata.thumbnailResName,
            isDemo = true,
            categoryTag = task.metadata.suggestedCategory ?: "Uncategorized",
            downloadedAt = System.currentTimeMillis()
        )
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

    private suspend fun runRealHttpDownload(
        task: DownloadTask,
        streamUrl: String
    ): SavedReelEntity = withContext(Dispatchers.IO) {
        val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
        val safeName = "reel_${task.metadata.shortcode}_${System.currentTimeMillis()}.${task.format.extension}"
        val targetFile = File(downloadsDir, safeName)

        val request = Request.Builder()
            .url(streamUrl)
            .header("Accept", "*/*")
            .header("User-Agent", "Mozilla/5.0 (Android) AllInOneDownload/1.0")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Server returned HTTP ${response.code} while downloading media.")
            }
            val body = response.body ?: throw IllegalStateException("Empty response body from media server.")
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
                            val progress = (downloaded.toFloat() / contentLength.toFloat()).coerceIn(0f, 0.98f)
                            updateTask(task.id) {
                                it.copy(
                                    progress = progress,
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

            // Export directly to device Gallery (MediaStore) automatically when enabled
            var exportedGalleryUri: String? = null
            if (autoSaveToGalleryProvider()) {
                GallerySaver.saveToGallery(
                    context = context,
                    sourceFile = targetFile,
                    displayTitle = task.metadata.title,
                    format = task.format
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
    }

    private fun updateTask(taskId: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list ->
            list.map { if (it.id == taskId) transform(it) else it }
        }
    }
}
