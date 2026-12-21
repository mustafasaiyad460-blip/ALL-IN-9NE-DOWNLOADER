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

  @Test
  fun `builds full YouTube quality ladder including 4K WebM and portrait Shorts`() {
    val fetcher = MediaFetcherRepository()
    val fullJson = """
      {
        "playabilityStatus": {"status": "OK"},
        "videoDetails": {"title": "Full Quality Test", "author": "Creator", "lengthSeconds": "60"},
        "streamingData": {
          "formats": [
            {"width": 640, "height": 360, "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"", "url": "https://cdn.example/360_prog.mp4", "contentLength": "3000000"}
          ],
          "adaptiveFormats": [
            {"width": 3840, "height": 2160, "mimeType": "video/webm; codecs=\"vp9\"", "bitrate": 12000000, "url": "https://cdn.example/4k.webm", "contentLength": "90000000"},
            {"width": 2560, "height": 1440, "mimeType": "video/webm; codecs=\"vp9\"", "bitrate": 6000000, "url": "https://cdn.example/2k.webm", "contentLength": "45000000"},
            {"width": 1920, "height": 1080, "mimeType": "video/mp4; codecs=\"avc1.640028\"", "bitrate": 4000000, "url": "https://cdn.example/1080.mp4", "contentLength": "22000000"},
            {"width": 1280, "height": 720, "mimeType": "video/mp4; codecs=\"avc1.4d401f\"", "bitrate": 2200000, "url": "https://cdn.example/720.mp4", "contentLength": "12000000"},
            {"width": 854, "height": 480, "mimeType": "video/mp4; codecs=\"avc1.4d401f\"", "bitrate": 1000000, "url": "https://cdn.example/480.mp4", "contentLength": "6000000"},
            {"width": 426, "height": 240, "mimeType": "video/mp4; codecs=\"avc1.4d4015\"", "bitrate": 400000, "url": "https://cdn.example/240.mp4", "contentLength": "2400000"},
            {"width": 256, "height": 144, "mimeType": "video/mp4; codecs=\"avc1.4d400c\"", "bitrate": 200000, "url": "https://cdn.example/144.mp4", "contentLength": "1200000"},
            {"mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000, "url": "https://cdn.example/audio.m4a", "contentLength": "960000"},
            {"mimeType": "audio/webm; codecs=\"opus\"", "bitrate": 160000, "url": "https://cdn.example/audio.webm", "contentLength": "1200000"}
          ]
        }
      }
    """.trimIndent()
    val res = fetcher.parseYouTubePlayerResponse(
      playerJson = fullJson,
      canonicalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      originalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      videoId = "u-KZg2Wx1jQ",
      isShort = false
    )
    assertTrue(res is MediaFetchState.Success)
    val meta = (res as MediaFetchState.Success).metadata
    val available = meta.availableFormats()
    assertTrue(available.contains(com.example.domain.DownloadFormat.UHD_4K))
    assertTrue(available.contains(com.example.domain.DownloadFormat.QHD_2K))
    assertTrue(available.contains(com.example.domain.DownloadFormat.HD_1080))
    assertTrue(available.contains(com.example.domain.DownloadFormat.SD_720))
    assertTrue(available.contains(com.example.domain.DownloadFormat.SD_480))
    assertTrue(available.contains(com.example.domain.DownloadFormat.SD_360))
    assertTrue(available.contains(com.example.domain.DownloadFormat.LOW_240))
    assertTrue(available.contains(com.example.domain.DownloadFormat.LOW_144))
    assertTrue(available.contains(com.example.domain.DownloadFormat.AUDIO_MP3))
    assertEquals("webm", meta.optionFor(com.example.domain.DownloadFormat.UHD_4K)?.containerExt)
    assertEquals("mp4", meta.optionFor(com.example.domain.DownloadFormat.HD_1080)?.containerExt)
    assertTrue(meta.optionFor(com.example.domain.DownloadFormat.SD_360)?.isProgressive == true)

    // Portrait YouTube Short (1080x1920) must map to HD_1080, not QHD_2K/UHD_4K
    val shortJson = """
      {
        "playabilityStatus": {"status": "OK"},
        "videoDetails": {"title": "Vertical Short", "author": "Creator", "lengthSeconds": "30"},
        "streamingData": {
          "adaptiveFormats": [
            {"width": 1080, "height": 1920, "mimeType": "video/mp4; codecs=\"avc1.640028\"", "bitrate": 3500000, "url": "https://cdn.example/short1080.mp4", "contentLength": "9000000"},
            {"mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000, "url": "https://cdn.example/audio.m4a", "contentLength": "480000"}
          ]
        }
      }
    """.trimIndent()
    val shortRes = fetcher.parseYouTubePlayerResponse(
      playerJson = shortJson,
      canonicalUrl = "https://www.youtube.com/shorts/AbCdEfGh123",
      originalUrl = "https://www.youtube.com/shorts/AbCdEfGh123",
      videoId = "AbCdEfGh123",
      isShort = true
    )
    assertTrue(shortRes is MediaFetchState.Success)
    val shortMeta = (shortRes as MediaFetchState.Success).metadata
    assertTrue(shortMeta.optionFor(com.example.domain.DownloadFormat.HD_1080) != null)
  }

  @Test
  fun `resolves relative backend proxy URLs and custom headers`() {
    val fetcher = MediaFetcherRepository()
    val proxyJson = """
      {
        "title": "Proxied Video",
        "creatorHandle": "proxy_creator",
        "proxyUrl": "/api/stream?id=abc123&quality=720",
        "headers": {
          "User-Agent": "CustomProxyAgent/1.0",
          "Referer": "https://www.youtube.com/"
        }
      }
    """.trimIndent()
    val res = fetcher.parseExtractorJson(
      bodyString = proxyJson,
      canonicalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      originalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      shortcode = "u-KZg2Wx1jQ",
      backendEndpoint = "https://my-proxy.example.com/api/fetch-reel"
    )
    assertTrue(res is MediaFetchState.Success)
    val meta = (res as MediaFetchState.Success).metadata
    assertTrue(meta.isProxiedByBackend)
    assertEquals(
      "https://my-proxy.example.com/api/stream?id=abc123&quality=720",
      meta.videoUrl1080p
    )
    assertEquals(
      "https://my-proxy.example.com/api/stream?id=abc123&quality=720",
      meta.videoUrl720p
    )
    assertEquals("CustomProxyAgent/1.0", meta.downloadUserAgent)
    assertEquals("https://www.youtube.com/", meta.refererUrl)

    val cobaltTunnel = """{"status":"tunnel","url":"/tunnel?id=xyz","filename":"video.mp4"}"""
    val cobaltRes = fetcher.parseExtractorJson(
      bodyString = cobaltTunnel,
      canonicalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      originalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      shortcode = "u-KZg2Wx1jQ",
      backendEndpoint = "https://cobalt.example.com/"
    )
    assertTrue(cobaltRes is MediaFetchState.Success)
    val cobaltMeta = (cobaltRes as MediaFetchState.Success).metadata
    assertTrue(cobaltMeta.isProxiedByBackend)
    assertEquals("https://cobalt.example.com/tunnel?id=xyz", cobaltMeta.videoUrl1080p)
  }

  @Test
  fun `preserves YouTube sourceClientName for HTTP 403 client rotation`() {
    val extractor = com.example.data.media.YouTubeInnerTubeExtractor(okhttp3.OkHttpClient())
    val playerJson = """
      {
        "playabilityStatus": {"status": "OK"},
        "videoDetails": {"title": "Client Test", "author": "Creator", "lengthSeconds": "40"},
        "streamingData": {
          "formats": [
            {"width": 640, "height": 360, "mimeType": "video/mp4; codecs=\"avc1\"", "url": "https://cdn.example/360.mp4", "contentLength": "2000000"}
          ]
        }
      }
    """.trimIndent()
    val res = extractor.parsePlayerResponse(
      playerJson = playerJson,
      canonicalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      originalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      videoId = "u-KZg2Wx1jQ",
      isShort = false,
      clientUserAgent = "com.google.android.apps.youtube.vr.oculus/1.56",
      sourceClientName = "ANDROID_VR"
    )
    assertTrue(res is MediaFetchState.Success)
    assertEquals("ANDROID_VR", (res as MediaFetchState.Success).metadata.sourceClientName)
  }

  @Test
  fun `builds plug-and-play yt-dlp info and download URLs and parses info response`() {
    val fetcher = MediaFetcherRepository()
    val infoUrl = fetcher.buildBackendInfoUrl(
      "http://localhost:8000/",
      "https://www.youtube.com/watch?v=u-KZg2Wx1jQ"
    )
    assertEquals(
      "http://localhost:8000/info?url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3Du-KZg2Wx1jQ",
      infoUrl
    )

    val mp4Url = fetcher.buildBackendDownloadUrl(
      "http://localhost:8000",
      "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      com.example.domain.DownloadFormat.SD_720
    )
    assertEquals(
      "http://localhost:8000/download?url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3Du-KZg2Wx1jQ&quality=720&type=mp4",
      mp4Url
    )

    val mp3Url = fetcher.buildBackendDownloadUrl(
      "http://localhost:8000",
      "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      com.example.domain.DownloadFormat.AUDIO_MP3
    )
    assertEquals(
      "http://localhost:8000/download?url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3Du-KZg2Wx1jQ&quality=best&type=mp3",
      mp3Url
    )

    val infoJson = """
      {
        "title": "Spider-Man Clip",
        "uploader": "MovieClips",
        "thumbnail": "https://i.ytimg.com/vi/u-KZg2Wx1jQ/hqdefault.jpg",
        "duration": 71,
        "formats": [
          {"height": 1080, "ext": "mp4", "filesize": 49700000},
          {"height": 720, "ext": "mp4", "filesize": 30300000},
          {"height": 480, "ext": "mp4", "filesize": 7700000},
          {"type": "audio", "ext": "mp3", "filesize": 1100000}
        ]
      }
    """.trimIndent()
    val res = fetcher.parseBackendInfoJson(
      bodyString = infoJson,
      baseUrl = "http://localhost:8000",
      canonicalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      originalUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
      shortcode = "u-KZg2Wx1jQ"
    )
    assertTrue(res is MediaFetchState.Success)
    val meta = (res as MediaFetchState.Success).metadata
    assertTrue(meta.isProxiedByBackend)
    assertEquals("Spider-Man Clip", meta.title)
    assertEquals("@MovieClips", meta.creatorHandle)
    assertEquals(71, meta.durationSeconds)
    assertEquals(mp4Url, meta.mediaUrlFor(com.example.domain.DownloadFormat.SD_720))
    assertEquals(mp3Url, meta.mediaUrlFor(com.example.domain.DownloadFormat.AUDIO_MP3))
  }

  @Test
  fun `blocks direct YouTube fetch when no backend proxy URL is configured`() {
    val fetcher = MediaFetcherRepository()
    val res = kotlinx.coroutines.runBlocking {
      fetcher.fetchReel(
        rawUrl = "https://www.youtube.com/watch?v=u-KZg2Wx1jQ",
        demoModeEnabled = false,
        backendBaseUrl = ""
      )
    }
    assertTrue(res is MediaFetchState.Error)
    val err = res as MediaFetchState.Error
    assertTrue(err.title.contains("Backend Server Required", ignoreCase = true))
    assertTrue(err.message.contains("Backend Proxy Settings", ignoreCase = true))
  }
}
