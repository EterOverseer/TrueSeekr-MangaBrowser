package com.example.process

import com.example.data.db.ProcessActivityLogEntity
import com.example.data.db.ProcessJobEntity
import com.example.data.repository.BrowserRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class RepositoryProcessPersistenceStore(
    private val repository: BrowserRepository,
) : ProcessPersistenceStore {
    override suspend fun upsertJob(job: ProcessJobEntity) = repository.upsertProcessJob(job)
    override suspend fun getJobById(jobId: String): ProcessJobEntity? = repository.getProcessJobById(jobId)
    override suspend fun getUnfinishedJobsOnce(): List<ProcessJobEntity> = repository.getUnfinishedProcessJobsOnce()
    override suspend fun getAllJobsOnce(): List<ProcessJobEntity> = repository.getAllProcessJobsOnce()
    override suspend fun pruneFinishedJobsOlderThan(cutoffUtcMs: Long): Int =
        repository.pruneFinishedProcessJobsOlderThan(cutoffUtcMs)

    override suspend fun clearFinishedJobs(): Int = repository.clearFinishedProcessJobs()
    override suspend fun insertLog(log: ProcessActivityLogEntity): Long = repository.insertProcessActivityLog(log)
    override suspend fun getRecentLogsOnce(limit: Int): List<ProcessActivityLogEntity> =
        repository.getRecentProcessActivityLogsOnce(limit)

    override suspend fun pruneLogsOlderThanPreservingUnfinished(cutoffUtcMs: Long): Int =
        repository.pruneProcessActivityLogsOlderThan(cutoffUtcMs)

    override suspend fun clearFinishedLogs(): Int = repository.clearFinishedProcessActivityLogs()
}

data class JobSubmissionRequest(
    val type: ProcessJobType,
    val displayName: String,
    val description: String = "",
    val sourceLocation: String = "",
    val destinationLocation: String = "",
    val totalItems: Int = 0,
    val supportsPause: Boolean = false,
    val isDestructive: Boolean = false,
    val dedupeKey: String = "",
    val resourceKeys: Set<String> = emptySet(),
    val retryPayloadJson: String = "",
    val isExclusiveDatabaseJob: Boolean = false,
    val onCancelRequested: (() -> Unit)? = null,
)

sealed interface JobSubmissionResult {
    data class Accepted(val job: ProcessJobRecord) : JobSubmissionResult
    data class DuplicateBlocked(val existingJobId: String, val reason: String) : JobSubmissionResult
    data class ResourceConflict(val conflictingResources: Set<String>, val reason: String) : JobSubmissionResult
    data class ConcurrencyLimitReached(val activeCount: Int, val reason: String) : JobSubmissionResult
}

/**
 * Centralized Global Process Center engine.
 *
 * Responsibilities:
 * - Tracks all background jobs with stable IDs and explicit lifecycle statuses.
 * - Prevents duplicate submissions and conflicting edits to the same files/resources.
 * - Enforces concurrency limits and exclusive database restore locking.
 * - Persists jobs and sanitized activity logs to Room (survives navigation and restarts).
 * - Supports honest checkpoint-based pause/resume ONLY when a job declares supportsPause = true.
 * - Guarantees Hide / Minimize / Close / Back NEVER cancel running jobs.
 */
class GlobalProcessCenter(
    private val store: ProcessPersistenceStore,
    private val scope: CoroutineScope,
    private val clockUtcMs: () -> Long = { System.currentTimeMillis() },
    private val maxConcurrentHeavyJobs: Int = 2,
    private val onNotificationSummaryChanged: ((ProcessCenterNotificationSummary) -> Unit)? = null,
) {
    private val _uiState = MutableStateFlow(ProcessCenterUiState())
    val uiState: StateFlow<ProcessCenterUiState> = _uiState.asStateFlow()

    private val mutex = Mutex()
    private val resourceLocks = ConcurrentHashMap<String, String>() // resourceKey -> jobId
    private val cancelCallbacks = ConcurrentHashMap<String, () -> Unit>()
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val pauseFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val recoveryDone = AtomicBoolean(false)

    @Volatile
    private var autoCollapseOnComplete: Boolean = true

    @Volatile
    private var logRetentionDays: Int = 90

    fun applyPreferences(
        autoCollapseOnComplete: Boolean,
        logRetentionDays: Int,
    ) {
        this.autoCollapseOnComplete = autoCollapseOnComplete
        this.logRetentionDays = logRetentionDays.coerceIn(7, 365)
    }

    /**
     * Loads persisted jobs/logs and safely marks any unfinished jobs left behind by an
     * abrupt app termination as NEEDS_ATTENTION (never assuming destructive ops succeeded).
     */
    suspend fun initializeAndRecoverOnStartup() {
        if (!recoveryDone.compareAndSet(false, true)) return
        val now = clockUtcMs()
        val unfinished = runCatching { store.getUnfinishedJobsOnce() }.getOrDefault(emptyList())
        for (entity in unfinished) {
            val recoveredStatus = ProcessJobStatus.NEEDS_ATTENTION
            val note = if (entity.isDestructive) {
                "Interrupted before completion. Please verify files before retrying."
            } else {
                "Interrupted before completion (previous status: ${entity.status})."
            }
            val updated = entity.copy(
                status = recoveredStatus.id,
                currentStage = "Needs Attention",
                errorMessage = if (entity.errorMessage.isBlank()) note else entity.errorMessage,
                updatedAtUtcMs = now,
                cancelRequested = false,
            )
            runCatching { store.upsertJob(updated) }
            runCatching {
                store.insertLog(
                    ProcessActivityLogEntity(
                        jobId = entity.jobId,
                        timestampUtcMs = now,
                        operationType = entity.jobType,
                        category = ProcessJobType.fromId(entity.jobType).logCategory.id,
                        severity = ProcessLogSeverity.WARNING.id,
                        sourceRef = entity.sourceLocation,
                        destinationRef = entity.destinationLocation,
                        fileName = entity.currentFile,
                        description = "Process recovered after restart: ${entity.displayName}",
                        result = recoveredStatus.label,
                        technicalDetails = note,
                    ),
                )
            }
        }
        runRetentionCleanup(now)
        refreshSnapshotFromStore()
    }

    suspend fun refreshSnapshotFromStore() {
        val jobs = runCatching { store.getAllJobsOnce().map(ProcessJobRecord::fromEntity) }.getOrDefault(emptyList())
        val logs = runCatching { store.getRecentLogsOnce(1000).map(ProcessActivityLogRecord::fromEntity) }.getOrDefault(emptyList())
        _uiState.update { state ->
            state.copy(
                jobs = jobs,
                logs = logs,
            )
        }
        emitNotificationSummary()
    }

    /**
     * Submits a new job synchronously into Room + UI state, enforcing deduplication,
     * resource-level locking, and concurrency caps.
     */
    suspend fun submitJob(request: JobSubmissionRequest): JobSubmissionResult = mutex.withLock {
        val currentJobs = _uiState.value.jobs
        val activeJobs = currentJobs.filter { it.status.isActive }

        // 1. Exclusive DB lock (Backup Import)
        val hasExclusiveRunning = activeJobs.any { it.type == ProcessJobType.IMPORT }
        if (hasExclusiveRunning) {
            return@withLock JobSubmissionResult.ConcurrencyLimitReached(
                activeCount = activeJobs.size,
                reason = "Wait for Backup Import to finish before starting another job.",
            )
        }
        if (request.isExclusiveDatabaseJob && activeJobs.isNotEmpty()) {
            return@withLock JobSubmissionResult.ConcurrencyLimitReached(
                activeCount = activeJobs.size,
                reason = "Cannot restore backup while other background jobs are active.",
            )
        }

        // 2. Deduplication guard (prevents double-tap duplicate jobs)
        val normalizedDedupe = request.dedupeKey.trim()
        if (normalizedDedupe.isNotEmpty()) {
            val duplicate = activeJobs.firstOrNull { it.dedupeKey == normalizedDedupe }
            if (duplicate != null) {
                return@withLock JobSubmissionResult.DuplicateBlocked(
                    existingJobId = duplicate.jobId,
                    reason = "${duplicate.displayName} is already running.",
                )
            }
        }

        // 3. File/resource locking (prevents conflicting edits on same files/folders)
        val cleanResources = request.resourceKeys
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        if (cleanResources.isNotEmpty()) {
            val conflicts = cleanResources.filter { key ->
                val holder = resourceLocks[key]
                holder != null && activeJobs.any { it.jobId == holder }
            }.toSet()
            if (conflicts.isNotEmpty()) {
                return@withLock JobSubmissionResult.ResourceConflict(
                    conflictingResources = conflicts,
                    reason = "Some selected files are already being modified by another job.",
                )
            }
        }

        // 4. Concurrency limit for heavy jobs
        if (request.type.isHeavy) {
            val activeHeavyCount = activeJobs.count { it.type.isHeavy }
            if (activeHeavyCount >= maxConcurrentHeavyJobs) {
                return@withLock JobSubmissionResult.ConcurrencyLimitReached(
                    activeCount = activeHeavyCount,
                    reason = "Maximum concurrent jobs ($maxConcurrentHeavyJobs) reached. Wait for a job to finish.",
                )
            }
        }

        val now = clockUtcMs()
        val jobId = "job_${now}_${UUID.randomUUID().toString().take(8)}"
        val record = ProcessJobRecord(
            jobId = jobId,
            type = request.type,
            displayName = request.displayName.trim().ifBlank { request.type.label },
            description = request.description,
            sourceLocation = request.sourceLocation,
            destinationLocation = request.destinationLocation,
            createdAtUtcMs = now,
            startedAtUtcMs = now,
            updatedAtUtcMs = now,
            status = ProcessJobStatus.RUNNING,
            currentStage = "Starting",
            progressPercent = if (request.totalItems > 0) 0 else null,
            completedItems = 0,
            totalItems = request.totalItems.coerceAtLeast(0),
            supportsPause = request.supportsPause,
            isDestructive = request.isDestructive,
            retryPayloadJson = request.retryPayloadJson,
            dedupeKey = normalizedDedupe,
        )

        cleanResources.forEach { key -> resourceLocks[key] = jobId }
        cancelFlags[jobId] = AtomicBoolean(false)
        pauseFlags[jobId] = AtomicBoolean(false)
        request.onCancelRequested?.let { cb -> cancelCallbacks[jobId] = cb }

        runCatching { store.upsertJob(record.toEntity()) }
        _uiState.update { state ->
            state.copy(
                jobs = listOf(record) + state.jobs.filterNot { it.jobId == jobId },
                isHidden = false,
            )
        }
        emitNotificationSummary()
        logEventInternal(
            jobId = jobId,
            type = request.type,
            severity = ProcessLogSeverity.INFO,
            sourceRef = request.sourceLocation,
            destinationRef = request.destinationLocation,
            description = "Started: ${record.displayName}",
            result = "Running",
            technicalDetails = buildString {
                if (request.totalItems > 0) append("totalItems=${request.totalItems} ")
                if (request.supportsPause) append("pausable=true ")
                if (request.isDestructive) append("destructive=true")
            }.trim(),
        )
        JobSubmissionResult.Accepted(record)
    }

    /**
     * Convenience helper for coordinators that should never throw or block if they only
     * want to report progress into Process Center. Returns null if rejected.
     */
    suspend fun startJobOrNull(request: JobSubmissionRequest): ProcessJobRecord? =
        when (val result = submitJob(request)) {
            is JobSubmissionResult.Accepted -> result.job
            is JobSubmissionResult.DuplicateBlocked -> {
                showFeedback(result.reason)
                null
            }
            is JobSubmissionResult.ResourceConflict -> {
                showFeedback(result.reason)
                null
            }
            is JobSubmissionResult.ConcurrencyLimitReached -> {
                showFeedback(result.reason)
                null
            }
        }

    fun registerCancelCallback(jobId: String, callback: () -> Unit) {
        cancelCallbacks[jobId] = callback
    }

    fun isCancelRequested(jobId: String): Boolean =
        cancelFlags[jobId]?.get() == true

    fun isPauseRequested(jobId: String): Boolean =
        pauseFlags[jobId]?.get() == true

    /**
     * Suspends safely at a checkpoint while the job is paused.
     * Throws [CancellationException] if the user cancels while paused.
     */
    suspend fun awaitIfPaused(jobId: String) {
        val pFlag = pauseFlags[jobId] ?: return
        if (!pFlag.get()) return
        updateJob(jobId) {
            if (it.status == ProcessJobStatus.PAUSE_REQUESTED || it.status == ProcessJobStatus.RUNNING) {
                it.copy(
                    status = ProcessJobStatus.PAUSED,
                    currentStage = "Paused",
                )
            } else {
                it
            }
        }
        logEvent(
            jobId = jobId,
            severity = ProcessLogSeverity.INFO,
            description = "Paused at safe checkpoint",
            result = "Paused",
        )
        while (pFlag.get()) {
            if (isCancelRequested(jobId)) {
                throw CancellationException("Cancelled while paused")
            }
            delay(180L)
        }
        if (isCancelRequested(jobId)) {
            throw CancellationException("Cancelled while resuming")
        }
        updateJob(jobId) {
            if (it.status == ProcessJobStatus.PAUSED || it.status == ProcessJobStatus.PAUSE_REQUESTED) {
                it.copy(
                    status = ProcessJobStatus.RUNNING,
                    currentStage = "Resuming",
                )
            } else {
                it
            }
        }
        logEvent(
            jobId = jobId,
            severity = ProcessLogSeverity.INFO,
            description = "Resumed from checkpoint",
            result = "Running",
        )
    }

    fun requestPause(jobId: String) {
        val job = _uiState.value.jobs.firstOrNull { it.jobId == jobId } ?: return
        if (!job.supportsPause || !job.status.isActive) return
        if (job.status == ProcessJobStatus.PAUSED || job.status == ProcessJobStatus.PAUSE_REQUESTED) return
        pauseFlags.getOrPut(jobId) { AtomicBoolean(false) }.set(true)
        scope.launch {
            updateJob(jobId) {
                it.copy(
                    status = ProcessJobStatus.PAUSE_REQUESTED,
                    currentStage = "Pausing after current item",
                )
            }
            logEvent(
                jobId = jobId,
                severity = ProcessLogSeverity.INFO,
                description = "Pause requested: ${job.displayName}",
                result = "Pause Requested",
            )
        }
    }

    fun requestResume(jobId: String) {
        val job = _uiState.value.jobs.firstOrNull { it.jobId == jobId } ?: return
        if (!job.supportsPause) return
        pauseFlags[jobId]?.set(false)
        scope.launch {
            updateJob(jobId) {
                if (it.status == ProcessJobStatus.PAUSED || it.status == ProcessJobStatus.PAUSE_REQUESTED) {
                    it.copy(
                        status = ProcessJobStatus.RUNNING,
                        currentStage = "Running",
                    )
                } else {
                    it
                }
            }
        }
    }

    /**
     * Only explicit user cancellation calls this.
     * Hide / Minimize / Close / Back MUST NEVER invoke this method.
     */
    fun requestCancel(jobId: String) {
        val job = _uiState.value.jobs.firstOrNull { it.jobId == jobId } ?: return
        if (!job.status.isActive) return
        cancelFlags.getOrPut(jobId) { AtomicBoolean(false) }.set(true)
        pauseFlags[jobId]?.set(false)
        cancelCallbacks[jobId]?.invoke()
        scope.launch {
            updateJob(jobId) {
                it.copy(
                    status = ProcessJobStatus.CANCEL_REQUESTED,
                    currentStage = "Cancelling safely",
                    cancelRequested = true,
                )
            }
            logEvent(
                jobId = jobId,
                severity = ProcessLogSeverity.WARNING,
                description = "Cancellation requested: ${job.displayName}",
                result = "Cancel Requested",
            )
        }
    }

    suspend fun updateProgress(
        jobId: String,
        completedItems: Int? = null,
        totalItems: Int? = null,
        failedItems: Int? = null,
        skippedItems: Int? = null,
        warningItems: Int? = null,
        currentStage: String? = null,
        currentFile: String? = null,
        progressPercent: Int? = null,
        checkpointJson: String? = null,
    ) {
        updateJob(jobId) { existing ->
            val nextTotal = totalItems ?: existing.totalItems
            val nextDone = completedItems ?: existing.completedItems
            val nextFailed = failedItems ?: existing.failedItems
            val nextSkipped = skippedItems ?: existing.skippedItems
            val nextWarn = warningItems ?: existing.warningItems
            val computedPct = progressPercent?.coerceIn(0, 100)
                ?: if (nextTotal > 0) {
                    (((nextDone + nextFailed + nextSkipped).toFloat() / nextTotal.toFloat()) * 100f)
                        .toInt()
                        .coerceIn(0, 100)
                } else {
                    null
                }
            existing.copy(
                completedItems = nextDone,
                totalItems = nextTotal,
                failedItems = nextFailed,
                skippedItems = nextSkipped,
                warningItems = nextWarn,
                currentStage = currentStage ?: existing.currentStage,
                currentFile = currentFile ?: existing.currentFile,
                progressPercent = computedPct,
                checkpointJson = checkpointJson ?: existing.checkpointJson,
            )
        }
    }

    suspend fun completeJob(
        jobId: String,
        finalStatus: ProcessJobStatus? = null,
        completedItems: Int? = null,
        totalItems: Int? = null,
        failedItems: Int? = null,
        skippedItems: Int? = null,
        warningItems: Int? = null,
        summaryMessage: String = "",
        errorMessage: String = "",
        retryPayloadJson: String? = null,
    ) {
        val now = clockUtcMs()
        var resolvedJob: ProcessJobRecord? = null
        mutex.withLock {
            val existing = _uiState.value.jobs.firstOrNull { it.jobId == jobId }
                ?: runCatching { store.getJobById(jobId)?.let(ProcessJobRecord::fromEntity) }.getOrNull()
                ?: return@withLock
            val nextDone = completedItems ?: existing.completedItems
            val nextTotal = totalItems ?: existing.totalItems
            val nextFailed = failedItems ?: existing.failedItems
            val nextSkipped = skippedItems ?: existing.skippedItems
            val nextWarn = warningItems ?: existing.warningItems
            val resolvedStatus = finalStatus ?: when {
                existing.cancelRequested || isCancelRequested(jobId) -> ProcessJobStatus.CANCELLED
                nextFailed > 0 && nextDone == 0 && errorMessage.isNotBlank() -> ProcessJobStatus.FAILED
                nextFailed > 0 || nextWarn > 0 -> ProcessJobStatus.COMPLETED_WITH_WARNINGS
                else -> ProcessJobStatus.COMPLETED
            }
            val finalPct = when {
                resolvedStatus == ProcessJobStatus.COMPLETED || resolvedStatus == ProcessJobStatus.COMPLETED_WITH_WARNINGS -> 100
                nextTotal > 0 -> (((nextDone + nextFailed + nextSkipped).toFloat() / nextTotal.toFloat()) * 100f)
                    .toInt()
                    .coerceIn(0, 100)
                else -> existing.progressPercent
            }
            val updated = existing.copy(
                status = resolvedStatus,
                completedItems = nextDone,
                totalItems = nextTotal,
                failedItems = nextFailed,
                skippedItems = nextSkipped,
                warningItems = nextWarn,
                progressPercent = finalPct,
                currentStage = resolvedStatus.label,
                errorMessage = LogSanitizer.sanitize(errorMessage),
                retryPayloadJson = retryPayloadJson ?: existing.retryPayloadJson,
                completedAtUtcMs = now,
                updatedAtUtcMs = now,
            )
            resolvedJob = updated
            runCatching { store.upsertJob(updated.toEntity()) }
            releaseResourcesForJob(jobId)
            _uiState.update { state ->
                val remainingActive = state.jobs.filter { it.jobId != jobId && it.status.isActive }
                val shouldCollapse = autoCollapseOnComplete &&
                    remainingActive.isEmpty() &&
                    resolvedStatus == ProcessJobStatus.COMPLETED
                state.copy(
                    jobs = state.jobs.map { if (it.jobId == jobId) updated else it },
                    unreadWarningCount = state.unreadWarningCount + if (resolvedStatus == ProcessJobStatus.COMPLETED_WITH_WARNINGS) 1 else 0,
                    unreadErrorCount = state.unreadErrorCount + if (resolvedStatus == ProcessJobStatus.FAILED) 1 else 0,
                    lastCompletedBannerJobName = if (resolvedStatus == ProcessJobStatus.COMPLETED) updated.displayName else state.lastCompletedBannerJobName,
                    isExpanded = if (shouldCollapse) false else state.isExpanded,
                )
            }
        }
        val finished = resolvedJob ?: return
        val sev = when (finished.status) {
            ProcessJobStatus.COMPLETED -> ProcessLogSeverity.SUCCESS
            ProcessJobStatus.COMPLETED_WITH_WARNINGS, ProcessJobStatus.CANCELLED -> ProcessLogSeverity.WARNING
            ProcessJobStatus.FAILED, ProcessJobStatus.NEEDS_ATTENTION -> ProcessLogSeverity.ERROR
            else -> ProcessLogSeverity.INFO
        }
        logEventInternal(
            jobId = finished.jobId,
            type = finished.type,
            severity = sev,
            sourceRef = finished.sourceLocation,
            destinationRef = finished.destinationLocation,
            description = summaryMessage.ifBlank { "${finished.displayName}: ${finished.status.label}" },
            result = finished.status.label,
            technicalDetails = "completed=${finished.completedItems}, failed=${finished.failedItems}, skipped=${finished.skippedItems}, warnings=${finished.warningItems}, duration=${ProcessTimestampFormatter.formatDuration(finished.durationMs)}" +
                if (finished.errorMessage.isNotBlank()) " | error=${finished.errorMessage}" else "",
        )
        emitNotificationSummary()
    }

    suspend fun logEvent(
        jobId: String = "",
        type: ProcessJobType? = null,
        category: ProcessLogCategory? = null,
        severity: ProcessLogSeverity = ProcessLogSeverity.INFO,
        sourceRef: String = "",
        destinationRef: String = "",
        fileName: String = "",
        description: String,
        result: String = "",
        technicalDetails: String = "",
    ) {
        val resolvedType = type ?: _uiState.value.jobs.firstOrNull { it.jobId == jobId }?.type ?: ProcessJobType.SCAN
        logEventInternal(
            jobId = jobId,
            type = resolvedType,
            category = category ?: resolvedType.logCategory,
            severity = severity,
            sourceRef = sourceRef,
            destinationRef = destinationRef,
            fileName = fileName,
            description = description,
            result = result,
            technicalDetails = technicalDetails,
        )
    }

    fun logEventAsync(
        jobId: String = "",
        type: ProcessJobType? = null,
        category: ProcessLogCategory? = null,
        severity: ProcessLogSeverity = ProcessLogSeverity.INFO,
        sourceRef: String = "",
        destinationRef: String = "",
        fileName: String = "",
        description: String,
        result: String = "",
        technicalDetails: String = "",
    ) {
        scope.launch(Dispatchers.IO) {
            logEvent(
                jobId = jobId,
                type = type,
                category = category,
                severity = severity,
                sourceRef = sourceRef,
                destinationRef = destinationRef,
                fileName = fileName,
                description = description,
                result = result,
                technicalDetails = technicalDetails,
            )
        }
    }

    suspend fun runRetentionCleanup(nowUtcMs: Long = clockUtcMs()) {
        val cutoff = nowUtcMs - (logRetentionDays.toLong() * 24L * 60L * 60L * 1000L)
        runCatching { store.pruneLogsOlderThanPreservingUnfinished(cutoff) }
        runCatching { store.pruneFinishedJobsOlderThan(cutoff) }
    }

    suspend fun clearFinishedLogs() {
        runCatching { store.clearFinishedLogs() }
        refreshSnapshotFromStore()
        showFeedback("Cleared logs for finished jobs")
    }

    suspend fun clearFinishedHistory() {
        runCatching { store.clearFinishedJobs() }
        refreshSnapshotFromStore()
        showFeedback("Cleared completed job history")
    }

    fun buildExportLogsText(logs: List<ProcessActivityLogRecord> = _uiState.value.filteredLogs()): String {
        val header = buildString {
            appendLine("# TrueSeekr Browser — Activity Logs Export")
            appendLine("# Exported: ${ProcessTimestampFormatter.formatLocalFull(clockUtcMs())}")
            appendLine("# Entries: ${logs.size}")
            appendLine()
        }
        val body = logs.joinToString(separator = "\n") { log ->
            val time = ProcessTimestampFormatter.formatLocalFull(log.timestampUtcMs)
            val details = buildString {
                append("[$time] [${log.severity.shortLabel}] [${log.operationType.label}]")
                if (log.jobId.isNotBlank()) append(" (${log.jobId})")
                append(" ${LogSanitizer.sanitize(log.description)}")
                if (log.fileName.isNotBlank()) append(" | file=${log.fileName}")
                if (log.sourceRef.isNotBlank()) append(" | src=${LogSanitizer.sanitize(log.sourceRef)}")
                if (log.destinationRef.isNotBlank()) append(" | dst=${LogSanitizer.sanitize(log.destinationRef)}")
                if (log.result.isNotBlank()) append(" | result=${LogSanitizer.sanitize(log.result)}")
                if (log.technicalDetails.isNotBlank()) append(" | detail=${LogSanitizer.sanitize(log.technicalDetails)}")
            }
            details
        }
        return header + body + "\n"
    }

    // ---- UI State Controls (NONE of these cancel jobs) ----

    fun expandPanel(tab: ProcessPanelTab = _uiState.value.selectedTab) {
        _uiState.update {
            it.copy(
                isExpanded = true,
                isHidden = false,
                selectedTab = tab,
                unreadWarningCount = if (tab == ProcessPanelTab.LOGS || tab == ProcessPanelTab.HISTORY) 0 else it.unreadWarningCount,
                unreadErrorCount = if (tab == ProcessPanelTab.LOGS || tab == ProcessPanelTab.HISTORY) 0 else it.unreadErrorCount,
            )
        }
    }

    fun minimizePanel() {
        _uiState.update { it.copy(isExpanded = false, isHidden = false) }
    }

    fun closePanel() {
        _uiState.update {
            it.copy(
                isExpanded = false,
                selectedLogDetail = null,
                selectedHistoryJobId = null,
            )
        }
    }

    fun hideOverlay() {
        _uiState.update {
            it.copy(
                isExpanded = false,
                isHidden = true,
                selectedLogDetail = null,
            )
        }
    }

    fun revealOverlay() {
        _uiState.update { it.copy(isHidden = false) }
    }

    fun selectTab(tab: ProcessPanelTab) {
        _uiState.update {
            it.copy(
                selectedTab = tab,
                unreadWarningCount = if (tab == ProcessPanelTab.LOGS || tab == ProcessPanelTab.HISTORY) 0 else it.unreadWarningCount,
                unreadErrorCount = if (tab == ProcessPanelTab.LOGS || tab == ProcessPanelTab.HISTORY) 0 else it.unreadErrorCount,
            )
        }
    }

    fun toggleExpandedJob(jobId: String) {
        _uiState.update {
            it.copy(expandedJobId = if (it.expandedJobId == jobId) null else jobId)
        }
    }

    fun openLogsForJob(jobId: String) {
        _uiState.update {
            it.copy(
                isExpanded = true,
                isHidden = false,
                selectedTab = ProcessPanelTab.LOGS,
                filterByJobId = jobId,
                logFilter = ProcessLogFilter.ALL,
            )
        }
    }

    fun clearJobLogFilter() {
        _uiState.update { it.copy(filterByJobId = null) }
    }

    fun updateLogFilter(filter: ProcessLogFilter) {
        _uiState.update { it.copy(logFilter = filter) }
    }

    fun updateLogSearch(query: String) {
        _uiState.update { it.copy(logSearchQuery = query) }
    }

    fun toggleShowDebugLogs() {
        _uiState.update { it.copy(showDebugLogs = !it.showDebugLogs) }
    }

    fun showLogDetail(log: ProcessActivityLogRecord?) {
        _uiState.update { it.copy(selectedLogDetail = log) }
    }

    fun showHistoryJobDetail(jobId: String?) {
        _uiState.update { it.copy(selectedHistoryJobId = jobId) }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = "") }
    }

    fun showFeedback(message: String) {
        _uiState.update { it.copy(feedbackMessage = message) }
    }

    private suspend fun updateJob(
        jobId: String,
        transform: (ProcessJobRecord) -> ProcessJobRecord,
    ) {
        val now = clockUtcMs()
        mutex.withLock {
            val existing = _uiState.value.jobs.firstOrNull { it.jobId == jobId } ?: return@withLock
            val updated = transform(existing).copy(updatedAtUtcMs = now)
            if (updated == existing) return@withLock
            runCatching { store.upsertJob(updated.toEntity()) }
            _uiState.update { state ->
                state.copy(jobs = state.jobs.map { if (it.jobId == jobId) updated else it })
            }
        }
        emitNotificationSummary()
    }

    private suspend fun logEventInternal(
        jobId: String,
        type: ProcessJobType,
        category: ProcessLogCategory = type.logCategory,
        severity: ProcessLogSeverity,
        sourceRef: String = "",
        destinationRef: String = "",
        fileName: String = "",
        description: String,
        result: String = "",
        technicalDetails: String = "",
    ) {
        val now = clockUtcMs()
        val sanitized = ProcessActivityLogRecord(
            jobId = jobId,
            timestampUtcMs = now,
            operationType = type,
            category = category,
            severity = severity,
            sourceRef = LogSanitizer.sanitize(sourceRef),
            destinationRef = LogSanitizer.sanitize(destinationRef),
            fileName = fileName,
            description = LogSanitizer.sanitize(description),
            result = LogSanitizer.sanitize(result),
            technicalDetails = LogSanitizer.sanitize(technicalDetails),
        )
        val insertedId = runCatching { store.insertLog(sanitized.toEntity()) }.getOrDefault(0L)
        val finalRecord = sanitized.copy(id = insertedId)
        _uiState.update { state ->
            state.copy(
                logs = (listOf(finalRecord) + state.logs).take(1000),
            )
        }
    }

    private fun releaseResourcesForJob(jobId: String) {
        val toRemove = resourceLocks.entries.filter { it.value == jobId }.map { it.key }
        toRemove.forEach { resourceLocks.remove(it, jobId) }
        cancelCallbacks.remove(jobId)
        cancelFlags.remove(jobId)
        pauseFlags.remove(jobId)
    }

    private fun emitNotificationSummary() {
        val listener = onNotificationSummaryChanged ?: return
        val snapshot = _uiState.value
        val active = snapshot.jobs.filter { it.status.isActive }
        val primary = snapshot.primaryActiveJob
        val overallPct = snapshot.overallProgressFraction?.let { (it * 100f).toInt().coerceIn(0, 100) }
        listener(
            ProcessCenterNotificationSummary(
                hasActiveJobs = active.isNotEmpty(),
                activeCount = active.size,
                primaryJobId = primary?.jobId.orEmpty(),
                primaryTitle = primary?.displayName.orEmpty(),
                stageOrFile = primary?.currentFile?.ifBlank { primary.currentStage }.orEmpty(),
                completedItems = primary?.completedItems ?: 0,
                totalItems = primary?.totalItems ?: 0,
                progressPercent = if (active.size > 1) overallPct else primary?.progressPercent,
            ),
        )
    }
}
