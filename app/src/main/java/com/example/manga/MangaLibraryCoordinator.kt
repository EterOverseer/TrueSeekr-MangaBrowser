package com.example.manga

import android.content.Context
import android.net.Uri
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
    val libraryFolderDisplay: String = "",
    val converterFolderDisplay: String = "",
    val isConverterDistinct: Boolean = false,
    val searchQuery: String = "",
    val seriesGroups: List<LibrarySeriesGroup> = emptyList(),
    val progressMap: Map<String, ReadingProgressEntity> = emptyMap(),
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
        _libraryState.update { it.copy(isLibraryOpen = true) }
        refreshLibrary()
    }

    fun closeLibrary() {
        _libraryState.update { it.copy(isLibraryOpen = false) }
    }

    fun updateSearchQuery(query: String) {
        _libraryState.update { it.copy(searchQuery = query) }
    }

    fun refreshLibrary() {
        scanJob?.cancel()
        scanJob = scope.launch {
            val settings = repository.settings.first()
            val libUri = settings.mangaLibraryUri
            val convUri = settings.converterOutputUri
            val folderDisplay = SafLibrarySaver.formatTreeDisplayName(context, libUri)
            val convDisplay = SafLibrarySaver.formatTreeDisplayName(context, convUri)
            val distinct = convUri.isNotBlank() && convUri != libUri
            _libraryState.update {
                it.copy(
                    isScanning = true,
                    libraryFolderDisplay = folderDisplay,
                    converterFolderDisplay = convDisplay,
                    isConverterDistinct = distinct,
                )
            }
            val result = CbzLibraryScanner.scanLibraries(
                context = context,
                treeUriStrings = listOf(libUri, convUri),
            )
            _libraryState.update {
                it.copy(
                    isScanning = false,
                    hasValidPermission = result.hasValidLibraryPermission,
                    seriesGroups = result.seriesGroups,
                    libraryFolderDisplay = folderDisplay,
                    converterFolderDisplay = convDisplay,
                    isConverterDistinct = distinct,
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
                val settings = repository.settings.first()
                val scan = CbzLibraryScanner.scanLibraries(
                    context = context,
                    treeUriStrings = listOf(settings.mangaLibraryUri, settings.converterOutputUri),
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
