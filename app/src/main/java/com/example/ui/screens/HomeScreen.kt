package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.SavedReelEntity
import com.example.domain.AppSettings
import com.example.domain.DownloadFormat
import com.example.domain.DownloadStatus
import com.example.domain.DownloadTask
import com.example.domain.MediaFetchState
import com.example.domain.ReelMetadata
import com.example.domain.UrlValidationResult
import com.example.ui.components.GradientActionButton
import com.example.ui.components.ReelThumbnail
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.AppTheme
import com.example.ui.theme.BrandMagenta
import com.example.ui.theme.BrandOrange
import com.example.ui.theme.HeroGlowBrushDark
import com.example.ui.theme.HeroGlowBrushLight
import com.example.ui.theme.ReelHorizontalBrush
import com.example.util.Formatters

@Composable
fun HomeScreen(
    urlInput: String,
    validation: UrlValidationResult?,
    selectedFormat: DownloadFormat,
    fetchState: MediaFetchState,
    downloadTasks: List<DownloadTask>,
    demoReels: List<ReelMetadata>,
    settings: AppSettings,
    savedCount: Int,
    duplicateCandidate: Pair<ReelMetadata, SavedReelEntity>?,
    onUrlChanged: (String) -> Unit,
    onPasteClick: () -> Unit,
    onClearClick: () -> Unit,
    onFetchPreview: () -> Unit,
    onSelectSampleReel: (ReelMetadata) -> Unit,
    onSelectFormat: (DownloadFormat) -> Unit,
    onDownloadClick: (ReelMetadata) -> Unit,
    onRetryFetch: () -> Unit,
    onToggleAutoDownload: (Boolean) -> Unit,
    onOpenWebExtractor: (String?) -> Unit,
    onOpenBackendSettings: () -> Unit,
    onCancelTask: (String) -> Unit,
    onRetryTask: (String) -> Unit,
    onRemoveTask: (String) -> Unit,
    onClearFinishedTasks: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenAiWebSearch: () -> Unit,
    onConfirmDuplicate: () -> Unit,
    onViewExistingDuplicate: () -> Unit,
    onDismissDuplicate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = AppTheme.extended
    val heroBrush = if (extended.isDark) HeroGlowBrushDark else HeroGlowBrushLight
    val activeQueueCount = downloadTasks.count {
        it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Atmospheric Brand Header
        item {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(heroBrush)
                        .padding(18.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.app_icon_fg),
                                    contentDescription = "All in One Download logo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(13.dp))
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "All in One",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Reels, Posts, Stories & YT",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            StatusPillBadge(
                                text = when {
                                    settings.demoModeEnabled -> "Demo"
                                    settings.backendBaseUrl.isNotBlank() -> "API Ready"
                                    else -> "Auto Live"
                                },
                                color = if (settings.demoModeEnabled) extended.warning else extended.success,
                                containerColor = if (settings.demoModeEnabled) {
                                    extended.warningContainer
                                } else {
                                    extended.successContainer
                                }
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            QuickStatChip(
                                label = "Saved",
                                value = savedCount.toString(),
                                onClick = onOpenDownloads
                            )
                            QuickStatChip(
                                label = "Queue",
                                value = activeQueueCount.toString(),
                                onClick = {}
                            )
                            QuickStatChip(
                                label = "Default",
                                value = selectedFormat.shortLabel,
                                onClick = {}
                            )
                        }
                    }
                }
            }
        }

        // Large URL Paste Card
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Paste Reel, Post or Story Link",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Just paste — downloads automatically to Downloads & Gallery",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = onUrlChanged,
                        placeholder = {
                            Text(
                                text = "Instagram or YouTube link / .mp4",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Link,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        trailingIcon = {
                            if (urlInput.isNotEmpty()) {
                                IconButton(
                                    onClick = onClearClick,
                                    modifier = Modifier.testTag("clear_url_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear URL",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onFetchPreview() }),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = BrandMagenta,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("url_input_field")
                    )

                    // URL cleanup / validation feedback
                    AnimatedVisibility(
                        visible = validation != null,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        validation?.let { result ->
                            Spacer(Modifier.height(8.dp))
                            if (result.isValid) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(extended.successContainer)
                                        .padding(horizontal = 10.dp, vertical = 7.dp)
                                ) {
                                    Icon(
                                        imageVector = if (result.removedParams.isNotEmpty()) {
                                            Icons.Rounded.CleaningServices
                                        } else {
                                            Icons.Rounded.CheckCircle
                                        },
                                        contentDescription = null,
                                        tint = extended.success,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        text = when {
                                            result.isDirectMedia -> "Direct HD media ready • Auto-saves to Gallery"
                                            result.contentKind == "youtube_short" ->
                                                "Valid YouTube Short • ID ${result.shortcode}"
                                            result.contentKind == "youtube_video" ->
                                                "Valid YouTube Video • ID ${result.shortcode}"
                                            result.contentKind == "story" ->
                                                "Valid Story${result.storyUsername?.let { " • @$it" } ?: ""}"
                                            result.contentKind == "post" ->
                                                "Valid Post • ID ${result.shortcode}"
                                            result.isWebPage -> "Public page ready • Extracting automatically"
                                            result.removedParams.isNotEmpty() ->
                                                "Valid Reel • Cleaned tracking params"
                                            else -> "Valid Reel • ID ${result.shortcode}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extended.success,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.errorContainer)
                                        .padding(horizontal = 10.dp, vertical = 7.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        text = result.errorMessage ?: "Invalid URL",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        maxLines = 2
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPasteClick,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .height(52.dp)
                                .testTag("paste_url_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Paste")
                        }
                        GradientActionButton(
                            text = "Fetch Preview",
                            icon = Icons.Rounded.Search,
                            isLoading = fetchState is MediaFetchState.Loading,
                            onClick = onFetchPreview,
                            modifier = Modifier.weight(1f),
                            testTag = "fetch_preview_button"
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-download on paste",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Saves Reels, Posts, Stories & YouTube automatically",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = settings.autoDownloadOnPaste,
                            onCheckedChange = onToggleAutoDownload,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = BrandMagenta,
                                checkedThumbColor = Color.White
                            ),
                            modifier = Modifier.testTag("home_auto_download_switch")
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onOpenAiWebSearch,
                            modifier = Modifier.testTag("home_gemini_web_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = extended.aiAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "AI Web Search",
                                color = extended.aiAccent,
                                maxLines = 1
                            )
                        }
                        if (validation?.isValid == true && validation.isDirectMedia.not()) {
                            TextButton(
                                onClick = { onOpenWebExtractor(validation.canonicalUrl) },
                                modifier = Modifier.testTag("home_open_sniffer_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = BrandOrange,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "Browser Extractor",
                                    color = BrandOrange,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // Show sample Reels ONLY when the user explicitly turns on Demo Mode in Settings
        if (settings.demoModeEnabled) {
            item {
                Column {
                    SectionHeader(
                        title = "Demo Preview Samples",
                        subtitle = "Demo Mode is ON — real Instagram links still fetch live"
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        demoReels.forEach { sample ->
                            SampleReelChip(
                                reel = sample,
                                selected = (fetchState as? MediaFetchState.Success)?.metadata?.shortcode == sample.shortcode,
                                onClick = { onSelectSampleReel(sample) }
                            )
                        }
                    }
                }
            }
        }

        // Fetch Error Banner
        if (fetchState is MediaFetchState.Error) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = fetchState.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = fetchState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(Modifier.height(10.dp))
                        if (fetchState.canOpenWebExtractor) {
                            GradientActionButton(
                                text = "Open Browser Extractor",
                                icon = Icons.Rounded.Search,
                                brush = ReelHorizontalBrush,
                                onClick = { onOpenWebExtractor(fetchState.targetUrl ?: urlInput) },
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "error_open_web_extractor_button"
                            )
                            Spacer(Modifier.height(6.dp))
                        } else if (fetchState.message.contains("backend", ignoreCase = true) ||
                            fetchState.title.contains("backend", ignoreCase = true)
                        ) {
                            GradientActionButton(
                                text = "Open Backend Proxy Settings",
                                brush = ReelHorizontalBrush,
                                onClick = onOpenBackendSettings,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "error_open_backend_settings_button"
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = onRetryFetch,
                                modifier = Modifier.testTag("retry_fetch_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Retry")
                            }
                            TextButton(
                                onClick = onOpenBackendSettings,
                                modifier = Modifier.testTag("open_backend_settings_button")
                            ) {
                                Text("Backend Proxy Settings")
                            }
                        }
                    }
                }
            }
        }

        // Media Preview Card + Format Selector
        if (fetchState is MediaFetchState.Success) {
            item {
                MediaPreviewCard(
                    metadata = fetchState.metadata,
                    selectedFormat = selectedFormat,
                    onSelectFormat = onSelectFormat,
                    onDownloadClick = { onDownloadClick(fetchState.metadata) }
                )
            }
        }

        // Active & Recent Download Queue
        if (downloadTasks.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Download Queue",
                    subtitle = "$activeQueueCount active • ${downloadTasks.size} total",
                    trailing = {
                        if (downloadTasks.any {
                                it.status == DownloadStatus.COMPLETED ||
                                    it.status == DownloadStatus.CANCELLED ||
                                    it.status == DownloadStatus.FAILED
                            }
                        ) {
                            TextButton(
                                onClick = onClearFinishedTasks,
                                modifier = Modifier.testTag("clear_finished_queue_button")
                            ) {
                                Text("Clear done")
                            }
                        }
                    }
                )
            }

            items(downloadTasks, key = { it.id }) { task ->
                DownloadQueueItemCard(
                    task = task,
                    onCancel = { onCancelTask(task.id) },
                    onRetry = { onRetryTask(task.id) },
                    onRemove = { onRemoveTask(task.id) },
                    onOpenLibrary = onOpenDownloads,
                    onOpenBackendSettings = onOpenBackendSettings
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    // Duplicate Link Detection Dialog
    if (duplicateCandidate != null) {
        val (candidate, _) = duplicateCandidate
        AlertDialog(
            onDismissRequest = onDismissDuplicate,
            title = { Text("Already in Library") },
            text = {
                Text(
                    "\"${candidate.title}\" (${candidate.creatorHandle}) is already saved in your Downloads. Download another copy or view the existing item?"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = onConfirmDuplicate,
                    modifier = Modifier.testTag("duplicate_download_again_button")
                ) {
                    Text("Download Again")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onViewExistingDuplicate,
                    modifier = Modifier.testTag("duplicate_view_existing_button")
                ) {
                    Text("View Existing")
                }
            }
        )
    }
}

@Composable
private fun QuickStatChip(
    label: String,
    value: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun SampleReelChip(
    reel: ReelMetadata,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) BrandMagenta else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .width(176.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("sample_reel_${reel.shortcode}")
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ReelThumbnail(
                thumbnailUrl = reel.thumbnailUrl,
                thumbnailResName = reel.thumbnailResName,
                contentDescription = reel.title,
                modifier = Modifier
                    .size(48.dp)
                    .aspectRatio(1f)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = reel.suggestedCategory ?: "Reel",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) BrandMagenta else MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
                Text(
                    text = reel.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MediaPreviewCard(
    metadata: ReelMetadata,
    selectedFormat: DownloadFormat,
    onSelectFormat: (DownloadFormat) -> Unit,
    onDownloadClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("media_preview_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            val availableFormats = metadata.availableFormats()
            val effectiveSelected = when {
                metadata.isImagePost -> DownloadFormat.IMAGE_JPG
                selectedFormat in availableFormats -> selectedFormat
                else -> availableFormats.firstOrNull { !it.isAudio } ?: availableFormats.first()
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                ReelThumbnail(
                    thumbnailUrl = metadata.thumbnailUrl,
                    thumbnailResName = metadata.thumbnailResName,
                    contentDescription = metadata.title,
                    showPlayOverlay = true,
                    durationText = Formatters.formatDuration(metadata.durationSeconds),
                    badgeText = if (metadata.isDemo) "PREVIEW" else "READY",
                    modifier = Modifier
                        .width(110.dp)
                        .aspectRatio(3f / 4f)
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = metadata.creatorHandle,
                        style = MaterialTheme.typography.labelMedium,
                        color = BrandOrange,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = metadata.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = metadata.caption,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Est. ${Formatters.formatBytes(metadata.estimatedSizeBytes(effectiveSelected))} • ${Formatters.formatDuration(metadata.durationSeconds)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "Format & Quality",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                availableFormats.chunked(3).forEach { rowFormats ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowFormats.forEach { format ->
                            val isSelected = effectiveSelected == format
                            val option = metadata.optionFor(format)
                            val sizeText = Formatters.formatBytes(metadata.estimatedSizeBytes(format))
                            val subLabel = if (option?.containerExt.equals("webm", true)) {
                                "${sizeText.substringBefore(".").substringBefore(" ")}MB WebM"
                            } else {
                                sizeText
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) BrandMagenta else MaterialTheme.colorScheme.outline
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSelectFormat(format) }
                                    .testTag("format_pill_${format.id}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = when {
                                            format.isAudio -> Icons.Rounded.MusicNote
                                            format.isImage -> Icons.Rounded.Image
                                            else -> Icons.Rounded.Videocam
                                        },
                                        contentDescription = null,
                                        tint = if (isSelected) BrandMagenta else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = format.shortLabel,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = subLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        // Pad final row with empty weighted spaces so pills stay uniformly sized
                        repeat(3 - rowFormats.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            GradientActionButton(
                text = "Download ${effectiveSelected.shortLabel}",
                icon = Icons.Rounded.Download,
                brush = ReelHorizontalBrush,
                onClick = onDownloadClick,
                modifier = Modifier.fillMaxWidth(),
                testTag = "download_now_button"
            )
        }
    }
}

@Composable
private fun DownloadQueueItemCard(
    task: DownloadTask,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenBackendSettings: () -> Unit = {}
) {
    val extended = AppTheme.extended
    val statusColor = when (task.status) {
        DownloadStatus.DOWNLOADING -> BrandOrange
        DownloadStatus.QUEUED -> extended.aiAccent
        DownloadStatus.COMPLETED -> extended.success
        DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
        DownloadStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusLabel = when {
        task.status == DownloadStatus.DOWNLOADING && (task.isPreparing || task.bytesDownloaded <= 0L) -> "…"
        task.status == DownloadStatus.DOWNLOADING && task.hasRealContentLength ->
            "${(task.progress * 100).toInt().coerceIn(0, 100)}%"
        task.status == DownloadStatus.DOWNLOADING -> Formatters.formatBytes(task.bytesDownloaded)
        task.status == DownloadStatus.QUEUED -> "Queued"
        task.status == DownloadStatus.COMPLETED -> "Saved"
        task.status == DownloadStatus.FAILED -> "Failed"
        else -> "Cancelled"
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = task.status == DownloadStatus.COMPLETED) { onOpenLibrary() }
            .testTag("queue_item_${task.metadata.shortcode}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ReelThumbnail(
                    thumbnailUrl = task.metadata.thumbnailUrl,
                    thumbnailResName = task.metadata.thumbnailResName,
                    contentDescription = task.metadata.title,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.metadata.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            task.status == DownloadStatus.DOWNLOADING && (task.isPreparing || task.bytesDownloaded <= 0L) ->
                                "${task.format.shortLabel} • Preparing download…"
                            task.status == DownloadStatus.DOWNLOADING && task.hasRealContentLength ->
                                "${task.format.shortLabel} • ${Formatters.formatSpeed(task.speedBytesPerSec)} • ${Formatters.formatBytes(task.bytesDownloaded)} / ${Formatters.formatBytes(task.totalBytes)}"
                            task.status == DownloadStatus.DOWNLOADING ->
                                "${task.format.shortLabel} • ${Formatters.formatSpeed(task.speedBytesPerSec)} • ${Formatters.formatBytes(task.bytesDownloaded)}"
                            task.status == DownloadStatus.FAILED -> task.errorMessage ?: "Download failed"
                            task.status == DownloadStatus.COMPLETED ->
                                if (task.savedToGallery) {
                                    "${task.format.shortLabel} • Saved to Gallery!"
                                } else {
                                    "${task.format.shortLabel} • ${Formatters.formatBytes(task.totalBytes)} • Tap to open"
                                }
                            else -> "${task.format.shortLabel} • Waiting in queue"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (task.status == DownloadStatus.FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = if (task.status == DownloadStatus.FAILED) 4 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(4.dp))
                when (task.status) {
                    DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("queue_cancel_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel download",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> {
                        IconButton(
                            onClick = onRetry,
                            modifier = Modifier.testTag("queue_retry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Retry download",
                                tint = BrandOrange
                            )
                        }
                    }
                    DownloadStatus.COMPLETED -> {
                        IconButton(
                            onClick = onRemove,
                            modifier = Modifier.testTag("queue_remove_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Dismiss completed item",
                                tint = extended.success
                            )
                        }
                    }
                }
            }

            if (task.status == DownloadStatus.DOWNLOADING || task.status == DownloadStatus.QUEUED) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when {
                        task.status == DownloadStatus.DOWNLOADING && task.hasRealContentLength && !task.isPreparing -> {
                            LinearProgressIndicator(
                                progress = { task.progress.coerceIn(0f, 1f) },
                                color = BrandMagenta,
                                trackColor = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(50))
                            )
                        }
                        task.status == DownloadStatus.DOWNLOADING && !task.isPreparing && task.bytesDownloaded > 0L -> {
                            // Real streaming without Content-Length header — show indeterminate bar, never a fake %
                            LinearProgressIndicator(
                                color = BrandMagenta,
                                trackColor = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(50))
                            )
                        }
                        else -> {
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = statusColor
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (task.status == DownloadStatus.QUEUED) "Waiting in queue…" else "Preparing download…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor
                    )
                }
            }

            if (task.status == DownloadStatus.FAILED &&
                (task.errorMessage.orEmpty().contains("403", ignoreCase = true) ||
                    task.errorMessage.orEmpty().contains("backend", ignoreCase = true) ||
                    task.errorMessage.orEmpty().contains("proxy", ignoreCase = true) ||
                    task.errorMessage.orEmpty().contains("settings", ignoreCase = true))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onOpenBackendSettings,
                        modifier = Modifier.testTag("queue_open_settings_button")
                    ) {
                        Text("Open Backend Proxy Settings")
                    }
                }
            }
        }
    }
}
