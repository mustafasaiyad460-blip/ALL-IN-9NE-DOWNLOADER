package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AiNoteEntity
import com.example.data.local.SavedReelEntity
import com.example.domain.AiResultState
import com.example.domain.AiToolType
import com.example.domain.SUPPORTED_LANGUAGES
import com.example.domain.WebSearchState
import com.example.ui.components.AiModelBadge
import com.example.ui.components.GradientActionButton
import com.example.ui.components.ReelThumbnail
import com.example.ui.components.SectionHeader
import com.example.ui.theme.AiGradientBrush
import com.example.ui.theme.AppTheme
import com.example.ui.theme.BrandMagenta
import com.example.util.Formatters

@Composable
fun AiToolsScreen(
    hasGeminiKey: Boolean,
    savedReels: List<SavedReelEntity>,
    recentNotes: List<AiNoteEntity>,
    selectedTool: AiToolType,
    webSearchQuery: String,
    webSearchState: WebSearchState,
    selectedReelId: Long?,
    customText: String,
    selectedLanguage: String,
    aiResultState: AiResultState,
    onSelectTool: (AiToolType) -> Unit,
    onWebSearchQueryChanged: (String) -> Unit,
    onRunWebSearch: (String?) -> Unit,
    onUseSearchLink: (String) -> Unit,
    onSelectReel: (Long?) -> Unit,
    onCustomTextChanged: (String) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onRunTool: () -> Unit,
    onCopyText: (String) -> Unit,
    onDeleteNote: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = AppTheme.extended
    val context = LocalContext.current
    val selectedReel = savedReels.firstOrNull { it.id == selectedReelId }
    val searchSuggestions = listOf(
        "Sample HD mp4 video public domain",
        "Viral cooking reels ideas",
        "Tech desk setup Instagram reels",
        "Relaxing nature 4K video mp4"
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header + Model Badge
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI Tools & Search",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Gemini 3.5 Flash-Lite • Live Web Search",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AiModelBadge(hasKey = hasGeminiKey)
            }
        }

        // Missing API Key Banner
        if (!hasGeminiKey) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = extended.warningContainer,
                    border = BorderStroke(1.dp, extended.warning.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = extended.warning,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Gemini API Key Needed",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Add GEMINI_API_KEY in AI Studio Secrets or paste your key in Settings to search the web & analyze Reels.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("ai_open_settings_button")
                        ) {
                            Text("Settings", color = extended.warning, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Tool Selector Cards
        item {
            Column {
                SectionHeader(
                    title = "Choose an AI Tool",
                    subtitle = "Search the live web or analyze saved Reels"
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AiToolType.entries.forEach { tool ->
                        AiToolChipCard(
                            tool = tool,
                            selected = selectedTool == tool,
                            onClick = { onSelectTool(tool) }
                        )
                    }
                }
            }
        }

        if (selectedTool == AiToolType.WEB_SEARCH) {
            // Live Gemini Web Video Search Panel
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, extended.aiAccent.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = null,
                                tint = extended.aiAccent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Gemini Web Video Search",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Search public HD videos & Instagram Reels with Google Search grounding, then send links straight to the downloader.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))

                        OutlinedTextField(
                            value = webSearchQuery,
                            onValueChange = onWebSearchQueryChanged,
                            placeholder = { Text("Search e.g. 4K ocean video mp4 or cooking reels…") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, null, tint = extended.aiAccent)
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onRunWebSearch(null) }),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = extended.aiAccent,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("web_search_input_field")
                        )

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            searchSuggestions.forEach { hint ->
                                FilterChip(
                                    selected = false,
                                    onClick = { onRunWebSearch(hint) },
                                    label = { Text(hint, maxLines = 1) }
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        GradientActionButton(
                            text = "Search Web with Gemini",
                            icon = Icons.Rounded.Search,
                            brush = AiGradientBrush,
                            isLoading = webSearchState is WebSearchState.Loading,
                            onClick = { onRunWebSearch(null) },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "run_web_search_button"
                        )
                    }
                }
            }

            when (webSearchState) {
                is WebSearchState.Success -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, extended.aiAccent.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("web_search_result_card")
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Results for \"${webSearchState.query}\"",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = extended.aiAccent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "gemini-3.5-flash-lite + Google Search • ${webSearchState.latencyMs}ms",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { onCopyText(webSearchState.summary) }) {
                                        Icon(Icons.Rounded.ContentCopy, "Copy summary", tint = extended.aiAccent)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = webSearchState.summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    if (webSearchState.sources.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "Found Web Links",
                                subtitle = "${webSearchState.sources.size} verified sources"
                            )
                        }
                        items(webSearchState.sources, key = { it.url }) { source ->
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(
                                        text = source.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = source.url,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (source.isDirectMedia || source.isInstagramReel) {
                                            OutlinedButton(
                                                onClick = { onUseSearchLink(source.url) },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("use_search_link_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Download,
                                                    contentDescription = null,
                                                    tint = BrandMagenta,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = if (source.isDirectMedia) "Download HD" else "Send to Home",
                                                    color = BrandMagenta
                                                )
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = { Formatters.openUrlInBrowser(context, source.url) },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Open")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                is WebSearchState.Error -> {
                    item {
                        ErrorPanel(
                            title = "Web Search Error",
                            message = webSearchState.message,
                            needsApiKey = webSearchState.needsApiKey,
                            onOpenSettings = onOpenSettings
                        )
                    }
                }
                else -> Unit
            }
        } else {
            // Existing Saved Reel Analyzer Tools
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Select Source Reel",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(8.dp))

                        if (savedReels.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                savedReels.take(12).forEach { reel ->
                                    val picked = reel.id == selectedReelId
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (picked) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        border = BorderStroke(
                                            width = if (picked) 1.5.dp else 1.dp,
                                            color = if (picked) extended.aiAccent else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .width(156.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable { onSelectReel(if (picked) null else reel.id) }
                                            .testTag("ai_select_reel_${reel.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            ReelThumbnail(
                                                thumbnailUrl = reel.thumbnailUrl,
                                                thumbnailResName = reel.thumbnailResName,
                                                contentDescription = reel.title,
                                                modifier = Modifier.size(38.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = reel.title,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        } else {
                            Text(
                                text = "No saved Reels yet — paste any caption or script below to test.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                        }

                        OutlinedTextField(
                            value = customText,
                            onValueChange = onCustomTextChanged,
                            label = {
                                Text(
                                    if (selectedReel != null) {
                                        "Override caption / transcript (optional)"
                                    } else {
                                        "Paste Reel caption or spoken script"
                                    }
                                )
                            },
                            placeholder = {
                                Text(
                                    text = selectedReel?.caption ?: "Paste text here…",
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            minLines = 3,
                            maxLines = 6,
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = extended.aiAccent,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_input_text_field")
                        )

                        AnimatedVisibility(visible = selectedTool == AiToolType.TRANSLATOR) {
                            Column {
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = "Translate To",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SUPPORTED_LANGUAGES.forEach { lang ->
                                        FilterChip(
                                            selected = selectedLanguage == lang,
                                            onClick = { onSelectLanguage(lang) },
                                            label = { Text(lang) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                selectedLabelColor = extended.aiAccent
                                            ),
                                            modifier = Modifier.testTag("ai_lang_${lang.lowercase()}")
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        GradientActionButton(
                            text = "Run ${selectedTool.shortTitle}",
                            icon = Icons.Rounded.AutoAwesome,
                            brush = AiGradientBrush,
                            isLoading = aiResultState is AiResultState.Loading,
                            onClick = onRunTool,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "ai_run_button"
                        )
                    }
                }
            }

            when (aiResultState) {
                is AiResultState.Success -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, extended.aiAccent.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_result_card")
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = aiResultState.tool.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = extended.aiAccent
                                        )
                                        val meta = buildString {
                                            append("gemini-3.5-flash-lite • ${aiResultState.latencyMs}ms")
                                            aiResultState.detectedCategory?.let { append(" • Folder: $it") }
                                            aiResultState.targetLanguage?.let { append(" • $it") }
                                        }
                                        Text(
                                            text = meta,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { onCopyText(aiResultState.output) },
                                        modifier = Modifier.testTag("ai_copy_result_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = "Copy AI result",
                                            tint = extended.aiAccent
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = aiResultState.output,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
                is AiResultState.Error -> {
                    item {
                        ErrorPanel(
                            title = "${aiResultState.tool.title} Failed",
                            message = aiResultState.message,
                            needsApiKey = aiResultState.needsApiKey,
                            onOpenSettings = onOpenSettings
                        )
                    }
                }
                else -> Unit
            }
        }

        // Saved AI History
        if (recentNotes.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Saved AI Notes",
                    subtitle = "${recentNotes.size} saved locally"
                )
            }
            items(recentNotes, key = { it.id }) { note ->
                val tool = AiToolType.fromId(note.toolId)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${tool.title} • ${note.reelTitle}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append(Formatters.formatTimestamp(note.createdAt))
                                        if (!note.extraMeta.isNullOrBlank()) append(" • ${note.extraMeta}")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extended.aiAccent
                                )
                            }
                            IconButton(onClick = { onCopyText(note.resultText) }) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy note",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(onClick = { onDeleteNote(note.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete note",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = note.resultText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun ErrorPanel(
    title: String,
    message: String,
    needsApiKey: Boolean,
    onOpenSettings: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            if (needsApiKey) {
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onOpenSettings) {
                    Text("Open API Key Settings")
                }
            }
        }
    }
}

@Composable
private fun AiToolChipCard(
    tool: AiToolType,
    selected: Boolean,
    onClick: () -> Unit
) {
    val extended = AppTheme.extended
    val icon: ImageVector = when (tool) {
        AiToolType.WEB_SEARCH -> Icons.Rounded.Search
        AiToolType.SUMMARIZER -> Icons.AutoMirrored.Rounded.FormatListBulleted
        AiToolType.COPY_GENERATOR -> Icons.Rounded.Tag
        AiToolType.SCRIPT_EXTRACTOR -> Icons.Rounded.FormatQuote
        AiToolType.AUTO_CATEGORIZER -> Icons.Rounded.Category
        AiToolType.TRANSLATOR -> Icons.Rounded.Translate
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) extended.aiAccent else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("ai_tool_card_${tool.id}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) extended.aiAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = tool.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = tool.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
