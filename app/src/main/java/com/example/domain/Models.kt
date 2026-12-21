package com.example.domain

enum class AppTab(val label: String) {
    HOME("Home"),
    DOWNLOADS("Downloads"),
    AI_TOOLS("AI Tools"),
    SETTINGS("Settings")
}

enum class DownloadFormat(
    val id: String,
    val label: String,
    val shortLabel: String,
    val extension: String,
    val mimeType: String,
    val isAudio: Boolean,
    val sizeMultiplier: Float,
    val isImage: Boolean = false
) {
    UHD_4K(
        id = "UHD_4K",
        label = "Ultra HD Video (4K 2160p)",
        shortLabel = "4K 2160p",
        extension = "mp4",
        mimeType = "video/mp4",
        isAudio = false,
        sizeMultiplier = 2.6f
    ),
    QHD_2K(
        id = "QHD_2K",
        label = "Quad HD Video (2K 1440p)",
        shortLabel = "2K 1440p",
        extension = "mp4",
        mimeType = "video/mp4",
        isAudio = false,
        sizeMultiplier = 1.65f
    ),
    HD_1080(
        id = "HD_1080",
        label = "HD Video (1080p MP4)",
        shortLabel = "1080p MP4",
        extension = "mp4",
        mimeType = "video/mp4",
        isAudio = false,
        sizeMultiplier = 1.0f
    ),
    SD_720(
        id = "SD_720",
        label = "Standard Video (720p MP4)",
        shortLabel = "720p MP4",
        extension = "mp4",
        mimeType = "video/mp4",
        isAudio = false,
        sizeMultiplier = 0.56f
    ),
    SD_480(
        id = "SD_480",
        label = "SD Video (480p MP4)",
        shortLabel = "480p MP4",
        extension = "mp4",
        mimeType = "video/mp4",
        isAudio = false,
        sizeMultiplier = 0.34f
    ),
    SD_360(
        id = "SD_360",
        label = "Saver Video (360p MP4)",
        shortLabel = "360p MP4",
        extension = "mp4",
        mimeType = "video/mp4",
        isAudio = false,
        sizeMultiplier = 0.22f
    ),
    LOW_240(
        id = "LOW_240",
        label = "Low Data Video (240p MP4)",
        shortLabel = "240p MP4",
        extension = "mp4",
        mimeType = "video/mp4",
        isAudio = false,
        sizeMultiplier = 0.14f
    ),
    LOW_144(
        id = "LOW_144",
        label = "Minimal Video (144p MP4)",
        shortLabel = "144p MP4",
        extension = "mp4",
        mimeType = "video/mp4",
        isAudio = false,
        sizeMultiplier = 0.09f
    ),
    AUDIO_MP3(
        id = "AUDIO_MP3",
        label = "Audio Only (MP3)",
        shortLabel = "MP3 Audio",
        extension = "mp3",
        mimeType = "audio/mpeg",
        isAudio = true,
        sizeMultiplier = 0.14f
    ),
    IMAGE_JPG(
        id = "IMAGE_JPG",
        label = "HD Photo (JPG)",
        shortLabel = "HD Photo",
        extension = "jpg",
        mimeType = "image/jpeg",
        isAudio = false,
        sizeMultiplier = 0.25f,
        isImage = true
    );

    companion object {
        val selectableFormats: List<DownloadFormat> = listOf(HD_1080, SD_720, AUDIO_MP3)
        val allVideoFormats: List<DownloadFormat> = listOf(
            UHD_4K, QHD_2K, HD_1080, SD_720, SD_480, SD_360, LOW_240, LOW_144
        )

        fun fromId(id: String): DownloadFormat =
            entries.firstOrNull { it.id == id } ?: HD_1080
    }
}

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED
}

enum class AiToolType(
    val id: String,
    val title: String,
    val subtitle: String,
    val shortTitle: String
) {
    WEB_SEARCH(
        id = "WEB_SEARCH",
        title = "Web Video Search",
        subtitle = "Search the live web with Gemini & send video links to download",
        shortTitle = "Search Web"
    ),
    SUMMARIZER(
        id = "SUMMARIZER",
        title = "Smart Summarizer",
        subtitle = "Condense the Reel into crisp bullet points & key takeaway",
        shortTitle = "Summarize"
    ),
    COPY_GENERATOR(
        id = "COPY_GENERATOR",
        title = "Titles & Hashtags",
        subtitle = "Generate viral titles, engaging captions & niche hashtags",
        shortTitle = "Viral Copy"
    ),
    SCRIPT_EXTRACTOR(
        id = "SCRIPT_EXTRACTOR",
        title = "Script & Quotes",
        subtitle = "Extract spoken hooks, quotable lines & step-by-step tips",
        shortTitle = "Script"
    ),
    AUTO_CATEGORIZER(
        id = "AUTO_CATEGORIZER",
        title = "Auto-Categorizer",
        subtitle = "Tag Reels into folders: Tech, Recipes, Travel, Music & more",
        shortTitle = "Categorize"
    ),
    TRANSLATOR(
        id = "TRANSLATOR",
        title = "Caption Translator",
        subtitle = "One-tap translation into English, Hindi, Spanish & more",
        shortTitle = "Translate"
    );

    companion object {
        fun fromId(id: String): AiToolType =
            entries.firstOrNull { it.id == id } ?: SUMMARIZER
    }
}

data class VideoQualityOption(
    val format: DownloadFormat,
    val streamUrl: String,
    val audioUrl: String? = null,
    val sizeBytes: Long = 0L,
    val containerExt: String = "mp4",
    val mimeType: String = "video/mp4",
    val isProgressive: Boolean = false,
    val codecHint: String = "h264"
)

data class ReelMetadata(
    val canonicalUrl: String,
    val originalUrl: String,
    val shortcode: String,
    val title: String,
    val creatorHandle: String,
    val caption: String,
    val durationSeconds: Int,
    val baseSizeBytes1080p: Long,
    val thumbnailUrl: String? = null,
    val thumbnailResName: String = "img_reel_tech",
    val videoUrl1080p: String? = null,
    val videoUrl720p: String? = null,
    val audioUrlMp3: String? = null,
    val suggestedCategory: String? = null,
    val isDemo: Boolean = false,
    val isDirectMedia: Boolean = false,
    val isImagePost: Boolean = false,
    val imageUrl: String? = null,
    val refererUrl: String? = null,
    val downloadUserAgent: String? = null,
    val progressiveVideoUrl: String? = null,
    val adaptiveVideoUrl1080p: String? = null,
    val adaptiveVideoUrl720p: String? = null,
    val adaptiveAudioUrlM4a: String? = null,
    val qualityOptions: List<VideoQualityOption> = emptyList(),
    val isProxiedByBackend: Boolean = false,
    val sourceClientName: String? = null
) {
    fun optionFor(format: DownloadFormat): VideoQualityOption? =
        qualityOptions.firstOrNull { it.format == format }

    fun availableFormats(): List<DownloadFormat> = when {
        isImagePost -> listOf(DownloadFormat.IMAGE_JPG)
        qualityOptions.isNotEmpty() -> qualityOptions.map { it.format }.distinct()
        else -> DownloadFormat.selectableFormats
    }

    fun estimatedSizeBytes(format: DownloadFormat): Long {
        val exact = optionFor(format)?.sizeBytes ?: 0L
        if (exact > 0L) return exact
        return if (isDirectMedia || isImagePost) baseSizeBytes1080p.coerceAtLeast(80_000L)
        else (baseSizeBytes1080p * format.sizeMultiplier).toLong().coerceAtLeast(180_000L)
    }

    fun mediaUrlFor(format: DownloadFormat): String? {
        optionFor(format)?.streamUrl?.takeIf { it.isNotBlank() }?.let { return it }
        return when (format) {
            DownloadFormat.UHD_4K, DownloadFormat.QHD_2K, DownloadFormat.HD_1080 ->
                videoUrl1080p ?: videoUrl720p ?: progressiveVideoUrl ?: imageUrl
            DownloadFormat.SD_720, DownloadFormat.SD_480, DownloadFormat.SD_360,
            DownloadFormat.LOW_240, DownloadFormat.LOW_144 ->
                videoUrl720p ?: progressiveVideoUrl ?: videoUrl1080p ?: imageUrl
            DownloadFormat.AUDIO_MP3 ->
                audioUrlMp3 ?: adaptiveAudioUrlM4a ?: progressiveVideoUrl ?: videoUrl720p ?: videoUrl1080p
            DownloadFormat.IMAGE_JPG ->
                imageUrl ?: thumbnailUrl
        }
    }

    fun adaptiveVideoUrlFor(format: DownloadFormat): String? {
        optionFor(format)?.let { opt ->
            return if (!opt.isProgressive && !opt.audioUrl.isNullOrBlank()) opt.streamUrl else null
        }
        return when (format) {
            DownloadFormat.UHD_4K, DownloadFormat.QHD_2K, DownloadFormat.HD_1080 ->
                adaptiveVideoUrl1080p ?: adaptiveVideoUrl720p
            DownloadFormat.SD_720, DownloadFormat.SD_480, DownloadFormat.SD_360,
            DownloadFormat.LOW_240, DownloadFormat.LOW_144 ->
                adaptiveVideoUrl720p ?: adaptiveVideoUrl1080p
            else -> null
        }
    }

    fun adaptiveAudioUrlFor(format: DownloadFormat): String? =
        optionFor(format)?.audioUrl ?: adaptiveAudioUrlM4a

    fun needsAdaptiveMux(format: DownloadFormat): Boolean {
        if (format.isAudio || format.isImage) return false
        optionFor(format)?.let { opt ->
            return !opt.isProgressive && !opt.audioUrl.isNullOrBlank()
        }
        return !adaptiveVideoUrlFor(format).isNullOrBlank() &&
            !adaptiveAudioUrlM4a.isNullOrBlank() &&
            adaptiveVideoUrlFor(format) == mediaUrlFor(format)
    }
}

data class DownloadTask(
    val id: String,
    val metadata: ReelMetadata,
    val format: DownloadFormat,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Float = 0f,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = metadata.estimatedSizeBytes(format),
    val speedBytesPerSec: Long = 0L,
    val errorMessage: String? = null,
    val savedReelId: Long? = null,
    val savedToGallery: Boolean = false,
    val isPreparing: Boolean = true,
    val hasRealContentLength: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class UrlValidationResult(
    val isValid: Boolean,
    val canonicalUrl: String = "",
    val shortcode: String = "",
    val removedParams: List<String> = emptyList(),
    val isDirectMedia: Boolean = false,
    val isWebPage: Boolean = false,
    val contentKind: String = "reel",
    val storyUsername: String? = null,
    val errorMessage: String? = null
)

data class WebSearchSource(
    val title: String,
    val url: String,
    val isDirectMedia: Boolean = false,
    val isInstagramReel: Boolean = false
)

sealed interface WebSearchState {
    data object Idle : WebSearchState
    data object Loading : WebSearchState
    data class Success(
        val query: String,
        val summary: String,
        val sources: List<WebSearchSource>,
        val latencyMs: Long
    ) : WebSearchState
    data class Error(val message: String, val needsApiKey: Boolean = false) : WebSearchState
}

sealed interface MediaFetchState {
    data object Idle : MediaFetchState
    data object Loading : MediaFetchState
    data class Success(val metadata: ReelMetadata) : MediaFetchState
    data class Error(
        val title: String,
        val message: String,
        val canUseDemo: Boolean = false,
        val canOpenWebExtractor: Boolean = false,
        val targetUrl: String? = null
    ) : MediaFetchState
}

sealed interface GeminiConnectionState {
    data object Idle : GeminiConnectionState
    data object Testing : GeminiConnectionState
    data class Connected(val latencyMs: Long, val model: String = "gemini-3.5-flash-lite") : GeminiConnectionState
    data class Error(val message: String) : GeminiConnectionState
}

sealed interface AiResultState {
    data object Idle : AiResultState
    data class Loading(val tool: AiToolType) : AiResultState
    data class Success(
        val tool: AiToolType,
        val output: String,
        val detectedCategory: String? = null,
        val targetLanguage: String? = null,
        val reelId: Long? = null,
        val latencyMs: Long = 0L
    ) : AiResultState
    data class Error(val tool: AiToolType, val message: String, val needsApiKey: Boolean = false) : AiResultState
}

data class AppSettings(
    val isDarkMode: Boolean = true,
    val defaultQuality: DownloadFormat = DownloadFormat.HD_1080,
    val autoPasteClipboard: Boolean = true,
    val autoDownloadOnPaste: Boolean = true,
    val autoSaveToGallery: Boolean = true,
    val demoModeEnabled: Boolean = false,
    val backendBaseUrl: String = ""
)

data class StorageSummary(
    val mediaBytes: Long = 0L,
    val cacheBytes: Long = 0L,
    val reelCount: Int = 0,
    val aiNoteCount: Int = 0
)

val AI_CATEGORIES = listOf(
    "Tech",
    "Recipes",
    "Travel",
    "Music",
    "Comedy",
    "Gaming",
    "Motivation",
    "Fitness"
)

val SUPPORTED_LANGUAGES = listOf(
    "English",
    "Hindi",
    "Spanish",
    "French",
    "Arabic",
    "Japanese",
    "Portuguese",
    "German",
    "Korean",
    "Gujarati",
    "Urdu"
)
