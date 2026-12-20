package com.example.ui.components

import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.SavedReelEntity
import com.example.domain.DownloadFormat
import com.example.ui.theme.AiCyan
import com.example.ui.theme.BrandMagenta
import com.example.ui.theme.BrandOrange
import com.example.util.Formatters
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun ReelPlayerDialog(
    reel: SavedReelEntity,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onAnalyzeWithAi: () -> Unit
) {
    val context = LocalContext.current
    val format = DownloadFormat.fromId(reel.formatId)
    val localFile = remember(reel.localFilePath) {
        reel.localFilePath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
    }
    val galleryUriObj = remember(reel.galleryUri) {
        reel.galleryUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
    }
    val playbackUri: Uri? = remember(localFile, galleryUriObj) {
        localFile?.let { Uri.fromFile(it) } ?: galleryUriObj
    }
    val hasRealVideo = playbackUri != null && !format.isAudio
    val hasRealAudio = playbackUri != null && format.isAudio

    var isPlaying by remember { mutableStateOf(true) }
    var isMuted by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var positionMs by remember { mutableIntStateOf(0) }
    var durationMs by remember { mutableIntStateOf((reel.durationSeconds * 1000).coerceAtLeast(1000)) }
    var sliderDragPos by remember { mutableFloatStateOf(-1f) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }

    // Real audio player when an MP3 exists locally or in Gallery
    DisposableEffect(hasRealAudio, playbackUri, localFile) {
        if (hasRealAudio && playbackUri != null) {
            val mp = runCatching {
                MediaPlayer().apply {
                    if (localFile != null) {
                        setDataSource(localFile.absolutePath)
                    } else {
                        setDataSource(context, playbackUri)
                    }
                    prepare()
                    isLooping = true
                    start()
                }
            }.getOrNull()
            mediaPlayerRef = mp
            if (mp != null && mp.duration > 0) durationMs = mp.duration
        }
        onDispose {
            runCatching {
                mediaPlayerRef?.stop()
                mediaPlayerRef?.release()
            }
            mediaPlayerRef = null
        }
    }

    // Update mute state on live players
    LaunchedEffect(isMuted, mediaPlayerRef) {
        val vol = if (isMuted) 0f else 1f
        runCatching { mediaPlayerRef?.setVolume(vol, vol) }
    }

    // Playback ticker (handles both real media and preview playback cleanly)
    LaunchedEffect(isPlaying, hasRealVideo, hasRealAudio, videoViewRef, mediaPlayerRef) {
        while (isPlaying) {
            if (hasRealVideo && videoViewRef != null) {
                runCatching {
                    val v = videoViewRef!!
                    if (v.duration > 0) durationMs = v.duration
                    positionMs = v.currentPosition.coerceIn(0, durationMs)
                }
            } else if (hasRealAudio && mediaPlayerRef != null) {
                runCatching {
                    val mp = mediaPlayerRef!!
                    if (mp.duration > 0) durationMs = mp.duration
                    positionMs = mp.currentPosition.coerceIn(0, durationMs)
                }
            } else {
                positionMs = (positionMs + 250).let { if (it >= durationMs) 0 else it }
            }
            delay(250L)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF06080E))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top player bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("player_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close player",
                            tint = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = reel.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${reel.creatorHandle} • ${format.shortLabel}" +
                                if (reel.isDemo || localFile == null) " • Preview" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { isFullscreen = !isFullscreen },
                        modifier = Modifier.testTag("player_fullscreen_button")
                    ) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            contentDescription = if (isFullscreen) "Exit fullscreen" else "Enter fullscreen",
                            tint = Color.White
                        )
                    }
                }

                // Media Viewport
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = if (isFullscreen) 0.dp else 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val mediaContainerModifier = if (isFullscreen) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(9f / 14f)
                            .clip(RoundedCornerShape(24.dp))
                    }

                    Box(
                        modifier = mediaContainerModifier
                            .background(Color(0xFF101522))
                            .clickable {
                                val next = !isPlaying
                                isPlaying = next
                                if (hasRealVideo) {
                                    if (next) videoViewRef?.start() else videoViewRef?.pause()
                                }
                                if (hasRealAudio) {
                                    if (next) mediaPlayerRef?.start() else mediaPlayerRef?.pause()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (hasRealVideo && playbackUri != null) {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        setVideoURI(playbackUri)
                                        setOnPreparedListener { mp ->
                                            mp.isLooping = true
                                            val vol = if (isMuted) 0f else 1f
                                            mp.setVolume(vol, vol)
                                            durationMs = mp.duration.coerceAtLeast(1000)
                                            if (isPlaying) start()
                                        }
                                        videoViewRef = this
                                    }
                                },
                                update = { vv ->
                                    videoViewRef = vv
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            // High-polish visual preview (for demo Reels or Audio MP3)
                            Image(
                                painter = painterResource(Formatters.resolveThumbnailDrawable(reel.thumbnailResName)),
                                contentDescription = reel.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0f to Color.Black.copy(alpha = 0.25f),
                                            0.5f to Color.Black.copy(alpha = 0.15f),
                                            1f to Color.Black.copy(alpha = 0.85f)
                                        )
                                    )
                            )

                            if (format.isAudio) {
                                AudioVisualizerOverlay(isPlaying = isPlaying, isMuted = isMuted)
                            }
                        }

                        // Center Play/Pause pill when paused
                        if (!isPlaying) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f)),
                                modifier = Modifier.size(68.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Play",
                                        tint = Color.White,
                                        modifier = Modifier.size(38.dp)
                                    )
                                }
                            }
                        }

                        // Caption & creator overlay inside player
                        if (!isFullscreen) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            ) {
                                if (reel.categoryTag != "Uncategorized") {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = AiCyan.copy(alpha = 0.22f),
                                        border = BorderStroke(1.dp, AiCyan.copy(alpha = 0.5f))
                                    ) {
                                        Text(
                                            text = reel.categoryTag,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = AiCyan,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                }
                                Text(
                                    text = reel.caption,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.92f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Bottom Playback Controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    val displayedFraction = if (sliderDragPos >= 0f) {
                        sliderDragPos
                    } else {
                        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    }

                    Slider(
                        value = displayedFraction,
                        onValueChange = { sliderDragPos = it },
                        onValueChangeFinished = {
                            if (sliderDragPos >= 0f) {
                                val targetMs = (sliderDragPos * durationMs).toInt()
                                positionMs = targetMs
                                if (hasRealVideo) videoViewRef?.seekTo(targetMs)
                                if (hasRealAudio) mediaPlayerRef?.seekTo(targetMs)
                                sliderDragPos = -1f
                            }
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = BrandOrange,
                            activeTrackColor = BrandMagenta,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("player_seek_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = Formatters.formatDuration((displayedFraction * durationMs / 1000f).toInt()),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                        Text(
                            text = Formatters.formatDuration(durationMs / 1000),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Play/Pause button
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = CircleShape,
                                color = BrandMagenta,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        val next = !isPlaying
                                        isPlaying = next
                                        if (hasRealVideo) {
                                            if (next) videoViewRef?.start() else videoViewRef?.pause()
                                        }
                                        if (hasRealAudio) {
                                            if (next) mediaPlayerRef?.start() else mediaPlayerRef?.pause()
                                        }
                                    }
                                    .testTag("player_play_pause_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                        tint = Color.White,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            IconButton(
                                onClick = { isMuted = !isMuted },
                                modifier = Modifier.testTag("player_mute_button")
                            ) {
                                Icon(
                                    imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = if (isMuted) "Unmute" else "Mute",
                                    tint = Color.White
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onToggleFavorite,
                                modifier = Modifier.testTag("player_favorite_button")
                            ) {
                                Icon(
                                    imageVector = if (reel.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (reel.isFavorite) "Remove favorite" else "Add favorite",
                                    tint = if (reel.isFavorite) BrandMagenta else Color.White
                                )
                            }
                            IconButton(
                                onClick = onShare,
                                modifier = Modifier.testTag("player_share_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = "Share Reel",
                                    tint = Color.White
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = AiCyan.copy(alpha = 0.2f),
                                border = BorderStroke(1.dp, AiCyan.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        onDismiss()
                                        onAnalyzeWithAi()
                                    }
                                    .testTag("player_ai_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = AiCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "AI",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = AiCyan
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioVisualizerOverlay(
    isPlaying: Boolean,
    isMuted: Boolean
) {
    val transition = rememberInfiniteTransition(label = "eq_wave")
    val bars = listOf(0.35f, 0.72f, 0.52f, 0.9f, 0.45f, 0.8f, 0.6f, 0.4f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.padding(24.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, AiCyan.copy(alpha = 0.5f)),
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "Audio Reel",
                    tint = AiCyan,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(48.dp)
        ) {
            bars.forEachIndexed { idx, base ->
                val animatedHeight by transition.animateFloat(
                    initialValue = 0.25f,
                    targetValue = base,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 360 + idx * 65, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "bar_$idx"
                )
                val heightFraction = if (isPlaying && !isMuted) animatedHeight else 0.18f
                Box(
                    modifier = Modifier
                        .width(6.dp)
                        .height((42 * heightFraction).dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (idx % 2 == 0) BrandMagenta else AiCyan
                        )
                )
            }
        }
    }
}
