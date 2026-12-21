package com.example.ui.components

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.ReelMetadata
import com.example.ui.theme.AppTheme
import com.example.ui.theme.BrandMagenta
import com.example.ui.theme.ReelHorizontalBrush
import org.json.JSONObject
import java.net.URI

data class DetectedVideoStream(
    val url: String,
    val title: String,
    val thumbnailUrl: String? = null
)

/**
 * Checks whether a network URL intercepted by WebView is likely a direct downloadable video stream.
 */
internal fun isLikelyVideoStreamUrl(url: String): Boolean {
    if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
        return false
    }
    val lower = url.lowercase()
    // Exclude HLS manifests, DASH manifests, tiny preview sprites, and blob URLs
    if (lower.endsWith(".m3u8") || lower.contains(".m3u8?") || lower.endsWith(".mpd") || lower.contains(".ts?")) {
        return false
    }
    if (lower.contains("bytestart=") || lower.contains("byteend=")) {
        // Segmented range chunks are incomplete on their own
        return false
    }
    if (lower.contains("googlevideo.com/videoplayback")) {
        if (lower.contains("range=") || lower.contains("mime=audio") || lower.contains("mime%3daudio")) {
            return false
        }
        return lower.contains("mime=video%2fmp4") || lower.contains("mime=video/mp4")
    }
    val path = runCatching { URI(lower).rawPath.orEmpty() }.getOrDefault(lower.substringBefore('?'))
    if (path.endsWith(".mp4") || path.endsWith(".m4v") || path.endsWith(".mov") || path.endsWith(".webm")) {
        return true
    }
    if (lower.contains("mime=video%2fmp4") || lower.contains("mime=video/mp4") || lower.contains("video_mp4")) {
        return true
    }
    return false
}

/**
 * Built-in fallback WebView media sniffer:
 *  - Loads the pasted public video link cleanly (hardened: no file/content access, https/http only).
 *  - Sniffs real `.mp4` streams via `shouldInterceptRequest` AND a `<video>` / `<source>` JS detector.
 *  - Surfaces a prominent "Download Video" button once a real playable stream is captured.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewMediaSnifferDialog(
    initialUrl: String,
    onDismiss: () -> Unit,
    onDownloadDetected: (ReelMetadata) -> Unit
) {
    val extended = AppTheme.extended
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageTitle by remember { mutableStateOf("Browser Video Extractor") }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var detectedThumbnail by remember { mutableStateOf<String?>(null) }
    val detectedStreams = remember { mutableStateListOf<DetectedVideoStream>() }
    val seenUrls = remember { mutableSetOf<String>() }

    fun registerStream(rawUrl: String, titleHint: String? = null, thumbHint: String? = null) {
        val cleaned = rawUrl.trim()
        if (!isLikelyVideoStreamUrl(cleaned)) return
        if (!thumbHint.isNullOrBlank() && thumbHint.startsWith("http", true)) {
            detectedThumbnail = thumbHint
        }
        if (seenUrls.add(cleaned)) {
            val safeTitle = (titleHint ?: pageTitle)
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(56)
                .ifBlank { "Captured Video" }
            detectedStreams.add(
                0,
                DetectedVideoStream(
                    url = cleaned,
                    title = safeTitle,
                    thumbnailUrl = detectedThumbnail
                )
            )
        }
    }

    val detectorScript = remember {
        """
        (function() {
          try {
            var results = [];
            var thumb = '';
            var ogImg = document.querySelector('meta[property="og:image"]');
            if (ogImg && ogImg.content) thumb = ogImg.content;
            var ogVid = document.querySelector('meta[property="og:video:secure_url"], meta[property="og:video"]');
            if (ogVid && ogVid.content && /^https?:\/\//i.test(ogVid.content)) results.push(ogVid.content);
            var videos = document.querySelectorAll('video');
            for (var i = 0; i < videos.length; i++) {
              var v = videos[i];
              if (v.poster && !thumb) thumb = v.poster;
              if (v.currentSrc && /^https?:\/\//i.test(v.currentSrc)) results.push(v.currentSrc);
              if (v.src && /^https?:\/\//i.test(v.src)) results.push(v.src);
              var sources = v.querySelectorAll('source');
              for (var j = 0; j < sources.length; j++) {
                if (sources[j].src && /^https?:\/\//i.test(sources[j].src)) results.push(sources[j].src);
              }
            }
            return JSON.stringify({ title: document.title || '', thumb: thumb, urls: results });
          } catch (e) {
            return JSON.stringify({ title: '', thumb: '', urls: [] });
          }
        })();
        """.trimIndent()
    }

    fun scanDomForVideos(view: WebView?) {
        view?.evaluateJavascript(detectorScript) { rawJson ->
            if (rawJson.isNullOrBlank() || rawJson == "null") return@evaluateJavascript
            runCatching {
                val unquoted = JSONObject("{\"v\":$rawJson}").optString("v")
                val obj = JSONObject(unquoted)
                val title = obj.optString("title").takeIf { it.isNotBlank() }
                val thumb = obj.optString("thumb").takeIf { it.isNotBlank() }
                if (title != null) pageTitle = title.take(50)
                if (thumb != null) detectedThumbnail = thumb
                val urls = obj.optJSONArray("urls")
                if (urls != null) {
                    for (i in 0 until urls.length()) {
                        val candidate = urls.optString(i)
                        if (candidate.isNotBlank()) {
                            registerStream(candidate, title, thumb)
                        }
                    }
                }
            }
        }
    }

    val periodicScan = remember {
        object : Runnable {
            override fun run() {
                scanDomForVideos(webViewRef)
                mainHandler.postDelayed(this, 1600L)
            }
        }
    }

    DisposableEffect(Unit) {
        mainHandler.postDelayed(periodicScan, 1500L)
        onDispose {
            mainHandler.removeCallbacks(periodicScan)
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxSize()
                .testTag("webview_sniffer_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("sniffer_close_button")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Close Browser Extractor")
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pageTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = currentUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    webViewRef?.reload()
                                    scanDomForVideos(webViewRef)
                                },
                                modifier = Modifier.testTag("sniffer_reload_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Reload page")
                            }
                        }

                        if (loadProgress in 1..99) {
                            LinearProgressIndicator(
                                progress = { loadProgress / 100f },
                                color = BrandMagenta,
                                trackColor = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                            )
                        }
                    }
                }

                // Embedded Browser
                Box(modifier = Modifier.weight(1f)) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                webViewRef = this
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.mediaPlaybackRequiresUserGesture = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.userAgentString =
                                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        loadProgress = newProgress
                                    }

                                    override fun onReceivedTitle(view: WebView?, title: String?) {
                                        if (!title.isNullOrBlank()) pageTitle = title.take(50)
                                    }
                                }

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
                                        if (isLikelyVideoStreamUrl(reqUrl)) {
                                            mainHandler.post {
                                                registerStream(reqUrl)
                                            }
                                        }
                                        return super.shouldInterceptRequest(view, request)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        scanDomForVideos(view)
                                    }
                                }

                                loadUrl(initialUrl)
                            }
                        }
                    )
                }

                // Bottom Detection Bar
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        val bestStream = detectedStreams.firstOrNull()
                        AnimatedVisibility(visible = bestStream == null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = extended.aiAccent
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Scanning page for video stream…",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Play the video above if needed so the .mp4 stream loads.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.TravelExplore,
                                    contentDescription = null,
                                    tint = extended.aiAccent
                                )
                            }
                        }

                        if (bestStream != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = extended.success,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Video stream detected (${detectedStreams.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = extended.success
                                    )
                                    Text(
                                        text = bestStream.url,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            GradientActionButton(
                                text = "Download Video",
                                icon = Icons.Rounded.Download,
                                brush = ReelHorizontalBrush,
                                onClick = {
                                    val host = runCatching {
                                        Uri.parse(currentUrl).host?.removePrefix("www.")
                                    }.getOrNull() ?: "web"
                                    val meta = ReelMetadata(
                                        canonicalUrl = currentUrl,
                                        originalUrl = initialUrl,
                                        shortcode = "web_${bestStream.url.hashCode().toUInt().toString(16)}",
                                        title = bestStream.title,
                                        creatorHandle = "@$host",
                                        caption = "Captured via built-in Browser Extractor from $host.",
                                        durationSeconds = 30,
                                        baseSizeBytes1080p = 12_000_000L,
                                        thumbnailUrl = bestStream.thumbnailUrl,
                                        thumbnailResName = "img_reel_tech",
                                        videoUrl1080p = bestStream.url,
                                        videoUrl720p = bestStream.url,
                                        isDemo = false,
                                        isDirectMedia = true,
                                        refererUrl = currentUrl
                                    )
                                    onDownloadDetected(meta)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "sniffer_download_video_button"
                            )
                        }
                    }
                }
            }
        }
    }
}
