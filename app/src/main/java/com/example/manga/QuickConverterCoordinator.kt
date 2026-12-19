package com.example.manga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import com.example.R
import com.example.data.repository.BrowserRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

enum class QuickConverterStage {
    QUEUE_SETUP,
    SCANNING_SOURCE,
    PREVIEW,
    CONVERTING,
    REPORT,
}

enum class DeleteConfirmStage {
    NONE,
    STAGE_1,
    STAGE_2,
    STAGE_3,
}

data class QuickConverterPreviewItem(
    val id: String,
    val sourceFolderId: String,
    val sourceFolderName: String,
    val documentUri: Uri,
    val canonicalDocKey: String,
    val zipFileName: String,
    val relativeSourcePath: String,
    val sizeBytes: Long,
    val seriesName: String,
    val chapterNumber: String?,
    val paddedNumber: String?,
    val titleFromTrailingText: String? = null,
    val coverCacheFile: File?,
    val selected: Boolean = true,
    val scanWarning: String? = null,
) {
    val isChapter: Boolean
        get() = chapterNumber != null
}

data class QuickConverterConvertedEntry(
    val sourcePath: String,
    val outputPath: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val sourceDeleted: Boolean = false,
)

data class QuickConverterOutcomeEntry(
    val sourcePath: String,
    val targetPath: String,
    val reason: String,
    val excluderFolderName: String? = null,
)

data class QuickConverterFolderProgress(
    val folderId: String,
    val folderName: String,
    val totalItems: Int,
    val processedItems: Int,
)

data class QuickConverterUiState(
    val isSheetOpen: Boolean = false,
    val stage: QuickConverterStage = QuickConverterStage.QUEUE_SETUP,
    val registeredSourceFolders: List<LibraryDirectoryEntry> = emptyList(),
    val selectedSourceFolderIds: Set<String> = emptySet(),
    val queuedSourceFolders: List<LibraryDirectoryEntry> = emptyList(),
    val outputFolderUri: String = "",
    val outputFolderDisplay: String = "",
    val excluderFolderUri: String = "",
    val isExcluderReady: Boolean = false,
    val isConverterPathReady: Boolean = false,
    val scanVisitedCount: Int = 0,
    val ignoredNonZipCount: Int = 0,
    val currentScanningFolderName: String = "",
    val previewItems: List<QuickConverterPreviewItem> = emptyList(),
    val deleteAfterConvertedChecked: Boolean = false,
    val deleteAfterConvertedApprovedForJob: Boolean = false,
    val deleteConfirmStage: DeleteConfirmStage = DeleteConfirmStage.NONE,
    val currentFileLabel: String = "",
    val currentFolderIndex: Int = 0,
    val totalFoldersCount: Int = 0,
    val currentFolderName: String = "",
    val folderProgressList: List<QuickConverterFolderProgress> = emptyList(),
    val processedCount: Int = 0,
    val totalSelectedCount: Int = 0,
    val convertedEntries: List<QuickConverterConvertedEntry> = emptyList(),
    val skippedEntries: List<QuickConverterOutcomeEntry> = emptyList(),
    val failedEntries: List<QuickConverterOutcomeEntry> = emptyList(),
    val deletedSourcesCount: Int = 0,
    val wasCancelled: Boolean = false,
    val scanError: String? = null,
) {
    val isJobActiveInBackground: Boolean
        get() = stage == QuickConverterStage.CONVERTING

    val selectedCount: Int
        get() = previewItems.count { it.selected }

    val remainingCount: Int
        get() = (totalSelectedCount - processedCount).coerceAtLeast(0)

    val canStartConversion: Boolean
        get() = selectedCount > 0 &&
            isConverterPathReady &&
            isExcluderReady &&
            (!deleteAfterConvertedChecked || deleteAfterConvertedApprovedForJob)
}

class QuickConverterCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val onNotify: (String) -> Unit,
    private val onBatchCompleted: () -> Unit,
) {
    private val _state = MutableStateFlow(QuickConverterUiState())
    val state: StateFlow<QuickConverterUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var convertJob: Job? = null

    @Volatile
    private var cancelRequested = false

    fun openQueueSetup() {
        val current = _state.value
        if (current.isJobActiveInBackground) {
            _state.update { it.copy(isSheetOpen = true) }
            return
        }
        if (MangaBackgroundWorkCoordinator.isAnyJobRunning()) {
            onNotify(context.getString(R.string.qc_duplicate_job_running))
            return
        }
        scanJob?.cancel()
        cleanupCoverCache()
        scope.launch {
            val snapshot = loadQueueSetupSnapshot(preserveQueue = emptyList(), preserveSelection = emptySet())
            _state.value = snapshot.copy(
                isSheetOpen = true,
                stage = QuickConverterStage.QUEUE_SETUP,
            )
        }
    }

    fun refreshRegisteredFolders() {
        scope.launch {
            val cur = _state.value
            val refreshed = loadQueueSetupSnapshot(
                preserveQueue = cur.queuedSourceFolders,
                preserveSelection = cur.selectedSourceFolderIds,
            )
            _state.update {
                it.copy(
                    registeredSourceFolders = refreshed.registeredSourceFolders,
                    selectedSourceFolderIds = refreshed.selectedSourceFolderIds,
                    queuedSourceFolders = refreshed.queuedSourceFolders,
                    outputFolderUri = refreshed.outputFolderUri,
                    outputFolderDisplay = refreshed.outputFolderDisplay,
                    excluderFolderUri = refreshed.excluderFolderUri,
                    isExcluderReady = refreshed.isExcluderReady,
                    isConverterPathReady = refreshed.isConverterPathReady,
                )
            }
        }
    }

    fun refreshOutputFolderDisplay() {
        refreshRegisteredFolders()
    }

    fun reopenSheet() {
        _state.update { it.copy(isSheetOpen = true) }
    }

    fun closeOrMinimizeSheet() {
        val current = _state.value
        if (current.isJobActiveInBackground) {
            _state.update {
                it.copy(
                    isSheetOpen = false,
                    deleteConfirmStage = DeleteConfirmStage.NONE,
                )
            }
        } else {
            scanJob?.cancel()
            cleanupCoverCache()
            _state.value = QuickConverterUiState(isSheetOpen = false)
        }
    }

    fun toggleSourceFolderSelection(folderId: String) {
        _state.update { cur ->
            val next = if (folderId in cur.selectedSourceFolderIds) {
                cur.selectedSourceFolderIds - folderId
            } else {
                cur.selectedSourceFolderIds + folderId
            }
            cur.copy(selectedSourceFolderIds = next)
        }
    }

    fun addFolderToQueue(folderId: String) {
        _state.update { cur ->
            val entry = cur.registeredSourceFolders.firstOrNull { it.id == folderId } ?: return@update cur
            if (cur.queuedSourceFolders.any { it.id == entry.id || it.treeUri == entry.treeUri }) {
                return@update cur
            }
            cur.copy(queuedSourceFolders = cur.queuedSourceFolders + entry)
        }
    }

    fun addSelectedFoldersToQueue() {
        _state.update { cur ->
            val toAdd = cur.registeredSourceFolders.filter { it.id in cur.selectedSourceFolderIds }
            if (toAdd.isEmpty()) return@update cur
            val nextQueue = cur.queuedSourceFolders.toMutableList()
            for (entry in toAdd) {
                if (nextQueue.none { it.id == entry.id || it.treeUri == entry.treeUri }) {
                    nextQueue.add(entry)
                }
            }
            cur.copy(queuedSourceFolders = nextQueue)
        }
    }

    fun removeFolderFromQueue(folderId: String) {
        _state.update { cur ->
            cur.copy(
                queuedSourceFolders = cur.queuedSourceFolders.filterNot { it.id == folderId },
            )
        }
    }

    fun moveQueuedFolder(folderId: String, delta: Int) {
        _state.update { cur ->
            val list = cur.queuedSourceFolders.toMutableList()
            val idx = list.indexOfFirst { it.id == folderId }
            if (idx < 0) return@update cur
            val targetIdx = (idx + delta).coerceIn(0, list.lastIndex)
            if (idx == targetIdx) return@update cur
            val item = list.removeAt(idx)
            list.add(targetIdx, item)
            cur.copy(queuedSourceFolders = list)
        }
    }

    fun backToQueueSetup() {
        scanJob?.cancel()
        cleanupCoverCache()
        _state.update { cur ->
            cur.copy(
                stage = QuickConverterStage.QUEUE_SETUP,
                previewItems = emptyList(),
                scanVisitedCount = 0,
                ignoredNonZipCount = 0,
                scanError = null,
                deleteAfterConvertedChecked = false,
                deleteAfterConvertedApprovedForJob = false,
                deleteConfirmStage = DeleteConfirmStage.NONE,
            )
        }
    }

    fun startScanningQueue() {
        val cur = _state.value
        if (cur.isJobActiveInBackground) return
        val queued = cur.queuedSourceFolders
        if (queued.isEmpty()) return

        scanJob?.cancel()
        cleanupCoverCache()
        _state.update {
            it.copy(
                stage = QuickConverterStage.SCANNING_SOURCE,
                scanVisitedCount = 0,
                ignoredNonZipCount = 0,
                currentScanningFolderName = queued.first().displayName,
                currentFileLabel = "",
                previewItems = emptyList(),
                scanError = null,
                deleteAfterConvertedChecked = false,
                deleteAfterConvertedApprovedForJob = false,
                deleteConfirmStage = DeleteConfirmStage.NONE,
            )
        }

        scanJob = scope.launch {
            val settings = repository.settings.first()
            val outputUri = settings.converterOutputUri.trim()
            val excluderUri = settings.excluderMangaUri.trim()
            val outputDisplay = SafLibrarySaver.formatTreeDisplayName(context, outputUri)
            val coverDir = File(context.cacheDir, "quick_converter_covers").apply { mkdirs() }

            try {
                val allItems = mutableListOf<QuickConverterPreviewItem>()
                val seenDocKeys = HashSet<String>()
                var totalIgnoredNonZip = 0
                var totalVisited = 0

                for (folder in queued) {
                    coroutineContext.ensureActive()
                    if (!SafLibrarySaver.hasReadTreePermission(context, folder.treeUri)) continue
                    _state.update { it.copy(currentScanningFolderName = folder.displayName) }

                    val scanRes = scanFolderZipsRecursively(
                        sourceFolder = folder,
                        outputTreeUriString = outputUri,
                        coverCacheDir = coverDir,
                        seenCanonicalKeys = seenDocKeys,
                        onZipVisited = { _, relPath ->
                            totalVisited++
                            _state.update {
                                it.copy(
                                    scanVisitedCount = totalVisited,
                                    currentFileLabel = "${folder.displayName}/$relPath",
                                )
                            }
                        },
                    )
                    allItems.addAll(scanRes.items)
                    totalIgnoredNonZip += scanRes.ignoredNonZipCount
                }

                _state.update {
                    it.copy(
                        stage = QuickConverterStage.PREVIEW,
                        outputFolderUri = outputUri,
                        outputFolderDisplay = outputDisplay,
                        excluderFolderUri = excluderUri,
                        ignoredNonZipCount = totalIgnoredNonZip,
                        previewItems = allItems,
                        currentFileLabel = "",
                        currentScanningFolderName = "",
                        scanError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        stage = QuickConverterStage.PREVIEW,
                        outputFolderDisplay = outputDisplay,
                        previewItems = emptyList(),
                        scanError = e.message ?: "Scan error",
                    )
                }
            }
        }
    }

    fun toggleItemSelected(id: String) {
        _state.update { cur ->
            cur.copy(
                previewItems = cur.previewItems.map { item ->
                    if (item.id == id) item.copy(selected = !item.selected) else item
                },
            )
        }
    }

    fun setAllSelected(selectAll: Boolean) {
        _state.update { cur ->
            cur.copy(
                previewItems = cur.previewItems.map { it.copy(selected = selectAll) },
            )
        }
    }

    fun setDeleteAfterConvertedChecked(checked: Boolean) {
        _state.update { cur ->
            cur.copy(
                deleteAfterConvertedChecked = checked,
                deleteAfterConvertedApprovedForJob = false,
                deleteConfirmStage = DeleteConfirmStage.NONE,
            )
        }
    }

    fun requestApproveDeleteAfterConverted() {
        val cur = _state.value
        if (!cur.deleteAfterConvertedChecked || cur.deleteAfterConvertedApprovedForJob) return
        _state.update { it.copy(deleteConfirmStage = DeleteConfirmStage.STAGE_1) }
    }

    fun advanceDeleteConfirmation() {
        _state.update { cur ->
            when (cur.deleteConfirmStage) {
                DeleteConfirmStage.STAGE_1 -> cur.copy(deleteConfirmStage = DeleteConfirmStage.STAGE_2)
                DeleteConfirmStage.STAGE_2 -> cur.copy(deleteConfirmStage = DeleteConfirmStage.STAGE_3)
                DeleteConfirmStage.STAGE_3 -> cur.copy(
                    deleteConfirmStage = DeleteConfirmStage.NONE,
                    deleteAfterConvertedApprovedForJob = true,
                )
                DeleteConfirmStage.NONE -> cur
            }
        }
    }

    fun cancelDeleteConfirmation() {
        _state.update {
            it.copy(
                deleteConfirmStage = DeleteConfirmStage.NONE,
                deleteAfterConvertedApprovedForJob = false,
            )
        }
    }

    fun startConversion() {
        val current = _state.value
        if (current.isJobActiveInBackground) return
        val selected = current.previewItems.filter { it.selected }
        if (selected.isEmpty()) return
        if (current.deleteAfterConvertedChecked && !current.deleteAfterConvertedApprovedForJob) {
            onNotify(context.getString(R.string.qc_delete_stage1_title))
            return
        }

        scope.launch {
            val settings = repository.settings.first()
            val outputTreeUri = settings.converterOutputUri.trim()
            val excluderTreeUri = settings.excluderMangaUri.trim()
            if (!SafLibrarySaver.hasValidTreePermission(context, outputTreeUri)) {
                onNotify(context.getString(R.string.quick_converter_reason_permission))
                return@launch
            }
            if (!SafLibrarySaver.hasValidTreePermission(context, excluderTreeUri)) {
                onNotify(context.getString(R.string.excluder_manga_required_notice))
                return@launch
            }

            launchBatchConversion(
                selectedItems = selected,
                outputTreeUriString = outputTreeUri,
                excluderTreeUriString = excluderTreeUri,
                deleteSourceAfterVerified = current.deleteAfterConvertedChecked &&
                    current.deleteAfterConvertedApprovedForJob,
            )
        }
    }

    fun cancelConversion() {
        cancelRequested = true
        MangaBackgroundWorkCoordinator.requestCancel()
    }

    private fun launchBatchConversion(
        selectedItems: List<QuickConverterPreviewItem>,
        outputTreeUriString: String,
        excluderTreeUriString: String,
        deleteSourceAfterVerified: Boolean,
    ) {
        convertJob?.cancel()
        cancelRequested = false

        val initialFolders = selectedItems
            .groupBy { it.sourceFolderId }
            .map { (folderId, list) ->
                QuickConverterFolderProgress(
                    folderId = folderId,
                    folderName = list.first().sourceFolderName,
                    totalItems = list.size,
                    processedItems = 0,
                )
            }
        val folderIndexById = initialFolders
            .mapIndexed { idx, fp -> fp.folderId to (idx + 1) }
            .toMap()

        val firstLabel = selectedItems.firstOrNull()?.let {
            "${it.sourceFolderName}/${it.relativeSourcePath}"
        }.orEmpty()
        val jobId = MangaBackgroundWorkCoordinator.tryAcquireJob(
            context = context,
            kind = BackgroundJobKind.QUICK_CONVERTER,
            title = context.getString(R.string.quick_converter_title),
            total = selectedItems.size,
            currentLabel = firstLabel,
            onCancelRequested = { cancelRequested = true },
        )
        if (jobId == null) {
            onNotify(context.getString(R.string.qc_duplicate_job_running))
            return
        }

        _state.update {
            it.copy(
                stage = QuickConverterStage.CONVERTING,
                currentFileLabel = firstLabel,
                currentFolderIndex = 1,
                totalFoldersCount = initialFolders.size.coerceAtLeast(1),
                currentFolderName = initialFolders.firstOrNull()?.folderName.orEmpty(),
                folderProgressList = initialFolders,
                processedCount = 0,
                totalSelectedCount = selectedItems.size,
                convertedEntries = emptyList(),
                skippedEntries = emptyList(),
                failedEntries = emptyList(),
                deletedSourcesCount = 0,
                wasCancelled = false,
            )
        }

        convertJob = scope.launch {
            val jobRootDir = File(
                context.cacheDir,
                "quick_converter_work/${System.currentTimeMillis()}",
            ).apply { mkdirs() }

            val converted = mutableListOf<QuickConverterConvertedEntry>()
            val skipped = mutableListOf<QuickConverterOutcomeEntry>()
            val failed = mutableListOf<QuickConverterOutcomeEntry>()
            val handledSeriesChapterKeys = HashSet<String>()
            val processedByFolder = HashMap<String, Int>()
            var deletedSources = 0

            try {
                for ((index, item) in selectedItems.withIndex()) {
                    if (cancelRequested || MangaBackgroundWorkCoordinator.isCancelRequested(jobId)) {
                        cancelRequested = true
                        _state.update { it.copy(wasCancelled = true) }
                        break
                    }
                    coroutineContext.ensureActive()

                    val displaySourceLabel = "${item.sourceFolderName}/${item.relativeSourcePath}"
                    val curFolderIdx = folderIndexById[item.sourceFolderId] ?: 1

                    _state.update {
                        it.copy(
                            processedCount = index,
                            currentFileLabel = displaySourceLabel,
                            currentFolderIndex = curFolderIdx,
                            currentFolderName = item.sourceFolderName,
                        )
                    }
                    MangaBackgroundWorkCoordinator.updateProgress(
                        context = context,
                        jobId = jobId,
                        processed = index,
                        total = selectedItems.size,
                        currentLabel = displaySourceLabel,
                    )

                    val targetFileName = MangaMetadataUtils.buildOptionalChapterFileName(
                        series = item.seriesName,
                        number = item.chapterNumber,
                    )
                    val cleanSeries = MangaMetadataUtils.sanitizeFilename(item.seriesName, fallback = "Manga")
                    val proposedRelativePath = "$cleanSeries/$targetFileName"
                    val batchChapterKey =
                        "${MangaMetadataUtils.normalizeSeriesKey(item.seriesName)}|${item.paddedNumber.orEmpty()}"

                    val itemWorkDir = File(jobRootDir, "item_$index")
                    val extractDir = File(itemWorkDir, "extract")

                    try {
                        if (batchChapterKey in handledSeriesChapterKeys) {
                            skipped.add(
                                QuickConverterOutcomeEntry(
                                    sourcePath = displaySourceLabel,
                                    targetPath = proposedRelativePath,
                                    reason = context.getString(R.string.quick_converter_reason_duplicate_in_batch),
                                ),
                            )
                        } else {
                            val existing = SafLibrarySaver.findExistingTargetRelativePath(
                                context = context,
                                outputTreeUriString = outputTreeUriString,
                                seriesName = item.seriesName,
                                chapterNumber = item.chapterNumber,
                            )
                            if (existing != null) {
                                handledSeriesChapterKeys.add(batchChapterKey)
                                skipped.add(
                                    QuickConverterOutcomeEntry(
                                        sourcePath = displaySourceLabel,
                                        targetPath = existing,
                                        reason = context.getString(R.string.quick_converter_reason_exists),
                                    ),
                                )
                            } else {
                                val extractedImages = withContext(Dispatchers.IO) {
                                    context.contentResolver.openInputStream(item.documentUri)?.use { stream ->
                                        ZipSafety.extractValidatedImagesFromZip(stream, extractDir)
                                    } ?: throw IllegalStateException("Cannot open source ZIP")
                                }

                                if (extractedImages.isEmpty()) {
                                    val reason = context.getString(R.string.zip_import_no_images)
                                    val preserved = SafLibrarySaver.preserveFailedItemInExcluder(
                                        context = context,
                                        excluderTreeUriString = excluderTreeUriString,
                                        baseName = item.zipFileName.substringBeforeLast('.'),
                                        sourceArchiveUri = item.documentUri,
                                        sourceArchiveFileName = item.zipFileName,
                                        recoveredImageFiles = emptyList(),
                                        errorReason = reason,
                                    )
                                    failed.add(
                                        QuickConverterOutcomeEntry(
                                            sourcePath = displaySourceLabel,
                                            targetPath = proposedRelativePath,
                                            reason = reason,
                                            excluderFolderName = preserved,
                                        ),
                                    )
                                } else {
                                    val pages = extractedImages.map { img ->
                                        CbzPageInput(
                                            file = img.file,
                                            extension = img.type.extension,
                                            sha256 = img.sha256,
                                        )
                                    }
                                    val meta = ComicInfoMetadata(
                                        series = item.seriesName,
                                        number = item.paddedNumber.orEmpty(),
                                        title = item.titleFromTrailingText.orEmpty(),
                                        pageCount = pages.size,
                                    )
                                    val tempCbz = File(itemWorkDir, "temp.cbz")
                                    val built = withContext(Dispatchers.IO) {
                                        CbzBuilder.buildAndVerify(
                                            pages = pages,
                                            metadata = meta,
                                            tempFile = tempCbz,
                                            minimalQuickConverterXml = true,
                                        )
                                    }

                                    val saveResult = SafLibrarySaver.saveTempCbzNoOverwrite(
                                        context = context,
                                        tempCbzFile = built.tempFile,
                                        outputTreeUriString = outputTreeUriString,
                                        seriesName = item.seriesName,
                                        chapterNumber = item.chapterNumber,
                                        expectedPageCount = pages.size,
                                    )

                                    when (saveResult) {
                                        is SafSaveResult.Success -> {
                                            val deepVerified = SafLibrarySaver.verifySafCbzFullyReadableAndDecodable(
                                                context = context,
                                                docUri = saveResult.documentUri,
                                                expectedPageCount = pages.size,
                                                requireComicInfo = true,
                                            )
                                            if (!deepVerified) {
                                                SafLibrarySaver.deleteSafDocument(context, saveResult.documentUri)
                                                val reason = "Destination CBZ verification failed (unreadable image)"
                                                val preserved = SafLibrarySaver.preserveFailedItemInExcluder(
                                                    context = context,
                                                    excluderTreeUriString = excluderTreeUriString,
                                                    baseName = item.zipFileName.substringBeforeLast('.'),
                                                    sourceArchiveUri = item.documentUri,
                                                    sourceArchiveFileName = item.zipFileName,
                                                    recoveredImageFiles = pages.map { it.file },
                                                    errorReason = reason,
                                                )
                                                failed.add(
                                                    QuickConverterOutcomeEntry(
                                                        sourcePath = displaySourceLabel,
                                                        targetPath = proposedRelativePath,
                                                        reason = reason,
                                                        excluderFolderName = preserved,
                                                    ),
                                                )
                                            } else {
                                                handledSeriesChapterKeys.add(batchChapterKey)
                                                CbzLibraryScanner.invalidateChapterCache(
                                                    context,
                                                    saveResult.documentUri,
                                                )
                                                val deleted = if (deleteSourceAfterVerified) {
                                                    SafLibrarySaver.deleteSafDocument(
                                                        context,
                                                        item.documentUri,
                                                    )
                                                } else {
                                                    false
                                                }
                                                if (deleted) deletedSources++
                                                converted.add(
                                                    QuickConverterConvertedEntry(
                                                        sourcePath = displaySourceLabel,
                                                        outputPath = saveResult.displayName,
                                                        pageCount = pages.size,
                                                        sizeBytes = saveResult.verifiedSizeBytes,
                                                        sourceDeleted = deleted,
                                                    ),
                                                )
                                            }
                                        }

                                        is SafSaveResult.AlreadyExists -> {
                                            handledSeriesChapterKeys.add(batchChapterKey)
                                            skipped.add(
                                                QuickConverterOutcomeEntry(
                                                    sourcePath = displaySourceLabel,
                                                    targetPath = saveResult.relativePath,
                                                    reason = context.getString(R.string.quick_converter_reason_exists),
                                                ),
                                            )
                                        }

                                        SafSaveResult.MissingPermission -> {
                                            val reason = context.getString(R.string.quick_converter_reason_permission)
                                            val preserved = SafLibrarySaver.preserveFailedItemInExcluder(
                                                context = context,
                                                excluderTreeUriString = excluderTreeUriString,
                                                baseName = item.zipFileName.substringBeforeLast('.'),
                                                sourceArchiveUri = item.documentUri,
                                                sourceArchiveFileName = item.zipFileName,
                                                recoveredImageFiles = pages.map { it.file },
                                                errorReason = reason,
                                            )
                                            failed.add(
                                                QuickConverterOutcomeEntry(
                                                    sourcePath = displaySourceLabel,
                                                    targetPath = proposedRelativePath,
                                                    reason = reason,
                                                    excluderFolderName = preserved,
                                                ),
                                            )
                                        }

                                        is SafSaveResult.Conflict -> {
                                            skipped.add(
                                                QuickConverterOutcomeEntry(
                                                    sourcePath = displaySourceLabel,
                                                    targetPath = proposedRelativePath,
                                                    reason = context.getString(R.string.quick_converter_reason_exists),
                                                ),
                                            )
                                        }

                                        is SafSaveResult.Error -> {
                                            val preserved = SafLibrarySaver.preserveFailedItemInExcluder(
                                                context = context,
                                                excluderTreeUriString = excluderTreeUriString,
                                                baseName = item.zipFileName.substringBeforeLast('.'),
                                                sourceArchiveUri = item.documentUri,
                                                sourceArchiveFileName = item.zipFileName,
                                                recoveredImageFiles = pages.map { it.file },
                                                errorReason = saveResult.reason,
                                            )
                                            failed.add(
                                                QuickConverterOutcomeEntry(
                                                    sourcePath = displaySourceLabel,
                                                    targetPath = proposedRelativePath,
                                                    reason = saveResult.reason,
                                                    excluderFolderName = preserved,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } catch (unsafe: UnsafeZipPathException) {
                        val reason = context.getString(R.string.zip_import_unsafe_path, unsafe.entryPath)
                        val recovered = collectRecoveredImages(extractDir)
                        val preserved = SafLibrarySaver.preserveFailedItemInExcluder(
                            context = context,
                            excluderTreeUriString = excluderTreeUriString,
                            baseName = item.zipFileName.substringBeforeLast('.'),
                            sourceArchiveUri = item.documentUri,
                            sourceArchiveFileName = item.zipFileName,
                            recoveredImageFiles = recovered,
                            errorReason = reason,
                        )
                        failed.add(
                            QuickConverterOutcomeEntry(
                                sourcePath = displaySourceLabel,
                                targetPath = proposedRelativePath,
                                reason = reason,
                                excluderFolderName = preserved,
                            ),
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val reason = e.message ?: "Error"
                        val recovered = collectRecoveredImages(extractDir)
                        val preserved = SafLibrarySaver.preserveFailedItemInExcluder(
                            context = context,
                            excluderTreeUriString = excluderTreeUriString,
                            baseName = item.zipFileName.substringBeforeLast('.'),
                            sourceArchiveUri = item.documentUri,
                            sourceArchiveFileName = item.zipFileName,
                            recoveredImageFiles = recovered,
                            errorReason = reason,
                        )
                        failed.add(
                            QuickConverterOutcomeEntry(
                                sourcePath = displaySourceLabel,
                                targetPath = proposedRelativePath,
                                reason = reason,
                                excluderFolderName = preserved,
                            ),
                        )
                    } finally {
                        itemWorkDir.deleteRecursively()
                    }

                    processedByFolder[item.sourceFolderId] =
                        (processedByFolder[item.sourceFolderId] ?: 0) + 1
                    val updatedFolderProgress = initialFolders.map { fp ->
                        fp.copy(processedItems = processedByFolder[fp.folderId] ?: 0)
                    }

                    _state.update {
                        it.copy(
                            processedCount = index + 1,
                            folderProgressList = updatedFolderProgress,
                            convertedEntries = converted.toList(),
                            skippedEntries = skipped.toList(),
                            failedEntries = failed.toList(),
                            deletedSourcesCount = deletedSources,
                        )
                    }
                }
            } finally {
                MangaBackgroundWorkCoordinator.releaseJob(context, jobId)
                jobRootDir.deleteRecursively()
            }

            _state.update {
                it.copy(
                    stage = QuickConverterStage.REPORT,
                    currentFileLabel = "",
                    convertedEntries = converted.toList(),
                    skippedEntries = skipped.toList(),
                    failedEntries = failed.toList(),
                    deletedSourcesCount = deletedSources,
                    wasCancelled = cancelRequested,
                )
            }

            onBatchCompleted()
            onNotify(
                context.getString(
                    R.string.quick_converter_summary_toast,
                    converted.size,
                    skipped.size,
                    failed.size,
                ),
            )
        }
    }

    private suspend fun loadQueueSetupSnapshot(
        preserveQueue: List<LibraryDirectoryEntry>,
        preserveSelection: Set<String>,
    ): QuickConverterUiState {
        val settings = repository.settings.first()
        val synced = LibraryDirectoryManager.initializeOrSync(
            config = settings.libraryDirectoriesConfig,
            legacyMangaLibraryUri = settings.mangaLibraryUri,
            legacyConverterOutputUri = settings.converterOutputUri,
            legacyExcluderMangaUri = settings.excluderMangaUri,
        )
        val registered = LibraryDirectoryManager.customSourceEntries(synced)
        val validIds = registered.map { it.id }.toSet()
        val entryById = registered.associateBy { it.id }
        val health = DirectoryHealthChecker.evaluate(context, settings)
        val outputDisplay = SafLibrarySaver.formatTreeDisplayName(context, settings.converterOutputUri)

        return QuickConverterUiState(
            registeredSourceFolders = registered,
            selectedSourceFolderIds = preserveSelection.filter { it in validIds }.toSet(),
            queuedSourceFolders = preserveQueue.mapNotNull { entryById[it.id] },
            outputFolderUri = settings.converterOutputUri.trim(),
            outputFolderDisplay = outputDisplay,
            excluderFolderUri = settings.excluderMangaUri.trim(),
            isExcluderReady = health.isExcluderReady,
            isConverterPathReady = health.isConverterPathReady,
        )
    }

    private data class ZipWalkEntry(
        val uri: Uri,
        val canonicalKey: String,
        val displayName: String,
        val relativePath: String,
        val sizeBytes: Long,
    )

    private data class FolderScanOutcome(
        val items: List<QuickConverterPreviewItem>,
        val ignoredNonZipCount: Int,
    )

    private suspend fun scanFolderZipsRecursively(
        sourceFolder: LibraryDirectoryEntry,
        outputTreeUriString: String,
        coverCacheDir: File,
        seenCanonicalKeys: HashSet<String>,
        onZipVisited: (Int, String) -> Unit,
    ): FolderScanOutcome = withContext(Dispatchers.IO) {
        val rootTreeUri = Uri.parse(sourceFolder.treeUri)
        val rootDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
        val visitedDocIds = HashSet<String>()
        val foundZips = mutableListOf<ZipWalkEntry>()
        var ignoredNonZip = 0

        fun walkFolder(folderDocId: String, relativePrefix: String) {
            if (!visitedDocIds.add(folderDocId)) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, folderDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext()) {
                    if (idIdx < 0 || nameIdx < 0) continue
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val rel = if (relativePrefix.isEmpty()) name else "$relativePrefix/$name"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walkFolder(docId, rel)
                    } else if (name.lowercase(Locale.US).endsWith(".zip")) {
                        val canonicalKey = docId.ifBlank { "${rootTreeUri}|$rel" }
                        if (seenCanonicalKeys.add(canonicalKey)) {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId)
                            foundZips.add(
                                ZipWalkEntry(
                                    uri = docUri,
                                    canonicalKey = canonicalKey,
                                    displayName = name,
                                    relativePath = rel,
                                    sizeBytes = size,
                                ),
                            )
                        }
                    } else {
                        ignoredNonZip++
                    }
                }
            }
        }

        walkFolder(rootDocId, "")

        val rootFolderFallback = sourceFolder.displayName.ifBlank {
            SafLibrarySaver.formatTreeDisplayName(context, rootTreeUri.toString())
                .substringAfterLast('/')
                .substringAfterLast(':')
                .trim()
        }

        val sortedZips = foundZips.sortedWith(compareBy(NaturalSortComparator) { it.relativePath })
        val canonicalSeriesByKey = HashMap<String, String>()
        val items = mutableListOf<QuickConverterPreviewItem>()

        sortedZips.forEachIndexed { idx, zipEntry ->
            coroutineContext.ensureActive()
            onZipVisited(idx + 1, zipEntry.relativePath)

            val parentFolderName = if ('/' in zipEntry.relativePath) {
                zipEntry.relativePath.substringBeforeLast('/').substringAfterLast('/').trim()
            } else {
                rootFolderFallback
            }

            val parsed = MangaMetadataUtils.parseQuickConverterZipName(
                fileName = zipEntry.displayName,
                parentFolderName = parentFolderName,
            )
            val seriesKey = MangaMetadataUtils.normalizeSeriesKey(parsed.seriesName)
            val canonicalSeries = canonicalSeriesByKey.getOrPut(seriesKey) {
                SafLibrarySaver.findExistingSubfolderDisplayName(
                    context = context,
                    outputTreeUriString = outputTreeUriString,
                    seriesName = parsed.seriesName,
                ) ?: parsed.seriesName
            }

            var coverFile: File? = null
            var warning: String? = null

            try {
                val extractedCover = extractFirstImageCover(
                    docUri = zipEntry.uri,
                    coverCacheDir = coverCacheDir,
                )
                if (extractedCover == null) {
                    warning = context.getString(R.string.zip_import_no_images)
                } else {
                    coverFile = extractedCover
                }
            } catch (unsafe: UnsafeZipPathException) {
                warning = context.getString(R.string.zip_import_unsafe_path, unsafe.entryPath)
            } catch (e: Exception) {
                warning = e.message ?: "ZIP error"
            }

            items.add(
                QuickConverterPreviewItem(
                    id = UUID.randomUUID().toString(),
                    sourceFolderId = sourceFolder.id,
                    sourceFolderName = sourceFolder.displayName,
                    documentUri = zipEntry.uri,
                    canonicalDocKey = zipEntry.canonicalKey,
                    zipFileName = zipEntry.displayName,
                    relativeSourcePath = zipEntry.relativePath,
                    sizeBytes = zipEntry.sizeBytes,
                    seriesName = canonicalSeries,
                    chapterNumber = parsed.chapterNumber,
                    paddedNumber = parsed.paddedNumber,
                    titleFromTrailingText = parsed.titleFromTrailingText,
                    coverCacheFile = coverFile,
                    selected = warning == null,
                    scanWarning = warning,
                ),
            )
        }

        val sortedItems = items.sortedWith(
            compareBy<QuickConverterPreviewItem, String>(NaturalSortComparator) { it.seriesName }
                .thenComparator { a, b ->
                    MangaMetadataUtils.compareChapterNumbers(a.chapterNumber, b.chapterNumber)
                }
                .thenBy(NaturalSortComparator) { it.relativeSourcePath },
        )
        FolderScanOutcome(items = sortedItems, ignoredNonZipCount = ignoredNonZip)
    }

    private fun collectRecoveredImages(extractDir: File): List<File> {
        if (!extractDir.exists()) return emptyList()
        return extractDir.walkTopDown()
            .filter { it.isFile && it.length() > 0L }
            .sortedWith(compareBy(NaturalSortComparator) { it.name })
            .toList()
    }

    private fun extractFirstImageCover(
        docUri: Uri,
        coverCacheDir: File,
    ): File? {
        var firstImageEntryName: String? = null
        var firstImageBytes: ByteArray? = null

        context.contentResolver.openInputStream(docUri)?.use { rawIn ->
            ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                while (true) {
                    val entry = zipIn.nextEntry ?: break
                    val name = entry.name
                    if (!ZipSafety.isSafeEntryPath(name)) {
                        throw UnsafeZipPathException(name)
                    }
                    if (entry.isDirectory) {
                        zipIn.closeEntry()
                        continue
                    }
                    val fileNameOnly = name.replace('\\', '/').substringAfterLast('/')
                    if (name.startsWith("__MACOSX/", ignoreCase = true) ||
                        fileNameOnly.startsWith("._")
                    ) {
                        zipIn.closeEntry()
                        continue
                    }

                    val header = ByteArray(128)
                    val headerRead = readUpTo(zipIn, header)
                    val type = if (headerRead > 0) {
                        ImageInspector.detectType(header.copyOf(headerRead))
                    } else {
                        DetectedImageType.OTHER
                    }

                    if (type.isValidImage) {
                        val isBetterCover = firstImageEntryName == null ||
                            NaturalSortComparator.compare(name, firstImageEntryName) < 0
                        if (isBetterCover) {
                            val baos = ByteArrayOutputStream()
                            baos.write(header, 0, headerRead)
                            val buf = ByteArray(16 * 1024)
                            var total = headerRead.toLong()
                            var overflow = false
                            while (true) {
                                val n = zipIn.read(buf)
                                if (n <= 0) break
                                total += n
                                if (total > 20L * 1024L * 1024L) {
                                    overflow = true
                                    break
                                }
                                baos.write(buf, 0, n)
                            }
                            if (!overflow) {
                                firstImageEntryName = name
                                firstImageBytes = baos.toByteArray()
                            }
                        }
                    }
                    zipIn.closeEntry()
                }
            }
        }

        val bytes = firstImageBytes ?: return null
        val hash = sha256Prefix(docUri.toString(), 14)
        val outFile = File(coverCacheDir, "qc_$hash.jpg")
        return if (saveSampledCover(bytes, outFile, targetWidth = 240)) outFile else null
    }

    private fun saveSampledCover(rawBytes: ByteArray, destFile: File, targetWidth: Int): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            var sample = 1
            while (bounds.outWidth / sample > targetWidth * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts) ?: return false
            FileOutputStream(destFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            bmp.recycle()
            destFile.exists()
        } catch (_: Exception) {
            destFile.delete()
            false
        }
    }

    private fun readUpTo(input: ZipInputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun sha256Prefix(raw: String, length: Int): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(Locale.US, it) }.take(length)
    }

    private fun cleanupCoverCache() {
        File(context.cacheDir, "quick_converter_covers").deleteRecursively()
    }

    fun cleanupAllTemp() {
        scanJob?.cancel()
        convertJob?.cancel()
        cleanupCoverCache()
        File(context.cacheDir, "quick_converter_work").deleteRecursively()
    }
}
