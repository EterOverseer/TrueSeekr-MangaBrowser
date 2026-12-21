package com.example.manga

import android.content.Context
import android.net.Uri
import com.example.R
import com.example.data.db.ReadingProgressEntity
import com.example.data.repository.BrowserRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class ReaderMode {
    VERTICAL_SCROLL,
    PAGE_BY_PAGE,
}

data class MangaLibraryUiState(
    val isLibraryOpen: Boolean = false,
    val isScanning: Boolean = false,
    val hasValidPermission: Boolean = false,
    val hasWritePermission: Boolean = false,
    val directories: List<LibraryDirectoryEntry> = emptyList(),
    val selectedDirectoryId: String? = null,
    val selectedDirectoryDisplayName: String = "",
    val selectedEffectiveTreeUri: String = "",
    val directoryErrorMessage: String? = null,
    val reconnectionNeededDirectoryIds: Set<String> = emptySet(),
    val isExcluderReady: Boolean = false,
    val isConverterPathReady: Boolean = false,
    val searchQuery: String = "",
    val seriesGroups: List<LibrarySeriesGroup> = emptyList(),
    val progressMap: Map<String, ReadingProgressEntity> = emptyMap(),
    val expandedSeriesFolders: Set<String> = emptySet(),
    val listScrollIndex: Int = 0,
    val listScrollOffset: Int = 0,
    val gridScrollIndex: Int = 0,
    val gridScrollOffset: Int = 0,
    val selectedGridSeriesFolder: String? = null,
    val isSelectionMode: Boolean = false,
    val selectedChapterKeys: Set<String> = emptySet(),
)

data class MangaReaderUiState(
    val isOpen: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val session: OpenedCbzSession? = null,
    val initialPageIndex: Int = 0,
    val currentPageIndex: Int = 0,
    val readerMode: ReaderMode = ReaderMode.VERTICAL_SCROLL,
    val rightToLeft: Boolean = true,
    val isFullscreen: Boolean = false,
    val nextChapter: CbzChapterItem? = null,
)

class MangaLibraryCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val processCenter: com.example.process.GlobalProcessCenter? = null,
) {
    private val _libraryState = MutableStateFlow(MangaLibraryUiState())
    val libraryState: StateFlow<MangaLibraryUiState> = _libraryState.asStateFlow()

    private val _readerState = MutableStateFlow(MangaReaderUiState())
    val readerState: StateFlow<MangaReaderUiState> = _readerState.asStateFlow()

    private val readerCacheBaseDir = File(context.cacheDir, "cbz_reader_temp")
    private var scanJob: Job? = null
    private var openChapterJob: Job? = null
    private var saveProgressJob: Job? = null

    init {
        scope.launch {
            repository.readingProgressMap.collect { map ->
                _libraryState.update { it.copy(progressMap = map) }
            }
        }
    }

    fun openLibrary() {
        scanJob?.cancel()
        _libraryState.update {
            it.copy(
                isLibraryOpen = true,
                selectedDirectoryId = null,
                expandedSeriesFolders = emptySet(),
                listScrollIndex = 0,
                listScrollOffset = 0,
                gridScrollIndex = 0,
                gridScrollOffset = 0,
                selectedGridSeriesFolder = null,
            )
        }
        refreshLibrary(selectDefaultOnOpen = true)
    }

    fun closeLibrary() {
        _libraryState.update {
            it.copy(
                isLibraryOpen = false,
                isSelectionMode = false,
                selectedChapterKeys = emptySet(),
            )
        }
    }

    fun updateSearchQuery(query: String) {
        _libraryState.update { it.copy(searchQuery = query) }
    }

    fun toggleSeriesExpanded(seriesFolder: String) {
        _libraryState.update { current ->
            val updated = if (seriesFolder in current.expandedSeriesFolders) {
                current.expandedSeriesFolders - seriesFolder
            } else {
                current.expandedSeriesFolders + seriesFolder
            }
            current.copy(expandedSeriesFolders = updated)
        }
    }

    fun updateListScrollPosition(index: Int, offset: Int) {
        _libraryState.update { current ->
            if (current.listScrollIndex == index && current.listScrollOffset == offset) {
                current
            } else {
                current.copy(
                    listScrollIndex = index.coerceAtLeast(0),
                    listScrollOffset = offset.coerceAtLeast(0),
                )
            }
        }
    }

    fun updateGridScrollPosition(index: Int, offset: Int) {
        _libraryState.update { current ->
            if (current.gridScrollIndex == index && current.gridScrollOffset == offset) {
                current
            } else {
                current.copy(
                    gridScrollIndex = index.coerceAtLeast(0),
                    gridScrollOffset = offset.coerceAtLeast(0),
                )
            }
        }
    }

    fun selectGridSeries(seriesFolder: String?) {
        _libraryState.update { it.copy(selectedGridSeriesFolder = seriesFolder) }
    }

    fun selectDirectory(entryId: String) {
        _libraryState.update {
            it.copy(
                selectedDirectoryId = entryId,
                searchQuery = "",
                expandedSeriesFolders = emptySet(),
                listScrollIndex = 0,
                listScrollOffset = 0,
                gridScrollIndex = 0,
                gridScrollOffset = 0,
                selectedGridSeriesFolder = null,
                isSelectionMode = false,
                selectedChapterKeys = emptySet(),
            )
        }
        scope.launch {
            repository.setSelectedLibraryDirectoryId(entryId)
        }
        refreshLibrary(selectDefaultOnOpen = false)
    }

    fun toggleSelectionMode() {
        _libraryState.update { cur ->
            val entering = !cur.isSelectionMode
            cur.copy(
                isSelectionMode = entering,
                selectedChapterKeys = emptySet(),
                expandedSeriesFolders = if (entering && cur.expandedSeriesFolders.isEmpty()) {
                    cur.seriesGroups.map { it.seriesFolder }.toSet()
                } else {
                    cur.expandedSeriesFolders
                },
            )
        }
    }

    fun exitSelectionMode() {
        _libraryState.update {
            it.copy(
                isSelectionMode = false,
                selectedChapterKeys = emptySet(),
            )
        }
    }

    fun toggleChapterSelection(chapter: CbzChapterItem) {
        if (!chapter.isCbz) return
        _libraryState.update { cur ->
            if (!cur.isSelectionMode) return@update cur
            val updated = if (chapter.chapterKey in cur.selectedChapterKeys) {
                cur.selectedChapterKeys - chapter.chapterKey
            } else {
                cur.selectedChapterKeys + chapter.chapterKey
            }
            cur.copy(selectedChapterKeys = updated)
        }
    }

    fun toggleSelectAllCbzChapters() {
        _libraryState.update { cur ->
            if (!cur.isSelectionMode) return@update cur
            val allCbzKeys = cur.seriesGroups
                .flatMap { it.chapters }
                .filter { it.isCbz }
                .map { it.chapterKey }
                .toSet()
            val updated = if (allCbzKeys.isNotEmpty() && cur.selectedChapterKeys.containsAll(allCbzKeys)) {
                emptySet()
            } else {
                allCbzKeys
            }
            cur.copy(selectedChapterKeys = updated)
        }
    }

    fun getSelectedCbzChapters(): List<CbzChapterItem> {
        val state = _libraryState.value
        return state.seriesGroups
            .flatMap { it.chapters }
            .filter { it.isCbz && it.chapterKey in state.selectedChapterKeys }
    }

    fun activeSelectedTreeUri(): String = _libraryState.value.selectedEffectiveTreeUri

    fun refreshLibrary(
        selectDefaultOnOpen: Boolean = false,
        preferredSelectionId: String? = null,
    ) {
        scanJob?.cancel()
        scanJob = scope.launch {
            val settings = repository.settings.first()
            val syncedConfig = LibraryDirectoryManager.initializeOrSync(
                config = settings.libraryDirectoriesConfig,
                legacyMangaLibraryUri = settings.mangaLibraryUri,
                legacyConverterOutputUri = settings.converterOutputUri,
                legacyExcluderMangaUri = settings.excluderMangaUri,
            )
            if (syncedConfig != settings.libraryDirectoriesConfig) {
                repository.setLibraryDirectoriesConfig(syncedConfig)
            }

            val browsable = LibraryDirectoryManager.browsableEntries(syncedConfig)
            val savedSelectedId = settings.selectedLibraryDirectoryId
                .takeIf { savedId -> savedId.isNotBlank() && browsable.any { it.id == savedId } }
            val desiredId = when {
                !preferredSelectionId.isNullOrBlank() -> preferredSelectionId
                selectDefaultOnOpen -> savedSelectedId
                    ?: LibraryDirectoryManager.defaultEntryIdOnOpen(syncedConfig)
                else -> _libraryState.value.selectedDirectoryId
                    ?: savedSelectedId
                    ?: LibraryDirectoryManager.defaultEntryIdOnOpen(syncedConfig)
            }
            val selectedEntry = LibraryDirectoryManager.resolveSelectedEntry(syncedConfig, desiredId)
            val resolvedId = selectedEntry?.id
            val displayName = selectedEntry?.displayName.orEmpty()
            val effectiveUri = LibraryDirectoryManager.effectiveTreeUri(syncedConfig, resolvedId)
            val health = DirectoryHealthChecker.evaluate(context, settings)

            val reconnectionNeededIds = browsable
                .filter { entry ->
                    entry.treeUri.isNotBlank() &&
                        !SafLibrarySaver.hasReadTreePermission(context, entry.treeUri)
                }
                .map { it.id }
                .toSet()

            _libraryState.update {
                it.copy(
                    isScanning = true,
                    directories = browsable,
                    selectedDirectoryId = resolvedId,
                    selectedDirectoryDisplayName = displayName,
                    selectedEffectiveTreeUri = effectiveUri,
                    directoryErrorMessage = null,
                    reconnectionNeededDirectoryIds = reconnectionNeededIds,
                    isExcluderReady = health.isExcluderReady,
                    isConverterPathReady = health.isConverterPathReady,
                )
            }

            val cbzOnlyForSelected = selectedEntry?.defaultKind == DefaultDirectoryKind.DESTINATION
            val scanJobRecord = processCenter?.startJobOrNull(
                com.example.process.JobSubmissionRequest(
                    type = com.example.process.ProcessJobType.SCAN,
                    displayName = "Scan ${displayName.ifBlank { "Library" }}",
                    sourceLocation = effectiveUri,
                    dedupeKey = "library_scan_${resolvedId.orEmpty()}",
                    resourceKeys = if (effectiveUri.isNotBlank()) setOf(effectiveUri) else emptySet(),
                    lockMode = com.example.process.JobLockMode.READ,
                    priority = com.example.process.JobPriority.LOW,
                    onCancelRequested = { scanJob?.cancel() },
                ),
            )
            val result = try {
                CbzLibraryScanner.scanLibrary(
                    context = context,
                    libraryTreeUriString = effectiveUri,
                    cbzOnly = cbzOnlyForSelected,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                scanJobRecord?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        summaryMessage = "Library scan cancelled: $displayName",
                    )
                }
                throw e
            }
            val canWrite = SafLibrarySaver.hasValidTreePermission(context, effectiveUri)
            val errorMsg = if (effectiveUri.isNotBlank() && !result.hasValidLibraryPermission) {
                context.getString(R.string.library_directory_inaccessible)
            } else {
                null
            }
            val totalChaptersFound = result.seriesGroups.sumOf { it.chapters.size }
            scanJobRecord?.let {
                processCenter?.completeJob(
                    jobId = it.jobId,
                    finalStatus = if (errorMsg != null) {
                        com.example.process.ProcessJobStatus.COMPLETED_WITH_WARNINGS
                    } else {
                        com.example.process.ProcessJobStatus.COMPLETED
                    },
                    completedItems = totalChaptersFound,
                    totalItems = totalChaptersFound,
                    warningItems = if (errorMsg != null) 1 else 0,
                    summaryMessage = "Scanned ${result.seriesGroups.size} series ($totalChaptersFound items) in $displayName",
                    errorMessage = errorMsg.orEmpty(),
                )
            }

            _libraryState.update {
                it.copy(
                    isScanning = false,
                    hasValidPermission = result.hasValidLibraryPermission,
                    hasWritePermission = canWrite,
                    directories = browsable,
                    selectedDirectoryId = resolvedId,
                    selectedDirectoryDisplayName = displayName,
                    selectedEffectiveTreeUri = effectiveUri,
                    directoryErrorMessage = errorMsg,
                    reconnectionNeededDirectoryIds = reconnectionNeededIds,
                    isExcluderReady = health.isExcluderReady,
                    isConverterPathReady = health.isConverterPathReady,
                    seriesGroups = result.seriesGroups,
                )
            }
        }
    }

    fun openChapterToRead(chapter: CbzChapterItem, seriesChapters: List<CbzChapterItem>) {
        openChapterJob?.cancel()
        persistCurrentReaderProgressNow()

        val currentIdx = seriesChapters.indexOfFirst { it.documentUri == chapter.documentUri }
        val next = if (currentIdx >= 0 && currentIdx + 1 < seriesChapters.size) {
            seriesChapters[currentIdx + 1]
        } else {
            null
        }

        _readerState.update {
            it.copy(
                isOpen = true,
                isLoading = true,
                errorMessage = null,
                session = null,
                nextChapter = next,
            )
        }

        openChapterJob = scope.launch {
            try {
                val session = CbzLibraryScanner.openChapterForReading(
                    context = context,
                    chapter = chapter,
                    cacheBaseDir = readerCacheBaseDir,
                )
                val savedProgress = repository.getReadingProgressOnce(chapter.chapterKey)
                val maxIdx = (session.pages.size - 1).coerceAtLeast(0)
                val startPage = (savedProgress?.lastPageIndex ?: 0).coerceIn(0, maxIdx)

                _readerState.update {
                    it.copy(
                        isLoading = false,
                        session = session,
                        initialPageIndex = startPage,
                        currentPageIndex = startPage,
                        rightToLeft = session.rightToLeft,
                    )
                }
            } catch (e: Exception) {
                _readerState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "ไม่สามารถเปิดไฟล์ CBZ ได้",
                    )
                }
            }
        }
    }

    fun openNextChapter() {
        val next = _readerState.value.nextChapter ?: return
        val seriesGroup = _libraryState.value.seriesGroups.firstOrNull { group ->
            group.chapters.any { it.documentUri == next.documentUri }
        }
        val chapters = seriesGroup?.chapters ?: listOf(next)
        openChapterToRead(next, chapters)
    }

    fun onPageChanged(pageIndex: Int) {
        val session = _readerState.value.session ?: return
        val total = session.pages.size
        if (total <= 0) return
        val clamped = pageIndex.coerceIn(0, total - 1)
        _readerState.update { it.copy(currentPageIndex = clamped) }

        saveProgressJob?.cancel()
        saveProgressJob = scope.launch {
            repository.saveReadingProgress(
                chapterKey = session.chapter.chapterKey,
                lastPageIndex = clamped,
                totalPages = total,
            )
        }
    }

    fun setReaderMode(mode: ReaderMode) {
        _readerState.update { cur ->
            cur.copy(
                readerMode = mode,
                initialPageIndex = cur.currentPageIndex,
            )
        }
    }

    fun toggleRightToLeft() {
        _readerState.update { it.copy(rightToLeft = !it.rightToLeft) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _readerState.update { it.copy(isFullscreen = fullscreen) }
    }

    fun closeReader() {
        openChapterJob?.cancel()
        persistCurrentReaderProgressNow()
        _readerState.update {
            it.copy(
                isOpen = false,
                isLoading = false,
                errorMessage = null,
                session = null,
                isFullscreen = false,
                nextChapter = null,
            )
        }
        cleanupReaderTemp()
    }

    fun onChapterEdited(updatedUri: Uri?) {
        refreshLibrary()
        val currentSession = _readerState.value.session
        if (_readerState.value.isOpen && currentSession != null) {
            scope.launch {
                val activeTree = _libraryState.value.selectedEffectiveTreeUri
                val sourceTree = currentSession.chapter.sourceTreeUri.ifBlank { activeTree }
                val scan = CbzLibraryScanner.scanLibrary(
                    context = context,
                    libraryTreeUriString = sourceTree,
                    cbzOnly = false,
                )
                val targetUri = updatedUri ?: currentSession.chapter.documentUri
                for (group in scan.seriesGroups) {
                    val found = group.chapters.firstOrNull { it.documentUri == targetUri }
                    if (found != null) {
                        val rtl = found.comicInfo?.rightToLeft ?: _readerState.value.rightToLeft
                        _readerState.update { cur ->
                            cur.copy(
                                session = cur.session?.copy(
                                    chapter = found,
                                    comicInfo = found.comicInfo,
                                    rightToLeft = rtl,
                                ),
                                rightToLeft = rtl,
                            )
                        }
                        break
                    }
                }
            }
        }
    }

    private fun persistCurrentReaderProgressNow() {
        val state = _readerState.value
        val session = state.session ?: return
        val total = session.pages.size
        if (total <= 0) return
        val clamped = state.currentPageIndex.coerceIn(0, total - 1)
        scope.launch {
            repository.saveReadingProgress(
                chapterKey = session.chapter.chapterKey,
                lastPageIndex = clamped,
                totalPages = total,
            )
        }
    }

    fun cleanupReaderTemp() {
        readerCacheBaseDir.deleteRecursively()
    }
}
