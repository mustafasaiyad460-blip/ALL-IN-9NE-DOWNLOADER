package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ReelRepository
import com.example.data.ai.GeminiApiService
import com.example.data.ai.GeminiCallResult
import com.example.data.ai.GeminiWebSearchResult
import com.example.data.local.AiNoteEntity
import com.example.data.local.ApiKeySource
import com.example.data.local.AppDatabase
import com.example.data.local.SavedReelEntity
import com.example.data.local.SecureApiKeyStore
import com.example.data.local.SettingsStore
import com.example.data.media.DownloadQueueManager
import com.example.data.media.GallerySaver
import com.example.data.media.InstagramUrlParser
import com.example.data.media.MediaFetcherRepository
import com.example.domain.AiResultState
import com.example.domain.AiToolType
import com.example.domain.AppSettings
import com.example.domain.AppTab
import com.example.domain.DownloadFormat
import com.example.domain.DownloadTask
import com.example.domain.GeminiConnectionState
import com.example.domain.MediaFetchState
import com.example.domain.ReelMetadata
import com.example.domain.StorageSummary
import com.example.domain.UrlValidationResult
import com.example.domain.WebSearchState
import com.example.util.Formatters
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val database = AppDatabase.getInstance(appContext)
    private val repository = ReelRepository(appContext, database.savedReelDao(), database.aiNoteDao())
    private val settingsStore = SettingsStore(appContext)
    private val apiKeyStore = SecureApiKeyStore(appContext)
    private val mediaFetcher = MediaFetcherRepository()
    private val geminiService = GeminiApiService()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 6)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val _autoDownloadEvents = MutableSharedFlow<ReelMetadata>(extraBufferCapacity = 4)
    val autoDownloadEvents: SharedFlow<ReelMetadata> = _autoDownloadEvents.asSharedFlow()

    private val downloadManager = DownloadQueueManager(
        context = appContext,
        repository = repository,
        scope = viewModelScope,
        onGallerySaved = { title, success, message ->
            emitMessage(if (success) "\"$title\" saved directly to Gallery!" else message)
        },
        freshMetadataRefresher = { metadata, format, excludedClients ->
            val res = mediaFetcher.fetchReel(
                rawUrl = metadata.canonicalUrl,
                demoModeEnabled = false,
                backendBaseUrl = settings.value.backendBaseUrl,
                preferredFormat = format,
                excludeYouTubeClients = excludedClients
            )
            (res as? MediaFetchState.Success)?.metadata
        }
    )

    val demoReels: List<ReelMetadata> = mediaFetcher.demoReels

    private val _currentTab = MutableStateFlow(AppTab.HOME)
    val currentTab: StateFlow<AppTab> = _currentTab.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val savedReels: StateFlow<List<SavedReelEntity>> = repository.allReels
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentAiNotes: StateFlow<List<AiNoteEntity>> = repository.recentAiNotes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadTasks: StateFlow<List<DownloadTask>> = downloadManager.tasks

    val hasGeminiKey: StateFlow<Boolean> = apiKeyStore.hasKey
    val keySource: StateFlow<ApiKeySource> = apiKeyStore.keySource

    private val _maskedGeminiKey = MutableStateFlow(apiKeyStore.maskedKey())
    val maskedGeminiKey: StateFlow<String> = _maskedGeminiKey.asStateFlow()

    private val _storageSummary = MutableStateFlow(StorageSummary())
    val storageSummary: StateFlow<StorageSummary> = _storageSummary.asStateFlow()

    // Home state
    private val _urlInput = MutableStateFlow("")
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _validation = MutableStateFlow<UrlValidationResult?>(null)
    val validation: StateFlow<UrlValidationResult?> = _validation.asStateFlow()

    private val _selectedFormat = MutableStateFlow(DownloadFormat.HD_1080)
    val selectedFormat: StateFlow<DownloadFormat> = _selectedFormat.asStateFlow()

    private val _fetchState = MutableStateFlow<MediaFetchState>(MediaFetchState.Idle)
    val fetchState: StateFlow<MediaFetchState> = _fetchState.asStateFlow()

    private val _duplicateCandidate = MutableStateFlow<Pair<ReelMetadata, SavedReelEntity>?>(null)
    val duplicateCandidate: StateFlow<Pair<ReelMetadata, SavedReelEntity>?> = _duplicateCandidate.asStateFlow()

    private val _webExtractorUrl = MutableStateFlow<String?>(null)
    val webExtractorUrl: StateFlow<String?> = _webExtractorUrl.asStateFlow()

    private val _silentExtractUrl = MutableStateFlow<String?>(null)
    val silentExtractUrl: StateFlow<String?> = _silentExtractUrl.asStateFlow()

    // Downloads library state
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedLibraryFilter = MutableStateFlow("All")
    val selectedLibraryFilter: StateFlow<String> = _selectedLibraryFilter.asStateFlow()

    private val _isGridView = MutableStateFlow(true)
    val isGridView: StateFlow<Boolean> = _isGridView.asStateFlow()

    private val _activePlayerReel = MutableStateFlow<SavedReelEntity?>(null)
    val activePlayerReel: StateFlow<SavedReelEntity?> = _activePlayerReel.asStateFlow()

    // AI Tools & Web Search state
    private val _selectedAiTool = MutableStateFlow(AiToolType.WEB_SEARCH)
    val selectedAiTool: StateFlow<AiToolType> = _selectedAiTool.asStateFlow()

    private val _webSearchQuery = MutableStateFlow("")
    val webSearchQuery: StateFlow<String> = _webSearchQuery.asStateFlow()

    private val _webSearchState = MutableStateFlow<WebSearchState>(WebSearchState.Idle)
    val webSearchState: StateFlow<WebSearchState> = _webSearchState.asStateFlow()

    private val _selectedAiReelId = MutableStateFlow<Long?>(null)
    val selectedAiReelId: StateFlow<Long?> = _selectedAiReelId.asStateFlow()

    private val _customAiText = MutableStateFlow("")
    val customAiText: StateFlow<String> = _customAiText.asStateFlow()

    private val _selectedLanguage = MutableStateFlow("Hindi")
    val selectedLanguage: StateFlow<String> = _selectedLanguage.asStateFlow()

    private val _aiResultState = MutableStateFlow<AiResultState>(AiResultState.Idle)
    val aiResultState: StateFlow<AiResultState> = _aiResultState.asStateFlow()

    // Settings & API Key Gate state
    private val _connectionState = MutableStateFlow<GeminiConnectionState>(GeminiConnectionState.Idle)
    val connectionState: StateFlow<GeminiConnectionState> = _connectionState.asStateFlow()

    private val _isVerifyingGateKey = MutableStateFlow(false)
    val isVerifyingGateKey: StateFlow<Boolean> = _isVerifyingGateKey.asStateFlow()

    private val _gateError = MutableStateFlow<String?>(null)
    val gateError: StateFlow<String?> = _gateError.asStateFlow()

    private val _isTestingBackend = MutableStateFlow(false)
    val isTestingBackend: StateFlow<Boolean> = _isTestingBackend.asStateFlow()

    private val _backendTestResult = MutableStateFlow<Pair<Boolean, String>?>(null)
    val backendTestResult: StateFlow<Pair<Boolean, String>?> = _backendTestResult.asStateFlow()

    private var hasAppliedInitialQuality = false
    private var lastAutoPastedClip = ""

    init {
        downloadManager.setAutoSaveToGalleryProvider { settings.value.autoSaveToGallery }
        viewModelScope.launch {
            settingsStore.settingsFlow.first().let { initial ->
                if (!hasAppliedInitialQuality) {
                    _selectedFormat.value = initial.defaultQuality
                    hasAppliedInitialQuality = true
                }
            }
        }
        viewModelScope.launch {
            combine(savedReels, recentAiNotes) { reels, notes ->
                reels to notes.size
            }.collect { (reels, noteCount) ->
                _storageSummary.value = repository.calculateStorage(reels, noteCount)
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _currentTab.value = tab
    }

    fun openAiWebSearch() {
        _selectedAiTool.value = AiToolType.WEB_SEARCH
        _currentTab.value = AppTab.AI_TOOLS
    }

    fun onUrlInputChanged(newText: String) {
        val previous = _urlInput.value
        _urlInput.value = newText
        val check = if (newText.isBlank()) null else InstagramUrlParser.validateAndClean(newText)
        _validation.value = check
        if (_fetchState.value is MediaFetchState.Error) {
            _fetchState.value = MediaFetchState.Idle
        }
        // Do not auto-download YouTube links when no backend proxy is configured.
        val isYouTube = check?.contentKind == "youtube_video" || check?.contentKind == "youtube_short"
        val pastedFullUrl = (newText.length - previous.length) >= 12
        if (pastedFullUrl && settings.value.autoDownloadOnPaste && check != null && check.isValid && !check.isWebPage) {
            if (!isYouTube || settings.value.backendBaseUrl.isNotBlank()) {
                fetchPreview(newText)
            }
        }
    }

    fun handleIncomingSharedText(sharedText: String?) {
        if (sharedText.isNullOrBlank()) return
        val check = InstagramUrlParser.validateAndClean(sharedText)
        if (check.isValid) {
            _currentTab.value = AppTab.HOME
            _urlInput.value = check.canonicalUrl
            _validation.value = check
            fetchPreview(check.canonicalUrl)
        }
    }

    fun checkAutoPasteFromClipboard() {
        val currentSettings = settings.value
        if (!currentSettings.autoPasteClipboard) return
        if (_urlInput.value.isNotBlank()) return
        val clip = Formatters.readClipboardText(appContext) ?: return
        if (clip == lastAutoPastedClip) return
        if (InstagramUrlParser.looksLikeSupportedSocialUrl(clip)) {
            lastAutoPastedClip = clip
            _urlInput.value = clip
            _validation.value = InstagramUrlParser.validateAndClean(clip)
            emitMessage("Link detected — starting automatically…")
            if (currentSettings.autoDownloadOnPaste) {
                fetchPreview(clip)
            }
        }
    }

    fun pasteFromClipboard() {
        val clip = Formatters.readClipboardText(appContext)
        if (clip.isNullOrBlank()) {
            emitMessage("Clipboard is empty")
            return
        }
        _urlInput.value = clip
        _validation.value = InstagramUrlParser.validateAndClean(clip)
        if (_fetchState.value is MediaFetchState.Error) {
            _fetchState.value = MediaFetchState.Idle
        }
        if (InstagramUrlParser.looksLikeAnyVideoUrl(clip)) {
            fetchPreview(clip)
        }
    }

    fun clearUrlInput() {
        _urlInput.value = ""
        _validation.value = null
        _fetchState.value = MediaFetchState.Idle
    }

    fun selectSampleReel(reel: ReelMetadata) {
        _urlInput.value = reel.originalUrl
        _validation.value = InstagramUrlParser.validateAndClean(reel.originalUrl)
        _fetchState.value = MediaFetchState.Success(reel)
    }

    fun sendSearchLinkToDownloader(url: String) {
        _urlInput.value = url
        _validation.value = InstagramUrlParser.validateAndClean(url)
        _currentTab.value = AppTab.HOME
        fetchPreview(url)
    }

    fun selectFormat(format: DownloadFormat) {
        _selectedFormat.value = format
    }

    fun fetchPreview(overrideUrl: String? = null) {
        val target = (overrideUrl ?: _urlInput.value).trim()
        val check = InstagramUrlParser.validateAndClean(target)
        _validation.value = check
        if (!check.isValid) {
            _silentExtractUrl.value = null
            _fetchState.value = MediaFetchState.Error(
                title = "Invalid Link",
                message = check.errorMessage ?: "Paste a valid Instagram Reel, Post, Story, or direct .mp4 / .mp3 URL.",
                canUseDemo = false
            )
            return
        }

        viewModelScope.launch {
            _silentExtractUrl.value = null
            _fetchState.value = MediaFetchState.Loading
            val currentSettings = settings.value
            val result = mediaFetcher.fetchReel(
                rawUrl = target,
                demoModeEnabled = currentSettings.demoModeEnabled,
                backendBaseUrl = currentSettings.backendBaseUrl,
                preferredFormat = _selectedFormat.value
            )
            when {
                result is MediaFetchState.Success -> {
                    _fetchState.value = result
                    if (currentSettings.autoDownloadOnPaste && !result.metadata.isDemo) {
                        _autoDownloadEvents.emit(result.metadata)
                    }
                }
                result is MediaFetchState.Error && result.canOpenWebExtractor -> {
                    // Seamlessly launch the hidden in-app WebView extractor without leaving the Home screen!
                    _silentExtractUrl.value = result.targetUrl ?: check.canonicalUrl
                }
                else -> {
                    _fetchState.value = result
                }
            }
        }
    }

    fun onSilentExtractionSuccess(metadata: ReelMetadata) {
        _silentExtractUrl.value = null
        _fetchState.value = MediaFetchState.Success(metadata)
        if (settings.value.autoDownloadOnPaste && !metadata.isDemo) {
            viewModelScope.launch {
                _autoDownloadEvents.emit(metadata)
            }
        }
    }

    fun onSilentExtractionFailed(reason: String) {
        val target = _silentExtractUrl.value
        _silentExtractUrl.value = null
        _fetchState.value = MediaFetchState.Error(
            title = "Needs Sign-In or Manual Play",
            message = reason,
            canUseDemo = false,
            canOpenWebExtractor = true,
            targetUrl = target
        )
    }

    fun openBackendSettings() {
        _currentTab.value = AppTab.SETTINGS
    }

    fun clearBadBackendUrl() {
        viewModelScope.launch {
            settingsStore.setBackendBaseUrl("")
            emitMessage("Cleared invalid Extractor API URL — using built-in extraction")
        }
    }

    fun openWebExtractor(overrideUrl: String? = null) {
        _silentExtractUrl.value = null
        val raw = (overrideUrl ?: _urlInput.value).trim()
        val check = InstagramUrlParser.validateAndClean(raw)
        val target = when {
            check.isValid -> check.canonicalUrl
            raw.startsWith("https://", true) || raw.startsWith("http://", true) -> raw
            else -> {
                emitMessage("Paste a public video URL first to open the Browser Extractor.")
                return
            }
        }
        _webExtractorUrl.value = target
    }

    fun closeWebExtractor() {
        _webExtractorUrl.value = null
    }

    fun downloadFromWebExtractor(metadata: ReelMetadata) {
        _webExtractorUrl.value = null
        _fetchState.value = MediaFetchState.Success(metadata)
        _currentTab.value = AppTab.HOME
        val targetFormat = if (metadata.isImagePost) DownloadFormat.IMAGE_JPG else DownloadFormat.HD_1080
        requestDownload(metadata, targetFormat)
    }

    fun verifyAndUnlockWithApiKey(rawKey: String) {
        val cleaned = rawKey.trim()
        if (cleaned.isEmpty()) {
            _gateError.value = "Please paste your Gemini API key from Google AI Studio."
            return
        }
        viewModelScope.launch {
            _isVerifyingGateKey.value = true
            _gateError.value = null
            when (val result = geminiService.testConnection(cleaned)) {
                is GeminiConnectionState.Connected -> {
                    apiKeyStore.saveKey(cleaned)
                    _maskedGeminiKey.value = apiKeyStore.maskedKey()
                    _connectionState.value = result
                    _gateError.value = null
                    emitMessage("Gemini connected (${result.latencyMs}ms) — App unlocked!")
                }
                is GeminiConnectionState.Error -> {
                    _gateError.value = result.message
                }
                else -> Unit
            }
            _isVerifyingGateKey.value = false
        }
    }

    fun enableDemoModeAndRetry() {
        viewModelScope.launch {
            settingsStore.setDemoModeEnabled(true)
            emitMessage("Demo Mode enabled")
            if (_urlInput.value.isNotBlank()) {
                fetchPreview(_urlInput.value)
            } else {
                selectSampleReel(demoReels.first())
            }
        }
    }

    fun requestDownload(metadata: ReelMetadata, format: DownloadFormat = _selectedFormat.value) {
        val isYouTube = metadata.canonicalUrl.contains("youtube.com", ignoreCase = true) ||
            metadata.canonicalUrl.contains("youtu.be", ignoreCase = true)
        if (isYouTube && !metadata.isProxiedByBackend && settings.value.backendBaseUrl.isBlank()) {
            _fetchState.value = MediaFetchState.Error(
                title = "Backend Server Required",
                message = "Connect your yt-dlp backend server (e.g. http://localhost:8000) in Backend Proxy Settings before downloading YouTube videos.",
                canUseDemo = false,
                canOpenWebExtractor = false,
                targetUrl = metadata.canonicalUrl
            )
            emitMessage("Connect a backend server in Backend Proxy Settings first.")
            return
        }
        val available = metadata.availableFormats()
        val effectiveFormat = when {
            metadata.isImagePost -> DownloadFormat.IMAGE_JPG
            format in available -> format
            else -> available.firstOrNull { !it.isAudio } ?: available.firstOrNull() ?: format
        }
        viewModelScope.launch {
            val existing = repository.findDuplicateByUrl(metadata.canonicalUrl)
            if (existing != null) {
                _duplicateCandidate.value = metadata to existing
            } else {
                enqueueDownload(metadata, effectiveFormat)
            }
        }
    }

    fun confirmDuplicateDownload() {
        val pair = _duplicateCandidate.value ?: return
        _duplicateCandidate.value = null
        val effectiveFormat = if (pair.first.isImagePost) DownloadFormat.IMAGE_JPG else _selectedFormat.value
        enqueueDownload(pair.first, effectiveFormat)
    }

    fun viewExistingDuplicate() {
        val existing = _duplicateCandidate.value?.second ?: return
        _duplicateCandidate.value = null
        _currentTab.value = AppTab.DOWNLOADS
        _activePlayerReel.value = existing
    }

    fun dismissDuplicateDialog() {
        _duplicateCandidate.value = null
    }

    private fun enqueueDownload(metadata: ReelMetadata, format: DownloadFormat) {
        downloadManager.enqueue(metadata, format)
        emitMessage("Added \"${metadata.title}\" (${format.shortLabel}) to queue")
    }

    fun cancelTask(taskId: String) = downloadManager.cancel(taskId)
    fun retryTask(taskId: String) = downloadManager.retry(taskId)
    fun removeTask(taskId: String) = downloadManager.remove(taskId)
    fun clearFinishedTasks() = downloadManager.clearFinished()

    // Library actions
    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectLibraryFilter(filter: String) {
        _selectedLibraryFilter.value = filter
    }

    fun toggleLibraryView() {
        _isGridView.value = !_isGridView.value
    }

    fun openPlayer(reel: SavedReelEntity) {
        _activePlayerReel.value = reel
    }

    fun closePlayer() {
        _activePlayerReel.value = null
    }

    fun toggleFavorite(reel: SavedReelEntity) {
        viewModelScope.launch {
            repository.toggleFavorite(reel)
            _activePlayerReel.value?.let { current ->
                if (current.id == reel.id) {
                    _activePlayerReel.value = current.copy(isFavorite = !reel.isFavorite)
                }
            }
        }
    }

    fun renameReel(reelId: Long, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.renameReel(reelId, trimmed)
            emitMessage("Renamed to \"$trimmed\"")
        }
    }

    fun saveReelToGallery(reel: SavedReelEntity) {
        val path = reel.localFilePath
        if (path.isNullOrBlank()) {
            emitMessage("This is a Demo preview. Use a direct .mp4/.mp3 URL or live backend to save real video to Gallery.")
            return
        }
        val sourceFile = File(path)
        if (!sourceFile.exists()) {
            emitMessage("Local file not found on device.")
            return
        }
        viewModelScope.launch {
            val format = DownloadFormat.fromId(reel.formatId)
            GallerySaver.saveToGallery(appContext, sourceFile, reel.title, format)
                .onSuccess { uri ->
                    repository.updateGalleryUri(reel.id, uri)
                    emitMessage("Saved \"${reel.title}\" to Gallery!")
                }
                .onFailure { err ->
                    emitMessage(err.localizedMessage ?: "Couldn't save to Gallery.")
                }
        }
    }

    fun deleteReel(reel: SavedReelEntity) {
        viewModelScope.launch {
            if (_activePlayerReel.value?.id == reel.id) _activePlayerReel.value = null
            if (_selectedAiReelId.value == reel.id) _selectedAiReelId.value = null
            repository.deleteReel(reel)
            emitMessage("Deleted from library")
        }
    }

    fun analyzeReelWithAi(reel: SavedReelEntity) {
        _selectedAiReelId.value = reel.id
        _customAiText.value = ""
        _selectedAiTool.value = AiToolType.SUMMARIZER
        _aiResultState.value = AiResultState.Idle
        _currentTab.value = AppTab.AI_TOOLS
    }

    // AI Tools & Web Search actions
    fun selectAiTool(tool: AiToolType) {
        _selectedAiTool.value = tool
    }

    fun updateWebSearchQuery(query: String) {
        _webSearchQuery.value = query
    }

    fun runWebSearch(overrideQuery: String? = null) {
        val query = (overrideQuery ?: _webSearchQuery.value).trim()
        if (query.isBlank()) {
            _webSearchState.value = WebSearchState.Error("Enter a topic or video keyword to search the web.")
            return
        }
        _webSearchQuery.value = query
        val apiKey = apiKeyStore.loadKey()
        if (apiKey.isBlank()) {
            _webSearchState.value = WebSearchState.Error(
                message = "Add your free Gemini API key in Settings (or AI Studio Secrets) to search the live web.",
                needsApiKey = true
            )
            return
        }

        viewModelScope.launch {
            _webSearchState.value = WebSearchState.Loading
            when (val res = geminiService.searchWebForVideos(apiKey, query)) {
                is GeminiWebSearchResult.Success -> {
                    _webSearchState.value = WebSearchState.Success(
                        query = query,
                        summary = res.summary,
                        sources = res.sources,
                        latencyMs = res.latencyMs
                    )
                }
                is GeminiWebSearchResult.Failure -> {
                    _webSearchState.value = WebSearchState.Error(
                        message = res.message,
                        needsApiKey = res.needsApiKey
                    )
                }
            }
        }
    }

    fun selectAiReel(reelId: Long?) {
        _selectedAiReelId.value = reelId
    }

    fun updateCustomAiText(text: String) {
        _customAiText.value = text
    }

    fun selectLanguage(language: String) {
        _selectedLanguage.value = language
    }

    fun runSelectedAiTool() {
        val tool = _selectedAiTool.value
        if (tool == AiToolType.WEB_SEARCH) {
            runWebSearch()
            return
        }
        val selectedReel = savedReels.value.firstOrNull { it.id == _selectedAiReelId.value }
        val inputContent = _customAiText.value.trim().ifBlank { selectedReel?.caption.orEmpty() }

        if (inputContent.isBlank()) {
            _aiResultState.value = AiResultState.Error(
                tool = tool,
                message = "Select a saved Reel or paste a caption/transcript below to analyze."
            )
            return
        }

        val apiKey = apiKeyStore.loadKey()
        if (apiKey.isBlank()) {
            _aiResultState.value = AiResultState.Error(
                tool = tool,
                message = "Add your free Google AI Studio Gemini API key in Settings to run ${tool.title}.",
                needsApiKey = true
            )
            return
        }

        viewModelScope.launch {
            _aiResultState.value = AiResultState.Loading(tool)
            val title = selectedReel?.title ?: "Custom Reel Content"
            val creator = selectedReel?.creatorHandle ?: "@creator"
            when (val res = geminiService.runTool(
                apiKey = apiKey,
                tool = tool,
                reelTitle = title,
                creatorHandle = creator,
                captionOrTranscript = inputContent,
                targetLanguage = _selectedLanguage.value
            )) {
                is GeminiCallResult.Success -> {
                    val detectedCategory = if (tool == AiToolType.AUTO_CATEGORIZER) {
                        geminiService.extractCategoryFromResponse(res.text)
                    } else null
                    val targetLang = if (tool == AiToolType.TRANSLATOR) _selectedLanguage.value else null

                    if (selectedReel != null) {
                        repository.saveAiOutputToReel(
                            reelId = selectedReel.id,
                            tool = tool,
                            text = res.text,
                            detectedCategory = detectedCategory,
                            targetLanguage = targetLang
                        )
                    }
                    repository.saveAiNote(
                        AiNoteEntity(
                            reelId = selectedReel?.id,
                            reelTitle = title,
                            toolId = tool.id,
                            resultText = res.text,
                            extraMeta = detectedCategory ?: targetLang
                        )
                    )
                    _aiResultState.value = AiResultState.Success(
                        tool = tool,
                        output = res.text,
                        detectedCategory = detectedCategory,
                        targetLanguage = targetLang,
                        reelId = selectedReel?.id,
                        latencyMs = res.latencyMs
                    )
                    if (detectedCategory != null && selectedReel != null) {
                        emitMessage("Tagged as $detectedCategory")
                    }
                }
                is GeminiCallResult.Failure -> {
                    _aiResultState.value = AiResultState.Error(
                        tool = tool,
                        message = res.message,
                        needsApiKey = res.needsApiKey
                    )
                }
            }
        }
    }

    fun deleteAiNote(noteId: Long) {
        viewModelScope.launch {
            repository.deleteAiNote(noteId)
            emitMessage("AI note removed")
        }
    }

    // Settings actions
    fun saveGeminiApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        apiKeyStore.saveKey(trimmed)
        _maskedGeminiKey.value = apiKeyStore.maskedKey()
        _connectionState.value = GeminiConnectionState.Idle
        emitMessage(if (trimmed.isNotEmpty()) "Gemini API key saved securely" else "Custom key removed")
    }

    fun clearGeminiApiKey() {
        apiKeyStore.clearKey()
        _maskedGeminiKey.value = apiKeyStore.maskedKey()
        _connectionState.value = GeminiConnectionState.Idle
        emitMessage(
            if (apiKeyStore.keySource.value == ApiKeySource.APP_SECRET) {
                "Custom key cleared (using built-in secret)"
            } else {
                "Gemini API key cleared"
            }
        )
    }

    fun testGeminiConnection(overrideKey: String? = null) {
        val keyToTest = overrideKey?.trim()?.takeIf { it.isNotEmpty() } ?: apiKeyStore.loadKey()
        viewModelScope.launch {
            _connectionState.value = GeminiConnectionState.Testing
            val state = geminiService.testConnection(keyToTest)
            _connectionState.value = state
            when (state) {
                is GeminiConnectionState.Connected -> emitMessage("Connected to ${state.model} (${state.latencyMs}ms)")
                is GeminiConnectionState.Error -> emitMessage(state.message)
                else -> Unit
            }
        }
    }

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setDarkMode(enabled) }
    }

    fun setDefaultQuality(format: DownloadFormat) {
        viewModelScope.launch {
            settingsStore.setDefaultQuality(format)
            _selectedFormat.value = format
            emitMessage("Default quality set to ${format.shortLabel}")
        }
    }

    fun setAutoPasteClipboard(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setAutoPasteClipboard(enabled) }
    }

    fun setAutoDownloadOnPaste(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setAutoDownloadOnPaste(enabled)
            emitMessage(if (enabled) "Auto-download on paste ON" else "Auto-download on paste OFF")
        }
    }

    fun setAutoSaveToGallery(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setAutoSaveToGallery(enabled)
            emitMessage(if (enabled) "Auto-save to Gallery enabled" else "Auto-save to Gallery disabled")
        }
    }

    fun setDemoModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setDemoModeEnabled(enabled)
            emitMessage(if (enabled) "Demo Mode active" else "Live Backend mode active")
        }
    }

    fun saveBackendBaseUrl(url: String) {
        viewModelScope.launch {
            settingsStore.setBackendBaseUrl(url)
            _backendTestResult.value = null
            emitMessage(
                if (url.isBlank()) "Backend proxy cleared (using built-in extractor)"
                else "Backend proxy endpoint saved"
            )
        }
    }

    fun testBackendConnection(rawUrl: String) {
        viewModelScope.launch {
            _isTestingBackend.value = true
            _backendTestResult.value = null
            val result = mediaFetcher.testBackendConnection(rawUrl)
            _backendTestResult.value = result
            _isTestingBackend.value = false
            emitMessage(result.second)
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val cleared = repository.clearCache()
            val reels = savedReels.value
            val notesCount = recentAiNotes.value.size
            _storageSummary.value = repository.calculateStorage(reels, notesCount)
            emitMessage("Cleared ${Formatters.formatBytes(cleared)} of cache")
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            downloadManager.clearFinished()
            repository.clearAllHistory()
            _selectedAiReelId.value = null
            _activePlayerReel.value = null
            emitMessage("All downloads and AI history cleared")
        }
    }

    fun emitMessage(message: String) {
        viewModelScope.launch {
            _snackbarEvents.emit(message)
        }
    }
}
