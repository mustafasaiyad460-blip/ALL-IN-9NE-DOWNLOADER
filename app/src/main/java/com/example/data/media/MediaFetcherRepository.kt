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
 * Cleanly separated Media Fetching Layer.
 * NEVER substitutes fake demo videos for real pasted Instagram URLs.
 *
 * Resolution order when Demo Mode is OFF (default):
 *  1. Direct public HD media URLs (.mp4, .webm, .mov, .mp3, etc.)
 *  2. Configured `/api/fetch-reel` (yt-dlp) backend endpoint if set in Settings
 *  3. On-device public Instagram embed/page extractor (for public Reels without login)
 *  4. Clear, honest error message if Instagram blocks extraction or account is private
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
                message = validation.errorMessage ?: "Please paste a valid public Instagram Reel or direct .mp4 / .mp3 link.",
                canUseDemo = false
            )
        }

        // 1. Direct public media link (.mp4 / .mp3 / etc.) always downloads the real file!
        if (validation.isDirectMedia) {
            return@withContext fetchDirectMediaPreview(validation.canonicalUrl, validation.shortcode)
        }

        // Only return a demo sample if Demo Mode is explicitly ON *and* the link is one of our DEMO shortcodes.
        // Never substitute a fake video for a real Instagram Reel URL!
        if (demoModeEnabled) {
            val matchingDemo = demoReels.firstOrNull {
                it.shortcode.equals(validation.shortcode, ignoreCase = true)
            }
            if (matchingDemo != null) {
                delay(350)
                return@withContext MediaFetchState.Success(matchingDemo)
            }
        }

        // 2. If user configured a live `/api/fetch-reel` (yt-dlp) backend, query it first.
        val endpoint = resolveFetchEndpoint(backendBaseUrl)
        if (!endpoint.isNullOrBlank()) {
            val backendResult = fetchFromBackend(endpoint, validation.canonicalUrl, rawUrl.trim(), validation.shortcode)
            if (backendResult is MediaFetchState.Success) {
                return@withContext backendResult
            }
            // If backend reported private/404/rate-limit, return it immediately rather than confusing user.
            if (backendResult is MediaFetchState.Error &&
                (backendResult.title.contains("Private", true) ||
                    backendResult.title.contains("Not Found", true) ||
                    backendResult.title.contains("Rate Limit", true))
            ) {
                return@withContext backendResult
            }
            // Otherwise fall through to try direct public extraction, returning backend error only if direct also fails.
            val directAttempt = fetchPublicInstagramDirect(validation.canonicalUrl, rawUrl.trim(), validation.shortcode)
            return@withContext if (directAttempt is MediaFetchState.Success) directAttempt else backendResult
        }

        // 3. Direct on-device public Instagram embed/page extraction.
        fetchPublicInstagramDirect(validation.canonicalUrl, rawUrl.trim(), validation.shortcode)
    }

    private fun fetchPublicInstagramDirect(
        canonicalUrl: String,
        originalUrl: String,
        shortcode: String
    ): MediaFetchState {
        val candidateUrls = listOf(
            "https://www.instagram.com/reel/$shortcode/embed/captioned/",
            "https://www.instagram.com/p/$shortcode/embed/captioned/",
            canonicalUrl
        )

        var lastNetworkError: String? = null
        var sawLoginOrPrivateWall = false
        var sawValidPageWithoutStream = false
        var fallbackThumbnail: String? = null
        var fallbackCaption: String? = null
        var fallbackCreator: String? = null

        for (pageUrl in candidateUrls) {
            val isEmbed = pageUrl.contains("/embed/")
            val request = Request.Builder()
                .url(pageUrl)
                .header(
                    "User-Agent",
                    if (isEmbed) {
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    } else {
                        "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"
                    }
                )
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
                        if (response.code == 404) {
                            return MediaFetchState.Error(
                                title = "Reel Not Found",
                                message = "This Instagram Reel link could not be found (HTTP 404). It may be deleted or private.",
                                canUseDemo = false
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
                    val caption = extractCaptionFromHtml(html) ?: fallbackCaption ?: "Instagram Reel $shortcode"

                    if (!thumbnailUrl.isNullOrBlank()) fallbackThumbnail = thumbnailUrl
                    if (caption != "Instagram Reel $shortcode") fallbackCaption = caption
                    if (creator != "@instagram") fallbackCreator = creator

                    if (!videoUrl.isNullOrBlank() && (videoUrl.startsWith("https://") || videoUrl.startsWith("http://"))) {
                        val sizeBytes = probeContentLength(videoUrl) ?: 10_500_000L
                        val shortTitle = caption
                            .lineSequence()
                            .firstOrNull { it.isNotBlank() }
                            ?.take(58)
                            ?.trim()
                            ?.ifBlank { "Reel $shortcode" }
                            ?: "Reel $shortcode"

                        return MediaFetchState.Success(
                            ReelMetadata(
                                canonicalUrl = canonicalUrl,
                                originalUrl = originalUrl,
                                shortcode = shortcode,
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
                                isDirectMedia = false
                            )
                        )
                    } else {
                        sawValidPageWithoutStream = true
                        if (html.contains("login_required", ignoreCase = true) ||
                            html.contains("This account is private", ignoreCase = true)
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

        return when {
            lastNetworkError != null && !sawValidPageWithoutStream && !sawLoginOrPrivateWall -> {
                MediaFetchState.Error(
                    title = "Network Error",
                    message = lastNetworkError,
                    canUseDemo = false
                )
            }
            sawLoginOrPrivateWall -> {
                MediaFetchState.Error(
                    title = "Instagram Blocked Direct Fetch",
                    message = "Instagram requires login or blocked direct extraction for this Reel (or the account is private). For reliable downloads of any public Reel, add your /api/fetch-reel (yt-dlp) server URL in Settings.",
                    canUseDemo = false
                )
            }
            else -> {
                MediaFetchState.Error(
                    title = "Direct Stream Unavailable",
                    message = "Could not extract the real video stream directly from Instagram on this device. Connect your /api/fetch-reel (yt-dlp) backend URL in Settings to download public Reels reliably.",
                    canUseDemo = false
                )
            }
        }
    }

    private fun fetchFromBackend(
        endpoint: String,
        canonicalUrl: String,
        originalUrl: String,
        shortcode: String
    ): MediaFetchState {
        val payload = JSONObject().apply {
            put("url", canonicalUrl)
        }.toString()

        val request = Request.Builder()
            .url(endpoint)
            .post(payload.toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val serverMsg = runCatching {
                        JSONObject(bodyString).optString("error").ifBlank { null }
                    }.getOrNull()
                    return when (response.code) {
                        401, 403 -> MediaFetchState.Error(
                            title = "Private or Restricted Reel",
                            message = serverMsg ?: "This account appears to be private. Only public Instagram Reels can be fetched.",
                            canUseDemo = false
                        )
                        404 -> MediaFetchState.Error(
                            title = "Reel Not Found",
                            message = serverMsg ?: "This link may be deleted, expired, or mistyped.",
                            canUseDemo = false
                        )
                        429 -> MediaFetchState.Error(
                            title = "Rate Limited",
                            message = serverMsg ?: "Too many requests right now. Please wait a moment and retry.",
                            canUseDemo = false
                        )
                        else -> MediaFetchState.Error(
                            title = "Backend Fetch Failed (HTTP ${response.code})",
                            message = serverMsg ?: "Your /api/fetch-reel server couldn't extract this Reel right now.",
                            canUseDemo = false
                        )
                    }
                }

                val json = JSONObject(bodyString)
                val video1080 = json.optString("videoUrl1080p").ifBlank {
                    json.optString("videoUrl").ifBlank { null }
                }
                val video720 = json.optString("videoUrl720p").ifBlank { video1080 }
                val audioMp3 = json.optString("audioUrlMp3").ifBlank {
                    json.optString("audioUrl").ifBlank { null }
                }

                if (video1080 == null && video720 == null && audioMp3 == null) {
                    return MediaFetchState.Error(
                        title = "No Media Stream Found",
                        message = "The backend responded without direct video/audio streams for this Reel.",
                        canUseDemo = false
                    )
                }

                MediaFetchState.Success(
                    ReelMetadata(
                        canonicalUrl = canonicalUrl,
                        originalUrl = originalUrl,
                        shortcode = shortcode,
                        title = json.optString("title").ifBlank { "Instagram Reel $shortcode" },
                        creatorHandle = json.optString("creatorHandle").ifBlank { "@creator" }.let {
                            if (it.startsWith("@")) it else "@$it"
                        },
                        caption = json.optString("caption").ifBlank { "Saved from Instagram Reels" },
                        durationSeconds = json.optInt("durationSeconds", 30).coerceAtLeast(1),
                        baseSizeBytes1080p = json.optLong("fileSizeBytes", 14_500_000L).coerceAtLeast(250_000L),
                        thumbnailUrl = json.optString("thumbnailUrl").ifBlank { null },
                        thumbnailResName = "img_reel_tech",
                        videoUrl1080p = video1080,
                        videoUrl720p = video720,
                        audioUrlMp3 = audioMp3,
                        isDemo = false
                    )
                )
            }
        } catch (_: UnknownHostException) {
            MediaFetchState.Error(
                title = "Cannot Reach Backend",
                message = "Check your internet connection or verify the backend URL in Settings.",
                canUseDemo = false
            )
        } catch (_: SocketTimeoutException) {
            MediaFetchState.Error(
                title = "Request Timed Out",
                message = "The /api/fetch-reel server took too long to respond. Try again shortly.",
                canUseDemo = false
            )
        } catch (e: IOException) {
            MediaFetchState.Error(
                title = "Network Error",
                message = e.localizedMessage ?: "Connection interrupted while fetching Reel metadata.",
                canUseDemo = false
            )
        } catch (e: Exception) {
            MediaFetchState.Error(
                title = "Unexpected Error",
                message = e.localizedMessage ?: "Unable to parse the response from your backend.",
                canUseDemo = false
            )
        }
    }

    private fun fetchDirectMediaPreview(url: String, shortcode: String): MediaFetchState {
        val uri = runCatching { URI(url) }.getOrNull()
        val host = uri?.host?.removePrefix("www.") ?: "direct-link"
        val rawFileName = uri?.rawPath?.substringAfterLast('/')?.substringBefore('?').orEmpty()
        val ext = rawFileName.substringAfterLast('.', "mp4").lowercase()
        val isAudio = ext in setOf("mp3", "m4a", "wav")
        val readableTitle = rawFileName
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .replaceFirstChar { it.uppercase() }
            .ifBlank { "HD Media $shortcode" }

        val contentLength = probeContentLength(url) ?: 12_000_000L

        return MediaFetchState.Success(
            ReelMetadata(
                canonicalUrl = url,
                originalUrl = url,
                shortcode = shortcode,
                title = readableTitle,
                creatorHandle = "@$host",
                caption = "Direct high-quality ${ext.uppercase()} link ready to save directly into your device Gallery.",
                durationSeconds = 30,
                baseSizeBytes1080p = contentLength,
                thumbnailResName = if (isAudio) "img_reel_music" else "img_reel_travel",
                videoUrl1080p = if (isAudio) null else url,
                videoUrl720p = if (isAudio) null else url,
                audioUrlMp3 = if (isAudio) url else null,
                suggestedCategory = if (isAudio) "Music" else "Tech",
                isDemo = false,
                isDirectMedia = true
            )
        )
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
        // Decode any remaining \uXXXX sequences cleanly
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
        if (cleaned.endsWith("/api/fetch-reel")) return cleaned
        return "$cleaned/api/fetch-reel"
    }
}
