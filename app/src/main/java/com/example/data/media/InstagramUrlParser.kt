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
        "s"
    )

    private val DIRECT_MEDIA_EXTENSIONS = setOf("mp4", "m4v", "webm", "mov", "mp3", "m4a", "wav")

    private val REEL_PATH_REGEX = Regex("^/(reel|reels|p|tv|share/reel)/([A-Za-z0-9_-]{5,32})/?.*$")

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

    fun validateAndClean(rawInput: String): UrlValidationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return UrlValidationResult(
                isValid = false,
                errorMessage = "Paste an Instagram Reel or direct HD video (.mp4 / .mp3) URL."
            )
        }

        // Extract first URL if the user pasted a whole share caption
        val urlCandidate = Regex("https?://[^\\s]+", RegexOption.IGNORE_CASE)
            .find(trimmed)
            ?.value
            ?: if (trimmed.startsWith("instagram.com", ignoreCase = true) ||
                trimmed.startsWith("www.instagram.com", ignoreCase = true) ||
                trimmed.startsWith("instagr.am", ignoreCase = true)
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

        // Allow direct public media URLs (.mp4, .mp3, .webm, etc.) so real HD downloads work straight to Gallery
        if (isDirectMediaUrl(urlCandidate)) {
            val filename = path.substringAfterLast('/').substringBefore('?').ifBlank { "media_${urlCandidate.hashCode()}" }
            val cleanId = filename.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
            return UrlValidationResult(
                isValid = true,
                canonicalUrl = urlCandidate,
                shortcode = cleanId.ifBlank { "direct" },
                isDirectMedia = true
            )
        }

        if (host !in ALLOWED_HOSTS) {
            // Allow other public http/https social/video pages so users can pass them to
            // a Cobalt/yt-dlp backend or open them in the built-in WebView Media Sniffer.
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
                    isWebPage = true
                )
            }
            return UrlValidationResult(
                isValid = false,
                errorMessage = "Paste a valid Instagram Reel, social video page, or direct .mp4 / .mp3 URL."
            )
        }

        val match = REEL_PATH_REGEX.matchEntire(path)
            ?: return UrlValidationResult(
                isValid = false,
                errorMessage = "Instagram link must point to a public Reel or post (/reel/..., /reels/..., /p/...)."
            )

        val kindSegment = match.groupValues[1].lowercase()
        val shortcode = match.groupValues[2]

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

        val canonicalType = when (kindSegment) {
            "p" -> "p"
            "tv" -> "tv"
            else -> "reel"
        }
        val canonicalUrl = "https://www.instagram.com/$canonicalType/$shortcode/"

        return UrlValidationResult(
            isValid = true,
            canonicalUrl = canonicalUrl,
            shortcode = shortcode,
            removedParams = removedParams.distinct()
        )
    }

    fun looksLikeInstagramUrl(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val res = validateAndClean(text)
        return res.isValid && !res.isWebPage
    }

    fun looksLikeAnyVideoUrl(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        return validateAndClean(text).isValid
    }
}
