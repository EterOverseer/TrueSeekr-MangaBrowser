package com.example.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.R
import com.example.browser.AdBlockEngine
import com.example.browser.AdFilterController
import com.example.browser.AdFilterUiState
import com.example.browser.AddFilterResult
import com.example.browser.BlockReason
import com.example.browser.BlockedEvent
import com.example.browser.BrowserBarDesignConfig
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.BrowserCustomLayoutManager
import com.example.browser.BrowserWebViewFactory
import com.example.browser.DownloadController
import com.example.browser.DownloadItemUi
import com.example.browser.EnqueueDownloadResult
import com.example.browser.MenuAnimationSpeed
import com.example.browser.MenuStyle
import com.example.browser.NavigationDecision
import com.example.browser.PageErrorInfo
import com.example.browser.PopupRedirectGuard
import com.example.browser.SearchEngine
import com.example.browser.SslFailureInfo
import com.example.browser.TabGroupManager
import com.example.browser.TabRuntime
import com.example.browser.TabSheetEntry
import com.example.browser.TabStripDropAction
import com.example.browser.TabStripEntry
import com.example.browser.TabWorkspaceState
import com.example.browser.UrlSchemeKind
import com.example.browser.UrlUtils
import com.example.browser.WebLongPressMenuSpec
import com.example.browser.WebLongPressTarget
import com.example.browser.WebViewCallbacks
import com.example.browser.WebViewStateCodec
import com.example.data.backup.BackupAdFilterRecord
import com.example.data.backup.BackupCountsSummary
import com.example.data.backup.BackupInvalidReason
import com.example.data.backup.BackupParseResult
import com.example.data.backup.BrowserBackupSnapshot
import com.example.data.backup.BrowserBackupZipCodec
import com.example.data.backup.ImportMode
import com.example.data.db.BookmarkEntity
import com.example.data.db.BrowserDatabase
import com.example.data.db.CustomBlockRuleEntity
import com.example.data.db.DownloadEntity
import com.example.data.db.HistoryEntity
import com.example.data.db.MangaTagEntity
import com.example.data.db.SeriesPresetEntity
import com.example.data.db.TabEntity
import com.example.data.db.TabGroupEntity
import com.example.data.prefs.BrowserPreferences
import com.example.data.prefs.BrowserSettingsState
import com.example.data.repository.BrowserRepository
import com.example.data.workspace.WorkspaceDataManager
import com.example.manga.CbzChapterItem
import com.example.manga.CbzReformatCoordinator
import com.example.manga.CbzReformatUiState
import com.example.manga.CompareAndDeleteCoordinator
import com.example.manga.CompareAndDeleteUiState
import com.example.manga.DefaultDirectoryKind
import com.example.manga.DirectoryAccessStatus
import com.example.manga.DirectoryHealthChecker
import com.example.manga.DirectoryHealthSnapshot
import com.example.manga.DirectoryMutationResult
import com.example.manga.ExcluderViewerCoordinator
import com.example.manga.ExcluderViewerUiState
import com.example.manga.ImageInspector
import com.example.manga.QuickMoveFailedCoordinator
import com.example.manga.QuickMoveFailedUiState
import com.example.manga.SeriesMoveCasCoordinator
import com.example.manga.SeriesMoveCasUiState
import com.example.manga.LibraryDirectoryEntry
import com.example.manga.LibraryDirectoryConfig
import com.example.manga.LibraryDirectoryManager
import com.example.manga.LibrarySeriesGroup
import com.example.manga.MangaCaptureCoordinator
import com.example.manga.MangaCaptureUiState
import com.example.manga.MangaImageDownloader
import com.example.manga.MangaLibraryCoordinator
import com.example.manga.MangaLibraryUiState
import com.example.manga.MangaReaderUiState
import com.example.manga.QuickConverterCoordinator
import com.example.manga.QuickConverterUiState
import com.example.manga.ReFixCoordinator
import com.example.manga.ReFixUiState
import com.example.manga.SafLibrarySaver
import com.example.manga.SeriesEditCoordinator
import com.example.manga.SeriesEditUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class BrowserSheet {
    NONE,
    TABS,
    MENU,
    BOOKMARKS,
    HISTORY,
    DOWNLOADS,
    SHIELD,
    SETTINGS,
    CUSTOM_LAYOUT,
    CUSTOM_DESIGN,
    PROCESS_CENTER,
}

data class TabLiveState(
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val blockedAdCount: Int = 0,
    val blockedPopupCount: Int = 0,
    val lastBlockedEvent: BlockedEvent? = null,
    val sslFailure: SslFailureInfo? = null,
    val pageError: PageErrorInfo? = null,
)

data class BrowserUiState(
    val initialized: Boolean = false,
    val tabs: List<TabEntity> = emptyList(),
    val tabGroups: List<TabGroupEntity> = emptyList(),
    val tabStripEntries: List<TabStripEntry> = emptyList(),
    val tabSheetEntries: List<TabSheetEntry> = emptyList(),
    val activeTabId: Long = -1L,
    val activeTab: TabEntity? = null,
    val activeLiveState: TabLiveState = TabLiveState(),
    val isCurrentPageBookmarked: Boolean = false,
    val isAdBlockEnabledForCurrentSite: Boolean = true,
    val settings: BrowserSettingsState = BrowserSettingsState(),
    val activeSheet: BrowserSheet = BrowserSheet.NONE,
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val history: List<HistoryEntity> = emptyList(),
    val downloads: List<DownloadItemUi> = emptyList(),
)

sealed interface BrowserUiEvent {
    data class ShowMessage(
        val message: String,
        val openDownloadsAction: Boolean = false,
        val switchTabId: Long? = null,
        val undoBlockRuleId: Long? = null,
    ) : BrowserUiEvent

    data class LaunchFileChooser(
        val callback: ValueCallback<Array<Uri>>,
        val params: WebChromeClient.FileChooserParams,
    ) : BrowserUiEvent

    data object LaunchSafFolderPicker : BrowserUiEvent
    data object LaunchZipPicker : BrowserUiEvent
    data class LaunchBackupExportPicker(val suggestedFileName: String) : BrowserUiEvent
    data class LaunchProcessLogExportPicker(val suggestedFileName: String) : BrowserUiEvent
    data object LaunchBackupImportPicker : BrowserUiEvent
    data object ClearAddressBarFocus : BrowserUiEvent
}

data class PendingImportConfirmation(
    val fileName: String,
    val snapshot: BrowserBackupSnapshot,
    val summary: BackupCountsSummary,
    val directoriesNeedingReconnectionCount: Int = 0,
    val smartPathPlan: com.example.data.backup.SmartPathRestorePlan? = null,
)

sealed interface LibraryDirectoryDialogState {
    data class AddName(
        val treeUri: String,
        val displayName: String,
    ) : LibraryDirectoryDialogState

    data class Edit(
        val entryId: String,
        val displayName: String,
        val pendingTreeUri: String?,
        val hasChangedLocation: Boolean = false,
        val isLocked: Boolean = false,
        val isSystemProtected: Boolean = false,
    ) : LibraryDirectoryDialogState

    data class RemoveConfirm(
        val entry: LibraryDirectoryEntry,
    ) : LibraryDirectoryDialogState
}

private sealed interface PendingSafRequest {
    data object MangaLibrary : PendingSafRequest
    data object InitialRootFolder : PendingSafRequest
    data object WorkspaceRootFolder : PendingSafRequest
    data object ConverterOutput : PendingSafRequest
    data object ExcluderManga : PendingSafRequest
    data object CbzReformatOutput : PendingSafRequest
    data object AddDirectory : PendingSafRequest
    data class EditDirectoryLocation(val entryId: String) : PendingSafRequest
    data class AssignSelectedDirectory(val entryId: String) : PendingSafRequest
    data class RemapBackupPath(val itemId: String) : PendingSafRequest
    data object RemapBackupRoot : PendingSafRequest
}

class BrowserViewModel(application: Application) : AndroidViewModel(application), WebViewCallbacks {
    private val appContext = application.applicationContext
    private val database = BrowserDatabase.getInstance(appContext)
    private val preferences = BrowserPreferences(appContext)
    private val repository = BrowserRepository(database, preferences)
    private val downloadController = DownloadController(appContext)

    val adBlockEngine: AdBlockEngine = AdBlockEngine.fromAssets(appContext)
    val adFilterController: AdFilterController = AdFilterController.getInstance(appContext)
    val adFilterState: StateFlow<AdFilterUiState> = adFilterController.uiState
    val popupRedirectGuard = PopupRedirectGuard()

    private val webViews = mutableMapOf<Long, WebView>()
    private val runtimes = mutableMapOf<Long, TabRuntime>()
    private val liveStatesFlow = MutableStateFlow<Map<Long, TabLiveState>>(emptyMap())
    private val activeSheetFlow = MutableStateFlow(BrowserSheet.NONE)
    private val initializedFlow = MutableStateFlow(false)
    private val downloadItemsFlow = MutableStateFlow<List<DownloadItemUi>>(emptyList())

    private val _events = MutableSharedFlow<BrowserUiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<BrowserUiEvent> = _events.asSharedFlow()

    val mangaCoordinator = MangaCaptureCoordinator(
        context = appContext,
        scope = viewModelScope,
        repository = repository,
        onNotify = { msg -> _events.tryEmit(BrowserUiEvent.ShowMessage(msg)) },
        onRequestSafFolderPicker = { _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker) },
        isUrlBlockedForPage = { requestUrl, pageUrl ->
            adFilterController.isRequestBlockedForScan(requestUrl, pageUrl, adBlockEngine)
        },
    )

    val mangaState: StateFlow<MangaCaptureUiState> = mangaCoordinator.state

    private val _schedulerNotificationMinIntervalMs = java.util.concurrent.atomic.AtomicLong(350L)

    val recentlyClosedTabsStore = com.example.browser.RecentlyClosedTabsStore(appContext)

    val processCenter: com.example.process.GlobalProcessCenter = com.example.process.GlobalProcessCenter(
        store = com.example.process.RepositoryProcessPersistenceStore(repository),
        scope = viewModelScope,
        onNotificationSummaryChanged = { summary ->
            com.example.manga.MangaBackgroundWorkCoordinator.syncFromProcessCenter(
                context = appContext,
                summary = summary,
                onCancelPrimaryJob = { jobId -> cancelProcessJob(jobId) },
                minUpdateIntervalMs = _schedulerNotificationMinIntervalMs.get(),
            )
        },
    )

    val processCenterState: StateFlow<com.example.process.ProcessCenterUiState> = processCenter.uiState

    private fun cancelProcessJob(jobId: String) {
        processCenter.requestCancel(jobId)
    }

    val mediaController: com.example.media.BrowserMediaController =
        com.example.media.BrowserMediaController.getInstance(appContext).also { ctrl ->
            ctrl.attachWebViewProvider { tabId -> webViews[tabId] }
            ctrl.attachKeepAliveListener { tabId, keepAlive ->
                (webViews[tabId] as? com.example.browser.BackgroundCapableWebView)
                    ?.setKeepAliveInBackground(keepAlive)
            }
        }
    val mediaState: StateFlow<com.example.media.BrowserMediaUiState> = mediaController.state
    private val mediaProbeMisses = ConcurrentHashMap<Long, Int>()
    private val workspaceSnapshotMutex = Mutex()
    @Volatile
    private var workspaceSyncReady = false

    val blockingLogEntries: StateFlow<List<com.example.browser.SanitizedBlockLogEntry>> =
        adFilterController.blockingLog.entries

    private val bgScope = (application as? com.example.TrueSeekrApplication)?.appBackgroundScope ?: viewModelScope

    val libraryCoordinator = MangaLibraryCoordinator(
        context = appContext,
        scope = bgScope,
        repository = repository,
        processCenter = processCenter,
    )

    val libraryState: StateFlow<MangaLibraryUiState> = libraryCoordinator.libraryState
    val readerState: StateFlow<MangaReaderUiState> = libraryCoordinator.readerState

    val quickConverterCoordinator = QuickConverterCoordinator(
        context = appContext,
        scope = bgScope,
        repository = repository,
        onNotify = { msg -> _events.tryEmit(BrowserUiEvent.ShowMessage(msg)) },
        onBatchCompleted = {
            if (libraryState.value.isLibraryOpen) {
                libraryCoordinator.refreshLibrary()
            }
        },
        processCenter = processCenter,
    )

    val quickConverterState: StateFlow<QuickConverterUiState> = quickConverterCoordinator.state

    val seriesEditCoordinator = SeriesEditCoordinator(
        context = appContext,
        scope = bgScope,
        repository = repository,
        onNotify = { msg -> _events.tryEmit(BrowserUiEvent.ShowMessage(msg)) },
        onSeriesEditCompleted = {
            if (libraryState.value.isLibraryOpen) {
                libraryCoordinator.refreshLibrary()
            }
        },
        processCenter = processCenter,
    )

    val seriesEditState: StateFlow<SeriesEditUiState> = seriesEditCoordinator.state

    val cbzReformatCoordinator = CbzReformatCoordinator(
        context = appContext,
        scope = bgScope,
        repository = repository,
        onNotify = { msg -> _events.tryEmit(BrowserUiEvent.ShowMessage(msg)) },
        onRequestOutputFolderPicker = { requestCbzReformatOutputFolderPicker() },
        onReformatCompleted = {
            if (libraryState.value.isLibraryOpen) {
                libraryCoordinator.refreshLibrary()
            }
        },
        processCenter = processCenter,
    )

    val cbzReformatState: StateFlow<CbzReformatUiState> = cbzReformatCoordinator.state

    val reFixCoordinator = ReFixCoordinator(
        context = appContext,
        scope = bgScope,
        repository = repository,
        onNotify = { msg -> _events.tryEmit(BrowserUiEvent.ShowMessage(msg)) },
        onCompleted = {
            if (libraryState.value.isLibraryOpen) {
                libraryCoordinator.refreshLibrary()
            }
        },
        processCenter = processCenter,
    )

    val reFixState: StateFlow<ReFixUiState> = reFixCoordinator.state

    val excluderViewerCoordinator = ExcluderViewerCoordinator(
        context = appContext,
        scope = bgScope,
        repository = repository,
        onNotify = { msg -> _events.tryEmit(BrowserUiEvent.ShowMessage(msg)) },
        processCenter = processCenter,
    )

    val excluderViewerState: StateFlow<ExcluderViewerUiState> = excluderViewerCoordinator.state

    val compareAndDeleteCoordinator = CompareAndDeleteCoordinator(
        context = appContext,
        scope = bgScope,
        repository = repository,
        onNotify = { msg -> _events.tryEmit(BrowserUiEvent.ShowMessage(msg)) },
        onLibraryChanged = {
            if (libraryState.value.isLibraryOpen) {
                libraryCoordinator.refreshLibrary()
            }
        },
        processCenter = processCenter,
    )

    val compareAndDeleteState: StateFlow<CompareAndDeleteUiState> =
        compareAndDeleteCoordinator.state

    val quickMoveFailedCoordinator = QuickMoveFailedCoordinator(
        context = appContext,
        scope = bgScope,
        repository = repository,
        onNotify = { msg -> _events.tryEmit(BrowserUiEvent.ShowMessage(msg)) },
        onCompleted = {
            if (libraryState.value.isLibraryOpen) {
                libraryCoordinator.refreshLibrary()
            }
        },
        processCenter = processCenter,
    )

    val quickMoveFailedState: StateFlow<QuickMoveFailedUiState> =
        quickMoveFailedCoordinator.state

    val mangaEnhancementManager = com.example.manga.enhancer.MangaEnhancementManager(
        context = appContext,
        scope = bgScope,
        processCenter = processCenter,
        onNotify = { msg -> _events.tryEmit(BrowserUiEvent.ShowMessage(msg)) },
        onLibraryChanged = {
            if (libraryState.value.isLibraryOpen) {
                libraryCoordinator.refreshLibrary()
            }
        },
        onConfigChanged = { nextCfg ->
            viewModelScope.launch {
                repository.setEnhancerConfigJson(nextCfg.toJson())
            }
        },
        onModelsMetadataChanged = { metadataJson ->
            viewModelScope.launch {
                repository.setEnhancerModelsMetadataJson(metadataJson)
            }
        },
    )

    val enhancerState: StateFlow<com.example.manga.enhancer.MangaEnhancerUiState> =
        mangaEnhancementManager.uiState

    val seriesMoveCasCoordinator = SeriesMoveCasCoordinator(
        context = appContext,
        scope = viewModelScope,
        repository = repository,
        onNotify = { msg -> _events.tryEmit(BrowserUiEvent.ShowMessage(msg)) },
        onBatchCompleted = {
            libraryCoordinator.exitSelectionMode()
            if (libraryState.value.isLibraryOpen) {
                libraryCoordinator.refreshLibrary()
            }
        },
        processCenter = processCenter,
    )

    val seriesMoveCasState: StateFlow<SeriesMoveCasUiState> =
        seriesMoveCasCoordinator.state

    val duplicateScannerCoordinator = com.example.manga.CbzDuplicateScannerCoordinator(
        context = appContext,
        scope = bgScope,
        repository = repository,
        processCenter = processCenter,
        onCompletedRefresh = {
            if (libraryState.value.isLibraryOpen) {
                libraryCoordinator.refreshLibrary()
            }
        },
    )

    val duplicateScannerState: StateFlow<com.example.manga.DuplicateScannerUiState> =
        duplicateScannerCoordinator.state

    fun openCompareAndDelete() {
        val current = libraryState.value
        val selectedEntry = current.directories.firstOrNull { it.id == current.selectedDirectoryId }
        if (selectedEntry?.defaultKind != DefaultDirectoryKind.DESTINATION) return
        duplicateScannerCoordinator.open(
            initialTab = com.example.manga.DuplicateManagerTab.COMPARE_WITH_LIBRARY,
        )
        compareAndDeleteCoordinator.openWithoutScanning()
    }

    fun openQuickMoveFailed() {
        val current = libraryState.value
        val selectedEntry = current.directories.firstOrNull { it.id == current.selectedDirectoryId }
        quickMoveFailedCoordinator.openAndScan(
            currentDirectory = selectedEntry,
            currentTreeUri = current.selectedEffectiveTreeUri,
        )
    }

    fun openMoveSelectedCbz() {
        val selected = libraryCoordinator.getSelectedCbzChapters()
        seriesMoveCasCoordinator.openMovePicker(
            selectedChapters = selected,
            currentTreeUri = libraryState.value.selectedEffectiveTreeUri,
        )
    }

    fun openCasSelectedCbz() {
        val selected = libraryCoordinator.getSelectedCbzChapters()
        seriesMoveCasCoordinator.openCasDialog(
            selectedChapters = selected,
            currentTreeUri = libraryState.value.selectedEffectiveTreeUri,
        )
    }

    fun openEnhanceSelectedCbz() {
        val selected = libraryCoordinator.getSelectedCbzChapters()
        libraryCoordinator.exitSelectionMode()
        mangaEnhancementManager.openCenter(preselectedChapters = selected)
    }

    fun openEnhancementCenter() {
        mangaEnhancementManager.openCenter()
    }

    private val _longPressTarget = MutableStateFlow<WebLongPressTarget?>(null)
    val longPressTarget: StateFlow<WebLongPressTarget?> = _longPressTarget.asStateFlow()

    private val _directoryDialogState = MutableStateFlow<LibraryDirectoryDialogState?>(null)
    val directoryDialogState: StateFlow<LibraryDirectoryDialogState?> =
        _directoryDialogState.asStateFlow()

    private val _pendingImportConfirmation = MutableStateFlow<PendingImportConfirmation?>(null)
    val pendingImportConfirmation: StateFlow<PendingImportConfirmation?> =
        _pendingImportConfirmation.asStateFlow()

    private val _openTabsSheetInGroupOrganizer = MutableStateFlow(false)
    val openTabsSheetInGroupOrganizer: StateFlow<Boolean> =
        _openTabsSheetInGroupOrganizer.asStateFlow()

    private val _directoryHealth = MutableStateFlow(
        DirectoryHealthChecker.evaluate(appContext, BrowserSettingsState()),
    )
    val directoryHealth: StateFlow<DirectoryHealthSnapshot> = _directoryHealth.asStateFlow()

    private val _showInitialSetup = MutableStateFlow(false)
    val showInitialSetup: StateFlow<Boolean> = _showInitialSetup.asStateFlow()

    val customBlockRules: StateFlow<List<CustomBlockRuleEntity>> = repository.customBlockRules
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var pendingSafRequest: PendingSafRequest = PendingSafRequest.MangaLibrary

    val seriesPresets: StateFlow<List<SeriesPresetEntity>> = repository.seriesPresets
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mangaTags: StateFlow<List<MangaTagEntity>> = repository.mangaTags
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var blockedEventCounter = 0L

    private val tabWorkspaceFlow = combine(
        repository.tabs,
        repository.tabGroups,
    ) { tabs, groups ->
        TabGroupManager.normalize(tabs, groups)
    }

    private val baseStateFlow = combine(
        initializedFlow,
        tabWorkspaceFlow,
        repository.activeTabId,
        liveStatesFlow,
        repository.settings,
    ) { initialized, workspace, activeTabId, liveMap, settings ->
        BaseTuple(initialized, workspace, activeTabId, liveMap, settings)
    }

    private val auxStateFlow = combine(
        activeSheetFlow,
        repository.bookmarks,
        repository.history,
        repository.siteAdBlockOverrides,
        downloadItemsFlow,
    ) { sheet, bookmarks, history, siteOverrides, downloads ->
        AuxTuple(sheet, bookmarks, history, siteOverrides, downloads)
    }

    val uiState: StateFlow<BrowserUiState> = combine(baseStateFlow, auxStateFlow) { base, aux ->
        val workspace = base.workspace
        val tabs = workspace.tabs
        val groups = workspace.groups
        val resolvedActiveId = when {
            tabs.any { it.id == base.activeTabId } -> base.activeTabId
            tabs.isNotEmpty() -> tabs.first().id
            else -> -1L
        }
        val activeTab = tabs.firstOrNull { it.id == resolvedActiveId }
        val activeLive = liveMapOrDefault(base.liveMap, resolvedActiveId)
        val currentUrl = activeTab?.url.orEmpty()
        val isBookmarked =
            UrlUtils.isHttpOrHttps(currentUrl) && aux.bookmarks.any { it.url == currentUrl }
        val isSiteAdBlockOn = if (!base.settings.globalAdBlockEnabled) {
            false
        } else {
            val hostKey = AdBlockEngine.normalizeSiteKey(currentUrl)
            if (hostKey.isEmpty()) true else aux.siteOverrides[hostKey] ?: true
        }

        BrowserUiState(
            initialized = base.initialized,
            tabs = tabs,
            tabGroups = groups,
            tabStripEntries = TabGroupManager.buildStripEntries(workspace, resolvedActiveId),
            tabSheetEntries = TabGroupManager.buildSheetEntries(workspace, resolvedActiveId),
            activeTabId = resolvedActiveId,
            activeTab = activeTab,
            activeLiveState = activeLive,
            isCurrentPageBookmarked = isBookmarked,
            isAdBlockEnabledForCurrentSite = isSiteAdBlockOn,
            settings = base.settings,
            activeSheet = aux.sheet,
            bookmarks = aux.bookmarks,
            history = aux.history,
            downloads = aux.downloads,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = BrowserUiState(),
    )

    init {
        viewModelScope.launch {
            initializedFlow.first { it }
            workspaceSyncReady = false
            var settings = repository.settings.first()
            if (settings.workspaceFolderUri.isBlank() && settings.mangaLibraryUri.isNotBlank()) {
                val legacyParent = WorkspaceDataManager.legacyRootTreeUriFromMangaFolder(
                    appContext,
                    settings.mangaLibraryUri,
                )
                if (legacyParent != null) {
                    val migrationResult = withContext(Dispatchers.IO) {
                        WorkspaceDataManager.ensureWorkspaceTreeUriWithStatus(appContext, legacyParent)
                    }
                    val migratedWorkspace = migrationResult?.treeUri?.toString().orEmpty()
                    if (migratedWorkspace.isNotBlank()) {
                        repository.setWorkspaceFolderUri(migratedWorkspace)
                        settings = repository.settings.first()
                        if (migrationResult?.created == true) {
                            _events.tryEmit(
                                BrowserUiEvent.ShowMessage(appContext.getString(R.string.workspace_created_notice)),
                            )
                        }
                    }
                }
            }
            try {
                if (settings.workspaceFolderUri.isNotBlank()) {
                    restoreWorkspaceIfFreshInstall(settings.workspaceFolderUri)
                }
            } catch (error: Exception) {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        "ไม่สามารถกู้คืน Workspace 2seekr ได้: ${error.message.orEmpty().take(120)}",
                    ),
                )
            } finally {
                workspaceSyncReady = true
            }
            persistWorkspaceSnapshot()
        }

        viewModelScope.launch {
            val saveTriggers = merge(
                repository.settings.drop(1).map { Unit },
                repository.tabs.drop(1).map { Unit },
                repository.bookmarks.drop(1).map { Unit },
                repository.history.drop(1).map { Unit },
                repository.seriesPresets.drop(1).map { Unit },
                repository.mangaTags.drop(1).map { Unit },
                repository.customBlockRules.drop(1).map { Unit },
                repository.readingProgressMap.drop(1).map { Unit },
                repository.siteAdBlockOverrides.drop(1).map { Unit },
            )
            saveTriggers.collectLatest {
                delay(1_500L)
                if (workspaceSyncReady) persistWorkspaceSnapshot()
            }
        }

        viewModelScope.launch {
            while (isActive) {
                delay(30_000L)
                if (workspaceSyncReady) persistWorkspaceSnapshot()
            }
        }
    }

    init {
        viewModelScope.launch {
            // Sync initial settings & per-site overrides into engines
            val initialSettings = repository.settings.first()
            val initialSchedulerPolicy = com.example.process.JobConcurrencyPolicy.fromJson(initialSettings.schedulerPolicyJson)
            _schedulerNotificationMinIntervalMs.set(initialSchedulerPolicy.notificationMinUpdateIntervalMs)
            processCenter.applyPreferences(
                autoCollapseOnComplete = initialSettings.processCenterAutoCollapseOnComplete,
                logRetentionDays = initialSettings.processCenterLogRetentionDays,
                policy = initialSchedulerPolicy,
                notificationsEnabled = initialSettings.schedulerNotificationsEnabled,
            )
            mangaEnhancementManager.applyConfigFromPreferences(initialSettings.enhancerConfigJson)
            if (initialSettings.enhancerModelsMetadataJson.isNotBlank()) {
                mangaEnhancementManager.restoreMetadataFromBackup(initialSettings.enhancerModelsMetadataJson)
            }
            processCenter.initializeAndRecoverOnStartup()
            // Re-register durable user-checkpoint actions after Process Center has restored Room jobs.
            reFixCoordinator.restoreWaitingWorkflowOnStartup()
            quickMoveFailedCoordinator.restoreWaitingWorkflowOnStartup()
            compareAndDeleteCoordinator.restoreWaitingWorkflowOnStartup()
            duplicateScannerCoordinator.restoreWaitingWorkflowOnStartup()
            cbzReformatCoordinator.restoreWaitingWorkflowOnStartup()
            viewModelScope.launch {
                repository.settings.collect { latest ->
                    val latestPolicy = com.example.process.JobConcurrencyPolicy.fromJson(latest.schedulerPolicyJson)
                    _schedulerNotificationMinIntervalMs.set(latestPolicy.notificationMinUpdateIntervalMs)
                    processCenter.applyPreferences(
                        autoCollapseOnComplete = latest.processCenterAutoCollapseOnComplete,
                        logRetentionDays = latest.processCenterLogRetentionDays,
                        policy = latestPolicy,
                        notificationsEnabled = latest.schedulerNotificationsEnabled,
                    )
                }
            }
            adBlockEngine.globalEnabled = initialSettings.globalAdBlockEnabled
            adFilterController.setGlobalEnabled(initialSettings.globalAdBlockEnabled)
            val initialMode = com.example.browser.AdBlockProtectionMode.fromId(initialSettings.adBlockProtectionMode)
            val initialFreq = com.example.browser.FilterUpdateFrequency.fromId(initialSettings.filterUpdateFrequency)
            adFilterController.protectionMode = initialMode
            adFilterController.cosmeticFilteringEnabled = initialSettings.adBlockCosmeticFiltering
            adFilterController.trackingProtectionEnabled = initialSettings.adBlockTrackingProtection
            popupRedirectGuard.enabled = initialSettings.popupBlockerEnabled
            popupRedirectGuard.protectionMode = initialMode
            popupRedirectGuard.redirectBlockingEnabled = initialSettings.adBlockRedirectBlocking
            popupRedirectGuard.externalAppBlockingEnabled = initialSettings.adBlockExternalAppBlocking
            mediaController.applyPreferences(
                autoDetect = initialSettings.mediaAutoDetectEnabled,
                backgroundPlayback = initialSettings.mediaBackgroundPlaybackEnabled,
                showMiniControls = initialSettings.mediaMiniControlsEnabled,
            )
            adBlockEngine.updateSiteOverrides(repository.getSiteOverridesOnce())
            adBlockEngine.updateCustomBlockRules(repository.getCustomBlockRulesOnce())
            if (initialSettings.globalAdBlockEnabled && adFilterController.isAutoUpdateDue(initialFreq)) {
                bgScope.launch {
                    adFilterController.updateAllFiltersWithProcessCenter(
                        processCenter = processCenter,
                        reasonLabel = "Scheduled filter update (${initialFreq.id})",
                    )
                }
            }

            // Restore tabs or create default home tab
            val existingTabs = repository.getTabsOnce()
            if (existingTabs.isEmpty()) {
                val startUrl = resolveHomeDestination(initialSettings.homepageUrl)
                val firstTab = TabEntity(
                    id = System.currentTimeMillis(),
                    url = startUrl,
                    title = appContext.getString(R.string.tabs_home_title),
                    position = 0,
                )
                repository.upsertTab(firstTab)
                repository.setActiveTabId(firstTab.id)
            } else {
                val savedActive = repository.activeTabId.first()
                if (existingTabs.none { it.id == savedActive }) {
                    repository.setActiveTabId(existingTabs.first().id)
                }
            }
            val startupHealth = DirectoryHealthChecker.evaluate(appContext, initialSettings)
            _directoryHealth.value = startupHealth
            if (!initialSettings.initialSetupCompleted || startupHealth.anyConfiguredNeedsReconnection) {
                _showInitialSetup.value = true
            }
            initializedFlow.value = true
        }

        viewModelScope.launch {
            repository.settings.collect { settings ->
                val mode = com.example.browser.AdBlockProtectionMode.fromId(settings.adBlockProtectionMode)
                adBlockEngine.globalEnabled = settings.globalAdBlockEnabled
                adFilterController.setGlobalEnabled(settings.globalAdBlockEnabled)
                adFilterController.protectionMode = mode
                adFilterController.cosmeticFilteringEnabled = settings.adBlockCosmeticFiltering
                adFilterController.trackingProtectionEnabled = settings.adBlockTrackingProtection
                popupRedirectGuard.enabled = settings.popupBlockerEnabled
                popupRedirectGuard.protectionMode = mode
                popupRedirectGuard.redirectBlockingEnabled = settings.adBlockRedirectBlocking
                popupRedirectGuard.externalAppBlockingEnabled = settings.adBlockExternalAppBlocking
                mediaController.applyPreferences(
                    autoDetect = settings.mediaAutoDetectEnabled,
                    backgroundPlayback = settings.mediaBackgroundPlaybackEnabled,
                    showMiniControls = settings.mediaMiniControlsEnabled,
                )
                webViews.values.forEach { webView ->
                    runCatching {
                        webView.settings.mediaPlaybackRequiresUserGesture = !settings.mediaBackgroundPlaybackEnabled
                        if (!settings.mediaBackgroundPlaybackEnabled) {
                            (webView as? com.example.browser.BackgroundCapableWebView)
                                ?.setKeepAliveInBackground(false)
                        }
                    }
                }
                _directoryHealth.value = DirectoryHealthChecker.evaluate(appContext, settings)
            }
        }

        viewModelScope.launch {
            adFilterController.dirtyCount.drop(1).collect {
                webViews.values.forEach { it.clearCache(false) }
            }
        }

        viewModelScope.launch {
            repository.siteAdBlockOverrides.collect { overrides ->
                adBlockEngine.updateSiteOverrides(overrides)
            }
        }

        viewModelScope.launch {
            repository.customBlockRules.collect { rules ->
                adBlockEngine.updateCustomBlockRules(rules)
            }
        }

        viewModelScope.launch {
            while (isActive) {
                if (mediaController.state.value.autoDetectEnabled) {
                    probeActiveTabMedia()
                }
                // Keep the foreground source responsive when Android backgrounds the Activity.
                // A shorter cadence reduces the chance that the MediaSession starts after Home is pressed.
                delay(if (mediaController.state.value.isActive) 500L else 650L)
            }
        }

        // Poll real DownloadManager statuses while Downloads sheet is open or items are active
        viewModelScope.launch {
            repository.downloads.collect { records ->
                refreshDownloadStatuses(records)
            }
        }

        viewModelScope.launch {
            while (isActive) {
                if (activeSheetFlow.value == BrowserSheet.DOWNLOADS ||
                    downloadItemsFlow.value.any {
                        it.status == com.example.browser.DownloadStatus.PENDING ||
                            it.status == com.example.browser.DownloadStatus.RUNNING
                    }
                ) {
                    val currentRecords = repository.downloads.first()
                    refreshDownloadStatuses(currentRecords)
                }
                delay(1000L)
            }
        }
    }

    private suspend fun refreshDownloadStatuses(records: List<DownloadEntity>) {
        val statuses = withContext(Dispatchers.IO) {
            downloadController.queryDownloadStatuses(records)
        }
        downloadItemsFlow.value = statuses
    }

    fun getOrCreateWebView(tab: TabEntity): WebView {
        webViews[tab.id]?.let { return it }

        val runtime = runtimes.getOrPut(tab.id) {
            TabRuntime(tabId = tab.id, initialUrl = tab.url)
        }
        val created = BrowserWebViewFactory.create(
            context = appContext,
            runtime = runtime,
            isDesktopMode = tab.isDesktopMode,
            allowBackgroundMediaPlayback = mediaController.state.value.backgroundPlaybackEnabled,
            adBlockEngine = adBlockEngine,
            adFilterController = adFilterController,
            popupRedirectGuard = popupRedirectGuard,
            callbacks = this,
        )
        webViews[tab.id] = created

        if (!UrlUtils.isHomeUrl(tab.url)) {
            runtime.markExplicitNavigation()
            val restored = WebViewStateCodec.restoreFromBytes(created, tab.savedStateBlob)
            if (!restored) {
                created.loadUrl(tab.url)
            } else {
                updateLiveState(tab.id) {
                    it.copy(
                        canGoBack = created.canGoBack(),
                        canGoForward = created.canGoForward(),
                    )
                }
            }
        }
        return created
    }

    fun handleIncomingUrl(url: String) {
        if (!UrlUtils.isHttpOrHttps(url)) return
        viewModelScope.launch {
            openNewTab(initialUrl = url)
        }
    }

    fun submitOmnibox(rawInput: String) {
        val active = uiState.value.activeTab ?: return
        val settings = uiState.value.settings
        val resolvedUrl = UrlUtils.resolveInputToUrl(rawInput, settings.searchEngine)
        navigateTab(active.id, resolvedUrl)
    }

    fun navigateTab(tabId: Long, url: String) {
        viewModelScope.launch {
            val tab = uiState.value.tabs.firstOrNull { it.id == tabId } ?: return@launch
            val runtime = runtimes.getOrPut(tabId) { TabRuntime(tabId, url) }
            runtime.clearInteractionSignals()
            runtime.markExplicitNavigation()
            runtime.currentPageUrl = url

            updateLiveState(tabId) {
                it.copy(
                    sslFailure = null,
                    pageError = null,
                    lastBlockedEvent = null,
                    blockedAdCount = 0,
                )
            }

            if (UrlUtils.isHomeUrl(url)) {
                repository.upsertTab(
                    tab.copy(
                        url = UrlUtils.HOME_URL,
                        title = appContext.getString(R.string.tabs_home_title),
                        lastAccessedAt = System.currentTimeMillis(),
                        savedStateBlob = null,
                    ),
                )
                webViews[tabId]?.apply {
                    stopLoading()
                    loadUrl("about:blank")
                }
            } else {
                repository.upsertTab(
                    tab.copy(
                        url = url,
                        lastAccessedAt = System.currentTimeMillis(),
                    ),
                )
                getOrCreateWebView(tab).loadUrl(url)
            }
        }
    }

    fun goBack() {
        val active = uiState.value.activeTab ?: return
        val webView = webViews[active.id] ?: return
        if (webView.canGoBack()) {
            runtimes[active.id]?.markExplicitNavigation()
            updateLiveState(active.id) { it.copy(sslFailure = null, pageError = null) }
            webView.goBack()
        }
    }

    fun goForward() {
        val active = uiState.value.activeTab ?: return
        val webView = webViews[active.id] ?: return
        if (webView.canGoForward()) {
            runtimes[active.id]?.markExplicitNavigation()
            updateLiveState(active.id) { it.copy(sslFailure = null, pageError = null) }
            webView.goForward()
        }
    }

    fun reloadOrStop() {
        val active = uiState.value.activeTab ?: return
        if (UrlUtils.isHomeUrl(active.url)) return
        val webView = webViews[active.id] ?: return
        if (uiState.value.activeLiveState.isLoading) {
            webView.stopLoading()
            updateLiveState(active.id) { it.copy(isLoading = false, progress = 0) }
        } else {
            runtimes[active.id]?.markExplicitNavigation()
            updateLiveState(active.id) { it.copy(sslFailure = null, pageError = null) }
            if (webView.url.isNullOrBlank() || webView.url == "about:blank") {
                webView.loadUrl(active.url)
            } else {
                webView.reload()
            }
        }
    }

    fun goHome() {
        val active = uiState.value.activeTab ?: return
        val destination = resolveHomeDestination(uiState.value.settings.homepageUrl)
        navigateTab(active.id, destination)
    }

    fun openNewTab(initialUrl: String? = null) {
        viewModelScope.launch {
            val currentTabs = uiState.value.tabs
            val nextPosition = (currentTabs.maxOfOrNull { it.position } ?: -1) + 1
            val url = initialUrl ?: resolveHomeDestination(uiState.value.settings.homepageUrl)
            val title = if (UrlUtils.isHomeUrl(url)) {
                appContext.getString(R.string.tabs_home_title)
            } else {
                UrlUtils.displayHostOrUrl(url)
            }
            val newTab = TabEntity(
                id = System.currentTimeMillis() + nextPosition,
                url = url,
                title = title,
                position = nextPosition,
            )
            repository.upsertTab(newTab)
            repository.setActiveTabId(newTab.id)
            activeSheetFlow.value = BrowserSheet.NONE
        }
    }

    fun switchTab(tabId: Long) {
        viewModelScope.launch {
            repository.setActiveTabId(tabId)
            activeSheetFlow.value = BrowserSheet.NONE
        }
    }

    fun closeTab(tabId: Long) {
        viewModelScope.launch {
            val currentTabs = repository.getTabsOnce()
            val currentGroups = repository.getTabGroupsOnce()
            val closingTab = currentTabs.firstOrNull { it.id == tabId }
            if (closingTab != null) {
                recentlyClosedTabsStore.record(
                    url = closingTab.url,
                    title = closingTab.title,
                    isDesktopMode = closingTab.isDesktopMode,
                    previousGroupId = closingTab.groupId,
                    previousPosition = closingTab.position,
                )
            }

            webViews.remove(tabId)?.apply {
                stopLoading()
                destroy()
            }
            runtimes.remove(tabId)
            liveStatesFlow.update { it - tabId }

            val remainingRaw = currentTabs.filterNot { it.id == tabId }
            val normalized = TabGroupManager.normalize(remainingRaw, currentGroups)
            if (normalized.tabs.isEmpty()) {
                val homeUrl = resolveHomeDestination(uiState.value.settings.homepageUrl)
                val replacement = TabEntity(
                    id = System.currentTimeMillis(),
                    url = homeUrl,
                    title = appContext.getString(R.string.tabs_home_title),
                    position = 0,
                )
                repository.saveTabWorkspace(
                    state = TabWorkspaceState(tabs = listOf(replacement), groups = emptyList()),
                    deletedTabIds = listOf(tabId),
                )
                repository.setActiveTabId(replacement.id)
            } else {
                repository.saveTabWorkspace(
                    state = normalized,
                    deletedTabIds = listOf(tabId),
                )
                if (uiState.value.activeTabId == tabId) {
                    repository.setActiveTabId(normalized.tabs.last().id)
                }
            }
        }
    }

    fun restoreMostRecentlyClosedTab() {
        viewModelScope.launch {
            val entry = recentlyClosedTabsStore.popMostRecent()
            if (entry == null) {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(appContext.getString(R.string.tabs_restore_empty)),
                )
                return@launch
            }
            val currentTabs = repository.getTabsOnce()
            val currentGroups = repository.getTabGroupsOnce()
            val validGroupId = entry.previousGroupId?.takeIf { gid ->
                currentGroups.any { it.id == gid }
            }
            val newId = System.currentTimeMillis().coerceAtLeast((currentTabs.maxOfOrNull { it.id } ?: 0L) + 1L)
            val restored = TabEntity(
                id = newId,
                url = entry.url,
                title = entry.title.ifBlank { UrlUtils.displayHostOrUrl(entry.url) },
                isDesktopMode = entry.isDesktopMode,
                position = entry.previousPosition.coerceIn(0, currentTabs.size),
                lastAccessedAt = System.currentTimeMillis(),
                groupId = validGroupId,
            )
            val mutable = currentTabs.sortedBy { it.position }.toMutableList()
            val insertAt = entry.previousPosition.coerceIn(0, mutable.size)
            mutable.add(insertAt, restored)
            val normalized = TabGroupManager.normalize(mutable, currentGroups)
            repository.saveTabWorkspace(normalized)
            repository.setActiveTabId(restored.id)
            activeSheetFlow.value = BrowserSheet.NONE
            _events.tryEmit(
                BrowserUiEvent.ShowMessage(
                    appContext.getString(R.string.tabs_restored_msg, restored.title),
                ),
            )
        }
    }

    fun applyTabStripDrop(draggedTabId: Long, action: TabStripDropAction) {
        viewModelScope.launch {
            val currentState = TabWorkspaceState(
                tabs = repository.getTabsOnce(),
                groups = repository.getTabGroupsOnce(),
            )
            val next = TabGroupManager.applyStripDrop(
                state = currentState,
                draggedTabId = draggedTabId,
                action = action,
                defaultGroupNameProvider = { num ->
                    appContext.getString(R.string.tab_group_default_name, num)
                },
            )
            repository.saveTabWorkspace(next)
        }
    }

    fun toggleTabGroupExpanded(groupId: Long) {
        viewModelScope.launch {
            val currentState = TabWorkspaceState(
                tabs = repository.getTabsOnce(),
                groups = repository.getTabGroupsOnce(),
            )
            val next = TabGroupManager.toggleGroupExpanded(currentState, groupId)
            repository.saveTabWorkspace(next)
        }
    }

    fun renameTabGroup(groupId: Long, newTitle: String) {
        viewModelScope.launch {
            val currentState = TabWorkspaceState(
                tabs = repository.getTabsOnce(),
                groups = repository.getTabGroupsOnce(),
            )
            val next = TabGroupManager.renameGroup(currentState, groupId, newTitle)
            repository.saveTabWorkspace(next)
        }
    }

    fun ungroupTabs(groupId: Long) {
        viewModelScope.launch {
            val currentState = TabWorkspaceState(
                tabs = repository.getTabsOnce(),
                groups = repository.getTabGroupsOnce(),
            )
            val next = TabGroupManager.ungroup(currentState, groupId)
            repository.saveTabWorkspace(next)
        }
    }

    fun closeTabGroup(groupId: Long) {
        viewModelScope.launch {
            val currentState = TabWorkspaceState(
                tabs = repository.getTabsOnce(),
                groups = repository.getTabGroupsOnce(),
            )
            val (next, closedTabIds) = TabGroupManager.closeGroup(currentState, groupId)
            closedTabIds.forEach { tid ->
                webViews.remove(tid)?.apply {
                    stopLoading()
                    destroy()
                }
                runtimes.remove(tid)
            }
            liveStatesFlow.update { map -> map - closedTabIds.toSet() }

            if (next.tabs.isEmpty()) {
                val homeUrl = resolveHomeDestination(uiState.value.settings.homepageUrl)
                val replacement = TabEntity(
                    id = System.currentTimeMillis(),
                    url = homeUrl,
                    title = appContext.getString(R.string.tabs_home_title),
                    position = 0,
                )
                repository.saveTabWorkspace(
                    state = TabWorkspaceState(tabs = listOf(replacement), groups = emptyList()),
                    deletedTabIds = closedTabIds,
                )
                repository.setActiveTabId(replacement.id)
            } else {
                repository.saveTabWorkspace(next, deletedTabIds = closedTabIds)
                if (uiState.value.activeTabId in closedTabIds) {
                    repository.setActiveTabId(next.tabs.last().id)
                }
            }
        }
    }

    fun openGroupOrganizerSheet() {
        _openTabsSheetInGroupOrganizer.value = true
        activeSheetFlow.value = BrowserSheet.TABS
    }

    fun clearGroupOrganizerLaunchFlag() {
        _openTabsSheetInGroupOrganizer.value = false
    }

    fun saveOrganizedTabWorkspace(organizedState: TabWorkspaceState) {
        viewModelScope.launch {
            val currentTabs = repository.getTabsOnce()
            val normalized = TabGroupManager.normalize(organizedState.tabs, organizedState.groups)
            val currentIds = currentTabs.map { it.id }.toSet()
            val nextIds = normalized.tabs.map { it.id }.toSet()
            val deletedTabIds = (currentIds - nextIds).toList()
            repository.saveTabWorkspace(normalized, deletedTabIds = deletedTabIds)
        }
    }

    fun toggleDesktopMode() {
        val active = uiState.value.activeTab ?: return
        val newMode = !active.isDesktopMode
        viewModelScope.launch {
            repository.updateTabDesktopMode(active.id, newMode)
            val webView = webViews[active.id]
            val runtime = runtimes[active.id]
            if (webView != null && runtime != null) {
                BrowserWebViewFactory.applyDesktopMode(webView, runtime, newMode)
                if (!UrlUtils.isHomeUrl(active.url)) {
                    runtime.markExplicitNavigation()
                    webView.loadUrl(active.url)
                }
            }
            val msgRes = if (newMode) R.string.desktop_mode_on else R.string.desktop_mode_off
            _events.tryEmit(BrowserUiEvent.ShowMessage(appContext.getString(msgRes)))
        }
    }

    fun toggleBookmarkForCurrentPage() {
        val active = uiState.value.activeTab ?: return
        if (!UrlUtils.isHttpOrHttps(active.url)) return
        viewModelScope.launch {
            val added = repository.toggleBookmark(active.url, active.title)
            val msgRes = if (added) R.string.bookmarks_added else R.string.bookmarks_removed
            _events.tryEmit(BrowserUiEvent.ShowMessage(appContext.getString(msgRes)))
        }
    }

    fun addBookmarkForCurrentPage() {
        val active = uiState.value.activeTab ?: return
        if (!UrlUtils.isHttpOrHttps(active.url)) return
        viewModelScope.launch {
            val added = repository.addBookmarkIfMissing(active.url, active.title)
            val msgRes = if (added) R.string.bookmarks_added else R.string.long_press_already_bookmarked
            _events.tryEmit(BrowserUiEvent.ShowMessage(appContext.getString(msgRes)))
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch {
            repository.deleteBookmark(id)
        }
    }

    fun deleteHistoryEntry(id: Long) {
        viewModelScope.launch {
            repository.deleteHistoryEntry(id)
        }
    }

    fun toggleSiteAdBlock(enabled: Boolean) {
        val active = uiState.value.activeTab ?: return
        val host = AdBlockEngine.normalizeSiteKey(active.url)
        if (host.isEmpty()) return
        viewModelScope.launch {
            adBlockEngine.setSiteOverride(host, enabled)
            repository.setSiteAdBlock(host, enabled)
            val webView = webViews[active.id]
            if (webView != null && !UrlUtils.isHomeUrl(active.url)) {
                runtimes[active.id]?.markExplicitNavigation()
                webView.reload()
            }
        }
    }

    fun allowBlockedOnce() {
        val active = uiState.value.activeTab ?: return
        val blocked = uiState.value.activeLiveState.lastBlockedEvent ?: return
        dismissBlockedBanner()
        val url = blocked.url
        if (url.isNullOrBlank()) return
        popupRedirectGuard.grantAllowOnce(url)
        navigateTab(active.id, url)
    }

    fun dismissBlockedBanner() {
        val activeId = uiState.value.activeTabId
        updateLiveState(activeId) { it.copy(lastBlockedEvent = null) }
    }

    fun recoverFromSslError() {
        val active = uiState.value.activeTab ?: return
        updateLiveState(active.id) { it.copy(sslFailure = null) }
        val webView = webViews[active.id]
        if (webView != null && webView.canGoBack()) {
            webView.goBack()
        } else {
            goHome()
        }
    }

    fun openSheet(sheet: BrowserSheet) {
        if (sheet != BrowserSheet.TABS) {
            _openTabsSheetInGroupOrganizer.value = false
        }
        activeSheetFlow.value = sheet
    }

    fun closeSheet() {
        _openTabsSheetInGroupOrganizer.value = false
        activeSheetFlow.value = BrowserSheet.NONE
    }

    fun saveHomepage(rawInput: String) {
        viewModelScope.launch {
            val trimmed = rawInput.trim()
            val normalized = if (trimmed.isEmpty()) {
                ""
            } else {
                UrlUtils.resolveInputToUrl(trimmed, uiState.value.settings.searchEngine)
            }
            repository.setHomepageUrl(normalized)
            _events.tryEmit(
                BrowserUiEvent.ShowMessage(appContext.getString(R.string.settings_homepage_saved)),
            )
        }
    }

    fun setSearchEngine(engine: SearchEngine) {
        viewModelScope.launch { repository.setSearchEngine(engine) }
    }

    fun setGlobalAdBlockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            adBlockEngine.globalEnabled = enabled
            adFilterController.setGlobalEnabled(enabled)
            repository.setGlobalAdBlockEnabled(enabled)
        }
    }

    fun setFilterListEnabled(filterId: String, enabled: Boolean) {
        adFilterController.setFilterEnabled(filterId, enabled)
    }

    fun updateAllFilterLists() {
        bgScope.launch {
            adFilterController.updateAllFiltersWithProcessCenter(
                processCenter = processCenter,
                reasonLabel = "Manual filter update",
            )
        }
        _events.tryEmit(
            BrowserUiEvent.ShowMessage(appContext.getString(R.string.settings_adblock_update_started)),
        )
    }

    fun downloadFilterList(filterId: String) {
        adFilterController.downloadFilter(filterId)
    }

    fun addFilterListByUrl(url: String): Boolean {
        return when (adFilterController.addFilterByUrl(url)) {
            AddFilterResult.AddedAndDownloading -> {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        appContext.getString(R.string.settings_adblock_added_msg),
                    ),
                )
                true
            }

            AddFilterResult.AlreadyExistsRefreshed -> {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        appContext.getString(R.string.settings_adblock_refreshed_msg),
                    ),
                )
                true
            }

            AddFilterResult.InvalidUrl -> {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        appContext.getString(R.string.settings_adblock_invalid_url),
                    ),
                )
                false
            }

            AddFilterResult.EngineUnavailable -> false
        }
    }

    fun removeFilterList(filterId: String) {
        adFilterController.removeFilter(filterId)
    }

    fun setPopupBlockerEnabled(enabled: Boolean) {
        viewModelScope.launch {
            popupRedirectGuard.enabled = enabled
            repository.setPopupBlockerEnabled(enabled)
        }
    }

    fun setAdBlockProtectionMode(mode: com.example.browser.AdBlockProtectionMode) {
        viewModelScope.launch {
            adFilterController.protectionMode = mode
            popupRedirectGuard.protectionMode = mode
            repository.setAdBlockProtectionMode(mode.id)
        }
    }

    fun setFilterUpdateFrequency(freq: com.example.browser.FilterUpdateFrequency) {
        viewModelScope.launch {
            repository.setFilterUpdateFrequency(freq.id)
        }
    }

    fun setAdBlockCosmeticFiltering(enabled: Boolean) {
        viewModelScope.launch {
            adFilterController.cosmeticFilteringEnabled = enabled
            repository.setAdBlockCosmeticFiltering(enabled)
        }
    }

    fun setAdBlockTrackingProtection(enabled: Boolean) {
        viewModelScope.launch {
            adFilterController.trackingProtectionEnabled = enabled
            repository.setAdBlockTrackingProtection(enabled)
        }
    }

    fun setAdBlockRedirectBlocking(enabled: Boolean) {
        viewModelScope.launch {
            popupRedirectGuard.redirectBlockingEnabled = enabled
            repository.setAdBlockRedirectBlocking(enabled)
        }
    }

    fun setAdBlockExternalAppBlocking(enabled: Boolean) {
        viewModelScope.launch {
            popupRedirectGuard.externalAppBlockingEnabled = enabled
            repository.setAdBlockExternalAppBlocking(enabled)
        }
    }

    fun clearBlockingLog() {
        adFilterController.blockingLog.clear()
    }

    fun setMediaAutoDetectEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setMediaAutoDetectEnabled(enabled) }
    }

    fun setMediaBackgroundPlaybackEnabled(enabled: Boolean) {
        webViews.values.forEach { webView ->
            runCatching {
                webView.settings.mediaPlaybackRequiresUserGesture = !enabled
                if (!enabled) {
                    (webView as? com.example.browser.BackgroundCapableWebView)
                        ?.setKeepAliveInBackground(false)
                }
            }
        }
        mediaController.applyPreferences(
            autoDetect = mediaController.state.value.autoDetectEnabled,
            backgroundPlayback = enabled,
            showMiniControls = mediaController.state.value.showMiniControls,
        )
        viewModelScope.launch { repository.setMediaBackgroundPlaybackEnabled(enabled) }
    }

    fun setMediaMiniControlsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setMediaMiniControlsEnabled(enabled) }
    }

    /** Starts/refreshes the media foreground service before Android backgrounds the Activity. */
    fun prepareForBackgroundPlayback() {
        mediaController.onHostActivityLeaving()
        persistWorkspaceNow()
    }

    /** Lets the media controller resume normal DOM-miss handling after the Activity returns. */
    fun onHostActivityReturned() {
        mediaController.onHostActivityReturned()
    }

    fun probeActiveTabMedia() {
        if (!mediaController.state.value.autoDetectEnabled) return
        val current = mediaController.state.value
        val activeId = uiState.value.activeTabId.takeIf { it > 0L }
        val sourceId = current.sourceTabId
        val orderedTabIds = buildList {
            sourceId?.let { add(it) }
            activeId?.takeIf { it != sourceId }?.let { add(it) }
        }
        orderedTabIds.forEach(::probeMediaInTab)
    }

    private fun probeMediaInTab(tabId: Long) {
        val tab = uiState.value.tabs.firstOrNull { it.id == tabId }
        val wv = webViews[tabId]
        if (tab == null || wv == null) {
            mediaProbeMisses.remove(tabId)
            mediaController.onMediaUnavailable(tabId)
            return
        }
        wv.post {
            try {
                val pageUrl = wv.url?.takeIf { it.isNotBlank() && it != "about:blank" } ?: tab.url
                val host = UrlUtils.displayHostOrUrl(pageUrl)
                wv.evaluateJavascript(com.example.media.BrowserMediaController.buildProbeScript()) { raw ->
                    if (raw.isNullOrBlank() || raw == "null") return@evaluateJavascript
                    try {
                        val unwrapped = if (raw.startsWith("\"") && raw.endsWith("\"")) {
                            org.json.JSONTokener(raw).nextValue().toString()
                        } else {
                            raw
                        }
                        val obj = org.json.JSONObject(unwrapped)
                        if (obj.optBoolean("found", false)) {
                            mediaProbeMisses.remove(tabId)
                            val isPlaying = obj.optBoolean("playing", false)
                            if (isPlaying || mediaController.state.value.sourceTabId == tabId) {
                                mediaController.onMediaDetected(
                                    tabId = tabId,
                                    title = obj.optString("title", wv.title ?: tab.title),
                                    sourceUrl = pageUrl,
                                    sourceHost = host,
                                    isVideo = obj.optBoolean("isVideo", false),
                                    isPlaying = isPlaying,
                                    positionMs = obj.optLong("posMs", 0L),
                                    durationMs = obj.optLong("durMs", 0L),
                                    isDrmOrLimited = obj.optBoolean("drm", false),
                                    isEnded = obj.optBoolean("ended", false),
                                )
                            }
                        } else {
                            val misses = (mediaProbeMisses[tabId] ?: 0) + 1
                            mediaProbeMisses[tabId] = misses
                            // Avoid dropping the MediaSession during short DOM re-renders or source swaps.
                            if (misses >= 5) {
                                mediaProbeMisses.remove(tabId)
                                mediaController.onMediaUnavailable(tabId)
                            }
                        }
                    } catch (_: Throwable) {
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun setDarkThemeEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setDarkThemeEnabled(enabled) }
    }

    fun setMenuStyle(style: MenuStyle) {
        viewModelScope.launch { repository.setMenuStyle(style) }
    }

    fun setMenuAnimationEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setMenuAnimationEnabled(enabled) }
    }

    fun setMenuAnimationSpeed(speed: MenuAnimationSpeed) {
        viewModelScope.launch { repository.setMenuAnimationSpeed(speed) }
    }

    fun saveCustomLayoutConfig(config: BrowserCustomLayoutConfig) {
        viewModelScope.launch {
            val sanitized = BrowserCustomLayoutManager().sanitize(config)
            repository.setCustomLayoutConfig(sanitized)
            val current = repository.settings.first()
            val activeProfile = current.navProfilesConfig.profileFor(current.activeNavProfileId)
            val updatedProfiles = current.navProfilesConfig.withUpdatedProfile(
                activeProfile.copy(layoutConfig = sanitized),
            )
            repository.setNavProfilesConfig(updatedProfiles)
        }
    }

    fun resetCustomLayoutConfig() {
        viewModelScope.launch {
            val current = repository.settings.first()
            val defaults = com.example.browser.NavigationProfileDefaults.builtIn(current.activeNavProfileId)
            repository.setCustomLayoutConfig(defaults.layoutConfig)
            repository.setNavProfilesConfig(
                current.navProfilesConfig.withUpdatedProfile(defaults),
            )
        }
    }

    fun selectNavProfile(profileId: com.example.browser.NavigationProfileId) {
        viewModelScope.launch {
            val current = repository.settings.first()
            val target = current.navProfilesConfig.profileFor(profileId)
            repository.setActiveNavProfileId(profileId)
            repository.setCustomLayoutConfig(
                BrowserCustomLayoutManager().sanitize(target.layoutConfig),
            )
            repository.setSmartNavHapticsEnabled(target.hapticsEnabled)
            repository.setSmartNavShowHoldIndicator(target.showHoldProgressIndicator)
            repository.setProcessWidgetDisplayMode(target.processWidgetDisplayMode)
        }
    }

    fun restoreNavProfileDefault(profileId: com.example.browser.NavigationProfileId) {
        viewModelScope.launch {
            val current = repository.settings.first()
            val updatedProfiles = current.navProfilesConfig.restoreDefault(profileId)
            repository.setNavProfilesConfig(updatedProfiles)
            if (current.activeNavProfileId == profileId) {
                val restored = updatedProfiles.profileFor(profileId)
                repository.setCustomLayoutConfig(restored.layoutConfig)
                repository.setSmartNavHapticsEnabled(restored.hapticsEnabled)
                repository.setSmartNavShowHoldIndicator(restored.showHoldProgressIndicator)
                repository.setProcessWidgetDisplayMode(restored.processWidgetDisplayMode)
            }
        }
    }

    fun setSmartNavHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSmartNavHapticsEnabled(enabled)
            val current = repository.settings.first()
            val activeProfile = current.navProfilesConfig.profileFor(current.activeNavProfileId)
            repository.setNavProfilesConfig(
                current.navProfilesConfig.withUpdatedProfile(
                    activeProfile.copy(hapticsEnabled = enabled),
                ),
            )
        }
    }

    fun setSmartNavShowHoldIndicator(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSmartNavShowHoldIndicator(enabled)
            val current = repository.settings.first()
            val activeProfile = current.navProfilesConfig.profileFor(current.activeNavProfileId)
            repository.setNavProfilesConfig(
                current.navProfilesConfig.withUpdatedProfile(
                    activeProfile.copy(showHoldProgressIndicator = enabled),
                ),
            )
        }
    }

    fun setProcessWidgetDisplayMode(mode: com.example.browser.ProcessWidgetDisplayMode) {
        viewModelScope.launch {
            repository.setProcessWidgetDisplayMode(mode)
            val current = repository.settings.first()
            val activeProfile = current.navProfilesConfig.profileFor(current.activeNavProfileId)
            repository.setNavProfilesConfig(
                current.navProfilesConfig.withUpdatedProfile(
                    activeProfile.copy(processWidgetDisplayMode = mode),
                ),
            )
        }
    }

    fun openProcessCenter(
        tab: com.example.process.ProcessPanelTab? = null,
        focusJobId: String? = null,
    ) {
        val s = processCenter.uiState.value
        val focusedJob = focusJobId?.takeIf { it.isNotBlank() }?.let { id ->
            s.jobs.firstOrNull { it.jobId == id }
        }
        val target = when {
            tab != null -> tab
            focusedJob != null -> when {
                focusedJob.status == com.example.process.ProcessJobStatus.PENDING ||
                    focusedJob.status == com.example.process.ProcessJobStatus.QUEUED ||
                    focusedJob.status == com.example.process.ProcessJobStatus.WAITING_FOR_RESOURCE ->
                    com.example.process.ProcessPanelTab.QUEUE
                focusedJob.status.isFinished -> com.example.process.ProcessPanelTab.HISTORY
                else -> com.example.process.ProcessPanelTab.ACTIVE
            }
            s.runningJobs.isNotEmpty() || s.needsAttentionCount > 0 -> com.example.process.ProcessPanelTab.ACTIVE
            s.queuedJobs.isNotEmpty() -> com.example.process.ProcessPanelTab.QUEUE
            s.hasUnreadIssues -> com.example.process.ProcessPanelTab.LOGS
            else -> s.selectedTab
        }
        processCenter.selectTab(target)
        if (focusedJob != null) {
            processCenter.toggleExpandedJob(focusedJob.jobId)
        }
        activeSheetFlow.value = BrowserSheet.PROCESS_CENTER
    }

    fun saveBarDesignConfig(config: BrowserBarDesignConfig) {
        viewModelScope.launch {
            repository.setBarDesignConfig(BrowserBarDesignConfig.sanitize(config))
        }
    }

    fun setLibraryGridView(isGrid: Boolean) {
        viewModelScope.launch {
            repository.setLibraryGridView(isGrid)
        }
    }

    fun setConfirmBeforeExitingGroup(enabled: Boolean) {
        viewModelScope.launch {
            repository.setConfirmBeforeExitingGroup(enabled)
        }
    }

    fun setProcessCenterEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setProcessCenterEnabled(enabled) }
    }

    fun setProcessCenterShowCapsuleWhenIdle(show: Boolean) {
        viewModelScope.launch { repository.setProcessCenterShowCapsuleWhenIdle(show) }
    }

    fun setProcessCenterGlassStyle(glass: Boolean) {
        viewModelScope.launch { repository.setProcessCenterGlassStyle(glass) }
    }

    fun setProcessCenterCompactRows(compact: Boolean) {
        viewModelScope.launch { repository.setProcessCenterCompactRows(compact) }
    }

    fun setProcessCenterAutoCollapseOnComplete(autoCollapse: Boolean) {
        viewModelScope.launch { repository.setProcessCenterAutoCollapseOnComplete(autoCollapse) }
    }

    fun setProcessCenterShowCompletedInCapsule(show: Boolean) {
        viewModelScope.launch { repository.setProcessCenterShowCompletedInCapsule(show) }
    }

    fun setProcessCenterAnimationsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setProcessCenterAnimationsEnabled(enabled) }
    }

    fun setProcessCenterLogRetentionDays(days: Int) {
        viewModelScope.launch { repository.setProcessCenterLogRetentionDays(days) }
    }

    fun requestExportProcessLogs() {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
        _events.tryEmit(
            BrowserUiEvent.LaunchProcessLogExportPicker("TrueSeekr-ProcessLogs-$stamp.txt"),
        )
    }

    fun onProcessLogsExportUriPicked(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = processCenter.buildExportLogsText()
                withContext(Dispatchers.IO) {
                    val out = appContext.contentResolver.openOutputStream(uri, "wt")
                        ?: appContext.contentResolver.openOutputStream(uri)
                        ?: error("Cannot open output stream")
                    out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                }
                processCenter.showFeedback(appContext.getString(R.string.pc_logs_export_success))
                _events.tryEmit(BrowserUiEvent.ShowMessage(appContext.getString(R.string.pc_logs_export_success)))
            } catch (_: Exception) {
                _events.tryEmit(BrowserUiEvent.ShowMessage(appContext.getString(R.string.pc_logs_export_failed)))
            }
        }
    }

    fun clearFinishedProcessLogs() {
        viewModelScope.launch { processCenter.clearFinishedLogs() }
    }

    fun clearFinishedProcessHistory() {
        viewModelScope.launch { processCenter.clearFinishedHistory() }
    }

    fun requestExportBackup() {
        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        _events.tryEmit(
            BrowserUiEvent.LaunchBackupExportPicker("TrueSeekr-MangaBrowser-Backup-$stamp.zip"),
        )
    }

    fun onBackupExportUriPicked(uri: Uri) {
        viewModelScope.launch {
            val pcJob = processCenter.startJobOrNull(
                com.example.process.JobSubmissionRequest(
                    type = com.example.process.ProcessJobType.EXPORT,
                    displayName = "Backup Export",
                    destinationLocation = resolveUriDisplayName(uri),
                    dedupeKey = "backup_export",
                ),
            )
            try {
                pcJob?.let {
                    processCenter.updateProgress(
                        jobId = it.jobId,
                        currentStage = "Collecting backup data",
                    )
                }
                val zipBytes = withContext(Dispatchers.IO) {
                    val filterPrefs = adFilterController.exportFilterPreferences().map { spec ->
                        BackupAdFilterRecord(
                            name = spec.name,
                            url = spec.url,
                            isEnabled = spec.isEnabled,
                        )
                    }
                    val snapshot = repository.exportBackupSnapshot(
                        appVersionName = BuildConfig.VERSION_NAME,
                        appVersionCode = BuildConfig.VERSION_CODE,
                        adFilterLists = filterPrefs,
                    )
                    BrowserBackupZipCodec.encodeToZipBytes(snapshot)
                }
                pcJob?.let {
                    processCenter.updateProgress(
                        jobId = it.jobId,
                        currentStage = "Writing backup archive",
                        progressPercent = 70,
                    )
                }
                withContext(Dispatchers.IO) {
                    val outStream = appContext.contentResolver.openOutputStream(uri, "wt")
                        ?: appContext.contentResolver.openOutputStream(uri)
                        ?: error("Cannot open output stream")
                    outStream.use { stream ->
                        stream.write(zipBytes)
                        stream.flush()
                    }
                }
                pcJob?.let {
                    processCenter.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.COMPLETED,
                        completedItems = 1,
                        totalItems = 1,
                        summaryMessage = "Backup exported (${zipBytes.size} bytes)",
                    )
                }
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(appContext.getString(R.string.backup_export_success)),
                )
            } catch (e: Exception) {
                pcJob?.let {
                    processCenter.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.FAILED,
                        failedItems = 1,
                        totalItems = 1,
                        summaryMessage = "Backup export failed",
                        errorMessage = e.message.orEmpty(),
                    )
                }
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(appContext.getString(R.string.backup_export_failed)),
                )
            }
        }
    }

    fun requestImportBackup() {
        _events.tryEmit(BrowserUiEvent.LaunchBackupImportPicker)
    }

    fun onBackupImportUriPicked(uri: Uri) {
        viewModelScope.launch {
            val rawBytes = try {
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes()
                    }
                }
            } catch (_: Exception) {
                null
            }

            if (rawBytes == null) {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(appContext.getString(R.string.backup_import_read_failed)),
                )
                return@launch
            }

            val fileName = withContext(Dispatchers.IO) {
                resolveUriDisplayName(uri)
            }

            when (val parsed = withContext(Dispatchers.IO) { BrowserBackupZipCodec.decodeAuto(rawBytes) }) {
                is BackupParseResult.Invalid -> {
                    val msgRes = when (parsed.reason) {
                        BackupInvalidReason.EMPTY_OR_MALFORMED_JSON,
                        BackupInvalidReason.CORRUPT_ARCHIVE ->
                            R.string.backup_import_invalid_malformed

                        BackupInvalidReason.UNRECOGNIZED_STRUCTURE ->
                            R.string.backup_import_invalid_structure

                        BackupInvalidReason.UNSUPPORTED_VERSION ->
                            R.string.backup_import_invalid_version

                        BackupInvalidReason.CHECKSUM_MISMATCH ->
                            R.string.backup_import_invalid_checksum
                    }
                    _events.tryEmit(BrowserUiEvent.ShowMessage(appContext.getString(msgRes)))
                }

                is BackupParseResult.Success -> {
                    val summary = parsed.snapshot.countsSummary()
                    if (summary.totalRecords == 0) {
                        _events.tryEmit(
                            BrowserUiEvent.ShowMessage(appContext.getString(R.string.backup_import_empty)),
                        )
                    } else {
                        val currentSettings = repository.settings.first()
                        val smartPlan = withContext(Dispatchers.IO) {
                            com.example.data.backup.SmartPathRestoreManager.buildPlan(
                                snapshot = parsed.snapshot,
                                currentSettings = currentSettings,
                                currentDirectories = currentSettings.libraryDirectoriesConfig,
                                probe = { uriString, pathHint ->
                                    com.example.data.backup.SmartPathRestoreManager.probeWithAndroidSaf(
                                        appContext,
                                        uriString,
                                        pathHint,
                                    )
                                },
                            )
                        }
                        val reconnectCount = smartPlan.problemCount
                        _pendingImportConfirmation.value = PendingImportConfirmation(
                            fileName = fileName,
                            snapshot = parsed.snapshot,
                            summary = summary,
                            directoriesNeedingReconnectionCount = reconnectCount,
                            smartPathPlan = smartPlan,
                        )
                    }
                }
            }
        }
    }

    fun requestRemapBackupPath(itemId: String) {
        pendingSafRequest = PendingSafRequest.RemapBackupPath(itemId)
        _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker)
    }

    fun requestRemapBackupRoot() {
        pendingSafRequest = PendingSafRequest.RemapBackupRoot
        _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker)
    }

    fun dismissImportBackupConfirm() {
        _pendingImportConfirmation.value = null
    }

    fun confirmApplyBackupImport(mode: ImportMode) {
        val pending = _pendingImportConfirmation.value ?: return
        _pendingImportConfirmation.value = null
        viewModelScope.launch {
            val submission = processCenter.submitJob(
                com.example.process.JobSubmissionRequest(
                    type = com.example.process.ProcessJobType.IMPORT,
                    displayName = "Backup Import (${mode.name})",
                    sourceLocation = pending.fileName,
                    isDestructive = (mode == ImportMode.REPLACE),
                    isExclusiveDatabaseJob = true,
                    dedupeKey = "backup_import",
                ),
            )
            val pcJob = when (submission) {
                is com.example.process.JobSubmissionResult.Accepted -> submission.job
                is com.example.process.JobSubmissionResult.Queued -> {
                    _events.tryEmit(BrowserUiEvent.ShowMessage(submission.reason))
                    return@launch
                }
                is com.example.process.JobSubmissionResult.ConcurrencyLimitReached -> {
                    _events.tryEmit(BrowserUiEvent.ShowMessage(submission.reason))
                    return@launch
                }
                is com.example.process.JobSubmissionResult.DuplicateBlocked -> {
                    _events.tryEmit(BrowserUiEvent.ShowMessage(submission.reason))
                    return@launch
                }
                is com.example.process.JobSubmissionResult.ResourceConflict -> {
                    _events.tryEmit(BrowserUiEvent.ShowMessage(submission.reason))
                    return@launch
                }
            }
            try {
                processCenter.updateProgress(
                    jobId = pcJob.jobId,
                    currentStage = "Applying backup (${mode.name})",
                    progressPercent = 40,
                )
                val preImportSettings = repository.settings.first()
                val report = withContext(Dispatchers.IO) {
                    repository.applyBackupSnapshot(
                        snapshot = pending.snapshot,
                        mode = mode,
                        fallbackHomeTitle = appContext.getString(R.string.tabs_home_title),
                        permissionChecker = { treeUri ->
                            SafLibrarySaver.hasReadTreePermission(appContext, treeUri)
                        },
                    )
                }
                pending.smartPathPlan?.let { plan ->
                    val afterImportSettings = repository.settings.first()
                    val pathResult = withContext(Dispatchers.IO) {
                        com.example.data.backup.SmartPathRestoreManager.applyPlanAtomically(
                            plan = plan,
                            currentSettings = preImportSettings,
                            currentDirectories = if (mode == ImportMode.REPLACE) {
                                afterImportSettings.libraryDirectoriesConfig
                            } else {
                                preImportSettings.libraryDirectoriesConfig
                            },
                            persistPaths = { lib, conv, excl, dirs ->
                                repository.setMangaLibraryUri(lib)
                                repository.setConverterOutputUri(conv)
                                repository.setExcluderMangaUri(excl)
                                repository.setLibraryDirectoriesConfig(dirs)
                            },
                        )
                    }
                    if (pathResult.rolledBack) {
                        _events.tryEmit(
                            BrowserUiEvent.ShowMessage(
                                pathResult.errorMessage
                                    ?: "Path restore rolled back — previous working paths preserved.",
                            ),
                        )
                    }
                }
                if (mode == ImportMode.REPLACE) {
                    val remainingIds = repository.getTabsOnce().map { it.id }.toSet()
                    val obsoleteIds = webViews.keys.filter { it !in remainingIds }
                    obsoleteIds.forEach { oldId ->
                        webViews.remove(oldId)?.apply {
                            stopLoading()
                            destroy()
                        }
                        runtimes.remove(oldId)
                        liveStatesFlow.update { it - oldId }
                    }
                }
                val latestSettings = repository.settings.first()
                adBlockEngine.globalEnabled = latestSettings.globalAdBlockEnabled
                adFilterController.setGlobalEnabled(latestSettings.globalAdBlockEnabled)
                if (pending.snapshot.adFilterLists.isNotEmpty()) {
                    adFilterController.applyFilterPreferences(
                        items = pending.snapshot.adFilterLists.map {
                            AdFilterController.FilterListPreferenceSpec(
                                name = it.name,
                                url = it.url,
                                isEnabled = it.isEnabled,
                            )
                        },
                        replaceExisting = (mode == ImportMode.REPLACE),
                    )
                }
                popupRedirectGuard.enabled = latestSettings.popupBlockerEnabled
                adBlockEngine.updateSiteOverrides(repository.getSiteOverridesOnce())
                adBlockEngine.updateCustomBlockRules(repository.getCustomBlockRulesOnce())
                mangaEnhancementManager.applyConfigFromPreferences(latestSettings.enhancerConfigJson)
                if (latestSettings.enhancerModelsMetadataJson.isNotBlank()) {
                    mangaEnhancementManager.restoreMetadataFromBackup(latestSettings.enhancerModelsMetadataJson)
                }
                quickConverterCoordinator.refreshOutputFolderDisplay()
                if (libraryState.value.isLibraryOpen) {
                    libraryCoordinator.refreshLibrary(selectDefaultOnOpen = (mode == ImportMode.REPLACE))
                }
                processCenter.completeJob(
                    jobId = pcJob.jobId,
                    finalStatus = if (report.directoriesNeedingReconnection > 0) {
                        com.example.process.ProcessJobStatus.COMPLETED_WITH_WARNINGS
                    } else {
                        com.example.process.ProcessJobStatus.COMPLETED
                    },
                    completedItems = 1,
                    totalItems = 1,
                    warningItems = report.directoriesNeedingReconnection,
                    summaryMessage = "Backup imported (${report.importedBookmarks} bookmarks, ${report.importedTabs} tabs, ${report.importedHistory} history)",
                )
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        appContext.getString(
                            R.string.backup_import_success,
                            report.importedBookmarks,
                            report.importedTabs,
                            report.importedHistory,
                            report.importedSeriesPresets,
                        ),
                    ),
                )
            } catch (e: Exception) {
                processCenter.completeJob(
                    jobId = pcJob.jobId,
                    finalStatus = com.example.process.ProcessJobStatus.FAILED,
                    failedItems = 1,
                    totalItems = 1,
                    summaryMessage = "Backup import failed",
                    errorMessage = e.message.orEmpty(),
                )
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(appContext.getString(R.string.backup_import_apply_failed)),
                )
            }
        }
    }

    private fun resolveUriDisplayName(uri: Uri): String {
        return try {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else {
                        null
                    }
                }
                ?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringAfterLast('/')
                ?: "TrueSeekr-MangaBrowser-Backup.zip"
        } catch (_: Exception) {
            uri.lastPathSegment?.substringAfterLast('/') ?: "TrueSeekr-MangaBrowser-Backup.zip"
        }
    }

    fun clearHistory(showToast: Boolean = true) {
        viewModelScope.launch {
            repository.clearHistory()
            if (showToast) {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(appContext.getString(R.string.settings_cleared_history)),
                )
            }
        }
    }

    fun clearCache(showToast: Boolean = true) {
        webViews.values.forEach { it.clearCache(true) }
        viewModelScope.launch(Dispatchers.IO) {
            appContext.cacheDir?.deleteRecursively()
            if (showToast) {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(appContext.getString(R.string.settings_cleared_cache)),
                )
            }
        }
    }

    fun clearCookies(showToast: Boolean = true) {
        val cookieManager = CookieManager.getInstance()
        cookieManager.removeAllCookies { success ->
            cookieManager.flush()
            WebStorage.getInstance().deleteAllData()
            if (showToast) {
                val msg = if (success) {
                    appContext.getString(R.string.settings_cleared_cookies)
                } else {
                    appContext.getString(R.string.settings_clear_cookies_failed)
                }
                _events.tryEmit(BrowserUiEvent.ShowMessage(msg))
            }
        }
    }

    fun clearAllBrowsingData() {
        viewModelScope.launch {
            repository.clearHistory()
            webViews.values.forEach { it.clearCache(true) }
            withContext(Dispatchers.IO) {
                appContext.cacheDir?.deleteRecursively()
            }
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies { success ->
                cookieManager.flush()
                WebStorage.getInstance().deleteAllData()
                val msg = if (success) {
                    appContext.getString(R.string.settings_cleared_all)
                } else {
                    appContext.getString(R.string.settings_clear_cookies_failed)
                }
                _events.tryEmit(BrowserUiEvent.ShowMessage(msg))
            }
        }
    }

    fun openDownloadedFile(item: DownloadItemUi) {
        val opened = downloadController.openDownload(item.id, item.mimeType)
        if (!opened) {
            _events.tryEmit(
                BrowserUiEvent.ShowMessage(appContext.getString(R.string.downloads_open_error)),
            )
        }
    }

    fun removeDownloadRecord(id: Long) {
        viewModelScope.launch {
            repository.removeDownloadRecord(id)
        }
    }

    fun persistAllWebViewStates() {
        val tabs = uiState.value.tabs
        val media = mediaController.state.value
        val keepPlayingMediaTabId = media.sourceTabId.takeIf {
            media.isPlaying && media.backgroundPlaybackEnabled
        }
        viewModelScope.launch {
            tabs.forEach { tab ->
                // Saving the active WebView's navigation bundle while it is playing can disturb
                // Chromium's background media pipeline. Leave this source live while audio is active.
                if (tab.id == keepPlayingMediaTabId) return@forEach
                val webView = webViews[tab.id] ?: return@forEach
                if (!UrlUtils.isHomeUrl(tab.url)) {
                    val blob = WebViewStateCodec.saveToBytes(webView)
                    repository.updateTabState(
                        tabId = tab.id,
                        url = webView.url ?: tab.url,
                        title = webView.title?.ifBlank { tab.title } ?: tab.title,
                        savedStateBlob = blob,
                    )
                }
            }
        }
    }

    override fun onNavigationStarted(
        tabId: Long,
        url: String,
        canGoBack: Boolean,
        canGoForward: Boolean,
    ) {
        updateLiveState(tabId) {
            it.copy(
                isLoading = true,
                progress = 10,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                sslFailure = null,
                pageError = null,
            )
        }
        viewModelScope.launch {
            val tab = uiState.value.tabs.firstOrNull { it.id == tabId } ?: return@launch
            if (url.isNotEmpty() && url != "about:blank" && tab.url != url) {
                repository.upsertTab(
                    tab.copy(
                        url = url,
                        lastAccessedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    override fun onNavigationProgress(tabId: Long, progress: Int) {
        updateLiveState(tabId) {
            it.copy(
                isLoading = progress in 1..99,
                progress = progress,
            )
        }
    }

    override fun onNavigationFinished(
        tabId: Long,
        url: String,
        title: String,
        canGoBack: Boolean,
        canGoForward: Boolean,
        savedStateBlob: ByteArray?,
    ) {
        updateLiveState(tabId) {
            it.copy(
                isLoading = false,
                progress = 100,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
            )
        }
        if (url == "about:blank" || UrlUtils.isHomeUrl(url)) return

        // Probe as soon as navigation finishes instead of waiting for the next periodic tick.
        viewModelScope.launch {
            delay(250L)
            probeMediaInTab(tabId)
        }

        val resolvedTitle = title.ifBlank { UrlUtils.displayHostOrUrl(url) }
        viewModelScope.launch {
            repository.updateTabState(
                tabId = tabId,
                url = url,
                title = resolvedTitle,
                savedStateBlob = savedStateBlob,
            )
            repository.recordHistory(url = url, title = resolvedTitle)
        }
    }

    override fun onTitleChanged(tabId: Long, title: String) {
        viewModelScope.launch {
            val tab = uiState.value.tabs.firstOrNull { it.id == tabId } ?: return@launch
            if (!UrlUtils.isHomeUrl(tab.url) && tab.title != title) {
                repository.upsertTab(tab.copy(title = title))
            }
        }
    }

    override fun onVisitedHistoryUpdated(
        tabId: Long,
        url: String,
        canGoBack: Boolean,
        canGoForward: Boolean,
    ) {
        updateLiveState(tabId) {
            it.copy(canGoBack = canGoBack, canGoForward = canGoForward)
        }
        if (url.isBlank() || url == "about:blank" || UrlUtils.isHomeUrl(url)) return
        viewModelScope.launch {
            val tab = uiState.value.tabs.firstOrNull { it.id == tabId } ?: return@launch
            if (tab.url != url) {
                repository.upsertTab(tab.copy(url = url, lastAccessedAt = System.currentTimeMillis()))
            }
        }
    }

    override fun onAdBlocked(tabId: Long, totalBlockedOnPage: Int) {
        updateLiveState(tabId) { it.copy(blockedAdCount = totalBlockedOnPage) }
    }

    override fun onPopupOrRedirectBlocked(tabId: Long, decision: NavigationDecision.Block) {
        val event = BlockedEvent(
            id = ++blockedEventCounter,
            url = decision.targetUrl.ifBlank { null },
            host = decision.host,
            reason = decision.reason,
        )
        updateLiveState(tabId) {
            it.copy(
                blockedPopupCount = it.blockedPopupCount + 1,
                lastBlockedEvent = event,
            )
        }
    }

    override fun onSslErrorBlocked(tabId: Long, info: SslFailureInfo) {
        updateLiveState(tabId) {
            it.copy(
                isLoading = false,
                progress = 0,
                sslFailure = info,
            )
        }
    }

    override fun onPageError(tabId: Long, info: PageErrorInfo) {
        updateLiveState(tabId) {
            it.copy(
                isLoading = false,
                progress = 0,
                pageError = info,
            )
        }
    }

    override fun onShowFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: WebChromeClient.FileChooserParams,
    ) {
        _events.tryEmit(BrowserUiEvent.LaunchFileChooser(filePathCallback, fileChooserParams))
    }

    override fun onDownloadRequested(
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?,
    ) {
        when (val result = downloadController.enqueueDownload(
            url = url,
            userAgent = userAgent,
            contentDisposition = contentDisposition,
            mimeType = mimeType,
        )) {
            is EnqueueDownloadResult.Started -> {
                viewModelScope.launch {
                    repository.recordDownload(
                        id = result.downloadId,
                        fileName = result.fileName,
                        url = url,
                        mimeType = mimeType.orEmpty(),
                    )
                }
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        message = appContext.getString(R.string.downloads_started, result.fileName),
                        openDownloadsAction = true,
                    ),
                )
            }

            is EnqueueDownloadResult.UnsupportedScheme -> {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        appContext.getString(R.string.downloads_unsupported_scheme, result.scheme),
                    ),
                )
            }

            EnqueueDownloadResult.Failed -> {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        appContext.getString(R.string.downloads_failed_start),
                    ),
                )
            }
        }
    }

    override fun onWebViewTouched() {
        _events.tryEmit(BrowserUiEvent.ClearAddressBarFocus)
    }

    override fun onWebLongPress(target: WebLongPressTarget) {
        _longPressTarget.value = target
    }

    override fun onApplyPageCustomHideRules(tabId: Long, webView: WebView, pageUrl: String) {
        if (!adBlockEngine.isEnabledForSite(pageUrl)) return
        val rules = adBlockEngine.getCustomRulesForSite(pageUrl)
        if (rules.isEmpty()) return
        val js = WebLongPressMenuSpec.buildHideBlockedAssetsJs(rules)
        if (js.isNotBlank()) {
            webView.evaluateJavascript(js, null)
        }
    }

    fun dismissLongPressMenu() {
        _longPressTarget.value = null
    }

    fun openUrlInForegroundNewTab(url: String) {
        if (!UrlUtils.isHttpOrHttps(url)) return
        _longPressTarget.value = null
        openNewTab(initialUrl = url)
    }

    fun openUrlInBackgroundNewTab(url: String) {
        if (!UrlUtils.isHttpOrHttps(url)) return
        _longPressTarget.value = null
        viewModelScope.launch {
            val currentTabs = uiState.value.tabs
            val nextPosition = (currentTabs.maxOfOrNull { it.position } ?: -1) + 1
            val maxExistingId = currentTabs.maxOfOrNull { it.id } ?: 0L
            val newId = maxOf(System.currentTimeMillis() + nextPosition, maxExistingId + 1L)
            val newTab = TabEntity(
                id = newId,
                url = url,
                title = UrlUtils.displayHostOrUrl(url),
                position = nextPosition,
            )
            val runtime = TabRuntime(tabId = newTab.id, initialUrl = url).apply {
                markExplicitNavigation()
            }
            runtimes[newTab.id] = runtime
            repository.upsertTab(newTab)
            // Keep activeTabId unchanged and start loading in background WebView immediately
            getOrCreateWebView(newTab)
            _events.tryEmit(
                BrowserUiEvent.ShowMessage(
                    message = appContext.getString(R.string.long_press_opened_bg_tab),
                    switchTabId = newTab.id,
                ),
            )
        }
    }

    fun bookmarkLongPressedLink(url: String, title: String?) {
        if (!UrlUtils.isHttpOrHttps(url)) return
        viewModelScope.launch {
            val added = repository.addBookmarkIfMissing(url, title.orEmpty())
            val msgRes = if (added) {
                R.string.bookmarks_added
            } else {
                R.string.long_press_already_bookmarked
            }
            _events.tryEmit(BrowserUiEvent.ShowMessage(appContext.getString(msgRes)))
        }
    }

    fun openMangaCaptureFromLongPress() {
        _longPressTarget.value = null
        openMangaCapture()
    }

    fun downloadLongPressedImage(imageUrl: String, pageUrl: String) {
        val activeTabId = uiState.value.activeTabId
        val userAgent = webViews[activeTabId]?.settings?.userAgentString
            ?.takeIf { it.isNotBlank() }
            ?: runtimes[activeTabId]?.defaultMobileUserAgent
                ?.takeIf { it.isNotBlank() }
            ?: WebSettings.getDefaultUserAgent(appContext)

        viewModelScope.launch {
            val scheme = WebLongPressMenuSpec.classifyScheme(imageUrl)
            var tempFile: File? = null
            try {
                val (bytes, detectedType) = withContext(Dispatchers.IO) {
                    when (scheme) {
                        UrlSchemeKind.DATA -> {
                            val raw = WebLongPressMenuSpec.decodeDataUriImageBytes(imageUrl)
                                ?: throw IllegalStateException("Invalid data image")
                            raw to ImageInspector.detectType(raw)
                        }

                        UrlSchemeKind.HTTP_HTTPS -> {
                            val dir = File(appContext.cacheDir, "long_press_img").apply { mkdirs() }
                            val tmp = File(dir, "dl_${System.currentTimeMillis()}.tmp")
                            tempFile = tmp
                            val fetched = MangaImageDownloader.fetchImage(
                                imageUrl = imageUrl,
                                pageRefererUrl = pageUrl,
                                userAgent = userAgent,
                                targetFile = tmp,
                            )
                            val raw = fetched.file.readBytes()
                            raw to fetched.type
                        }

                        else -> throw IllegalStateException("Unsupported scheme")
                    }
                }

                if (!detectedType.isValidImage) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.long_press_image_save_invalid),
                        ),
                    )
                    return@launch
                }

                val fileName = WebLongPressMenuSpec.buildDownloadFileName(imageUrl, detectedType)
                val mime = WebLongPressMenuSpec.mimeTypeForImageType(detectedType)
                val saved = withContext(Dispatchers.IO) {
                    WebLongPressMenuSpec.saveDownloadedImageBytesToDownloads(
                        context = appContext,
                        bytes = bytes,
                        fileName = fileName,
                        mimeType = mime,
                    )
                }
                if (saved) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.long_press_image_saved, fileName),
                        ),
                    )
                } else {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.long_press_image_save_failed),
                        ),
                    )
                }
            } catch (_: Throwable) {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        appContext.getString(R.string.long_press_image_save_failed),
                    ),
                )
            } finally {
                tempFile?.delete()
            }
        }
    }

    fun blockLongPressedImage(imageUrl: String, pageUrl: String, blockEntireHost: Boolean) {
        val siteHost = AdBlockEngine.normalizeSiteKey(pageUrl)
        if (siteHost.isEmpty()) return
        val pattern = if (blockEntireHost) {
            UrlUtils.extractHost(imageUrl).lowercase(Locale.ROOT).trimEnd('.')
        } else {
            AdBlockEngine.normalizeExactUrl(imageUrl)
        }
        if (pattern.isEmpty()) return

        val activeTabId = uiState.value.activeTabId
        viewModelScope.launch {
            val ruleId = repository.addCustomBlockRule(
                siteHost = siteHost,
                pattern = pattern,
                isHostRule = blockEntireHost,
            )
            if (ruleId <= 0L) return@launch

            val updatedRules = repository.getCustomBlockRulesOnce()
            adBlockEngine.updateCustomBlockRules(updatedRules)

            val createdRule = CustomBlockRuleEntity(
                id = ruleId,
                siteHost = siteHost,
                pattern = pattern,
                isHostRule = blockEntireHost,
            )
            val hideJs = WebLongPressMenuSpec.buildHideBlockedAssetsJs(listOf(createdRule))
            webViews[activeTabId]?.let { wv ->
                wv.clearCache(false)
                if (hideJs.isNotBlank()) {
                    wv.evaluateJavascript(hideJs, null)
                }
            }

            _events.tryEmit(
                BrowserUiEvent.ShowMessage(
                    message = appContext.getString(R.string.long_press_blocked_msg),
                    undoBlockRuleId = ruleId,
                ),
            )
        }
    }

    fun removeCustomBlockRule(ruleId: Long, fromUndo: Boolean = false) {
        val activeTabId = uiState.value.activeTabId
        viewModelScope.launch {
            repository.removeCustomBlockRule(ruleId)
            val updatedRules = repository.getCustomBlockRulesOnce()
            adBlockEngine.updateCustomBlockRules(updatedRules)

            val unhideJs = WebLongPressMenuSpec.buildUnhideRuleJs(ruleId)
            webViews.values.forEach { wv ->
                wv.clearCache(false)
                if (unhideJs.isNotBlank()) {
                    wv.evaluateJavascript(unhideJs, null)
                }
            }
            if (fromUndo) {
                webViews[activeTabId]?.reload()
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        appContext.getString(R.string.long_press_unblocked_msg),
                    ),
                )
            }
        }
    }

    fun openMangaCapture() {
        val active = uiState.value.activeTab ?: return
        if (!UrlUtils.isHttpOrHttps(active.url) && !mangaState.value.isJobActiveInBackground) return
        val webView = webViews[active.id]
        mangaCoordinator.openForPage(
            webView = webView,
            tabId = active.id,
            pageUrl = active.url,
            pageTitle = active.title,
        )
    }

    fun refreshQuickMangaScan() {
        val active = uiState.value.activeTab ?: return
        val webView = webViews[active.id] ?: return
        mangaCoordinator.startQuickScan(webView, active.id, active.url)
    }

    fun startWholePageMangaScan() {
        val active = uiState.value.activeTab ?: return
        val webView = webViews[active.id] ?: return
        mangaCoordinator.startWholePageScan(webView, active.id, active.url)
    }

    fun stopWholePageMangaScan() {
        mangaCoordinator.stopWholePageScan()
    }

    fun refreshDirectoryHealth() {
        viewModelScope.launch {
            val settings = repository.settings.first()
            _directoryHealth.value = DirectoryHealthChecker.evaluate(appContext, settings)
        }
    }

    fun openInitialSetup() {
        refreshDirectoryHealth()
        _showInitialSetup.value = true
    }

    fun completeInitialSetup() {
        viewModelScope.launch {
            val settings = repository.settings.first()
            val health = DirectoryHealthChecker.evaluate(appContext, settings)
            _directoryHealth.value = health
            if (health.coreLibraryReady) {
                repository.setInitialSetupCompleted(true)
                _showInitialSetup.value = false
            } else {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        appContext.getString(R.string.setup_required_hint),
                    ),
                )
            }
        }
    }

    fun dismissInitialSetupAllowLimited() {
        viewModelScope.launch {
            val settings = repository.settings.first()
            val health = DirectoryHealthChecker.evaluate(appContext, settings)
            _directoryHealth.value = health
            if (health.coreLibraryReady) {
                repository.setInitialSetupCompleted(true)
            }
            _showInitialSetup.value = false
        }
    }

    fun requestSafFolderPicker() {
        pendingSafRequest = PendingSafRequest.MangaLibrary
        _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker)
    }

    fun requestInitialRootFolderPicker() {
        pendingSafRequest = PendingSafRequest.InitialRootFolder
        _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker)
    }

    fun requestWorkspaceFolderPicker() {
        pendingSafRequest = PendingSafRequest.WorkspaceRootFolder
        _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker)
    }

    fun persistWorkspaceNow() {
        viewModelScope.launch { persistWorkspaceSnapshot() }
    }

    private suspend fun persistWorkspaceSnapshot() = workspaceSnapshotMutex.withLock {
        val settings = repository.settings.first()
        val workspaceUri = settings.workspaceFolderUri
        val hasPermission = withContext(Dispatchers.IO) {
            workspaceUri.isNotBlank() && SafLibrarySaver.hasValidTreePermission(appContext, workspaceUri)
        }
        if (!hasPermission) return@withLock
        runCatching {
            val filterPreferences = adFilterController.exportFilterPreferences().map { spec ->
                BackupAdFilterRecord(
                    name = spec.name,
                    url = spec.url,
                    isEnabled = spec.isEnabled,
                )
            }
            val snapshot = withContext(Dispatchers.IO) {
                repository.exportBackupSnapshot(
                    appVersionName = BuildConfig.VERSION_NAME,
                    appVersionCode = BuildConfig.VERSION_CODE,
                    adFilterLists = filterPreferences,
                )
            }
            WorkspaceDataManager.writeSnapshot(appContext, workspaceUri, snapshot).getOrThrow()
        }
    }

    private suspend fun restoreWorkspaceIfFreshInstall(workspaceUri: String): Boolean {
        val currentSettings = repository.settings.first()
        if (currentSettings.initialSetupCompleted) return false

        val tabs = repository.getTabsOnce()
        val hasLocalData = repository.bookmarks.first().isNotEmpty() ||
            repository.history.first().isNotEmpty() ||
            repository.seriesPresets.first().isNotEmpty() ||
            repository.mangaTags.first().isNotEmpty() ||
            repository.readingProgressMap.first().isNotEmpty() ||
            repository.customBlockRules.first().isNotEmpty() ||
            repository.siteAdBlockOverrides.first().isNotEmpty() ||
            tabs.any { !UrlUtils.isHomeUrl(it.url) }
        if (hasLocalData) return false

        val parsed = WorkspaceDataManager.readSnapshot(appContext, workspaceUri)
        val snapshot = (parsed as? BackupParseResult.Success)?.snapshot ?: return false
        if (snapshot.countsSummary().totalRecords == 0) return false

        val pathPlan = withContext(Dispatchers.IO) {
            com.example.data.backup.SmartPathRestoreManager.buildPlan(
                snapshot = snapshot,
                currentSettings = currentSettings,
                currentDirectories = currentSettings.libraryDirectoriesConfig,
                probe = { uriString, pathHint ->
                    com.example.data.backup.SmartPathRestoreManager.probeWithAndroidSaf(
                        appContext,
                        uriString,
                        pathHint,
                    )
                },
            )
        }
        val report = withContext(Dispatchers.IO) {
            repository.applyBackupSnapshot(
                snapshot = snapshot,
                mode = ImportMode.REPLACE,
                fallbackHomeTitle = appContext.getString(R.string.tabs_home_title),
                permissionChecker = { uri -> SafLibrarySaver.hasReadTreePermission(appContext, uri) },
            )
        }
        val afterImportSettings = repository.settings.first()
        val pathResult = withContext(Dispatchers.IO) {
            com.example.data.backup.SmartPathRestoreManager.applyPlanAtomically(
                plan = pathPlan,
                currentSettings = currentSettings,
                currentDirectories = afterImportSettings.libraryDirectoriesConfig,
                persistPaths = { manga, converter, excluder, directories ->
                    repository.setMangaLibraryUri(manga)
                    repository.setConverterOutputUri(converter)
                    repository.setExcluderMangaUri(excluder)
                    repository.setLibraryDirectoriesConfig(directories)
                },
            )
        }
        if (pathResult.rolledBack) {
            _events.tryEmit(
                BrowserUiEvent.ShowMessage(
                    pathResult.errorMessage ?: "กู้คืน Path จาก Workspace ไม่สำเร็จ — เก็บค่าเดิมไว้",
                ),
            )
        }

        val restoredSettings = repository.settings.first()
        adBlockEngine.globalEnabled = restoredSettings.globalAdBlockEnabled
        adFilterController.setGlobalEnabled(restoredSettings.globalAdBlockEnabled)
        popupRedirectGuard.enabled = restoredSettings.popupBlockerEnabled
        if (snapshot.adFilterLists.isNotEmpty()) {
            adFilterController.applyFilterPreferences(
                items = snapshot.adFilterLists.map {
                    AdFilterController.FilterListPreferenceSpec(
                        name = it.name,
                        url = it.url,
                        isEnabled = it.isEnabled,
                    )
                },
                replaceExisting = true,
            )
        }
        adBlockEngine.updateSiteOverrides(repository.getSiteOverridesOnce())
        adBlockEngine.updateCustomBlockRules(repository.getCustomBlockRulesOnce())
        mangaEnhancementManager.applyConfigFromPreferences(restoredSettings.enhancerConfigJson)
        if (restoredSettings.enhancerModelsMetadataJson.isNotBlank()) {
            mangaEnhancementManager.restoreMetadataFromBackup(restoredSettings.enhancerModelsMetadataJson)
        }
        quickConverterCoordinator.refreshOutputFolderDisplay()
        _directoryHealth.value = DirectoryHealthChecker.evaluate(appContext, restoredSettings)
        if (restoredSettings.initialSetupCompleted && _directoryHealth.value.coreLibraryReady) {
            _showInitialSetup.value = false
        }
        if (libraryState.value.isLibraryOpen) {
            libraryCoordinator.refreshLibrary(selectDefaultOnOpen = true)
        }
        _events.tryEmit(
            BrowserUiEvent.ShowMessage(
                "กู้คืนข้อมูลจาก Workspace 2seekr แล้ว (${report.importedHistory} history, ${report.importedBookmarks} bookmarks)",
            ),
        )
        return true
    }

    fun requestExcluderMangaFolderPicker() {
        pendingSafRequest = PendingSafRequest.ExcluderManga
        _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker)
    }

    fun requestFolderForSelectedDirectory() {
        val selectedId = libraryState.value.selectedDirectoryId
        pendingSafRequest = if (!selectedId.isNullOrBlank()) {
            PendingSafRequest.AssignSelectedDirectory(selectedId)
        } else {
            PendingSafRequest.MangaLibrary
        }
        _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker)
    }

    fun requestAddLibraryDirectory() {
        pendingSafRequest = PendingSafRequest.AddDirectory
        _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker)
    }

    fun updateAddDirectoryName(name: String) {
        _directoryDialogState.update { cur ->
            if (cur is LibraryDirectoryDialogState.AddName) cur.copy(displayName = name) else cur
        }
    }

    fun confirmAddLibraryDirectory() {
        val dialog = _directoryDialogState.value as? LibraryDirectoryDialogState.AddName ?: return
        viewModelScope.launch {
            val settings = repository.settings.first()
            val synced = LibraryDirectoryManager.initializeOrSync(
                config = settings.libraryDirectoriesConfig,
                legacyMangaLibraryUri = settings.mangaLibraryUri,
                legacyConverterOutputUri = settings.converterOutputUri,
                legacyExcluderMangaUri = settings.excluderMangaUri,
            )
            when (val res = LibraryDirectoryManager.addDirectory(
                config = synced,
                displayName = dialog.displayName,
                treeUri = dialog.treeUri,
            )) {
                is DirectoryMutationResult.Success -> {
                    repository.setLibraryDirectoriesConfig(res.config)
                    _directoryDialogState.value = null
                    quickConverterCoordinator.refreshRegisteredFolders()
                    libraryCoordinator.refreshLibrary(preferredSelectionId = res.affectedEntry.id)
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(
                                R.string.library_dir_added_msg,
                                res.affectedEntry.displayName,
                            ),
                        ),
                    )
                }

                DirectoryMutationResult.DuplicateUri -> {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_dir_duplicate_error),
                        ),
                    )
                }

                DirectoryMutationResult.InvalidName -> {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_dir_invalid_name),
                        ),
                    )
                }

                DirectoryMutationResult.ProtectedOrLocked,
                DirectoryMutationResult.InvalidUri,
                DirectoryMutationResult.NotFound -> {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                }
            }
        }
    }

    fun openEditDirectoryDialog(entry: LibraryDirectoryEntry) {
        _directoryDialogState.value = LibraryDirectoryDialogState.Edit(
            entryId = entry.id,
            displayName = entry.displayName,
            pendingTreeUri = entry.treeUri.ifBlank { null },
            hasChangedLocation = false,
            isLocked = entry.effectiveLocked,
            isSystemProtected = entry.isSystemProtected,
        )
    }

    fun updateEditDirectoryName(name: String) {
        _directoryDialogState.update { cur ->
            if (cur is LibraryDirectoryDialogState.Edit && !cur.isSystemProtected) {
                cur.copy(displayName = name)
            } else {
                cur
            }
        }
    }

    fun toggleEditDirectoryLocked(locked: Boolean) {
        _directoryDialogState.update { cur ->
            if (cur is LibraryDirectoryDialogState.Edit && !cur.isSystemProtected) {
                cur.copy(isLocked = locked)
            } else {
                cur
            }
        }
    }

    fun requestPickFolderForEditDirectory(entryId: String) {
        pendingSafRequest = PendingSafRequest.EditDirectoryLocation(entryId)
        _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker)
    }

    fun saveEditedDirectory() {
        val dialog = _directoryDialogState.value as? LibraryDirectoryDialogState.Edit ?: return
        viewModelScope.launch {
            val settings = repository.settings.first()
            val synced = LibraryDirectoryManager.initializeOrSync(
                config = settings.libraryDirectoriesConfig,
                legacyMangaLibraryUri = settings.mangaLibraryUri,
                legacyConverterOutputUri = settings.converterOutputUri,
                legacyExcluderMangaUri = settings.excluderMangaUri,
            )
            val newTreeOrNull = if (dialog.hasChangedLocation) dialog.pendingTreeUri else null
            when (val res = LibraryDirectoryManager.editDirectory(
                config = synced,
                entryId = dialog.entryId,
                newDisplayName = dialog.displayName,
                newTreeUri = newTreeOrNull,
                newLocked = if (dialog.isSystemProtected) true else dialog.isLocked,
            )) {
                is DirectoryMutationResult.Success -> {
                    repository.setLibraryDirectoriesConfig(res.config)
                    if (dialog.hasChangedLocation) {
                        when (res.affectedEntry.defaultKind) {
                            DefaultDirectoryKind.MANGA_LIBRARY ->
                                repository.setMangaLibraryUri(res.affectedEntry.treeUri)

                            DefaultDirectoryKind.DESTINATION ->
                                repository.setConverterOutputUri(res.affectedEntry.treeUri)

                            DefaultDirectoryKind.EXCLUDER_MANGA ->
                                repository.setExcluderMangaUri(res.affectedEntry.treeUri)

                            null -> Unit
                        }
                    }
                    _directoryDialogState.value = null
                    quickConverterCoordinator.refreshRegisteredFolders()
                    libraryCoordinator.refreshLibrary(preferredSelectionId = res.affectedEntry.id)
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_dir_updated_msg),
                        ),
                    )
                }

                DirectoryMutationResult.DuplicateUri -> {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_dir_duplicate_error),
                        ),
                    )
                }

                DirectoryMutationResult.InvalidName -> {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_dir_invalid_name),
                        ),
                    )
                }

                DirectoryMutationResult.ProtectedOrLocked -> {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_dir_system_protected_note),
                        ),
                    )
                }

                DirectoryMutationResult.InvalidUri,
                DirectoryMutationResult.NotFound -> {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                }
            }
        }
    }

    fun requestRemoveDirectory(entry: LibraryDirectoryEntry) {
        when {
            entry.isSystemProtected -> {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        appContext.getString(R.string.library_dir_system_cannot_remove, entry.displayName),
                    ),
                )
            }
            entry.effectiveLocked -> {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        appContext.getString(R.string.library_dir_locked_cannot_remove, entry.displayName),
                    ),
                )
            }
            else -> {
                _directoryDialogState.value = LibraryDirectoryDialogState.RemoveConfirm(entry)
            }
        }
    }

    fun confirmRemoveDirectory(entryId: String) {
        viewModelScope.launch {
            val settings = repository.settings.first()
            val synced = LibraryDirectoryManager.initializeOrSync(
                config = settings.libraryDirectoriesConfig,
                legacyMangaLibraryUri = settings.mangaLibraryUri,
                legacyConverterOutputUri = settings.converterOutputUri,
                legacyExcluderMangaUri = settings.excluderMangaUri,
            )
            val removed = synced.entries.firstOrNull { it.id == entryId }
            if (removed == null || removed.effectiveLocked) {
                _directoryDialogState.value = null
                if (removed != null) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(
                                if (removed.isSystemProtected) {
                                    R.string.library_dir_system_cannot_remove
                                } else {
                                    R.string.library_dir_locked_cannot_remove
                                },
                                removed.displayName,
                            ),
                        ),
                    )
                }
                return@launch
            }
            val (nextConfig, fallbackId) = LibraryDirectoryManager.removeDirectory(synced, entryId)
            repository.setLibraryDirectoriesConfig(nextConfig)
            _directoryDialogState.value = null
            quickConverterCoordinator.refreshRegisteredFolders()
            libraryCoordinator.refreshLibrary(preferredSelectionId = fallbackId)
            _events.tryEmit(
                BrowserUiEvent.ShowMessage(
                    appContext.getString(R.string.library_dir_removed_msg, removed.displayName),
                ),
            )
        }
    }

    fun dismissDirectoryDialog() {
        _directoryDialogState.value = null
    }

    fun requestConverterOutputFolderPicker() {
        pendingSafRequest = PendingSafRequest.ConverterOutput
        _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker)
    }

    fun resetConverterOutputFolder() {
        viewModelScope.launch {
            repository.setConverterOutputUri("")
            val settings = repository.settings.first()
            val synced = LibraryDirectoryManager.initializeOrSync(
                config = settings.libraryDirectoriesConfig,
                legacyMangaLibraryUri = settings.mangaLibraryUri,
                legacyConverterOutputUri = "",
                legacyExcluderMangaUri = settings.excluderMangaUri,
            )
            val updated = LibraryDirectoryManager.syncDefaultUriFromSettings(
                config = synced,
                kind = DefaultDirectoryKind.DESTINATION,
                newUri = "",
            )
            repository.setLibraryDirectoriesConfig(updated)
            quickConverterCoordinator.refreshRegisteredFolders()
            if (libraryState.value.isLibraryOpen) {
                libraryCoordinator.refreshLibrary()
            }
            _events.tryEmit(
                BrowserUiEvent.ShowMessage(
                    appContext.getString(R.string.settings_converter_output_reset_done),
                ),
            )
        }
    }

    fun openQuickConverter() {
        if (!_directoryHealth.value.isExcluderReady) {
            _events.tryEmit(
                BrowserUiEvent.ShowMessage(
                    appContext.getString(R.string.excluder_manga_required_notice),
                ),
            )
            return
        }
        if (!_directoryHealth.value.isConverterPathReady) {
            _events.tryEmit(
                BrowserUiEvent.ShowMessage(
                    appContext.getString(R.string.cbz_reformat_pick_folder_prompt),
                ),
            )
            return
        }
        quickConverterCoordinator.openQueueSetup()
    }

    fun requestZipPicker() {
        _events.tryEmit(BrowserUiEvent.LaunchZipPicker)
    }

    fun onZipFilePicked(zipUri: Uri) {
        val targetOverride = if (libraryState.value.isLibraryOpen) {
            libraryCoordinator.activeSelectedTreeUri()
        } else {
            ""
        }
        mangaCoordinator.openForZipImport(
            zipUri = zipUri,
            targetTreeUriOverride = targetOverride,
        ) {
            if (libraryState.value.isLibraryOpen) {
                libraryCoordinator.refreshLibrary()
            }
        }
    }

    fun openMangaLibrary() {
        closeSheet()
        libraryCoordinator.openLibrary()
    }

    fun openEditCbzInfo(chapter: CbzChapterItem) {
        if (readerState.value.isFullscreen) {
            libraryCoordinator.setFullscreen(false)
        }
        mangaCoordinator.openForEditCbz(chapter) { updatedUri ->
            libraryCoordinator.onChapterEdited(updatedUri)
        }
    }

    fun openEditSeries(group: LibrarySeriesGroup) {
        seriesEditCoordinator.openForSeries(group)
    }

    fun openCbzReformat() {
        viewModelScope.launch {
            val settings = repository.settings.first()
            val converterPathUri = settings.converterOutputUri.trim()
            cbzReformatCoordinator.reopenOrStart(preferredTreeUri = converterPathUri)
        }
    }

    fun openReFix() {
        // ReFixCoordinator re-reads settings and validates current SAF grants on every open.
        // Do not gate this action using the asynchronously refreshed directoryHealth cache.
        reFixCoordinator.openOrReopen()
    }

    fun openExcluderViewer() {
        excluderViewerCoordinator.openViewer()
    }

    fun requestCbzReformatOutputFolderPicker() {
        pendingSafRequest = PendingSafRequest.CbzReformatOutput
        _events.tryEmit(BrowserUiEvent.LaunchSafFolderPicker)
    }

    fun onSafTreePicked(treeUri: Uri) {
        val request = pendingSafRequest
        pendingSafRequest = PendingSafRequest.MangaLibrary
        when (request) {
            is PendingSafRequest.RemapBackupPath -> {
                val granted = SafLibrarySaver.persistTreePermission(appContext, treeUri) ||
                    SafLibrarySaver.persistReadTreePermission(appContext, treeUri)
                if (!granted) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                    return
                }
                viewModelScope.launch {
                    val cur = _pendingImportConfirmation.value ?: return@launch
                    val plan = cur.smartPathPlan ?: return@launch
                    val updatedPlan = withContext(Dispatchers.IO) {
                        com.example.data.backup.SmartPathRestoreManager.remapSingleItem(
                            plan = plan,
                            itemId = request.itemId,
                            newUri = treeUri.toString(),
                            probe = { uriString, hint ->
                                com.example.data.backup.SmartPathRestoreManager.probeWithAndroidSaf(
                                    appContext,
                                    uriString,
                                    hint,
                                )
                            },
                        )
                    }
                    _pendingImportConfirmation.value = cur.copy(
                        smartPathPlan = updatedPlan,
                        directoriesNeedingReconnectionCount = updatedPlan.problemCount,
                    )
                }
            }

            PendingSafRequest.RemapBackupRoot -> {
                val granted = SafLibrarySaver.persistTreePermission(appContext, treeUri) ||
                    SafLibrarySaver.persistReadTreePermission(appContext, treeUri)
                if (!granted) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                    return
                }
                viewModelScope.launch {
                    val cur = _pendingImportConfirmation.value ?: return@launch
                    val plan = cur.smartPathPlan ?: return@launch
                    val (updatedPlan, mappedCount) = withContext(Dispatchers.IO) {
                        val children = SafLibrarySaver.listRootSubfoldersByKey(appContext, treeUri.toString())
                        com.example.data.backup.SmartPathRestoreManager.suggestSubdirectoryMappings(
                            plan = plan,
                            childFolderNameToUri = children,
                            probe = { uriString, hint ->
                                com.example.data.backup.SmartPathRestoreManager.probeWithAndroidSaf(
                                    appContext,
                                    uriString,
                                    hint,
                                )
                            },
                        )
                    }
                    _pendingImportConfirmation.value = cur.copy(
                        smartPathPlan = updatedPlan,
                        directoriesNeedingReconnectionCount = updatedPlan.problemCount,
                    )
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            if (mappedCount > 0) {
                                "Matched and verified $mappedCount folder(s) automatically."
                            } else {
                                "No matching subfolders found inside the selected root folder."
                            },
                        ),
                    )
                }
            }

            PendingSafRequest.CbzReformatOutput -> {
                cbzReformatCoordinator.startFromOutputTree(treeUri)
                if (libraryState.value.isLibraryOpen) {
                    libraryCoordinator.refreshLibrary()
                }
            }

            PendingSafRequest.AddDirectory -> {
                if (!SafLibrarySaver.persistTreePermission(appContext, treeUri) &&
                    !SafLibrarySaver.persistReadTreePermission(appContext, treeUri)
                ) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                    return
                }
                viewModelScope.launch {
                    val settings = repository.settings.first()
                    val synced = LibraryDirectoryManager.initializeOrSync(
                        config = settings.libraryDirectoriesConfig,
                        legacyMangaLibraryUri = settings.mangaLibraryUri,
                        legacyConverterOutputUri = settings.converterOutputUri,
                        legacyExcluderMangaUri = settings.excluderMangaUri,
                    )
                    if (LibraryDirectoryManager.hasDuplicateUri(synced, treeUri.toString())) {
                        _events.tryEmit(
                            BrowserUiEvent.ShowMessage(
                                appContext.getString(R.string.library_dir_duplicate_error),
                            ),
                        )
                    } else {
                        val suggested = SafLibrarySaver.suggestFolderDisplayName(appContext, treeUri)
                        _directoryDialogState.value = LibraryDirectoryDialogState.AddName(
                            treeUri = treeUri.toString(),
                            displayName = suggested,
                        )
                    }
                }
            }

            is PendingSafRequest.EditDirectoryLocation -> {
                if (!SafLibrarySaver.persistTreePermission(appContext, treeUri) &&
                    !SafLibrarySaver.persistReadTreePermission(appContext, treeUri)
                ) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                    return
                }
                viewModelScope.launch {
                    val settings = repository.settings.first()
                    val synced = LibraryDirectoryManager.initializeOrSync(
                        config = settings.libraryDirectoriesConfig,
                        legacyMangaLibraryUri = settings.mangaLibraryUri,
                        legacyConverterOutputUri = settings.converterOutputUri,
                        legacyExcluderMangaUri = settings.excluderMangaUri,
                    )
                    if (LibraryDirectoryManager.hasDuplicateUri(
                            synced,
                            treeUri.toString(),
                            excludeEntryId = request.entryId,
                        )
                    ) {
                        _events.tryEmit(
                            BrowserUiEvent.ShowMessage(
                                appContext.getString(R.string.library_dir_duplicate_error),
                            ),
                        )
                    } else {
                        _directoryDialogState.update { cur ->
                            if (cur is LibraryDirectoryDialogState.Edit && cur.entryId == request.entryId) {
                                cur.copy(
                                    pendingTreeUri = treeUri.toString(),
                                    hasChangedLocation = true,
                                )
                            } else {
                                cur
                            }
                        }
                    }
                }
            }

            is PendingSafRequest.AssignSelectedDirectory -> {
                if (!SafLibrarySaver.persistTreePermission(appContext, treeUri)) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                    return
                }
                viewModelScope.launch {
                    val settings = repository.settings.first()
                    val synced = LibraryDirectoryManager.initializeOrSync(
                        config = settings.libraryDirectoriesConfig,
                        legacyMangaLibraryUri = settings.mangaLibraryUri,
                        legacyConverterOutputUri = settings.converterOutputUri,
                        legacyExcluderMangaUri = settings.excluderMangaUri,
                    )
                    when (val res = LibraryDirectoryManager.assignTreeUriToEntry(
                        config = synced,
                        entryId = request.entryId,
                        newTreeUri = treeUri.toString(),
                    )) {
                        is DirectoryMutationResult.Success -> {
                            repository.setLibraryDirectoriesConfig(res.config)
                            when (res.affectedEntry.defaultKind) {
                                DefaultDirectoryKind.MANGA_LIBRARY ->
                                    repository.setMangaLibraryUri(res.affectedEntry.treeUri)

                                DefaultDirectoryKind.DESTINATION ->
                                    repository.setConverterOutputUri(res.affectedEntry.treeUri)

                                DefaultDirectoryKind.EXCLUDER_MANGA ->
                                    repository.setExcluderMangaUri(res.affectedEntry.treeUri)

                                null -> Unit
                            }
                            quickConverterCoordinator.refreshOutputFolderDisplay()
                            libraryCoordinator.refreshLibrary(preferredSelectionId = res.affectedEntry.id)
                            _events.tryEmit(
                                BrowserUiEvent.ShowMessage(
                                    appContext.getString(R.string.settings_manga_folder_saved),
                                ),
                            )
                        }

                        DirectoryMutationResult.DuplicateUri -> {
                            _events.tryEmit(
                                BrowserUiEvent.ShowMessage(
                                    appContext.getString(R.string.library_dir_duplicate_error),
                                ),
                            )
                        }

                        else -> {
                            _events.tryEmit(
                                BrowserUiEvent.ShowMessage(
                                    appContext.getString(R.string.library_directory_inaccessible),
                                ),
                            )
                        }
                    }
                }
            }

            PendingSafRequest.WorkspaceRootFolder -> {
                if (!SafLibrarySaver.persistTreePermission(appContext, treeUri)) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                    return
                }
                viewModelScope.launch {
                    workspaceSyncReady = false
                    val workspaceResult = withContext(Dispatchers.IO) {
                        WorkspaceDataManager.ensureWorkspaceTreeUriWithStatus(appContext, treeUri)
                    }
                    val workspaceUri = workspaceResult?.treeUri?.toString().orEmpty()
                    if (workspaceUri.isBlank()) {
                        workspaceSyncReady = true
                        _events.tryEmit(
                            BrowserUiEvent.ShowMessage("ไม่สามารถสร้างโฟลเดอร์ 2seekr ในตำแหน่งที่เลือกได้"),
                        )
                        return@launch
                    }
                    repository.setWorkspaceFolderUri(workspaceUri)
                    try {
                        restoreWorkspaceIfFreshInstall(workspaceUri)
                    } catch (error: Exception) {
                        _events.tryEmit(
                            BrowserUiEvent.ShowMessage(
                                "ไม่สามารถกู้คืน Workspace 2seekr ได้: ${error.message.orEmpty().take(120)}",
                            ),
                        )
                    } finally {
                        workspaceSyncReady = true
                    }
                    persistWorkspaceSnapshot()
                    val messageRes = if (workspaceResult?.created == true) {
                        R.string.workspace_created_notice
                    } else {
                        R.string.workspace_connected_notice
                    }
                    _events.tryEmit(BrowserUiEvent.ShowMessage(appContext.getString(messageRes)))
                }
            }

            PendingSafRequest.ConverterOutput -> {
                if (!SafLibrarySaver.persistTreePermission(appContext, treeUri)) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.quick_converter_reason_permission),
                        ),
                    )
                    return
                }
                viewModelScope.launch {
                    val uriStr = treeUri.toString()
                    repository.setConverterOutputUri(uriStr)
                    val settings = repository.settings.first()
                    val synced = LibraryDirectoryManager.initializeOrSync(
                        config = settings.libraryDirectoriesConfig,
                        legacyMangaLibraryUri = settings.mangaLibraryUri,
                        legacyConverterOutputUri = uriStr,
                        legacyExcluderMangaUri = settings.excluderMangaUri,
                    )
                    val updated = LibraryDirectoryManager.syncDefaultUriFromSettings(
                        config = synced,
                        kind = DefaultDirectoryKind.DESTINATION,
                        newUri = uriStr,
                    )
                    repository.setLibraryDirectoriesConfig(updated)
                    quickConverterCoordinator.refreshOutputFolderDisplay()
                    if (libraryState.value.isLibraryOpen) {
                        libraryCoordinator.refreshLibrary()
                    }
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.settings_converter_output_saved),
                        ),
                    )
                }
            }

            PendingSafRequest.ExcluderManga -> {
                if (!SafLibrarySaver.persistTreePermission(appContext, treeUri)) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                    return
                }
                viewModelScope.launch {
                    val uriStr = treeUri.toString()
                    repository.setExcluderMangaUri(uriStr)
                    val settings = repository.settings.first()
                    val synced = LibraryDirectoryManager.initializeOrSync(
                        config = settings.libraryDirectoriesConfig,
                        legacyMangaLibraryUri = settings.mangaLibraryUri,
                        legacyConverterOutputUri = settings.converterOutputUri,
                        legacyExcluderMangaUri = uriStr,
                    )
                    val updated = LibraryDirectoryManager.syncDefaultUriFromSettings(
                        config = synced,
                        kind = DefaultDirectoryKind.EXCLUDER_MANGA,
                        newUri = uriStr,
                    )
                    repository.setLibraryDirectoriesConfig(updated)
                    if (libraryState.value.isLibraryOpen) {
                        libraryCoordinator.refreshLibrary()
                    }
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.settings_excluder_manga_saved),
                        ),
                    )
                }
            }

            PendingSafRequest.WorkspaceRootFolder -> {
                if (!SafLibrarySaver.persistTreePermission(appContext, treeUri)) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                    return
                }
                viewModelScope.launch {
                    workspaceSyncReady = false
                    val workspaceUri = withContext(Dispatchers.IO) {
                        WorkspaceDataManager.ensureWorkspaceTreeUri(appContext, treeUri)
                    }?.toString().orEmpty()
                    if (workspaceUri.isBlank()) {
                        workspaceSyncReady = true
                        _events.tryEmit(
                            BrowserUiEvent.ShowMessage("ไม่สามารถสร้างโฟลเดอร์ 2seekr ในตำแหน่งที่เลือกได้"),
                        )
                        return@launch
                    }
                    repository.setWorkspaceFolderUri(workspaceUri)
                    try {
                        restoreWorkspaceIfFreshInstall(workspaceUri)
                    } catch (error: Exception) {
                        _events.tryEmit(
                            BrowserUiEvent.ShowMessage(
                                "ไม่สามารถกู้คืน Workspace 2seekr ได้: ${error.message.orEmpty().take(120)}",
                            ),
                        )
                    } finally {
                        workspaceSyncReady = true
                    }
                    persistWorkspaceSnapshot()
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage("เชื่อมต่อ Workspace 2seekr แล้ว — บันทึกข้อมูลอัตโนมัติ"),
                    )
                }
            }

            PendingSafRequest.InitialRootFolder -> {
                if (!SafLibrarySaver.persistTreePermission(appContext, treeUri)) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                    return
                }
                viewModelScope.launch {
                    val created = withContext(Dispatchers.IO) {
                        Triple(
                            SafLibrarySaver.ensureSubdirectoryTreeUri(
                                context = appContext,
                                parentTreeUri = treeUri,
                                preferredName = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_NAME,
                                aliases = setOf("Manga"),
                            ),
                            SafLibrarySaver.ensureSubdirectoryTreeUri(
                                context = appContext,
                                parentTreeUri = treeUri,
                                preferredName = LibraryDirectoryConfig.DEFAULT_DESTINATION_NAME,
                                aliases = setOf("CBZ"),
                            ),
                            SafLibrarySaver.ensureSubdirectoryTreeUri(
                                context = appContext,
                                parentTreeUri = treeUri,
                                preferredName = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME,
                                aliases = setOf("Excluder"),
                            ),
                        )
                    }
                    val mangaFolderUri = created.first?.toString().orEmpty()
                    val converterFolderUri = created.second?.toString().orEmpty()
                    val excluderFolderUri = created.third?.toString().orEmpty()
                    val workspaceResult = withContext(Dispatchers.IO) {
                        WorkspaceDataManager.ensureWorkspaceTreeUriWithStatus(appContext, treeUri)
                    }
                    val workspaceFolderUri = workspaceResult?.treeUri?.toString().orEmpty()
                    if (mangaFolderUri.isBlank() || converterFolderUri.isBlank() ||
                        excluderFolderUri.isBlank() || workspaceFolderUri.isBlank()
                    ) {
                        _events.tryEmit(
                            BrowserUiEvent.ShowMessage(
                                appContext.getString(R.string.setup_root_folder_creation_failed),
                            ),
                        )
                        return@launch
                    }

                    workspaceSyncReady = false
                    repository.setMangaLibraryUri(mangaFolderUri)
                    repository.setConverterOutputUri(converterFolderUri)
                    repository.setExcluderMangaUri(excluderFolderUri)
                    repository.setWorkspaceFolderUri(workspaceFolderUri)
                    val settings = repository.settings.first()
                    var config = LibraryDirectoryManager.initializeOrSync(
                        config = settings.libraryDirectoriesConfig,
                        legacyMangaLibraryUri = mangaFolderUri,
                        legacyConverterOutputUri = converterFolderUri,
                        legacyExcluderMangaUri = excluderFolderUri,
                    )
                    config = LibraryDirectoryManager.syncDefaultUriFromSettings(
                        config = config,
                        kind = DefaultDirectoryKind.MANGA_LIBRARY,
                        newUri = mangaFolderUri,
                    )
                    config = LibraryDirectoryManager.syncDefaultUriFromSettings(
                        config = config,
                        kind = DefaultDirectoryKind.DESTINATION,
                        newUri = converterFolderUri,
                    )
                    config = LibraryDirectoryManager.syncDefaultUriFromSettings(
                        config = config,
                        kind = DefaultDirectoryKind.EXCLUDER_MANGA,
                        newUri = excluderFolderUri,
                    )
                    repository.setLibraryDirectoriesConfig(config)
                    try {
                        restoreWorkspaceIfFreshInstall(workspaceFolderUri)
                    } catch (error: Exception) {
                        _events.tryEmit(
                            BrowserUiEvent.ShowMessage(
                                "ไม่สามารถกู้คืน Workspace 2seekr ได้: ${error.message.orEmpty().take(120)}",
                            ),
                        )
                    } finally {
                        workspaceSyncReady = true
                    }
                    mangaCoordinator.onSafFolderPicked(mangaFolderUri)
                    quickConverterCoordinator.refreshOutputFolderDisplay()
                    _directoryHealth.value = DirectoryHealthChecker.evaluate(
                        appContext,
                        repository.settings.first(),
                    )
                    if (libraryState.value.isLibraryOpen) {
                        libraryCoordinator.refreshLibrary(
                            preferredSelectionId = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_ID,
                        )
                    }
                    val readyMessageRes = if (workspaceResult?.created == true) {
                        R.string.setup_root_folder_ready_workspace_created
                    } else {
                        R.string.setup_root_folder_ready
                    }
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(appContext.getString(readyMessageRes)),
                    )
                }
            }

            PendingSafRequest.MangaLibrary -> {
                if (!SafLibrarySaver.persistTreePermission(appContext, treeUri)) {
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            appContext.getString(R.string.library_directory_inaccessible),
                        ),
                    )
                    return
                }
                val uriStr = treeUri.toString()
                mangaCoordinator.onSafFolderPicked(uriStr)
                viewModelScope.launch {
                    val settings = repository.settings.first()
                    val synced = LibraryDirectoryManager.initializeOrSync(
                        config = settings.libraryDirectoriesConfig,
                        legacyMangaLibraryUri = uriStr,
                        legacyConverterOutputUri = settings.converterOutputUri,
                        legacyExcluderMangaUri = settings.excluderMangaUri,
                    )
                    val updated = LibraryDirectoryManager.syncDefaultUriFromSettings(
                        config = synced,
                        kind = DefaultDirectoryKind.MANGA_LIBRARY,
                        newUri = uriStr,
                    )
                    repository.setLibraryDirectoriesConfig(updated)
                    quickConverterCoordinator.refreshOutputFolderDisplay()
                    if (libraryState.value.isLibraryOpen) {
                        libraryCoordinator.refreshLibrary()
                    }
                }
            }
        }
    }

    fun onSafPickerCancelled() {
        val request = pendingSafRequest
        pendingSafRequest = PendingSafRequest.MangaLibrary
        when (request) {
            PendingSafRequest.MangaLibrary -> mangaCoordinator.onSafPickerCancelled()
            PendingSafRequest.InitialRootFolder,
            PendingSafRequest.WorkspaceRootFolder,
            PendingSafRequest.ConverterOutput,
            PendingSafRequest.ExcluderManga,
            PendingSafRequest.CbzReformatOutput,
            PendingSafRequest.AddDirectory,
            is PendingSafRequest.EditDirectoryLocation,
            is PendingSafRequest.AssignSelectedDirectory,
            is PendingSafRequest.RemapBackupPath,
            PendingSafRequest.RemapBackupRoot -> Unit
        }
    }

    override fun onCleared() {
        super.onCleared()
        mangaCoordinator.cleanupAllTemp()
        quickConverterCoordinator.cleanupAllTemp()
        seriesEditCoordinator.cleanupAllTemp()
        cbzReformatCoordinator.cleanupAllTemp()
        reFixCoordinator.cleanupAllTemp()
        excluderViewerCoordinator.cleanupTemp()
        compareAndDeleteCoordinator.cleanupTemp()
        quickMoveFailedCoordinator.cleanupTemp()
        seriesMoveCasCoordinator.cleanupTemp()
        libraryCoordinator.cleanupReaderTemp()
        webViews.values.forEach {
            it.stopLoading()
            it.destroy()
        }
        webViews.clear()
        runtimes.clear()
    }

    private fun resolveHomeDestination(homepageUrl: String): String =
        if (homepageUrl.isBlank()) UrlUtils.HOME_URL else homepageUrl

    private fun liveMapOrDefault(map: Map<Long, TabLiveState>, tabId: Long): TabLiveState =
        map[tabId] ?: TabLiveState()

    private fun updateLiveState(tabId: Long, transform: (TabLiveState) -> TabLiveState) {
        liveStatesFlow.update { current ->
            val prev = current[tabId] ?: TabLiveState()
            current + (tabId to transform(prev))
        }
    }

    private data class BaseTuple(
        val initialized: Boolean,
        val workspace: TabWorkspaceState,
        val activeTabId: Long,
        val liveMap: Map<Long, TabLiveState>,
        val settings: BrowserSettingsState,
    )

    private data class AuxTuple(
        val sheet: BrowserSheet,
        val bookmarks: List<BookmarkEntity>,
        val history: List<HistoryEntity>,
        val siteOverrides: Map<String, Boolean>,
        val downloads: List<DownloadItemUi>,
    )
}
