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

  @Test
  fun `parses YouTube player response qualities and adaptive audio`() {
    val fetcher = MediaFetcherRepository()
    val playerJson = """
      {
        "videoDetails": {
          "title": "Sample YouTube Video",
          "author": "TestCreator",
          "shortDescription": "Demo description",
          "lengthSeconds": "125",
          "thumbnail": {
            "thumbnails": [
              {"url": "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"}
            ]
          }
        },
        "streamingData": {
          "formats": [
            {"height": 360, "mimeType": "video/mp4; codecs=\"avc1\"", "url": "https://cdn.example/360.mp4", "contentLength": "4000000"},
            {"height": 720, "mimeType": "video/mp4; codecs=\"avc1\"", "url": "https://cdn.example/720.mp4", "contentLength": "9000000"},
            {"height": 1080, "mimeType": "video/mp4; codecs=\"avc1\"", "url": "https://cdn.example/1080.mp4", "contentLength": "18000000"}
          ],
          "adaptiveFormats": [
            {"mimeType": "audio/mp4; codecs=\"mp4a\"", "bitrate": 128000, "url": "https://cdn.example/audio128.m4a"}
          ]
        }
      }
    """.trimIndent()

    val res = fetcher.parseYouTubePlayerResponse(
      playerJson = playerJson,
      canonicalUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
      originalUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
      videoId = "dQw4w9WgXcQ",
      isShort = false
    )
    assertTrue(res is MediaFetchState.Success)
    val meta = (res as MediaFetchState.Success).metadata
    assertEquals("Sample YouTube Video", meta.title)
    assertEquals("@TestCreator", meta.creatorHandle)
    assertEquals(125, meta.durationSeconds)
    assertEquals("https://cdn.example/1080.mp4", meta.videoUrl1080p)
    assertEquals("https://cdn.example/720.mp4", meta.videoUrl720p)
    assertEquals("https://cdn.example/audio128.m4a", meta.audioUrlMp3)
  }

  @Test
  fun `returns recoverable error when YouTube formats are ciphered`() {
    val fetcher = MediaFetcherRepository()
    val cipheredJson = """
      {
        "videoDetails": {"title": "Protected", "author": "Channel", "lengthSeconds": "45"},
        "streamingData": {
          "formats": [
            {"height": 720, "mimeType": "video/mp4", "signatureCipher": "s=abc&url=https://example.com"}
          ]
        }
      }
    """.trimIndent()
    val res = fetcher.parseYouTubePlayerResponse(
      playerJson = cipheredJson,
      canonicalUrl = "https://www.youtube.com/shorts/AbCdEfGh123",
      originalUrl = "https://www.youtube.com/shorts/AbCdEfGh123",
      videoId = "AbCdEfGh123",
      isShort = true
    )
    assertTrue(res is MediaFetchState.Error)
    assertTrue((res as MediaFetchState.Error).canOpenWebExtractor)
  }

  @Test
  fun `selects H264 adaptive 1080p and M4A audio for native muxing`() {
    val fetcher = MediaFetcherRepository()
    val adaptiveJson = """
      {
        "playabilityStatus": {"status": "OK"},
        "videoDetails": {"title": "Adaptive 1080p Test", "author": "Creator", "lengthSeconds": "90"},
        "streamingData": {
          "formats": [
            {"height": 360, "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"", "url": "https://cdn.example/360.mp4", "contentLength": "3000000"}
          ],
          "adaptiveFormats": [
            {"height": 1080, "mimeType": "video/mp4; codecs=\"avc1.640028\"", "bitrate": 4000000, "url": "https://cdn.example/1080_video.mp4", "contentLength": "25000000"},
            {"height": 720, "mimeType": "video/mp4; codecs=\"avc1.4d401f\"", "bitrate": 2200000, "url": "https://cdn.example/720_video.mp4", "contentLength": "14000000"},
            {"mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000, "url": "https://cdn.example/audio.m4a", "contentLength": "1400000"}
          ]
        }
      }
    """.trimIndent()
    val res = fetcher.parseYouTubePlayerResponse(
      playerJson = adaptiveJson,
      canonicalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      originalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      videoId = "u-KZg2Wx1jQ",
      isShort = false
    )
    assertTrue(res is MediaFetchState.Success)
    val meta = (res as MediaFetchState.Success).metadata
    assertEquals("https://cdn.example/1080_video.mp4", meta.adaptiveVideoUrl1080p)
    assertEquals("https://cdn.example/720_video.mp4", meta.adaptiveVideoUrl720p)
    assertEquals("https://cdn.example/audio.m4a", meta.adaptiveAudioUrlM4a)
    assertEquals("https://cdn.example/360.mp4", meta.progressiveVideoUrl)
    assertTrue(meta.needsAdaptiveMux(com.example.domain.DownloadFormat.HD_1080))
    assertTrue(meta.needsAdaptiveMux(com.example.domain.DownloadFormat.SD_720))
    assertEquals(
      "https://cdn.example/audio.m4a",
      meta.mediaUrlFor(com.example.domain.DownloadFormat.AUDIO_MP3)
    )
  }

  @Test
  fun `reports clear error when YouTube playabilityStatus is restricted`() {
    val fetcher = MediaFetcherRepository()
    val restrictedJson = """
      {
        "playabilityStatus": {"status": "LOGIN_REQUIRED", "reason": "Sign in to confirm your age"}
      }
    """.trimIndent()
    val res = fetcher.parseYouTubePlayerResponse(
      playerJson = restrictedJson,
      canonicalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      originalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      videoId = "u-KZg2Wx1jQ",
      isShort = false
    )
    assertTrue(res is MediaFetchState.Error)
    assertTrue((res as MediaFetchState.Error).message.contains("age", ignoreCase = true))
  }
}
