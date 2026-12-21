package com.example.data.media

import com.example.domain.DownloadFormat
import com.example.domain.MediaFetchState
import com.example.domain.ReelMetadata
import com.example.domain.VideoQualityOption
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException

/**
 * Pure-Kotlin YouTube Videos & Shorts extractor that talks directly to YouTube's
 * InnerTube `/youtubei/v1/player` API using rotating mobile/VR client profiles,
 * returning direct unencrypted MP4/M4A stream URLs without requiring users to
 * open an external browser or configure a backend server.
 */
class YouTubeInnerTubeExtractor(
    private val httpClient: OkHttpClient
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private data class InnerTubeClient(
        val name: String,
        val version: String,
        val clientIdHeader: String,
        val userAgent: String,
        val osName: String,
        val osVersion: String,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val androidSdkVersion: Int? = null,
        val embedThirdParty: Boolean = false
    )

    private val clientProfiles = listOf(
        // 1. ANDROID_VR returns unencrypted direct progressive & adaptive 1080p/720p + AAC streams
        InnerTubeClient(
            name = "ANDROID_VR",
            version = "1.65.10",
            clientIdHeader = "28",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            osName = "Android",
            osVersion = "12L",
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            androidSdkVersion = 32
        ),
        // 2. Standard YouTube Android app client
        InnerTubeClient(
            name = "ANDROID",
            version = "20.10.38",
            clientIdHeader = "3",
            userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip",
            osName = "Android",
            osVersion = "14",
            androidSdkVersion = 34
        ),
        // 3. YouTube iOS app client
        InnerTubeClient(
            name = "IOS",
            version = "20.10.4",
            clientIdHeader = "5",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            osName = "iPhone",
            osVersion = "18.3.2.22D82",
            deviceMake = "Apple",
            deviceModel = "iPhone16,2"
        ),
        // 4. Embedded TV client (works on many videos restricted on mobile clients)
        InnerTubeClient(
            name = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            version = "2.0",
            clientIdHeader = "85",
            userAgent = "Mozilla/5.0 (SMART-TV; LINUX; Tizen 6.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/6.0 TV Safari/538.1",
            osName = "Tizen",
            osVersion = "6.0",
            embedThirdParty = true
        )
    )

    fun extract(
        canonicalUrl: String,
        originalUrl: String,
        videoId: String,
        isShort: Boolean,
        excludeClientNames: Set<String> = emptySet()
    ): MediaFetchState {
        // Grab reliable title/author/thumb from public oEmbed first
        val oembed = fetchOEmbed(canonicalUrl, videoId)

        var bestResult: MediaFetchState.Success? = null
        var bestScore = -1
        var progressiveBackupUrl: String? = null
        var progressiveBackupUa: String? = null
        var lastNetworkError: String? = null
        var lastPlayabilityReason: String? = null

        // Layer 1: InnerTube /youtubei/v1/player across client profiles (android_vr/android/ios/tv)
        for (profile in clientProfiles) {
            if (profile.name in excludeClientNames) continue
            try {
                val bodyJson = buildClientPayload(profile, videoId)
                val request = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .post(bodyJson.toRequestBody(jsonMediaType))
                    .header("User-Agent", profile.userAgent)
                    .header("X-YouTube-Client-Name", profile.clientIdHeader)
                    .header("X-YouTube-Client-Version", profile.version)
                    .header("Origin", "https://www.youtube.com")
                    .header("Accept", "application/json")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val rawJson = response.body?.string().orEmpty()
                    if (!rawJson.trimStart().startsWith("{")) return@use

                    val parsed = parsePlayerResponse(
                        playerJson = rawJson,
                        canonicalUrl = canonicalUrl,
                        originalUrl = originalUrl,
                        videoId = videoId,
                        isShort = isShort,
                        clientUserAgent = profile.userAgent,
                        sourceClientName = profile.name,
                        fallbackTitle = oembed.title,
                        fallbackAuthor = oembed.author,
                        fallbackThumb = oembed.thumbnail
                    )

                    when (parsed) {
                        is MediaFetchState.Success -> {
                            val meta = parsed.metadata
                            if (!meta.progressiveVideoUrl.isNullOrBlank() && progressiveBackupUrl == null) {
                                progressiveBackupUrl = meta.progressiveVideoUrl
                                progressiveBackupUa = meta.downloadUserAgent
                            }
                            val quality = estimateBestHeight(meta)
                            val optionBonus = meta.qualityOptions.size * 10
                            val hasProgBonus = if (!meta.progressiveVideoUrl.isNullOrBlank()) 500 else 0
                            val score = quality + optionBonus + hasProgBonus

                            if (score > bestScore || bestResult == null) {
                                bestResult = parsed
                                bestScore = score
                            }
                            // Stop early once we have high-res options AND a guaranteed progressive backup
                            if (quality >= 1080 && !meta.progressiveVideoUrl.isNullOrBlank()) {
                                return parsed
                            }
                        }
                        is MediaFetchState.Error -> {
                            if (parsed.message.isNotBlank() && lastPlayabilityReason == null) {
                                lastPlayabilityReason = parsed.message
                            }
                        }
                        else -> Unit
                    }
                }
            } catch (_: UnknownHostException) {
                lastNetworkError = "No internet connection. Check Wi-Fi or mobile data and try again."
            } catch (_: SocketTimeoutException) {
                lastNetworkError = "Connection to YouTube timed out. Please try again."
            } catch (e: IOException) {
                lastNetworkError = e.localizedMessage ?: "Network error while contacting YouTube."
            }
        }

        bestResult?.let { winner ->
            val meta = winner.metadata
            val patched = if (meta.progressiveVideoUrl.isNullOrBlank() && !progressiveBackupUrl.isNullOrBlank()) {
                meta.copy(
                    progressiveVideoUrl = progressiveBackupUrl,
                    downloadUserAgent = meta.downloadUserAgent ?: progressiveBackupUa
                )
            } else meta
            return MediaFetchState.Success(patched)
        }

        // Layer 2: HTML watch/shorts page scrape fallback (ytInitialPlayerResponse)
        val htmlResult = fetchViaWebHtml(
            canonicalUrl = canonicalUrl,
            originalUrl = originalUrl,
            videoId = videoId,
            isShort = isShort,
            oembed = oembed
        )
        if (htmlResult is MediaFetchState.Success) {
            return htmlResult
        }

        if (lastNetworkError != null && lastPlayabilityReason == null) {
            return MediaFetchState.Error(
                title = "Network Error",
                message = lastNetworkError,
                canUseDemo = false,
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        }

        val kindLabel = if (isShort) "YouTube Short" else "YouTube Video"
        val detail = lastPlayabilityReason?.takeIf {
            it.contains("private", true) ||
                it.contains("unavailable", true) ||
                it.contains("members", true) ||
                it.contains("age", true) ||
                it.contains("sign in", true)
        }
        return MediaFetchState.Error(
            title = if (detail != null) "$kindLabel Restricted" else "$kindLabel Stream Blocked",
            message = detail
                ?: "YouTube didn't expose a direct stream for this video right now. Retry once, or add a Cobalt / yt-dlp JSON API URL in Settings.",
            canUseDemo = false,
            canOpenWebExtractor = true,
            targetUrl = canonicalUrl
        )
    }

    private fun buildClientPayload(profile: InnerTubeClient, videoId: String): String {
        val clientObj = JSONObject().apply {
            put("clientName", profile.name)
            put("clientVersion", profile.version)
            put("hl", "en")
            put("gl", "US")
            put("osName", profile.osName)
            put("osVersion", profile.osVersion)
            put("userAgent", profile.userAgent)
            profile.deviceMake?.let { put("deviceMake", it) }
            profile.deviceModel?.let { put("deviceModel", it) }
            profile.androidSdkVersion?.let { put("androidSdkVersion", it) }
        }
        val contextObj = JSONObject().apply {
            put("client", clientObj)
            if (profile.embedThirdParty) {
                put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/"))
            }
        }
        return JSONObject().apply {
            put("context", contextObj)
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            put("playbackContext", JSONObject().put(
                "contentPlaybackContext",
                JSONObject().put("html5Preference", "HTML5_PREF_WANTS")
            ))
        }.toString()
    }

    private data class OEmbedMeta(
        val title: String? = null,
        val author: String? = null,
        val thumbnail: String
    )

    private fun fetchOEmbed(canonicalUrl: String, videoId: String): OEmbedMeta {
        var title: String? = null
        var author: String? = null
        var thumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        runCatching {
            val encoded = URLEncoder.encode(canonicalUrl, "UTF-8")
            val req = Request.Builder()
                .url("https://www.youtube.com/oembed?url=$encoded&format=json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    if (body.trimStart().startsWith("{")) {
                        val obj = JSONObject(body)
                        title = obj.optString("title").takeIf { it.isNotBlank() }
                        author = obj.optString("author_name").takeIf { it.isNotBlank() }
                        obj.optString("thumbnail_url").takeIf { it.startsWith("http") }?.let { thumb = it }
                    }
                }
            }
        }
        return OEmbedMeta(title, author, thumb)
    }

    private fun fetchViaWebHtml(
        canonicalUrl: String,
        originalUrl: String,
        videoId: String,
        isShort: Boolean,
        oembed: OEmbedMeta
    ): MediaFetchState {
        val mobileUa =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        val pageUrls = buildList {
            if (isShort) add("https://www.youtube.com/shorts/$videoId")
            add("https://www.youtube.com/watch?v=$videoId")
        }.distinct()

        for (pageUrl in pageUrls) {
            runCatching {
                val req = Request.Builder()
                    .url(pageUrl)
                    .header("User-Agent", mobileUa)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Cookie", "CONSENT=YES+1")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val html = resp.body?.string().orEmpty()
                    val playerJson = extractYtInitialPlayerJson(html) ?: return@use
                    val res = parsePlayerResponse(
                        playerJson = playerJson,
                        canonicalUrl = canonicalUrl,
                        originalUrl = originalUrl,
                        videoId = videoId,
                        isShort = isShort,
                        clientUserAgent = mobileUa,
                        fallbackTitle = oembed.title,
                        fallbackAuthor = oembed.author,
                        fallbackThumb = oembed.thumbnail
                    )
                    if (res is MediaFetchState.Success) return res
                }
            }
        }
        return MediaFetchState.Error(
            title = "Stream Unavailable",
            message = "Could not extract a direct YouTube stream.",
            canOpenWebExtractor = true,
            targetUrl = canonicalUrl
        )
    }

    internal fun extractYtInitialPlayerJson(html: String): String? {
        val markers = listOf("var ytInitialPlayerResponse = ", "ytInitialPlayerResponse = ")
        for (marker in markers) {
            val idx = html.indexOf(marker)
            if (idx >= 0) {
                return extractBalancedJsonObject(html, idx + marker.length)
            }
        }
        return null
    }

    private fun extractBalancedJsonObject(text: String, startOffset: Int): String? {
        val openIdx = text.indexOf('{', startOffset)
        if (openIdx < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in openIdx until text.length) {
            val c = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && inString) {
                escaped = true
                continue
            }
            if (c == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (c == '{') depth++
                else if (c == '}') {
                    depth--
                    if (depth == 0) return text.substring(openIdx, i + 1)
                }
            }
        }
        return null
    }

    private data class StreamCandidate(
        val url: String,
        val height: Int,
        val resolutionLabel: Int,
        val contentLength: Long,
        val isH264: Boolean,
        val isWebmVp9: Boolean,
        val bitrate: Int
    )

    internal fun parsePlayerResponse(
        playerJson: String,
        canonicalUrl: String,
        originalUrl: String,
        videoId: String,
        isShort: Boolean,
        clientUserAgent: String? = null,
        sourceClientName: String? = null,
        fallbackTitle: String? = null,
        fallbackAuthor: String? = null,
        fallbackThumb: String? = null
    ): MediaFetchState {
        val root = runCatching { JSONObject(playerJson) }.getOrNull()
            ?: return MediaFetchState.Error(
                title = "YouTube Parse Error",
                message = "Could not read YouTube player metadata.",
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )

        val playability = root.optJSONObject("playabilityStatus")
        val playStatus = playability?.optString("status").orEmpty()
        if (playStatus.isNotBlank() && !playStatus.equals("OK", ignoreCase = true)) {
            val reason = playability?.optString("reason").orEmpty()
                .ifBlank { "This YouTube video cannot be played directly ($playStatus)." }
            return MediaFetchState.Error(
                title = "YouTube Restricted",
                message = reason,
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        }

        val videoDetails = root.optJSONObject("videoDetails")
        val title = videoDetails?.optString("title").orEmpty().ifBlank {
            fallbackTitle ?: if (isShort) "YouTube Short $videoId" else "YouTube Video $videoId"
        }
        val author = videoDetails?.optString("author").orEmpty().ifBlank {
            fallbackAuthor ?: "YouTube"
        }.let { if (it.startsWith("@")) it else "@$it" }
        val caption = videoDetails?.optString("shortDescription").orEmpty()
            .ifBlank { "Saved from YouTube" }
            .take(500)
        val duration = videoDetails?.optString("lengthSeconds")?.toIntOrNull()?.coerceAtLeast(1) ?: 30
        val thumb = videoDetails?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.let { arr ->
            if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null
        }?.takeIf { it.startsWith("http") }
            ?: fallbackThumb
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        val streamingData = root.optJSONObject("streamingData")
        val progressiveList = mutableListOf<StreamCandidate>()

        streamingData?.optJSONArray("formats")?.let { formats ->
            for (i in 0 until formats.length()) {
                val item = formats.optJSONObject(i) ?: continue
                val directUrl = item.optString("url").trim()
                val mime = item.optString("mimeType").lowercase()
                if (directUrl.startsWith("http") && mime.contains("video/mp4")) {
                    val h = item.optInt("height", 360)
                    val w = item.optInt("width", 0)
                    val res = if (w > 0 && h > 0) minOf(w, h) else h
                    progressiveList.add(
                        StreamCandidate(
                            url = directUrl,
                            height = h,
                            resolutionLabel = res,
                            contentLength = item.optString("contentLength").toLongOrNull() ?: 0L,
                            isH264 = mime.contains("avc1"),
                            isWebmVp9 = false,
                            bitrate = item.optInt("bitrate", 0)
                        )
                    )
                }
            }
        }

        val adaptiveMp4List = mutableListOf<StreamCandidate>()
        val adaptiveWebmList = mutableListOf<StreamCandidate>()
        var bestAudioM4aUrl: String? = null
        var bestAudioM4aBitrate = -1
        var bestAudioM4aSize = 0L
        var bestAudioWebmUrl: String? = null
        var bestAudioWebmBitrate = -1
        var bestAudioWebmSize = 0L

        streamingData?.optJSONArray("adaptiveFormats")?.let { adaptive ->
            for (i in 0 until adaptive.length()) {
                val item = adaptive.optJSONObject(i) ?: continue
                val directUrl = item.optString("url").trim()
                val mime = item.optString("mimeType").lowercase()
                if (!directUrl.startsWith("http")) continue
                val contentLength = item.optString("contentLength").toLongOrNull() ?: 0L
                val bitrate = item.optInt("bitrate", 0)
                val h = item.optInt("height", 0)
                val w = item.optInt("width", 0)
                val res = if (w > 0 && h > 0) minOf(w, h) else h

                when {
                    mime.startsWith("video/mp4") && h > 0 -> {
                        adaptiveMp4List.add(
                            StreamCandidate(
                                url = directUrl,
                                height = h,
                                resolutionLabel = res,
                                contentLength = contentLength,
                                isH264 = mime.contains("avc1"),
                                isWebmVp9 = false,
                                bitrate = bitrate
                            )
                        )
                    }
                    mime.startsWith("video/webm") && h > 0 -> {
                        adaptiveWebmList.add(
                            StreamCandidate(
                                url = directUrl,
                                height = h,
                                resolutionLabel = res,
                                contentLength = contentLength,
                                isH264 = false,
                                isWebmVp9 = mime.contains("vp9") || mime.contains("vp09"),
                                bitrate = bitrate
                            )
                        )
                    }
                    mime.startsWith("audio/mp4") -> {
                        if (bitrate > bestAudioM4aBitrate) {
                            bestAudioM4aBitrate = bitrate
                            bestAudioM4aUrl = directUrl
                            bestAudioM4aSize = contentLength
                        }
                    }
                    mime.startsWith("audio/webm") -> {
                        if (bitrate > bestAudioWebmBitrate) {
                            bestAudioWebmBitrate = bitrate
                            bestAudioWebmUrl = directUrl
                            bestAudioWebmSize = contentLength
                        }
                    }
                }
            }
        }

        val bestAudioUrl = bestAudioM4aUrl ?: bestAudioWebmUrl
        val bestAudioSize = if (bestAudioM4aUrl != null) bestAudioM4aSize else bestAudioWebmSize
        val sortedProgressive = progressiveList.sortedByDescending { it.resolutionLabel }
        val bestProgressive = sortedProgressive.firstOrNull()

        // Prefer H.264 (avc1) for universal Android MP4 muxing; fall back to VP9/WebM for 4K/2K
        val preferredMp4Adaptive = adaptiveMp4List
            .filter { it.isH264 }
            .ifEmpty { adaptiveMp4List }
            .sortedWith(compareByDescending<StreamCandidate> { it.resolutionLabel }.thenByDescending { it.bitrate })
        val preferredWebmAdaptive = adaptiveWebmList
            .sortedWith(compareByDescending<StreamCandidate> { it.resolutionLabel }.thenByDescending { it.bitrate })

        fun mapBucket(res: Int): DownloadFormat? = when {
            res >= 1900 -> DownloadFormat.UHD_4K
            res in 1300..1899 -> DownloadFormat.QHD_2K
            res in 900..1299 -> DownloadFormat.HD_1080
            res in 620..899 -> DownloadFormat.SD_720
            res in 420..619 -> DownloadFormat.SD_480
            res in 300..419 -> DownloadFormat.SD_360
            res in 200..299 -> DownloadFormat.LOW_240
            res in 100..199 -> DownloadFormat.LOW_144
            else -> null
        }

        val optionsMap = linkedMapOf<DownloadFormat, VideoQualityOption>()

        // 1. Add all real progressive MP4 streams (instant single-file download with built-in audio)
        for (prog in sortedProgressive) {
            val fmt = mapBucket(prog.resolutionLabel) ?: continue
            if (!optionsMap.containsKey(fmt)) {
                optionsMap[fmt] = VideoQualityOption(
                    format = fmt,
                    streamUrl = prog.url,
                    audioUrl = null,
                    sizeBytes = prog.contentLength.coerceAtLeast((duration * fmt.sizeMultiplier * 220_000L).toLong()),
                    containerExt = "mp4",
                    mimeType = "video/mp4",
                    isProgressive = true,
                    codecHint = "progressive"
                )
            }
        }

        // 2. Add H.264/MP4 adaptive streams (losslessly muxed with AAC M4A audio on-device)
        if (!bestAudioM4aUrl.isNullOrBlank()) {
            for (cand in preferredMp4Adaptive) {
                val fmt = mapBucket(cand.resolutionLabel) ?: continue
                if (!optionsMap.containsKey(fmt)) {
                    val estSize = if (cand.contentLength > 0L) cand.contentLength + bestAudioM4aSize else 0L
                    optionsMap[fmt] = VideoQualityOption(
                        format = fmt,
                        streamUrl = cand.url,
                        audioUrl = bestAudioM4aUrl,
                        sizeBytes = estSize,
                        containerExt = "mp4",
                        mimeType = "video/mp4",
                        isProgressive = false,
                        codecHint = if (cand.isH264) "h264" else "mp4"
                    )
                }
            }
        }

        // 3. Add WebM/VP9 adaptive streams (commonly exposes 4K 2160p & 2K 1440p)
        if (!bestAudioWebmUrl.isNullOrBlank()) {
            for (cand in preferredWebmAdaptive) {
                val fmt = mapBucket(cand.resolutionLabel) ?: continue
                if (!optionsMap.containsKey(fmt)) {
                    val estSize = if (cand.contentLength > 0L) cand.contentLength + bestAudioWebmSize else 0L
                    optionsMap[fmt] = VideoQualityOption(
                        format = fmt,
                        streamUrl = cand.url,
                        audioUrl = bestAudioWebmUrl,
                        sizeBytes = estSize,
                        containerExt = "webm",
                        mimeType = "video/webm",
                        isProgressive = false,
                        codecHint = "vp9"
                    )
                }
            }
        }

        // Build final sorted quality list (4K -> 2K -> 1080p -> 720p -> 480p -> 360p -> 240p -> 144p -> Audio)
        val orderedOptions = buildList {
            for (fmt in DownloadFormat.allVideoFormats) {
                optionsMap[fmt]?.let { add(it) }
            }
            if (!bestAudioUrl.isNullOrBlank()) {
                val isM4a = bestAudioM4aUrl != null
                add(
                    VideoQualityOption(
                        format = DownloadFormat.AUDIO_MP3,
                        streamUrl = bestAudioUrl,
                        audioUrl = null,
                        sizeBytes = bestAudioSize.coerceAtLeast((duration * 16_000L)),
                        containerExt = if (isM4a) "m4a" else "webm",
                        mimeType = if (isM4a) "audio/mp4" else "audio/webm",
                        isProgressive = true,
                        codecHint = if (isM4a) "aac" else "opus"
                    )
                )
            }
        }

        if (orderedOptions.isEmpty()) {
            return MediaFetchState.Error(
                title = "Stream Protected",
                message = "YouTube did not expose a direct unencrypted stream for this video.",
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        }

        val opt1080 = optionsMap[DownloadFormat.HD_1080]
        val opt720 = optionsMap[DownloadFormat.SD_720]
        val bestVideoOpt = DownloadFormat.allVideoFormats.firstNotNullOfOrNull { optionsMap[it] }

        val adaptive1080Url = opt1080?.takeIf { !it.isProgressive }?.streamUrl
        val adaptive720Url = opt720?.takeIf { !it.isProgressive }?.streamUrl

        val hd1080Url = opt1080?.streamUrl ?: bestVideoOpt?.streamUrl
        val sd720Url = opt720?.streamUrl ?: bestProgressive?.url ?: bestVideoOpt?.streamUrl

        val primarySize = (opt1080?.sizeBytes?.takeIf { it > 0L }
            ?: bestVideoOpt?.sizeBytes?.takeIf { it > 0L }
            ?: (duration * 380_000L)).coerceAtLeast(350_000L)

        return MediaFetchState.Success(
            ReelMetadata(
                canonicalUrl = canonicalUrl,
                originalUrl = originalUrl,
                shortcode = videoId,
                title = title,
                creatorHandle = author,
                caption = caption,
                durationSeconds = duration,
                baseSizeBytes1080p = primarySize,
                thumbnailUrl = thumb,
                thumbnailResName = if (isShort) "img_reel_tech" else "img_reel_travel",
                videoUrl1080p = hd1080Url,
                videoUrl720p = sd720Url,
                audioUrlMp3 = bestAudioUrl ?: bestProgressive?.url,
                isDemo = false,
                isDirectMedia = false,
                refererUrl = "https://www.youtube.com/",
                downloadUserAgent = clientUserAgent,
                progressiveVideoUrl = bestProgressive?.url,
                adaptiveVideoUrl1080p = adaptive1080Url,
                adaptiveVideoUrl720p = adaptive720Url,
                adaptiveAudioUrlM4a = bestAudioM4aUrl,
                qualityOptions = orderedOptions,
                sourceClientName = sourceClientName
            )
        )
    }

    private fun estimateBestHeight(meta: ReelMetadata): Int = when {
        meta.optionFor(DownloadFormat.UHD_4K) != null -> 2160
        meta.optionFor(DownloadFormat.QHD_2K) != null -> 1440
        meta.optionFor(DownloadFormat.HD_1080) != null || !meta.adaptiveVideoUrl1080p.isNullOrBlank() -> 1080
        meta.optionFor(DownloadFormat.SD_720) != null || !meta.adaptiveVideoUrl720p.isNullOrBlank() -> 720
        meta.optionFor(DownloadFormat.SD_480) != null -> 480
        !meta.progressiveVideoUrl.isNullOrBlank() -> {
            if (meta.progressiveVideoUrl.contains("itag=22")) 720 else 360
        }
        else -> 0
    }
}
