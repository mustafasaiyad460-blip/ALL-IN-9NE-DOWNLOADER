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
    fun rejectsNonInstagramUrl() {
        val result = InstagramUrlParser.validateAndClean("https://example.com/watch?v=12345")
        assertFalse(result.isValid)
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
}
