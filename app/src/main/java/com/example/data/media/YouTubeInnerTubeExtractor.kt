package com.example.data.media

import com.example.domain.MediaFetchState
import com.example.domain.ReelMetadata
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
        isShort: Boolean
    ): MediaFetchState {
        // Grab reliable title/author/thumb from public oEmbed first
        val oembed = fetchOEmbed(canonicalUrl, videoId)

        var bestFallback: MediaFetchState.Success? = null
        var bestFallbackHeight = 0
        var lastNetworkError: String? = null
        var lastPlayabilityReason: String? = null

        // Layer 1: InnerTube /youtubei/v1/player across client profiles
        for (profile in clientProfiles) {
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
                        fallbackTitle = oembed.title,
                        fallbackAuthor = oembed.author,
                        fallbackThumb = oembed.thumbnail
                    )

                    when (parsed) {
                        is MediaFetchState.Success -> {
                            val quality = estimateBestHeight(parsed.metadata)
                            // If we already got 1080p (or 720p with audio), return immediately!
                            if (quality >= 1080 || (quality >= 720 && !parsed.metadata.adaptiveVideoUrl720p.isNullOrBlank())) {
                                return parsed
                            }
                            if (quality > bestFallbackHeight || bestFallback == null) {
                                bestFallback = parsed
                                bestFallbackHeight = quality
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

        if (bestFallback != null) {
            return bestFallback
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
        val contentLength: Long,
        val isH264: Boolean,
        val bitrate: Int
    )

    internal fun parsePlayerResponse(
        playerJson: String,
        canonicalUrl: String,
        originalUrl: String,
        videoId: String,
        isShort: Boolean,
        clientUserAgent: String? = null,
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
                    progressiveList.add(
                        StreamCandidate(
                            url = directUrl,
                            height = item.optInt("height", 360),
                            contentLength = item.optString("contentLength").toLongOrNull() ?: 0L,
                            isH264 = mime.contains("avc1"),
                            bitrate = item.optInt("bitrate", 0)
                        )
                    )
                }
            }
        }

        val adaptiveVideoList = mutableListOf<StreamCandidate>()
        var bestAudioM4aUrl: String? = null
        var bestAudioM4aBitrate = -1
        var bestAudioM4aSize = 0L
        var bestAudioOtherUrl: String? = null
        var bestAudioOtherBitrate = -1

        streamingData?.optJSONArray("adaptiveFormats")?.let { adaptive ->
            for (i in 0 until adaptive.length()) {
                val item = adaptive.optJSONObject(i) ?: continue
                val directUrl = item.optString("url").trim()
                val mime = item.optString("mimeType").lowercase()
                if (!directUrl.startsWith("http")) continue
                val contentLength = item.optString("contentLength").toLongOrNull() ?: 0L
                val bitrate = item.optInt("bitrate", 0)

                when {
                    mime.startsWith("video/mp4") -> {
                        val height = item.optInt("height", 0)
                        if (height > 0) {
                            adaptiveVideoList.add(
                                StreamCandidate(
                                    url = directUrl,
                                    height = height,
                                    contentLength = contentLength,
                                    isH264 = mime.contains("avc1"),
                                    bitrate = bitrate
                                )
                            )
                        }
                    }
                    mime.startsWith("audio/mp4") -> {
                        if (bitrate > bestAudioM4aBitrate) {
                            bestAudioM4aBitrate = bitrate
                            bestAudioM4aUrl = directUrl
                            bestAudioM4aSize = contentLength
                        }
                    }
                    mime.startsWith("audio/webm") -> {
                        if (bitrate > bestAudioOtherBitrate) {
                            bestAudioOtherBitrate = bitrate
                            bestAudioOtherUrl = directUrl
                        }
                    }
                }
            }
        }

        val bestAudioUrl = bestAudioM4aUrl ?: bestAudioOtherUrl
        val sortedProgressive = progressiveList.sortedByDescending { it.height }
        val bestProgressive = sortedProgressive.firstOrNull()

        // Prefer H.264 (avc1) adaptive streams so Android's built-in MediaMuxer merges reliably on all devices
        val muxableAdaptive = adaptiveVideoList
            .filter { it.isH264 }
            .ifEmpty { adaptiveVideoList.filter { it.height <= 1080 } }
            .sortedWith(compareByDescending<StreamCandidate> { it.height }.thenByDescending { it.bitrate })

        val adaptive1080 = if (!bestAudioM4aUrl.isNullOrBlank()) {
            muxableAdaptive.firstOrNull { it.height in 721..1080 }
                ?: muxableAdaptive.firstOrNull { it.height <= 1080 }
        } else null

        val adaptive720 = if (!bestAudioM4aUrl.isNullOrBlank()) {
            muxableAdaptive.firstOrNull { it.height in 481..720 }
                ?: muxableAdaptive.firstOrNull { it.height <= 720 }
        } else null

        if (bestProgressive == null && adaptive1080 == null && adaptive720 == null && bestAudioUrl == null) {
            return MediaFetchState.Error(
                title = "Stream Protected",
                message = "YouTube did not expose a direct unencrypted stream for this video.",
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        }

        val progressive720 = sortedProgressive.firstOrNull { it.height in 481..720 }
        val hd1080Url = adaptive1080?.url ?: bestProgressive?.url
        val sd720Url = when {
            progressive720 != null -> progressive720.url
            adaptive720 != null -> adaptive720.url
            else -> bestProgressive?.url ?: adaptive1080?.url
        }

        val primarySize = when {
            adaptive1080 != null && adaptive1080.contentLength > 0L ->
                adaptive1080.contentLength + bestAudioM4aSize
            bestProgressive != null && bestProgressive.contentLength > 0L ->
                bestProgressive.contentLength
            else -> duration * 380_000L
        }.coerceAtLeast(350_000L)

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
                adaptiveVideoUrl1080p = adaptive1080?.url,
                adaptiveVideoUrl720p = adaptive720?.url,
                adaptiveAudioUrlM4a = bestAudioM4aUrl
            )
        )
    }

    private fun estimateBestHeight(meta: ReelMetadata): Int = when {
        !meta.adaptiveVideoUrl1080p.isNullOrBlank() -> 1080
        !meta.adaptiveVideoUrl720p.isNullOrBlank() -> 720
        !meta.progressiveVideoUrl.isNullOrBlank() -> {
            if (meta.progressiveVideoUrl.contains("itag=22")) 720 else 360
        }
        else -> 0
    }
}
