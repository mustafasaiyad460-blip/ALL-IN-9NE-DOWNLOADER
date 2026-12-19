package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedReelDao {
    @Query("SELECT * FROM saved_reels ORDER BY downloadedAt DESC")
    fun observeAll(): Flow<List<SavedReelEntity>>

    @Query("SELECT * FROM saved_reels WHERE canonicalUrl = :canonicalUrl LIMIT 1")
    suspend fun findByCanonicalUrl(canonicalUrl: String): SavedReelEntity?

    @Query("SELECT * FROM saved_reels WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SavedReelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(reel: SavedReelEntity): Long

    @Query("UPDATE saved_reels SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun setFavorite(id: Long, isFavorite: Boolean)

    @Query("UPDATE saved_reels SET title = :newTitle WHERE id = :id")
    suspend fun rename(id: Long, newTitle: String)

    @Query("UPDATE saved_reels SET categoryTag = :category WHERE id = :id")
    suspend fun updateCategory(id: Long, category: String)

    @Query("UPDATE saved_reels SET aiSummary = :summary WHERE id = :id")
    suspend fun updateSummary(id: Long, summary: String)

    @Query("UPDATE saved_reels SET aiHooksAndQuotes = :hooks WHERE id = :id")
    suspend fun updateHooks(id: Long, hooks: String)

    @Query("UPDATE saved_reels SET aiGeneratedCopy = :copy WHERE id = :id")
    suspend fun updateGeneratedCopy(id: Long, copy: String)

    @Query("UPDATE saved_reels SET aiTranslation = :translation, aiTranslatedLanguage = :language WHERE id = :id")
    suspend fun updateTranslation(id: Long, translation: String, language: String)

    @Query("UPDATE saved_reels SET galleryUri = :galleryUri WHERE id = :id")
    suspend fun updateGalleryUri(id: Long, galleryUri: String)

    @Query("DELETE FROM saved_reels WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM saved_reels")
    suspend fun clearAll()
}

@Dao
interface AiNoteDao {
    @Query("SELECT * FROM ai_notes ORDER BY createdAt DESC LIMIT 50")
    fun observeRecent(): Flow<List<AiNoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(note: AiNoteEntity): Long

    @Query("DELETE FROM ai_notes WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM ai_notes")
    suspend fun clearAll()
}
