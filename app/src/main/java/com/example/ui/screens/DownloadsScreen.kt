package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.SavedReelEntity
import com.example.domain.DownloadFormat
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ReelThumbnail
import com.example.ui.theme.AppTheme
import com.example.ui.theme.BrandMagenta
import com.example.util.Formatters

@Composable
fun DownloadsScreen(
    reels: List<SavedReelEntity>,
    searchQuery: String,
    selectedFilter: String,
    isGridView: Boolean,
    onSearchChanged: (String) -> Unit,
    onFilterSelected: (String) -> Unit,
    onToggleViewMode: () -> Unit,
    onPlayReel: (SavedReelEntity) -> Unit,
    onToggleFavorite: (SavedReelEntity) -> Unit,
    onRenameReel: (Long, String) -> Unit,
    onDeleteReel: (SavedReelEntity) -> Unit,
    onAnalyzeWithAi: (SavedReelEntity) -> Unit,
    onSaveToGallery: (SavedReelEntity) -> Unit,
    onCopyCaption: (String) -> Unit,
    onGoHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var renameTarget by remember { mutableStateOf<SavedReelEntity?>(null) }
    var renameText by remember { mutableStateOf("") }

    val aiTags = remember(reels) {
        reels.map { it.categoryTag }
            .filter { it.isNotBlank() && it != "Uncategorized" }
            .distinct()
            .sorted()
    }
    val filterOptions = remember(aiTags) {
        listOf("All", "Videos", "Audio", "Favorites") + aiTags
    }

    val filteredReels = remember(reels, searchQuery, selectedFilter) {
        reels.filter { reel ->
            val format = DownloadFormat.fromId(reel.formatId)
            val matchesFilter = when (selectedFilter) {
                "All" -> true
                "Videos" -> !format.isAudio
                "Audio" -> format.isAudio
                "Favorites" -> reel.isFavorite
                else -> reel.categoryTag.equals(selectedFilter, ignoreCase = true)
            }
            val q = searchQuery.trim().lowercase()
            val matchesSearch = q.isEmpty() ||
                reel.title.lowercase().contains(q) ||
                reel.creatorHandle.lowercase().contains(q) ||
                reel.caption.lowercase().contains(q) ||
                reel.categoryTag.lowercase().contains(q)
            matchesFilter && matchesSearch
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))

        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Saved Library",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${filteredReels.size} of ${reels.size} saved Reels",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                IconButton(
                    onClick = onToggleViewMode,
                    modifier = Modifier.testTag("toggle_library_view_button")
                ) {
                    Icon(
                        imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                        contentDescription = if (isGridView) "Switch to list view" else "Switch to grid view",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChanged,
            placeholder = {
                Text(
                    text = "Search caption, creator, or tag…",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onSearchChanged("") },
                        modifier = Modifier.testTag("clear_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search"
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = BrandMagenta,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("library_search_field")
        )

        Spacer(Modifier.height(10.dp))

        // Filter Chips Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            filterOptions.forEach { filter ->
                val selected = selectedFilter == filter
                FilterChip(
                    selected = selected,
                    onClick = { onFilterSelected(filter) },
                    label = { Text(filter, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier.testTag("library_filter_${filter.lowercase()}")
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (filteredReels.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                EmptyStatePanel(
                    icon = Icons.Rounded.VideoLibrary,
                    title = if (reels.isEmpty()) "No saved Reels yet" else "No matches found",
                    subtitle = if (reels.isEmpty()) {
                        "Paste a public Instagram Reel link on Home or tap a sample Reel to build your offline library."
                    } else {
                        "Try clearing your search or switching category filters."
                    },
                    actionText = if (reels.isEmpty()) "Go to Home" else "Clear Filters",
                    onAction = {
                        if (reels.isEmpty()) {
                            onGoHome()
                        } else {
                            onSearchChanged("")
                            onFilterSelected("All")
                        }
                    }
                )
            }
        } else if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filteredReels, key = { it.id }) { reel ->
                    ReelGridCard(
                        reel = reel,
                        onPlay = { onPlayReel(reel) },
                        onToggleFavorite = { onToggleFavorite(reel) },
                        onShare = { Formatters.shareReel(context, reel) },
                        onCopyCaption = { onCopyCaption(reel.caption) },
                        onRename = {
                            renameTarget = reel
                            renameText = reel.title
                        },
                        onAnalyzeWithAi = { onAnalyzeWithAi(reel) },
                        onSaveToGallery = { onSaveToGallery(reel) },
                        onDelete = { onDeleteReel(reel) }
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filteredReels, key = { it.id }) { reel ->
                    ReelListCard(
                        reel = reel,
                        onPlay = { onPlayReel(reel) },
                        onToggleFavorite = { onToggleFavorite(reel) },
                        onShare = { Formatters.shareReel(context, reel) },
                        onCopyCaption = { onCopyCaption(reel.caption) },
                        onRename = {
                            renameTarget = reel
                            renameText = reel.title
                        },
                        onAnalyzeWithAi = { onAnalyzeWithAi(reel) },
                        onSaveToGallery = { onSaveToGallery(reel) },
                        onDelete = { onDeleteReel(reel) }
                    )
                }
            }
        }
    }

    // Rename Dialog
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Reel") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    label = { Text("Display title") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_input_field")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameReel(target.id, renameText)
                        renameTarget = null
                    },
                    modifier = Modifier.testTag("rename_confirm_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ReelGridCard(
    reel: SavedReelEntity,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onCopyCaption: () -> Unit,
    onRename: () -> Unit,
    onAnalyzeWithAi: () -> Unit,
    onSaveToGallery: () -> Unit,
    onDelete: () -> Unit
) {
    val extended = AppTheme.extended
    val format = DownloadFormat.fromId(reel.formatId)
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onPlay)
            .testTag("reel_grid_card_${reel.id}")
    ) {
        Column {
            Box {
                ReelThumbnail(
                    thumbnailUrl = reel.thumbnailUrl,
                    thumbnailResName = reel.thumbnailResName,
                    contentDescription = reel.title,
                    showPlayOverlay = true,
                    durationText = Formatters.formatDuration(reel.durationSeconds),
                    badgeText = if (format.isAudio) "MP3" else if (reel.isDemo) "DEMO" else format.shortLabel.substringBefore(" "),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 3.7f)
                )
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.48f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                ) {
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.testTag("favorite_button_${reel.id}")
                    ) {
                        Icon(
                            imageVector = if (reel.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = if (reel.isFavorite) "Remove favorite" else "Favorite",
                            tint = if (reel.isFavorite) BrandMagenta else Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = reel.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = reel.creatorHandle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (reel.categoryTag != "Uncategorized") {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = "#${reel.categoryTag}",
                        style = MaterialTheme.typography.labelSmall,
                        color = extended.aiAccent,
                        maxLines = 1
                    )
                }

                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (!reel.galleryUri.isNullOrBlank()) {
                            "Gallery • ${Formatters.formatBytes(reel.fileSizeBytes)}"
                        } else {
                            Formatters.formatBytes(reel.fileSizeBytes)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (!reel.galleryUri.isNullOrBlank()) extended.success else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.testTag("reel_menu_button_${reel.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More actions",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        ReelActionsMenu(
                            expanded = menuExpanded,
                            showSaveToGallery = reel.galleryUri.isNullOrBlank() && !reel.localFilePath.isNullOrBlank(),
                            onDismiss = { menuExpanded = false },
                            onPlay = onPlay,
                            onAnalyzeWithAi = onAnalyzeWithAi,
                            onSaveToGallery = onSaveToGallery,
                            onShare = onShare,
                            onCopyCaption = onCopyCaption,
                            onRename = onRename,
                            onDelete = onDelete
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReelListCard(
    reel: SavedReelEntity,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onCopyCaption: () -> Unit,
    onRename: () -> Unit,
    onAnalyzeWithAi: () -> Unit,
    onSaveToGallery: () -> Unit,
    onDelete: () -> Unit
) {
    val extended = AppTheme.extended
    val format = DownloadFormat.fromId(reel.formatId)
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onPlay)
            .testTag("reel_list_card_${reel.id}")
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ReelThumbnail(
                thumbnailUrl = reel.thumbnailUrl,
                thumbnailResName = reel.thumbnailResName,
                contentDescription = reel.title,
                showPlayOverlay = true,
                durationText = Formatters.formatDuration(reel.durationSeconds),
                modifier = Modifier
                    .width(74.dp)
                    .aspectRatio(3f / 4f)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = reel.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${reel.creatorHandle} • ${format.shortLabel} • ${Formatters.formatBytes(reel.fileSizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = reel.caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (reel.categoryTag != "Uncategorized") {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = reel.categoryTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = extended.aiAccent
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (reel.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (reel.isFavorite) "Remove favorite" else "Favorite",
                        tint = if (reel.isFavorite) BrandMagenta else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "More actions",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    ReelActionsMenu(
                        expanded = menuExpanded,
                        showSaveToGallery = reel.galleryUri.isNullOrBlank() && !reel.localFilePath.isNullOrBlank(),
                        onDismiss = { menuExpanded = false },
                        onPlay = onPlay,
                        onAnalyzeWithAi = onAnalyzeWithAi,
                        onSaveToGallery = onSaveToGallery,
                        onShare = onShare,
                        onCopyCaption = onCopyCaption,
                        onRename = onRename,
                        onDelete = onDelete
                    )
                }
            }
        }
    }
}

@Composable
private fun ReelActionsMenu(
    expanded: Boolean,
    showSaveToGallery: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onAnalyzeWithAi: () -> Unit,
    onSaveToGallery: () -> Unit,
    onShare: () -> Unit,
    onCopyCaption: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Play Reel") },
            leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
            onClick = { onDismiss(); onPlay() }
        )
        if (showSaveToGallery) {
            DropdownMenuItem(
                text = { Text("Save to Gallery") },
                leadingIcon = { Icon(Icons.Rounded.VideoLibrary, null, tint = AppTheme.extended.success) },
                onClick = { onDismiss(); onSaveToGallery() }
            )
        }
        DropdownMenuItem(
            text = { Text("Analyze with AI") },
            leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, tint = AppTheme.extended.aiAccent) },
            onClick = { onDismiss(); onAnalyzeWithAi() }
        )
        DropdownMenuItem(
            text = { Text("Share") },
            leadingIcon = { Icon(Icons.Rounded.Share, null) },
            onClick = { onDismiss(); onShare() }
        )
        DropdownMenuItem(
            text = { Text("Copy Caption") },
            leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
            onClick = { onDismiss(); onCopyCaption() }
        )
        DropdownMenuItem(
            text = { Text("Rename") },
            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
            onClick = { onDismiss(); onRename() }
        )
        DropdownMenuItem(
            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
            onClick = { onDismiss(); onDelete() }
        )
    }
}
