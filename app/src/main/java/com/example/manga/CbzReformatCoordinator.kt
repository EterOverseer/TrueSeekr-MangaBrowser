package com.example.manga

import android.content.Context
import android.net.Uri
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

enum class CbzReformatStage {
    SCANNING,
    PREVIEW,
    PROGRESS,
    REPORT,
}

data class CbzReformatPreviewEntry(
    val id: String,
    val safEntry: SafRecursiveCbzEntry,
    val plan: CbzReformatPlanItem,
    val selected: Boolean = true,
)

data class CbzReformatMovedEntry(
    val sourcePath: String,
    val targetPath: String,
    val sizeBytes: Long,
    val unmodifiedToOther: Boolean,
)

data class CbzReformatUiState(
    val isSheetOpen: Boolean = false,
    val processJobId: String? = null,
    val stage: CbzReformatStage = CbzReformatStage.SCANNING,
    val targetFolderUri: String = "",
    val targetFolderDisplay: String = "",
    val totalDiscoveredCbz: Int = 0,
    val scannedProgressCount: Int = 0,
    val previewItems: List<CbzReformatPreviewEntry> = emptyList(),
    val showSecondConfirmDialog: Boolean = false,
    val processedCount: Int = 0,
    val totalSelectedCount: Int = 0,
    val currentFileLabel: String = "",
    val stopAfterCurrentRequested: Boolean = false,
    val wasStoppedEarly: Boolean = false,
    val movedEntries: List<CbzReformatMovedEntry> = emptyList(),
    val skippedEntries: List<QuickConverterOutcomeEntry> = emptyList(),
    val failedEntries: List<QuickConverterOutcomeEntry> = emptyList(),
    val emptyFoldersDeletedCount: Int = 0,
) {
    val isJobActiveInBackground: Boolean
        get() = !processJobId.isNullOrBlank() && stage in setOf(
            CbzReformatStage.SCANNING,
            CbzReformatStage.PREVIEW,
            CbzReformatStage.PROGRESS,
        )

    val selectedCount: Int
        get() = previewItems.count { it.selected }
}

class CbzReformatCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val onNotify: (String) -> Unit,
    private val onRequestOutputFolderPicker: () -> Unit,
    private val onReformatCompleted: () -> Unit,
    private val processCenter: com.example.process.GlobalProcessCenter? = null,
) {
    private val _state = MutableStateFlow(CbzReformatUiState())
    val state: StateFlow<CbzReformatUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var workerJob: Job? = null
    private val reviewCheckpointMutex = Mutex()

    @Volatile
    private var stopAfterCurrentFlag = false

    fun reopenOrStart(preferredTreeUri: String = "") {
        val cur = _state.value
        if (cur.isJobActiveInBackground) return
        restoreWaitingWorkflowOnStartup()
        if (_state.value.isJobActiveInBackground) return
        scope.launch {
            val settings = repository.settings.first()
            val targetTreeUri = preferredTreeUri.trim().ifBlank {
                settings.converterOutputUri.trim()
            }
            if (!SafLibrarySaver.hasValidTreePermission(context, targetTreeUri)) {
                onNotify(context.getString(R.string.cbz_reformat_pick_folder_prompt))
                onRequestOutputFolderPicker()
                return@launch
            }
            startScan(targetTreeUri)
        }
    }

    fun startFromOutputTree(treeUri: Uri) {
        scope.launch {
            if (!SafLibrarySaver.persistTreePermission(context, treeUri)) {
                onNotify(context.getString(R.string.quick_converter_reason_permission))
                return@launch
            }
            startScan(treeUri.toString())
        }
    }

    fun reopenSheet() {
        if (_state.value.stage == CbzReformatStage.SCANNING) return
        _state.update { it.copy(isSheetOpen = true) }
    }

    fun restoreWaitingWorkflowOnStartup(): Boolean {
        val waitingJob = processCenter?.uiState?.value?.jobs?.firstOrNull { job ->
            job.type == com.example.process.ProcessJobType.RE_FORMATTED &&
                job.status == com.example.process.ProcessJobStatus.WAITING_FOR_USER &&
                runCatching { JSONObject(job.checkpointJson).optString("kind") == "cbz_reformat" }.getOrDefault(false)
        } ?: return false
        val checkpoint = CbzReformatWorkflowCheckpointCodec.decode(waitingJob.checkpointJson) ?: return false
        if (checkpoint.previewItems.isEmpty()) return false
        _state.value = CbzReformatUiState(
            isSheetOpen = false,
            processJobId = waitingJob.jobId,
            stage = CbzReformatStage.PREVIEW,
            targetFolderUri = checkpoint.targetFolderUri,
            targetFolderDisplay = checkpoint.targetFolderDisplay,
            totalDiscoveredCbz = checkpoint.totalDiscoveredCbz,
            scannedProgressCount = checkpoint.totalDiscoveredCbz,
            previewItems = checkpoint.previewItems,
        )
        registerWorkflowCallbacks(waitingJob.jobId)
        return true
    }

    private fun registerWorkflowCallbacks(jobId: String) {
        processCenter?.registerWorkflowContinueHandler(jobId) {
            _state.update { it.copy(isSheetOpen = true) }
        }
        processCenter?.registerCancelCallback(jobId) {
            _state.update { it.copy(isSheetOpen = false, processJobId = null, showSecondConfirmDialog = false) }
        }
    }

    private fun buildCheckpoint(state: CbzReformatUiState = _state.value): String =
        CbzReformatWorkflowCheckpointCodec.encode(
            targetFolderUri = state.targetFolderUri,
            targetFolderDisplay = state.targetFolderDisplay,
            totalDiscoveredCbz = state.totalDiscoveredCbz,
            previewItems = state.previewItems,
        )

    private fun persistReviewCheckpoint() {
        val jobId = _state.value.processJobId ?: return
        scope.launch {
            reviewCheckpointMutex.withLock {
                val latest = _state.value
                if (latest.processJobId != jobId || latest.stage != CbzReformatStage.PREVIEW) return@withLock
                val jobStatus = processCenter?.uiState?.value?.jobs
                    ?.firstOrNull { it.jobId == jobId }
                    ?.status
                if (jobStatus != com.example.process.ProcessJobStatus.WAITING_FOR_USER) return@withLock
                val checkpoint = buildCheckpoint(latest)
                processCenter?.updateProgress(
                    jobId = jobId,
                    currentStage = "Review Re-Formatted files",
                    checkpointJson = checkpoint,
                )
                processCenter?.updateWorkflowStep(
                    jobId = jobId,
                    stepKey = "select",
                    status = com.example.process.ProcessWorkflowStepStatus.WAITING_FOR_USER,
                    description = "Review the planned CBZ changes and confirm Re-Formatted",
                    checkpointJson = checkpoint,
                )
            }
        }
    }

    fun closeOrMinimizeSheet() {
        val cur = _state.value
        if (cur.isJobActiveInBackground) {
            _state.update { it.copy(isSheetOpen = false, showSecondConfirmDialog = false) }
        } else {
            scanJob?.cancel()
            _state.value = CbzReformatUiState(isSheetOpen = false)
        }
    }

    private fun startScan(targetTreeUri: String) {
        scanJob?.cancel()
        stopAfterCurrentFlag = false
        val display = SafLibrarySaver.formatTreeDisplayName(context, targetTreeUri)
        _state.value = CbzReformatUiState(
            isSheetOpen = false,
            stage = CbzReformatStage.SCANNING,
            targetFolderUri = targetTreeUri,
            targetFolderDisplay = display,
        )

        scanJob = scope.launch {
            val pcJob = processCenter?.startJobOrNull(
                com.example.process.JobSubmissionRequest(
                    type = com.example.process.ProcessJobType.RE_FORMATTED,
                    displayName = "CBZ Re-Formatted",
                    description = "Scan, review, and organize CBZ files in the converter folder",
                    sourceLocation = display,
                    destinationLocation = display,
                    totalItems = 0,
                    supportsPause = false,
                    isDestructive = true,
                    dedupeKey = "cbz_reformat_workflow_${targetTreeUri.hashCode()}",
                    resourceKeys = setOf(targetTreeUri),
                    lockMode = com.example.process.JobLockMode.READ,
                    priority = com.example.process.JobPriority.NORMAL,
                    onCancelRequested = { scanJob?.cancel() },
                ),
            )
            if (processCenter != null && pcJob == null) {
                _state.value = CbzReformatUiState(isSheetOpen = false)
                onNotify("Process Center could not start Re-Formatted. Check Active jobs and resource locks.")
                return@launch
            }

            val jobId = pcJob?.jobId
            if (jobId != null) {
                processCenter?.defineWorkflow(
                    jobId = jobId,
                    steps = listOf(
                        com.example.process.ProcessWorkflowStepSpec("scan", "Scan CBZ files"),
                        com.example.process.ProcessWorkflowStepSpec(
                            "select",
                            "Review planned changes",
                            requiresUserAction = true,
                        ),
                        com.example.process.ProcessWorkflowStepSpec("reformat", "Reformat and move CBZ files"),
                        com.example.process.ProcessWorkflowStepSpec("report", "Re-Formatted report"),
                    ),
                )
                processCenter?.registerCancelCallback(jobId) {
                    when (_state.value.stage) {
                        CbzReformatStage.SCANNING -> scanJob?.cancel()
                        CbzReformatStage.PREVIEW -> _state.update {
                            it.copy(isSheetOpen = false, processJobId = null, showSecondConfirmDialog = false)
                        }
                        CbzReformatStage.PROGRESS -> requestStopAfterCurrentFile()
                        CbzReformatStage.REPORT -> _state.update { it.copy(isSheetOpen = false, processJobId = null) }
                    }
                }
                _state.update { it.copy(processJobId = jobId) }
                processCenter?.updateProgress(
                    jobId = jobId,
                    currentStage = "Scanning converter folder",
                    checkpointJson = buildCheckpoint(_state.value),
                )
            }

            try {
                val walked = withContext(Dispatchers.IO) {
                    SafLibrarySaver.walkCbzFilesRecursively(context, targetTreeUri)
                }
                val existingSubfolders = withContext(Dispatchers.IO) {
                    SafLibrarySaver.listRootSubfoldersByKey(context, targetTreeUri)
                }
                _state.update {
                    it.copy(
                        totalDiscoveredCbz = walked.size,
                        scannedProgressCount = 0,
                    )
                }
                if (jobId != null) {
                    processCenter?.updateProgress(
                        jobId = jobId,
                        totalItems = walked.size,
                        currentStage = "Inspecting CBZ archives",
                    )
                }

                if (walked.isEmpty()) {
                    if (jobId != null) {
                        processCenter?.finishWorkflowStep(jobId, "scan")
                        processCenter?.finishWorkflowStep(
                            jobId,
                            "select",
                            com.example.process.ProcessWorkflowStepStatus.SKIPPED,
                            "No CBZ files found",
                        )
                        processCenter?.finishWorkflowStep(jobId, "reformat", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                        processCenter?.finishWorkflowStep(jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                        processCenter?.completeJob(
                            jobId = jobId,
                            finalStatus = com.example.process.ProcessJobStatus.COMPLETED,
                            completedItems = 0,
                            totalItems = 0,
                            summaryMessage = "Re-Formatted scan complete: no CBZ files found",
                        )
                    }
                    _state.update {
                        it.copy(
                            stage = CbzReformatStage.REPORT,
                            processJobId = null,
                            isSheetOpen = false,
                        )
                    }
                    onNotify("Re-Formatted found no CBZ files to organize.")
                    return@launch
                }

                val inputs = mutableListOf<CbzReformatPlanInput>()
                val safById = HashMap<String, SafRecursiveCbzEntry>(walked.size)
                withContext(Dispatchers.IO) {
                    for ((idx, entry) in walked.withIndex()) {
                        coroutineContext.ensureActive()
                        val (comicInfo, pageCount) = readComicInfoAndPageCount(entry.documentUri)
                        val id = entry.documentUri.toString()
                        safById[id] = entry
                        inputs.add(
                            CbzReformatPlanInput(
                                id = id,
                                relativePath = entry.relativePath,
                                fileName = entry.fileName,
                                parentFolderName = entry.parentFolderName,
                                comicInfo = comicInfo,
                                pageCount = pageCount,
                            ),
                        )
                        if ((idx + 1) % 3 == 0 || idx + 1 == walked.size) {
                            _state.update { it.copy(scannedProgressCount = idx + 1) }
                            if (jobId != null) {
                                processCenter?.updateProgress(
                                    jobId = jobId,
                                    completedItems = idx + 1,
                                    totalItems = walked.size,
                                    currentStage = "Analyzing CBZ metadata",
                                    currentFile = entry.relativePath,
                                )
                            }
                        }
                    }
                }

                val planned = MangaMetadataUtils.planCbzReformat(
                    inputs = inputs,
                    existingRootSubfoldersByKey = existingSubfolders,
                )
                val previewEntries = planned.mapNotNull { plan ->
                    val saf = safById[plan.input.id] ?: return@mapNotNull null
                    CbzReformatPreviewEntry(
                        id = plan.input.id,
                        safEntry = saf,
                        plan = plan,
                        selected = true,
                    )
                }
                val readyState = _state.value.copy(
                    stage = CbzReformatStage.PREVIEW,
                    isSheetOpen = false,
                    previewItems = previewEntries,
                )
                _state.value = readyState

                if (jobId != null) {
                    val checkpoint = buildCheckpoint(readyState)
                    val parked = processCenter?.waitForUser(
                        jobId = jobId,
                        completedStepKey = "scan",
                        waitingStepKey = "select",
                        stageLabel = "Review ${
                            previewEntries.size
                        } planned CBZ changes in Process Center",
                        checkpointJson = checkpoint,
                    ) ?: false
                    if (!parked) error("Could not save the Re-Formatted review checkpoint")
                    registerWorkflowCallbacks(jobId)
                } else {
                    _state.update { it.copy(isSheetOpen = true) }
                }
            } catch (e: CancellationException) {
                if (jobId != null) {
                    processCenter?.finishWorkflowStep(
                        jobId,
                        "scan",
                        com.example.process.ProcessWorkflowStepStatus.SKIPPED,
                        "Scan cancelled",
                    )
                    processCenter?.finishWorkflowStep(jobId, "select", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(jobId, "reformat", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.completeJob(
                        jobId = jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        summaryMessage = "Re-Formatted scan cancelled",
                    )
                }
                _state.update { it.copy(stage = CbzReformatStage.REPORT, processJobId = null, isSheetOpen = false) }
                throw e
            } catch (e: Throwable) {
                if (jobId != null) {
                    processCenter?.finishWorkflowStep(
                        jobId,
                        "scan",
                        com.example.process.ProcessWorkflowStepStatus.FAILED,
                        e.message ?: "Scan failed",
                    )
                    processCenter?.finishWorkflowStep(jobId, "select", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(jobId, "reformat", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.completeJob(
                        jobId = jobId,
                        finalStatus = com.example.process.ProcessJobStatus.FAILED,
                        summaryMessage = "Re-Formatted scan failed: ${e.message}",
                        errorMessage = e.message.orEmpty(),
                    )
                }
                _state.update { it.copy(stage = CbzReformatStage.REPORT, processJobId = null, isSheetOpen = false) }
                onNotify("Re-Formatted scan failed: ${e.message ?: "Unknown error"}")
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
        persistReviewCheckpoint()
    }

    fun setAllSelected(selectAll: Boolean) {
        _state.update { cur ->
            cur.copy(
                previewItems = cur.previewItems.map { it.copy(selected = selectAll) },
            )
        }
        persistReviewCheckpoint()
    }

    fun requestSecondConfirmation() {
        if (_state.value.selectedCount == 0) return
        _state.update { it.copy(showSecondConfirmDialog = true) }
    }

    fun dismissSecondConfirmation() {
        _state.update { it.copy(showSecondConfirmDialog = false) }
    }

    fun requestStopAfterCurrentFile() {
        stopAfterCurrentFlag = true
        _state.update { it.copy(stopAfterCurrentRequested = true) }
    }

    fun confirmAndStartReformat() {
        val initial = _state.value
        if (initial.stage != CbzReformatStage.PREVIEW || initial.processJobId.isNullOrBlank()) return
        val jobId = initial.processJobId ?: return
        val outputUriString = initial.targetFolderUri
        if (!SafLibrarySaver.hasValidTreePermission(context, outputUriString)) {
            _state.update { it.copy(showSecondConfirmDialog = false) }
            onRequestOutputFolderPicker()
            return
        }

        scope.launch {
            val selectedItems = reviewCheckpointMutex.withLock {
                val latest = _state.value
                if (latest.processJobId != jobId || latest.stage != CbzReformatStage.PREVIEW) {
                    return@withLock null
                }
                val selected = latest.previewItems.filter { it.selected }
                if (selected.isEmpty()) return@withLock null
                stopAfterCurrentFlag = false
                val checkpoint = buildCheckpoint(latest)
                processCenter?.updateProgress(
                    jobId = jobId,
                    currentStage = "Review confirmed; preparing Re-Formatted",
                    checkpointJson = checkpoint,
                )
                processCenter?.updateWorkflowStep(
                    jobId = jobId,
                    stepKey = "select",
                    status = com.example.process.ProcessWorkflowStepStatus.WAITING_FOR_USER,
                    description = "Review the planned CBZ changes and confirm Re-Formatted",
                    checkpointJson = checkpoint,
                )
                val locks = selected.map { it.safEntry.documentUri.toString() }.toSet() + outputUriString
                val resumed = processCenter?.resumeWorkflowStep(
                    jobId = jobId,
                    stepKey = "reformat",
                    stageLabel = "Reformatting selected CBZ files",
                    resourceKeys = locks,
                    lockMode = com.example.process.JobLockMode.WRITE,
                    supportsPause = true,
                    isDestructive = true,
                ) ?: false
                if (!resumed) return@withLock null
                processCenter?.registerCancelCallback(jobId) { requestStopAfterCurrentFile() }
                selected
            }
            if (selectedItems == null) {
                _state.update { it.copy(showSecondConfirmDialog = false) }
                onNotify("Cannot continue Re-Formatted. Check the Process Center job and selected files.")
                return@launch
            }

            _state.update {
                it.copy(
                    isSheetOpen = false,
                    showSecondConfirmDialog = false,
                    stage = CbzReformatStage.PROGRESS,
                    processedCount = 0,
                    totalSelectedCount = selectedItems.size,
                    currentFileLabel = selectedItems.first().plan.input.relativePath,
                    stopAfterCurrentRequested = false,
                    wasStoppedEarly = false,
                    movedEntries = emptyList(),
                    skippedEntries = emptyList(),
                    failedEntries = emptyList(),
                    emptyFoldersDeletedCount = 0,
                )
            }
            workerJob?.cancel()
            workerJob = scope.launch {
            val workRoot = File(
                context.cacheDir,
                "cbz_reformat_work/${System.currentTimeMillis()}",
            ).apply { mkdirs() }

            val moved = mutableListOf<CbzReformatMovedEntry>()
            val skipped = mutableListOf<QuickConverterOutcomeEntry>()
            val failed = mutableListOf<QuickConverterOutcomeEntry>()
            // Map of folder Uri -> depth in tree (only ancestors of files actually moved away)
            val touchedFoldersByDepth = linkedMapOf<Uri, Int>()
            var stoppedEarly = false
            val pcJob = jobId?.let { activeId ->
                processCenter?.uiState?.value?.jobs?.firstOrNull { it.jobId == activeId }
            }

            try {
                for ((idx, entry) in selectedItems.withIndex()) {
                    pcJob?.let { processCenter?.awaitIfPaused(it.jobId) }
                    if (stopAfterCurrentFlag || (pcJob != null && processCenter?.isCancelRequested(pcJob.jobId) == true)) {
                        stoppedEarly = true
                        for (remIdx in idx until selectedItems.size) {
                            val rem = selectedItems[remIdx]
                            skipped.add(
                                QuickConverterOutcomeEntry(
                                    sourcePath = rem.plan.input.relativePath,
                                    targetPath = rem.plan.targetRelativePath,
                                    reason = context.getString(R.string.cbz_reformat_reason_stopped),
                                ),
                            )
                        }
                        break
                    }

                    coroutineContext.ensureActive()
                    _state.update {
                        it.copy(
                            processedCount = idx,
                            currentFileLabel = entry.plan.input.relativePath,
                        )
                    }
                    pcJob?.let {
                        processCenter?.updateProgress(
                            jobId = it.jobId,
                            completedItems = moved.size,
                            failedItems = failed.size,
                            skippedItems = skipped.size,
                            totalItems = selectedItems.size,
                            currentStage = "Reformatting",
                            currentFile = entry.plan.input.relativePath,
                        )
                    }

                    val itemWorkDir = File(workRoot, "item_$idx").apply { mkdirs() }
                    val saf = entry.safEntry
                    val plan = entry.plan

                    try {
                        val saveResult: SafSaveResult = if (plan.isMoveToOtherUnmodified) {
                            val tempRaw = File(itemWorkDir, "raw_copy.cbz")
                            withContext(Dispatchers.IO) {
                                copySafDocToTempFile(saf.documentUri, tempRaw)
                            }
                            SafLibrarySaver.copyRawCbzNoOverwriteAndVerify(
                                context = context,
                                oldDocumentUri = saf.documentUri,
                                tempRawFile = tempRaw,
                                outputTreeUriString = outputUriString,
                                targetFolderName = plan.targetSeriesFolder,
                                targetFileName = plan.targetFileName,
                            )
                        } else {
                            val extracted = withContext(Dispatchers.IO) {
                                CbzLibraryScanner.extractCbzForEdit(
                                    context = context,
                                    chapterUri = saf.documentUri,
                                    workDir = itemWorkDir,
                                )
                            }
                            val targetMeta = (plan.updatedMetadata ?: ComicInfoMetadata(
                                series = plan.targetSeriesFolder,
                                number = "",
                            )).copy(pageCount = extracted.pages.size)

                            val tempCbz = File(itemWorkDir, "rebuilt.cbz")
                            val built = withContext(Dispatchers.IO) {
                                CbzBuilder.buildAndVerify(
                                    pages = extracted.pages,
                                    metadata = targetMeta,
                                    tempFile = tempCbz,
                                    minimalQuickConverterXml = false,
                                )
                            }
                            val oldSeriesFolder = plan.input.relativePath.substringBeforeLast('/', "")
                            val isSamePath = plan.targetRelativePath == plan.input.relativePath
                            SafLibrarySaver.moveOrReplaceCbzNoOverwrite(
                                context = context,
                                tempCbzFile = built.tempFile,
                                backupOldFile = extracted.backupCbzFile,
                                oldDocumentUri = saf.documentUri,
                                oldRelativePath = plan.input.relativePath,
                                oldSeriesFolder = oldSeriesFolder,
                                libraryTreeUriString = outputUriString,
                                newSeriesName = targetMeta.series,
                                chapterNumber = targetMeta.number.takeIf { it.isNotBlank() },
                                renameAndMove = !isSamePath,
                                expectedPageCount = extracted.pages.size,
                                overrideFileName = plan.targetFileName,
                            )
                        }

                        when (saveResult) {
                            is SafSaveResult.Success -> {
                                CbzLibraryScanner.invalidateChapterCache(context, saf.documentUri)
                                CbzLibraryScanner.invalidateChapterCache(context, saveResult.documentUri)
                                if (saveResult.displayName != plan.input.relativePath) {
                                    repository.migrateReadingProgress(
                                        oldKey = plan.input.relativePath,
                                        newKey = saveResult.displayName,
                                    )
                                }
                                if (saveResult.documentUri != saf.documentUri && saf.ancestorDirUris.isNotEmpty()) {
                                    saf.ancestorDirUris.forEachIndexed { depthIdx, dirUri ->
                                        touchedFoldersByDepth[dirUri] = depthIdx + 1
                                    }
                                }
                                moved.add(
                                    CbzReformatMovedEntry(
                                        sourcePath = plan.input.relativePath,
                                        targetPath = saveResult.displayName,
                                        sizeBytes = saveResult.verifiedSizeBytes,
                                        unmodifiedToOther = plan.isMoveToOtherUnmodified,
                                    ),
                                )
                            }

                            is SafSaveResult.AlreadyExists -> {
                                skipped.add(
                                    QuickConverterOutcomeEntry(
                                        sourcePath = plan.input.relativePath,
                                        targetPath = saveResult.relativePath,
                                        reason = context.getString(R.string.cbz_reformat_reason_conflict),
                                    ),
                                )
                            }

                            is SafSaveResult.Conflict -> {
                                skipped.add(
                                    QuickConverterOutcomeEntry(
                                        sourcePath = plan.input.relativePath,
                                        targetPath = plan.targetRelativePath,
                                        reason = context.getString(R.string.cbz_reformat_reason_conflict),
                                    ),
                                )
                            }

                            SafSaveResult.MissingPermission -> {
                                failed.add(
                                    QuickConverterOutcomeEntry(
                                        sourcePath = plan.input.relativePath,
                                        targetPath = plan.targetRelativePath,
                                        reason = context.getString(R.string.quick_converter_reason_permission),
                                    ),
                                )
                            }

                            is SafSaveResult.Error -> {
                                failed.add(
                                    QuickConverterOutcomeEntry(
                                        sourcePath = plan.input.relativePath,
                                        targetPath = plan.targetRelativePath,
                                        reason = saveResult.reason,
                                    ),
                                )
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed.add(
                            QuickConverterOutcomeEntry(
                                sourcePath = plan.input.relativePath,
                                targetPath = plan.targetRelativePath,
                                reason = e.message ?: "Error",
                            ),
                        )
                    } finally {
                        itemWorkDir.deleteRecursively()
                    }

                    _state.update {
                        it.copy(
                            processedCount = idx + 1,
                            movedEntries = moved.toList(),
                            skippedEntries = skipped.toList(),
                            failedEntries = failed.toList(),
                        )
                    }
                }

                val rootTreeUri = Uri.parse(outputUriString)
                var deletedEmptyCount = 0
                if (touchedFoldersByDepth.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        val sortedDeepestFirst = touchedFoldersByDepth.entries
                            .sortedByDescending { it.value }
                            .map { it.key }
                        for (folderUri in sortedDeepestFirst) {
                            if (SafLibrarySaver.deleteSafFolderIfEmpty(context, rootTreeUri, folderUri)) {
                                deletedEmptyCount++
                            }
                        }
                    }
                }

                _state.update {
                    it.copy(
                        stage = CbzReformatStage.REPORT,
                        processJobId = null,
                        isSheetOpen = false,
                        currentFileLabel = "",
                        stopAfterCurrentRequested = false,
                        wasStoppedEarly = stoppedEarly,
                        movedEntries = moved.toList(),
                        skippedEntries = skipped.toList(),
                        failedEntries = failed.toList(),
                        emptyFoldersDeletedCount = deletedEmptyCount,
                    )
                }
                pcJob?.let {
                    processCenter?.finishWorkflowStep(it.jobId, "reformat")
                    processCenter?.updateWorkflowStep(
                        jobId = it.jobId,
                        stepKey = "report",
                        status = com.example.process.ProcessWorkflowStepStatus.CURRENT,
                    )
                    processCenter?.finishWorkflowStep(it.jobId, "report")
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = when {
                            stoppedEarly -> com.example.process.ProcessJobStatus.CANCELLED
                            failed.isNotEmpty() -> com.example.process.ProcessJobStatus.COMPLETED_WITH_WARNINGS
                            else -> com.example.process.ProcessJobStatus.COMPLETED
                        },
                        completedItems = moved.size,
                        totalItems = selectedItems.size,
                        failedItems = failed.size,
                        skippedItems = skipped.size,
                        summaryMessage = "Re-Formatted: ${moved.size} moved, ${skipped.size} skipped, ${failed.size} failed",
                    )
                }
            } catch (e: CancellationException) {
                pcJob?.let {
                    processCenter?.finishWorkflowStep(
                        it.jobId,
                        "reformat",
                        com.example.process.ProcessWorkflowStepStatus.SKIPPED,
                        "Reformat cancelled",
                    )
                    processCenter?.finishWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        completedItems = moved.size,
                        totalItems = selectedItems.size,
                        failedItems = failed.size,
                        skippedItems = skipped.size,
                        summaryMessage = "CBZ Re-Formatted cancelled",
                    )
                }
                _state.update {
                    it.copy(
                        stage = CbzReformatStage.REPORT,
                        processJobId = null,
                        isSheetOpen = false,
                        currentFileLabel = "",
                    )
                }
                throw e
            } catch (e: Throwable) {
                pcJob?.let {
                    processCenter?.finishWorkflowStep(
                        it.jobId,
                        "reformat",
                        com.example.process.ProcessWorkflowStepStatus.FAILED,
                        e.message ?: "Re-Formatted failed",
                    )
                    processCenter?.finishWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.FAILED,
                        completedItems = moved.size,
                        totalItems = selectedItems.size,
                        failedItems = failed.size + 1,
                        skippedItems = skipped.size,
                        summaryMessage = "Re-Formatted failed: ${e.message}",
                        errorMessage = e.message.orEmpty(),
                    )
                }
                _state.update {
                    it.copy(
                        stage = CbzReformatStage.REPORT,
                        processJobId = null,
                        isSheetOpen = false,
                        currentFileLabel = "",
                        failedEntries = failed.toList() + QuickConverterOutcomeEntry(
                            sourcePath = "",
                            targetPath = "",
                            reason = e.message ?: "Re-Formatted failed",
                        ),
                    )
                }
                onNotify("Re-Formatted failed: ${e.message ?: "Unknown error"}")
                onReformatCompleted()
                return@launch
            } finally {
                workRoot.deleteRecursively()
            }

            onReformatCompleted()
            onNotify(
                context.getString(
                    R.string.cbz_reformat_summary_toast,
                    moved.size,
                    skipped.size,
                    failed.size,
                ),
            )
        }
        }
    }

    fun cleanupAllTemp() {
        scanJob?.cancel()
        workerJob?.cancel()
        File(context.cacheDir, "cbz_reformat_work").deleteRecursively()
    }

    private fun readComicInfoAndPageCount(docUri: Uri): Pair<ComicInfoMetadata?, Int> {
        var meta: ComicInfoMetadata? = null
        var imageCount = 0
        try {
            context.contentResolver.openInputStream(docUri)?.use { rawIn ->
                ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                    val headerBuf = ByteArray(128)
                    while (true) {
                        val entry = zipIn.nextEntry ?: break
                        val name = entry.name
                        if (!ZipSafety.isSafeEntryPath(name) || entry.isDirectory) {
                            zipIn.closeEntry()
                            continue
                        }
                        if (name.equals("ComicInfo.xml", ignoreCase = true)) {
                            meta = ComicInfoXmlBuilder.parseXml(zipIn.readBytes())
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
                        var totalRead = 0
                        while (totalRead < headerBuf.size) {
                            val n = zipIn.read(headerBuf, totalRead, headerBuf.size - totalRead)
                            if (n <= 0) break
                            totalRead += n
                        }
                        if (totalRead > 0 &&
                            ImageInspector.detectType(headerBuf.copyOf(totalRead)).isValidImage
                        ) {
                            imageCount++
                        }
                        zipIn.closeEntry()
                    }
                }
            }
        } catch (_: Exception) {
        }
        return meta to imageCount
    }

    private fun copySafDocToTempFile(docUri: Uri, destFile: File) {
        destFile.parentFile?.mkdirs()
        context.contentResolver.openInputStream(docUri)?.use { rawIn ->
            BufferedOutputStream(FileOutputStream(destFile)).use { out ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = rawIn.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                out.flush()
            }
        } ?: throw IllegalStateException("Cannot read CBZ file")
    }
}
