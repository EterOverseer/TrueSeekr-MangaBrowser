package com.example.manga

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.WebSettings
import android.webkit.WebView
import com.example.R
import com.example.data.db.MangaTagEntity
import com.example.data.db.SeriesPresetEntity
import com.example.data.repository.BrowserRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class MangaCaptureMode {
    WEB_CAPTURE,
    ZIP_IMPORT,
    EDIT_CBZ_INFO,
}

enum class MangaFlowStage {
    SCAN_AND_PICK,
    FORM,
    DOWNLOAD_AND_SAVE,
}

data class ScannedImageItem(
    val id: String,
    val url: String,
    val selected: Boolean,
    val probeDone: Boolean = false,
    val detectedType: DetectedImageType = DetectedImageType.OTHER,
    val width: Int? = null,
    val height: Int? = null,
    val sha256: String? = null,
    val localProbeFile: File? = null,
    val hasNoExtension: Boolean = ImageInspector.hasNoFileExtension(url),
    val probeError: String? = null,
)

data class MangaFormState(
    val series: String = "",
    val number: String = "",
    val title: String = "",
    val tags: String = "",
    val genre: String = "",
    val seriesGroup: String = "",
    val rightToLeft: Boolean = true,
    val languageIso: String = "th",
    val web: String = "",
    val volume: String = "",
    val writer: String = "",
    val summary: String = "",
)

enum class PageTaskStatus {
    PENDING,
    DOWNLOADING,
    SUCCEEDED,
    FAILED,
}

data class PageDownloadTask(
    val id: String,
    val pageNumber: Int,
    val url: String,
    val status: PageTaskStatus = PageTaskStatus.PENDING,
    val bytesRead: Long = 0L,
    val totalBytes: Long = -1L,
    val detectedType: DetectedImageType? = null,
    val width: Int? = null,
    val height: Int? = null,
    val localFile: File? = null,
    val sha256: String? = null,
    val errorMessage: String? = null,
)

enum class MangaJobPhase {
    IDLE,
    DOWNLOADING,
    BUILDING_CBZ,
    SAVING_TO_SAF,
    CONFLICT_PROMPT,
    SUCCESS,
    FAILED_ITEMS,
    ERROR,
}

data class EditCbzTarget(
    val documentUri: Uri,
    val sourceTreeUri: String,
    val seriesFolder: String,
    val fileName: String,
    val chapterKey: String,
    val initialFormTitle: String = "",
    val initialComicTitle: String = "",
    val initialSeries: String = "",
)

data class MangaCaptureUiState(
    val isSheetOpen: Boolean = false,
    val mode: MangaCaptureMode = MangaCaptureMode.WEB_CAPTURE,
    val stage: MangaFlowStage = MangaFlowStage.SCAN_AND_PICK,
    val sourcePageUrl: String = "",
    val sourcePageTitle: String = "",
    val sourceUserAgent: String = "",
    val sourceZipName: String = "",
    val isImportingZip: Boolean = false,
    val targetTreeUriOverride: String = "",
    val editTarget: EditCbzTarget? = null,
    val isScrollingScan: Boolean = false,
    val scrollStep: Int = 0,
    val isProbing: Boolean = false,
    val probedCount: Int = 0,
    val totalProbeCount: Int = 0,
    val diagnostics: DomScanDiagnostics = DomScanDiagnostics(),
    val scannedItems: List<ScannedImageItem> = emptyList(),
    val selectedTypes: Set<DetectedImageType> = DetectedImageType.entries.toSet(),
    val onlyNoExtension: Boolean = false,
    val showNarrowImages: Boolean = false,
    val form: MangaFormState = MangaFormState(),
    val formErrorMessage: String? = null,
    val jobPhase: MangaJobPhase = MangaJobPhase.IDLE,
    val pageTasks: List<PageDownloadTask> = emptyList(),
    val conflictFileName: String? = null,
    val savedDisplayPath: String? = null,
    val savedFileSizeBytes: Long = 0L,
    val jobErrorMessage: String? = null,
) {
    val isJobActiveInBackground: Boolean
        get() = jobPhase == MangaJobPhase.DOWNLOADING ||
            jobPhase == MangaJobPhase.BUILDING_CBZ ||
            jobPhase == MangaJobPhase.SAVING_TO_SAF ||
            jobPhase == MangaJobPhase.CONFLICT_PROMPT

    val selectedItemsCount: Int
        get() = scannedItems.count { it.selected }

    val typeFilteredItems: List<ScannedImageItem>
        get() = scannedItems.filter { item ->
            val typeOk = !item.probeDone || item.detectedType in selectedTypes
            val extOk = !onlyNoExtension || item.hasNoExtension
            typeOk && extOk
        }

    val hiddenNarrowCount: Int
        get() = typeFilteredItems.count { it.width != null && it.width < 400 }

    val visibleGridItems: List<ScannedImageItem>
        get() = if (showNarrowImages) {
            typeFilteredItems
        } else {
            typeFilteredItems.filter { it.width == null || it.width >= 400 }
        }
}

class MangaCaptureCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val onNotify: (String) -> Unit,
    private val onRequestSafFolderPicker: () -> Unit,
    private val isUrlBlockedForPage: (requestUrl: String, pageUrl: String) -> Boolean = { _, _ -> false },
) {
    private val _state = MutableStateFlow(MangaCaptureUiState())
    val state: StateFlow<MangaCaptureUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var stopScrollRequested = false
    private var downloadJob: Job? = null
    private var activeTempCbzFile: File? = null
    private var activeBackupCbzFile: File? = null
    private var activeJobDir: File? = null
    private var expectedEditPageCount: Int = 0
    private var pendingSaveAfterSafPick = false
    private var scanSessionDir: File? = null
    private var onCbzLibraryMutated: ((Uri?) -> Unit)? = null

    fun openForPage(
        webView: WebView?,
        tabId: Long,
        pageUrl: String,
        pageTitle: String,
    ) {
        val current = _state.value
        if (current.isJobActiveInBackground || current.jobPhase == MangaJobPhase.CONFLICT_PROMPT) {
            _state.update { it.copy(isSheetOpen = true, stage = MangaFlowStage.DOWNLOAD_AND_SAVE) }
            return
        }

        val ua = webView?.settings?.userAgentString?.takeIf { it.isNotBlank() }
            ?: try {
                WebSettings.getDefaultUserAgent(context)
            } catch (_: Throwable) {
                ""
            }

        val isSamePage = current.sourcePageUrl == pageUrl && current.scannedItems.isNotEmpty()
        if (isSamePage) {
            _state.update { it.copy(isSheetOpen = true, sourceUserAgent = ua) }
            return
        }

        val guessedNum = MangaMetadataUtils.guessChapterNumber(pageTitle)
        _state.value = MangaCaptureUiState(
            isSheetOpen = true,
            stage = MangaFlowStage.SCAN_AND_PICK,
            sourcePageUrl = pageUrl,
            sourcePageTitle = pageTitle,
            sourceUserAgent = ua,
            form = MangaFormState(
                number = guessedNum,
                title = pageTitle,
                web = pageUrl,
                languageIso = "th",
                rightToLeft = true,
            ),
        )

        if (webView != null) {
            startQuickScan(webView, tabId, pageUrl)
        }
    }

    fun openForZipImport(
        zipUri: Uri,
        targetTreeUriOverride: String = "",
        onCompleted: (Uri?) -> Unit = {},
    ) {
        val current = _state.value
        if (current.isJobActiveInBackground) {
            onNotify(context.getString(R.string.manga_job_busy_wait))
            return
        }

        scanJob?.cancel()
        cleanupScanSession()
        onCbzLibraryMutated = onCompleted

        val zipDisplayName = SafLibrarySaver.queryDocumentDisplayName(context, zipUri)
        val baseTitle = stripZipOrCbzExtension(zipDisplayName).ifBlank { "Manga" }
        val guessedNum = MangaMetadataUtils.guessChapterNumber(baseTitle)

        _state.value = MangaCaptureUiState(
            isSheetOpen = true,
            mode = MangaCaptureMode.ZIP_IMPORT,
            stage = MangaFlowStage.SCAN_AND_PICK,
            sourceZipName = zipDisplayName,
            isImportingZip = true,
            targetTreeUriOverride = targetTreeUriOverride.trim(),
            showNarrowImages = true,
            form = MangaFormState(
                number = guessedNum,
                title = baseTitle,
                languageIso = "th",
                rightToLeft = true,
            ),
        )

        scanJob = scope.launch {
            val extractDir = File(
                context.cacheDir,
                "manga_zip_import/${System.currentTimeMillis()}",
            )
            scanSessionDir = extractDir

            try {
                val extracted = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(zipUri)?.use { stream ->
                        ZipSafety.extractValidatedImagesFromZip(stream, extractDir)
                    } ?: throw IllegalStateException("Cannot open selected ZIP file")
                }

                if (extracted.isEmpty()) {
                    extractDir.deleteRecursively()
                    _state.update { it.copy(isSheetOpen = false, isImportingZip = false) }
                    onNotify(context.getString(R.string.zip_import_no_images))
                    return@launch
                }

                val items = withContext(Dispatchers.IO) {
                    extracted.map { img ->
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(img.file.absolutePath, bounds)
                        ScannedImageItem(
                            id = UUID.randomUUID().toString(),
                            url = img.entryName,
                            selected = true,
                            probeDone = true,
                            detectedType = img.type,
                            width = bounds.outWidth.takeIf { it > 0 },
                            height = bounds.outHeight.takeIf { it > 0 },
                            sha256 = img.sha256,
                            localProbeFile = img.file,
                            hasNoExtension = false,
                        )
                    }
                }

                _state.update {
                    it.copy(
                        isImportingZip = false,
                        scannedItems = items,
                    )
                }
            } catch (unsafe: UnsafeZipPathException) {
                extractDir.deleteRecursively()
                _state.update { it.copy(isSheetOpen = false, isImportingZip = false) }
                onNotify(context.getString(R.string.zip_import_unsafe_path, unsafe.entryPath))
            } catch (e: Exception) {
                extractDir.deleteRecursively()
                _state.update { it.copy(isSheetOpen = false, isImportingZip = false) }
                onNotify(
                    context.getString(
                        R.string.zip_import_failed,
                        e.message ?: "Error",
                    ),
                )
            }
        }
    }

    fun openForEditCbz(chapter: CbzChapterItem, onCompleted: (Uri?) -> Unit) {
        val current = _state.value
        if (current.isJobActiveInBackground) {
            onNotify(context.getString(R.string.manga_job_busy_wait))
            return
        }

        scanJob?.cancel()
        onCbzLibraryMutated = onCompleted

        val meta = chapter.comicInfo
        val fallbackSeries = chapter.seriesFolder.ifBlank {
            meta?.series.orEmpty()
        }
        val initialSeries = meta?.series?.ifBlank { fallbackSeries } ?: fallbackSeries
        val existingNum = chapter.resolvedChapterNumber.orEmpty()
        val initialComicTitle = meta?.title?.trim().orEmpty()
        val prefilledTitle = initialComicTitle.ifEmpty {
            MangaMetadataUtils.stripArchiveExtension(chapter.fileName)
        }

        _state.value = MangaCaptureUiState(
            isSheetOpen = true,
            mode = MangaCaptureMode.EDIT_CBZ_INFO,
            stage = MangaFlowStage.FORM,
            editTarget = EditCbzTarget(
                documentUri = chapter.documentUri,
                sourceTreeUri = chapter.sourceTreeUri,
                seriesFolder = chapter.seriesFolder,
                fileName = chapter.fileName,
                chapterKey = chapter.chapterKey,
                initialFormTitle = prefilledTitle,
                initialComicTitle = initialComicTitle,
                initialSeries = initialSeries,
            ),
            form = MangaFormState(
                series = initialSeries,
                number = meta?.number?.ifBlank { existingNum } ?: existingNum,
                title = prefilledTitle,
                tags = meta?.tags.orEmpty(),
                genre = meta?.genre.orEmpty(),
                seriesGroup = meta?.seriesGroup.orEmpty(),
                rightToLeft = meta?.rightToLeft ?: true,
                languageIso = meta?.languageIso?.ifBlank { "th" } ?: "th",
                web = meta?.web.orEmpty(),
                volume = meta?.volume.orEmpty(),
                writer = meta?.writer.orEmpty(),
                summary = meta?.summary.orEmpty(),
            ),
        )
    }

    fun reopenSheet() {
        _state.update { it.copy(isSheetOpen = true) }
    }

    fun closeOrMinimizeSheet() {
        val current = _state.value
        if (!current.isJobActiveInBackground && current.mode != MangaCaptureMode.WEB_CAPTURE) {
            cleanupScanSession()
            _state.update { it.copy(isSheetOpen = false, scannedItems = emptyList()) }
        } else {
            _state.update { it.copy(isSheetOpen = false) }
        }
    }

    fun startQuickScan(webView: WebView, tabId: Long, pageUrl: String) {
        scanJob?.cancel()
        stopScrollRequested = false
        scanJob = scope.launch {
            val raw = MangaWebScanner.scanCurrentDom(
                webView = webView,
                tabId = tabId,
                pageUrl = pageUrl,
                sinceTimestampMs = System.currentTimeMillis() - 180_000L,
            )
            applyRawScanAndProbe(raw, pageUrl)
        }
    }

    fun startWholePageScan(webView: WebView, tabId: Long, pageUrl: String) {
        scanJob?.cancel()
        stopScrollRequested = false
        _state.update { it.copy(isScrollingScan = true, scrollStep = 0) }
        scanJob = scope.launch {
            try {
                val raw = MangaWebScanner.scanWholePageWithScroll(
                    webView = webView,
                    tabId = tabId,
                    pageUrl = pageUrl,
                    sinceTimestampMs = System.currentTimeMillis() - 180_000L,
                    shouldStop = { stopScrollRequested },
                    onStepProgress = { step, _, _ ->
                        _state.update { it.copy(scrollStep = step) }
                    },
                )
                _state.update { it.copy(isScrollingScan = false) }
                applyRawScanAndProbe(raw, pageUrl)
            } catch (e: Exception) {
                _state.update { it.copy(isScrollingScan = false) }
            }
        }
    }

    fun stopWholePageScan() {
        stopScrollRequested = true
    }

    private suspend fun applyRawScanAndProbe(raw: WebScanRawResult, pageUrl: String) {
        val prevByUrl = _state.value.scannedItems.associateBy { it.url }
        val allowedCandidates = raw.candidates.filter { candidate ->
            !isUrlBlockedForPage(candidate.url, pageUrl)
        }
        val mergedItems = allowedCandidates.map { candidate ->
            val existing = prevByUrl[candidate.url]
            existing ?: ScannedImageItem(
                id = UUID.randomUUID().toString(),
                url = candidate.url,
                selected = candidate.domWidth == null || candidate.domWidth >= 400,
                width = candidate.domWidth,
                height = candidate.domHeight,
            )
        }

        val toProbe = mergedItems.filter { !it.probeDone }
        _state.update {
            it.copy(
                diagnostics = raw.diagnostics,
                scannedItems = mergedItems,
                isProbing = toProbe.isNotEmpty(),
                probedCount = 0,
                totalProbeCount = toProbe.size,
            )
        }

        if (toProbe.isEmpty()) return

        val sessionDir = scanSessionDir ?: File(
            context.cacheDir,
            "manga_scan/${System.currentTimeMillis()}",
        ).also {
            it.mkdirs()
            scanSessionDir = it
        }

        val ua = _state.value.sourceUserAgent
        val semaphore = Semaphore(4)
        var doneCount = 0

        coroutineScope {
            toProbe.map { item ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val file = File(sessionDir, "${item.id}.probe")
                        val updated = try {
                            val res = MangaImageDownloader.fetchImage(
                                imageUrl = item.url,
                                pageRefererUrl = pageUrl,
                                userAgent = ua,
                                targetFile = file,
                            )
                            val autoSelected = res.type.isValidImage &&
                                (res.width == null || res.width >= 400)
                            item.copy(
                                probeDone = true,
                                detectedType = res.type,
                                width = res.width ?: item.width,
                                height = res.height ?: item.height,
                                sha256 = res.sha256,
                                localProbeFile = res.file,
                                selected = autoSelected,
                                probeError = null,
                            )
                        } catch (e: Exception) {
                            file.delete()
                            item.copy(
                                probeDone = true,
                                detectedType = DetectedImageType.OTHER,
                                selected = false,
                                probeError = e.message ?: "Error",
                            )
                        }
                        synchronized(this@MangaCaptureCoordinator) {
                            doneCount++
                            val countSnapshot = doneCount
                            _state.update { cur ->
                                cur.copy(
                                    probedCount = countSnapshot,
                                    scannedItems = cur.scannedItems.map {
                                        if (it.id == updated.id) updated else it
                                    },
                                )
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        _state.update { it.copy(isProbing = false) }
    }

    fun toggleTypeFilter(type: DetectedImageType) {
        _state.update { cur ->
            val next = if (type in cur.selectedTypes) {
                cur.selectedTypes - type
            } else {
                cur.selectedTypes + type
            }
            cur.copy(selectedTypes = next)
        }
    }

    fun toggleOnlyNoExtension() {
        _state.update { it.copy(onlyNoExtension = !it.onlyNoExtension) }
    }

    fun toggleShowNarrowImages() {
        _state.update { it.copy(showNarrowImages = !it.showNarrowImages) }
    }

    fun toggleItemSelected(id: String) {
        _state.update { cur ->
            cur.copy(
                scannedItems = cur.scannedItems.map {
                    if (it.id == id) it.copy(selected = !it.selected) else it
                },
            )
        }
    }

    fun setVisibleSelection(selectAll: Boolean) {
        val visibleIds = _state.value.visibleGridItems.map { it.id }.toSet()
        _state.update { cur ->
            cur.copy(
                scannedItems = cur.scannedItems.map { item ->
                    if (item.id in visibleIds) item.copy(selected = selectAll) else item
                },
            )
        }
    }

    fun moveGridItem(fromId: String, toId: String) {
        if (fromId == toId) return
        _state.update { cur ->
            val mutable = cur.scannedItems.toMutableList()
            val fromIndex = mutable.indexOfFirst { it.id == fromId }
            val toIndex = mutable.indexOfFirst { it.id == toId }
            if (fromIndex < 0 || toIndex < 0) return@update cur
            val moved = mutable.removeAt(fromIndex)
            mutable.add(toIndex, moved)
            cur.copy(scannedItems = mutable)
        }
    }

    fun removeDuplicatesBySha256() {
        val cur = _state.value.scannedItems
        val seenHashes = HashSet<String>()
        val deduped = mutableListOf<ScannedImageItem>()
        var removedCount = 0

        for (item in cur) {
            val hash = item.sha256
            if (hash.isNullOrBlank()) {
                deduped.add(item)
            } else if (seenHashes.add(hash)) {
                deduped.add(item)
            } else {
                removedCount++
            }
        }

        if (removedCount > 0) {
            _state.update { it.copy(scannedItems = deduped) }
            onNotify(context.getString(R.string.manga_deduped_count, removedCount))
        } else {
            onNotify(context.getString(R.string.manga_deduped_none))
        }
    }

    fun proceedToForm() {
        if (_state.value.selectedItemsCount == 0) return
        _state.update { it.copy(stage = MangaFlowStage.FORM) }
    }

    fun backToScanGrid() {
        if (_state.value.mode == MangaCaptureMode.EDIT_CBZ_INFO) {
            closeOrMinimizeSheet()
            return
        }
        _state.update { it.copy(stage = MangaFlowStage.SCAN_AND_PICK) }
    }

    fun backToFormFromProgress() {
        if (!_state.value.isJobActiveInBackground) {
            _state.update {
                it.copy(
                    stage = MangaFlowStage.FORM,
                    jobPhase = MangaJobPhase.IDLE,
                    jobErrorMessage = null,
                )
            }
        }
    }

    fun updateForm(transform: (MangaFormState) -> MangaFormState) {
        _state.update { it.copy(form = transform(it.form), formErrorMessage = null) }
    }

    fun applySeriesPreset(preset: SeriesPresetEntity) {
        _state.update { cur ->
            cur.copy(
                formErrorMessage = null,
                form = cur.form.copy(
                    series = preset.seriesName,
                    tags = preset.tags,
                    genre = preset.genre,
                    seriesGroup = preset.seriesGroup,
                    languageIso = preset.languageIso.ifBlank { "th" },
                    rightToLeft = preset.rightToLeft,
                    writer = preset.writer,
                ),
            )
        }
    }

    fun toggleSuggestedTag(tag: String) {
        _state.update { cur ->
            val currentTags = MangaMetadataUtils.parseTagsList(cur.form.tags).toMutableList()
            val existingIdx = currentTags.indexOfFirst { it.equals(tag, ignoreCase = true) }
            if (existingIdx >= 0) {
                currentTags.removeAt(existingIdx)
            } else {
                currentTags.add(tag)
            }
            cur.copy(form = cur.form.copy(tags = currentTags.joinToString(", ")))
        }
    }

    fun startDownloadAndBuildCbz() {
        val current = _state.value
        val form = current.form
        if (form.series.isBlank()) {
            onNotify(context.getString(R.string.manga_form_series_required))
            return
        }

        val selectedPages = current.scannedItems.filter { it.selected }
        if (current.mode != MangaCaptureMode.EDIT_CBZ_INFO && selectedPages.isEmpty()) return

        scope.launch {
            val settings = repository.settings.first()
            val targetTreeUri = when (current.mode) {
                MangaCaptureMode.EDIT_CBZ_INFO ->
                    current.editTarget?.sourceTreeUri?.ifBlank { settings.mangaLibraryUri }
                        ?: settings.mangaLibraryUri

                MangaCaptureMode.ZIP_IMPORT ->
                    current.targetTreeUriOverride.ifBlank { settings.mangaLibraryUri }

                MangaCaptureMode.WEB_CAPTURE ->
                    settings.mangaLibraryUri
            }
            if (!SafLibrarySaver.hasValidTreePermission(context, targetTreeUri)) {
                pendingSaveAfterSafPick = true
                onRequestSafFolderPicker()
                return@launch
            }

            // Persist per-series preset & tag suggestions
            val normalizedTags = MangaMetadataUtils.normalizeCommaSeparated(form.tags)
            val normalizedGenre = MangaMetadataUtils.normalizeCommaSeparated(form.genre)
            val normalizedGroup = MangaMetadataUtils.normalizeCommaSeparated(form.seriesGroup)
            repository.saveSeriesPresetAndTags(
                preset = SeriesPresetEntity(
                    seriesName = form.series.trim(),
                    tags = normalizedTags,
                    genre = normalizedGenre,
                    seriesGroup = normalizedGroup,
                    languageIso = form.languageIso.trim().ifEmpty { "th" },
                    rightToLeft = form.rightToLeft,
                    writer = form.writer.trim(),
                ),
                tagsList = MangaMetadataUtils.parseTagsList(form.tags),
            )

            when (current.mode) {
                MangaCaptureMode.WEB_CAPTURE ->
                    launchDownloadWorkers(selectedPages, current.sourcePageUrl, current.sourceUserAgent)

                MangaCaptureMode.ZIP_IMPORT ->
                    launchZipImportCbzBuild(selectedPages)

                MangaCaptureMode.EDIT_CBZ_INFO ->
                    launchEditCbzRebuild(current.editTarget ?: return@launch)
            }
        }
    }

    fun onSafFolderPicked(uriString: String) {
        scope.launch {
            val current = _state.value
            if (current.mode == MangaCaptureMode.ZIP_IMPORT && current.targetTreeUriOverride.isNotBlank()) {
                _state.update { it.copy(targetTreeUriOverride = uriString) }
            } else {
                repository.setMangaLibraryUri(uriString)
            }
            onNotify(context.getString(R.string.settings_manga_folder_saved))
            if (pendingSaveAfterSafPick) {
                pendingSaveAfterSafPick = false
                val phase = _state.value.jobPhase
                if (phase == MangaJobPhase.SAVING_TO_SAF || phase == MangaJobPhase.BUILDING_CBZ) {
                    saveVerifiedCbzToSaf(conflictResolution = null)
                } else {
                    startDownloadAndBuildCbz()
                }
            }
        }
    }

    fun onSafPickerCancelled() {
        pendingSaveAfterSafPick = false
    }

    private fun launchDownloadWorkers(
        selectedPages: List<ScannedImageItem>,
        refererUrl: String,
        userAgent: String,
    ) {
        downloadJob?.cancel()
        cleanupJobDir()
        val jobDir = File(context.cacheDir, "manga_jobs/${System.currentTimeMillis()}").apply {
            mkdirs()
        }
        activeJobDir = jobDir

        val tasks = selectedPages.mapIndexed { idx, item ->
            PageDownloadTask(
                id = item.id,
                pageNumber = idx + 1,
                url = item.url,
                status = PageTaskStatus.PENDING,
            )
        }

        _state.update {
            it.copy(
                stage = MangaFlowStage.DOWNLOAD_AND_SAVE,
                jobPhase = MangaJobPhase.DOWNLOADING,
                pageTasks = tasks,
                conflictFileName = null,
                savedDisplayPath = null,
                savedFileSizeBytes = 0L,
                jobErrorMessage = null,
            )
        }

        downloadJob = scope.launch {
            runDownloadTasks(tasks, jobDir, refererUrl, userAgent)
        }
    }

    fun retryFailedTasks() {
        val current = _state.value
        val failed = current.pageTasks.filter { it.status == PageTaskStatus.FAILED }
        if (failed.isEmpty()) return
        val jobDir = activeJobDir ?: File(
            context.cacheDir,
            "manga_jobs/${System.currentTimeMillis()}",
        ).apply { mkdirs() }.also { activeJobDir = it }

        _state.update { cur ->
            cur.copy(
                jobPhase = MangaJobPhase.DOWNLOADING,
                jobErrorMessage = null,
                pageTasks = cur.pageTasks.map {
                    if (it.status == PageTaskStatus.FAILED) {
                        it.copy(
                            status = PageTaskStatus.PENDING,
                            bytesRead = 0L,
                            totalBytes = -1L,
                            errorMessage = null,
                        )
                    } else {
                        it
                    }
                },
            )
        }

        downloadJob?.cancel()
        downloadJob = scope.launch {
            val pendingNow = _state.value.pageTasks.filter { it.status == PageTaskStatus.PENDING }
            runDownloadTasks(
                tasksToRun = pendingNow,
                jobDir = jobDir,
                refererUrl = current.sourcePageUrl,
                userAgent = current.sourceUserAgent,
            )
        }
    }

    fun retrySingleTask(taskId: String) {
        val current = _state.value
        val target = current.pageTasks.firstOrNull { it.id == taskId } ?: return
        if (target.status != PageTaskStatus.FAILED) return
        val jobDir = activeJobDir ?: File(
            context.cacheDir,
            "manga_jobs/${System.currentTimeMillis()}",
        ).apply { mkdirs() }.also { activeJobDir = it }

        _state.update { cur ->
            cur.copy(
                jobPhase = MangaJobPhase.DOWNLOADING,
                jobErrorMessage = null,
                pageTasks = cur.pageTasks.map {
                    if (it.id == taskId) {
                        it.copy(
                            status = PageTaskStatus.PENDING,
                            bytesRead = 0L,
                            totalBytes = -1L,
                            errorMessage = null,
                        )
                    } else {
                        it
                    }
                },
            )
        }

        downloadJob?.cancel()
        downloadJob = scope.launch {
            val pendingNow = _state.value.pageTasks.filter { it.status == PageTaskStatus.PENDING }
            runDownloadTasks(
                tasksToRun = pendingNow,
                jobDir = jobDir,
                refererUrl = current.sourcePageUrl,
                userAgent = current.sourceUserAgent,
            )
        }
    }

    private suspend fun runDownloadTasks(
        tasksToRun: List<PageDownloadTask>,
        jobDir: File,
        refererUrl: String,
        userAgent: String,
    ) {
        val semaphore = Semaphore(3)

        coroutineScope {
            tasksToRun.map { task ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        updateTask(task.id) {
                            it.copy(status = PageTaskStatus.DOWNLOADING, bytesRead = 0L, errorMessage = null)
                        }
                        val outFile = File(jobDir, "page_${task.pageNumber}_${task.id}.raw")
                        try {
                            val result = MangaImageDownloader.fetchImage(
                                imageUrl = task.url,
                                pageRefererUrl = refererUrl,
                                userAgent = userAgent,
                                targetFile = outFile,
                                onProgress = { read, total ->
                                    updateTask(task.id) {
                                        it.copy(bytesRead = read, totalBytes = total)
                                    }
                                },
                            )
                            if (!result.type.isValidImage) {
                                outFile.delete()
                                updateTask(task.id) {
                                    it.copy(
                                        status = PageTaskStatus.FAILED,
                                        detectedType = result.type,
                                        errorMessage = context.getString(
                                            R.string.manga_page_invalid_image,
                                            result.type.label,
                                        ),
                                    )
                                }
                            } else {
                                updateTask(task.id) {
                                    it.copy(
                                        status = PageTaskStatus.SUCCEEDED,
                                        bytesRead = result.byteSize,
                                        totalBytes = result.byteSize,
                                        detectedType = result.type,
                                        width = result.width,
                                        height = result.height,
                                        localFile = result.file,
                                        sha256 = result.sha256,
                                        errorMessage = null,
                                    )
                                }
                            }
                        } catch (e: Exception) {
                            outFile.delete()
                            updateTask(task.id) {
                                it.copy(
                                    status = PageTaskStatus.FAILED,
                                    errorMessage = e.message ?: "Error",
                                )
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        val allTasks = _state.value.pageTasks
        val allSucceeded = allTasks.isNotEmpty() && allTasks.all {
            it.status == PageTaskStatus.SUCCEEDED &&
                it.localFile != null &&
                it.detectedType?.isValidImage == true &&
                it.sha256 != null
        }

        if (!allSucceeded) {
            _state.update { it.copy(jobPhase = MangaJobPhase.FAILED_ITEMS) }
            return
        }

        buildTempCbzAndSave()
    }

    private suspend fun buildTempCbzAndSave() {
        val current = _state.value
        val jobDir = activeJobDir ?: return
        _state.update { it.copy(jobPhase = MangaJobPhase.BUILDING_CBZ) }

        try {
            val pages = current.pageTasks.map { task ->
                CbzPageInput(
                    file = task.localFile!!,
                    extension = task.detectedType!!.extension,
                    sha256 = task.sha256!!,
                )
            }
            val form = current.form
            val paddedNumber = MangaMetadataUtils.padChapterNumber(form.number)
            val meta = ComicInfoMetadata(
                series = form.series.trim(),
                number = paddedNumber,
                title = form.title.trim(),
                tags = form.tags,
                genre = form.genre,
                seriesGroup = form.seriesGroup,
                rightToLeft = form.rightToLeft,
                languageIso = form.languageIso.trim().ifEmpty { "th" },
                web = form.web.trim(),
                volume = form.volume.trim(),
                writer = form.writer.trim(),
                summary = form.summary.trim(),
                pageCount = pages.size,
            )
            val tempCbz = File(jobDir, "verified_output.cbz")
            val buildResult = kotlinx.coroutines.withContext(Dispatchers.IO) {
                CbzBuilder.buildAndVerify(pages, meta, tempCbz)
            }
            activeTempCbzFile = buildResult.tempFile
            saveVerifiedCbzToSaf(conflictResolution = null)
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    jobPhase = MangaJobPhase.ERROR,
                    jobErrorMessage = e.message ?: "CBZ verification failed",
                )
            }
        }
    }

    fun resolveConflict(resolution: ConflictResolution) {
        if (resolution == ConflictResolution.CANCEL) {
            activeTempCbzFile?.delete()
            cleanupJobDir()
            _state.update {
                it.copy(
                    jobPhase = MangaJobPhase.IDLE,
                    stage = MangaFlowStage.FORM,
                    conflictFileName = null,
                )
            }
            return
        }
        scope.launch {
            saveVerifiedCbzToSaf(conflictResolution = resolution)
        }
    }

    private fun launchZipImportCbzBuild(selectedPages: List<ScannedImageItem>) {
        downloadJob?.cancel()
        cleanupJobDir()
        val jobDir = File(context.cacheDir, "manga_jobs/${System.currentTimeMillis()}").apply {
            mkdirs()
        }
        activeJobDir = jobDir
        activeBackupCbzFile = null

        val tasks = selectedPages.mapIndexed { idx, item ->
            PageDownloadTask(
                id = item.id,
                pageNumber = idx + 1,
                url = item.url,
                status = PageTaskStatus.SUCCEEDED,
                bytesRead = item.localProbeFile?.length() ?: 0L,
                totalBytes = item.localProbeFile?.length() ?: 0L,
                detectedType = item.detectedType,
                width = item.width,
                height = item.height,
                localFile = item.localProbeFile,
                sha256 = item.sha256,
            )
        }

        _state.update {
            it.copy(
                stage = MangaFlowStage.DOWNLOAD_AND_SAVE,
                jobPhase = MangaJobPhase.BUILDING_CBZ,
                pageTasks = tasks,
                conflictFileName = null,
                savedDisplayPath = null,
                savedFileSizeBytes = 0L,
                jobErrorMessage = null,
            )
        }

        downloadJob = scope.launch {
            buildTempCbzAndSave()
        }
    }

    private fun launchEditCbzRebuild(target: EditCbzTarget) {
        downloadJob?.cancel()
        cleanupJobDir()
        val jobDir = File(context.cacheDir, "manga_jobs/${System.currentTimeMillis()}").apply {
            mkdirs()
        }
        activeJobDir = jobDir
        activeBackupCbzFile = null

        _state.update {
            it.copy(
                stage = MangaFlowStage.DOWNLOAD_AND_SAVE,
                jobPhase = MangaJobPhase.BUILDING_CBZ,
                pageTasks = emptyList(),
                conflictFileName = null,
                savedDisplayPath = null,
                savedFileSizeBytes = 0L,
                jobErrorMessage = null,
            )
        }

        downloadJob = scope.launch {
            try {
                val extracted = CbzLibraryScanner.extractCbzForEdit(
                    context = context,
                    chapterUri = target.documentUri,
                    workDir = File(jobDir, "edit_extract"),
                )
                activeBackupCbzFile = extracted.backupCbzFile

                val form = _state.value.form
                val paddedNumber = if (form.number.isBlank()) {
                    ""
                } else {
                    MangaMetadataUtils.padChapterNumber(form.number)
                }
                val meta = ComicInfoMetadata(
                    series = form.series.trim(),
                    number = paddedNumber,
                    title = form.title.trim(),
                    tags = form.tags,
                    genre = form.genre,
                    seriesGroup = form.seriesGroup,
                    rightToLeft = form.rightToLeft,
                    languageIso = form.languageIso.trim().ifEmpty { "th" },
                    web = form.web.trim(),
                    volume = form.volume.trim(),
                    writer = form.writer.trim(),
                    summary = form.summary.trim(),
                    pageCount = extracted.pages.size,
                    extraRawFields = extracted.comicInfo?.extraRawFields.orEmpty(),
                )
                val tempCbz = File(jobDir, "verified_edited.cbz")
                expectedEditPageCount = extracted.pages.size
                val buildResult = withContext(Dispatchers.IO) {
                    CbzBuilder.buildAndVerify(extracted.pages, meta, tempCbz)
                }
                activeTempCbzFile = buildResult.tempFile
                saveVerifiedCbzToSaf(conflictResolution = null)
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        jobPhase = MangaJobPhase.ERROR,
                        jobErrorMessage = e.message ?: "Failed to rebuild CBZ",
                    )
                }
            }
        }
    }

    private suspend fun saveVerifiedCbzToSaf(conflictResolution: ConflictResolution?) {
        val tempFile = activeTempCbzFile ?: return
        val current = _state.value
        val form = current.form
        val libraryUri = repository.settings.first().mangaLibraryUri

        _state.update { it.copy(jobPhase = MangaJobPhase.SAVING_TO_SAF, conflictFileName = null) }

        val titleChangedInEdit = current.mode == MangaCaptureMode.EDIT_CBZ_INFO &&
            current.editTarget != null &&
            form.title.trim() != current.editTarget.initialFormTitle

        val res = if (current.mode == MangaCaptureMode.EDIT_CBZ_INFO && current.editTarget != null) {
            val target = current.editTarget
            val expectedPages = expectedEditPageCount.coerceAtLeast(1)
            val targetTreeUri = target.sourceTreeUri.ifBlank { libraryUri }
            val seriesEdited = form.series.trim() != target.initialSeries.trim()
            val keepTitleFileName = MangaMetadataUtils.doesFileNameEqualTitle(
                target.fileName,
                target.initialComicTitle,
            )
            val overrideFileName = when {
                titleChangedInEdit -> {
                    val sanitizedTitle = MangaMetadataUtils.sanitizeFilename(
                        form.title.trim(),
                        fallback = "Untitled",
                    )
                    "$sanitizedTitle.cbz"
                }

                keepTitleFileName -> target.fileName
                else -> null
            }
            val overrideSeriesFolder = if (titleChangedInEdit && !seriesEdited) {
                target.seriesFolder
            } else if (!seriesEdited && target.seriesFolder.isEmpty()) {
                ""
            } else {
                null
            }

            SafLibrarySaver.replaceExistingCbzAndVerify(
                context = context,
                tempCbzFile = tempFile,
                backupOldFile = activeBackupCbzFile,
                oldDocumentUri = target.documentUri,
                oldRelativePath = target.chapterKey,
                oldSeriesFolder = target.seriesFolder,
                libraryTreeUriString = targetTreeUri,
                newSeriesName = form.series,
                newChapterNumber = form.number,
                expectedPageCount = expectedPages,
                conflictResolution = conflictResolution,
                allowEmptyNumber = true,
                overrideFileName = overrideFileName,
                overrideSeriesFolder = overrideSeriesFolder,
                noOverwriteTargetFile = titleChangedInEdit,
            )
        } else {
            val targetSaveUri = if (current.mode == MangaCaptureMode.ZIP_IMPORT) {
                current.targetTreeUriOverride.ifBlank { libraryUri }
            } else {
                libraryUri
            }
            SafLibrarySaver.saveTempCbzToLibrary(
                context = context,
                tempCbzFile = tempFile,
                libraryTreeUriString = targetSaveUri,
                seriesName = form.series,
                chapterNumber = form.number,
                conflictResolution = conflictResolution,
            )
        }

        when (res) {
            is SafSaveResult.Success -> {
                if (current.mode == MangaCaptureMode.EDIT_CBZ_INFO && current.editTarget != null) {
                    CbzLibraryScanner.invalidateChapterCache(context, current.editTarget.documentUri)
                    CbzLibraryScanner.invalidateChapterCache(context, res.documentUri)
                    if (current.editTarget.chapterKey != res.displayName) {
                        repository.migrateReadingProgress(
                            oldKey = current.editTarget.chapterKey,
                            newKey = res.displayName,
                        )
                    }
                } else {
                    CbzLibraryScanner.invalidateChapterCache(context, res.documentUri)
                }

                val savedUri = res.documentUri
                cleanupJobDir()
                cleanupScanSession()
                activeTempCbzFile = null
                activeBackupCbzFile = null
                _state.update {
                    it.copy(
                        jobPhase = MangaJobPhase.SUCCESS,
                        formErrorMessage = null,
                        savedDisplayPath = res.displayName,
                        savedFileSizeBytes = res.verifiedSizeBytes,
                    )
                }
                onCbzLibraryMutated?.invoke(savedUri)
                onNotify(
                    context.getString(
                        R.string.manga_job_success,
                        res.displayName,
                        formatBytes(res.verifiedSizeBytes),
                    ),
                )
            }

            is SafSaveResult.Conflict -> {
                _state.update {
                    it.copy(
                        jobPhase = MangaJobPhase.CONFLICT_PROMPT,
                        conflictFileName = res.proposedFileName,
                    )
                }
            }

            is SafSaveResult.AlreadyExists -> {
                if (titleChangedInEdit) {
                    cleanupJobDir()
                    activeTempCbzFile = null
                    activeBackupCbzFile = null
                    val warnMsg = context.getString(R.string.cbz_edit_title_rename_exists, res.relativePath)
                    _state.update {
                        it.copy(
                            isSheetOpen = true,
                            stage = MangaFlowStage.FORM,
                            jobPhase = MangaJobPhase.IDLE,
                            conflictFileName = null,
                            formErrorMessage = warnMsg,
                        )
                    }
                    onNotify(warnMsg)
                } else {
                    _state.update {
                        it.copy(
                            jobPhase = MangaJobPhase.CONFLICT_PROMPT,
                            conflictFileName = res.relativePath,
                        )
                    }
                }
            }

            SafSaveResult.MissingPermission -> {
                pendingSaveAfterSafPick = true
                onRequestSafFolderPicker()
            }

            is SafSaveResult.Error -> {
                _state.update {
                    it.copy(
                        jobPhase = MangaJobPhase.ERROR,
                        jobErrorMessage = res.reason,
                    )
                }
            }
        }
    }

    fun finishAndResetJob() {
        cleanupJobDir()
        cleanupScanSession()
        activeTempCbzFile = null
        activeBackupCbzFile = null
        onCbzLibraryMutated = null
        _state.update {
            it.copy(
                isSheetOpen = false,
                mode = MangaCaptureMode.WEB_CAPTURE,
                stage = MangaFlowStage.SCAN_AND_PICK,
                editTarget = null,
                sourceZipName = "",
                formErrorMessage = null,
                jobPhase = MangaJobPhase.IDLE,
                pageTasks = emptyList(),
                scannedItems = emptyList(),
                conflictFileName = null,
                savedDisplayPath = null,
                savedFileSizeBytes = 0L,
                jobErrorMessage = null,
            )
        }
    }

    private fun updateTask(id: String, transform: (PageDownloadTask) -> PageDownloadTask) {
        _state.update { cur ->
            cur.copy(
                pageTasks = cur.pageTasks.map { if (it.id == id) transform(it) else it },
            )
        }
    }

    private fun cleanupJobDir() {
        activeJobDir?.deleteRecursively()
        activeJobDir = null
    }

    private fun cleanupScanSession() {
        scanSessionDir?.deleteRecursively()
        scanSessionDir = null
    }

    fun cleanupAllTemp() {
        scanJob?.cancel()
        downloadJob?.cancel()
        cleanupJobDir()
        cleanupScanSession()
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(java.util.Locale.US, "%.2f MB", mb)
}
