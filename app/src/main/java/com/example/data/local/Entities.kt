package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_reels")
data class SavedReelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val canonicalUrl: String,
    val originalUrl: String,
    val shortcode: String,
    val title: String,
    val creatorHandle: String,
    val caption: String,
    val durationSeconds: Int,
    val formatId: String,
    val fileSizeBytes: Long,
    val localFilePath: String? = null,
    val galleryUri: String? = null,
    val thumbnailUrl: String? = null,
    val thumbnailResName: String = "img_reel_tech",
    val isDemo: Boolean = false,
    val isFavorite: Boolean = false,
    val categoryTag: String = "Uncategorized",
    val aiSummary: String? = null,
    val aiHooksAndQuotes: String? = null,
    val aiGeneratedCopy: String? = null,
    val aiTranslation: String? = null,
    val aiTranslatedLanguage: String? = null,
    val downloadedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "ai_notes")
data class AiNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val reelId: Long? = null,
    val reelTitle: String,
    val toolId: String,
    val resultText: String,
    val extraMeta: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
