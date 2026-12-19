package com.example.data.ai

import com.example.domain.AI_CATEGORIES
import com.example.domain.AiToolType
import com.example.domain.GeminiConnectionState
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

/**
 * Cleanly separated Gemini AI Layer targeting gemini-2.5-flash via the official
 * Google Generative Language REST API with the user's own API key from Settings.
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
            return GeminiConnectionState.Error("Please paste and save your Gemini API key first.")
        }
        return when (val result = generateText(cleaned, "Reply with the single word: Ready", maxOutputTokens = 24)) {
            is GeminiCallResult.Success -> GeminiConnectionState.Connected(
                latencyMs = result.latencyMs,
                model = MODEL_ID
            )
            is GeminiCallResult.Failure -> GeminiConnectionState.Error(result.message)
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
                    val apiErrorMessage = runCatching {
                        JSONObject(bodyString).optJSONObject("error")?.optString("message").orEmpty()
                    }.getOrDefault("")
                    return@withContext when (response.code) {
                        400 -> GeminiCallResult.Failure(
                            message = if (apiErrorMessage.contains("API key", ignoreCase = true)) {
                                "Your Gemini API key appears invalid. Double-check the key in Settings."
                            } else {
                                apiErrorMessage.ifBlank { "Bad request sent to Gemini API (HTTP 400)." }
                            },
                            needsApiKey = apiErrorMessage.contains("API key", ignoreCase = true)
                        )
                        401, 403 -> GeminiCallResult.Failure(
                            message = "API key rejected (HTTP ${response.code}). Verify permissions in Google AI Studio.",
                            needsApiKey = true
                        )
                        429 -> GeminiCallResult.Failure(
                            message = "Free-tier rate limit reached (HTTP 429). Wait a few seconds and retry."
                        )
                        503, 504 -> GeminiCallResult.Failure(
                            message = "Gemini is temporarily busy (HTTP ${response.code}). Please try again shortly."
                        )
                        else -> GeminiCallResult.Failure(
                            message = apiErrorMessage.ifBlank { "Gemini request failed (HTTP ${response.code})." }
                        )
                    }
                }

                val root = JSONObject(bodyString)
                val candidates = root.optJSONArray("candidates")
                val firstText = candidates
                    ?.optJSONObject(0)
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

                if (firstText.isBlank()) {
                    return@withContext GeminiCallResult.Failure(
                        message = "Gemini returned an empty response. Try adjusting the Reel caption text."
                    )
                }

                GeminiCallResult.Success(text = firstText, latencyMs = elapsed)
            }
        } catch (_: UnknownHostException) {
            GeminiCallResult.Failure("No internet connection. Connect to the internet to run Gemini AI.")
        } catch (_: SocketTimeoutException) {
            GeminiCallResult.Failure("Gemini request timed out. Please try again.")
        } catch (e: IOException) {
            GeminiCallResult.Failure(e.localizedMessage ?: "Network error while contacting Gemini API.")
        } catch (e: Exception) {
            GeminiCallResult.Failure(e.localizedMessage ?: "Failed to process Gemini response.")
        }
    }

    companion object {
        const val MODEL_ID = "gemini-2.5-flash"
        private const val ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/$MODEL_ID:generateContent"
    }
}
