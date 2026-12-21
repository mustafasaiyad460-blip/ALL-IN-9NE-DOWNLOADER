package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.AppTab
import com.example.domain.DownloadStatus
import com.example.domain.ReelMetadata
import com.example.ui.MainViewModel
import com.example.ui.components.ReelPlayerDialog
import com.example.ui.components.SilentWebExtractor
import com.example.ui.components.WebViewMediaSnifferDialog
import com.example.ui.screens.AiToolsScreen
import com.example.ui.screens.ApiKeyGateScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AllInOneDownloadTheme
import com.example.ui.theme.AppTheme
import com.example.ui.theme.BrandMagenta
import com.example.util.Formatters

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleShareIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            AllInOneDownloadTheme(darkTheme = settings.isDarkMode) {
                AllInOneDownloadApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        window.decorView.post {
            viewModel.checkAutoPasteFromClipboard()
        }
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            viewModel.handleIncomingSharedText(sharedText)
        }
    }
}

@Composable
private fun AllInOneDownloadApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val savedReels by viewModel.savedReels.collectAsStateWithLifecycle()
    val recentAiNotes by viewModel.recentAiNotes.collectAsStateWithLifecycle()
    val downloadTasks by viewModel.downloadTasks.collectAsStateWithLifecycle()
    val hasGeminiKey by viewModel.hasGeminiKey.collectAsStateWithLifecycle()
    val keySource by viewModel.keySource.collectAsStateWithLifecycle()
    val maskedGeminiKey by viewModel.maskedGeminiKey.collectAsStateWithLifecycle()
    val storageSummary by viewModel.storageSummary.collectAsStateWithLifecycle()

    val urlInput by viewModel.urlInput.collectAsStateWithLifecycle()
    val validation by viewModel.validation.collectAsStateWithLifecycle()
    val selectedFormat by viewModel.selectedFormat.collectAsStateWithLifecycle()
    val fetchState by viewModel.fetchState.collectAsStateWithLifecycle()
    val duplicateCandidate by viewModel.duplicateCandidate.collectAsStateWithLifecycle()

    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedLibraryFilter by viewModel.selectedLibraryFilter.collectAsStateWithLifecycle()
    val isGridView by viewModel.isGridView.collectAsStateWithLifecycle()
    val activePlayerReel by viewModel.activePlayerReel.collectAsStateWithLifecycle()

    val selectedAiTool by viewModel.selectedAiTool.collectAsStateWithLifecycle()
    val webSearchQuery by viewModel.webSearchQuery.collectAsStateWithLifecycle()
    val webSearchState by viewModel.webSearchState.collectAsStateWithLifecycle()
    val selectedAiReelId by viewModel.selectedAiReelId.collectAsStateWithLifecycle()
    val customAiText by viewModel.customAiText.collectAsStateWithLifecycle()
    val selectedLanguage by viewModel.selectedLanguage.collectAsStateWithLifecycle()
    val aiResultState by viewModel.aiResultState.collectAsStateWithLifecycle()

    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val isVerifyingGateKey by viewModel.isVerifyingGateKey.collectAsStateWithLifecycle()
    val gateError by viewModel.gateError.collectAsStateWithLifecycle()
    val isTestingBackend by viewModel.isTestingBackend.collectAsStateWithLifecycle()
    val backendTestResult by viewModel.backendTestResult.collectAsStateWithLifecycle()
    val webExtractorUrl by viewModel.webExtractorUrl.collectAsStateWithLifecycle()
    val silentExtractUrl by viewModel.silentExtractUrl.collectAsStateWithLifecycle()

    var pendingPermissionDownload by remember { mutableStateOf<Pair<ReelMetadata, Boolean>?>(null) }

    val legacyStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingPermissionDownload
        pendingPermissionDownload = null
        if (pending != null) {
            if (granted) {
                if (pending.second) viewModel.downloadFromWebExtractor(pending.first)
                else viewModel.requestDownload(pending.first)
            } else {
                viewModel.emitMessage("Storage permission is required on Android 9 and below to save videos to Gallery.")
            }
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingPermissionDownload
        pendingPermissionDownload = null
        if (!granted) {
            viewModel.emitMessage("Notification permission denied — download progress is still visible in the app.")
        }
        if (pending != null) {
            if (pending.second) viewModel.downloadFromWebExtractor(pending.first)
            else viewModel.requestDownload(pending.first)
        }
    }

    fun startDownloadWithPermissions(metadata: ReelMetadata, fromWebExtractor: Boolean = false) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            val hasStorage = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasStorage) {
                pendingPermissionDownload = metadata to fromWebExtractor
                legacyStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotif = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasNotif) {
                pendingPermissionDownload = metadata to fromWebExtractor
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        if (fromWebExtractor) viewModel.downloadFromWebExtractor(metadata)
        else viewModel.requestDownload(metadata)
    }

    val activeQueueCount = downloadTasks.count {
        it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
    }

    // Strict gate: do not allow entering the app until a valid Gemini API key is active
    if (!hasGeminiKey) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background
        ) { gatePadding ->
            ApiKeyGateScreen(
                isVerifying = isVerifyingGateKey,
                errorMessage = gateError,
                onVerifyAndUnlock = viewModel::verifyAndUnlockWithApiKey,
                modifier = Modifier.padding(gatePadding)
            )
        }
        return
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.autoDownloadEvents.collect { metadata ->
            startDownloadWithPermissions(metadata, fromWebExtractor = false)
        }
    }

    // Back button from secondary tabs returns cleanly to Home
    BackHandler(enabled = currentTab != AppTab.HOME) {
        viewModel.selectTab(AppTab.HOME)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        modifier = Modifier.navigationBarsPadding()
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        activeQueueCount = activeQueueCount,
                                        hasGeminiKey = hasGeminiKey
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = if (tab == AppTab.AI_TOOLS) AppTheme.extended.aiAccent else BrandMagenta,
                                    selectedTextColor = if (tab == AppTab.AI_TOOLS) AppTheme.extended.aiAccent else BrandMagenta,
                                    indicatorColor = if (tab == AppTab.AI_TOOLS) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer
                                    }
                                ),
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        activeQueueCount = activeQueueCount,
                                        hasGeminiKey = hasGeminiKey
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Crossfade(
                        targetState = currentTab,
                        animationSpec = tween(durationMillis = 180),
                        label = "tab_crossfade",
                        modifier = Modifier.widthIn(max = 820.dp)
                    ) { tab ->
                        when (tab) {
                            AppTab.HOME -> HomeScreen(
                                urlInput = urlInput,
                                validation = validation,
                                selectedFormat = selectedFormat,
                                fetchState = fetchState,
                                downloadTasks = downloadTasks,
                                demoReels = viewModel.demoReels,
                                settings = settings,
                                savedCount = savedReels.size,
                                duplicateCandidate = duplicateCandidate,
                                onUrlChanged = viewModel::onUrlInputChanged,
                                onPasteClick = viewModel::pasteFromClipboard,
                                onClearClick = viewModel::clearUrlInput,
                                onFetchPreview = { viewModel.fetchPreview() },
                                onSelectSampleReel = viewModel::selectSampleReel,
                                onSelectFormat = viewModel::selectFormat,
                                onDownloadClick = { startDownloadWithPermissions(it, fromWebExtractor = false) },
                                onRetryFetch = { viewModel.fetchPreview() },
                                onToggleAutoDownload = viewModel::setAutoDownloadOnPaste,
                                onOpenWebExtractor = { viewModel.openWebExtractor(it) },
                                onOpenBackendSettings = viewModel::openBackendSettings,
                                onCancelTask = viewModel::cancelTask,
                                onRetryTask = viewModel::retryTask,
                                onRemoveTask = viewModel::removeTask,
                                onClearFinishedTasks = viewModel::clearFinishedTasks,
                                onOpenDownloads = { viewModel.selectTab(AppTab.DOWNLOADS) },
                                onOpenAiWebSearch = viewModel::openAiWebSearch,
                                onConfirmDuplicate = viewModel::confirmDuplicateDownload,
                                onViewExistingDuplicate = viewModel::viewExistingDuplicate,
                                onDismissDuplicate = viewModel::dismissDuplicateDialog
                            )

                            AppTab.DOWNLOADS -> DownloadsScreen(
                                reels = savedReels,
                                searchQuery = searchQuery,
                                selectedFilter = selectedLibraryFilter,
                                isGridView = isGridView,
                                onSearchChanged = viewModel::updateSearchQuery,
                                onFilterSelected = viewModel::selectLibraryFilter,
                                onToggleViewMode = viewModel::toggleLibraryView,
                                onPlayReel = viewModel::openPlayer,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onRenameReel = viewModel::renameReel,
                                onDeleteReel = viewModel::deleteReel,
                                onAnalyzeWithAi = viewModel::analyzeReelWithAi,
                                onSaveToGallery = viewModel::saveReelToGallery,
                                onCopyCaption = { caption ->
                                    Formatters.copyToClipboard(context, "Reel Caption", caption)
                                    viewModel.emitMessage("Caption copied to clipboard")
                                },
                                onGoHome = { viewModel.selectTab(AppTab.HOME) }
                            )

                            AppTab.AI_TOOLS -> AiToolsScreen(
                                hasGeminiKey = hasGeminiKey,
                                savedReels = savedReels,
                                recentNotes = recentAiNotes,
                                selectedTool = selectedAiTool,
                                webSearchQuery = webSearchQuery,
                                webSearchState = webSearchState,
                                selectedReelId = selectedAiReelId,
                                customText = customAiText,
                                selectedLanguage = selectedLanguage,
                                aiResultState = aiResultState,
                                onSelectTool = viewModel::selectAiTool,
                                onWebSearchQueryChanged = viewModel::updateWebSearchQuery,
                                onRunWebSearch = viewModel::runWebSearch,
                                onUseSearchLink = viewModel::sendSearchLinkToDownloader,
                                onSelectReel = viewModel::selectAiReel,
                                onCustomTextChanged = viewModel::updateCustomAiText,
                                onSelectLanguage = viewModel::selectLanguage,
                                onRunTool = viewModel::runSelectedAiTool,
                                onCopyText = { text ->
                                    Formatters.copyToClipboard(context, "Gemini AI Result", text)
                                    viewModel.emitMessage("Copied to clipboard")
                                },
                                onDeleteNote = viewModel::deleteAiNote,
                                onOpenSettings = { viewModel.selectTab(AppTab.SETTINGS) }
                            )

                            AppTab.SETTINGS -> SettingsScreen(
                                settings = settings,
                                hasGeminiKey = hasGeminiKey,
                                keySource = keySource,
                                maskedGeminiKey = maskedGeminiKey,
                                connectionState = connectionState,
                                storageSummary = storageSummary,
                                onSaveApiKey = viewModel::saveGeminiApiKey,
                                onClearApiKey = viewModel::clearGeminiApiKey,
                                onTestConnection = viewModel::testGeminiConnection,
                                onSetDarkMode = viewModel::setDarkMode,
                                onSetDefaultQuality = viewModel::setDefaultQuality,
                                onSetAutoPaste = viewModel::setAutoPasteClipboard,
                                onSetAutoDownload = viewModel::setAutoDownloadOnPaste,
                                onSetAutoSaveToGallery = viewModel::setAutoSaveToGallery,
                                onSetDemoMode = viewModel::setDemoModeEnabled,
                                onSaveBackendUrl = viewModel::saveBackendBaseUrl,
                                onTestBackendUrl = viewModel::testBackendConnection,
                                isTestingBackend = isTestingBackend,
                                backendTestResult = backendTestResult,
                                onClearCache = viewModel::clearCache,
                                onClearHistory = viewModel::clearAllHistory
                            )
                        }
                    }
                }
            }
        }
    }

    // Built-in Reel Video/Audio Player Dialog
    activePlayerReel?.let { reel ->
        ReelPlayerDialog(
            reel = reel,
            onDismiss = viewModel::closePlayer,
            onToggleFavorite = { viewModel.toggleFavorite(reel) },
            onShare = { Formatters.shareReel(context, reel) },
            onAnalyzeWithAi = { viewModel.analyzeReelWithAi(reel) }
        )
    }

    // Silent background in-app WebView extractor (no popup, runs while user stays on Home!)
    silentExtractUrl?.let { silentUrl ->
        SilentWebExtractor(
            targetUrl = silentUrl,
            onExtracted = viewModel::onSilentExtractionSuccess,
            onFailed = viewModel::onSilentExtractionFailed
        )
    }

    // Built-in Fallback WebView Media Sniffer Dialog (only when user taps or story needs sign-in)
    webExtractorUrl?.let { targetUrl ->
        WebViewMediaSnifferDialog(
            initialUrl = targetUrl,
            onDismiss = viewModel::closeWebExtractor,
            onDownloadDetected = { meta -> startDownloadWithPermissions(meta, fromWebExtractor = true) }
        )
    }
}

@Composable
private fun TabIconWithBadge(
    tab: AppTab,
    selected: Boolean,
    activeQueueCount: Int,
    hasGeminiKey: Boolean
) {
    val icon = when (tab) {
        AppTab.HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
        AppTab.DOWNLOADS -> if (selected) Icons.Rounded.DownloadForOffline else Icons.Outlined.DownloadForOffline
        AppTab.AI_TOOLS -> if (selected) Icons.Rounded.AutoAwesome else Icons.Outlined.AutoAwesome
        AppTab.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
    }

    when {
        tab == AppTab.HOME && activeQueueCount > 0 -> {
            BadgedBox(badge = { Badge { Text("$activeQueueCount") } }) {
                Icon(imageVector = icon, contentDescription = tab.label)
            }
        }
        tab == AppTab.AI_TOOLS && !hasGeminiKey -> {
            BadgedBox(badge = { Badge(containerColor = AppTheme.extended.warning) }) {
                Icon(imageVector = icon, contentDescription = tab.label)
            }
        }
        else -> {
            Icon(imageVector = icon, contentDescription = tab.label)
        }
    }
}
