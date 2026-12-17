package com.example

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.browser.UrlUtils
import com.example.manga.PageTaskStatus
import com.example.ui.BrowserSheet
import com.example.ui.BrowserUiEvent
import com.example.ui.BrowserViewModel
import com.example.ui.components.BookmarksBottomSheet
import com.example.ui.components.BrowserBottomBar
import com.example.ui.components.BrowserMenuSheet
import com.example.ui.components.BrowserTopBar
import com.example.ui.components.CbzReformatDialog
import com.example.ui.components.DownloadsBottomSheet
import com.example.ui.components.HistoryBottomSheet
import com.example.ui.components.MangaCaptureDialog
import com.example.ui.components.MangaLibraryScreen
import com.example.ui.components.MangaReaderScreen
import com.example.ui.components.PopupBlockedBanner
import com.example.ui.components.QuickConverterDialog
import com.example.ui.components.SeriesEditDialog
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.components.ShieldDetailsSheet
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

    override fun onPause() {
        super.onPause()
        viewModel.persistAllWebViewStates()
    }

    private fun handleViewIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val url = intent.dataString
            if (!url.isNullOrBlank()) {
                viewModel.handleIncomingUrl(url)
            }
        }
    }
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
    val adFilterState by viewModel.adFilterState.collectAsStateWithLifecycle()
    val customBlockRules by viewModel.customBlockRules.collectAsStateWithLifecycle()
    val longPressTarget by viewModel.longPressTarget.collectAsStateWithLifecycle()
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
        viewModel.closeSheet()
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

    val activeTab = state.activeTab
    val activeUrl = activeTab?.url ?: UrlUtils.HOME_URL

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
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
                onAddressFocusChange = { editing -> isEditingAddress = editing },
                onSubmitAddress = { input -> viewModel.submitOmnibox(input) },
                onShieldClick = { viewModel.openSheet(BrowserSheet.SHIELD) },
                onBookmarkToggle = { viewModel.toggleBookmarkForCurrentPage() },
                onReloadOrStop = { viewModel.reloadOrStop() },
            )
        },
        bottomBar = {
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
            BrowserBottomBar(
                canGoBack = state.activeLiveState.canGoBack && !UrlUtils.isHomeUrl(activeUrl),
                canGoForward = state.activeLiveState.canGoForward && !UrlUtils.isHomeUrl(activeUrl),
                canSaveManga = UrlUtils.isHttpOrHttps(activeUrl),
                mangaJobActive = jobActive,
                mangaJobProgressText = progressText,
                tabCount = state.tabs.size.coerceAtLeast(1),
                onBack = { viewModel.goBack() },
                onForward = { viewModel.goForward() },
                onHome = {
                    isEditingAddress = false
                    viewModel.goHome()
                },
                onSaveMangaClick = { viewModel.openMangaCapture() },
                onTabsClick = { viewModel.openSheet(BrowserSheet.TABS) },
                onMenuClick = { viewModel.openSheet(BrowserSheet.MENU) },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            PopupBlockedBanner(
                blockedEvent = state.activeLiveState.lastBlockedEvent,
                onAllowOnce = { viewModel.allowBlockedOnce() },
                onDismiss = { viewModel.dismissBlockedBanner() },
            )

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
        }
    }

    when (state.activeSheet) {
        BrowserSheet.NONE -> Unit

        BrowserSheet.TABS -> TabsBottomSheet(
            tabs = state.tabs,
            activeTabId = state.activeTabId,
            onSelectTab = { viewModel.switchTab(it) },
            onCloseTab = { viewModel.closeTab(it) },
            onNewTab = { viewModel.openNewTab() },
            onDismiss = { viewModel.closeSheet() },
        )

        BrowserSheet.MENU -> BrowserMenuSheet(
            currentUrl = activeUrl,
            isBookmarked = state.isCurrentPageBookmarked,
            isDesktopMode = activeTab?.isDesktopMode ?: false,
            isGlobalAdBlockEnabled = state.settings.globalAdBlockEnabled,
            isSiteAdBlockEnabled = state.isAdBlockEnabledForCurrentSite,
            mangaJobActive = mangaState.isJobActiveInBackground,
            onSaveMangaClick = { viewModel.openMangaCapture() },
            onOpenLibraryClick = { viewModel.openMangaLibrary() },
            onToggleBookmark = { viewModel.toggleBookmarkForCurrentPage() },
            onOpenSheet = { sheet -> viewModel.openSheet(sheet) },
            onToggleDesktopMode = { viewModel.toggleDesktopMode() },
            onToggleSiteAdBlock = { enabled -> viewModel.toggleSiteAdBlock(enabled) },
            onDismiss = { viewModel.closeSheet() },
        )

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
            onChooseMangaLibraryFolder = { viewModel.requestSafFolderPicker() },
            onChooseConverterOutputFolder = { viewModel.requestConverterOutputFolderPicker() },
            onResetConverterOutputFolder = { viewModel.resetConverterOutputFolder() },
            onClearHistory = { viewModel.clearHistory() },
            onClearCache = { viewModel.clearCache() },
            onClearCookies = { viewModel.clearCookies() },
            onClearAllData = { viewModel.clearAllBrowsingData() },
            onDismiss = { viewModel.closeSheet() },
        )
    }

    if (libraryState.isLibraryOpen && !readerState.isOpen) {
        MangaLibraryScreen(
            state = libraryState,
            quickConverterState = quickConverterState,
            seriesEditState = seriesEditState,
            cbzReformatState = cbzReformatState,
            onClose = { viewModel.libraryCoordinator.closeLibrary() },
            onSearchQueryChange = { q -> viewModel.libraryCoordinator.updateSearchQuery(q) },
            onChooseFolder = { viewModel.requestSafFolderPicker() },
            onRefresh = { viewModel.libraryCoordinator.refreshLibrary() },
            onImportZipClick = { viewModel.requestZipPicker() },
            onQuickConverterClick = { viewModel.openQuickConverter() },
            onCbzReformatClick = { viewModel.openCbzReformat() },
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
            onToggleItem = { id -> viewModel.quickConverterCoordinator.toggleItemSelected(id) },
            onSelectAll = { all -> viewModel.quickConverterCoordinator.setAllSelected(all) },
            onPickSourceFolder = { viewModel.requestQuickConverterSourcePicker() },
            onPickOutputFolder = { viewModel.requestConverterOutputFolderPicker() },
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
}
