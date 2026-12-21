package com.example.data.media

import com.example.domain.MediaFetchState
import com.example.domain.ReelMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Cleanly separated Media Fetching Layer supporting Instagram Reels, Posts (video & photo),
 * Stories, and direct HD media URLs.
 *
 * Resolution order when Demo Mode is OFF (default):
 *  1. Direct media URLs (.mp4, .webm, .mov, .mp3, .jpg, .png, etc.)
 *  2. Configured Cobalt / yt-dlp JSON Extractor API (HTML responses safely detected, never crashing)
 *  3. On-device multi-endpoint public Instagram extractor (embed captioned, embed, canonical, og tags)
 *  4. Returns Error with `canOpenWebExtractor = true` so the ViewModel automatically runs the
 *     Silent In-App WebView Extractor without leaving the Home screen.
 */
class MediaFetcherRepository {
    private val httpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(6, 2, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    val demoReels: List<ReelMetadata> = listOf(
        ReelMetadata(
            canonicalUrl = "https://www.instagram.com/reel/DEMOtech01/",
            originalUrl = "https://www.instagram.com/reel/DEMOtech01/",
            shortcode = "DEMOtech01",
            title = "5 Desk Setup Upgrades Under $50",
            creatorHandle = "@pixelcraft.dev",
            caption = "Sample preview Reel for UI testing only. Turn off Demo Mode in Settings to fetch real Instagram Reels.",
            durationSeconds = 42,
            baseSizeBytes1080p = 18_400_000L,
            thumbnailResName = "img_reel_tech",
            suggestedCategory = "Tech",
            isDemo = true
        ),
        ReelMetadata(
            canonicalUrl = "https://www.instagram.com/reel/DEMOramen02/",
            originalUrl = "https://www.instagram.com/reel/DEMOramen02/",
            shortcode = "DEMOramen02",
            title = "10-Minute Creamy Garlic Ramen",
            creatorHandle = "@umamikitchen",
            caption = "Sample preview Reel for UI testing only. Turn off Demo Mode in Settings to fetch real Instagram Reels.",
            durationSeconds = 36,
            baseSizeBytes1080p = 15_200_000L,
            thumbnailResName = "img_reel_recipe",
            suggestedCategory = "Recipes",
            isDemo = true
        ),
        ReelMetadata(
            canonicalUrl = "https://www.instagram.com/reel/DEMOkyoto03/",
            originalUrl = "https://www.instagram.com/reel/DEMOkyoto03/",
            shortcode = "DEMOkyoto03",
            title = "Blue Hour Walk Through Kyoto Alleys",
            creatorHandle = "@wander.frames",
            caption = "Sample preview Reel for UI testing only. Turn off Demo Mode in Settings to fetch real Instagram Reels.",
            durationSeconds = 29,
            baseSizeBytes1080p = 21_900_000L,
            thumbnailResName = "img_reel_travel",
            suggestedCategory = "Travel",
            isDemo = true
        ),
        ReelMetadata(
            canonicalUrl = "https://www.instagram.com/reel/DEMOsynth04/",
            originalUrl = "https://www.instagram.com/reel/DEMOsynth04/",
            shortcode = "DEMOsynth04",
            title = "Late Night Synthwave Beat Flip",
            creatorHandle = "@neonpulse.beats",
            caption = "Sample preview Reel for UI testing only. Turn off Demo Mode in Settings to fetch real Instagram Reels.",
            durationSeconds = 31,
            baseSizeBytes1080p = 13_600_000L,
            thumbnailResName = "img_reel_music",
            suggestedCategory = "Music",
            isDemo = true
        )
    )

    suspend fun fetchReel(
        rawUrl: String,
        demoModeEnabled: Boolean,
        backendBaseUrl: String
    ): MediaFetchState = withContext(Dispatchers.IO) {
        val validation = InstagramUrlParser.validateAndClean(rawUrl)
        if (!validation.isValid) {
            return@withContext MediaFetchState.Error(
                title = "Invalid Link",
                message = validation.errorMessage ?: "Please paste a valid Instagram Reel, Post, Story, or direct .mp4 / .mp3 link.",
                canUseDemo = false
            )
        }

        // 1. Direct media link (.mp4, .mp3, .jpg, etc.) always downloads directly!
        if (validation.isDirectMedia) {
            return@withContext fetchDirectMediaPreview(validation.canonicalUrl, validation.shortcode)
        }

        if (demoModeEnabled) {
            val matchingDemo = demoReels.firstOrNull {
                it.shortcode.equals(validation.shortcode, ignoreCase = true)
            }
            if (matchingDemo != null) {
                delay(350)
                return@withContext MediaFetchState.Success(matchingDemo)
            }
        }

        // 2. Try configured Extractor API endpoint (safely ignoring HTML/misconfigured endpoints!)
        val endpoint = resolveFetchEndpoint(backendBaseUrl)
        var backendError: MediaFetchState.Error? = null
        if (!endpoint.isNullOrBlank()) {
            val backendResult = fetchFromBackend(
                endpoint = endpoint,
                canonicalUrl = validation.canonicalUrl,
                originalUrl = rawUrl.trim(),
                shortcode = validation.shortcode
            )
            if (backendResult is MediaFetchState.Success) {
                return@withContext backendResult
            }
            if (backendResult is MediaFetchState.Error) {
                backendError = backendResult
            }
        }

        // 3. For non-Instagram public pages, hand off to silent/browser extractor.
        if (validation.isWebPage) {
            return@withContext backendError ?: MediaFetchState.Error(
                title = "Extracting via In-App Engine",
                message = "Could not extract a direct .mp4 automatically. Opening built-in extractor to capture the video stream.",
                canUseDemo = false,
                canOpenWebExtractor = true,
                targetUrl = validation.canonicalUrl
            )
        }

        // 4. YouTube Videos & Shorts extraction (metadata via oEmbed + direct streams from player response)
        if (validation.contentKind == "youtube_video" || validation.contentKind == "youtube_short") {
            val ytResult = fetchYouTubeDirect(
                canonicalUrl = validation.canonicalUrl,
                originalUrl = rawUrl.trim(),
                videoId = validation.shortcode,
                isShort = validation.contentKind == "youtube_short"
            )
            if (ytResult is MediaFetchState.Success) {
                return@withContext ytResult
            }
            return@withContext if (ytResult is MediaFetchState.Error) {
                val note = if (backendError != null &&
                    backendError.title.contains("Invalid Extractor", ignoreCase = true)
                ) {
                    "${ytResult.message}\n\nNote: Your Extractor API URL in Settings returned HTML instead of JSON, so it was skipped."
                } else {
                    ytResult.message
                }
                ytResult.copy(message = note, canOpenWebExtractor = true, targetUrl = validation.canonicalUrl)
            } else {
                backendError ?: MediaFetchState.Error(
                    title = "Could Not Extract YouTube Video",
                    message = "YouTube requires a Cobalt / yt-dlp JSON API or Browser Extractor for this video.",
                    canOpenWebExtractor = true,
                    targetUrl = validation.canonicalUrl
                )
            }
        }

        // 5. Always try on-device public Instagram extraction (Reels, Posts, Stories) — even if backend returned HTML!
        val directResult = fetchPublicInstagramDirect(
            canonicalUrl = validation.canonicalUrl,
            originalUrl = rawUrl.trim(),
            shortcode = validation.shortcode,
            contentKind = validation.contentKind,
            storyUsername = validation.storyUsername
        )
        if (directResult is MediaFetchState.Success) {
            return@withContext directResult
        }

        // Never surface cryptic HTML-to-JSON parsing errors when direct extraction gives a clearer message
        return@withContext if (directResult is MediaFetchState.Error) {
            val note = if (backendError != null &&
                backendError.title.contains("Invalid Extractor", ignoreCase = true)
            ) {
                "${directResult.message}\n\nNote: Your Extractor API URL in Settings returned a web page (HTML) instead of JSON, so it was skipped."
            } else {
                directResult.message
            }
            directResult.copy(message = note, canOpenWebExtractor = true, targetUrl = validation.canonicalUrl)
        } else {
            backendError ?: MediaFetchState.Error(
                title = "Could Not Extract Automatically",
                message = "This public ${validation.contentKind} needs browser rendering to load the stream.",
                canOpenWebExtractor = true,
                targetUrl = validation.canonicalUrl
            )
        }
    }

    private fun fetchPublicInstagramDirect(
        canonicalUrl: String,
        originalUrl: String,
        shortcode: String,
        contentKind: String,
        storyUsername: String?
    ): MediaFetchState {
        // Resolve /share/ redirect links first if needed
        val effectiveCanonical = if (canonicalUrl.contains("/share/", ignoreCase = true)) {
            resolveRedirectUrl(canonicalUrl) ?: canonicalUrl
        } else {
            canonicalUrl
        }
        val effectiveParsed = InstagramUrlParser.validateAndClean(effectiveCanonical)
        val effectiveCode = if (effectiveParsed.isValid && !effectiveParsed.isWebPage) {
            effectiveParsed.shortcode
        } else shortcode

        val candidateUrls = buildList {
            if (contentKind == "story") {
                add(effectiveCanonical)
                if (!storyUsername.isNullOrBlank()) {
                    add("https://www.instagram.com/stories/$storyUsername/")
                }
            } else {
                add("https://www.instagram.com/reel/$effectiveCode/embed/captioned/")
                add("https://www.instagram.com/p/$effectiveCode/embed/captioned/")
                add("https://www.instagram.com/p/$effectiveCode/embed/")
                add("https://www.instagram.com/reel/$effectiveCode/embed/")
                add(effectiveCanonical)
            }
        }.distinct()

        var lastNetworkError: String? = null
        var sawLoginOrPrivateWall = false
        var sawValidPageWithoutStream = false
        var fallbackThumbnail: String? = null
        var fallbackCaption: String? = null
        var fallbackCreator: String? = storyUsername?.let { "@$it" }

        for (pageUrl in candidateUrls) {
            val isEmbed = pageUrl.contains("/embed")
            val ua = if (isEmbed) {
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            } else {
                "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"
            }
            val request = Request.Builder()
                .url(pageUrl)
                .header("User-Agent", ua)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", "https://www.instagram.com/")
                .get()
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    if (finalUrl.contains("/accounts/login", ignoreCase = true)) {
                        sawLoginOrPrivateWall = true
                        return@use
                    }
                    if (!response.isSuccessful) {
                        if (response.code == 404 && contentKind != "story") {
                            return MediaFetchState.Error(
                                title = "Content Not Found",
                                message = "This Instagram link could not be found (HTTP 404). It may be deleted or private.",
                                canUseDemo = false,
                                canOpenWebExtractor = false,
                                targetUrl = effectiveCanonical
                            )
                        }
                        if (response.code == 401 || response.code == 403 || response.code == 429) {
                            sawLoginOrPrivateWall = true
                        }
                        return@use
                    }

                    val html = response.body?.string().orEmpty()
                    if (html.isBlank()) return@use

                    val videoUrl = extractVideoUrlFromHtml(html)
                    val thumbnailUrl = extractThumbnailUrlFromHtml(html) ?: fallbackThumbnail
                    val creator = extractCreatorFromHtml(html) ?: fallbackCreator ?: "@instagram"
                    val caption = extractCaptionFromHtml(html) ?: fallbackCaption ?: "Instagram ${contentKind.replaceFirstChar { it.uppercase() }} $effectiveCode"

                    if (!thumbnailUrl.isNullOrBlank()) fallbackThumbnail = thumbnailUrl
                    if (!caption.startsWith("Instagram ")) fallbackCaption = caption
                    if (creator != "@instagram") fallbackCreator = creator

                    if (!videoUrl.isNullOrBlank() && (videoUrl.startsWith("https://") || videoUrl.startsWith("http://"))) {
                        val sizeBytes = probeContentLength(videoUrl) ?: 10_500_000L
                        val shortTitle = buildCleanTitle(caption, contentKind, effectiveCode)

                        return MediaFetchState.Success(
                            ReelMetadata(
                                canonicalUrl = effectiveCanonical,
                                originalUrl = originalUrl,
                                shortcode = effectiveCode,
                                title = shortTitle,
                                creatorHandle = creator,
                                caption = caption,
                                durationSeconds = extractDurationSeconds(html),
                                baseSizeBytes1080p = sizeBytes,
                                thumbnailUrl = thumbnailUrl,
                                thumbnailResName = "img_reel_tech",
                                videoUrl1080p = videoUrl,
                                videoUrl720p = videoUrl,
                                audioUrlMp3 = null,
                                isDemo = false,
                                isDirectMedia = false,
                                refererUrl = "https://www.instagram.com/"
                            )
                        )
                    } else {
                        sawValidPageWithoutStream = true
                        if (html.contains("login_required", ignoreCase = true) ||
                            html.contains("This account is private", ignoreCase = true) ||
                            html.contains("accounts/login", ignoreCase = true)
                        ) {
                            sawLoginOrPrivateWall = true
                        }
                    }
                }
            } catch (_: UnknownHostException) {
                lastNetworkError = "No internet connection. Check Wi-Fi or mobile data and try again."
            } catch (_: SocketTimeoutException) {
                lastNetworkError = "Connection to Instagram timed out. Please try again."
            } catch (e: IOException) {
                lastNetworkError = e.localizedMessage ?: "Network error while contacting Instagram."
            }
        }

        // For photo Posts (/p/...) with a valid high-res display image and no video, return the real photo!
        val cleanImage = fallbackThumbnail
        if (contentKind == "post" && !cleanImage.isNullOrBlank() &&
            !cleanImage.contains("static.cdninstagram.com", ignoreCase = true) &&
            !cleanImage.contains("rsrc.php", ignoreCase = true)
        ) {
            val caption = fallbackCaption ?: "Instagram Post $effectiveCode"
            val creator = fallbackCreator ?: "@instagram"
            val sizeBytes = probeContentLength(cleanImage) ?: 850_000L
            return MediaFetchState.Success(
                ReelMetadata(
                    canonicalUrl = effectiveCanonical,
                    originalUrl = originalUrl,
                    shortcode = effectiveCode,
                    title = buildCleanTitle(caption, "post", effectiveCode),
                    creatorHandle = creator,
                    caption = caption,
                    durationSeconds = 0,
                    baseSizeBytes1080p = sizeBytes,
                    thumbnailUrl = cleanImage,
                    thumbnailResName = "img_reel_tech",
                    imageUrl = cleanImage,
                    isDemo = false,
                    isImagePost = true,
                    refererUrl = "https://www.instagram.com/"
                )
            )
        }

        return when {
            lastNetworkError != null && !sawValidPageWithoutStream && !sawLoginOrPrivateWall -> {
                MediaFetchState.Error(
                    title = "Network Error",
                    message = lastNetworkError,
                    canUseDemo = false,
                    canOpenWebExtractor = true,
                    targetUrl = effectiveCanonical
                )
            }
            contentKind == "story" -> {
                MediaFetchState.Error(
                    title = "Story Needs Login or Expired",
                    message = "Instagram Stories usually require an account login or expire after 24 hours. Use Browser Extractor to sign in and capture it, or add a Cobalt / yt-dlp API in Settings.",
                    canUseDemo = false,
                    canOpenWebExtractor = true,
                    targetUrl = effectiveCanonical
                )
            }
            sawLoginOrPrivateWall -> {
                MediaFetchState.Error(
                    title = "Instagram Blocked Direct Fetch",
                    message = "Instagram asked for verification/login on this link (or the account is private). Tap \"Open Browser Extractor\" below or configure a valid JSON Extractor API in Settings.",
                    canUseDemo = false,
                    canOpenWebExtractor = true,
                    targetUrl = effectiveCanonical
                )
            }
            else -> {
                MediaFetchState.Error(
                    title = "Direct Stream Unavailable",
                    message = "Could not extract the direct .mp4 stream automatically. Tap \"Open Browser Extractor\" to capture the playing video, or configure a Cobalt / yt-dlp JSON API in Settings.",
                    canUseDemo = false,
                    canOpenWebExtractor = true,
                    targetUrl = effectiveCanonical
                )
            }
        }
    }

    private fun resolveRedirectUrl(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            resp.request.url.toString()
        }
    }.getOrNull()

    private fun fetchFromBackend(
        endpoint: String,
        canonicalUrl: String,
        originalUrl: String,
        shortcode: String
    ): MediaFetchState {
        // Never POST to instagram.com or youtube.com if a user accidentally pasted it as an API endpoint
        val host = runCatching { URI(endpoint).host?.lowercase().orEmpty() }.getOrDefault("")
        if (InstagramUrlParser.isInstagramHost(host) || InstagramUrlParser.isYouTubeHost(host)) {
            return MediaFetchState.Error(
                title = "Invalid Extractor API URL",
                message = "The Extractor API URL in Settings cannot be instagram.com or youtube.com. Enter a Cobalt or yt-dlp JSON server URL, or leave it blank.",
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        }

        val isExplicitYtDlpPath = endpoint.contains("/api/fetch-reel", ignoreCase = true)
        val payload = JSONObject().apply {
            put("url", canonicalUrl)
            if (!isExplicitYtDlpPath) {
                put("videoQuality", "1080")
                put("downloadMode", "auto")
            }
        }.toString()

        val request = Request.Builder()
            .url(endpoint)
            .post(payload.toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                val contentType = response.header("Content-Type").orEmpty()

                if (looksLikeHtmlResponse(bodyString, contentType)) {
                    return MediaFetchState.Error(
                        title = "Invalid Extractor API Response",
                        message = "Your Extractor API URL returned an HTML web page instead of JSON. Leave the Extractor API blank in Settings or enter a real Cobalt / yt-dlp JSON endpoint.",
                        canUseDemo = false,
                        canOpenWebExtractor = true,
                        targetUrl = canonicalUrl
                    )
                }

                if (!response.isSuccessful) {
                    val serverMsg = runCatching {
                        val obj = JSONObject(bodyString)
                        obj.optString("error").ifBlank {
                            obj.optJSONObject("error")?.optString("code").orEmpty()
                        }.ifBlank { null }
                    }.getOrNull()
                    return when (response.code) {
                        401, 403 -> MediaFetchState.Error(
                            title = "Private or Restricted Video",
                            message = serverMsg ?: "This account appears to be private or restricted. Only public videos can be extracted.",
                            canUseDemo = false,
                            canOpenWebExtractor = true,
                            targetUrl = canonicalUrl
                        )
                        404 -> MediaFetchState.Error(
                            title = "Extractor Endpoint Not Found",
                            message = serverMsg ?: "Check your Extractor API URL in Settings (HTTP 404).",
                            canUseDemo = false,
                            canOpenWebExtractor = true,
                            targetUrl = canonicalUrl
                        )
                        429 -> MediaFetchState.Error(
                            title = "Rate Limited",
                            message = serverMsg ?: "Too many requests right now. Please wait a moment and retry.",
                            canUseDemo = false,
                            canOpenWebExtractor = true,
                            targetUrl = canonicalUrl
                        )
                        else -> MediaFetchState.Error(
                            title = "Extractor API Failed (HTTP ${response.code})",
                            message = serverMsg ?: "Your configured Extractor API couldn't fetch this link.",
                            canUseDemo = false,
                            canOpenWebExtractor = true,
                            targetUrl = canonicalUrl
                        )
                    }
                }

                parseExtractorJson(bodyString, canonicalUrl, originalUrl, shortcode)
            }
        } catch (_: UnknownHostException) {
            MediaFetchState.Error(
                title = "Cannot Reach Extractor API",
                message = "Check your internet connection or verify the endpoint URL in Settings.",
                canUseDemo = false,
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        } catch (_: SocketTimeoutException) {
            MediaFetchState.Error(
                title = "Request Timed Out",
                message = "The Extractor API took too long to respond.",
                canUseDemo = false,
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        } catch (e: IOException) {
            MediaFetchState.Error(
                title = "Network Error",
                message = e.localizedMessage ?: "Connection interrupted while contacting Extractor API.",
                canUseDemo = false,
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        } catch (_: Exception) {
            MediaFetchState.Error(
                title = "Invalid Extractor API Response",
                message = "The configured Extractor API did not return valid JSON. Leave it blank in Settings to use built-in extraction.",
                canUseDemo = false,
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        }
    }

    internal fun looksLikeHtmlResponse(body: String, contentType: String = ""): Boolean {
        val trimmed = body.trimStart()
        return contentType.contains("text/html", ignoreCase = true) ||
            trimmed.startsWith("<!doctype", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true) ||
            trimmed.startsWith("<")
    }

    /**
     * Parses Cobalt API responses (`status`: tunnel/redirect/stream/picker/error) and
     * yt-dlp `/api/fetch-reel` JSON responses safely — NEVER crashes on HTML or non-JSON bodies!
     */
    internal fun parseExtractorJson(
        bodyString: String,
        canonicalUrl: String,
        originalUrl: String,
        shortcode: String
    ): MediaFetchState {
        val trimmed = bodyString.trim()
        if (trimmed.isEmpty() || looksLikeHtmlResponse(trimmed) || !trimmed.startsWith("{")) {
            return MediaFetchState.Error(
                title = "Invalid Extractor API Response",
                message = "Your Extractor API URL returned a web page (HTML) instead of JSON. Please clear it in Settings or enter a real Cobalt / yt-dlp JSON endpoint.",
                canUseDemo = false,
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        }

        val json = runCatching { JSONObject(trimmed) }.getOrNull()
            ?: return MediaFetchState.Error(
                title = "Invalid Extractor API Response",
                message = "Could not read JSON from your Extractor API endpoint.",
                canUseDemo = false,
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )

        val status = json.optString("status").lowercase()

        if (status == "error") {
            val errObj = json.optJSONObject("error")
            val code = errObj?.optString("code").orEmpty().ifBlank { json.optString("text") }
            return MediaFetchState.Error(
                title = "Extractor Error",
                message = code.ifBlank { "The Extractor API could not fetch this private or unsupported link." },
                canUseDemo = false,
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        }

        // Cobalt direct tunnel/redirect/stream response
        if (status in setOf("tunnel", "redirect", "stream") && json.optString("url").isNotBlank()) {
            val directUrl = json.optString("url").trim()
            val fileName = json.optString("filename").ifBlank { "Video $shortcode" }
            val isAudio = fileName.endsWith(".mp3", true) || fileName.endsWith(".m4a", true)
            val isImage = fileName.endsWith(".jpg", true) || fileName.endsWith(".jpeg", true) || fileName.endsWith(".png", true)
            return MediaFetchState.Success(
                ReelMetadata(
                    canonicalUrl = canonicalUrl,
                    originalUrl = originalUrl,
                    shortcode = shortcode,
                    title = fileName.substringBeforeLast('.').replace('_', ' ').ifBlank { "Video $shortcode" },
                    creatorHandle = "@extractor",
                    caption = "Extracted via Cobalt-compatible API — ready to save to Downloads & Gallery.",
                    durationSeconds = if (isImage) 0 else 30,
                    baseSizeBytes1080p = if (isImage) 850_000L else 14_000_000L,
                    thumbnailUrl = if (isImage) directUrl else null,
                    thumbnailResName = if (isAudio) "img_reel_music" else "img_reel_tech",
                    videoUrl1080p = if (isAudio || isImage) null else directUrl,
                    videoUrl720p = if (isAudio || isImage) null else directUrl,
                    audioUrlMp3 = if (isAudio) directUrl else null,
                    imageUrl = if (isImage) directUrl else null,
                    isImagePost = isImage,
                    isDemo = false
                )
            )
        }

        // Cobalt picker response (multiple videos/photos in a carousel)
        if (status == "picker") {
            val picker = json.optJSONArray("picker")
            if (picker != null) {
                for (i in 0 until picker.length()) {
                    val item = picker.optJSONObject(i) ?: continue
                    val type = item.optString("type").lowercase()
                    val url = item.optString("url").trim()
                    if (url.isNotBlank() && (type == "video" || i == 0)) {
                        val isImage = type == "photo" || type == "image"
                        val thumb = item.optString("thumb").ifBlank { if (isImage) url else null }
                        return MediaFetchState.Success(
                            ReelMetadata(
                                canonicalUrl = canonicalUrl,
                                originalUrl = originalUrl,
                                shortcode = shortcode,
                                title = "Post $shortcode",
                                creatorHandle = "@extractor",
                                caption = "Extracted from carousel via Cobalt-compatible API.",
                                durationSeconds = if (isImage) 0 else 30,
                                baseSizeBytes1080p = if (isImage) 850_000L else 14_000_000L,
                                thumbnailUrl = thumb,
                                thumbnailResName = "img_reel_tech",
                                videoUrl1080p = if (isImage) null else url,
                                videoUrl720p = if (isImage) null else url,
                                audioUrlMp3 = json.optString("audio").ifBlank { null },
                                imageUrl = if (isImage) url else null,
                                isImagePost = isImage,
                                isDemo = false
                            )
                        )
                    }
                }
            }
        }

        // Standard yt-dlp `/api/fetch-reel` schema
        val video1080 = json.optString("videoUrl1080p").ifBlank {
            json.optString("videoUrl").ifBlank { null }
        }
        val video720 = json.optString("videoUrl720p").ifBlank { video1080 }
        val audioMp3 = json.optString("audioUrlMp3").ifBlank {
            json.optString("audioUrl").ifBlank { null }
        }
        val imageUrl = json.optString("imageUrl").ifBlank { null }

        if (video1080 == null && video720 == null && audioMp3 == null && imageUrl == null) {
            return MediaFetchState.Error(
                title = "No Media Stream Found",
                message = "The Extractor API responded without direct video/photo/audio links.",
                canUseDemo = false,
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        }

        val isImageOnly = video1080 == null && video720 == null && audioMp3 == null && imageUrl != null
        return MediaFetchState.Success(
            ReelMetadata(
                canonicalUrl = canonicalUrl,
                originalUrl = originalUrl,
                shortcode = shortcode,
                title = json.optString("title").ifBlank { "Video $shortcode" },
                creatorHandle = json.optString("creatorHandle").ifBlank { "@creator" }.let {
                    if (it.startsWith("@")) it else "@$it"
                },
                caption = json.optString("caption").ifBlank { "Saved from Instagram" },
                durationSeconds = if (isImageOnly) 0 else json.optInt("durationSeconds", 30).coerceAtLeast(1),
                baseSizeBytes1080p = json.optLong("fileSizeBytes", if (isImageOnly) 850_000L else 14_500_000L).coerceAtLeast(80_000L),
                thumbnailUrl = json.optString("thumbnailUrl").ifBlank { imageUrl },
                thumbnailResName = "img_reel_tech",
                videoUrl1080p = video1080,
                videoUrl720p = video720,
                audioUrlMp3 = audioMp3,
                imageUrl = imageUrl,
                isImagePost = isImageOnly,
                isDemo = false
            )
        )
    }

    private fun fetchYouTubeDirect(
        canonicalUrl: String,
        originalUrl: String,
        videoId: String,
        isShort: Boolean
    ): MediaFetchState {
        // 1. Grab reliable public title, creator & HD thumbnail from YouTube oEmbed
        var oembedTitle: String? = null
        var oembedAuthor: String? = null
        var oembedThumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        runCatching {
            val oembedUrl = "https://www.youtube.com/oembed?url=${java.net.URLEncoder.encode(canonicalUrl, "UTF-8")}&format=json"
            val req = Request.Builder().url(oembedUrl).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    if (body.trimStart().startsWith("{")) {
                        val obj = JSONObject(body)
                        oembedTitle = obj.optString("title").takeIf { it.isNotBlank() }
                        oembedAuthor = obj.optString("author_name").takeIf { it.isNotBlank() }
                        obj.optString("thumbnail_url").takeIf { it.startsWith("http") }?.let { oembedThumb = it }
                    }
                }
            }
        }

        // 2. Fetch YouTube watch/shorts HTML and parse ytInitialPlayerResponse for plain MP4/audio streams
        val pageUrls = buildList {
            if (isShort) add("https://www.youtube.com/shorts/$videoId")
            add("https://www.youtube.com/watch?v=$videoId")
        }.distinct()

        var lastNetworkError: String? = null
        for (pageUrl in pageUrls) {
            try {
                val req = Request.Builder()
                    .url(pageUrl)
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    )
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Cookie", "CONSENT=YES+1")
                    .get()
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val html = resp.body?.string().orEmpty()
                    val playerJson = extractYtInitialPlayerJson(html) ?: return@use
                    val parsed = parseYouTubePlayerResponse(
                        playerJson = playerJson,
                        canonicalUrl = canonicalUrl,
                        originalUrl = originalUrl,
                        videoId = videoId,
                        isShort = isShort,
                        fallbackTitle = oembedTitle,
                        fallbackAuthor = oembedAuthor,
                        fallbackThumb = oembedThumb
                    )
                    if (parsed is MediaFetchState.Success) {
                        return parsed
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

        if (lastNetworkError != null) {
            return MediaFetchState.Error(
                title = "Network Error",
                message = lastNetworkError,
                canUseDemo = false,
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        }

        val kindLabel = if (isShort) "YouTube Short" else "YouTube Video"
        return MediaFetchState.Error(
            title = "$kindLabel Needs Extractor",
            message = "YouTube protected this stream from direct download (cipher/adaptive stream). Add a Cobalt or yt-dlp JSON API URL in Settings for instant 1080p/720p/MP3 downloads, or use Browser Extractor.",
            canUseDemo = false,
            canOpenWebExtractor = true,
            targetUrl = canonicalUrl
        )
    }

    internal fun extractYtInitialPlayerJson(html: String): String? {
        val marker = "var ytInitialPlayerResponse = "
        val startIdx = html.indexOf(marker).takeIf { it >= 0 }
            ?: html.indexOf("ytInitialPlayerResponse = ").takeIf { it >= 0 }
                ?.let { it + "ytInitialPlayerResponse = ".length }
                ?.let { return extractBalancedJsonObject(html, it) }
            ?: return null
        return extractBalancedJsonObject(html, startIdx + marker.length)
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

    internal fun parseYouTubePlayerResponse(
        playerJson: String,
        canonicalUrl: String,
        originalUrl: String,
        videoId: String,
        isShort: Boolean,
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
        val progressiveCandidates = mutableListOf<Pair<Int, Pair<String, Long>>>()

        streamingData?.optJSONArray("formats")?.let { formats ->
            for (i in 0 until formats.length()) {
                val item = formats.optJSONObject(i) ?: continue
                val directUrl = item.optString("url").trim()
                val mime = item.optString("mimeType").lowercase()
                if (directUrl.startsWith("http") && mime.contains("video/mp4")) {
                    val height = item.optInt("height", 360)
                    val contentLength = item.optString("contentLength").toLongOrNull() ?: 0L
                    progressiveCandidates.add(height to (directUrl to contentLength))
                }
            }
        }

        // Also look for direct unencrypted audio stream in adaptiveFormats
        var bestAudioUrl: String? = null
        var bestAudioBitrate = -1
        streamingData?.optJSONArray("adaptiveFormats")?.let { adaptive ->
            for (i in 0 until adaptive.length()) {
                val item = adaptive.optJSONObject(i) ?: continue
                val directUrl = item.optString("url").trim()
                val mime = item.optString("mimeType").lowercase()
                if (directUrl.startsWith("http") && (mime.startsWith("audio/mp4") || mime.startsWith("audio/webm"))) {
                    val bitrate = item.optInt("bitrate", 0)
                    if (bitrate > bestAudioBitrate) {
                        bestAudioBitrate = bitrate
                        bestAudioUrl = directUrl
                    }
                }
            }
        }

        if (progressiveCandidates.isEmpty() && bestAudioUrl == null) {
            return MediaFetchState.Error(
                title = "Stream Protected",
                message = "YouTube did not expose a direct unencrypted MP4 URL for this video.",
                canOpenWebExtractor = true,
                targetUrl = canonicalUrl
            )
        }

        val sorted = progressiveCandidates.sortedByDescending { it.first }
        val bestVideo = sorted.firstOrNull()
        val hd720Video = sorted.firstOrNull { it.first <= 720 } ?: bestVideo
        val estSize = (bestVideo?.second?.second?.takeIf { it > 0L }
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
                baseSizeBytes1080p = estSize,
                thumbnailUrl = thumb,
                thumbnailResName = if (isShort) "img_reel_tech" else "img_reel_travel",
                videoUrl1080p = bestVideo?.second?.first,
                videoUrl720p = hd720Video?.second?.first,
                audioUrlMp3 = bestAudioUrl ?: bestVideo?.second?.first,
                isDemo = false,
                isDirectMedia = false,
                refererUrl = "https://www.youtube.com/"
            )
        )
    }

    private fun fetchDirectMediaPreview(url: String, shortcode: String): MediaFetchState {
        val uri = runCatching { URI(url) }.getOrNull()
        val host = uri?.host?.removePrefix("www.") ?: "direct-link"
        val rawFileName = uri?.rawPath?.substringAfterLast('/')?.substringBefore('?').orEmpty()
        val ext = rawFileName.substringAfterLast('.', "mp4").lowercase()
        val isAudio = ext in setOf("mp3", "m4a", "wav")
        val isImage = ext in setOf("jpg", "jpeg", "png", "webp")
        val readableTitle = rawFileName
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .replaceFirstChar { it.uppercase() }
            .ifBlank { "Media $shortcode" }

        val contentLength = probeContentLength(url) ?: if (isImage) 900_000L else 12_000_000L

        return MediaFetchState.Success(
            ReelMetadata(
                canonicalUrl = url,
                originalUrl = url,
                shortcode = shortcode,
                title = readableTitle,
                creatorHandle = "@$host",
                caption = "Direct high-quality ${ext.uppercase()} link ready to save directly into your device Gallery.",
                durationSeconds = if (isImage) 0 else 30,
                baseSizeBytes1080p = contentLength,
                thumbnailUrl = if (isImage) url else null,
                thumbnailResName = if (isAudio) "img_reel_music" else "img_reel_travel",
                videoUrl1080p = if (isAudio || isImage) null else url,
                videoUrl720p = if (isAudio || isImage) null else url,
                audioUrlMp3 = if (isAudio) url else null,
                imageUrl = if (isImage) url else null,
                suggestedCategory = if (isAudio) "Music" else "Tech",
                isDemo = false,
                isDirectMedia = true,
                isImagePost = isImage
            )
        )
    }

    private fun buildCleanTitle(caption: String, contentKind: String, shortcode: String): String {
        val fallback = "${contentKind.replaceFirstChar { it.uppercase() }} $shortcode"
        return caption
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.take(58)
            ?.trim()
            ?.ifBlank { fallback }
            ?: fallback
    }

    private fun probeContentLength(url: String): Long? = runCatching {
        val headRequest = Request.Builder().url(url).head().build()
        httpClient.newCall(headRequest).execute().use { resp ->
            if (resp.isSuccessful) {
                resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
            } else null
        }
    }.getOrNull()

    internal fun extractVideoUrlFromHtml(html: String): String? {
        val patterns = listOf(
            Regex(""""playable_url_quality_hd"\s*:\s*"([^"]+)""""),
            Regex(""""video_url"\s*:\s*"([^"]+)""""),
            Regex(""""playable_url"\s*:\s*"([^"]+)""""),
            Regex(""""browser_native_hd_url"\s*:\s*"([^"]+)""""),
            Regex(""""browser_native_sd_url"\s*:\s*"([^"]+)""""),
            // Instagram video_versions array URL entry
            Regex(""""video_versions"\s*:\s*\[\s*\{[^}]*"url"\s*:\s*"([^"]+)""""),
            Regex("""property=["']og:video:secure_url["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""property=["']og:video["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<video[^>]+src=["']([^"']+\.mp4[^"']*)["']""", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val raw = regex.find(html)?.groupValues?.getOrNull(1) ?: continue
            val cleaned = unescapeMediaUrl(raw)
            if (cleaned.startsWith("http", ignoreCase = true)) return cleaned
        }
        return null
    }

    private fun extractThumbnailUrlFromHtml(html: String): String? {
        val patterns = listOf(
            Regex(""""display_url"\s*:\s*"([^"]+)""""),
            Regex("""class=["']EmbeddedMediaImage["'][^>]+src=["']([^"']+)["']"""),
            Regex("""property=["']og:image["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val raw = regex.find(html)?.groupValues?.getOrNull(1) ?: continue
            val cleaned = unescapeMediaUrl(raw)
            if (cleaned.startsWith("http", ignoreCase = true)) return cleaned
        }
        return null
    }

    private fun extractCreatorFromHtml(html: String): String? {
        val patterns = listOf(
            Regex("""class=["']UsernameText["'][^>]*>([^<]+)<"""),
            Regex(""""username"\s*:\s*"([A-Za-z0-9._]{2,32})""""),
            Regex("""@([A-Za-z0-9._]{2,32})""")
        )
        for (regex in patterns) {
            val raw = regex.find(html)?.groupValues?.getOrNull(1)?.trim() ?: continue
            if (raw.isNotBlank()) return if (raw.startsWith("@")) raw else "@$raw"
        }
        return null
    }

    private fun extractCaptionFromHtml(html: String): String? {
        val patterns = listOf(
            Regex("""<div class=["']Caption["'][^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE),
            Regex("""property=["']og:description["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""property=["']og:title["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val raw = regex.find(html)?.groupValues?.getOrNull(1) ?: continue
            val stripped = unescapeHtmlEntities(raw.replace(Regex("<[^>]+>"), " "))
                .replace(Regex("\\s+"), " ")
                .trim()
            if (stripped.isNotBlank()) return stripped
        }
        return null
    }

    private fun extractDurationSeconds(html: String): Int {
        val match = Regex(""""video_duration"\s*:\s*([0-9]+(?:\.[0-9]+)?)""").find(html)
        return match?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.toInt()?.coerceAtLeast(1) ?: 30
    }

    internal fun unescapeMediaUrl(raw: String): String {
        var s = raw
            .replace("""\/""", "/")
            .replace("""\\u0026""", "&")
            .replace("""\u0026""", "&")
            .replace("""\u003d""", "=")
            .replace("""\u003D""", "=")
            .replace("""\u0025""", "%")
            .replace("""\u002f""", "/")
            .replace("""\u002F""", "/")
        s = unescapeHtmlEntities(s)
        s = Regex("""\\u([0-9a-fA-F]{4})""").replace(s) { m ->
            m.groupValues[1].toInt(16).toChar().toString()
        }
        return s.trim()
    }

    private fun unescapeHtmlEntities(input: String): String = input
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&#x2F;", "/")

    private fun resolveFetchEndpoint(baseUrl: String): String? {
        val cleaned = baseUrl.trim().trimEnd('/')
        if (cleaned.isEmpty()) return null
        if (!cleaned.startsWith("https://", true) && !cleaned.startsWith("http://", true)) {
            return null
        }
        return cleaned
    }
}
