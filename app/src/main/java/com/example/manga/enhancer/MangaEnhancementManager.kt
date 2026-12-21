package com.example.manga.enhancer

import android.content.Context
import android.net.Uri
import com.example.manga.CbzChapterItem
import com.example.manga.formatBytes
import com.example.process.GlobalProcessCenter
import com.example.process.JobSubmissionRequest
import com.example.process.JobSubmissionResult
import com.example.process.ProcessJobStatus
import com.example.process.ProcessJobType
import com.example.process.ProcessLogSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class QueuedEnhancementItem(
    val candidateId: String,
    val jobId: String,
    val fileName: String,
    val originalUriString: String,
    val originalSizeBytes: Long,
    val configSnapshot: EnhancementConfig,
)

data class MangaEnhancerUiState(
    val isCenterOpen: Boolean = false,
    val capabilities: DeviceCapabilityReport? = null,
    val modelItems: List<ModelListItemState> = emptyList(),
    val modelStorageBytes: Long = 0L,
    val workspaceStorageBytes: Long = 0L,
    val config: EnhancementConfig = EnhancementConfig(),
    val selectedChapters: List<CbzChapterItem> = emptyList(),
    val candidates: List<EnhancementCandidate> = emptyList(),
    val activeCandidateId: String? = null,
    val activeJobProgressCompleted: Int = 0,
    val activeJobProgressTotal: Int = 0,
    val activeStageText: String = "",
    val isEnhancing: Boolean = false,
    val queuedCount: Int = 0,
    val storagePreflight: StoragePreflightResult? = null,
    val previewCandidate: EnhancementCandidate? = null,
    val statusMessage: String? = null,
) {
    val awaitingApprovalCount: Int
        get() = candidates.count { it.phase == EnhancementJobPhase.AWAITING_APPROVAL }

    val activeEngineAvailability: EnhancementEngineAvailability
        get() {
            val caps = capabilities ?: return EnhancementEngineAvailability(
                available = false,
                activeBackend = ExecutionBackend.UNSUPPORTED,
                reason = "Detecting device capabilities…",
            )
            val adapter = EnhancementEngineRegistry.adapterFor(config.engineId)
            val modelSpec = EnhancementModelManager.catalogById(config.modelId)
            val dummyModel = if (modelSpec?.isBuiltIn == true) null else File("pending_verify")
            val av = adapter.checkAvailability(caps, if (modelSpec?.isBuiltIn == true) null else dummyModel)
            return if (config.engineId == EnhancementEngineId.ANIME4K_KOTLIN) av else av
        }
}

/**
 * Orchestrates offline Manga Image Enhancement across the app:
 * - Automatic hardware capability & thermal monitoring
 * - Resumable HTTPS model manager (data-only, Play DCL compliant)
 * - Persistent workspace management & storage preflight guard
 * - Serial CBZ queue integrated directly into [GlobalProcessCenter]
 * - Explicit user-approved, SHA-256 verified, recoverable replacement workflow
 */
class MangaEnhancementManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val processCenter: GlobalProcessCenter? = null,
    private val onNotify: (String) -> Unit = {},
    private val onLibraryChanged: () -> Unit = {},
    private val onConfigChanged: (EnhancementConfig) -> Unit = {},
    private val onModelsMetadataChanged: (String) -> Unit = {},
) {
    val workspace = EnhancementWorkspaceManager(context)
    val modelManager = EnhancementModelManager(context)
    val replacementManager = EnhancementReplacementManager(workspace)

    private val _uiState = MutableStateFlow(MangaEnhancerUiState())
    val uiState: StateFlow<MangaEnhancerUiState> = _uiState.asStateFlow()

    private val queueMutex = Mutex()
    private val pendingQueue = ArrayDeque<QueuedEnhancementItem>()
    private var workerJob: Job? = null
    private var activeProcessJobId: String? = null
    private var activeCandidateId: String? = null

    init {
        workspace.ensureDirectories()
        val persisted = workspace.loadCandidates().map { cand ->
            // Reconcile any mid-flight job left behind by app termination
            when (cand.phase) {
                EnhancementJobPhase.QUEUED,
                EnhancementJobPhase.COPYING_SOURCE,
                EnhancementJobPhase.ENHANCING,
                EnhancementJobPhase.REBUILDING_CBZ,
                EnhancementJobPhase.VERIFYING -> {
                    val outputExists = cand.outputCbzPath.isNotBlank() && File(cand.outputCbzPath).exists()
                    if (outputExists && cand.verificationPassed) {
                        cand.copy(phase = EnhancementJobPhase.AWAITING_APPROVAL)
                    } else {
                        cand.copy(
                            phase = EnhancementJobPhase.FAILED,
                            errorMessage = cand.errorMessage.ifBlank { "Interrupted before completion. Original CBZ untouched." },
                        )
                    }
                }
                else -> cand
            }
        }
        _uiState.update {
            it.copy(
                candidates = persisted,
                workspaceStorageBytes = workspace.totalWorkspaceUsedBytes(),
                modelStorageBytes = modelManager.totalStorageUsedBytes(),
            )
        }
        workspace.persistCandidates(persisted)

        scope.launch {
            modelManager.installedRecords.collect { syncModelItems() }
        }
        scope.launch {
            modelManager.downloadProgress.collect { syncModelItems() }
        }
        scope.launch {
            modelManager.downloadStatuses.collect { syncModelItems() }
        }
        scope.launch {
            modelManager.downloadErrors.collect { syncModelItems() }
        }
        refreshCapabilities()
    }

    fun applyConfigFromPreferences(rawJson: String) {
        if (rawJson.isBlank()) return
        val decoded = EnhancementConfig.fromJson(rawJson)
        _uiState.update { state ->
            val preflight = computePreflight(state.selectedChapters, decoded)
            state.copy(config = decoded, storagePreflight = preflight)
        }
        syncModelItems()
    }

    fun restoreMetadataFromBackup(rawJson: String) {
        if (rawJson.isBlank()) return
        val decoded = InstalledModelRecord.decodeList(rawJson)
        if (decoded.isEmpty()) return
        modelManager.restoreMetadataFromBackup(decoded)
        syncModelItems()
    }

    fun exportInstalledModelMetadataJson(): String =
        InstalledModelRecord.encodeList(modelManager.exportInstalledMetadata())

    fun openCenter(preselectedChapters: List<CbzChapterItem> = emptyList()) {
        val cbzOnly = preselectedChapters.filter { it.isCbz }
        refreshCapabilities()
        _uiState.update { state ->
            val mergedSelection = if (cbzOnly.isNotEmpty()) cbzOnly else state.selectedChapters
            val preflight = computePreflight(mergedSelection, state.config)
            state.copy(
                isCenterOpen = true,
                selectedChapters = mergedSelection,
                storagePreflight = preflight,
                workspaceStorageBytes = workspace.totalWorkspaceUsedBytes(),
                modelStorageBytes = modelManager.totalStorageUsedBytes(),
            )
        }
    }

    fun closeCenter() {
        // Closing Enhancement Center NEVER cancels active enhancement jobs!
        _uiState.update { it.copy(isCenterOpen = false) }
    }

    fun clearSelectedChapters() {
        _uiState.update { it.copy(selectedChapters = emptyList(), storagePreflight = null) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun refreshCapabilities() {
        scope.launch(Dispatchers.IO) {
            val report = DeviceCapabilityDetector.detect(context, workspace.rootDir)
            _uiState.update { state ->
                val adjustedConfig = if (state.config.tileSize == 512 && report.recommendedTileSize != 512) {
                    state.config.copy(tileSize = report.recommendedTileSize).normalized()
                } else {
                    state.config
                }
                val preflight = computePreflight(state.selectedChapters, adjustedConfig)
                state.copy(
                    capabilities = report,
                    config = adjustedConfig,
                    storagePreflight = preflight,
                    workspaceStorageBytes = workspace.totalWorkspaceUsedBytes(),
                    modelStorageBytes = modelManager.totalStorageUsedBytes(),
                )
            }
            syncModelItems()
        }
    }

    fun selectPreset(preset: EnhancementPreset) {
        updateConfig { it.applyPreset(preset) }
    }

    fun selectEngine(engineId: EnhancementEngineId) {
        val defaultModelForEngine = EnhancementModelManager.MODEL_CATALOG
            .firstOrNull { it.engineId == engineId }
            ?.modelId
            ?: EnhancementConfig.DEFAULT_BUILTIN_MODEL_ID
        updateConfig { it.copy(engineId = engineId, modelId = defaultModelForEngine) }
        syncModelItems()
    }

    fun selectModel(modelId: String) {
        val spec = EnhancementModelManager.catalogById(modelId) ?: return
        updateConfig {
            val nextScale = if (it.scale in spec.supportedScales) it.scale else spec.supportedScales.first()
            it.copy(engineId = spec.engineId, modelId = spec.modelId, scale = nextScale)
        }
        syncModelItems()
    }

    fun updateConfig(transform: (EnhancementConfig) -> EnhancementConfig) {
        var nextConfig = _uiState.value.config
        _uiState.update { state ->
            nextConfig = transform(state.config).normalized()
            val preflight = computePreflight(state.selectedChapters, nextConfig)
            state.copy(config = nextConfig, storagePreflight = preflight)
        }
        onConfigChanged(nextConfig)
        syncModelItems()
    }

    fun downloadModel(modelId: String) {
        scope.launch(Dispatchers.IO) {
            val res = modelManager.downloadModel(modelId)
            syncModelItems()
            when (res) {
                is ModelVerificationResult.Verified -> {
                    onModelsMetadataChanged(exportInstalledModelMetadataJson())
                    val msg = "Model verified & installed (${formatBytes(res.sizeBytes)})"
                    setStatus(msg)
                }
                is ModelVerificationResult.Rejected -> {
                    setStatus(res.reason)
                }
            }
        }
    }

    fun pauseModelDownload(modelId: String) {
        modelManager.pauseDownload(modelId)
    }

    fun cancelModelDownload(modelId: String) {
        modelManager.cancelDownload(modelId)
    }

    fun deleteModel(modelId: String) {
        scope.launch(Dispatchers.IO) {
            val deleted = modelManager.deleteInstalledModel(modelId)
            syncModelItems()
            onModelsMetadataChanged(exportInstalledModelMetadataJson())
            setStatus(if (deleted) "Model removed from device storage." else "Built-in model cannot be deleted.")
        }
    }

    fun enqueueSelectedChapters() {
        val current = _uiState.value
        enqueueChapters(current.selectedChapters)
    }

    fun enqueueChapters(chapters: List<CbzChapterItem>) {
        val cbzChapters = chapters.filter { it.isCbz }
        if (cbzChapters.isEmpty()) {
            setStatus("Select one or more valid CBZ chapters to enhance.")
            return
        }
        scope.launch(Dispatchers.IO) {
            val caps = DeviceCapabilityDetector.detect(context, workspace.rootDir)
            val cfg = _uiState.value.config.normalized()
            _uiState.update { it.copy(capabilities = caps) }

            if (!caps.canRunEnhancement) {
                setStatus(caps.blockingReason ?: "Device resources insufficient to run enhancement safely.")
                return@launch
            }

            // Honest engine availability check — never silently swap engines
            val adapter = EnhancementEngineRegistry.adapterFor(cfg.engineId)
            val spec = EnhancementModelManager.catalogById(cfg.modelId)
            val modelFile = if (spec != null && !spec.isBuiltIn) {
                modelManager.getVerifiedModelFile(spec.modelId)
            } else {
                null
            }
            val availability = adapter.checkAvailability(caps, modelFile)
            if (!availability.available) {
                setStatus(availability.reason)
                return@launch
            }

            val totalBytes = cbzChapters.sumOf { it.sizeBytes.coerceAtLeast(1L) }
            val preflight = workspace.preflightStorageCheck(totalBytes, cfg.scale, cfg.outputFormat)
            _uiState.update { it.copy(storagePreflight = preflight) }
            if (!preflight.sufficient) {
                setStatus(preflight.warningMessage ?: "Insufficient persistent storage.")
                return@launch
            }

            val addedCandidates = mutableListOf<EnhancementCandidate>()
            queueMutex.withLock {
                for (chapter in cbzChapters) {
                    val alreadyQueued = pendingQueue.any { it.originalUriString == chapter.documentUri.toString() }
                    if (alreadyQueued) continue

                    val candidateId = "enh_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
                    val submitted = processCenter?.submitJob(
                        JobSubmissionRequest(
                            type = ProcessJobType.MANGA_IMAGE_ENHANCEMENT,
                            displayName = "Enhance: ${chapter.fileName}",
                            description = "${cfg.engineId.shortLabel} • ${cfg.scale}x • ${cfg.preset.displayName}",
                            sourceLocation = chapter.seriesFolder.ifBlank { chapter.fileName },
                            destinationLocation = "Enhancement Workspace (Awaiting Approval)",
                            totalItems = chapter.pageCount.coerceAtLeast(1),
                            supportsPause = true,
                            isDestructive = false,
                            dedupeKey = "enhance_${chapter.chapterKey}",
                            resourceKeys = setOf(chapter.documentUri.toString()),
                            lockMode = com.example.process.JobLockMode.WRITE,
                            priority = com.example.process.JobPriority.HIGH,
                            allowQueueing = true,
                            onCancelRequested = {
                                cancelJobForCandidate(candidateId)
                            },
                        ),
                    )
                    val jobId = when (submitted) {
                        is JobSubmissionResult.Accepted -> submitted.job.jobId
                        is JobSubmissionResult.Queued -> submitted.job.jobId
                        is JobSubmissionResult.DuplicateBlocked -> {
                            setStatus(submitted.reason)
                            continue
                        }
                        is JobSubmissionResult.ResourceConflict -> {
                            setStatus(submitted.reason)
                            continue
                        }
                        is JobSubmissionResult.ConcurrencyLimitReached -> {
                            "enh_q_${candidateId}"
                        }
                        null -> "enh_local_${candidateId}"
                    }

                    pendingQueue.addLast(
                        QueuedEnhancementItem(
                            candidateId = candidateId,
                            jobId = jobId,
                            fileName = chapter.fileName,
                            originalUriString = chapter.documentUri.toString(),
                            originalSizeBytes = chapter.sizeBytes,
                            configSnapshot = cfg,
                        ),
                    )

                    val now = System.currentTimeMillis()
                    addedCandidates.add(
                        EnhancementCandidate(
                            candidateId = candidateId,
                            jobId = jobId,
                            fileName = chapter.fileName,
                            originalUriString = chapter.documentUri.toString(),
                            originalSizeBytes = chapter.sizeBytes,
                            originalSha256 = "",
                            workspaceSourceCopyPath = "",
                            outputCbzPath = "",
                            outputSizeBytes = 0L,
                            outputSha256 = "",
                            engineId = cfg.engineId,
                            modelId = cfg.modelId,
                            scale = cfg.scale,
                            phase = EnhancementJobPhase.QUEUED,
                            pageCount = chapter.pageCount,
                            processedPages = 0,
                            verificationPassed = false,
                            createdAtUtcMs = now,
                            updatedAtUtcMs = now,
                        ),
                    )
                }
            }

            if (addedCandidates.isNotEmpty()) {
                _uiState.update { state ->
                    val nextList = addedCandidates + state.candidates
                    workspace.persistCandidates(nextList)
                    state.copy(
                        candidates = nextList,
                        queuedCount = pendingQueue.size,
                        selectedChapters = emptyList(),
                        statusMessage = "Queued ${addedCandidates.size} CBZ chapter(s) for offline enhancement. Originals stay untouched until approved.",
                    )
                }
                startWorkerIfIdle()
            }
        }
    }

    private fun startWorkerIfIdle() {
        if (workerJob?.isActive == true) return
        workerJob = scope.launch(Dispatchers.IO) {
            while (true) {
                val item = queueMutex.withLock {
                    if (pendingQueue.isEmpty()) null else pendingQueue.removeFirst()
                } ?: break

                activeCandidateId = item.candidateId
                activeProcessJobId = item.jobId
                _uiState.update {
                    it.copy(
                        isEnhancing = true,
                        activeCandidateId = item.candidateId,
                        activeJobProgressCompleted = 0,
                        activeJobProgressTotal = 0,
                        activeStageText = "Preparing ${item.fileName}",
                        queuedCount = pendingQueue.size,
                    )
                }

                processSingleItem(item)

                activeCandidateId = null
                activeProcessJobId = null
            }

            _uiState.update {
                it.copy(
                    isEnhancing = false,
                    activeCandidateId = null,
                    activeStageText = "",
                    queuedCount = 0,
                    workspaceStorageBytes = workspace.totalWorkspaceUsedBytes(),
                )
            }
        }
    }

    private suspend fun processSingleItem(item: QueuedEnhancementItem) {
        val cfg = item.configSnapshot
        val caps = DeviceCapabilityDetector.detect(context, workspace.rootDir)
        val adapter = EnhancementEngineRegistry.adapterFor(cfg.engineId)
        val modelSpec = EnhancementModelManager.catalogById(cfg.modelId)
        val modelFile = if (modelSpec != null && !modelSpec.isBuiltIn) {
            modelManager.getVerifiedModelFile(modelSpec.modelId)
        } else {
            null
        }
        val uri = runCatching { Uri.parse(item.originalUriString) }.getOrNull()
        if (uri == null) {
            updateCandidate(item.candidateId) {
                it.copy(phase = EnhancementJobPhase.FAILED, errorMessage = "Invalid source URI")
            }
            processCenter?.completeJob(
                jobId = item.jobId,
                finalStatus = ProcessJobStatus.FAILED,
                errorMessage = "Invalid source URI",
            )
            return
        }

        try {
            val resultCandidate = CbzEnhancementProcessor.enhanceCbzFromUri(
                context = context,
                candidateId = item.candidateId,
                jobId = item.jobId,
                fileName = item.fileName,
                originalUri = uri,
                workspace = workspace,
                adapter = adapter,
                config = cfg,
                capability = caps,
                modelFile = modelFile,
                callbacks = CbzEnhancementCallbacks(
                    onPhaseChanged = { phase, text ->
                        _uiState.update { it.copy(activeStageText = text) }
                        updateCandidate(item.candidateId) {
                            it.copy(phase = phase, updatedAtUtcMs = System.currentTimeMillis())
                        }
                        processCenter?.updateProgress(
                            jobId = item.jobId,
                            currentStage = phase.label,
                            currentFile = item.fileName,
                        )
                    },
                    onPageProgress = { done, total, entryName ->
                        _uiState.update {
                            it.copy(
                                activeJobProgressCompleted = done,
                                activeJobProgressTotal = total,
                                activeStageText = "Enhancing page $done/$total",
                            )
                        }
                        updateCandidate(item.candidateId) {
                            it.copy(
                                processedPages = done,
                                pageCount = total,
                                updatedAtUtcMs = System.currentTimeMillis(),
                            )
                        }
                        processCenter?.updateProgress(
                            jobId = item.jobId,
                            completedItems = done,
                            totalItems = total,
                            currentStage = "Enhancing ($done/$total)",
                            currentFile = entryName,
                        )
                    },
                    awaitIfPaused = {
                        processCenter?.awaitIfPaused(item.jobId)
                    },
                    isCancelled = {
                        processCenter?.isCancelRequested(item.jobId) == true
                    },
                    onThermalWait = { level ->
                        _uiState.update { it.copy(activeStageText = "Cooling device (${level.label})…") }
                        processCenter?.logEvent(
                            jobId = item.jobId,
                            type = ProcessJobType.MANGA_IMAGE_ENHANCEMENT,
                            severity = ProcessLogSeverity.WARNING,
                            fileName = item.fileName,
                            description = "Thermal throttling active (${level.label}) — pausing briefly between pages",
                        )
                        delay(3000L)
                    },
                ),
            )

            updateCandidate(item.candidateId) { resultCandidate }
            _uiState.update { it.copy(workspaceStorageBytes = workspace.totalWorkspaceUsedBytes()) }

            if (resultCandidate.verificationPassed) {
                processCenter?.completeJob(
                    jobId = item.jobId,
                    finalStatus = ProcessJobStatus.COMPLETED,
                    completedItems = resultCandidate.processedPages,
                    totalItems = resultCandidate.pageCount,
                    summaryMessage = "Verified ${resultCandidate.pageCount} pages — awaiting your approval to replace original",
                )
                onNotify("Enhanced & verified: ${item.fileName}. Open Enhancement Center to preview & approve.")
            } else {
                processCenter?.completeJob(
                    jobId = item.jobId,
                    finalStatus = ProcessJobStatus.FAILED,
                    completedItems = resultCandidate.processedPages,
                    totalItems = resultCandidate.pageCount,
                    failedItems = 1,
                    errorMessage = resultCandidate.errorMessage,
                )
                onNotify("Enhancement failed for ${item.fileName}: original untouched.")
            }
        } catch (_: CancellationException) {
            workspace.cleanupTempWorkForJob(item.candidateId)
            updateCandidate(item.candidateId) {
                it.copy(
                    phase = EnhancementJobPhase.CANCELLED,
                    errorMessage = "Cancelled safely by user. Original CBZ untouched.",
                    updatedAtUtcMs = System.currentTimeMillis(),
                )
            }
            processCenter?.completeJob(
                jobId = item.jobId,
                finalStatus = ProcessJobStatus.CANCELLED,
                summaryMessage = "Cancelled safely — temp files cleaned, original untouched",
            )
            setStatus("Cancelled ${item.fileName}. Original CBZ untouched.")
        } catch (e: Throwable) {
            workspace.cleanupTempWorkForJob(item.candidateId)
            val err = e.message ?: "Enhancement error"
            updateCandidate(item.candidateId) {
                it.copy(
                    phase = EnhancementJobPhase.FAILED,
                    errorMessage = err,
                    updatedAtUtcMs = System.currentTimeMillis(),
                )
            }
            processCenter?.completeJob(
                jobId = item.jobId,
                finalStatus = ProcessJobStatus.FAILED,
                failedItems = 1,
                errorMessage = err,
            )
            onNotify("Enhancement failed: $err")
        }
    }

    fun cancelJobForCandidate(candidateId: String) {
        scope.launch(Dispatchers.IO) {
            val removedFromQueue = queueMutex.withLock {
                val found = pendingQueue.firstOrNull { it.candidateId == candidateId }
                if (found != null) {
                    pendingQueue.remove(found)
                    true
                } else {
                    false
                }
            }
            if (removedFromQueue) {
                val cand = _uiState.value.candidates.firstOrNull { it.candidateId == candidateId }
                updateCandidate(candidateId) {
                    it.copy(phase = EnhancementJobPhase.CANCELLED, errorMessage = "Removed from queue.")
                }
                cand?.let {
                    processCenter?.completeJob(it.jobId, finalStatus = ProcessJobStatus.CANCELLED)
                }
                _uiState.update { it.copy(queuedCount = pendingQueue.size) }
                return@launch
            }
            if (activeCandidateId == candidateId) {
                activeProcessJobId?.let { processCenter?.requestCancel(it) }
            }
        }
    }

    fun openPreview(candidate: EnhancementCandidate) {
        _uiState.update { it.copy(previewCandidate = candidate) }
    }

    fun dismissPreview() {
        _uiState.update { it.copy(previewCandidate = null) }
    }

    /**
     * Replaces the original CBZ ONLY after explicit user approval confirmation.
     * Re-checks SHA-256 of original, backs it up, writes & verifies candidate, rolls back on error.
     */
    fun approveReplaceOriginal(candidate: EnhancementCandidate) {
        scope.launch(Dispatchers.IO) {
            val result = replacementManager.replaceSafOriginalWithApproval(context, candidate)
            when (result) {
                is ReplacementResult.Success -> {
                    // Clean intermediate source/output/previews while preserving backup in backups/
                    workspace.cleanupCandidateArtifacts(result.updatedCandidate, deleteBackup = false)
                    updateCandidate(candidate.candidateId) {
                        result.updatedCandidate.copy(
                            workspaceSourceCopyPath = "",
                            outputCbzPath = "",
                        )
                    }
                    _uiState.update {
                        it.copy(
                            previewCandidate = if (it.previewCandidate?.candidateId == candidate.candidateId) null else it.previewCandidate,
                            workspaceStorageBytes = workspace.totalWorkspaceUsedBytes(),
                        )
                    }
                    val msg = "Replaced ${candidate.fileName} safely (backup retained)."
                    setStatus(msg)
                    onNotify(msg)
                    onLibraryChanged()
                }
                is ReplacementResult.Aborted -> {
                    setStatus(result.reason)
                    onNotify(result.reason)
                }
            }
        }
    }

    fun keepOriginal(candidate: EnhancementCandidate) {
        scope.launch(Dispatchers.IO) {
            val updated = replacementManager.keepOriginal(candidate)
            updateCandidate(candidate.candidateId) { updated }
            _uiState.update {
                it.copy(
                    previewCandidate = if (it.previewCandidate?.candidateId == candidate.candidateId) null else it.previewCandidate,
                    workspaceStorageBytes = workspace.totalWorkspaceUsedBytes(),
                )
            }
            setStatus("Kept original ${candidate.fileName}. Candidate output cleaned up.")
        }
    }

    fun dismissCandidate(candidateId: String) {
        scope.launch(Dispatchers.IO) {
            val target = _uiState.value.candidates.firstOrNull { it.candidateId == candidateId } ?: return@launch
            if (target.phase == EnhancementJobPhase.AWAITING_APPROVAL ||
                target.phase == EnhancementJobPhase.ENHANCING ||
                target.phase == EnhancementJobPhase.QUEUED
            ) {
                return@launch // Guard against accidentally discarding active/unapproved outputs
            }
            workspace.cleanupCandidateArtifacts(target, deleteBackup = false)
            _uiState.update { state ->
                val next = state.candidates.filterNot { it.candidateId == candidateId }
                workspace.persistCandidates(next)
                state.copy(
                    candidates = next,
                    workspaceStorageBytes = workspace.totalWorkspaceUsedBytes(),
                )
            }
        }
    }

    private fun updateCandidate(
        candidateId: String,
        transform: (EnhancementCandidate) -> EnhancementCandidate,
    ) {
        _uiState.update { state ->
            val next = state.candidates.map { if (it.candidateId == candidateId) transform(it) else it }
            workspace.persistCandidates(next)
            state.copy(candidates = next)
        }
    }

    private fun syncModelItems() {
        val caps = _uiState.value.capabilities ?: return
        val items = modelManager.buildModelItems(caps, _uiState.value.config.modelId)
        _uiState.update {
            it.copy(
                modelItems = items,
                modelStorageBytes = modelManager.totalStorageUsedBytes(),
            )
        }
    }

    private fun computePreflight(
        chapters: List<CbzChapterItem>,
        cfg: EnhancementConfig,
    ): StoragePreflightResult? {
        if (chapters.isEmpty()) return null
        val total = chapters.sumOf { it.sizeBytes.coerceAtLeast(1L) }
        return workspace.preflightStorageCheck(total, cfg.scale, cfg.outputFormat)
    }

    private fun setStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }
}
