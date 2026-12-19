package com.example.data

import android.content.Context
import com.example.data.local.AiNoteDao
import com.example.data.local.AiNoteEntity
import com.example.data.local.SavedReelDao
import com.example.data.local.SavedReelEntity
import com.example.domain.AiToolType
import com.example.domain.StorageSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class ReelRepository(
    private val context: Context,
    private val reelDao: SavedReelDao,
    private val noteDao: AiNoteDao
) {
    val allReels: Flow<List<SavedReelEntity>> = reelDao.observeAll()
    val recentAiNotes: Flow<List<AiNoteEntity>> = noteDao.observeRecent()

    suspend fun findDuplicateByUrl(canonicalUrl: String): SavedReelEntity? =
        reelDao.findByCanonicalUrl(canonicalUrl)

    suspend fun saveReel(reel: SavedReelEntity): Long = reelDao.insert(reel)

    suspend fun toggleFavorite(reel: SavedReelEntity) =
        reelDao.setFavorite(reel.id, !reel.isFavorite)

    suspend fun renameReel(id: Long, newTitle: String) =
        reelDao.rename(id, newTitle.trim())

    suspend fun updateCategory(id: Long, category: String) =
        reelDao.updateCategory(id, category)

    suspend fun updateGalleryUri(id: Long, galleryUri: String) =
        reelDao.updateGalleryUri(id, galleryUri)

    suspend fun saveAiOutputToReel(
        reelId: Long,
        tool: AiToolType,
        text: String,
        detectedCategory: String? = null,
        targetLanguage: String? = null
    ) {
        when (tool) {
            AiToolType.WEB_SEARCH -> Unit
            AiToolType.SUMMARIZER -> reelDao.updateSummary(reelId, text)
            AiToolType.COPY_GENERATOR -> reelDao.updateGeneratedCopy(reelId, text)
            AiToolType.SCRIPT_EXTRACTOR -> reelDao.updateHooks(reelId, text)
            AiToolType.AUTO_CATEGORIZER -> {
                if (!detectedCategory.isNullOrBlank()) {
                    reelDao.updateCategory(reelId, detectedCategory)
                }
            }
            AiToolType.TRANSLATOR -> reelDao.updateTranslation(
                reelId,
                text,
                targetLanguage ?: "English"
            )
        }
    }

    suspend fun saveAiNote(note: AiNoteEntity): Long = noteDao.insert(note)

    suspend fun deleteAiNote(id: Long) = noteDao.deleteById(id)

    suspend fun deleteReel(reel: SavedReelEntity) {
        withContext(Dispatchers.IO) {
            reel.localFilePath?.let { path ->
                runCatching { File(path).delete() }
            }
        }
        reelDao.deleteById(reel.id)
    }

    suspend fun clearAllHistory() {
        withContext(Dispatchers.IO) {
            val downloadsDir = File(context.filesDir, "downloads")
            if (downloadsDir.exists()) {
                downloadsDir.deleteRecursively()
            }
        }
        reelDao.clearAll()
        noteDao.clearAll()
    }

    suspend fun clearCache(): Long = withContext(Dispatchers.IO) {
        var cleared = 0L
        val cacheDir = context.cacheDir
        if (cacheDir.exists()) {
            cleared = directorySize(cacheDir)
            cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        }
        cleared
    }

    suspend fun calculateStorage(reels: List<SavedReelEntity>, noteCount: Int): StorageSummary =
        withContext(Dispatchers.IO) {
            val mediaBytes = reels.sumOf { reel ->
                val fileSize = reel.localFilePath?.let { File(it).takeIf(File::exists)?.length() }
                fileSize ?: reel.fileSizeBytes
            }
            val cacheBytes = directorySize(context.cacheDir)
            StorageSummary(
                mediaBytes = mediaBytes,
                cacheBytes = cacheBytes,
                reelCount = reels.size,
                aiNoteCount = noteCount
            )
        }

    private fun directorySize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
