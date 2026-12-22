package com.example

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.browser.BrowserActionId
import com.example.browser.BrowserBarBlock
import com.example.browser.UrlUtils
import com.example.data.backup.ImportMode
import com.example.manga.PageTaskStatus
import com.example.ui.BrowserSheet
import com.example.ui.BrowserUiEvent
import com.example.ui.BrowserViewModel
import com.example.ui.components.BookmarksBottomSheet
import com.example.ui.components.BrowserBottomBar
import com.example.ui.components.BrowserMenuSheet
import com.example.ui.components.BrowserTopBar
import com.example.ui.components.CbzReformatDialog
import com.example.ui.components.CompareAndDeleteScreen
import com.example.ui.components.CustomDesignScreen
import com.example.ui.components.CustomLayoutScreen
import com.example.ui.components.DownloadsBottomSheet
import com.example.ui.components.ExcluderMangaViewerScreen
import com.example.ui.components.HistoryBottomSheet
import com.example.ui.components.ImportBackupConfirmDialog
import com.example.ui.components.InitialSetupScreen
import com.example.ui.components.LibraryDirectoryDialogs
import com.example.ui.components.MangaCaptureDialog
import com.example.ui.components.MangaLibraryScreen
import com.example.ui.components.MangaReaderScreen
import com.example.ui.components.PopupBlockedBanner
import com.example.ui.components.QuickConverterDialog
import com.example.ui.components.QuickMoveFailedDialog
import com.example.ui.components.ReFixDialog
import com.example.ui.components.SeriesEditDialog
import com.example.ui.components.SeriesMoveCasDialogs
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.components.ShieldDetailsSheet
import com.example.ui.components.TabStripBar
import com.example.ui.components.TabsBottomSheet
import com.example.ui.components.WebContentViewport
import com.example.ui.components.WebLongPressSheet
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.TrueSeekrBrowserTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: BrowserViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(ObsidianBackground.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(ObsidianBackground.toArgb()),
        )

        handleViewIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(state.settings.darkThemeEnabled) {
                if (state.settings.darkThemeEnabled) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(ObsidianBackground.toArgb()),
                        navigationBarStyle = SystemBarStyle.dark(ObsidianBackground.toArgb()),
                    )
                } else {
                    enableEdgeToEdge()
                }
            }

            TrueSeekrBrowserTheme(darkTheme = state.settings.darkThemeEnabled) {
                TrueSeekrBrowserScreen(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleViewIntent(intent)
    }

    override fun onUserLeaveHint() {
        // Start/refresh the media FGS while the Activity is still eligible to do so.
        viewModel.prepareForBackgroundPlayback()
        super.onUserLeaveHint()
    }

    override fun onPause() {
        // Also cover exits/transitions that do not invoke onUserLeaveHint (for example Back).
        viewModel.prepareForBackgroundPlayback()
        super.onPause()
        // Do not call WebView.onPause()/pauseTimers(): doing so can pause background HTML5 audio.
        viewModel.persistAllWebViewStates()
    }

    override fun onResume() {
        super.onResume()
        viewModel.onHostActivityReturned()
    }

    private fun handleViewIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(com.example.manga.MangaBackgroundWorkService.EXTRA_OPEN_PROCESS_CENTER, false)) {
            val focusJobId = intent.getStringExtra(
                com.example.manga.MangaBackgroundWorkService.EXTRA_OPEN_PROCESS_CENTER_JOB_ID,
            )
            viewModel.openProcessCenter(focusJobId = focusJobId)
            intent.removeExtra(com.example.manga.MangaBackgroundWorkService.EXTRA_OPEN_PROCESS_CENTER)
            intent.removeExtra(com.example.manga.MangaBackgroundWorkService.EXTRA_OPEN_PROCESS_CENTER_JOB_ID)
            return
        }
        if (intent.action == Intent.ACTION_VIEW) {
            val url = intent.dataString
            if (!url.isNullOrBlank()) {
                viewModel.handleIncomingUrl(url)
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun TrueSeekrBrowserScreen(viewModel: BrowserViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val mangaState by viewModel.mangaState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val readerState by viewModel.readerState.collectAsStateWithLifecycle()
    val seriesPresets by viewModel.seriesPresets.collectAsStateWithLifecycle()
    val mangaTags by viewModel.mangaTags.collectAsStateWithLifecycle()
    val quickConverterState by viewModel.quickConverterState.collectAsStateWithLifecycle()
    val seriesEditState by viewModel.seriesEditState.collectAsStateWithLifecycle()
    val cbzReformatState by viewModel.cbzReformatState.collectAsStateWithLifecycle()
    val reFixState by viewModel.reFixState.collectAsStateWithLifecycle()
    val excluderViewerState by viewModel.excluderViewerState.collectAsStateWithLifecycle()
    val compareAndDeleteState by viewModel.compareAndDeleteState.collectAsStateWithLifecycle()
    val quickMoveFailedState by viewModel.quickMoveFailedState.collectAsStateWithLifecycle()
    val seriesMoveCasState by viewModel.seriesMoveCasState.collectAsStateWithLifecycle()
    val enhancerState by viewModel.enhancerState.collectAsStateWithLifecycle()
    val adFilterState by viewModel.adFilterState.collectAsStateWithLifecycle()
    val customBlockRules by viewModel.customBlockRules.collectAsStateWithLifecycle()
    val processCenterState by viewModel.processCenterState.collectAsStateWithLifecycle()
    val mediaState by viewModel.mediaState.collectAsStateWithLifecycle()
    val blockingLogEntries by viewModel.blockingLogEntries.collectAsStateWithLifecycle()
    val duplicateScannerState by viewModel.duplicateScannerState.collectAsStateWithLifecycle()
    val longPressTarget by viewModel.longPressTarget.collectAsStateWithLifecycle()
    val directoryDialogState by viewModel.directoryDialogState.collectAsStateWithLifecycle()
    val pendingImportConfirmation by viewModel.pendingImportConfirmation.collectAsStateWithLifecycle()
    val openTabsSheetInGroupOrganizer by viewModel.openTabsSheetInGroupOrganizer.collectAsStateWithLifecycle()
    val directoryHealth by viewModel.directoryHealth.collectAsStateWithLifecycle()
    val showInitialSetup by viewModel.showInitialSetup.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var isEditingAddress by remember { mutableStateOf(false) }

    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.onSafTreePicked(treeUri)
        } else {
            viewModel.onSafPickerCancelled()
        }
    }

    val zipPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { zipUri ->
        if (zipUri != null) {
            viewModel.onZipFilePicked(zipUri)
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { exportUri ->
        if (exportUri != null) {
            viewModel.onBackupExportUriPicked(exportUri)
        }
    }

    val processLogExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { exportUri ->
        if (exportUri != null) {
            viewModel.onProcessLogsExportUriPicked(exportUri)
        }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { importUri ->
        if (importUri != null) {
            viewModel.onBackupImportUriPicked(importUri)
        }
    }

    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        if (callback == null) return@rememberLauncherForActivityResult

        if (result.resultCode != Activity.RESULT_OK || result.data == null) {
            callback.onReceiveValue(null)
            return@rememberLauncherForActivityResult
        }

        val data = result.data
        val uris = mutableListOf<Uri>()
        val clipData = data?.clipData
        if (clipData != null && clipData.itemCount > 0) {
            for (i in 0 until clipData.itemCount) {
                clipData.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        } else {
            val parsed = WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
            if (parsed != null) {
                uris.addAll(parsed)
            } else {
                data?.data?.let { uris.add(it) }
            }
        }
        callback.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    val downloadsActionLabel = androidx.compose.ui.res.stringResource(R.string.downloads_view)
    val switchTabActionLabel = androidx.compose.ui.res.stringResource(R.string.long_press_switch_tab)
    val undoBlockActionLabel = androidx.compose.ui.res.stringResource(R.string.long_press_undo)
    val copiedLinkMsg = androidx.compose.ui.res.stringResource(R.string.long_press_copied_msg)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is BrowserUiEvent.ShowMessage -> {
                    val actionLabel = when {
                        event.openDownloadsAction -> downloadsActionLabel
                        event.switchTabId != null -> switchTabActionLabel
                        event.undoBlockRuleId != null -> undoBlockActionLabel
                        else -> null
                    }
                    val result = snackbarHostState.showSnackbar(
                        message = event.message,
                        actionLabel = actionLabel,
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        when {
                            event.openDownloadsAction -> viewModel.openSheet(BrowserSheet.DOWNLOADS)
                            event.switchTabId != null -> viewModel.switchTab(event.switchTabId)
                            event.undoBlockRuleId != null -> viewModel.removeCustomBlockRule(
                                ruleId = event.undoBlockRuleId,
                                fromUndo = true,
                            )
                        }
                    }
                }

                is BrowserUiEvent.LaunchFileChooser -> {
                    pendingFileCallback?.onReceiveValue(null)
                    pendingFileCallback = event.callback
                    try {
                        val intent = event.params.createIntent()
                        fileChooserLauncher.launch(intent)
                    } catch (_: Exception) {
                        pendingFileCallback?.onReceiveValue(null)
                        pendingFileCallback = null
                    }
                }

                BrowserUiEvent.LaunchSafFolderPicker -> {
                    try {
                        safFolderLauncher.launch(null)
                    } catch (_: Exception) {
                        viewModel.onSafPickerCancelled()
                    }
                }

                BrowserUiEvent.LaunchZipPicker -> {
                    try {
                        zipPickerLauncher.launch(
                            arrayOf(
                                "application/zip",
                                "application/x-zip-compressed",
                                "application/octet-stream",
                            ),
                        )
                    } catch (_: Exception) {
                    }
                }

                is BrowserUiEvent.LaunchBackupExportPicker -> {
                    try {
                        backupExportLauncher.launch(event.suggestedFileName)
                    } catch (_: Exception) {
                    }
                }

                is BrowserUiEvent.LaunchProcessLogExportPicker -> {
                    try {
                        processLogExportLauncher.launch(event.suggestedFileName)
                    } catch (_: Exception) {
                    }
                }

                BrowserUiEvent.LaunchBackupImportPicker -> {
                    try {
                        backupImportLauncher.launch(
                            arrayOf(
                                "application/zip",
                                "application/x-zip-compressed",
                                "application/json",
                                "*/*",
                            ),
                        )
                    } catch (_: Exception) {
                    }
                }

                BrowserUiEvent.ClearAddressBarFocus -> {
                    if (isEditingAddress) {
                        isEditingAddress = false
                        keyboardController?.hide()
                        focusManager.clearFocus(force = true)
                    }
                }
            }
        }
    }

    // System back: close sheet -> exit address edit -> go back in WebView
    BackHandler(enabled = state.activeSheet != BrowserSheet.NONE) {
        if (state.activeSheet == BrowserSheet.CUSTOM_LAYOUT ||
            state.activeSheet == BrowserSheet.CUSTOM_DESIGN
        ) {
            viewModel.openSheet(BrowserSheet.SETTINGS)
        } else {
            viewModel.closeSheet()
        }
    }
    BackHandler(enabled = state.activeSheet == BrowserSheet.NONE && isEditingAddress) {
        keyboardController?.hide()
        focusManager.clearFocus(force = true)
        isEditingAddress = false
    }
    BackHandler(
        enabled = state.activeSheet == BrowserSheet.NONE &&
            !isEditingAddress &&
            state.activeLiveState.canGoBack &&
            !UrlUtils.isHomeUrl(state.activeTab?.url),
    ) {
        viewModel.goBack()
    }
    // At the browser root, Back should background (not destroy) a playing WebView session.
    BackHandler(
        enabled = mediaState.isPlaying &&
            mediaState.backgroundPlaybackEnabled &&
            state.activeSheet == BrowserSheet.NONE &&
            !isEditingAddress &&
            (!state.activeLiveState.canGoBack || UrlUtils.isHomeUrl(state.activeTab?.url)),
    ) {
        viewModel.prepareForBackgroundPlayback()
        context.findActivity()?.moveTaskToBack(true)
    }

    val activeTab = state.activeTab
    val activeUrl = activeTab?.url ?: UrlUtils.HOME_URL
    val isHomePage = UrlUtils.isHomeUrl(activeUrl)
    val barDesign = state.settings.barDesignConfig
    val customLayout = state.settings.customLayoutConfig

    val executeBrowserAction: (String) -> Unit = { actionId ->
        val wasMenuOpen = state.activeSheet == BrowserSheet.MENU
        when (BrowserActionId.fromId(actionId)) {
            BrowserActionId.BACK -> {
                if (wasMenuOpen) viewModel.closeSheet()
                viewModel.goBack()
            }
            BrowserActionId.FORWARD -> {
                if (wasMenuOpen) viewModel.closeSheet()
                viewModel.goForward()
            }
            BrowserActionId.HOME -> {
                isEditingAddress = false
                if (wasMenuOpen) viewModel.closeSheet()
                viewModel.goHome()
            }
            BrowserActionId.SAVE_MANGA -> {
                viewModel.closeSheet()
                viewModel.openMangaCapture()
            }
            BrowserActionId.TABS -> viewModel.openSheet(BrowserSheet.TABS)
            BrowserActionId.TAB_GROUPS -> {
                if (wasMenuOpen) viewModel.closeSheet()
                viewModel.openGroupOrganizerSheet()
            }
            BrowserActionId.PROCESS_CENTER -> viewModel.openProcessCenter()
            BrowserActionId.PROCESS_LOGS -> viewModel.openProcessCenter(com.example.process.ProcessPanelTab.LOGS)
            BrowserActionId.MEDIA_PLAYER -> {
                viewModel.probeActiveTabMedia()
                viewModel.mediaController.openExpandedSheet()
            }
            BrowserActionId.RECENT_PAGES -> viewModel.openSheet(BrowserSheet.HISTORY)
            BrowserActionId.MENU -> viewModel.openSheet(BrowserSheet.MENU)
            BrowserActionId.LIBRARY -> viewModel.openMangaLibrary()
            BrowserActionId.BOOKMARKS -> viewModel.openSheet(BrowserSheet.BOOKMARKS)
            BrowserActionId.HISTORY -> viewModel.openSheet(BrowserSheet.HISTORY)
            BrowserActionId.DOWNLOADS -> viewModel.openSheet(BrowserSheet.DOWNLOADS)
            BrowserActionId.DESKTOP_MODE -> {
                viewModel.toggleDesktopMode()
                if (wasMenuOpen) viewModel.closeSheet()
            }
            BrowserActionId.ADBLOCK -> viewModel.openSheet(BrowserSheet.SHIELD)
            BrowserActionId.NEW_TAB -> {
                isEditingAddress = false
                viewModel.openNewTab()
            }
            BrowserActionId.RELOAD -> {
                if (wasMenuOpen) viewModel.closeSheet()
                viewModel.reloadOrStop()
            }
            BrowserActionId.SETTINGS -> viewModel.openSheet(BrowserSheet.SETTINGS)
            BrowserActionId.NONE,
            null,
            -> Unit
        }
    }

    val renderBarBlock: @Composable (BrowserBarBlock, Boolean, Int, Int) -> Unit =
        { block, isBottomZone, index, totalInZone ->
            when (block) {
                BrowserBarBlock.TAB_STRIP -> {
                    TabStripBar(
                        entries = state.tabStripEntries,
                        allTabs = state.tabs,
                        activeTabId = state.activeTabId,
                        showTopDivider = isBottomZone && index == 0,
                        showBottomDivider = !isBottomZone && index == totalInZone - 1,
                        heightDp = barDesign.heightFor(BrowserBarBlock.TAB_STRIP),
                        onSelectTab = { viewModel.switchTab(it) },
                        onCloseTab = { viewModel.closeTab(it) },
                        onNewTab = { viewModel.openNewTab() },
                        onToggleGroupExpanded = { viewModel.toggleTabGroupExpanded(it) },
                        onRenameGroup = { gid, title -> viewModel.renameTabGroup(gid, title) },
                        onUngroup = { viewModel.ungroupTabs(it) },
                        onCloseGroup = { viewModel.closeTabGroup(it) },
                        onApplyDrop = { draggedId, action ->
                            viewModel.applyTabStripDrop(draggedId, action)
                        },
                        onOpenGroupOrganizer = { viewModel.openGroupOrganizerSheet() },
                        onRestoreClosedTab = { viewModel.restoreMostRecentlyClosedTab() },
                    )
                }

                BrowserBarBlock.ADDRESS_BAR -> {
                    BrowserTopBar(
                        currentUrl = activeUrl,
                        pageTitle = activeTab?.title.orEmpty(),
                        isLoading = state.activeLiveState.isLoading,
                        progress = state.activeLiveState.progress,
                        isBookmarked = state.isCurrentPageBookmarked,
                        isAdBlockActive = state.isAdBlockEnabledForCurrentSite,
                        isDesktopMode = activeTab?.isDesktopMode ?: false,
                        hasSslError = state.activeLiveState.sslFailure != null,
                        isEditingAddress = isEditingAddress,
                        isInBottomZone = isBottomZone,
                        heightDp = barDesign.heightFor(BrowserBarBlock.ADDRESS_BAR),
                        onAddressFocusChange = { editing -> isEditingAddress = editing },
                        onSubmitAddress = { input -> viewModel.submitOmnibox(input) },
                        onShieldClick = { viewModel.openSheet(BrowserSheet.SHIELD) },
                        onBookmarkToggle = { viewModel.toggleBookmarkForCurrentPage() },
                        onReloadOrStop = { viewModel.reloadOrStop() },
                        onOpenMenu = null,
                    )
                }

                BrowserBarBlock.BUTTON_BAR -> {
                    val jobActive = mangaState.isJobActiveInBackground
                    val progressText = if (jobActive && mangaState.pageTasks.isNotEmpty()) {
                        val done = mangaState.pageTasks.count { it.status == PageTaskStatus.SUCCEEDED }
                        androidx.compose.ui.res.stringResource(
                            R.string.manga_save_running_badge,
                            done,
                            mangaState.pageTasks.size,
                        )
                    } else {
                        null
                    }
                    var showCompletedFeedback by remember { mutableStateOf(false) }
                    val completedBannerName = processCenterState.lastCompletedBannerJobName
                    LaunchedEffect(completedBannerName) {
                        if (completedBannerName.isNotBlank()) {
                            showCompletedFeedback = true
                            kotlinx.coroutines.delay(2800L)
                            showCompletedFeedback = false
                        } else {
                            showCompletedFeedback = false
                        }
                    }
                    val miniProcessWidgetState = com.example.browser.computeMiniProcessWidgetState(
                        state = processCenterState,
                        showCompletedFeedback = showCompletedFeedback,
                    )
                    BrowserBottomBar(
                        buttonIds = customLayout.bottomBarIds,
                        shortPressActions = customLayout.shortPressActions,
                        longPressActions = customLayout.longPressActions,
                        hapticsEnabled = state.settings.smartNavHapticsEnabled,
                        showHoldProgressIndicator = state.settings.smartNavShowHoldIndicator,
                        processButtonIndicator = com.example.browser.computeProcessButtonIndicator(processCenterState),
                        processWidgetState = miniProcessWidgetState,
                        processWidgetDisplayMode = state.settings.processWidgetDisplayMode,
                        processWidgetAnimationsEnabled = state.settings.processCenterAnimationsEnabled,
                        displayModes = customLayout.displayModes,
                        mediaState = mediaState,
                        isHome = isHomePage,
                        isLoading = state.activeLiveState.isLoading,
                        canGoBack = state.activeLiveState.canGoBack && !isHomePage,
                        canGoForward = state.activeLiveState.canGoForward && !isHomePage,
                        canSaveManga = UrlUtils.isHttpOrHttps(activeUrl),
                        mangaJobActive = jobActive,
                        mangaJobProgressText = progressText,
                        isDesktopMode = activeTab?.isDesktopMode ?: false,
                        isAdBlockActive = state.isAdBlockEnabledForCurrentSite,
                        tabCount = state.tabs.size.coerceAtLeast(1),
                        showBottomDivider = isBottomZone && index < totalInZone - 1,
                        heightDp = barDesign.heightFor(BrowserBarBlock.BUTTON_BAR),
                        onExecuteAction = executeBrowserAction,
                    )
                }
            }
        }

    val bottomZoneInsets = if (barDesign.hasBottomAddressBar) {
        WindowInsets.navigationBars.union(WindowInsets.ime)
    } else {
        WindowInsets.navigationBars
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Zone Bars (strictly above WebView)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding(),
            ) {
                barDesign.topBars.forEachIndexed { idx, block ->
                    renderBarBlock(block, false, idx, barDesign.topBars.size)
                }
            }

            PopupBlockedBanner(
                blockedEvent = state.activeLiveState.lastBlockedEvent,
                onAllowOnce = { viewModel.allowBlockedOnce() },
                onDismiss = { viewModel.dismissBlockedBanner() },
            )

            // WebView Viewport occupies middle space strictly between Top and Bottom zones
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clipToBounds(),
            ) {
                WebContentViewport(
                    activeTab = activeTab,
                    liveState = state.activeLiveState,
                    bookmarks = state.bookmarks,
                    isProtectionActive =
                        state.settings.globalAdBlockEnabled || state.settings.popupBlockerEnabled,
                    webViewProvider = { tab -> viewModel.getOrCreateWebView(tab) },
                    onSubmitQuery = { query -> viewModel.submitOmnibox(query) },
                    onOpenUrl = { url ->
                        activeTab?.let { viewModel.navigateTab(it.id, url) }
                    },
                    onOpenLibrary = { viewModel.openMangaLibrary() },
                    onImportZip = { viewModel.requestZipPicker() },
                    onQuickConverter = { viewModel.openQuickConverter() },
                    onRecoverFromSslError = { viewModel.recoverFromSslError() },
                    onRetryPage = { viewModel.reloadOrStop() },
                )
            }

            // Bottom Zone Bars (strictly below WebView; moves above IME when address bar is bottom)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(bottomZoneInsets),
            ) {
                barDesign.bottomBars.forEachIndexed { idx, block ->
                    renderBarBlock(block, true, idx, barDesign.bottomBars.size)
                }
            }
        }

    }

    when (state.activeSheet) {
        BrowserSheet.NONE -> Unit

        BrowserSheet.TABS -> TabsBottomSheet(
            tabs = state.tabs,
            tabGroups = state.tabGroups,
            tabSheetEntries = state.tabSheetEntries,
            activeTabId = state.activeTabId,
            initialOrganizeMode = openTabsSheetInGroupOrganizer,
            confirmBeforeExitingGroup = state.settings.confirmBeforeExitingGroup,
            onSelectTab = { viewModel.switchTab(it) },
            onCloseTab = { viewModel.closeTab(it) },
            onNewTab = { viewModel.openNewTab() },
            onToggleGroupExpanded = { viewModel.toggleTabGroupExpanded(it) },
            onRenameGroup = { gid, title -> viewModel.renameTabGroup(gid, title) },
            onUngroup = { viewModel.ungroupTabs(it) },
            onCloseGroup = { viewModel.closeTabGroup(it) },
            onSaveOrganizedWorkspace = { organized -> viewModel.saveOrganizedTabWorkspace(organized) },
            onConsumedInitialOrganizeMode = { viewModel.clearGroupOrganizerLaunchFlag() },
            onDismiss = { viewModel.closeSheet() },
        )

        BrowserSheet.MENU -> Unit

        BrowserSheet.SHIELD -> ShieldDetailsSheet(
            currentUrl = activeUrl,
            isGlobalAdBlockEnabled = state.settings.globalAdBlockEnabled,
            isSiteAdBlockEnabled = state.isAdBlockEnabledForCurrentSite,
            blockedAdsCount = state.activeLiveState.blockedAdCount,
            blockedPopupsCount = state.activeLiveState.blockedPopupCount,
            onToggleSiteAdBlock = { enabled -> viewModel.toggleSiteAdBlock(enabled) },
            onDismiss = { viewModel.closeSheet() },
        )

        BrowserSheet.BOOKMARKS -> BookmarksBottomSheet(
            bookmarks = state.bookmarks,
            onOpenInCurrentTab = { url ->
                activeTab?.let { viewModel.navigateTab(it.id, url) }
            },
            onOpenInNewTab = { url -> viewModel.openNewTab(url) },
            onDeleteBookmark = { id -> viewModel.deleteBookmark(id) },
            onDismiss = { viewModel.closeSheet() },
        )

        BrowserSheet.HISTORY -> HistoryBottomSheet(
            history = state.history,
            onOpenUrl = { url ->
                activeTab?.let { viewModel.navigateTab(it.id, url) }
            },
            onDeleteEntry = { id -> viewModel.deleteHistoryEntry(id) },
            onClearAllHistory = { viewModel.clearHistory() },
            onDismiss = { viewModel.closeSheet() },
        )

        BrowserSheet.DOWNLOADS -> DownloadsBottomSheet(
            downloads = state.downloads,
            onOpenDownload = { item -> viewModel.openDownloadedFile(item) },
            onRemoveRecord = { id -> viewModel.removeDownloadRecord(id) },
            onDismiss = { viewModel.closeSheet() },
        )

        BrowserSheet.SETTINGS -> SettingsBottomSheet(
            settings = state.settings,
            adFilterState = adFilterState,
            customBlockRules = customBlockRules,
            onSaveHomepage = { url -> viewModel.saveHomepage(url) },
            onSelectSearchEngine = { engine -> viewModel.setSearchEngine(engine) },
            onToggleGlobalAdBlock = { enabled -> viewModel.setGlobalAdBlockEnabled(enabled) },
            onToggleFilterList = { id, enabled -> viewModel.setFilterListEnabled(id, enabled) },
            onUpdateAllFilters = { viewModel.updateAllFilterLists() },
            onDownloadFilterList = { id -> viewModel.downloadFilterList(id) },
            onAddFilterUrl = { url -> viewModel.addFilterListByUrl(url) },
            onRemoveFilterList = { id -> viewModel.removeFilterList(id) },
            onRemoveCustomBlockRule = { ruleId -> viewModel.removeCustomBlockRule(ruleId) },
            onTogglePopupBlocker = { enabled -> viewModel.setPopupBlockerEnabled(enabled) },
            onToggleDarkTheme = { enabled -> viewModel.setDarkThemeEnabled(enabled) },
            onSelectMenuStyle = { style -> viewModel.setMenuStyle(style) },
            onToggleMenuAnimation = { enabled -> viewModel.setMenuAnimationEnabled(enabled) },
            onSelectMenuAnimationSpeed = { speed -> viewModel.setMenuAnimationSpeed(speed) },
            onToggleConfirmBeforeExitingGroup = { enabled ->
                viewModel.setConfirmBeforeExitingGroup(enabled)
            },
            onOpenCustomLayout = { viewModel.openSheet(BrowserSheet.CUSTOM_LAYOUT) },
            onOpenCustomDesign = { viewModel.openSheet(BrowserSheet.CUSTOM_DESIGN) },
            directoryHealth = directoryHealth,
            onChooseMangaLibraryFolder = { viewModel.requestSafFolderPicker() },
            onChooseConverterOutputFolder = { viewModel.requestConverterOutputFolderPicker() },
            onResetConverterOutputFolder = { viewModel.resetConverterOutputFolder() },
            onChooseExcluderMangaFolder = { viewModel.requestExcluderMangaFolderPicker() },
            onOpenInitialSetup = { viewModel.openInitialSetup() },
            onExportBackup = { viewModel.requestExportBackup() },
            onImportBackup = { viewModel.requestImportBackup() },
            onClearHistory = { viewModel.clearHistory() },
            onClearCache = { viewModel.clearCache() },
            onClearCookies = { viewModel.clearCookies() },
            onClearAllData = { viewModel.clearAllBrowsingData() },
            onDismiss = { viewModel.closeSheet() },
            onOpenProcessCenter = { viewModel.openProcessCenter() },
            onToggleProcessCenterEnabled = { viewModel.setProcessCenterEnabled(it) },
            onToggleProcessCenterIdleCapsule = { viewModel.setProcessCenterShowCapsuleWhenIdle(it) },
            onToggleProcessCenterGlassStyle = { viewModel.setProcessCenterGlassStyle(it) },
            onToggleProcessCenterCompactRows = { viewModel.setProcessCenterCompactRows(it) },
            onToggleProcessCenterAutoCollapse = { viewModel.setProcessCenterAutoCollapseOnComplete(it) },
            onToggleProcessCenterCompletedCount = { viewModel.setProcessCenterShowCompletedInCapsule(it) },
            onToggleProcessCenterAnimations = { viewModel.setProcessCenterAnimationsEnabled(it) },
            onSetProcessCenterRetentionDays = { viewModel.setProcessCenterLogRetentionDays(it) },
            onOpenEnhancementCenter = { viewModel.openEnhancementCenter() },
            blockingLogEntries = blockingLogEntries,
            onSelectProtectionMode = { viewModel.setAdBlockProtectionMode(it) },
            onSelectFilterUpdateFrequency = { viewModel.setFilterUpdateFrequency(it) },
            onToggleCosmeticFiltering = { viewModel.setAdBlockCosmeticFiltering(it) },
            onToggleTrackingProtection = { viewModel.setAdBlockTrackingProtection(it) },
            onToggleRedirectBlocking = { viewModel.setAdBlockRedirectBlocking(it) },
            onToggleExternalAppBlocking = { viewModel.setAdBlockExternalAppBlocking(it) },
            onClearBlockingLog = { viewModel.clearBlockingLog() },
            onToggleMediaAutoDetect = { viewModel.setMediaAutoDetectEnabled(it) },
            onToggleMediaBackgroundPlay = { viewModel.setMediaBackgroundPlaybackEnabled(it) },
            onToggleMediaMiniControls = { viewModel.setMediaMiniControlsEnabled(it) },
        )

        BrowserSheet.CUSTOM_LAYOUT -> CustomLayoutScreen(
            config = state.settings.customLayoutConfig,
            activeProfileId = state.settings.activeNavProfileId,
            profilesConfig = state.settings.navProfilesConfig,
            hapticsEnabled = state.settings.smartNavHapticsEnabled,
            showHoldProgressIndicator = state.settings.smartNavShowHoldIndicator,
            processWidgetDisplayMode = state.settings.processWidgetDisplayMode,
            onSelectProfile = { profileId -> viewModel.selectNavProfile(profileId) },
            onRestoreProfileDefault = { profileId -> viewModel.restoreNavProfileDefault(profileId) },
            onToggleHaptics = { enabled -> viewModel.setSmartNavHapticsEnabled(enabled) },
            onToggleHoldIndicator = { enabled -> viewModel.setSmartNavShowHoldIndicator(enabled) },
            onSelectProcessWidgetMode = { mode -> viewModel.setProcessWidgetDisplayMode(mode) },
            onUpdateConfig = { next -> viewModel.saveCustomLayoutConfig(next) },
            onResetDefault = { viewModel.resetCustomLayoutConfig() },
            onBack = { viewModel.openSheet(BrowserSheet.SETTINGS) },
        )

        BrowserSheet.CUSTOM_DESIGN -> CustomDesignScreen(
            initialConfig = state.settings.barDesignConfig,
            onSave = { next ->
                viewModel.saveBarDesignConfig(next)
                viewModel.openSheet(BrowserSheet.SETTINGS)
            },
            onCancel = { viewModel.openSheet(BrowserSheet.SETTINGS) },
        )

        BrowserSheet.PROCESS_CENTER -> com.example.ui.components.ProcessCenterScreen(
            processCenter = viewModel.processCenter,
            state = processCenterState,
            settings = state.settings,
            onClose = { viewModel.closeSheet() },
            onClearFinishedHistory = { viewModel.clearFinishedProcessHistory() },
        )
    }

    BrowserMenuSheet(
        visible = state.activeSheet == BrowserSheet.MENU,
        menuStyle = state.settings.menuStyle,
        menuAnimationEnabled = state.settings.menuAnimationEnabled,
        menuAnimationSpeed = state.settings.menuAnimationSpeed,
        menuActionIds = customLayout.menuIds,
        currentUrl = activeUrl,
        isBookmarked = state.isCurrentPageBookmarked,
        isDesktopMode = activeTab?.isDesktopMode ?: false,
        isGlobalAdBlockEnabled = state.settings.globalAdBlockEnabled,
        isSiteAdBlockEnabled = state.isAdBlockEnabledForCurrentSite,
        blockedAdsCount = state.activeLiveState.blockedAdCount,
        blockedPopupsCount = state.activeLiveState.blockedPopupCount,
        mangaJobActive = mangaState.isJobActiveInBackground,
        onExecuteAction = executeBrowserAction,
        onAddCurrentBookmark = { viewModel.addBookmarkForCurrentPage() },
        onToggleGlobalAdBlock = { enabled -> viewModel.setGlobalAdBlockEnabled(enabled) },
        onToggleSiteAdBlock = { enabled -> viewModel.toggleSiteAdBlock(enabled) },
        onOpenShieldDetails = { viewModel.openSheet(BrowserSheet.SHIELD) },
        onDismiss = { viewModel.closeSheet() },
    )

    if (libraryState.isLibraryOpen) {
        MangaLibraryScreen(
            state = libraryState,
            isGridView = state.settings.libraryGridView,
            onToggleViewMode = { grid -> viewModel.setLibraryGridView(grid) },
            quickConverterState = quickConverterState,
            seriesEditState = seriesEditState,
            cbzReformatState = cbzReformatState,
            reFixState = reFixState,
            directoryDialogState = directoryDialogState,
            isBackEnabled = !readerState.isOpen &&
                !excluderViewerState.isOpen &&
                !duplicateScannerState.isOpen &&
                !enhancerState.isCenterOpen,
            onClose = { viewModel.libraryCoordinator.closeLibrary() },
            onSearchQueryChange = { q -> viewModel.libraryCoordinator.updateSearchQuery(q) },
            onToggleSeriesExpanded = { folderKey ->
                viewModel.libraryCoordinator.toggleSeriesExpanded(folderKey)
            },
            onUpdateListScrollPosition = { index, offset ->
                viewModel.libraryCoordinator.updateListScrollPosition(index, offset)
            },
            onUpdateGridScrollPosition = { index, offset ->
                viewModel.libraryCoordinator.updateGridScrollPosition(index, offset)
            },
            onSelectGridSeries = { folderKey ->
                viewModel.libraryCoordinator.selectGridSeries(folderKey)
            },
            onSelectDirectory = { entryId ->
                val selectedEntry = libraryState.directories.firstOrNull { it.id == entryId }
                if (selectedEntry?.defaultKind == com.example.manga.DefaultDirectoryKind.EXCLUDER_MANGA) {
                    viewModel.openExcluderViewer()
                } else {
                    viewModel.libraryCoordinator.selectDirectory(entryId)
                }
            },
            onAddDirectoryClick = { viewModel.requestAddLibraryDirectory() },
            onEditDirectoryClick = { entry -> viewModel.openEditDirectoryDialog(entry) },
            onRemoveDirectoryClick = { entry -> viewModel.requestRemoveDirectory(entry) },
            onUpdateAddDirectoryName = { name -> viewModel.updateAddDirectoryName(name) },
            onConfirmAddDirectory = { viewModel.confirmAddLibraryDirectory() },
            onUpdateEditDirectoryName = { name -> viewModel.updateEditDirectoryName(name) },
            onToggleEditDirectoryLocked = { locked -> viewModel.toggleEditDirectoryLocked(locked) },
            onPickEditDirectoryFolder = { entryId -> viewModel.requestPickFolderForEditDirectory(entryId) },
            onSaveEditedDirectory = { viewModel.saveEditedDirectory() },
            onConfirmRemoveDirectory = { entryId -> viewModel.confirmRemoveDirectory(entryId) },
            onDismissDirectoryDialog = { viewModel.dismissDirectoryDialog() },
            onChooseFolder = { viewModel.requestFolderForSelectedDirectory() },
            onRefresh = { viewModel.libraryCoordinator.refreshLibrary() },
            onImportZipClick = { viewModel.requestZipPicker() },
            onQuickConverterClick = { viewModel.openQuickConverter() },
            onCbzReformatClick = { viewModel.openCbzReformat() },
            onReFixClick = { viewModel.openReFix() },
            onExcluderViewerClick = { viewModel.openExcluderViewer() },
            onCompareAndDeleteClick = { viewModel.openCompareAndDelete() },
            onDuplicateScannerClick = {
                viewModel.duplicateScannerCoordinator.open(
                    initialTab = com.example.manga.DuplicateManagerTab.DUPLICATES_IN_PATH,
                )
            },
            onQuickMoveFailedClick = { viewModel.openQuickMoveFailed() },
            onToggleSelectionMode = { viewModel.libraryCoordinator.toggleSelectionMode() },
            onExitSelectionMode = { viewModel.libraryCoordinator.exitSelectionMode() },
            onToggleChapterSelection = { ch -> viewModel.libraryCoordinator.toggleChapterSelection(ch) },
            onToggleSelectAllCbz = { viewModel.libraryCoordinator.toggleSelectAllCbzChapters() },
            onMoveSelectedClick = { viewModel.openMoveSelectedCbz() },
            onCasSelectedClick = { viewModel.openCasSelectedCbz() },
            onEnhanceSelectedClick = { viewModel.openEnhanceSelectedCbz() },
            compareAndDeleteActiveInBackground = duplicateScannerState.isJobActiveInBackground ||
                compareAndDeleteState.isJobActiveInBackground,
            onReopenCompareAndDelete = {
                if (compareAndDeleteState.isJobActiveInBackground && !duplicateScannerState.isJobActiveInBackground) {
                    viewModel.duplicateScannerCoordinator.reopen()
                    viewModel.duplicateScannerCoordinator.selectTab(
                        com.example.manga.DuplicateManagerTab.COMPARE_WITH_LIBRARY,
                    )
                } else {
                    viewModel.duplicateScannerCoordinator.reopen()
                }
            },
            quickMoveFailedActiveInBackground = quickMoveFailedState.isJobActiveInBackground,
            onReopenQuickMoveFailed = { viewModel.quickMoveFailedCoordinator.reopen() },
            enhancerActiveInBackground = enhancerState.isEnhancing,
            enhancerStatusText = enhancerState.activeStageText,
            enhancerAwaitingApprovalCount = enhancerState.awaitingApprovalCount,
            onOpenEnhancementCenter = { viewModel.openEnhancementCenter() },
            onReopenSeriesEdit = { viewModel.seriesEditCoordinator.reopenSheet() },
            onEditSeries = { group -> viewModel.openEditSeries(group) },
            onOpenChapter = { chapter, seriesChapters ->
                viewModel.libraryCoordinator.openChapterToRead(chapter, seriesChapters)
            },
            onEditChapterInfo = { chapter ->
                viewModel.openEditCbzInfo(chapter)
            },
        )
    }

    // Compare & Delete is now consolidated inside DuplicateScannerDialog (Duplicate Manager).

    BrowserOverlayDialogs(
        viewModel = viewModel,
        snackbarHostState = snackbarHostState,
    )
}
@Composable
private fun BrowserOverlayDialogs(
    viewModel: BrowserViewModel,
    snackbarHostState: SnackbarHostState,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val mangaState by viewModel.mangaState.collectAsStateWithLifecycle()
    val readerState by viewModel.readerState.collectAsStateWithLifecycle()
    val seriesPresets by viewModel.seriesPresets.collectAsStateWithLifecycle()
    val mangaTags by viewModel.mangaTags.collectAsStateWithLifecycle()
    val quickConverterState by viewModel.quickConverterState.collectAsStateWithLifecycle()
    val seriesEditState by viewModel.seriesEditState.collectAsStateWithLifecycle()
    val cbzReformatState by viewModel.cbzReformatState.collectAsStateWithLifecycle()
    val reFixState by viewModel.reFixState.collectAsStateWithLifecycle()
    val excluderViewerState by viewModel.excluderViewerState.collectAsStateWithLifecycle()
    val compareAndDeleteState by viewModel.compareAndDeleteState.collectAsStateWithLifecycle()
    val quickMoveFailedState by viewModel.quickMoveFailedState.collectAsStateWithLifecycle()
    val seriesMoveCasState by viewModel.seriesMoveCasState.collectAsStateWithLifecycle()
    val enhancerState by viewModel.enhancerState.collectAsStateWithLifecycle()
    val mediaState by viewModel.mediaState.collectAsStateWithLifecycle()
    val duplicateScannerState by viewModel.duplicateScannerState.collectAsStateWithLifecycle()
    val longPressTarget by viewModel.longPressTarget.collectAsStateWithLifecycle()
    val directoryDialogState by viewModel.directoryDialogState.collectAsStateWithLifecycle()
    val pendingImportConfirmation by viewModel.pendingImportConfirmation.collectAsStateWithLifecycle()
    val directoryHealth by viewModel.directoryHealth.collectAsStateWithLifecycle()
    val showInitialSetup by viewModel.showInitialSetup.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val copiedLinkMsg = androidx.compose.ui.res.stringResource(R.string.long_press_copied_msg)

    QuickMoveFailedDialog(
        state = quickMoveFailedState,
        onConfirmMove = { viewModel.quickMoveFailedCoordinator.confirmMoveFailedFiles() },
        onDismiss = { viewModel.quickMoveFailedCoordinator.close() },
        onCancelActive = {
            if (quickMoveFailedState.isMoving) {
                viewModel.quickMoveFailedCoordinator.cancelActiveMove()
            } else {
                viewModel.quickMoveFailedCoordinator.cancelActiveScan()
            }
        },
    )

    if (enhancerState.isCenterOpen) {
        com.example.ui.components.EnhancementCenterScreen(
            state = enhancerState,
            onClose = { viewModel.mangaEnhancementManager.closeCenter() },
            onRefreshCapabilities = { viewModel.mangaEnhancementManager.refreshCapabilities() },
            onSelectPreset = { preset -> viewModel.mangaEnhancementManager.selectPreset(preset) },
            onSelectEngine = { engine -> viewModel.mangaEnhancementManager.selectEngine(engine) },
            onSelectModel = { modelId -> viewModel.mangaEnhancementManager.selectModel(modelId) },
            onUpdateConfig = { transform -> viewModel.mangaEnhancementManager.updateConfig(transform) },
            onDownloadModel = { modelId -> viewModel.mangaEnhancementManager.downloadModel(modelId) },
            onPauseModelDownload = { modelId -> viewModel.mangaEnhancementManager.pauseModelDownload(modelId) },
            onCancelModelDownload = { modelId -> viewModel.mangaEnhancementManager.cancelModelDownload(modelId) },
            onDeleteModel = { modelId -> viewModel.mangaEnhancementManager.deleteModel(modelId) },
            onStartEnhancement = { viewModel.mangaEnhancementManager.enqueueSelectedChapters() },
            onCancelCandidateJob = { id -> viewModel.mangaEnhancementManager.cancelJobForCandidate(id) },
            onOpenPreview = { cand -> viewModel.mangaEnhancementManager.openPreview(cand) },
            onDismissPreview = { viewModel.mangaEnhancementManager.dismissPreview() },
            onApproveReplace = { cand -> viewModel.mangaEnhancementManager.approveReplaceOriginal(cand) },
            onKeepOriginal = { cand -> viewModel.mangaEnhancementManager.keepOriginal(cand) },
            onDismissCandidate = { id -> viewModel.mangaEnhancementManager.dismissCandidate(id) },
            onOpenProcessCenter = {
                viewModel.mangaEnhancementManager.closeCenter()
                viewModel.openProcessCenter()
            },
            onDismissStatusMessage = { viewModel.mangaEnhancementManager.clearStatusMessage() },
        )
    }

    SeriesMoveCasDialogs(
        state = seriesMoveCasState,
        onConfirmMoveFolder = { folder ->
            viewModel.seriesMoveCasCoordinator.confirmMoveToExistingFolder(folder)
        },
        onSelectCasRoot = { uri -> viewModel.seriesMoveCasCoordinator.selectCasRoot(uri) },
        onUpdateCasSeriesName = { name -> viewModel.seriesMoveCasCoordinator.updateCasSeriesName(name) },
        onConfirmCas = { allowMerge -> viewModel.seriesMoveCasCoordinator.confirmCreateAsSeries(allowMerge) },
        onResolveConflict = { action, applyAll ->
            viewModel.seriesMoveCasCoordinator.resolveConflict(action, applyAll)
        },
        onDismiss = { viewModel.seriesMoveCasCoordinator.dismissDialogs() },
        onDismissSummary = { viewModel.seriesMoveCasCoordinator.dismissSummary() },
        onOpenSafFolderPicker = { viewModel.requestAddLibraryDirectory() },
        onConfirmCasWithDuplicates = {
            viewModel.seriesMoveCasCoordinator.confirmCreateAsSeries(
                allowMergeExisting = false,
                allowProceedWithDuplicates = true,
            )
        },
        onDismissCasDuplicateWarning = {
            viewModel.seriesMoveCasCoordinator.dismissCasDuplicateWarning()
        },
        onDismissPostCasPrompt = {
            viewModel.seriesMoveCasCoordinator.dismissPostCasPrompt()
        },
        onOpenDuplicateScanner = {
            viewModel.duplicateScannerCoordinator.open()
        },
    )

    if (duplicateScannerState.isOpen) {
        com.example.ui.components.DuplicateScannerDialog(
            state = duplicateScannerState,
            compareState = compareAndDeleteState,
            onDismiss = { viewModel.duplicateScannerCoordinator.dismiss() },
            onRescan = { viewModel.duplicateScannerCoordinator.openAndScan(forceRescan = true) },
            onCancelScan = { viewModel.duplicateScannerCoordinator.cancelActiveScan() },
            onSelectTab = { tab -> viewModel.duplicateScannerCoordinator.selectTab(tab) },
            onSelectCategoryFilter = { category ->
                viewModel.duplicateScannerCoordinator.setCategoryFilter(category)
            },
            onAutoSelect = { viewModel.duplicateScannerCoordinator.runAutoSelect() },
            onClearSelection = { viewModel.duplicateScannerCoordinator.clearSelection() },
            onKeepItem = { id, group ->
                viewModel.duplicateScannerCoordinator.keepOnlyInGroup(id, group)
            },
            onToggleDeleteSelection = { id, group ->
                viewModel.duplicateScannerCoordinator.toggleDeleteSelection(id, group)
            },
            onOpenPreview = { group -> viewModel.duplicateScannerCoordinator.openPreview(group) },
            onDismissPreview = { viewModel.duplicateScannerCoordinator.dismissPreview() },
            onConfirmDeleteSelected = {
                viewModel.duplicateScannerCoordinator.deleteSelectedDuplicates()
            },
            onDismissDeleteSummary = {
                viewModel.duplicateScannerCoordinator.clearDeleteSummary()
            },
            onCompareStartOrRescan = { viewModel.compareAndDeleteCoordinator.openAndStartScan(forceRescan = true) },
            onCompareSelectFilter = { filter -> viewModel.compareAndDeleteCoordinator.selectFilter(filter) },
            onCompareToggleSelect = { item -> viewModel.compareAndDeleteCoordinator.toggleSelectItem(item) },
            onCompareToggleSelectAllExact = { viewModel.compareAndDeleteCoordinator.toggleSelectAllExact() },
            onComparePreviewItem = { item -> viewModel.compareAndDeleteCoordinator.openPreview(item) },
            onCompareDismissPreview = { viewModel.compareAndDeleteCoordinator.dismissPreview() },
            onCompareRequestDelete = { viewModel.compareAndDeleteCoordinator.requestDeleteSelected() },
            onCompareConfirmDelete = { viewModel.compareAndDeleteCoordinator.confirmDeleteSelectedVerifiedSources() },
            onCompareDismissDeleteConfirm = { viewModel.compareAndDeleteCoordinator.dismissDeleteConfirm() },
            onCompareDismissDeleteSummary = { viewModel.compareAndDeleteCoordinator.dismissDeleteSummary() },
            onCompareCancelActive = {
                if (compareAndDeleteState.isDeleting) {
                    viewModel.compareAndDeleteCoordinator.cancelActiveDelete()
                } else {
                    viewModel.compareAndDeleteCoordinator.cancelActiveScan()
                }
            },
        )
    }

    if (mediaState.isExpandedSheetOpen) {
        com.example.ui.components.BrowserMediaPlayerSheet(
            state = mediaState,
            onDismiss = { viewModel.mediaController.closeExpandedSheet() },
            onTogglePlayPause = { viewModel.mediaController.togglePlayPause() },
            onSeekTo = { pos -> viewModel.mediaController.seekTo(pos) },
            onSkipPrevious = { viewModel.mediaController.skipPrevious() },
            onSkipNext = { viewModel.mediaController.skipNext() },
            onSetSpeed = { speed -> viewModel.mediaController.setSpeed(speed) },
            onStop = { viewModel.mediaController.stop() },
            onOpenSourceTab = { tabId ->
                viewModel.mediaController.closeExpandedSheet()
                viewModel.switchTab(tabId)
            },
            onPlayQueueItem = { idx -> viewModel.mediaController.playQueueItemAt(idx) },
        )
    }

    if (excluderViewerState.isOpen) {
        ExcluderMangaViewerScreen(
            state = excluderViewerState,
            isBackEnabled = !readerState.isOpen && !reFixState.isSheetOpen,
            onCloseOrBack = { viewModel.excluderViewerCoordinator.navigateBackOrClose() },
            onRefresh = { viewModel.excluderViewerCoordinator.refreshCurrentFolder() },
            onNavigateBreadcrumb = { idx ->
                viewModel.excluderViewerCoordinator.navigateToBreadcrumb(idx)
            },
            onOpenSubfolder = { item ->
                viewModel.excluderViewerCoordinator.openSubfolder(item)
            },
            onSelectFilter = { filter ->
                viewModel.excluderViewerCoordinator.setFilter(filter)
            },
            onShowDetails = { item ->
                viewModel.excluderViewerCoordinator.showItemDetails(item)
            },
            onDismissDetails = { viewModel.excluderViewerCoordinator.dismissItemDetails() },
            onPreviewImage = { item ->
                viewModel.excluderViewerCoordinator.previewImageFile(item)
            },
            onDismissImagePreview = {
                viewModel.excluderViewerCoordinator.dismissImagePreview()
            },
            onOpenReadableFile = { item ->
                viewModel.excluderViewerCoordinator.buildChapterItemForReader(item)?.let { ch ->
                    viewModel.libraryCoordinator.openChapterToRead(ch, listOf(ch))
                }
            },
            onRunReFix = { viewModel.openReFix() },
            onRequestDelete = { item ->
                viewModel.excluderViewerCoordinator.requestDeleteItem(item)
            },
            onConfirmDelete = {
                viewModel.excluderViewerCoordinator.confirmDeletePendingItem()
            },
            onDismissDelete = { viewModel.excluderViewerCoordinator.dismissDeleteConfirm() },
        )
    }

    if (readerState.isOpen) {
        MangaReaderScreen(
            state = readerState,
            onClose = { viewModel.libraryCoordinator.closeReader() },
            onPageChanged = { pageIdx -> viewModel.libraryCoordinator.onPageChanged(pageIdx) },
            onSetReaderMode = { mode -> viewModel.libraryCoordinator.setReaderMode(mode) },
            onToggleRightToLeft = { viewModel.libraryCoordinator.toggleRightToLeft() },
            onToggleFullscreen = { fs -> viewModel.libraryCoordinator.setFullscreen(fs) },
            onOpenNextChapter = { viewModel.libraryCoordinator.openNextChapter() },
            onEditChapterInfo = { chapter -> viewModel.openEditCbzInfo(chapter) },
        )
    }

    if (mangaState.isSheetOpen) {
        MangaCaptureDialog(
            state = mangaState,
            seriesPresets = seriesPresets,
            suggestedTags = mangaTags,
            libraryUriString = state.settings.mangaLibraryUri,
            onDismiss = { viewModel.mangaCoordinator.closeOrMinimizeSheet() },
            onQuickScan = { viewModel.refreshQuickMangaScan() },
            onWholePageScan = { viewModel.startWholePageMangaScan() },
            onStopWholePageScan = { viewModel.stopWholePageMangaScan() },
            onToggleTypeFilter = { viewModel.mangaCoordinator.toggleTypeFilter(it) },
            onToggleOnlyNoExtension = { viewModel.mangaCoordinator.toggleOnlyNoExtension() },
            onToggleShowNarrow = { viewModel.mangaCoordinator.toggleShowNarrowImages() },
            onToggleItemSelected = { viewModel.mangaCoordinator.toggleItemSelected(it) },
            onSelectAllVisible = { viewModel.mangaCoordinator.setVisibleSelection(it) },
            onMoveItem = { fromId, toId -> viewModel.mangaCoordinator.moveGridItem(fromId, toId) },
            onRemoveDuplicates = { viewModel.mangaCoordinator.removeDuplicatesBySha256() },
            onProceedToForm = { viewModel.mangaCoordinator.proceedToForm() },
            onBackToScanGrid = { viewModel.mangaCoordinator.backToScanGrid() },
            onUpdateForm = { transform -> viewModel.mangaCoordinator.updateForm(transform) },
            onApplySeriesPreset = { preset -> viewModel.mangaCoordinator.applySeriesPreset(preset) },
            onToggleSuggestedTag = { tag -> viewModel.mangaCoordinator.toggleSuggestedTag(tag) },
            onChooseLibraryFolder = { viewModel.requestSafFolderPicker() },
            onStartDownloadAndSave = { viewModel.mangaCoordinator.startDownloadAndBuildCbz() },
            onRetryFailed = { viewModel.mangaCoordinator.retryFailedTasks() },
            onRetrySingle = { id -> viewModel.mangaCoordinator.retrySingleTask(id) },
            onResolveConflict = { res -> viewModel.mangaCoordinator.resolveConflict(res) },
            onBackToForm = { viewModel.mangaCoordinator.backToFormFromProgress() },
            onFinishAndClose = { viewModel.mangaCoordinator.finishAndResetJob() },
        )
    }

    if (quickConverterState.isSheetOpen) {
        QuickConverterDialog(
            state = quickConverterState,
            onDismiss = { viewModel.quickConverterCoordinator.closeOrMinimizeSheet() },
            onAddSourceFolder = { viewModel.requestAddLibraryDirectory() },
            onEditSourceFolder = { entry -> viewModel.openEditDirectoryDialog(entry) },
            onRemoveSourceFolder = { entry -> viewModel.requestRemoveDirectory(entry) },
            onToggleSourceFolderSelect = { id ->
                viewModel.quickConverterCoordinator.toggleSourceFolderSelection(id)
            },
            onAddFolderToQueue = { id ->
                viewModel.quickConverterCoordinator.addFolderToQueue(id)
            },
            onAddSelectedFoldersToQueue = {
                viewModel.quickConverterCoordinator.addSelectedFoldersToQueue()
            },
            onRemoveFolderFromQueue = { id ->
                viewModel.quickConverterCoordinator.removeFolderFromQueue(id)
            },
            onMoveQueuedFolder = { id, delta ->
                viewModel.quickConverterCoordinator.moveQueuedFolder(id, delta)
            },
            onScanQueue = { viewModel.quickConverterCoordinator.startScanningQueue() },
            onCancelScan = { viewModel.quickConverterCoordinator.cancelScan() },
            onBackToQueue = { viewModel.quickConverterCoordinator.backToQueueSetup() },
            onToggleItem = { id -> viewModel.quickConverterCoordinator.toggleItemSelected(id) },
            onSelectAll = { all -> viewModel.quickConverterCoordinator.setAllSelected(all) },
            onToggleDeleteAfterConverted = { checked ->
                viewModel.quickConverterCoordinator.setDeleteAfterConvertedChecked(checked)
            },
            onRequestApproveDelete = {
                viewModel.quickConverterCoordinator.requestApproveDeleteAfterConverted()
            },
            onAdvanceDeleteConfirm = {
                viewModel.quickConverterCoordinator.advanceDeleteConfirmation()
            },
            onCancelDeleteConfirm = {
                viewModel.quickConverterCoordinator.cancelDeleteConfirmation()
            },
            onStartConvert = { viewModel.quickConverterCoordinator.startConversion() },
            onCancelConvert = { viewModel.quickConverterCoordinator.cancelConversion() },
        )
    }

    if (seriesEditState.isSheetOpen) {
        SeriesEditDialog(
            state = seriesEditState,
            suggestedTags = mangaTags,
            onDismiss = { viewModel.seriesEditCoordinator.closeOrMinimizeSheet() },
            onUpdateField = { field, value ->
                viewModel.seriesEditCoordinator.updateTextField(field, value)
            },
            onResetField = { field ->
                viewModel.seriesEditCoordinator.resetField(field)
            },
            onToggleSuggestedTag = { tag ->
                viewModel.seriesEditCoordinator.toggleSuggestedTag(tag)
            },
            onSelectRtl = { rtl ->
                viewModel.seriesEditCoordinator.setRtlSelection(rtl)
            },
            onRequestApply = { viewModel.seriesEditCoordinator.requestConfirmApply() },
            onConfirmApply = { viewModel.seriesEditCoordinator.confirmAndApply() },
            onDismissConfirm = { viewModel.seriesEditCoordinator.dismissConfirmDialog() },
        )
    }

    if (cbzReformatState.isSheetOpen) {
        CbzReformatDialog(
            state = cbzReformatState,
            onDismiss = { viewModel.cbzReformatCoordinator.closeOrMinimizeSheet() },
            onToggleItem = { id -> viewModel.cbzReformatCoordinator.toggleItemSelected(id) },
            onSelectAll = { all -> viewModel.cbzReformatCoordinator.setAllSelected(all) },
            onChangeFolder = { viewModel.requestCbzReformatOutputFolderPicker() },
            onRequestSecondConfirm = { viewModel.cbzReformatCoordinator.requestSecondConfirmation() },
            onConfirmStart = { viewModel.cbzReformatCoordinator.confirmAndStartReformat() },
            onDismissSecondConfirm = { viewModel.cbzReformatCoordinator.dismissSecondConfirmation() },
            onStopAfterCurrent = { viewModel.cbzReformatCoordinator.requestStopAfterCurrentFile() },
        )
    }

    if (reFixState.isSheetOpen) {
        ReFixDialog(
            state = reFixState,
            onDismiss = { viewModel.reFixCoordinator.closeOrMinimizeSheet() },
            onToggleDeleteSucceededSources = { checked ->
                viewModel.reFixCoordinator.setDeleteSucceededSourcesChecked(checked)
            },
            onStartReFix = { viewModel.reFixCoordinator.startBatchReFix() },
            onCancelProcessing = { viewModel.reFixCoordinator.cancelProcessing() },
            onDeleteSucceededNow = { viewModel.reFixCoordinator.deleteSucceededSourceFoldersNow() },
            onArchiveSizeLimitSelected = { limits -> viewModel.reFixCoordinator.updateScanLimits(limits) },
        )
    }

    longPressTarget?.let { target ->
        WebLongPressSheet(
            target = target,
            onDismiss = { viewModel.dismissLongPressMenu() },
            onOpenInNewTab = { url -> viewModel.openUrlInForegroundNewTab(url) },
            onOpenInBackgroundTab = { url -> viewModel.openUrlInBackgroundNewTab(url) },
            onCopyUrl = { url ->
                val cm = context.getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("url", url))
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(
                        message = copiedLinkMsg,
                        duration = SnackbarDuration.Short,
                    )
                }
            },
            onShareUrl = { url ->
                try {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, url)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, null))
                } catch (_: Exception) {
                }
            },
            onBookmarkUrl = { url, title -> viewModel.bookmarkLongPressedLink(url, title) },
            onDownloadImage = { imgUrl, pageUrl ->
                viewModel.downloadLongPressedImage(imgUrl, pageUrl)
            },
            onCaptureManga = { viewModel.openMangaCaptureFromLongPress() },
            onBlockImage = { imgUrl, pageUrl, blockHost ->
                viewModel.blockLongPressedImage(imgUrl, pageUrl, blockHost)
            },
        )
    }

    pendingImportConfirmation?.let { pending ->
        ImportBackupConfirmDialog(
            pending = pending,
            onConfirmMerge = { viewModel.confirmApplyBackupImport(ImportMode.MERGE) },
            onConfirmReplace = { viewModel.confirmApplyBackupImport(ImportMode.REPLACE) },
            onRemapPath = { itemId -> viewModel.requestRemapBackupPath(itemId) },
            onRemapRoot = { viewModel.requestRemapBackupRoot() },
            onDismiss = { viewModel.dismissImportBackupConfirm() },
        )
    }

    LibraryDirectoryDialogs(
        directoryDialogState = directoryDialogState,
        onUpdateAddDirectoryName = { name -> viewModel.updateAddDirectoryName(name) },
        onConfirmAddDirectory = { viewModel.confirmAddLibraryDirectory() },
        onUpdateEditDirectoryName = { name -> viewModel.updateEditDirectoryName(name) },
        onToggleEditDirectoryLocked = { locked -> viewModel.toggleEditDirectoryLocked(locked) },
        onPickEditDirectoryFolder = { entryId -> viewModel.requestPickFolderForEditDirectory(entryId) },
        onSaveEditedDirectory = { viewModel.saveEditedDirectory() },
        onConfirmRemoveDirectory = { entryId -> viewModel.confirmRemoveDirectory(entryId) },
        onDismissDirectoryDialog = { viewModel.dismissDirectoryDialog() },
    )

    if (showInitialSetup) {
        InitialSetupScreen(
            health = directoryHealth,
            canDismissBack = state.settings.initialSetupCompleted && directoryHealth.coreLibraryReady,
            onChooseRootFolder = { viewModel.requestInitialRootFolderPicker() },
            onChooseMangaFolder = { viewModel.requestSafFolderPicker() },
            onChooseConverterPath = { viewModel.requestConverterOutputFolderPicker() },
            onChooseExcluderManga = { viewModel.requestExcluderMangaFolderPicker() },
            onNotificationPermissionResult = { viewModel.refreshDirectoryHealth() },
            onContinueAllReady = { viewModel.completeInitialSetup() },
            onContinueLimited = { viewModel.dismissInitialSetupAllowLimited() },
            onImportBackup = { viewModel.requestImportBackup() },
        )
    }

    // Keep transient feedback above all full-screen sheets and dialogs.
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 64.dp),
        )
    }
}
