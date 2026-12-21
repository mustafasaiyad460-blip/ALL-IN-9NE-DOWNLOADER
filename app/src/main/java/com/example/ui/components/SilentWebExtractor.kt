package com.example.ui.components

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.media.InstagramUrlParser
import com.example.domain.ReelMetadata
import org.json.JSONObject

/**
 * Silent, zero-UI in-app WebView extractor that runs invisibly while the user stays
 * right on the Home screen. Automatically loads the Reel/Post/Story embed & page,
 * sniffs real `.mp4` streams and `<video>` / `<source>` / `og:video` / high-res photo tags,
 * and delivers the captured ReelMetadata straight to Auto-Download without opening any popup!
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SilentWebExtractor(
    targetUrl: String,
    onExtracted: (ReelMetadata) -> Unit,
    onFailed: (reason: String) -> Unit
) {
    val mainHandler = remember(targetUrl) { Handler(Looper.getMainLooper()) }
    val parsed = remember(targetUrl) { InstagramUrlParser.validateAndClean(targetUrl) }
    val candidateUrls = remember(targetUrl) {
        buildList {
            if (parsed.isValid && parsed.contentKind.startsWith("youtube")) {
                if (parsed.contentKind == "youtube_short") {
                    add("https://www.youtube.com/shorts/${parsed.shortcode}")
                }
                add("https://www.youtube.com/watch?v=${parsed.shortcode}")
                add("https://www.youtube.com/embed/${parsed.shortcode}")
            } else if (parsed.isValid && !parsed.isWebPage && parsed.contentKind != "story") {
                add("https://www.instagram.com/reel/${parsed.shortcode}/embed/captioned/")
                add("https://www.instagram.com/p/${parsed.shortcode}/embed/captioned/")
            }
            add(targetUrl)
        }.distinct()
    }

    val detectorScript = remember {
        """
        (function() {
          try {
            var videos = [];
            var images = [];
            var ogImg = document.querySelector('meta[property="og:image"]');
            if (ogImg && ogImg.content && /^https?:\/\//i.test(ogImg.content)) images.push(ogImg.content);
            var ogVid = document.querySelector('meta[property="og:video:secure_url"], meta[property="og:video"]');
            if (ogVid && ogVid.content && /^https?:\/\//i.test(ogVid.content)) videos.push(ogVid.content);
            var vEls = document.querySelectorAll('video');
            for (var i = 0; i < vEls.length; i++) {
              var v = vEls[i];
              if (v.poster && /^https?:\/\//i.test(v.poster)) images.push(v.poster);
              if (v.currentSrc && /^https?:\/\//i.test(v.currentSrc)) videos.push(v.currentSrc);
              if (v.src && /^https?:\/\//i.test(v.src)) videos.push(v.src);
              var sources = v.querySelectorAll('source');
              for (var j = 0; j < sources.length; j++) {
                if (sources[j].src && /^https?:\/\//i.test(sources[j].src)) videos.push(sources[j].src);
              }
            }
            var embedImg = document.querySelector('img.EmbeddedMediaImage');
            if (embedImg && embedImg.src && /^https?:\/\//i.test(embedImg.src)) images.unshift(embedImg.src);
            return JSON.stringify({
              title: document.title || '',
              videos: videos,
              images: images,
              loginWall: (document.body && /log in to instagram|this account is private/i.test(document.body.innerText || '')) || false
            });
          } catch (e) {
            return JSON.stringify({ title: '', videos: [], images: [], loginWall: false });
          }
        })();
        """.trimIndent()
    }

    DisposableEffect(targetUrl) {
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
        }
    }

    AndroidView(
        modifier = Modifier
            .size(1.dp)
            .alpha(0f),
        factory = { ctx ->
            var finished = false
            var candidateIndex = 0
            var bestImage: String? = null
            var bestTitle = ""
            var sawLoginWall = false
            lateinit var webView: WebView

            fun deliverVideo(videoUrl: String) {
                if (finished) return
                finished = true
                mainHandler.removeCallbacksAndMessages(null)
                val host = runCatching { Uri.parse(targetUrl).host?.removePrefix("www.") }.getOrNull() ?: "instagram"
                val code = if (parsed.isValid) parsed.shortcode else "web_${videoUrl.hashCode().toUInt().toString(16)}"
                val cleanTitle = bestTitle
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(56)
                    .ifBlank { "${parsed.contentKind.replaceFirstChar { it.uppercase() }} $code" }
                mainHandler.post {
                    runCatching {
                        webView.stopLoading()
                        webView.destroy()
                    }
                    onExtracted(
                        ReelMetadata(
                            canonicalUrl = targetUrl,
                            originalUrl = targetUrl,
                            shortcode = code,
                            title = cleanTitle,
                            creatorHandle = parsed.storyUsername?.let { "@$it" } ?: "@$host",
                            caption = "Captured automatically from $host.",
                            durationSeconds = 30,
                            baseSizeBytes1080p = 12_000_000L,
                            thumbnailUrl = bestImage,
                            thumbnailResName = "img_reel_tech",
                            videoUrl1080p = videoUrl,
                            videoUrl720p = videoUrl,
                            isDemo = false,
                            isDirectMedia = true,
                            refererUrl = targetUrl
                        )
                    )
                }
            }

            fun deliverImageIfPost() {
                if (finished) return
                val img = bestImage
                if (parsed.contentKind == "post" && !img.isNullOrBlank() &&
                    !img.contains("static.cdninstagram.com", ignoreCase = true) &&
                    !img.contains("rsrc.php", ignoreCase = true)
                ) {
                    finished = true
                    mainHandler.removeCallbacksAndMessages(null)
                    val code = parsed.shortcode
                    mainHandler.post {
                        runCatching {
                            webView.stopLoading()
                            webView.destroy()
                        }
                        onExtracted(
                            ReelMetadata(
                                canonicalUrl = targetUrl,
                                originalUrl = targetUrl,
                                shortcode = code,
                                title = bestTitle.take(56).ifBlank { "Post $code" },
                                creatorHandle = parsed.storyUsername?.let { "@$it" } ?: "@instagram",
                                caption = "Photo post captured automatically.",
                                durationSeconds = 0,
                                baseSizeBytes1080p = 900_000L,
                                thumbnailUrl = img,
                                thumbnailResName = "img_reel_tech",
                                imageUrl = img,
                                isDemo = false,
                                isImagePost = true,
                                refererUrl = targetUrl
                            )
                        )
                    }
                } else {
                    finished = true
                    mainHandler.removeCallbacksAndMessages(null)
                    mainHandler.post {
                        runCatching {
                            webView.stopLoading()
                            webView.destroy()
                        }
                        val reason = when {
                            parsed.contentKind.startsWith("youtube") ->
                                "YouTube protected this stream from direct capture. Add a Cobalt or yt-dlp JSON API URL in Settings for instant 1080p/720p/MP3 downloads, or tap \"Open Browser Extractor\"."
                            sawLoginWall || parsed.contentKind == "story" ->
                                "Instagram asked for login or this ${parsed.contentKind} is private/expired. You can tap \"Open Browser Extractor\" to sign in and save it."
                            else ->
                                "Could not capture the stream automatically. Tap \"Open Browser Extractor\" to play it once and download, or add a working Cobalt / yt-dlp JSON API in Settings."
                        }
                        onFailed(reason)
                    }
                }
            }

            fun tryNextCandidate() {
                if (finished) return
                candidateIndex++
                if (candidateIndex < candidateUrls.size) {
                    webView.loadUrl(candidateUrls[candidateIndex])
                } else {
                    deliverImageIfPost()
                }
            }

            fun runDomScan() {
                if (finished) return
                webView.evaluateJavascript(detectorScript) { rawJson ->
                    if (finished || rawJson.isNullOrBlank() || rawJson == "null") return@evaluateJavascript
                    runCatching {
                        val unquoted = JSONObject("{\"v\":$rawJson}").optString("v")
                        val obj = JSONObject(unquoted)
                        val title = obj.optString("title")
                        if (title.isNotBlank() &&
                            !title.equals("Instagram", true) &&
                            !title.equals("YouTube", true)
                        ) {
                            bestTitle = title
                        }
                        if (obj.optBoolean("loginWall")) sawLoginWall = true
                        val imgs = obj.optJSONArray("images")
                        if (imgs != null && imgs.length() > 0 && bestImage.isNullOrBlank()) {
                            bestImage = imgs.optString(0).takeIf { it.startsWith("http", true) }
                        }
                        val vids = obj.optJSONArray("videos")
                        if (vids != null) {
                            for (i in 0 until vids.length()) {
                                val v = vids.optString(i)
                                if (isLikelyVideoStreamUrl(v)) {
                                    deliverVideo(v)
                                    return@evaluateJavascript
                                }
                            }
                        }
                    }
                }
            }

            val pollRunnable = object : Runnable {
                override fun run() {
                    if (finished) return
                    runDomScan()
                    mainHandler.postDelayed(this, 800L)
                }
            }

            val advanceRunnable = object : Runnable {
                override fun run() {
                    if (finished) return
                    runDomScan()
                    tryNextCandidate()
                    if (!finished) {
                        mainHandler.postDelayed(this, 4200L)
                    }
                }
            }

            webView = WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.userAgentString =
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val scheme = request?.url?.scheme?.lowercase() ?: return true
                        return scheme != "https" && scheme != "http"
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val reqUrl = request?.url?.toString().orEmpty()
                        if (!finished && isLikelyVideoStreamUrl(reqUrl)) {
                            deliverVideo(reqUrl)
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (url?.contains("/accounts/login", ignoreCase = true) == true) {
                            sawLoginWall = true
                        }
                        runDomScan()
                    }
                }

                loadUrl(candidateUrls.first())
            }

            mainHandler.postDelayed(pollRunnable, 900L)
            mainHandler.postDelayed(advanceRunnable, 4500L)
            webView
        },
        onRelease = { view ->
            runCatching {
                view.stopLoading()
                view.destroy()
            }
        }
    )
}
