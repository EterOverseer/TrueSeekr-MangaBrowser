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
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext

enum class ReFixStage {
    SCANNING,
    READY,
    PROCESSING,
    REPORT,
}

enum class ReFixFolderStatus {
    SUCCEEDED_VERIFIED,
    FAILED,
}

data class ExcluderTopFolder(
    val id: String,
    val folderDocUri: Uri,
    val folderName: String,
    val descendantFileCount: Int,
    val isVirtualRootFiles: Boolean = false,
    val seriesGroupName: String = "",
)

data class ReFixFolderResult(
    val folderId: String,
    val folderName: String,
    val status: ReFixFolderStatus,
    val outputPath: String = "",
    val imagesRecoveredCount: Int = 0,
    val pdfPagesConvertedCount: Int = 0,
    val unreadableFilesCount: Int = 0,
    val supportedFilesCount: Int = 0,
    val unsupportedFilesCount: Int = 0,
    val corruptedFilesCount: Int = 0,
    val hasZeroReadableMedia: Boolean = false,
    val failureReason: String = "",
    val sourceDeleted: Boolean = false,
    val diagnosticsSummary: String = "",
    val archivesInspectedCount: Int = 0,
    val directoriesInspectedCount: Int = 0,
    val maxDepthReached: Int = 0,
)

data class ReFixUiState(
    val isSheetOpen: Boolean = false,
    val stage: ReFixStage = ReFixStage.SCANNING,
    val processJobId: String? = null,
    val excluderTreeUri: String = "",
    val outputTreeUri: String = "",
    val excluderDisplay: String = "",
    val outputDisplay: String = "",
    val isExcluderReady: Boolean = false,
    val isConverterPathReady: Boolean = false,
    val discoveredFolders: List<ExcluderTopFolder> = emptyList(),
    val deleteSucceededSourcesChecked: Boolean = false,
    val processedFoldersCount: Int = 0,
    val totalFoldersToProcess: Int = 0,
    val currentFolderName: String = "",
    val results: List<ReFixFolderResult> = emptyList(),
    val totalFoldersScanned: Int = 0,
    val succeededCount: Int = 0,
    val failedCount: Int = 0,
    val unreadableFilesCount: Int = 0,
    val supportedFilesCount: Int = 0,
    val unsupportedFilesCount: Int = 0,
    val corruptedFilesCount: Int = 0,
    val imagesRecoveredCount: Int = 0,
    val pdfPagesConvertedCount: Int = 0,
    val deletedSourceFoldersCount: Int = 0,
    val wasCancelled: Boolean = false,
    val scanDiagnosticsSummary: String = "",
    val currentArchiveName: String = "",
    val currentRecursionDepth: Int = 0,
    val scanLimits: RecursiveScanLimits = RecursiveScanLimits(),
) {
    val isJobActiveInBackground: Boolean
        get() = (stage == ReFixStage.SCANNING ||
            stage == ReFixStage.READY ||
            stage == ReFixStage.PROCESSING) &&
            !processJobId.isNullOrBlank()

    val hasDeletableSucceededSources: Boolean
        get() = results.any {
            it.status == ReFixFolderStatus.SUCCEEDED_VERIFIED && !it.sourceDeleted && it.folderId != "root_files"
        }
}

class ReFixCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val onNotify: (String) -> Unit,
    private val onCompleted: () -> Unit,
    private val processCenter: com.example.process.GlobalProcessCenter? = null,
) {
    private val _state = MutableStateFlow(ReFixUiState())
    val state: StateFlow<ReFixUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var workerJob: Job? = null

    @Volatile
    private var cancelRequested = false

    fun openOrReopen() {
        val cur = _state.value
        if (cur.isJobActiveInBackground) {
            _state.update { it.copy(isSheetOpen = true) }
            return
        }
        if (restoreWaitingWorkflow(isSheetOpen = true)) return
        if (MangaBackgroundWorkCoordinator.isAnyJobRunning()) {
            onNotify(context.getString(R.string.qc_duplicate_job_running))
            return
        }
        scanJob?.cancel()
        scope.launch {
            val settings = repository.settings.first()
            val health = DirectoryHealthChecker.evaluate(context, settings)
            if (!health.isExcluderReady) {
                onNotify(context.getString(R.string.excluder_manga_required_notice))
                return@launch
            }
            if (!health.isConverterPathReady) {
                onNotify(context.getString(R.string.cbz_reformat_pick_folder_prompt))
                return@launch
            }
            startScanningExcluder(
                excluderUri = settings.excluderMangaUri.trim(),
                converterUri = settings.converterOutputUri.trim(),
                scanLimits = RecursiveScanLimits.decode(settings.refixScanLimitsEncoded),
            )
        }
    }

    fun reopenSheet() {
        _state.update { it.copy(isSheetOpen = true) }
    }

    fun restoreWaitingWorkflowOnStartup() {
        restoreWaitingWorkflow(isSheetOpen = false)
    }

    private fun restoreWaitingWorkflow(isSheetOpen: Boolean): Boolean {
        val waitingJob = processCenter?.uiState?.value?.jobs
            ?.firstOrNull { job ->
                job.type == com.example.process.ProcessJobType.RE_FIX &&
                    job.status == com.example.process.ProcessJobStatus.WAITING_FOR_USER &&
                    runCatching { JSONObject(job.checkpointJson).optString("kind") == "refix" }.getOrDefault(false)
            } ?: return false
        return try {
            val checkpoint = JSONObject(waitingJob.checkpointJson)
            val foldersJson = checkpoint.getJSONArray("folders")
            val folders = buildList {
                for (index in 0 until foldersJson.length()) {
                    val item = foldersJson.getJSONObject(index)
                    val docUri = item.optString("documentUri")
                    if (docUri.isBlank()) continue
                    add(
                        ExcluderTopFolder(
                            id = item.optString("id"),
                            folderDocUri = Uri.parse(docUri),
                            folderName = item.optString("folderName"),
                            descendantFileCount = item.optInt("descendantFileCount"),
                            isVirtualRootFiles = item.optBoolean("isVirtualRootFiles"),
                            seriesGroupName = item.optString("seriesGroupName"),
                        ),
                    )
                }
            }
            if (folders.isEmpty()) return false
            _state.value = ReFixUiState(
                isSheetOpen = isSheetOpen,
                stage = ReFixStage.READY,
                processJobId = waitingJob.jobId,
                excluderTreeUri = checkpoint.optString("excluderUri"),
                outputTreeUri = checkpoint.optString("outputUri"),
                excluderDisplay = checkpoint.optString("excluderDisplay"),
                outputDisplay = checkpoint.optString("outputDisplay"),
                isExcluderReady = true,
                isConverterPathReady = true,
                discoveredFolders = folders,
                deleteSucceededSourcesChecked = checkpoint.optBoolean("deleteSucceededSourcesChecked"),
                totalFoldersScanned = folders.size,
                scanLimits = RecursiveScanLimits.decode(checkpoint.optString("scanLimitsEncoded")),
            )
            processCenter.registerWorkflowContinueHandler(waitingJob.jobId) {
                _state.update { it.copy(isSheetOpen = true) }
            }
            processCenter.registerCancelCallback(waitingJob.jobId) {
                _state.update { it.copy(processJobId = null, isSheetOpen = false) }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun buildWorkflowCheckpoint(
        excluderUri: String,
        outputUri: String,
        excluderDisplay: String,
        outputDisplay: String,
        folders: List<ExcluderTopFolder>,
        deleteSucceededSourcesChecked: Boolean,
        scanLimits: RecursiveScanLimits,
    ): String = JSONObject().apply {
        put("kind", "refix")
        put("version", 1)
        put("excluderUri", excluderUri)
        put("outputUri", outputUri)
        put("excluderDisplay", excluderDisplay)
        put("outputDisplay", outputDisplay)
        put("deleteSucceededSourcesChecked", deleteSucceededSourcesChecked)
        put("scanLimitsEncoded", RecursiveScanLimits.encode(scanLimits))
        put("folders", JSONArray().apply {
            folders.forEach { folder ->
                put(
                    JSONObject().apply {
                        put("id", folder.id)
                        put("documentUri", folder.folderDocUri.toString())
                        put("folderName", folder.folderName)
                        put("descendantFileCount", folder.descendantFileCount)
                        put("isVirtualRootFiles", folder.isVirtualRootFiles)
                        put("seriesGroupName", folder.seriesGroupName)
                    },
                )
            }
        })
    }.toString()

    fun closeOrMinimizeSheet() {
        val cur = _state.value
        if (cur.isJobActiveInBackground) {
            _state.update { it.copy(isSheetOpen = false) }
        } else {
            scanJob?.cancel()
            _state.value = ReFixUiState(isSheetOpen = false)
        }
    }

    fun setDeleteSucceededSourcesChecked(checked: Boolean) {
        _state.update { it.copy(deleteSucceededSourcesChecked = checked) }
        val snapshot = _state.value
        val jobId = snapshot.processJobId ?: return
        scope.launch {
            val checkpoint = buildWorkflowCheckpoint(
                excluderUri = snapshot.excluderTreeUri,
                outputUri = snapshot.outputTreeUri,
                excluderDisplay = snapshot.excluderDisplay,
                outputDisplay = snapshot.outputDisplay,
                folders = snapshot.discoveredFolders,
                deleteSucceededSourcesChecked = checked,
                scanLimits = snapshot.scanLimits,
            )
            processCenter?.updateProgress(
                jobId = jobId,
                currentStage = "Review discovered folders",
                checkpointJson = checkpoint,
            )
            processCenter?.updateWorkflowStep(
                jobId = jobId,
                stepKey = "select",
                status = com.example.process.ProcessWorkflowStepStatus.WAITING_FOR_USER,
                description = "Review folders and confirm source cleanup preference",
                checkpointJson = checkpoint,
            )
        }
    }

    fun cancelProcessing() {
        cancelRequested = true
        MangaBackgroundWorkCoordinator.requestCancel()
    }

    fun updateScanLimits(limits: RecursiveScanLimits) {
        val sanitized = limits.sanitized()
        _state.update { it.copy(scanLimits = sanitized) }
        scope.launch {
            repository.setRefixScanLimitsEncoded(RecursiveScanLimits.encode(sanitized))
            val snapshot = _state.value
            val jobId = snapshot.processJobId ?: return@launch
            val checkpoint = buildWorkflowCheckpoint(
                excluderUri = snapshot.excluderTreeUri,
                outputUri = snapshot.outputTreeUri,
                excluderDisplay = snapshot.excluderDisplay,
                outputDisplay = snapshot.outputDisplay,
                folders = snapshot.discoveredFolders,
                deleteSucceededSourcesChecked = snapshot.deleteSucceededSourcesChecked,
                scanLimits = snapshot.scanLimits,
            )
            processCenter?.updateProgress(
                jobId = jobId,
                currentStage = "Review recovered folders and archive size limit",
                checkpointJson = checkpoint,
            )
            processCenter?.updateWorkflowStep(
                jobId = jobId,
                stepKey = "select",
                status = com.example.process.ProcessWorkflowStepStatus.WAITING_FOR_USER,
                description = "Review folders, archive size limit, and source cleanup preference",
                checkpointJson = checkpoint,
            )
        }
    }

    private fun startScanningExcluder(
        excluderUri: String,
        converterUri: String,
        scanLimits: RecursiveScanLimits,
    ) {
        val excluderDisplay = SafLibrarySaver.formatTreeDisplayName(context, excluderUri)
        val outputDisplay = SafLibrarySaver.formatTreeDisplayName(context, converterUri)
        _state.value = ReFixUiState(
            isSheetOpen = true,
            stage = ReFixStage.SCANNING,
            excluderTreeUri = excluderUri,
            outputTreeUri = converterUri,
            excluderDisplay = excluderDisplay,
            outputDisplay = outputDisplay,
            isExcluderReady = true,
            isConverterPathReady = true,
            deleteSucceededSourcesChecked = false,
            scanLimits = scanLimits.sanitized(),
        )

        scanJob = scope.launch {
            val scanPcJob = processCenter?.startJobOrNull(
                com.example.process.JobSubmissionRequest(
                    type = com.example.process.ProcessJobType.RE_FIX,
                    displayName = "Re-Fix",
                    sourceLocation = excluderDisplay,
                    destinationLocation = outputDisplay,
                    totalItems = 0,
                    supportsPause = false,
                    isDestructive = false,
                    dedupeKey = "refix_workflow_${excluderUri.hashCode()}",
                    resourceKeys = setOf(excluderUri),
                    lockMode = com.example.process.JobLockMode.READ,
                    priority = com.example.process.JobPriority.NORMAL,
                    onCancelRequested = { scanJob?.cancel() },
                ),
            )
            if (processCenter != null && scanPcJob == null) {
                _state.update {
                    it.copy(
                        stage = ReFixStage.READY,
                        processJobId = null,
                        scanDiagnosticsSummary = "Process Center could not start the Re-Fix scan. Please retry.",
                    )
                }
                onNotify("Process Center could not start the Re-Fix scan. Please retry.")
                return@launch
            }
            scanPcJob?.let { job ->
                processCenter?.defineWorkflow(
                    jobId = job.jobId,
                    steps = listOf(
                        com.example.process.ProcessWorkflowStepSpec("scan", "Scan Excluder"),
                        com.example.process.ProcessWorkflowStepSpec("select", "Review recovered folders", requiresUserAction = true),
                        com.example.process.ProcessWorkflowStepSpec("repair", "Repair and rebuild CBZ"),
                        com.example.process.ProcessWorkflowStepSpec("verify", "Verify output CBZ"),
                        com.example.process.ProcessWorkflowStepSpec("report", "Recovery report"),
                    ),
                )
            }
            _state.update { it.copy(processJobId = scanPcJob?.jobId) }
            try {
                val folders = discoverTopLevelExcluderFolders(excluderUri)
                scanPcJob?.let {
                    processCenter?.updateProgress(
                        jobId = it.jobId,
                        completedItems = folders.size,
                        totalItems = folders.size,
                        progressPercent = 100,
                        currentStage = "Excluder scan complete",
                        currentFile = "",
                    )
                }
                if (folders.isEmpty()) {
                    scanPcJob?.let {
                        processCenter?.finishWorkflowStep(it.jobId, "scan")
                        processCenter?.finishWorkflowStep(
                            it.jobId,
                            "select",
                            com.example.process.ProcessWorkflowStepStatus.SKIPPED,
                            "No recoverable folders found",
                        )
                        processCenter?.finishWorkflowStep(it.jobId, "repair", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                        processCenter?.finishWorkflowStep(it.jobId, "verify", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                        processCenter?.finishWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                        processCenter?.completeJob(
                            jobId = it.jobId,
                            finalStatus = com.example.process.ProcessJobStatus.COMPLETED,
                            completedItems = 0,
                            totalItems = 0,
                            summaryMessage = "Re-Fix scan complete: no recoverable folders found",
                        )
                    }
                    _state.update {
                        it.copy(
                            stage = ReFixStage.READY,
                            processJobId = null,
                            discoveredFolders = emptyList(),
                            totalFoldersScanned = 0,
                        )
                    }
                } else {
                    val checkpoint = buildWorkflowCheckpoint(
                        excluderUri = excluderUri,
                        outputUri = converterUri,
                        excluderDisplay = excluderDisplay,
                        outputDisplay = outputDisplay,
                        folders = folders,
                        deleteSucceededSourcesChecked = _state.value.deleteSucceededSourcesChecked,
                        scanLimits = _state.value.scanLimits,
                    )
                    val parked = scanPcJob?.let {
                        processCenter?.waitForUser(
                            jobId = it.jobId,
                            completedStepKey = "scan",
                            waitingStepKey = "select",
                            stageLabel = "Review discovered folders and confirm Re-Fix",
                            checkpointJson = checkpoint,
                        )
                    } ?: false
                    if (scanPcJob != null && !parked) {
                        error("Could not persist Re-Fix review checkpoint")
                    }
                    scanPcJob?.let { job ->
                        processCenter?.registerWorkflowContinueHandler(job.jobId) {
                            _state.update { current -> current.copy(isSheetOpen = true) }
                        }
                        processCenter?.registerCancelCallback(job.jobId) {
                            _state.update { current -> current.copy(processJobId = null, isSheetOpen = false) }
                        }
                    }
                    _state.update {
                        it.copy(
                            stage = ReFixStage.READY,
                            processJobId = scanPcJob?.jobId,
                            discoveredFolders = folders,
                            totalFoldersScanned = folders.size,
                        )
                    }
                }
            } catch (e: CancellationException) {
                scanPcJob?.let {
                    processCenter?.finishWorkflowStep(
                        it.jobId,
                        "scan",
                        com.example.process.ProcessWorkflowStepStatus.SKIPPED,
                        description = "Scan cancelled",
                    )
                    processCenter?.finishWorkflowStep(it.jobId, "select", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "repair", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "verify", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        summaryMessage = "Re-Fix scan cancelled",
                    )
                }
                throw e
            } catch (e: Throwable) {
                scanPcJob?.let {
                    processCenter?.finishWorkflowStep(
                        it.jobId,
                        "scan",
                        com.example.process.ProcessWorkflowStepStatus.FAILED,
                        description = e.message ?: "Re-Fix scan failed",
                    )
                    processCenter?.finishWorkflowStep(it.jobId, "select", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "repair", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "verify", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.FAILED,
                        summaryMessage = "Re-Fix scan failed: ${e.message}",
                        errorMessage = e.message.orEmpty(),
                    )
                }
                _state.update { it.copy(stage = ReFixStage.READY, processJobId = null) }
            }
        }
    }

    fun startBatchReFix() {
        val cur = _state.value
        if (cur.stage == ReFixStage.PROCESSING || cur.discoveredFolders.isEmpty()) return

        scope.launch {
            repository.setRefixScanLimitsEncoded(RecursiveScanLimits.encode(cur.scanLimits))
            val settings = repository.settings.first()
            val excluderUriStr = cur.excluderTreeUri.ifBlank { settings.excluderMangaUri.trim() }
            val outputUriStr = cur.outputTreeUri.ifBlank { settings.converterOutputUri.trim() }
            if (!SafLibrarySaver.hasValidTreePermission(context, excluderUriStr)) {
                onNotify(context.getString(R.string.excluder_manga_required_notice))
                return@launch
            }
            if (!SafLibrarySaver.hasValidTreePermission(context, outputUriStr)) {
                onNotify(context.getString(R.string.cbz_reformat_pick_folder_prompt))
                return@launch
            }

            val folders = cur.discoveredFolders
            val deleteAfterVerified = cur.deleteSucceededSourcesChecked
            val checkpoint = buildWorkflowCheckpoint(
                excluderUri = excluderUriStr,
                outputUri = outputUriStr,
                excluderDisplay = cur.excluderDisplay,
                outputDisplay = cur.outputDisplay,
                folders = folders,
                deleteSucceededSourcesChecked = deleteAfterVerified,
                scanLimits = cur.scanLimits,
            )
            cur.processJobId?.let { waitingJobId ->
                processCenter?.updateProgress(
                    jobId = waitingJobId,
                    currentStage = "Review confirmed; preparing repair",
                    checkpointJson = checkpoint,
                )
            }
            val jobId = MangaBackgroundWorkCoordinator.tryAcquireJob(
                context = context,
                kind = BackgroundJobKind.RE_FIX,
                title = context.getString(R.string.refix_title),
                total = folders.size,
                currentLabel = folders.firstOrNull()?.folderName.orEmpty(),
                onCancelRequested = { cancelRequested = true },
            )
            if (jobId == null) {
                onNotify(context.getString(R.string.qc_duplicate_job_running))
                return@launch
            }

            cancelRequested = false
            _state.update {
                it.copy(
                    stage = ReFixStage.PROCESSING,
                    processedFoldersCount = 0,
                    totalFoldersToProcess = folders.size,
                    currentFolderName = folders.firstOrNull()?.folderName.orEmpty(),
                    results = emptyList(),
                    succeededCount = 0,
                    failedCount = 0,
                    unreadableFilesCount = 0,
                    imagesRecoveredCount = 0,
                    pdfPagesConvertedCount = 0,
                    deletedSourceFoldersCount = 0,
                    wasCancelled = false,
                )
            }

            workerJob = scope.launch {
                val workRoot = File(
                    context.cacheDir,
                    "refix_work/${System.currentTimeMillis()}",
                ).apply { mkdirs() }

                val excluderRootTreeUri = Uri.parse(excluderUriStr)
                val allResults = mutableListOf<ReFixFolderResult>()
                var totalSucceeded = 0
                var totalFailed = 0
                var totalUnreadable = 0
                var totalSupported = 0
                var totalUnsupported = 0
                var totalCorrupted = 0
                var totalImagesRecovered = 0
                var totalPdfPagesConverted = 0
                var totalDeletedFolders = 0

                val existingPcJob = cur.processJobId?.let { waitingId ->
                    processCenter?.uiState?.value?.jobs?.firstOrNull { it.jobId == waitingId }
                }
                val pcJob: com.example.process.ProcessJobRecord? = when {
                    existingPcJob?.status == com.example.process.ProcessJobStatus.WAITING_FOR_USER -> {
                        val lockKeys = folders.map { it.folderDocUri.toString() }.toSet() +
                            setOf(excluderUriStr, outputUriStr)
                        val resumed = processCenter?.resumeWorkflowStep(
                            jobId = existingPcJob.jobId,
                            stepKey = "repair",
                            stageLabel = "Repairing and rebuilding CBZ",
                            resourceKeys = lockKeys,
                            lockMode = com.example.process.JobLockMode.WRITE,
                            supportsPause = true,
                            isDestructive = deleteAfterVerified,
                        ) == true
                        if (!resumed) {
                            MangaBackgroundWorkCoordinator.releaseJob(context, jobId)
                            onNotify("ไม่สามารถดำเนินการต่อได้ เนื่องจากมีงานอื่นล็อกไฟล์หรือโฟลเดอร์อยู่")
                            return@launch
                        }
                        processCenter?.registerCancelCallback(existingPcJob.jobId) {
                            cancelRequested = true
                        }
                        existingPcJob
                    }
                    processCenter != null -> {
                        val created = processCenter.startJobOrNull(
                            com.example.process.JobSubmissionRequest(
                                type = com.example.process.ProcessJobType.RE_FIX,
                                displayName = "Re-Fix (${folders.size} folders)",
                                sourceLocation = cur.excluderDisplay,
                                destinationLocation = cur.outputDisplay,
                                totalItems = folders.size,
                                supportsPause = true,
                                isDestructive = deleteAfterVerified,
                                dedupeKey = "refix_workflow_${excluderUriStr.hashCode()}",
                                resourceKeys = folders.map { it.folderDocUri.toString() }.toSet() +
                                    setOf(excluderUriStr, outputUriStr),
                                lockMode = com.example.process.JobLockMode.WRITE,
                                priority = com.example.process.JobPriority.HIGH,
                                onCancelRequested = { cancelRequested = true },
                            ),
                        )
                        created?.let {
                            processCenter.defineWorkflow(
                                jobId = it.jobId,
                                currentStepKey = "repair",
                                steps = listOf(
                                    com.example.process.ProcessWorkflowStepSpec("scan", "Scan Excluder"),
                                    com.example.process.ProcessWorkflowStepSpec("select", "Review recovered folders", requiresUserAction = true),
                                    com.example.process.ProcessWorkflowStepSpec("repair", "Repair and rebuild CBZ"),
                                    com.example.process.ProcessWorkflowStepSpec("verify", "Verify output CBZ"),
                                    com.example.process.ProcessWorkflowStepSpec("report", "Recovery report"),
                                ),
                            )
                        }
                        created
                    }
                    else -> null
                }
                _state.update { it.copy(processJobId = pcJob?.jobId) }
                if (processCenter != null && pcJob == null) {
                    MangaBackgroundWorkCoordinator.releaseJob(context, jobId)
                    workRoot.deleteRecursively()
                    _state.update {
                        it.copy(
                            stage = ReFixStage.READY,
                            processJobId = cur.processJobId,
                            isSheetOpen = true,
                        )
                    }
                    onNotify("Process Center ไม่สามารถเริ่มงานซ่อมได้ กรุณาลองใหม่")
                    return@launch
                }

                try {
                    for ((idx, topFolder) in folders.withIndex()) {
                        pcJob?.let { processCenter?.awaitIfPaused(it.jobId) }
                        if (cancelRequested || MangaBackgroundWorkCoordinator.isCancelRequested(jobId) ||
                            (pcJob != null && processCenter?.isCancelRequested(pcJob.jobId) == true)
                        ) {
                            cancelRequested = true
                            break
                        }
                        coroutineContext.ensureActive()

                        _state.update {
                            it.copy(
                                processedFoldersCount = idx,
                                currentFolderName = topFolder.folderName,
                            )
                        }
                        MangaBackgroundWorkCoordinator.updateProgress(
                            context = context,
                            jobId = jobId,
                            processed = idx,
                            total = folders.size,
                            currentLabel = topFolder.folderName,
                        )
                        pcJob?.let {
                            processCenter?.updateProgress(
                                jobId = it.jobId,
                                completedItems = totalSucceeded,
                                failedItems = totalFailed,
                                totalItems = folders.size,
                                currentStage = "Recovering folder",
                                currentFile = topFolder.folderName,
                            )
                        }

                        val folderWorkDir = File(workRoot, "folder_$idx").apply { mkdirs() }
                        val res = try {
                            processSingleTopFolder(
                                excluderRootTreeUri = excluderRootTreeUri,
                                topFolder = topFolder,
                                outputTreeUriStr = outputUriStr,
                                workDir = folderWorkDir,
                                deleteSourceIfVerified = deleteAfterVerified,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            ReFixFolderResult(
                                folderId = topFolder.id,
                                folderName = topFolder.folderName,
                                status = ReFixFolderStatus.FAILED,
                                failureReason = e.message ?: "Recovery error",
                            )
                        } finally {
                            folderWorkDir.deleteRecursively()
                        }

                        allResults.add(res)
                        if (res.status == ReFixFolderStatus.SUCCEEDED_VERIFIED) {
                            totalSucceeded++
                            pcJob?.let {
                                processCenter?.logEvent(
                                    jobId = it.jobId,
                                    severity = com.example.process.ProcessLogSeverity.SUCCESS,
                                    sourceRef = cur.excluderDisplay,
                                    destinationRef = res.outputPath,
                                    fileName = topFolder.folderName,
                                    description = "Re-Fix verified: ${topFolder.folderName}",
                                    result = "Recovered ${res.imagesRecoveredCount} img / ${res.pdfPagesConvertedCount} pdf",
                                )
                            }
                        } else {
                            totalFailed++
                            pcJob?.let {
                                processCenter?.logEvent(
                                    jobId = it.jobId,
                                    severity = com.example.process.ProcessLogSeverity.ERROR,
                                    sourceRef = cur.excluderDisplay,
                                    fileName = topFolder.folderName,
                                    description = "Re-Fix failed: ${topFolder.folderName}",
                                    result = res.failureReason,
                                )
                            }
                        }
                        totalUnreadable += res.unreadableFilesCount
                        totalSupported += res.supportedFilesCount
                        totalUnsupported += res.unsupportedFilesCount
                        totalCorrupted += res.corruptedFilesCount
                        totalImagesRecovered += res.imagesRecoveredCount
                        totalPdfPagesConverted += res.pdfPagesConvertedCount
                        if (res.sourceDeleted) totalDeletedFolders++

                        _state.update {
                            it.copy(
                                processedFoldersCount = idx + 1,
                                results = allResults.toList(),
                                succeededCount = totalSucceeded,
                                failedCount = totalFailed,
                                unreadableFilesCount = totalUnreadable,
                                supportedFilesCount = totalSupported,
                                unsupportedFilesCount = totalUnsupported,
                                corruptedFilesCount = totalCorrupted,
                                imagesRecoveredCount = totalImagesRecovered,
                                pdfPagesConvertedCount = totalPdfPagesConverted,
                                deletedSourceFoldersCount = totalDeletedFolders,
                            )
                        }
                    }
                    pcJob?.let {
                        val finalStatus = when {
                            cancelRequested -> com.example.process.ProcessJobStatus.CANCELLED
                            totalFailed > 0 && totalSucceeded == 0 -> com.example.process.ProcessJobStatus.FAILED
                            totalFailed > 0 -> com.example.process.ProcessJobStatus.COMPLETED_WITH_WARNINGS
                            else -> com.example.process.ProcessJobStatus.COMPLETED
                        }
                        processCenter?.finishWorkflowStep(
                            it.jobId,
                            "repair",
                            if (cancelRequested) com.example.process.ProcessWorkflowStepStatus.SKIPPED
                            else if (totalFailed > 0 && totalSucceeded == 0) com.example.process.ProcessWorkflowStepStatus.FAILED
                            else com.example.process.ProcessWorkflowStepStatus.COMPLETED,
                        )
                        processCenter?.finishWorkflowStep(
                            it.jobId,
                            "verify",
                            when {
                                cancelRequested -> com.example.process.ProcessWorkflowStepStatus.SKIPPED
                                totalFailed > 0 && totalSucceeded == 0 -> com.example.process.ProcessWorkflowStepStatus.FAILED
                                else -> com.example.process.ProcessWorkflowStepStatus.COMPLETED
                            },
                            description = "Verified $totalSucceeded output CBZ file(s); $totalFailed failed",
                        )
                        processCenter?.updateWorkflowStep(
                            it.jobId,
                            "report",
                            com.example.process.ProcessWorkflowStepStatus.CURRENT,
                        )
                        processCenter?.finishWorkflowStep(
                            it.jobId,
                            "report",
                            com.example.process.ProcessWorkflowStepStatus.COMPLETED,
                        )
                        processCenter?.completeJob(
                            jobId = it.jobId,
                            finalStatus = finalStatus,
                            completedItems = totalSucceeded,
                            totalItems = folders.size,
                            failedItems = totalFailed,
                            summaryMessage = "Re-Fix: $totalSucceeded succeeded, $totalFailed failed",
                        )
                    }
                } catch (e: CancellationException) {
                    pcJob?.let {
                        processCenter?.finishWorkflowStep(
                            it.jobId,
                            "repair",
                            com.example.process.ProcessWorkflowStepStatus.SKIPPED,
                            description = "Cancelled by user",
                        )
                        processCenter?.finishWorkflowStep(
                            it.jobId,
                            "verify",
                            com.example.process.ProcessWorkflowStepStatus.SKIPPED,
                        )
                        processCenter?.finishWorkflowStep(
                            it.jobId,
                            "report",
                            com.example.process.ProcessWorkflowStepStatus.SKIPPED,
                        )
                        processCenter?.completeJob(
                            jobId = it.jobId,
                            finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                            completedItems = totalSucceeded,
                            totalItems = folders.size,
                            failedItems = totalFailed,
                            summaryMessage = "Re-Fix cancelled",
                        )
                    }
                    throw e
                } catch (e: Throwable) {
                    pcJob?.let {
                        processCenter?.finishWorkflowStep(
                            it.jobId,
                            "repair",
                            com.example.process.ProcessWorkflowStepStatus.FAILED,
                            description = e.message ?: "Unexpected Re-Fix error",
                        )
                        processCenter?.finishWorkflowStep(
                            it.jobId,
                            "verify",
                            com.example.process.ProcessWorkflowStepStatus.SKIPPED,
                            description = "Skipped because repair failed unexpectedly",
                        )
                        processCenter?.updateWorkflowStep(
                            it.jobId,
                            "report",
                            com.example.process.ProcessWorkflowStepStatus.CURRENT,
                        )
                        processCenter?.finishWorkflowStep(
                            it.jobId,
                            "report",
                            com.example.process.ProcessWorkflowStepStatus.COMPLETED,
                            description = "Report created with an unexpected repair error",
                        )
                        processCenter?.completeJob(
                            jobId = it.jobId,
                            finalStatus = com.example.process.ProcessJobStatus.FAILED,
                            completedItems = totalSucceeded,
                            totalItems = folders.size,
                            failedItems = totalFailed + 1,
                            summaryMessage = "Re-Fix failed unexpectedly",
                            errorMessage = e.message.orEmpty(),
                        )
                    }
                    _state.update {
                        it.copy(
                            stage = ReFixStage.REPORT,
                            currentFolderName = "",
                            wasCancelled = false,
                            failedCount = totalFailed + 1,
                        )
                    }
                } finally {
                    MangaBackgroundWorkCoordinator.releaseJob(context, jobId)
                    workRoot.deleteRecursively()
                }

                _state.update {
                    it.copy(
                        stage = ReFixStage.REPORT,
                        currentFolderName = "",
                        results = allResults.toList(),
                        totalFoldersScanned = folders.size,
                        succeededCount = totalSucceeded,
                        failedCount = totalFailed,
                        unreadableFilesCount = totalUnreadable,
                        supportedFilesCount = totalSupported,
                        unsupportedFilesCount = totalUnsupported,
                        corruptedFilesCount = totalCorrupted,
                        imagesRecoveredCount = totalImagesRecovered,
                        pdfPagesConvertedCount = totalPdfPagesConverted,
                        deletedSourceFoldersCount = totalDeletedFolders,
                        wasCancelled = cancelRequested,
                    )
                }

                onCompleted()
                onNotify(
                    context.getString(
                        R.string.refix_summary_toast,
                        totalSucceeded,
                        totalFailed,
                    ),
                )
            }
        }
    }

    fun deleteSucceededSourceFoldersNow() {
        val cur = _state.value
        if (cur.stage != ReFixStage.REPORT || !cur.hasDeletableSucceededSources) return
        val folderById = cur.discoveredFolders.associateBy { it.id }

        scope.launch {
            val settings = repository.settings.first()
            val excluderUriStr = settings.excluderMangaUri.trim()
            if (!SafLibrarySaver.hasValidTreePermission(context, excluderUriStr)) {
                onNotify(context.getString(R.string.excluder_manga_required_notice))
                return@launch
            }
            val excluderRootUri = Uri.parse(excluderUriStr)
            var deletedNow = 0
            val updatedResults = cur.results.map { res ->
                if (res.status == ReFixFolderStatus.SUCCEEDED_VERIFIED && !res.sourceDeleted && res.folderId != "root_files") {
                    val topFolder = folderById[res.folderId]
                    val deleted = if (topFolder != null && !topFolder.isVirtualRootFiles) {
                        SafLibrarySaver.deleteSafFolderRecursively(
                            context = context,
                            rootTreeUri = excluderRootUri,
                            folderDocUri = topFolder.folderDocUri,
                        )
                    } else {
                        false
                    }
                    if (deleted) {
                        deletedNow++
                        res.copy(sourceDeleted = true)
                    } else {
                        res
                    }
                } else {
                    res
                }
            }
            _state.update {
                it.copy(
                    results = updatedResults,
                    deletedSourceFoldersCount = it.deletedSourceFoldersCount + deletedNow,
                )
            }
        }
    }

    private data class DiscoveredMediaFile(
        val uri: Uri,
        val name: String,
        val relativePath: String,
        val mimeType: String = "",
    )

    private data class PreparedPageEntry(
        val sortKey: String,
        val file: File,
        val extension: String,
        val sha256: String,
        val fromPdf: Boolean,
    )

    private enum class StageResultStatus {
        SUPPORTED,
        UNSUPPORTED,
        CORRUPTED,
    }

    private data class StageImageResult(
        val status: StageResultStatus,
        val entry: PreparedPageEntry? = null,
    )

    private suspend fun discoverTopLevelExcluderFolders(
        excluderUriStr: String,
    ): List<ExcluderTopFolder> = withContext(Dispatchers.IO) {
        if (!SafLibrarySaver.hasValidTreePermission(context, excluderUriStr)) {
            return@withContext emptyList()
        }
        val rootTreeUri = Uri.parse(excluderUriStr)
        val rootDocId = SafLibrarySaver.directoryDocumentId(rootTreeUri)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, rootDocId)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, rootDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val units = mutableListOf<ExcluderTopFolder>()
        var rootDirectFileCount = 0

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                if (idIdx < 0 || nameIdx < 0) continue
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                val docId = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: continue
                if (mime != DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (!name.equals("ComicInfo.xml", ignoreCase = true) &&
                        !name.endsWith(".txt", ignoreCase = true)
                    ) {
                        rootDirectFileCount++
                    }
                    continue
                }
                val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId)
                // Check if this top folder contains nested chapter subfolders with direct files.
                val expandedUnits = expandChapterFolders(
                    rootTreeUri = rootTreeUri,
                    folderDocId = docId,
                    folderDocUri = docUri,
                    topFolderName = name,
                )
                units.addAll(expandedUnits)
            }
        }

        if (rootDirectFileCount > 0) {
            units.add(
                ExcluderTopFolder(
                    id = "root_files",
                    folderDocUri = rootDocUri,
                    folderName = context.getString(R.string.refix_root_files_group),
                    descendantFileCount = rootDirectFileCount,
                    isVirtualRootFiles = true,
                    seriesGroupName = "Recovered",
                ),
            )
        }

        units.sortedWith(compareBy(NaturalSortComparator) { it.folderName })
    }

    /**
     * Separates nested chapter folders (e.g., Series/001/, Series/002/) into individual
     * CBZ recovery units instead of merging unrelated chapters into one archive.
     */
    private fun expandChapterFolders(
        rootTreeUri: Uri,
        folderDocId: String,
        folderDocUri: Uri,
        topFolderName: String,
    ): List<ExcluderTopFolder> {
        val childDirs = mutableListOf<Triple<String, Uri, String>>()
        var directMediaFiles = 0
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, folderDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                if (idIdx < 0 || nameIdx < 0) continue
                val childId = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: continue
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    val uri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, childId)
                    childDirs.add(Triple(childId, uri, name))
                } else {
                    directMediaFiles++
                }
            }
        }

        // If this folder has multiple chapter subfolders and no direct images (or each subfolder holds files),
        // expand them into separate chapter recovery units!
        if (childDirs.size >= 2 || (childDirs.size == 1 && directMediaFiles == 0)) {
            val subUnits = mutableListOf<ExcluderTopFolder>()
            val cleanSeries = MangaMetadataUtils.stripTimestampSuffixForRecovery(topFolderName)
            for ((subId, subUri, subName) in childDirs) {
                val count = countDescendantFiles(rootTreeUri, subId)
                if (count > 0) {
                    subUnits.add(
                        ExcluderTopFolder(
                            id = subId,
                            folderDocUri = subUri,
                            folderName = "$cleanSeries - $subName",
                            descendantFileCount = count,
                            isVirtualRootFiles = false,
                            seriesGroupName = cleanSeries,
                        ),
                    )
                }
            }
            if (subUnits.isNotEmpty() && directMediaFiles == 0) {
                return subUnits
            }
        }

        val totalFiles = countDescendantFiles(rootTreeUri, folderDocId)
        return listOf(
            ExcluderTopFolder(
                id = folderDocId,
                folderDocUri = folderDocUri,
                folderName = topFolderName,
                descendantFileCount = totalFiles,
                isVirtualRootFiles = false,
                seriesGroupName = "",
            ),
        )
    }

    private fun countDescendantFiles(rootTreeUri: Uri, folderDocId: String): Int {
        val visited = HashSet<String>()
        var count = 0
        fun recurse(docId: String) {
            if (!visited.add(docId)) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    if (idIdx < 0) continue
                    val childId = cursor.getString(idIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        recurse(childId)
                    } else {
                        count++
                    }
                }
            }
        }
        recurse(folderDocId)
        return count
    }

    private suspend fun processSingleTopFolder(
        excluderRootTreeUri: Uri,
        topFolder: ExcluderTopFolder,
        outputTreeUriStr: String,
        workDir: File,
        deleteSourceIfVerified: Boolean,
    ): ReFixFolderResult = withContext(Dispatchers.IO) {
        val folderDocId = DocumentsContract.getDocumentId(topFolder.folderDocUri)
        val visitedDirs = HashSet<String>()
        val discoveredFiles = mutableListOf<DiscoveredMediaFile>()
        var existingComicInfo: ComicInfoMetadata? = null

        fun walkRecursively(dirDocId: String, prefix: String) {
            if (!visitedDirs.add(dirDocId)) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                excluderRootTreeUri,
                dirDocId,
            )
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    if (idIdx < 0 || nameIdx < 0) continue
                    val childId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walkRecursively(childId, rel)
                    } else {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(
                            excluderRootTreeUri,
                            childId,
                        )
                        if (name.equals("ComicInfo.xml", ignoreCase = true) && existingComicInfo == null) {
                            try {
                                val xmlBytes = context.contentResolver.openInputStream(docUri)?.use {
                                    it.readBytes()
                                }
                                if (xmlBytes != null) {
                                    existingComicInfo = ComicInfoXmlBuilder.parseXml(xmlBytes)
                                }
                            } catch (_: Throwable) {
                            }
                        } else {
                            discoveredFiles.add(DiscoveredMediaFile(docUri, name, rel))
                        }
                    }
                }
            }
        }

        if (topFolder.isVirtualRootFiles) {
            // Only collect direct files in ExcluderManga/ root (do not recurse into subfolders already listed)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                excluderRootTreeUri,
                folderDocId,
            )
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    if (idIdx < 0 || nameIdx < 0) continue
                    val childId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(excluderRootTreeUri, childId)
                    if (!name.equals("ComicInfo.xml", ignoreCase = true)) {
                        discoveredFiles.add(DiscoveredMediaFile(docUri, name, name, mime))
                    }
                }
            }
        } else {
            walkRecursively(folderDocId, "")
        }

        val mediaDir = File(workDir, "media").apply { mkdirs() }
        val archiveStageDir = File(workDir, "archive_stage").apply { mkdirs() }
        val sortedFiles = discoveredFiles.sortedWith(compareBy(NaturalSortComparator) { it.relativePath })
        val preparedPages = mutableListOf<PreparedPageEntry>()
        val seenHashes = HashSet<String>()
        val limits = try {
            RecursiveScanLimits.decode(repository.settings.first().refixScanLimitsEncoded)
        } catch (_: Throwable) {
            _state.value.scanLimits
        }
        var imagesRecovered = 0
        var pdfPagesConverted = 0
        var unreadableCount = 0
        var supportedCount = 0
        var unsupportedCount = 0
        var corruptedCount = 0
        var archivesInspected = 0
        var dirsInspected = visitedDirs.size
        var maxDepthReached = 0
        val imagesByFormat = LinkedHashMap<String, Int>()
        val pdfErrors = mutableListOf<String>()
        val archiveErrors = mutableListOf<String>()
        val limitHitReasons = mutableListOf<String>()
        var unsupportedCompressionCount = 0
        var emptyArchivesCount = 0
        var suspiciousPathCount = 0
        var pageSeq = 0

        for ((fileIdx, fileItem) in sortedFiles.withIndex()) {
            coroutineContext.ensureActive()
            val lower = fileItem.name.lowercase(Locale.US)
            when {
                RecursiveArchiveScanner.isArchiveExtension(lower) ||
                    fileItem.mimeType.equals("application/zip", ignoreCase = true) ||
                    fileItem.mimeType.equals("application/x-cbz", ignoreCase = true) -> {
                    val tempArchive = File(workDir, "arc_$fileIdx.${if (lower.endsWith(".cbz")) "cbz" else "zip"}")
                    val copied = copySafDocToTempFile(fileItem.uri, tempArchive)
                    if (!copied) {
                        corruptedCount++
                        unreadableCount++
                        archiveErrors.add("Cannot read archive ${fileItem.relativePath}")
                    } else {
                        val subStage = File(archiveStageDir, "a_$fileIdx").apply { mkdirs() }
                        val scanRes = RecursiveArchiveScanner.scanArchiveFile(
                            archiveFile = tempArchive,
                            displayPath = fileItem.relativePath,
                            stagingDir = subStage,
                            limits = limits,
                            onProgress = { curArc, depth ->
                                _state.update {
                                    it.copy(currentArchiveName = curArc, currentRecursionDepth = depth)
                                }
                            },
                        )
                        val diag = scanRes.diagnostics
                        archivesInspected += diag.archivesInspected
                        dirsInspected += diag.directoriesInspected
                        if (diag.maxDepthReached > maxDepthReached) maxDepthReached = diag.maxDepthReached
                        unsupportedCount += diag.unsupportedFilesIgnored
                        corruptedCount += diag.corruptEntries
                        unreadableCount += diag.corruptEntries
                        unsupportedCompressionCount += diag.unsupportedCompressionEntries
                        emptyArchivesCount += diag.emptyArchives
                        suspiciousPathCount += diag.suspiciousPathEntries
                        pdfErrors.addAll(diag.pdfErrors)
                        archiveErrors.addAll(diag.archiveErrors)
                        limitHitReasons.addAll(diag.limitHitReasons)
                        diag.imagesByFormat.forEach { (k, v) ->
                            imagesByFormat[k] = (imagesByFormat[k] ?: 0) + v
                        }

                        if (existingComicInfo == null && scanRes.comicInfoXmlBytes != null) {
                            try {
                                existingComicInfo = ComicInfoXmlBuilder.parseXml(scanRes.comicInfoXmlBytes)
                            } catch (_: Throwable) {
                            }
                        }

                        for (media in scanRes.mediaEntries) {
                            coroutineContext.ensureActive()
                            pageSeq++
                            when (media.kind) {
                                DiscoveredMediaKind.PDF -> {
                                    val rendered = rasterizePdfPages(
                                        pdfFile = media.file,
                                        destDir = mediaDir,
                                        fileIdx = pageSeq,
                                        baseRelPath = media.logicalPath,
                                        seenHashes = seenHashes,
                                    )
                                    if (rendered.isEmpty()) {
                                        corruptedCount++
                                        unreadableCount++
                                        pdfErrors.add("PDF rendered 0 pages: ${media.logicalPath}")
                                    } else {
                                        supportedCount++
                                        pdfPagesConverted += rendered.size
                                        preparedPages.addAll(rendered)
                                    }
                                    media.file.delete()
                                }
                                DiscoveredMediaKind.IMAGE -> {
                                    val staged = validateAndStageLocalImage(
                                        sourceFile = media.file,
                                        pageIdx = pageSeq,
                                        relPath = media.logicalPath,
                                        destDir = mediaDir,
                                        seenHashes = seenHashes,
                                        detectedHint = media.detectedImageType,
                                    )
                                    when (staged.status) {
                                        StageResultStatus.SUPPORTED -> {
                                            supportedCount++
                                            staged.entry?.let {
                                                imagesRecovered++
                                                preparedPages.add(it)
                                            }
                                        }
                                        StageResultStatus.UNSUPPORTED -> {
                                            unsupportedCount++
                                            unreadableCount++
                                        }
                                        StageResultStatus.CORRUPTED -> {
                                            corruptedCount++
                                            unreadableCount++
                                        }
                                    }
                                }
                            }
                        }
                        subStage.deleteRecursively()
                    }
                    tempArchive.delete()
                }

                lower.endsWith(".pdf") || fileItem.mimeType.equals("application/pdf", ignoreCase = true) -> {
                    val tempPdf = File(workDir, "pdf_$fileIdx.pdf")
                    val copied = copySafDocToTempFile(fileItem.uri, tempPdf)
                    if (!copied) {
                        corruptedCount++
                        unreadableCount++
                        pdfErrors.add("Cannot read PDF ${fileItem.relativePath}")
                    } else {
                        val rendered = rasterizePdfPages(
                            pdfFile = tempPdf,
                            destDir = mediaDir,
                            fileIdx = ++pageSeq,
                            baseRelPath = fileItem.relativePath,
                            seenHashes = seenHashes,
                        )
                        if (rendered.isEmpty()) {
                            corruptedCount++
                            unreadableCount++
                            pdfErrors.add("PDF rendered 0 pages or is password-protected: ${fileItem.relativePath}")
                        } else {
                            supportedCount++
                            pdfPagesConverted += rendered.size
                            preparedPages.addAll(rendered)
                        }
                    }
                    tempPdf.delete()
                }

                ImageInspector.isSupportedImageExtension(lower) ||
                    ImageInspector.isSupportedImageMime(fileItem.mimeType) -> {
                    val staged = validateAndStageSafImage(
                        docUri = fileItem.uri,
                        fileIdx = ++pageSeq,
                        relPath = fileItem.relativePath,
                        destDir = mediaDir,
                        seenHashes = seenHashes,
                    )
                    when (staged.status) {
                        StageResultStatus.SUPPORTED -> {
                            supportedCount++
                            staged.entry?.let {
                                imagesRecovered++
                                imagesByFormat[it.extension] = (imagesByFormat[it.extension] ?: 0) + 1
                                preparedPages.add(it)
                            }
                        }
                        StageResultStatus.UNSUPPORTED -> {
                            unsupportedCount++
                            unreadableCount++
                        }
                        StageResultStatus.CORRUPTED -> {
                            corruptedCount++
                            unreadableCount++
                        }
                    }
                }

                RecursiveArchiveScanner.isIgnoredMetadataFile(fileItem.name) -> {
                    unsupportedCount++
                }

                else -> {
                    // Probe magic bytes in case extension was stripped, mislabeled, or archive renamed
                    val probeFile = File(workDir, "probe_unknown_$fileIdx.tmp")
                    val copied = copySafDocToTempFile(fileItem.uri, probeFile)
                    val header = if (copied) {
                        probeFile.inputStream().use { inp ->
                            val buf = ByteArray(128)
                            val n = inp.read(buf)
                            if (n > 0) buf.copyOf(n) else ByteArray(0)
                        }
                    } else {
                        ByteArray(0)
                    }
                    when {
                        copied && RecursiveArchiveScanner.isZipMagic(header) -> {
                            val subStage = File(archiveStageDir, "u_$fileIdx").apply { mkdirs() }
                            val scanRes = RecursiveArchiveScanner.scanArchiveFile(
                                archiveFile = probeFile,
                                displayPath = fileItem.relativePath,
                                stagingDir = subStage,
                                limits = limits,
                            )
                            archivesInspected += scanRes.diagnostics.archivesInspected
                            dirsInspected += scanRes.diagnostics.directoriesInspected
                            if (scanRes.diagnostics.maxDepthReached > maxDepthReached) {
                                maxDepthReached = scanRes.diagnostics.maxDepthReached
                            }
                            unsupportedCount += scanRes.diagnostics.unsupportedFilesIgnored
                            corruptedCount += scanRes.diagnostics.corruptEntries
                            unreadableCount += scanRes.diagnostics.corruptEntries
                            unsupportedCompressionCount += scanRes.diagnostics.unsupportedCompressionEntries
                            emptyArchivesCount += scanRes.diagnostics.emptyArchives
                            suspiciousPathCount += scanRes.diagnostics.suspiciousPathEntries
                            pdfErrors.addAll(scanRes.diagnostics.pdfErrors)
                            archiveErrors.addAll(scanRes.diagnostics.archiveErrors)
                            limitHitReasons.addAll(scanRes.diagnostics.limitHitReasons)
                            scanRes.diagnostics.imagesByFormat.forEach { (k, v) ->
                                imagesByFormat[k] = (imagesByFormat[k] ?: 0) + v
                            }
                            for (media in scanRes.mediaEntries) {
                                pageSeq++
                                if (media.kind == DiscoveredMediaKind.PDF) {
                                    val rendered = rasterizePdfPages(media.file, mediaDir, pageSeq, media.logicalPath, seenHashes)
                                    if (rendered.isNotEmpty()) {
                                        supportedCount++
                                        pdfPagesConverted += rendered.size
                                        preparedPages.addAll(rendered)
                                    } else {
                                        corruptedCount++
                                        unreadableCount++
                                    }
                                    media.file.delete()
                                } else {
                                    val staged = validateAndStageLocalImage(media.file, pageSeq, media.logicalPath, mediaDir, seenHashes, media.detectedImageType)
                                    if (staged.status == StageResultStatus.SUPPORTED && staged.entry != null) {
                                        supportedCount++
                                        imagesRecovered++
                                        preparedPages.add(staged.entry)
                                    } else if (staged.status == StageResultStatus.CORRUPTED) {
                                        corruptedCount++
                                        unreadableCount++
                                    } else {
                                        unsupportedCount++
                                    }
                                }
                            }
                            subStage.deleteRecursively()
                        }
                        copied && RecursiveArchiveScanner.isPdfMagic(header) -> {
                            val rendered = rasterizePdfPages(probeFile, mediaDir, ++pageSeq, fileItem.relativePath, seenHashes)
                            if (rendered.isNotEmpty()) {
                                supportedCount++
                                pdfPagesConverted += rendered.size
                                preparedPages.addAll(rendered)
                            } else {
                                corruptedCount++
                                unreadableCount++
                                pdfErrors.add("PDF rendered 0 pages: ${fileItem.relativePath}")
                            }
                        }
                        copied -> {
                            val staged = validateAndStageLocalImage(probeFile, ++pageSeq, fileItem.relativePath, mediaDir, seenHashes)
                            when (staged.status) {
                                StageResultStatus.SUPPORTED -> {
                                    supportedCount++
                                    staged.entry?.let {
                                        imagesRecovered++
                                        imagesByFormat[it.extension] = (imagesByFormat[it.extension] ?: 0) + 1
                                        preparedPages.add(it)
                                    }
                                }
                                StageResultStatus.UNSUPPORTED -> {
                                    unsupportedCount++
                                }
                                StageResultStatus.CORRUPTED -> {
                                    corruptedCount++
                                    unreadableCount++
                                }
                            }
                        }
                        else -> {
                            corruptedCount++
                            unreadableCount++
                        }
                    }
                    probeFile.delete()
                }
            }
        }
        archiveStageDir.deleteRecursively()

        val diagnostics = RecursiveScanDiagnostics(
            sourceFolder = topFolder.folderName,
            maxDepthReached = maxDepthReached,
            directoriesInspected = dirsInspected,
            archivesInspected = archivesInspected,
            imagesByFormat = imagesByFormat,
            pdfsDiscovered = if (pdfPagesConverted > 0) pdfPagesConverted else pdfErrors.size,
            unsupportedFilesIgnored = unsupportedCount,
            corruptEntries = corruptedCount,
            unsupportedCompressionEntries = unsupportedCompressionCount,
            emptyArchives = emptyArchivesCount,
            suspiciousPathEntries = suspiciousPathCount,
            limitHitReasons = limitHitReasons,
            pdfErrors = pdfErrors,
            archiveErrors = archiveErrors,
        )
        val diagSummary = diagnostics.formatSummaryLine()

        val orderedPages = preparedPages
            .sortedWith(compareBy(NaturalSortComparator) { it.sortKey })
            .map {
                CbzPageInput(
                    file = it.file,
                    extension = it.extension,
                    sha256 = it.sha256,
                )
            }

        if (orderedPages.isEmpty()) {
            return@withContext ReFixFolderResult(
                folderId = topFolder.id,
                folderName = topFolder.folderName,
                status = ReFixFolderStatus.FAILED,
                imagesRecoveredCount = 0,
                pdfPagesConvertedCount = 0,
                unreadableFilesCount = unreadableCount,
                supportedFilesCount = supportedCount,
                unsupportedFilesCount = unsupportedCount,
                corruptedFilesCount = corruptedCount,
                hasZeroReadableMedia = true,
                failureReason = diagnostics.primaryNoMediaReason(),
                diagnosticsSummary = diagSummary,
                archivesInspectedCount = archivesInspected,
                directoriesInspectedCount = dirsInspected,
                maxDepthReached = maxDepthReached,
            )
        }

        val folderStem = MangaMetadataUtils.stripTimestampSuffixForRecovery(topFolder.folderName)
        val parsed = MangaMetadataUtils.parseQuickConverterZipName(
            fileName = folderStem,
            parentFolderName = topFolder.seriesGroupName.ifBlank { folderStem },
        )
        val seriesTitle = topFolder.seriesGroupName.takeIf { it.isNotBlank() }
            ?: existingComicInfo?.series?.takeIf { it.isNotBlank() }
            ?: parsed.seriesName.ifBlank { folderStem }
        val baseMeta = existingComicInfo ?: ComicInfoMetadata(
            series = seriesTitle,
            number = parsed.paddedNumber.orEmpty(),
            title = parsed.titleFromTrailingText.orEmpty(),
        )
        val meta = baseMeta.copy(
            series = seriesTitle,
            pageCount = orderedPages.size,
            tags = MangaRepairTagger.addTag(baseMeta.tags),
        )

        val tempCbz = File(workDir, "recovered.cbz")
        val built = CbzBuilder.buildAndVerify(
            pages = orderedPages,
            metadata = meta,
            tempFile = tempCbz,
            minimalQuickConverterXml = false,
        )
        if (!SafLibrarySaver.verifyLocalCbzDecodable(built.tempFile, orderedPages.size)) {
            return@withContext ReFixFolderResult(
                folderId = topFolder.id,
                folderName = topFolder.folderName,
                status = ReFixFolderStatus.FAILED,
                imagesRecoveredCount = imagesRecovered,
                pdfPagesConvertedCount = pdfPagesConverted,
                unreadableFilesCount = unreadableCount,
                supportedFilesCount = supportedCount,
                unsupportedFilesCount = unsupportedCount,
                corruptedFilesCount = corruptedCount,
                failureReason = "Built CBZ failed image decode check",
            )
        }

        val saveResult = SafLibrarySaver.saveTempCbzAutoSuffixNoOverwrite(
            context = context,
            tempCbzFile = built.tempFile,
            outputTreeUriString = outputTreeUriStr,
            seriesFolderName = seriesTitle,
            baseCbzStem = folderStem,
            expectedPageCount = orderedPages.size,
        )

        when (saveResult) {
            is SafSaveResult.Success -> {
                CbzLibraryScanner.invalidateChapterCache(context, saveResult.documentUri)
                // Persist tag suggestion after the CBZ with its ComicInfo tag has been saved and verified.
                runCatching { repository.recordMangaTags(listOf(MangaRepairTagger.RE_FIX_TAG)) }
                val deleted = if (deleteSourceIfVerified && !topFolder.isVirtualRootFiles) {
                    SafLibrarySaver.deleteSafFolderRecursively(
                        context = context,
                        rootTreeUri = excluderRootTreeUri,
                        folderDocUri = topFolder.folderDocUri,
                    )
                } else {
                    false
                }
                ReFixFolderResult(
                    folderId = topFolder.id,
                    folderName = topFolder.folderName,
                    status = ReFixFolderStatus.SUCCEEDED_VERIFIED,
                    outputPath = saveResult.displayName,
                    imagesRecoveredCount = imagesRecovered,
                    pdfPagesConvertedCount = pdfPagesConverted,
                    unreadableFilesCount = unreadableCount,
                    supportedFilesCount = supportedCount,
                    unsupportedFilesCount = unsupportedCount,
                    corruptedFilesCount = corruptedCount,
                    sourceDeleted = deleted,
                    diagnosticsSummary = diagSummary,
                    archivesInspectedCount = archivesInspected,
                    directoriesInspectedCount = dirsInspected,
                    maxDepthReached = maxDepthReached,
                )
            }

            is SafSaveResult.Error -> {
                ReFixFolderResult(
                    folderId = topFolder.id,
                    folderName = topFolder.folderName,
                    status = ReFixFolderStatus.FAILED,
                    imagesRecoveredCount = imagesRecovered,
                    pdfPagesConvertedCount = pdfPagesConverted,
                    unreadableFilesCount = unreadableCount,
                    supportedFilesCount = supportedCount,
                    unsupportedFilesCount = unsupportedCount,
                    corruptedFilesCount = corruptedCount,
                    failureReason = saveResult.reason,
                )
            }

            SafSaveResult.MissingPermission -> {
                ReFixFolderResult(
                    folderId = topFolder.id,
                    folderName = topFolder.folderName,
                    status = ReFixFolderStatus.FAILED,
                    imagesRecoveredCount = imagesRecovered,
                    pdfPagesConvertedCount = pdfPagesConverted,
                    unreadableFilesCount = unreadableCount,
                    supportedFilesCount = supportedCount,
                    unsupportedFilesCount = unsupportedCount,
                    corruptedFilesCount = corruptedCount,
                    failureReason = context.getString(R.string.quick_converter_reason_permission),
                )
            }

            is SafSaveResult.AlreadyExists,
            is SafSaveResult.Conflict -> {
                ReFixFolderResult(
                    folderId = topFolder.id,
                    folderName = topFolder.folderName,
                    status = ReFixFolderStatus.FAILED,
                    imagesRecoveredCount = imagesRecovered,
                    pdfPagesConvertedCount = pdfPagesConverted,
                    unreadableFilesCount = unreadableCount,
                    supportedFilesCount = supportedCount,
                    unsupportedFilesCount = unsupportedCount,
                    corruptedFilesCount = corruptedCount,
                    failureReason = context.getString(R.string.quick_converter_reason_exists),
                )
            }
        }
    }

    /**
     * Bounded-memory streaming staging: copies directly to a temp file, probes magic bytes
     * from a small header buffer, verifies decodeability from disk, and hashes via stream.
     */
    private fun validateAndStageSafImage(
        docUri: Uri,
        fileIdx: Int,
        relPath: String,
        destDir: File,
        seenHashes: HashSet<String>,
    ): StageImageResult {
        val rawTemp = File(destDir, "probe_$fileIdx.tmp")
        return try {
            if (!copySafDocToTempFile(docUri, rawTemp)) {
                return StageImageResult(StageResultStatus.CORRUPTED)
            }
            val detected = ImageInspector.detectTypeFromFile(rawTemp)
            if (!detected.isValidImage) {
                rawTemp.delete()
                return StageImageResult(StageResultStatus.UNSUPPORTED)
            }
            if (!isBitmapFileDecodable(rawTemp)) {
                rawTemp.delete()
                return StageImageResult(StageResultStatus.CORRUPTED)
            }

            val hash = sha256File(rawTemp)
            if (!seenHashes.add(hash)) {
                rawTemp.delete()
                return StageImageResult(StageResultStatus.SUPPORTED, entry = null)
            }

            val outFile = File(destDir, "img_${fileIdx}.${detected.extension}")
            if (!rawTemp.renameTo(outFile)) {
                rawTemp.copyTo(outFile, overwrite = true)
                rawTemp.delete()
            }
            StageImageResult(
                status = StageResultStatus.SUPPORTED,
                entry = PreparedPageEntry(
                    sortKey = relPath,
                    file = outFile,
                    extension = detected.extension,
                    sha256 = hash,
                    fromPdf = false,
                ),
            )
        } catch (_: Throwable) {
            rawTemp.delete()
            StageImageResult(StageResultStatus.CORRUPTED)
        }
    }

    private fun validateAndStageLocalImage(
        sourceFile: File,
        pageIdx: Int,
        relPath: String,
        destDir: File,
        seenHashes: HashSet<String>,
        detectedHint: DetectedImageType? = null,
    ): StageImageResult {
        return try {
            val detected = detectedHint?.takeIf { it.isValidImage }
                ?: ImageInspector.detectTypeFromFile(sourceFile)
            if (!detected.isValidImage) {
                sourceFile.delete()
                return StageImageResult(StageResultStatus.UNSUPPORTED)
            }
            if (!isBitmapFileDecodable(sourceFile)) {
                sourceFile.delete()
                return StageImageResult(StageResultStatus.CORRUPTED)
            }
            val hash = sha256File(sourceFile)
            if (!seenHashes.add(hash)) {
                sourceFile.delete()
                return StageImageResult(StageResultStatus.SUPPORTED, entry = null)
            }
            val outFile = File(destDir, "arcimg_${pageIdx}.${detected.extension}")
            if (!sourceFile.renameTo(outFile)) {
                sourceFile.copyTo(outFile, overwrite = true)
                sourceFile.delete()
            }
            StageImageResult(
                status = StageResultStatus.SUPPORTED,
                entry = PreparedPageEntry(
                    sortKey = relPath,
                    file = outFile,
                    extension = detected.extension,
                    sha256 = hash,
                    fromPdf = false,
                ),
            )
        } catch (_: Throwable) {
            sourceFile.delete()
            StageImageResult(StageResultStatus.CORRUPTED)
        }
    }

    private fun rasterizePdfPages(
        pdfFile: File,
        destDir: File,
        fileIdx: Int,
        baseRelPath: String,
        seenHashes: HashSet<String>,
    ): List<PreparedPageEntry> {
        val result = mutableListOf<PreparedPageEntry>()
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val pageCount = renderer.pageCount
            for (pageIdx in 0 until pageCount) {
                var page: PdfRenderer.Page? = null
                var bitmap: Bitmap? = null
                try {
                    page = renderer.openPage(pageIdx)
                    val targetScale = 2f
                    val maxDim = 2048f
                    val rawW = (page.width * targetScale).coerceAtLeast(1f)
                    val rawH = (page.height * targetScale).coerceAtLeast(1f)
                    val clampFactor = minOf(1f, maxDim / maxOf(rawW, rawH))
                    val w = (rawW * clampFactor).toInt().coerceAtLeast(1)
                    val h = (rawH * clampFactor).toInt().coerceAtLeast(1)

                    bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(bitmap).drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    val outFile = File(destDir, "pdf_${fileIdx}_p_${pageIdx + 1}.png")
                    FileOutputStream(outFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    val hash = sha256File(outFile)
                    if (seenHashes.add(hash)) {
                        result.add(
                            PreparedPageEntry(
                                sortKey = String.format(
                                    Locale.US,
                                    "%s__page_%05d",
                                    baseRelPath,
                                    pageIdx + 1,
                                ),
                                file = outFile,
                                extension = "png",
                                sha256 = hash,
                                fromPdf = true,
                            ),
                        )
                    } else {
                        outFile.delete()
                    }
                } finally {
                    bitmap?.recycle()
                    page?.close()
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: Throwable) {
            return result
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

    private fun copySafDocToTempFile(docUri: Uri, destFile: File): Boolean {
        return try {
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
            } ?: return false
            destFile.exists() && destFile.length() > 0L
        } catch (_: Throwable) {
            false
        }
    }

    private fun isBitmapFileDecodable(file: File): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            // Match Manga Reader's decoder: power-of-two sampling and the platform's
            // default bitmap config. Forcing RGB_565 can reject otherwise readable
            // high-bit-depth, alpha, or wide-gamut image formats.
            var sample = 1
            while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return false
            bmp.recycle()
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun isImageExtension(lowerName: String): Boolean {
        return ImageInspector.isSupportedImageExtension(lowerName)
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(Locale.US, it) }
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

    fun cleanupAllTemp() {
        scanJob?.cancel()
        workerJob?.cancel()
        File(context.cacheDir, "refix_work").deleteRecursively()
    }
}
