package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.AppSettings
import com.example.domain.DownloadFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "app_settings"
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        val AUTO_PASTE = booleanPreferencesKey("auto_paste_clipboard")
        val AUTO_DOWNLOAD = booleanPreferencesKey("auto_download_on_paste")
        val AUTO_SAVE_GALLERY = booleanPreferencesKey("auto_save_gallery")
        val DEMO_MODE = booleanPreferencesKey("demo_mode_enabled_v2")
        val BACKEND_URL = stringPreferencesKey("backend_base_url")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            isDarkMode = prefs[Keys.DARK_MODE] ?: true,
            defaultQuality = DownloadFormat.fromId(prefs[Keys.DEFAULT_QUALITY] ?: DownloadFormat.HD_1080.id),
            autoPasteClipboard = prefs[Keys.AUTO_PASTE] ?: true,
            autoDownloadOnPaste = prefs[Keys.AUTO_DOWNLOAD] ?: true,
            autoSaveToGallery = prefs[Keys.AUTO_SAVE_GALLERY] ?: true,
            demoModeEnabled = prefs[Keys.DEMO_MODE] ?: false,
            backendBaseUrl = prefs[Keys.BACKEND_URL] ?: ""
        )
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DARK_MODE] = enabled }
    }

    suspend fun setDefaultQuality(format: DownloadFormat) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_QUALITY] = format.id }
    }

    suspend fun setAutoPasteClipboard(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_PASTE] = enabled }
    }

    suspend fun setAutoDownloadOnPaste(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_DOWNLOAD] = enabled }
    }

    suspend fun setAutoSaveToGallery(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_SAVE_GALLERY] = enabled }
    }

    suspend fun setDemoModeEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DEMO_MODE] = enabled }
    }

    suspend fun setBackendBaseUrl(url: String) {
        context.settingsDataStore.edit { it[Keys.BACKEND_URL] = url.trim() }
    }
}
