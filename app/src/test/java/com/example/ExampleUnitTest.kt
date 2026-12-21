package com.example

import com.example.data.ai.GeminiApiService
import com.example.data.media.InstagramUrlParser
import com.example.domain.DownloadFormat
import com.example.domain.ReelMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun cleansTrackingParamsFromReelUrl() {
        val result = InstagramUrlParser.validateAndClean(
            "https://www.instagram.com/reel/Cx9Ab12CdEf/?igsh=MWx9demo&utm_source=ig_web_copy_link"
        )
        assertTrue(result.isValid)
        assertEquals("https://www.instagram.com/reel/Cx9Ab12CdEf/", result.canonicalUrl)
        assertEquals("Cx9Ab12CdEf", result.shortcode)
        assertTrue(result.removedParams.contains("igsh"))
        assertTrue(result.removedParams.contains("utm_source"))
    }

    @Test
    fun acceptsSocialWebPageForBrowserExtractor() {
        val result = InstagramUrlParser.validateAndClean("https://example.com/watch?v=12345")
        assertTrue(result.isValid)
        assertTrue(result.isWebPage)
    }

    @Test
    fun rejectsNonHttpSchemeUrl() {
        val result = InstagramUrlParser.validateAndClean("ftp://example.com/video.mp4")
        assertFalse(result.isValid)
    }

    @Test
    fun usesGemini35FlashLiteModelAndEndpoint() {
        assertEquals("gemini-3.5-flash-lite", GeminiApiService.MODEL_ID)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            GeminiApiService.ENDPOINT
        )
    }

    @Test
    fun extractsUrlFromShareCaptionText() {
        val result = InstagramUrlParser.validateAndClean(
            "Check this out! https://instagr.am/reel/DEMOtech01/?fbclid=abc"
        )
        assertTrue(result.isValid)
        assertEquals("DEMOtech01", result.shortcode)
    }

    @Test
    fun extractsCategoryFromGeminiOutput() {
        val service = GeminiApiService()
        val category = service.extractCategoryFromResponse("Category: Recipes\nReason: Shows how to cook ramen.")
        assertEquals("Recipes", category)
    }

    @Test
    fun estimatesSizesByFormat() {
        val meta = ReelMetadata(
            canonicalUrl = "https://www.instagram.com/reel/TEST12345/",
            originalUrl = "https://www.instagram.com/reel/TEST12345/",
            shortcode = "TEST12345",
            title = "Test",
            creatorHandle = "@test",
            caption = "Caption",
            durationSeconds = 30,
            baseSizeBytes1080p = 10_000_000L
        )
        assertTrue(meta.estimatedSizeBytes(DownloadFormat.HD_1080) > meta.estimatedSizeBytes(DownloadFormat.SD_720))
        assertTrue(meta.estimatedSizeBytes(DownloadFormat.SD_720) > meta.estimatedSizeBytes(DownloadFormat.AUDIO_MP3))
    }

    @Test
    fun acceptsDirectMp4MediaUrl() {
        val result = InstagramUrlParser.validateAndClean("https://example.org/videos/ocean_4k.mp4")
        assertTrue(result.isValid)
        assertTrue(result.isDirectMedia)
    }

    @Test
    fun extractsAndUnescapesVideoUrlFromInstagramEmbedHtml() {
        val fetcher = com.example.data.media.MediaFetcherRepository()
        val sampleHtml = """
            <script>
            {"video_url":"https:\/\/scontent.cdninstagram.com\/v\/t50\/reel.mp4?efg=abc\u0026oh=123\u0026oe=456"}
            </script>
        """.trimIndent()
        val extracted = fetcher.extractVideoUrlFromHtml(sampleHtml)
        assertEquals(
            "https://scontent.cdninstagram.com/v/t50/reel.mp4?efg=abc&oh=123&oe=456",
            extracted
        )
    }

    @Test
    fun extractsOgVideoMetaAndDecodesHtmlEntities() {
        val fetcher = com.example.data.media.MediaFetcherRepository()
        val sampleHtml = """
            <meta property="og:video:secure_url" content="https://cdn.example.com/reel.mp4?a=1&amp;b=2" />
        """.trimIndent()
        val extracted = fetcher.extractVideoUrlFromHtml(sampleHtml)
        assertEquals("https://cdn.example.com/reel.mp4?a=1&b=2", extracted)
    }

    @Test
    fun detectsDirectVideoStreamsAndIgnoresManifestsOrChunks() {
        assertTrue(com.example.ui.components.isLikelyVideoStreamUrl("https://cdn.example.com/v/reel.mp4?oh=123"))
        assertTrue(com.example.ui.components.isLikelyVideoStreamUrl("https://video.example.com/play?mime=video%2Fmp4"))
        assertFalse(com.example.ui.components.isLikelyVideoStreamUrl("https://cdn.example.com/stream/playlist.m3u8"))
        assertFalse(com.example.ui.components.isLikelyVideoStreamUrl("https://cdn.example.com/v/reel.mp4?bytestart=0&byteend=512"))
    }

    @Test
    fun parsesInstagramPostsStoriesAndShareLinks() {
        val post = InstagramUrlParser.validateAndClean("https://www.instagram.com/p/Cx9Ab12CdEf/?img_index=1")
        assertTrue(post.isValid)
        assertEquals("post", post.contentKind)
        assertEquals("Cx9Ab12CdEf", post.shortcode)

        val story = InstagramUrlParser.validateAndClean("https://www.instagram.com/stories/natgeo/3456789012345/")
        assertTrue(story.isValid)
        assertEquals("story", story.contentKind)
        assertEquals("natgeo", story.storyUsername)
        assertEquals("3456789012345", story.shortcode)

        val userScoped = InstagramUrlParser.validateAndClean("https://www.instagram.com/pixel.dev/reel/DhIpReuIxvC/")
        assertTrue(userScoped.isValid)
        assertEquals("reel", userScoped.contentKind)
        assertEquals("DhIpReuIxvC", userScoped.shortcode)

        val directImg = InstagramUrlParser.validateAndClean("https://cdn.example.com/photo/post.jpg")
        assertTrue(directImg.isValid)
        assertTrue(directImg.isDirectMedia)
    }
}
