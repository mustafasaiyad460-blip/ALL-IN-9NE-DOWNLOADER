package com.example.data.media

import com.example.domain.MediaFetchState
import com.example.domain.ReelMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Cleanly separated Media Fetching Layer.
 * Talks to a configurable `/api/fetch-reel` yt-dlp backend endpoint,
 * or returns rich Demo Mode metadata when enabled for instant testing.
 */
class MediaFetcherRepository {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    val demoReels: List<ReelMetadata> = listOf(
        ReelMetadata(
            canonicalUrl = "https://www.instagram.com/reel/DEMOtech01/",
            originalUrl = "https://www.instagram.com/reel/DEMOtech01/?igsh=MWx9demo&utm_source=ig_web_copy_link",
            shortcode = "DEMOtech01",
            title = "5 Desk Setup Upgrades Under $50",
            creatorHandle = "@pixelcraft.dev",
            caption = "5 minimal desk upgrades that completely transformed my late-night coding flow. 1) Warm-to-cyan bias LED strip behind the monitor, 2) Coiled aviator USB-C cable, 3) Desk felt pad, 4) Compact 75% tactile mechanical keyboard, 5) Laptop riser for neck posture. Which upgrade is your favorite? #desksetup #coding #tech #productivity",
            durationSeconds = 42,
            baseSizeBytes1080p = 18_400_000L,
            thumbnailResName = "img_reel_tech",
            suggestedCategory = "Tech",
            isDemo = true
        ),
        ReelMetadata(
            canonicalUrl = "https://www.instagram.com/reel/DEMOramen02/",
            originalUrl = "https://www.instagram.com/reel/DEMOramen02/?igshid=ramen99",
            shortcode = "DEMOramen02",
            title = "10-Minute Creamy Garlic Ramen",
            creatorHandle = "@umamikitchen",
            caption = "Stop making plain instant ramen! Whisk 1 egg yolk, 2 grated garlic cloves, 1 tbsp Kewpie mayo, and chili oil right in your bowl. Slowly ladle in the hot noodle broth to make it silky smooth, then top with a 6-minute jammy egg, toasted sesame seeds, and crispy scallions. Save this for tonight! #ramen #quickrecipes #foodie #easymeals",
            durationSeconds = 36,
            baseSizeBytes1080p = 15_200_000L,
            thumbnailResName = "img_reel_recipe",
            suggestedCategory = "Recipes",
            isDemo = true
        ),
        ReelMetadata(
            canonicalUrl = "https://www.instagram.com/reel/DEMOkyoto03/",
            originalUrl = "https://www.instagram.com/reel/DEMOkyoto03/?igsh=kyoto2026&fbclid=demo",
            shortcode = "DEMOkyoto03",
            title = "Blue Hour Walk Through Kyoto Alleys",
            creatorHandle = "@wander.frames",
            caption = "The quietest 20 minutes in Kyoto happens right after light rain at blue hour. Tip: arrive at Hanamikoji Street 30 minutes before sunset, shoot at 1/60s with warm tungsten reflections, and stay past dusk when the paper lanterns reflect across the wet cobblestones. #kyoto #japan #travelguide #cinematography",
            durationSeconds = 29,
            baseSizeBytes1080p = 21_900_000L,
            thumbnailResName = "img_reel_travel",
            suggestedCategory = "Travel",
            isDemo = true
        ),
        ReelMetadata(
            canonicalUrl = "https://www.instagram.com/reel/DEMOsynth04/",
            originalUrl = "https://www.instagram.com/reel/DEMOsynth04/?utm_medium=share_sheet",
            shortcode = "DEMOsynth04",
            title = "Late Night Synthwave Beat Flip",
            creatorHandle = "@neonpulse.beats",
            caption = "Building a lush midnight synthwave groove in 30 seconds: start with a 98 BPM sidechained pad in A minor, layer crisp rimshots, add an analog bassline with subtle saturation, and chop a nostalgic vocal hum. Drop a comment if you want the MIDI pack! #musicproduction #synthwave #beatmaker #studio",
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
                title = "Invalid Reel Link",
                message = validation.errorMessage ?: "Please paste a valid public Instagram Reel link.",
                canUseDemo = !demoModeEnabled
            )
        }

        // Match demo catalog first if Demo Mode is active
        val matchingDemo = demoReels.firstOrNull {
            it.shortcode.equals(validation.shortcode, ignoreCase = true)
        }

        if (demoModeEnabled) {
            delay(650)
            val resolved = matchingDemo?.copy(originalUrl = rawUrl.trim())
                ?: buildSynthesizedDemoReel(validation.canonicalUrl, rawUrl.trim(), validation.shortcode)
            return@withContext MediaFetchState.Success(resolved)
        }

        // Live backend endpoint mode
        val endpoint = resolveFetchEndpoint(backendBaseUrl)
        if (endpoint.isNullOrBlank()) {
            return@withContext MediaFetchState.Error(
                title = "Backend Not Configured",
                message = "Add your /api/fetch-reel backend URL in Settings, or switch on Demo Mode to test right away.",
                canUseDemo = true
            )
        }

        val payload = JSONObject().apply {
            put("url", validation.canonicalUrl)
        }.toString()

        val request = Request.Builder()
            .url(endpoint)
            .post(payload.toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val serverMsg = runCatching {
                        JSONObject(bodyString).optString("error").ifBlank { null }
                    }.getOrNull()
                    return@withContext when (response.code) {
                        401, 403 -> MediaFetchState.Error(
                            title = "Private or Restricted Reel",
                            message = serverMsg ?: "This account appears to be private. Only public Instagram Reels can be fetched.",
                            canUseDemo = true
                        )
                        404 -> MediaFetchState.Error(
                            title = "Reel Not Found",
                            message = serverMsg ?: "This link may be deleted, expired, or mistyped.",
                            canUseDemo = true
                        )
                        429 -> MediaFetchState.Error(
                            title = "Rate Limited",
                            message = serverMsg ?: "Too many requests right now. Please wait a moment and retry.",
                            canUseDemo = false
                        )
                        else -> MediaFetchState.Error(
                            title = "Fetch Failed (HTTP ${response.code})",
                            message = serverMsg ?: "The media server couldn't extract this Reel right now.",
                            canUseDemo = true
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
                    return@withContext MediaFetchState.Error(
                        title = "No Media Stream Found",
                        message = "The backend responded without direct video/audio streams for this Reel.",
                        canUseDemo = true
                    )
                }

                val metadata = ReelMetadata(
                    canonicalUrl = validation.canonicalUrl,
                    originalUrl = rawUrl.trim(),
                    shortcode = validation.shortcode,
                    title = json.optString("title").ifBlank { "Instagram Reel ${validation.shortcode}" },
                    creatorHandle = json.optString("creatorHandle").ifBlank { "@creator" }.let {
                        if (it.startsWith("@")) it else "@$it"
                    },
                    caption = json.optString("caption").ifBlank { "Saved from $itFallbackCaption" },
                    durationSeconds = json.optInt("durationSeconds", 30).coerceAtLeast(1),
                    baseSizeBytes1080p = json.optLong("fileSizeBytes", 14_500_000L).coerceAtLeast(250_000L),
                    thumbnailUrl = json.optString("thumbnailUrl").ifBlank { null },
                    thumbnailResName = "img_reel_tech",
                    videoUrl1080p = video1080,
                    videoUrl720p = video720,
                    audioUrlMp3 = audioMp3,
                    isDemo = false
                )
                MediaFetchState.Success(metadata)
            }
        } catch (_: UnknownHostException) {
            MediaFetchState.Error(
                title = "Cannot Reach Backend",
                message = "Check your internet connection or verify the backend URL in Settings.",
                canUseDemo = true
            )
        } catch (_: SocketTimeoutException) {
            MediaFetchState.Error(
                title = "Request Timed Out",
                message = "The /api/fetch-reel server took too long to respond. Try again or enable Demo Mode.",
                canUseDemo = true
            )
        } catch (e: IOException) {
            MediaFetchState.Error(
                title = "Network Error",
                message = e.localizedMessage ?: "Connection interrupted while fetching Reel metadata.",
                canUseDemo = true
            )
        } catch (e: Exception) {
            MediaFetchState.Error(
                title = "Unexpected Error",
                message = e.localizedMessage ?: "Unable to parse the response from your backend.",
                canUseDemo = true
            )
        }
    }

    private fun resolveFetchEndpoint(baseUrl: String): String? {
        val cleaned = baseUrl.trim().trimEnd('/')
        if (cleaned.isEmpty()) return null
        if (cleaned.endsWith("/api/fetch-reel")) return cleaned
        return "$cleaned/api/fetch-reel"
    }

    private fun buildSynthesizedDemoReel(
        canonicalUrl: String,
        originalUrl: String,
        shortcode: String
    ): ReelMetadata {
        val template = demoReels[kotlin.math.abs(shortcode.hashCode()) % demoReels.size]
        return template.copy(
            canonicalUrl = canonicalUrl,
            originalUrl = originalUrl,
            shortcode = shortcode,
            title = "${template.title} (#${shortcode.take(5)})",
            isDemo = true
        )
    }

    private companion object {
        const val itFallbackCaption = "Instagram Reels"
    }
}
