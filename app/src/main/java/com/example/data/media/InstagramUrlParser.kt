package com.example.data.media

import com.example.domain.UrlValidationResult
import java.net.URI

object InstagramUrlParser {
    private val ALLOWED_HOSTS = setOf(
        "instagram.com",
        "www.instagram.com",
        "m.instagram.com",
        "instagr.am",
        "www.instagr.am"
    )

    private val YOUTUBE_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtu.be",
        "www.youtu.be"
    )

    private val TRACKING_PARAM_KEYS = setOf(
        "igsh",
        "igshid",
        "utm_source",
        "utm_medium",
        "utm_campaign",
        "utm_term",
        "utm_content",
        "fbclid",
        "gclid",
        "dl_branch",
        "img_index",
        "hl",
        "ref",
        "s",
        "si",
        "feature",
        "pp"
    )

    private val DIRECT_VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mov")
    private val DIRECT_AUDIO_EXTENSIONS = setOf("mp3", "m4a", "wav")
    private val DIRECT_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    private val DIRECT_MEDIA_EXTENSIONS = DIRECT_VIDEO_EXTENSIONS + DIRECT_AUDIO_EXTENSIONS + DIRECT_IMAGE_EXTENSIONS

    // Matches /reel/ID, /reels/ID, /p/ID, /tv/ID, /share/reel/ID, /share/r/ID, /share/p/ID, /s/ID
    private val REEL_PATH_REGEX =
        Regex("^/(reel|reels|p|tv|s|share/reel|share/r|share/p|share/s)/([A-Za-z0-9_-]{4,64})/?.*$")

    // Matches /stories/<username>/<storyId>/ or /stories/<username>/
    private val STORY_PATH_REGEX =
        Regex("^/stories/([A-Za-z0-9._]{1,40})(?:/([0-9A-Za-z_-]{4,40}))?/?.*$")

    // Matches /<username>/reel/<id>/ or /<username>/p/<id>/
    private val USER_SCOPED_POST_REGEX =
        Regex("^/([A-Za-z0-9._]{1,40})/(reel|reels|p|tv)/([A-Za-z0-9_-]{4,64})/?.*$")

    fun isDirectMediaUrl(url: String): Boolean {
        return runCatching {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "https" && scheme != "http") return false
            val path = uri.rawPath?.lowercase() ?: return false
            val ext = path.substringAfterLast('.', "")
            ext in DIRECT_MEDIA_EXTENSIONS
        }.getOrDefault(false)
    }

    fun isDirectImageUrl(url: String): Boolean {
        return runCatching {
            val path = URI(url.trim()).rawPath?.lowercase() ?: return false
            path.substringAfterLast('.', "") in DIRECT_IMAGE_EXTENSIONS
        }.getOrDefault(false)
    }

    private val YOUTUBE_PATH_REGEX =
        Regex("^/(shorts|live|embed|v)/([A-Za-z0-9_-]{11})(?:/.*)?$")

    private val YOUTUBE_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    fun isYouTubeHost(host: String?): Boolean {
        val h = host?.lowercase()?.trim() ?: return false
        return h in YOUTUBE_HOSTS
    }

    fun isInstagramHost(host: String?): Boolean {
        val h = host?.lowercase()?.trim() ?: return false
        return h in ALLOWED_HOSTS
    }

    fun validateAndClean(rawInput: String): UrlValidationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return UrlValidationResult(
                isValid = false,
                errorMessage = "Paste an Instagram Reel, Post, Story, or direct video (.mp4 / .mp3) URL."
            )
        }

        // Extract first URL if the user pasted a whole share caption
        val urlCandidate = Regex("https?://[^\\s]+", RegexOption.IGNORE_CASE)
            .find(trimmed)
            ?.value
            ?.trimEnd('.', ',', ';', ')', ']')
            ?: if (trimmed.startsWith("instagram.com", ignoreCase = true) ||
                trimmed.startsWith("www.instagram.com", ignoreCase = true) ||
                trimmed.startsWith("m.instagram.com", ignoreCase = true) ||
                trimmed.startsWith("instagr.am", ignoreCase = true) ||
                trimmed.startsWith("youtube.com", ignoreCase = true) ||
                trimmed.startsWith("www.youtube.com", ignoreCase = true) ||
                trimmed.startsWith("m.youtube.com", ignoreCase = true) ||
                trimmed.startsWith("youtu.be", ignoreCase = true)
            ) {
                "https://$trimmed"
            } else {
                trimmed
            }

        val uri = try {
            URI(urlCandidate)
        } catch (_: Exception) {
            return UrlValidationResult(
                isValid = false,
                errorMessage = "That doesn't look like a valid link. Please check the URL."
            )
        }

        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") {
            return UrlValidationResult(
                isValid = false,
                errorMessage = "Only standard http/https links are supported."
            )
        }

        val host = uri.host?.lowercase() ?: ""
        val path = uri.rawPath ?: ""

        // Direct media files (.mp4, .mp3, .jpg, etc.) download instantly without extraction
        if (isDirectMediaUrl(urlCandidate)) {
            val filename = path.substringAfterLast('/').substringBefore('?').ifBlank { "media_${urlCandidate.hashCode().toUInt()}" }
            val cleanId = filename.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
            return UrlValidationResult(
                isValid = true,
                canonicalUrl = urlCandidate,
                shortcode = cleanId.ifBlank { "direct" },
                isDirectMedia = true,
                contentKind = if (isDirectImageUrl(urlCandidate)) "post" else "direct"
            )
        }

        // YouTube Videos, Shorts, youtu.be, Live & Music links
        if (host in YOUTUBE_HOSTS) {
            val queryParams = uri.rawQuery.orEmpty()
                .split("&")
                .filter { it.isNotBlank() }
                .associate { pair ->
                    val k = pair.substringBefore("=")
                    val v = pair.substringAfter("=", "")
                    k to v
                }
            val removedYtParams = queryParams.keys
                .filter { it.lowercase() in TRACKING_PARAM_KEYS || it.lowercase().startsWith("utm_") }
                .distinct()

            var videoId: String? = null
            var isShort = false

            if (host == "youtu.be" || host == "www.youtu.be") {
                val seg = path.trim('/').substringBefore('/')
                if (YOUTUBE_ID_REGEX.matches(seg)) videoId = seg
            } else {
                val match = YOUTUBE_PATH_REGEX.matchEntire(path)
                if (match != null) {
                    val segKind = match.groupValues[1].lowercase()
                    videoId = match.groupValues[2]
                    isShort = segKind == "shorts"
                } else {
                    val vParam = queryParams["v"].orEmpty()
                    if (YOUTUBE_ID_REGEX.matches(vParam)) videoId = vParam
                }
            }

            if (videoId == null) {
                return UrlValidationResult(
                    isValid = false,
                    errorMessage = "YouTube link must point to a video or Short (/watch?v=..., /shorts/..., or youtu.be/...)."
                )
            }

            val canonicalUrl = if (isShort) {
                "https://www.youtube.com/shorts/$videoId"
            } else {
                "https://www.youtube.com/watch?v=$videoId"
            }
            return UrlValidationResult(
                isValid = true,
                canonicalUrl = canonicalUrl,
                shortcode = videoId,
                removedParams = removedYtParams,
                contentKind = if (isShort) "youtube_short" else "youtube_video"
            )
        }

        if (host !in ALLOWED_HOSTS) {
            if (host.contains('.')) {
                val safeId = (host.substringBefore('.') + "_" + path.substringAfterLast('/'))
                    .replace(Regex("[^A-Za-z0-9_-]"), "_")
                    .trim('_')
                    .take(24)
                    .ifBlank { "web_${urlCandidate.hashCode().toUInt()}" }
                return UrlValidationResult(
                    isValid = true,
                    canonicalUrl = urlCandidate,
                    shortcode = safeId,
                    isWebPage = true,
                    contentKind = "web"
                )
            }
            return UrlValidationResult(
                isValid = false,
                errorMessage = "Paste a valid Instagram Reel/Post/Story, YouTube Video/Short, or direct .mp4 / .mp3 URL."
            )
        }

        val removedParams = mutableListOf<String>()
        val query = uri.rawQuery
        if (!query.isNullOrBlank()) {
            query.split("&").forEach { pair ->
                val key = pair.substringBefore("=").lowercase()
                if (key.isNotBlank() && (key in TRACKING_PARAM_KEYS || key.startsWith("utm_") || key.startsWith("ig_"))) {
                    removedParams.add(key)
                }
            }
        }

        // 1. Stories: /stories/<username>/<storyId>/ or /stories/<username>/
        STORY_PATH_REGEX.matchEntire(path)?.let { storyMatch ->
            val username = storyMatch.groupValues[1]
            val storyId = storyMatch.groupValues.getOrNull(2).orEmpty().ifBlank { "latest" }
            val canonicalUrl = if (storyId != "latest") {
                "https://www.instagram.com/stories/$username/$storyId/"
            } else {
                "https://www.instagram.com/stories/$username/"
            }
            return UrlValidationResult(
                isValid = true,
                canonicalUrl = canonicalUrl,
                shortcode = if (storyId != "latest") storyId else "story_$username",
                removedParams = removedParams.distinct(),
                contentKind = "story",
                storyUsername = username
            )
        }

        // 2. Reels, Posts, IGTV, Share links, Highlights
        val reelMatch = REEL_PATH_REGEX.matchEntire(path)
        if (reelMatch != null) {
            val kindSegment = reelMatch.groupValues[1].lowercase()
            val shortcode = reelMatch.groupValues[2]
            val (canonicalType, contentKind) = when (kindSegment) {
                "p", "share/p" -> "p" to "post"
                "tv" -> "tv" to "tv"
                "s", "share/s" -> "s" to "story"
                else -> "reel" to "reel"
            }
            val canonicalUrl = if (kindSegment.startsWith("share/")) {
                // Keep original share URL structure so redirects resolve cleanly
                "https://www.instagram.com/$kindSegment/$shortcode/"
            } else {
                "https://www.instagram.com/$canonicalType/$shortcode/"
            }
            return UrlValidationResult(
                isValid = true,
                canonicalUrl = canonicalUrl,
                shortcode = shortcode,
                removedParams = removedParams.distinct(),
                contentKind = contentKind
            )
        }

        // 3. Username-scoped Reel/Post links: /username/reel/ID/ or /username/p/ID/
        USER_SCOPED_POST_REGEX.matchEntire(path)?.let { userMatch ->
            val username = userMatch.groupValues[1]
            val kindSegment = userMatch.groupValues[2].lowercase()
            val shortcode = userMatch.groupValues[3]
            val (canonicalType, contentKind) = when (kindSegment) {
                "p" -> "p" to "post"
                "tv" -> "tv" to "tv"
                else -> "reel" to "reel"
            }
            return UrlValidationResult(
                isValid = true,
                canonicalUrl = "https://www.instagram.com/$canonicalType/$shortcode/",
                shortcode = shortcode,
                removedParams = removedParams.distinct(),
                contentKind = contentKind,
                storyUsername = username
            )
        }

        return UrlValidationResult(
            isValid = false,
            errorMessage = "Instagram link must point to a public Reel, Post (/p/...), or Story (/stories/...)."
        )
    }

    fun looksLikeInstagramUrl(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val res = validateAndClean(text)
        return res.isValid && !res.isWebPage && !res.contentKind.startsWith("youtube")
    }

    fun looksLikeSupportedSocialUrl(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val res = validateAndClean(text)
        return res.isValid && !res.isWebPage
    }

    fun looksLikeAnyVideoUrl(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        return validateAndClean(text).isValid
    }
}
