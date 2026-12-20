package com.example.data.ai

import com.example.data.media.InstagramUrlParser
import com.example.domain.AI_CATEGORIES
import com.example.domain.AiToolType
import com.example.domain.GeminiConnectionState
import com.example.domain.WebSearchSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

sealed interface GeminiCallResult {
    data class Success(val text: String, val latencyMs: Long) : GeminiCallResult
    data class Failure(val message: String, val needsApiKey: Boolean = false) : GeminiCallResult
}

sealed interface GeminiWebSearchResult {
    data class Success(
        val summary: String,
        val sources: List<WebSearchSource>,
        val latencyMs: Long
    ) : GeminiWebSearchResult
    data class Failure(val message: String, val needsApiKey: Boolean = false) : GeminiWebSearchResult
}

/**
 * Cleanly separated Gemini AI Layer targeting gemini-3.5-flash-lite via the official
 * Google Generative Language REST API with Google Search Grounding support.
 * Used strictly for AI features (URL cleanup from text, titles, captions, hashtags,
 * summaries, scripts, translation, categorization, and web search) — never for downloading video files.
 */
class GeminiApiService {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun testConnection(apiKey: String): GeminiConnectionState {
        val cleaned = apiKey.trim()
        if (cleaned.isEmpty()) {
            return GeminiConnectionState.Error("Please enter your Gemini API key from Google AI Studio.")
        }
        return when (val result = generateText(cleaned, "Reply with OK", maxOutputTokens = 16)) {
            is GeminiCallResult.Success -> GeminiConnectionState.Connected(
                latencyMs = result.latencyMs,
                model = MODEL_ID
            )
            is GeminiCallResult.Failure -> GeminiConnectionState.Error(result.message)
        }
    }

    /**
     * Uses Gemini 3.5 Flash-Lite strictly for text parsing to extract a clean media URL
     * from messy share messages or captions. Never fetches video bytes.
     */
    suspend fun extractCleanUrlFromText(apiKey: String, rawText: String): String? {
        val cleanedKey = apiKey.trim()
        val text = rawText.trim()
        if (cleanedKey.isEmpty() || text.isEmpty()) return null
        val prompt = """
            Extract ONLY the single most relevant public video or social media URL from the text below.
            Remove tracking parameters if obvious. Return ONLY the raw https:// URL with no extra words, quotes, or markdown.
            If there is no URL, return NONE.

            Text:
            $text
        """.trimIndent()
        return when (val res = generateText(cleanedKey, prompt, maxOutputTokens = 128)) {
            is GeminiCallResult.Success -> {
                val candidate = Regex("https?://[^\\s\"'<>\\])]+", RegexOption.IGNORE_CASE)
                    .find(res.text)
                    ?.value
                    ?.trimEnd('.', ',', ';')
                candidate?.takeIf { it.startsWith("http", ignoreCase = true) }
            }
            is GeminiCallResult.Failure -> null
        }
    }

    /**
     * Uses Gemini 3.5 Flash-Lite with live Google Search Grounding to discover public videos,
     * Reels, creators, or direct public HD MP4 links on the web.
     */
    suspend fun searchWebForVideos(
        apiKey: String,
        query: String
    ): GeminiWebSearchResult = withContext(Dispatchers.IO) {
        val cleanedKey = apiKey.trim()
        if (cleanedKey.isBlank()) {
            return@withContext GeminiWebSearchResult.Failure(
                message = "Missing Gemini API key. Add your key in Settings (or AI Studio Secrets) to enable live Web Search.",
                needsApiKey = true
            )
        }

        val prompt = """
            The user wants to find public videos or Instagram Reels matching: "$query".
            Search the live web and give:
            1) A concise, helpful summary of the best public video pages or direct MP4/MP3 media sources found.
            2) Key creator handles, titles, or tips so the user can open and download public high-quality content cleanly.
            Never fabricate URLs—rely only on verified search results.
        """.trimIndent()

        val requestJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            put(
                "tools",
                JSONArray().put(
                    JSONObject().put("google_search", JSONObject())
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.4)
                    put("maxOutputTokens", 1024)
                }
            )
        }.toString()

        val request = Request.Builder()
            .url(ENDPOINT)
            .post(requestJson.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .header("x-goog-api-key", cleanedKey)
            .build()

        val startMs = System.currentTimeMillis()
        try {
            httpClient.newCall(request).execute().use { response ->
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val bodyString = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    val failure = parseErrorResponse(response.code, bodyString)
                    return@withContext GeminiWebSearchResult.Failure(
                        message = failure.message,
                        needsApiKey = failure.needsApiKey
                    )
                }

                val root = JSONObject(bodyString)
                val firstCandidate = root.optJSONArray("candidates")?.optJSONObject(0)
                val summaryText = extractCandidateText(firstCandidate)

                val sources = mutableListOf<WebSearchSource>()
                val seenUrls = mutableSetOf<String>()
                val chunks = firstCandidate
                    ?.optJSONObject("groundingMetadata")
                    ?.optJSONArray("groundingChunks")

                if (chunks != null) {
                    for (i in 0 until chunks.length()) {
                        val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                        val url = web.optString("uri").trim()
                        val title = web.optString("title").trim().ifBlank { url }
                        if (url.isNotBlank() && seenUrls.add(url)) {
                            val check = InstagramUrlParser.validateAndClean(url)
                            sources.add(
                                WebSearchSource(
                                    title = title,
                                    url = url,
                                    isDirectMedia = check.isDirectMedia,
                                    isInstagramReel = check.isValid && !check.isDirectMedia
                                )
                            )
                        }
                    }
                }

                // Also extract any explicit URLs mentioned in text if grounding chunks didn't include them
                Regex("https?://[^\\s\\])>\"']+").findAll(summaryText).forEach { match ->
                    val candidateUrl = match.value.trimEnd('.', ',', ';', ':')
                    if (seenUrls.add(candidateUrl)) {
                        val check = InstagramUrlParser.validateAndClean(candidateUrl)
                        if (check.isValid) {
                            sources.add(
                                WebSearchSource(
                                    title = candidateUrl.substringAfter("://").take(54),
                                    url = candidateUrl,
                                    isDirectMedia = check.isDirectMedia,
                                    isInstagramReel = !check.isDirectMedia
                                )
                            )
                        }
                    }
                }

                if (summaryText.isBlank() && sources.isEmpty()) {
                    return@withContext GeminiWebSearchResult.Failure(
                        "No web results found for \"$query\". Try a different keyword."
                    )
                }

                GeminiWebSearchResult.Success(
                    summary = summaryText.ifBlank { "Found ${sources.size} matching public web links." },
                    sources = sources,
                    latencyMs = elapsed
                )
            }
        } catch (_: UnknownHostException) {
            GeminiWebSearchResult.Failure("No internet connection. Connect to the internet to search with Gemini.")
        } catch (_: SocketTimeoutException) {
            GeminiWebSearchResult.Failure("Web search timed out. Please retry.")
        } catch (e: IOException) {
            GeminiWebSearchResult.Failure(e.localizedMessage ?: "Network error while searching with Gemini.")
        } catch (e: Exception) {
            GeminiWebSearchResult.Failure(e.localizedMessage ?: "Failed to process Gemini web search response.")
        }
    }

    suspend fun runTool(
        apiKey: String,
        tool: AiToolType,
        reelTitle: String,
        creatorHandle: String,
        captionOrTranscript: String,
        targetLanguage: String = "Hindi"
    ): GeminiCallResult {
        val prompt = buildPrompt(
            tool = tool,
            reelTitle = reelTitle,
            creatorHandle = creatorHandle,
            content = captionOrTranscript,
            targetLanguage = targetLanguage
        )
        return generateText(apiKey = apiKey.trim(), prompt = prompt, maxOutputTokens = 1024)
    }

    fun extractCategoryFromResponse(rawText: String): String {
        val lower = rawText.lowercase()
        return AI_CATEGORIES.firstOrNull { category ->
            lower.contains(category.lowercase())
        } ?: "Uncategorized"
    }

    private fun buildPrompt(
        tool: AiToolType,
        reelTitle: String,
        creatorHandle: String,
        content: String,
        targetLanguage: String
    ): String {
        val contextBlock = """
            Reel Title: $reelTitle
            Creator: $creatorHandle
            Caption / Content:
            $content
        """.trimIndent()

        return when (tool) {
            AiToolType.WEB_SEARCH -> """
                Find helpful public video/Reel ideas and sources related to:
                $contextBlock
            """.trimIndent()

            AiToolType.SUMMARIZER -> """
                You are an expert short-form video analyst. Summarize the following Instagram Reel clearly for a busy viewer.
                Format your response cleanly with:
                • **Core Idea** (1 short sentence)
                • **Key Highlights** (3 to 5 crisp bullet points)
                • **Why It Works** (1 concise takeaway)

                $contextBlock
            """.trimIndent()

            AiToolType.COPY_GENERATOR -> """
                You are a viral Instagram Reels growth strategist. Based on this Reel, generate fresh, non-spammy publishing copy:

                **3 Scroll-Stopping Titles**
                (numbered 1-3)

                **Engaging Caption**
                (2 short paragraphs + clear call-to-action question)

                **Niche Hashtags**
                (12 relevant hashtags separated by spaces)

                $contextBlock
            """.trimIndent()

            AiToolType.SCRIPT_EXTRACTOR -> """
                Extract the spoken hook, quotable lines, and actionable step-by-step list from this Instagram Reel content.
                Format with:
                • **Opening Hook**
                • **Actionable Steps / Tips** (numbered)
                • **Best Quotable Line**

                $contextBlock
            """.trimIndent()

            AiToolType.AUTO_CATEGORIZER -> """
                Classify this Instagram Reel into EXACTLY ONE best folder from this list:
                ${AI_CATEGORIES.joinToString(", ")}

                Respond in exactly two lines:
                Category: <One category from the list above>
                Reason: <One brief sentence explaining why>

                $contextBlock
            """.trimIndent()

            AiToolType.TRANSLATOR -> """
                Translate the Reel title and caption into natural, fluent $targetLanguage. Preserve emojis, tone, and hashtags (keep widely recognized hashtags or localize cleanly).
                Respond with only the polished translation — no preamble.

                $contextBlock
            """.trimIndent()
        }
    }

    private suspend fun generateText(
        apiKey: String,
        prompt: String,
        maxOutputTokens: Int
    ): GeminiCallResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext GeminiCallResult.Failure(
                message = "Missing Gemini API key. Open Settings to paste your free Google AI Studio key.",
                needsApiKey = true
            )
        }

        val requestJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.65)
                    put("maxOutputTokens", maxOutputTokens)
                }
            )
        }.toString()

        val request = Request.Builder()
            .url(ENDPOINT)
            .post(requestJson.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .header("x-goog-api-key", apiKey)
            .build()

        val startMs = System.currentTimeMillis()
        try {
            httpClient.newCall(request).execute().use { response ->
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val bodyString = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    return@withContext parseErrorResponse(response.code, bodyString)
                }

                val firstCandidate = JSONObject(bodyString).optJSONArray("candidates")?.optJSONObject(0)
                val firstText = extractCandidateText(firstCandidate)

                if (firstText.isBlank()) {
                    return@withContext GeminiCallResult.Failure(
                        message = "Gemini returned an empty response. Try adjusting the Reel caption text."
                    )
                }

                GeminiCallResult.Success(text = firstText, latencyMs = elapsed)
            }
        } catch (_: UnknownHostException) {
            GeminiCallResult.Failure("You appear to be offline. Check your internet connection and try again.")
        } catch (_: java.net.ConnectException) {
            GeminiCallResult.Failure("Could not reach Gemini servers. Check your internet connection or VPN.")
        } catch (_: java.net.NoRouteToHostException) {
            GeminiCallResult.Failure("Network unreachable. Connect to Wi-Fi or mobile data and retry.")
        } catch (_: SocketTimeoutException) {
            GeminiCallResult.Failure("Gemini request timed out. Please check your connection and try again.")
        } catch (e: IOException) {
            GeminiCallResult.Failure("Network error while contacting Gemini: ${e.localizedMessage ?: "connection lost"}.")
        } catch (e: Exception) {
            GeminiCallResult.Failure(e.localizedMessage ?: "Failed to process Gemini response.")
        }
    }

    private fun extractCandidateText(candidate: JSONObject?): String =
        candidate
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.let { parts ->
                buildString {
                    for (i in 0 until parts.length()) {
                        val t = parts.optJSONObject(i)?.optString("text").orEmpty()
                        if (t.isNotEmpty()) append(t)
                    }
                }
            }
            ?.trim()
            .orEmpty()

    internal fun parseErrorResponse(code: Int, bodyString: String): GeminiCallResult.Failure {
        val apiError = runCatching { JSONObject(bodyString).optJSONObject("error") }.getOrNull()
        val apiErrorMessage = apiError?.optString("message").orEmpty()
        val apiErrorStatus = apiError?.optString("status").orEmpty()
        val looksLikeInvalidKey = apiErrorMessage.contains("API key", ignoreCase = true) ||
            apiErrorMessage.contains("API_KEY_INVALID", ignoreCase = true) ||
            bodyString.contains("API_KEY_INVALID", ignoreCase = true) ||
            bodyString.contains("API key not valid", ignoreCase = true)
        val looksLikeQuota = apiErrorMessage.contains("quota", ignoreCase = true) ||
            apiErrorMessage.contains("rate limit", ignoreCase = true) ||
            apiErrorStatus.equals("RESOURCE_EXHAUSTED", ignoreCase = true)

        return when {
            looksLikeQuota || code == 429 -> GeminiCallResult.Failure(
                message = "API quota or rate limit exceeded (HTTP $code). Wait a moment or check your usage quota in Google AI Studio."
            )
            looksLikeInvalidKey || code == 401 -> GeminiCallResult.Failure(
                message = "Invalid Gemini API key. Double-check the key copied from Google AI Studio and try again.",
                needsApiKey = true
            )
            code == 403 -> GeminiCallResult.Failure(
                message = "Access denied for this API key (HTTP 403). Make sure Generative Language API is enabled in Google AI Studio.",
                needsApiKey = true
            )
            code == 404 -> GeminiCallResult.Failure(
                message = "Model '$MODEL_ID' was not found for this key (HTTP 404). ${apiErrorMessage.ifBlank { "Please verify your API key in Google AI Studio." }}"
            )
            code == 400 -> GeminiCallResult.Failure(
                message = apiErrorMessage.ifBlank { "Invalid request sent to Gemini API (HTTP 400)." }
            )
            code in setOf(500, 502, 503, 504) -> GeminiCallResult.Failure(
                message = "Gemini service is temporarily busy (HTTP $code). Please retry in a few seconds."
            )
            else -> GeminiCallResult.Failure(
                message = apiErrorMessage.ifBlank { "Gemini request failed (HTTP $code)." }
            )
        }
    }

    companion object {
        const val MODEL_ID = "gemini-3.5-flash-lite"
        const val ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/$MODEL_ID:generateContent"
    }
}
