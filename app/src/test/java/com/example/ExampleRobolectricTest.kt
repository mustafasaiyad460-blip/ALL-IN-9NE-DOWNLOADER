package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.GeminiApiService
import com.example.data.media.MediaFetcherRepository
import com.example.domain.MediaFetchState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `maps Gemini 3_5 Flash-Lite errors clearly`() {
    val service = GeminiApiService()
    val invalidKey = service.parseErrorResponse(
      400,
      """{"error":{"message":"API key not valid. Please pass a valid API key."}}"""
    )
    assertTrue(invalidKey.needsApiKey)
    assertTrue(invalidKey.message.contains("Invalid Gemini API key", ignoreCase = true))

    val quota = service.parseErrorResponse(
      429,
      """{"error":{"status":"RESOURCE_EXHAUSTED","message":"Quota exceeded"}}"""
    )
    assertTrue(quota.message.contains("quota", ignoreCase = true))
  }

  @Test
  fun `parses Cobalt tunnel and yt-dlp JSON responses`() {
    val fetcher = MediaFetcherRepository()
    val cobaltJson = """{"status":"tunnel","url":"https://cobalt.example/stream/abc.mp4","filename":"reel_demo.mp4"}"""
    val cobaltRes = fetcher.parseExtractorJson(
      cobaltJson,
      "https://www.instagram.com/reel/ABC/",
      "https://www.instagram.com/reel/ABC/",
      "ABC"
    )
    assertTrue(cobaltRes is MediaFetchState.Success)
    assertEquals(
      "https://cobalt.example/stream/abc.mp4",
      (cobaltRes as MediaFetchState.Success).metadata.videoUrl1080p
    )

    val ytDlpJson = """{"title":"Sample","creatorHandle":"creator","videoUrl1080p":"https://cdn.example/video.mp4"}"""
    val ytRes = fetcher.parseExtractorJson(
      ytDlpJson,
      "https://www.instagram.com/reel/XYZ/",
      "https://www.instagram.com/reel/XYZ/",
      "XYZ"
    )
    assertTrue(ytRes is MediaFetchState.Success)
    assertEquals(
      "https://cdn.example/video.mp4",
      (ytRes as MediaFetchState.Success).metadata.videoUrl1080p
    )
  }

  @Test
  fun `handles DOCTYPE HTML extractor response gracefully without crashing`() {
    val fetcher = MediaFetcherRepository()
    val htmlBody = "<!DOCTYPE html><html><head><title>Web Page</title></head><body>Hi</body></html>"
    val res = fetcher.parseExtractorJson(
      htmlBody,
      "https://www.instagram.com/reel/DhIpReuIxvC/",
      "https://www.instagram.com/reel/DhIpReuIxvC/",
      "DhIpReuIxvC"
    )
    assertTrue(res is MediaFetchState.Error)
    val err = res as MediaFetchState.Error
    assertTrue(err.message.contains("HTML", ignoreCase = true))
    assertTrue(err.canOpenWebExtractor)
  }
}
