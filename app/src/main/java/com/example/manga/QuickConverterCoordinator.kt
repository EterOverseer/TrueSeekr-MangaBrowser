package com.example.manga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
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
import java.io.BufferedOutputStream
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

enum class ConverterSourceKind(val label: String) {
    ZIP("ZIP"),
    PDF("PDF"),
    CBZ("CBZ"),
    ;

    companion object {
        fun fromFileName(name: String): ConverterSourceKind? {
            val lower = name.lowercase(Locale.US)
            return when {
                lower.endsWith(".zip") -> ZIP
                lower.endsWith(".pdf") -> PDF
                lower.endsWith(".cbz") -> CBZ
                else -> null
            }
        }
    }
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
    val sourceFileKind: ConverterSourceKind = ConverterSourceKind.fromFileName(zipFileName) ?: ConverterSourceKind.ZIP,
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
        get() = stage == QuickConverterStage.SCANNING_SOURCE ||
            stage == QuickConverterStage.CONVERTING

    val isScanningInBackground: Boolean
        get() = stage == QuickConverterStage.SCANNING_SOURCE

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
    private val processCenter: com.example.process.GlobalProcessCenter? = null,
) {
    private val _state = MutableStateFlow(QuickConverterUiState())
    val state: StateFlow<QuickConverterUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var convertJob: Job? = null

    @Volatile
    private var cancelRequested = false

    @Volatile
    private var activeParentProcessJobId: String? = null

    @Volatile
    private var lastScanProgressEmitMs = 0L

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
            val snapshot = loadQueueSetupSnapshot(
                preserveQueue = emptyList(),
                preserveSelection = emptySet(),
                autoQueueMangaFolder = true,
            )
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
            // Leaving the screen during scanning OR conversion NEVER cancels background work.
            _state.update {
                it.copy(
                    isSheetOpen = false,
                    deleteConfirmStage = DeleteConfirmStage.NONE,
                )
            }
        } else {
            finishParentJobIfIdle("Quick Converter closed before conversion")
            scanJob?.cancel()
            cleanupCoverCache()
            _state.value = QuickConverterUiState(isSheetOpen = false)
        }
    }

    fun cancelScan() {
        cancelRequested = true
        val parentId = activeParentProcessJobId
        scanJob?.cancel()
        if (!parentId.isNullOrBlank()) {
            processCenter?.requestCancel(parentId)
            scope.launch(Dispatchers.IO) {
                processCenter?.completeJob(
                    jobId = parentId,
                    finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                    summaryMessage = "Quick Converter scan cancelled",
                )
            }
            activeParentProcessJobId = null
        }
        cleanupCoverCache()
        _state.update { cur ->
            cur.copy(
                stage = QuickConverterStage.QUEUE_SETUP,
                currentScanningFolderName = "",
                currentFileLabel = "",
                scanVisitedCount = 0,
                ignoredNonZipCount = 0,
                previewItems = emptyList(),
            )
        }
    }

    private fun finishParentJobIfIdle(summary: String) {
        val parentId = activeParentProcessJobId ?: return
        activeParentProcessJobId = null
        scope.launch(Dispatchers.IO) {
            processCenter?.completeJob(
                jobId = parentId,
                finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                summaryMessage = summary,
            )
        }
    }

    private fun persistScanSummaryCache(
        items: List<QuickConverterPreviewItem>,
        ignoredNonZip: Int,
        sourceFolders: List<LibraryDirectoryEntry>,
    ) {
        try {
            val file = File(context.filesDir, "quick_converter_scan_cache.json")
            val arr = org.json.JSONArray()
            items.take(5000).forEach { item ->
                arr.put(
                    org.json.JSONObject().apply {
                        put("id", item.id)
                        put("sourceFolderId", item.sourceFolderId)
                        put("sourceFolderName", item.sourceFolderName)
                        put("documentUri", item.documentUri.toString())
                        put("canonicalDocKey", item.canonicalDocKey)
                        put("zipFileName", item.zipFileName)
                        put("relativeSourcePath", item.relativeSourcePath)
                        put("sizeBytes", item.sizeBytes)
                        put("seriesName", item.seriesName)
                        put("chapterNumber", item.chapterNumber.orEmpty())
                        put("selected", item.selected)
                        put("scanWarning", item.scanWarning.orEmpty())
                    },
                )
            }
            val root = org.json.JSONObject().apply {
                put("savedAtUtcMs", System.currentTimeMillis())
                put("ignoredNonZip", ignoredNonZip)
                put("folderCount", sourceFolders.size)
                put("itemCount", items.size)
                put("items", arr)
            }
            file.writeText(root.toString(), Charsets.UTF_8)
        } catch (_: Throwable) {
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
        finishParentJobIfIdle("Quick Converter returned to setup")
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
        cancelRequested = false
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

        scanJob = scope.launch(Dispatchers.IO) {
            val settings = repository.settings.first()
            val outputUri = settings.converterOutputUri.trim()
            val excluderUri = settings.excluderMangaUri.trim()
            val outputDisplay = SafLibrarySaver.formatTreeDisplayName(context, outputUri)
            val coverDir = File(context.cacheDir, "quick_converter_covers").apply { mkdirs() }

            // Register ONE unified parent CBZ_CONVERSION job covering Scanning -> Filtering -> Conversion -> Verification -> Cleanup
            val parentJob = processCenter?.startJobOrNull(
                com.example.process.JobSubmissionRequest(
                    type = com.example.process.ProcessJobType.CBZ_CONVERSION,
                    displayName = "Quick CBZ Converter (${queued.size} folder${if (queued.size == 1) "" else "s"})",
                    sourceLocation = queued.joinToString(", ") { it.displayName },
                    destinationLocation = outputDisplay,
                    supportsPause = true,
                    dedupeKey = "quick_converter_batch",
                    resourceKeys = queued.map { it.treeUri }.toSet(),
                    lockMode = com.example.process.JobLockMode.READ,
                    priority = com.example.process.JobPriority.HIGH,
                    onCancelRequested = {
                        cancelRequested = true
                        scanJob?.cancel()
                    },
                ),
            )
            activeParentProcessJobId = parentJob?.jobId
            if (parentJob != null) {
                processCenter?.updateProgress(
                    jobId = parentJob.jobId,
                    currentStage = "Scanning",
                    currentFile = queued.firstOrNull()?.displayName.orEmpty(),
                )
            }

            try {
                val allItems = mutableListOf<QuickConverterPreviewItem>()
                val seenDocKeys = HashSet<String>()
                var totalIgnoredNonZip = 0
                var totalVisited = 0
                var inaccessibleFolders = 0

                for (folder in queued) {
                    if (cancelRequested || (parentJob != null && processCenter?.isCancelRequested(parentJob.jobId) == true)) {
                        throw CancellationException("Quick Converter scan cancelled")
                    }
                    coroutineContext.ensureActive()
                    if (!SafLibrarySaver.hasReadTreePermission(context, folder.treeUri)) {
                        inaccessibleFolders++
                        parentJob?.let { pj ->
                            processCenter?.logEvent(
                                jobId = pj.jobId,
                                severity = com.example.process.ProcessLogSeverity.WARNING,
                                sourceRef = folder.treeUri,
                                description = "Skipped inaccessible folder: ${folder.displayName} (permission missing)",
                            )
                        }
                        continue
                    }
                    _state.update { it.copy(currentScanningFolderName = folder.displayName) }
                    parentJob?.let { pj ->
                        processCenter?.updateProgress(
                            jobId = pj.jobId,
                            currentStage = "Scanning",
                            currentFile = folder.displayName,
                        )
                    }

                    val scanRes = try {
                        scanFolderZipsRecursively(
                            sourceFolder = folder,
                            outputTreeUriString = outputUri,
                            coverCacheDir = coverDir,
                            seenCanonicalKeys = seenDocKeys,
                            onZipVisited = { _, relPath ->
                                if (cancelRequested || (parentJob != null && processCenter?.isCancelRequested(parentJob.jobId) == true)) {
                                    throw CancellationException("Quick Converter scan cancelled")
                                }
                                totalVisited++
                                val label = "${folder.displayName}/$relPath"
                                _state.update {
                                    it.copy(
                                        scanVisitedCount = totalVisited,
                                        currentFileLabel = label,
                                    )
                                }
                                val nowMs = System.currentTimeMillis()
                                if (parentJob != null && (totalVisited == 1 || totalVisited % 5 == 0 || nowMs - lastScanProgressEmitMs >= 200L)) {
                                    lastScanProgressEmitMs = nowMs
                                    scope.launch(Dispatchers.IO) {
                                        processCenter?.updateProgress(
                                            jobId = parentJob.jobId,
                                            completedItems = totalVisited,
                                            currentStage = "Scanning ($totalVisited found)",
                                            currentFile = label,
                                        )
                                    }
                                }
                            },
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        inaccessibleFolders++
                        parentJob?.let { pj ->
                            processCenter?.logEvent(
                                jobId = pj.jobId,
                                severity = com.example.process.ProcessLogSeverity.WARNING,
                                sourceRef = folder.treeUri,
                                description = "Folder scan error in ${folder.displayName}: ${e.message}",
                            )
                        }
                        FolderScanOutcome(emptyList(), 0)
                    }
                    allItems.addAll(scanRes.items)
                    totalIgnoredNonZip += scanRes.ignoredNonZipCount
                }

                // Filtering stage
                parentJob?.let { pj ->
                    processCenter?.updateProgress(
                        jobId = pj.jobId,
                        completedItems = allItems.size,
                        totalItems = allItems.size,
                        currentStage = "Filtering",
                        currentFile = "${allItems.size} eligible archives",
                    )
                }

                persistScanSummaryCache(allItems, totalIgnoredNonZip, queued)

                parentJob?.let { pj ->
                    processCenter?.updateProgress(
                        jobId = pj.jobId,
                        completedItems = 0,
                        totalItems = allItems.size,
                        currentStage = "Awaiting Confirmation",
                        currentFile = "${allItems.size} ready (${totalIgnoredNonZip} ignored)",
                        progressPercent = 0,
                    )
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
                        scanError = if (inaccessibleFolders > 0 && allItems.isEmpty()) {
                            "Skipped $inaccessibleFolders inaccessible folder(s). Check storage permissions."
                        } else {
                            null
                        },
                    )
                }
            } catch (e: CancellationException) {
                parentJob?.let { pj ->
                    processCenter?.completeJob(
                        jobId = pj.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        summaryMessage = "Quick Converter scan cancelled",
                    )
                }
                if (activeParentProcessJobId == parentJob?.jobId) activeParentProcessJobId = null
                throw e
            } catch (e: Exception) {
                parentJob?.let { pj ->
                    processCenter?.completeJob(
                        jobId = pj.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.FAILED,
                        errorMessage = e.message.orEmpty(),
                        summaryMessage = "Quick Converter scan failed",
                    )
                }
                if (activeParentProcessJobId == parentJob?.jobId) activeParentProcessJobId = null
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

        convertJob = scope.launch(Dispatchers.IO) {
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

            val existingParentId = activeParentProcessJobId
            val pcJob = if (!existingParentId.isNullOrBlank() && processCenter != null) {
                processCenter.acquireAdditionalLocks(
                    jobId = existingParentId,
                    resources = selectedItems.map { it.documentUri.toString() }.toSet() + outputTreeUriString,
                    mode = com.example.process.JobLockMode.WRITE,
                )
                processCenter.registerCancelCallback(existingParentId) {
                    cancelRequested = true
                    MangaBackgroundWorkCoordinator.requestCancel()
                }
                processCenter.updateProgress(
                    jobId = existingParentId,
                    completedItems = 0,
                    failedItems = 0,
                    skippedItems = 0,
                    totalItems = selectedItems.size,
                    currentStage = "Conversion",
                    currentFile = firstLabel,
                    progressPercent = 0,
                )
                processCenter.uiState.value.jobs.firstOrNull { it.jobId == existingParentId }
            } else {
                processCenter?.startJobOrNull(
                    com.example.process.JobSubmissionRequest(
                        type = com.example.process.ProcessJobType.CBZ_CONVERSION,
                        displayName = "Quick Converter (${selectedItems.size})",
                        sourceLocation = initialFolders.joinToString(", ") { it.folderName },
                        destinationLocation = SafLibrarySaver.formatTreeDisplayName(context, outputTreeUriString),
                        totalItems = selectedItems.size,
                        supportsPause = true,
                        isDestructive = deleteSourceAfterVerified,
                        dedupeKey = "quick_converter_batch",
                        resourceKeys = selectedItems.map { it.documentUri.toString() }.toSet() + outputTreeUriString,
                        lockMode = com.example.process.JobLockMode.WRITE,
                        priority = com.example.process.JobPriority.HIGH,
                        onCancelRequested = {
                            cancelRequested = true
                            MangaBackgroundWorkCoordinator.requestCancel()
                        },
                    ),
                )
            }
            activeParentProcessJobId = pcJob?.jobId

            try {
                for ((index, item) in selectedItems.withIndex()) {
                    pcJob?.let { processCenter?.awaitIfPaused(it.jobId) }
                    if (cancelRequested || MangaBackgroundWorkCoordinator.isCancelRequested(jobId) ||
                        (pcJob != null && processCenter?.isCancelRequested(pcJob.jobId) == true)
                    ) {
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
                    pcJob?.let {
                        processCenter?.updateProgress(
                            jobId = it.jobId,
                            completedItems = converted.size,
                            failedItems = failed.size,
                            skippedItems = skipped.size,
                            totalItems = selectedItems.size,
                            currentStage = "Converting to CBZ",
                            currentFile = displaySourceLabel,
                        )
                    }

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
                                val sourceKind = item.sourceFileKind
                                when (sourceKind) {
                                    ConverterSourceKind.CBZ -> {
                                        val localCbz = File(itemWorkDir, "source_relocate.cbz")
                                        val copied = withContext(Dispatchers.IO) {
                                            copySafDocToFile(item.documentUri, localCbz)
                                        }
                                        val validPageCount = if (copied) {
                                            withContext(Dispatchers.IO) {
                                                validateLocalCbzAndCountImages(localCbz)
                                            }
                                        } else {
                                            0
                                        }
                                        if (!copied || validPageCount <= 0) {
                                            val reason = if (!copied) {
                                                "Cannot read source CBZ file"
                                            } else {
                                                "Source CBZ validation failed (no readable images or corrupt archive)"
                                            }
                                            val preserved = SafLibrarySaver.preserveFailedItemInExcluder(
                                                context = context,
                                                excluderTreeUriString = excluderTreeUriString,
                                                baseName = item.zipFileName.substringBeforeLast('.'),
                                                sourceArchiveUri = item.documentUri,
                                                sourceArchiveFileName = item.zipFileName,
                                                recoveredImageFiles = emptyList(),
                                                errorReason = reason,
                                                sourceFolderName = item.sourceFolderName,
                                                sourceRelativePath = item.relativeSourcePath,
                                                fileTypeLabel = "CBZ",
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
                                            val relocateResult = SafLibrarySaver.relocateValidCbzWithoutRecompress(
                                                context = context,
                                                sourceDocUri = item.documentUri,
                                                sourceTempFile = localCbz,
                                                outputTreeUriString = outputTreeUriString,
                                                seriesName = item.seriesName,
                                                chapterNumber = item.chapterNumber,
                                                expectedPageCount = validPageCount,
                                                deleteSourceAfterVerified = deleteSourceAfterVerified,
                                            )
                                            when (relocateResult) {
                                                is SafSaveResult.Success -> {
                                                    handledSeriesChapterKeys.add(batchChapterKey)
                                                    CbzLibraryScanner.invalidateChapterCache(
                                                        context,
                                                        relocateResult.documentUri,
                                                    )
                                                    if (deleteSourceAfterVerified) deletedSources++
                                                    converted.add(
                                                        QuickConverterConvertedEntry(
                                                            sourcePath = displaySourceLabel,
                                                            outputPath = relocateResult.displayName,
                                                            pageCount = validPageCount,
                                                            sizeBytes = relocateResult.verifiedSizeBytes,
                                                            sourceDeleted = deleteSourceAfterVerified,
                                                        ),
                                                    )
                                                }

                                                is SafSaveResult.AlreadyExists -> {
                                                    handledSeriesChapterKeys.add(batchChapterKey)
                                                    skipped.add(
                                                        QuickConverterOutcomeEntry(
                                                            sourcePath = displaySourceLabel,
                                                            targetPath = relocateResult.relativePath,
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
                                                        recoveredImageFiles = emptyList(),
                                                        errorReason = reason,
                                                        sourceFolderName = item.sourceFolderName,
                                                        sourceRelativePath = item.relativeSourcePath,
                                                        fileTypeLabel = "CBZ",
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
                                                        recoveredImageFiles = emptyList(),
                                                        errorReason = relocateResult.reason,
                                                        sourceFolderName = item.sourceFolderName,
                                                        sourceRelativePath = item.relativeSourcePath,
                                                        fileTypeLabel = "CBZ",
                                                    )
                                                    failed.add(
                                                        QuickConverterOutcomeEntry(
                                                            sourcePath = displaySourceLabel,
                                                            targetPath = proposedRelativePath,
                                                            reason = relocateResult.reason,
                                                            excluderFolderName = preserved,
                                                        ),
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    ConverterSourceKind.PDF -> {
                                        val localPdf = File(itemWorkDir, "source.pdf")
                                        val copied = withContext(Dispatchers.IO) {
                                            copySafDocToFile(item.documentUri, localPdf)
                                        }
                                        val pages = if (copied) {
                                            withContext(Dispatchers.IO) {
                                                rasterizePdfToPages(localPdf, extractDir)
                                            }
                                        } else {
                                            emptyList()
                                        }
                                        if (pages.isEmpty()) {
                                            val reason = if (!copied) {
                                                "Cannot read source PDF file"
                                            } else {
                                                "PDF is corrupt, encrypted, or has no renderable pages"
                                            }
                                            val preserved = SafLibrarySaver.preserveFailedItemInExcluder(
                                                context = context,
                                                excluderTreeUriString = excluderTreeUriString,
                                                baseName = item.zipFileName.substringBeforeLast('.'),
                                                sourceArchiveUri = item.documentUri,
                                                sourceArchiveFileName = item.zipFileName,
                                                recoveredImageFiles = emptyList(),
                                                errorReason = reason,
                                                sourceFolderName = item.sourceFolderName,
                                                sourceRelativePath = item.relativeSourcePath,
                                                fileTypeLabel = "PDF",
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
                                                        val reason = "Destination CBZ verification failed (unreadable PDF page)"
                                                        val preserved = SafLibrarySaver.preserveFailedItemInExcluder(
                                                            context = context,
                                                            excluderTreeUriString = excluderTreeUriString,
                                                            baseName = item.zipFileName.substringBeforeLast('.'),
                                                            sourceArchiveUri = item.documentUri,
                                                            sourceArchiveFileName = item.zipFileName,
                                                            recoveredImageFiles = pages.map { it.file },
                                                            errorReason = reason,
                                                            sourceFolderName = item.sourceFolderName,
                                                            sourceRelativePath = item.relativeSourcePath,
                                                            fileTypeLabel = "PDF",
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
                                                        sourceFolderName = item.sourceFolderName,
                                                        sourceRelativePath = item.relativeSourcePath,
                                                        fileTypeLabel = "PDF",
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
                                                        sourceFolderName = item.sourceFolderName,
                                                        sourceRelativePath = item.relativeSourcePath,
                                                        fileTypeLabel = "PDF",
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

                                    ConverterSourceKind.ZIP -> {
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
                                                sourceFolderName = item.sourceFolderName,
                                                sourceRelativePath = item.relativeSourcePath,
                                                fileTypeLabel = "ZIP",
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
                                                            sourceFolderName = item.sourceFolderName,
                                                            sourceRelativePath = item.relativeSourcePath,
                                                            fileTypeLabel = "ZIP",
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
                                                        sourceFolderName = item.sourceFolderName,
                                                        sourceRelativePath = item.relativeSourcePath,
                                                        fileTypeLabel = "ZIP",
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
                                                        sourceFolderName = item.sourceFolderName,
                                                        sourceRelativePath = item.relativeSourcePath,
                                                        fileTypeLabel = "ZIP",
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
                            sourceFolderName = item.sourceFolderName,
                            sourceRelativePath = item.relativeSourcePath,
                            fileTypeLabel = item.sourceFileKind.label,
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
                            sourceFolderName = item.sourceFolderName,
                            sourceRelativePath = item.relativeSourcePath,
                            fileTypeLabel = item.sourceFileKind.label,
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
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = when {
                            cancelRequested -> com.example.process.ProcessJobStatus.CANCELLED
                            failed.isNotEmpty() && converted.isEmpty() -> com.example.process.ProcessJobStatus.FAILED
                            failed.isNotEmpty() -> com.example.process.ProcessJobStatus.COMPLETED_WITH_WARNINGS
                            else -> com.example.process.ProcessJobStatus.COMPLETED
                        },
                        completedItems = converted.size,
                        totalItems = selectedItems.size,
                        failedItems = failed.size,
                        skippedItems = skipped.size,
                        summaryMessage = "Quick Converter: ${converted.size} converted, ${skipped.size} skipped, ${failed.size} failed",
                    )
                }
            } catch (e: CancellationException) {
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        completedItems = converted.size,
                        totalItems = selectedItems.size,
                        failedItems = failed.size,
                        skippedItems = skipped.size,
                        summaryMessage = "Quick Converter cancelled",
                    )
                }
                throw e
            } finally {
                if (activeParentProcessJobId == pcJob?.jobId) {
                    activeParentProcessJobId = null
                }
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
        autoQueueMangaFolder: Boolean = false,
    ): QuickConverterUiState {
        val settings = repository.settings.first()
        val synced = LibraryDirectoryManager.initializeOrSync(
            config = settings.libraryDirectoriesConfig,
            legacyMangaLibraryUri = settings.mangaLibraryUri,
            legacyConverterOutputUri = settings.converterOutputUri,
            legacyExcluderMangaUri = settings.excluderMangaUri,
        )
        val registered = LibraryDirectoryManager.converterSourceEntries(synced)
        val validIds = registered.map { it.id }.toSet()
        val entryById = registered.associateBy { it.id }
        val health = DirectoryHealthChecker.evaluate(context, settings)
        val outputDisplay = SafLibrarySaver.formatTreeDisplayName(context, settings.converterOutputUri)

        val initialQueue = if (preserveQueue.isNotEmpty()) {
            preserveQueue.mapNotNull { entryById[it.id] }
        } else if (autoQueueMangaFolder) {
            registered.filter {
                it.defaultKind == DefaultDirectoryKind.MANGA_LIBRARY &&
                    it.treeUri.isNotBlank() &&
                    SafLibrarySaver.hasReadTreePermission(context, it.treeUri)
            }
        } else {
            emptyList()
        }

        return QuickConverterUiState(
            registeredSourceFolders = registered,
            selectedSourceFolderIds = preserveSelection.filter { it in validIds }.toSet(),
            queuedSourceFolders = initialQueue,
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
        val sourceKind: ConverterSourceKind,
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
                    } else {
                        val kind = ConverterSourceKind.fromFileName(name)
                        if (kind != null) {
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
                                        sourceKind = kind,
                                    ),
                                )
                            }
                        } else {
                            ignoredNonZip++
                        }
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
                if (zipEntry.sourceKind == ConverterSourceKind.PDF) {
                    val extractedCover = extractFirstPdfCover(
                        docUri = zipEntry.uri,
                        coverCacheDir = coverCacheDir,
                    )
                    if (extractedCover == null) {
                        warning = "PDF is corrupt, encrypted, or has no renderable pages"
                    } else {
                        coverFile = extractedCover
                    }
                } else {
                    val extractedCover = extractFirstImageCover(
                        docUri = zipEntry.uri,
                        coverCacheDir = coverCacheDir,
                    )
                    if (extractedCover == null) {
                        warning = context.getString(R.string.zip_import_no_images)
                    } else {
                        coverFile = extractedCover
                    }
                }
            } catch (unsafe: UnsafeZipPathException) {
                warning = context.getString(R.string.zip_import_unsafe_path, unsafe.entryPath)
            } catch (e: Exception) {
                warning = e.message ?: "Archive error"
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
                    sourceFileKind = zipEntry.sourceKind,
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

    private fun copySafDocToFile(docUri: Uri, destFile: File): Boolean {
        return try {
            destFile.parentFile?.mkdirs()
            context.contentResolver.openInputStream(docUri)?.use { input ->
                BufferedOutputStream(FileOutputStream(destFile)).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            } ?: return false
            destFile.exists() && destFile.length() > 0L
        } catch (_: Throwable) {
            false
        }
    }

    private fun validateLocalCbzAndCountImages(cbzFile: File): Int {
        if (!cbzFile.exists() || cbzFile.length() <= 0L) return 0
        return try {
            var count = 0
            ZipInputStream(BufferedInputStream(cbzFile.inputStream())).use { zipIn ->
                while (true) {
                    val entry = zipIn.nextEntry ?: break
                    val name = entry.name
                    if (!ZipSafety.isSafeEntryPath(name)) return 0
                    if (entry.isDirectory || name.equals("ComicInfo.xml", ignoreCase = true)) {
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
                    val bytes = zipIn.readBytes()
                    zipIn.closeEntry()
                    if (bytes.isEmpty()) continue
                    if (!ImageInspector.detectType(bytes).isValidImage) continue
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return 0
                    count++
                }
            }
            count
        } catch (_: Throwable) {
            0
        }
    }

    private fun rasterizePdfToPages(pdfFile: File, destDir: File): List<CbzPageInput> {
        val result = mutableListOf<CbzPageInput>()
        destDir.mkdirs()
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val total = renderer.pageCount
            if (total <= 0) return emptyList()
            for (idx in 0 until total) {
                var page: PdfRenderer.Page? = null
                var bitmap: Bitmap? = null
                try {
                    page = renderer.openPage(idx)
                    val maxDim = 2048f
                    val rawW = (page.width * 2f).coerceAtLeast(1f)
                    val rawH = (page.height * 2f).coerceAtLeast(1f)
                    val factor = minOf(1f, maxDim / maxOf(rawW, rawH))
                    val w = (rawW * factor).toInt().coerceAtLeast(1)
                    val h = (rawH * factor).toInt().coerceAtLeast(1)
                    bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(bitmap).drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    val outFile = File(destDir, String.format(Locale.US, "page_%04d.png", idx + 1))
                    FileOutputStream(outFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                    }
                    val sha = sha256File(outFile)
                    result.add(CbzPageInput(file = outFile, extension = "png", sha256 = sha))
                } finally {
                    bitmap?.recycle()
                    page?.close()
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: Throwable) {
            return emptyList()
        } finally {
            try {
                renderer?.close()
            } catch (_: Throwable) {
            }
            try {
                pfd?.close()
            } catch (_: Throwable) {
            }
        }
        return result
    }

    private fun extractFirstPdfCover(docUri: Uri, coverCacheDir: File): File? {
        val hash = sha256Prefix(docUri.toString(), 14)
        val tempPdf = File(coverCacheDir, "tmp_$hash.pdf")
        val outFile = File(coverCacheDir, "qc_$hash.jpg")
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            if (!copySafDocToFile(docUri, tempPdf)) return null
            pfd = ParcelFileDescriptor.open(tempPdf, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount <= 0) return null
            val page = renderer.openPage(0)
            try {
                val scale = (240f / page.width.coerceAtLeast(1)).coerceIn(0.25f, 2f)
                val w = (page.width * scale).toInt().coerceAtLeast(1)
                val h = (page.height * scale).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                Canvas(bmp).drawColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                FileOutputStream(outFile).use { out ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                }
                bmp.recycle()
                if (outFile.exists()) outFile else null
            } finally {
                page.close()
            }
        } catch (_: Throwable) {
            outFile.delete()
            null
        } finally {
            try {
                renderer?.close()
            } catch (_: Throwable) {
            }
            try {
                pfd?.close()
            } catch (_: Throwable) {
            }
            tempPdf.delete()
        }
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(Locale.US, it) }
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
