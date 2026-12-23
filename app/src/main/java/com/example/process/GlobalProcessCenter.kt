package com.example.process

import com.example.data.db.ProcessActivityLogEntity
import com.example.data.db.ProcessJobEntity
import com.example.data.db.ProcessWorkflowStepEntity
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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
    override suspend fun upsertWorkflowStep(step: ProcessWorkflowStepEntity) =
        repository.upsertProcessWorkflowStep(step)
    override suspend fun upsertWorkflowSteps(steps: List<ProcessWorkflowStepEntity>) =
        repository.upsertProcessWorkflowSteps(steps)
    override suspend fun getAllWorkflowStepsOnce(): List<ProcessWorkflowStepEntity> =
        repository.getAllProcessWorkflowStepsOnce()
    override suspend fun getWorkflowStepsForJobOnce(jobId: String): List<ProcessWorkflowStepEntity> =
        repository.getProcessWorkflowStepsForJobOnce(jobId)
    override suspend fun clearWorkflowStepsForJob(jobId: String) =
        repository.clearProcessWorkflowStepsForJob(jobId)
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
    val lockMode: JobLockMode = JobLockMode.WRITE,
    val priority: JobPriority? = null,
    val allowQueueing: Boolean = false,
    val onRetryRequested: (() -> Unit)? = null,
    val onDispatched: (suspend (ProcessJobRecord) -> Unit)? = null,
    val onCancelRequested: (() -> Unit)? = null,
)

sealed interface JobSubmissionResult {
    data class Accepted(val job: ProcessJobRecord) : JobSubmissionResult
    data class Queued(val job: ProcessJobRecord, val reason: String) : JobSubmissionResult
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
    val lockManager = JobResourceLockManager()
    private val cancelCallbacks = ConcurrentHashMap<String, () -> Unit>()
    private val retryCallbacks = ConcurrentHashMap<String, () -> Unit>()
    private val workflowContinueCallbacks = ConcurrentHashMap<String, () -> Unit>()
    private val queuedSubmissions = ConcurrentHashMap<String, JobSubmissionRequest>()
    private val jobPrioritiesMap = ConcurrentHashMap<String, JobPriority>()
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val pauseFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val recoveryDone = AtomicBoolean(false)

    @Volatile
    private var autoCollapseOnComplete: Boolean = true

    @Volatile
    private var logRetentionDays: Int = 90

    @Volatile
    private var schedulerPolicy: JobConcurrencyPolicy = JobConcurrencyPolicy(
        maxLargeArchiveJobs = maxConcurrentHeavyJobs.coerceAtLeast(1),
    )

    @Volatile
    private var notificationsEnabled: Boolean = true

    fun applyPreferences(
        autoCollapseOnComplete: Boolean,
        logRetentionDays: Int,
        policy: JobConcurrencyPolicy? = null,
        notificationsEnabled: Boolean = this.notificationsEnabled,
    ) {
        this.autoCollapseOnComplete = autoCollapseOnComplete
        this.logRetentionDays = logRetentionDays.coerceIn(7, 365)
        this.notificationsEnabled = notificationsEnabled
        if (policy != null) {
            this.schedulerPolicy = policy.normalized()
            _uiState.update { it.copy(schedulerPolicy = this.schedulerPolicy) }
        }
    }

    fun currentPolicy(): JobConcurrencyPolicy = schedulerPolicy
    fun areNotificationsEnabled(): Boolean = notificationsEnabled

    /**
     * Loads persisted jobs/logs and safely marks any unfinished jobs left behind by an
     * abrupt app termination as NEEDS_ATTENTION (never assuming destructive ops succeeded).
     */
    suspend fun initializeAndRecoverOnStartup() {
        if (!recoveryDone.compareAndSet(false, true)) return
        val now = clockUtcMs()
        // Clear any stale locks from a previous process crash
        lockManager.clearAll()
        val unfinished = runCatching { store.getUnfinishedJobsOnce() }.getOrDefault(emptyList())
        for (entity in unfinished) {
            // A user checkpoint is deliberately durable and must not be recovered as an interrupted worker.
            if (entity.status == ProcessJobStatus.WAITING_FOR_USER.id) continue
            val recoveredStatus = if (entity.isDestructive) {
                ProcessJobStatus.NEEDS_ATTENTION
            } else {
                ProcessJobStatus.INTERRUPTED
            }
            val note = if (entity.isDestructive) {
                "Interrupted before completion. Please verify files before retrying."
            } else {
                "Interrupted before completion (previous status: ${entity.status})."
            }
            val updated = entity.copy(
                status = recoveredStatus.id,
                currentStage = recoveredStatus.label,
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
        val workflowSteps = runCatching { store.getAllWorkflowStepsOnce().map(ProcessWorkflowStepRecord::fromEntity) }
            .getOrDefault(emptyList())
            .groupBy { it.jobId }
        val activeIds = jobs.filter { it.status.isActive }.map { it.jobId }.toSet()
        lockManager.pruneStaleLocks(activeIds)
        _uiState.update { state ->
            state.copy(
                jobs = jobs,
                logs = logs,
                workflowStepsByJobId = workflowSteps,
                activeLocks = lockManager.allLocks(),
                retryableJobIds = retryCallbacks.keys.toSet(),
                jobPriorities = jobPrioritiesMap.toMap(),
                schedulerPolicy = schedulerPolicy,
            )
        }
        emitNotificationSummary()
    }

    /**
     * Submits a new job into the centralized Global Job Scheduler (Room + UI state),
     * enforcing deduplication, hierarchical read/write resource locking, exclusive
     * database locking, priority ordering, and per-category concurrency caps.
     *
     * When [JobSubmissionRequest.allowQueueing] is true, over-capacity or conflicting
     * jobs are placed in QUEUED / WAITING_FOR_RESOURCE and dispatched automatically
     * once locks and concurrency slots become available.
     */
    suspend fun submitJob(request: JobSubmissionRequest): JobSubmissionResult = mutex.withLock {
        val currentJobs = _uiState.value.jobs
        val activeJobs = currentJobs.filter { it.status.isActive }
        val runningJobs = activeJobs.filter {
            it.status != ProcessJobStatus.PENDING &&
                it.status != ProcessJobStatus.QUEUED &&
                it.status != ProcessJobStatus.WAITING_FOR_RESOURCE &&
                it.status != ProcessJobStatus.WAITING_FOR_USER
        }
        val activeIds = runningJobs.map { it.jobId }.toSet()
        lockManager.pruneStaleLocks(activeIds)

        val priority = request.priority ?: JobPriorityManager.defaultPriorityFor(request.type, schedulerPolicy)

        // 1. Deduplication guard (prevents accidental duplicate jobs across active + queued)
        val normalizedDedupe = request.dedupeKey.trim()
        if (normalizedDedupe.isNotEmpty()) {
            val duplicate = activeJobs.firstOrNull { it.dedupeKey == normalizedDedupe }
            if (duplicate != null) {
                return@withLock JobSubmissionResult.DuplicateBlocked(
                    existingJobId = duplicate.jobId,
                    reason = "${duplicate.displayName} is already active (${duplicate.status.label}).",
                )
            }
        }

        // 2. Determine whether job can start immediately or must queue / wait for resource
        val exclusiveBlocker = when {
            runningJobs.any { it.type == ProcessJobType.IMPORT } ->
                "Wait for Backup Import to finish before starting another job."
            request.isExclusiveDatabaseJob && runningJobs.isNotEmpty() ->
                "Cannot restore backup while other background jobs are active."
            else -> null
        }

        val normalizedResources = request.resourceKeys
            .map { lockManager.normalizeKey(it) }
            .filter { it.isNotEmpty() }
            .toSet()

        val tempJobId = "job_${clockUtcMs()}_${UUID.randomUUID().toString().take(8)}"
        val lockCheck = if (normalizedResources.isNotEmpty()) {
            lockManager.checkConflicts(
                jobId = tempJobId,
                resources = normalizedResources,
                mode = request.lockMode,
                activeJobIds = activeIds,
            )
        } else {
            LockAcquisitionResult(acquired = true)
        }

        val categoryLimit = schedulerPolicy.limitFor(request.type)
        val activeSameCategory = runningJobs.count { it.type == request.type }
        val activeHeavyCount = runningJobs.count { it.type.isHeavy }
        val concurrencyBlocker = when {
            exclusiveBlocker != null -> exclusiveBlocker
            activeSameCategory >= categoryLimit ->
                "Maximum concurrent ${request.type.label} jobs ($categoryLimit) reached."
            request.type.isHeavy && activeHeavyCount >= maxConcurrentHeavyJobs ->
                "Maximum concurrent jobs ($maxConcurrentHeavyJobs) reached. Wait for a job to finish."
            else -> null
        }

        val canRunNow = concurrencyBlocker == null && lockCheck.acquired

        if (!canRunNow) {
            if (!request.allowQueueing) {
                return@withLock when {
                    exclusiveBlocker != null ->
                        JobSubmissionResult.ConcurrencyLimitReached(runningJobs.size, exclusiveBlocker)
                    !lockCheck.acquired ->
                        JobSubmissionResult.ResourceConflict(
                            conflictingResources = lockCheck.conflictingResources,
                            reason = "Some selected files or folders are locked by another active job.",
                        )
                    else ->
                        JobSubmissionResult.ConcurrencyLimitReached(
                            activeCount = activeHeavyCount.coerceAtLeast(activeSameCategory),
                            reason = concurrencyBlocker ?: "Concurrency limit reached.",
                        )
                }
            }

            // Enqueue in the centralized scheduler queue
            val now = clockUtcMs()
            val queuedStatus = if (!lockCheck.acquired) {
                ProcessJobStatus.WAITING_FOR_RESOURCE
            } else {
                ProcessJobStatus.QUEUED
            }
            val waitReason = when {
                !lockCheck.acquired -> "Waiting for resource lock (${lockCheck.conflictingResources.size} conflict)"
                else -> concurrencyBlocker ?: "Queued"
            }
            val queuedRecord = ProcessJobRecord(
                jobId = tempJobId,
                type = request.type,
                displayName = request.displayName.trim().ifBlank { request.type.label },
                description = request.description,
                sourceLocation = request.sourceLocation,
                destinationLocation = request.destinationLocation,
                createdAtUtcMs = now,
                startedAtUtcMs = 0L,
                updatedAtUtcMs = now,
                status = queuedStatus,
                currentStage = waitReason,
                progressPercent = if (request.totalItems > 0) 0 else null,
                completedItems = 0,
                totalItems = request.totalItems.coerceAtLeast(0),
                supportsPause = request.supportsPause,
                isDestructive = request.isDestructive,
                retryPayloadJson = request.retryPayloadJson,
                dedupeKey = normalizedDedupe,
            )
            queuedSubmissions[tempJobId] = request
            jobPrioritiesMap[tempJobId] = priority
            cancelFlags[tempJobId] = AtomicBoolean(false)
            pauseFlags[tempJobId] = AtomicBoolean(false)
            request.onCancelRequested?.let { cb -> cancelCallbacks[tempJobId] = cb }
            request.onRetryRequested?.let { cb -> retryCallbacks[tempJobId] = cb }
            runCatching { store.upsertJob(queuedRecord.toEntity()) }
            _uiState.update { state ->
                state.copy(
                    jobs = listOf(queuedRecord) + state.jobs.filterNot { it.jobId == tempJobId },
                    isHidden = false,
                    activeLocks = lockManager.allLocks(),
                    retryableJobIds = retryCallbacks.keys.toSet(),
                    jobPriorities = jobPrioritiesMap.toMap(),
                )
            }
            emitNotificationSummary()
            logEventInternal(
                jobId = tempJobId,
                type = request.type,
                severity = ProcessLogSeverity.INFO,
                sourceRef = request.sourceLocation,
                destinationRef = request.destinationLocation,
                description = "Queued: ${queuedRecord.displayName} ($waitReason)",
                result = queuedStatus.label,
                technicalDetails = "priority=${priority.label}, lockMode=${request.lockMode.label}",
            )
            return@withLock JobSubmissionResult.Queued(queuedRecord, waitReason)
        }

        val now = clockUtcMs()
        val record = ProcessJobRecord(
            jobId = tempJobId,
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

        if (normalizedResources.isNotEmpty()) {
            lockManager.tryAcquire(
                jobId = tempJobId,
                resources = normalizedResources,
                mode = request.lockMode,
                activeJobIds = activeIds + tempJobId,
                nowUtcMs = now,
            )
        }
        jobPrioritiesMap[tempJobId] = priority
        cancelFlags[tempJobId] = AtomicBoolean(false)
        pauseFlags[tempJobId] = AtomicBoolean(false)
        request.onCancelRequested?.let { cb -> cancelCallbacks[tempJobId] = cb }
        request.onRetryRequested?.let { cb -> retryCallbacks[tempJobId] = cb }

        runCatching { store.upsertJob(record.toEntity()) }
        _uiState.update { state ->
            state.copy(
                jobs = listOf(record) + state.jobs.filterNot { it.jobId == tempJobId },
                isHidden = false,
                activeLocks = lockManager.allLocks(),
                retryableJobIds = retryCallbacks.keys.toSet(),
                jobPriorities = jobPrioritiesMap.toMap(),
            )
        }
        emitNotificationSummary()
        logEventInternal(
            jobId = tempJobId,
            type = request.type,
            severity = ProcessLogSeverity.INFO,
            sourceRef = request.sourceLocation,
            destinationRef = request.destinationLocation,
            description = "Started: ${record.displayName}",
            result = "Running",
            technicalDetails = buildString {
                if (request.totalItems > 0) append("totalItems=${request.totalItems} ")
                if (request.supportsPause) append("pausable=true ")
                if (request.isDestructive) append("destructive=true ")
                append("priority=${priority.label} lockMode=${request.lockMode.label}")
            }.trim(),
        )
        JobSubmissionResult.Accepted(record)
    }

    /**
     * Convenience helper for coordinators that should never throw or block if they only
     * want to report progress into Process Center. Returns null if rejected or queued.
     */
    suspend fun startJobOrNull(request: JobSubmissionRequest): ProcessJobRecord? =
        when (val result = submitJob(request)) {
            is JobSubmissionResult.Accepted -> result.job
            is JobSubmissionResult.Queued -> {
                showFeedback(result.reason)
                null
            }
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

    /**
     * Upgrades or adds resource locks for an already running job (for example when
     * Quick CBZ Converter transitions from READ-locked scanning to WRITE-locked conversion).
     */
    suspend fun acquireAdditionalLocks(
        jobId: String,
        resources: Set<String>,
        mode: JobLockMode,
    ): LockAcquisitionResult = mutex.withLock {
        val activeIds = _uiState.value.jobs.filter {
            it.status.isActive &&
                it.status != ProcessJobStatus.PENDING &&
                it.status != ProcessJobStatus.QUEUED &&
                it.status != ProcessJobStatus.WAITING_FOR_RESOURCE &&
                it.status != ProcessJobStatus.WAITING_FOR_USER
        }.map { it.jobId }.toSet()
        val res = lockManager.upgradeOrAddLocks(
            jobId = jobId,
            resources = resources,
            mode = mode,
            activeJobIds = activeIds + jobId,
            nowUtcMs = clockUtcMs(),
        )
        if (res.acquired) {
            _uiState.update { it.copy(activeLocks = lockManager.allLocks()) }
        }
        res
    }

    suspend fun defineWorkflow(
        jobId: String,
        steps: List<ProcessWorkflowStepSpec>,
        currentStepKey: String? = steps.firstOrNull()?.key,
    ): Boolean {
        if (_uiState.value.jobs.none { it.jobId == jobId }) return false
        require(steps.map { it.key }.distinct().size == steps.size) { "Workflow step keys must be unique" }
        val now = clockUtcMs()
        val records = steps.mapIndexed { index, spec ->
            ProcessWorkflowStepRecord(
                jobId = jobId,
                key = spec.key,
                orderIndex = index,
                title = spec.title,
                description = spec.description,
                status = if (spec.key == currentStepKey) {
                    ProcessWorkflowStepStatus.CURRENT
                } else {
                    ProcessWorkflowStepStatus.PENDING
                },
                requiresUserAction = spec.requiresUserAction,
                updatedAtUtcMs = now,
            )
        }
        store.clearWorkflowStepsForJob(jobId)
        if (records.isNotEmpty()) store.upsertWorkflowSteps(records.map { it.toEntity() })
        _uiState.update { state ->
            state.copy(workflowStepsByJobId = state.workflowStepsByJobId + (jobId to records))
        }
        return true
    }

    suspend fun updateWorkflowStep(
        jobId: String,
        stepKey: String,
        status: ProcessWorkflowStepStatus,
        description: String? = null,
        checkpointJson: String? = null,
    ): Boolean {
        val existing = _uiState.value.workflowStepsByJobId[jobId].orEmpty()
            .firstOrNull { it.key == stepKey } ?: return false
        val updated = existing.copy(
            status = status,
            description = description ?: existing.description,
            checkpointJson = checkpointJson ?: existing.checkpointJson,
            updatedAtUtcMs = clockUtcMs(),
        )
        store.upsertWorkflowStep(updated.toEntity())
        _uiState.update { state ->
            val current = state.workflowStepsByJobId[jobId].orEmpty()
            state.copy(workflowStepsByJobId = state.workflowStepsByJobId + (jobId to current.map {
                if (it.key == stepKey) updated else it
            }))
        }
        return true
    }

    suspend fun waitForUser(
        jobId: String,
        completedStepKey: String,
        waitingStepKey: String,
        stageLabel: String,
        checkpointJson: String = "",
    ): Boolean {
        val steps = _uiState.value.workflowStepsByJobId[jobId].orEmpty()
        if (steps.none { it.key == completedStepKey } || steps.none { it.key == waitingStepKey }) return false
        val currentJob = _uiState.value.jobs.firstOrNull { it.jobId == jobId } ?: return false
        if (!currentJob.status.isActive || currentJob.status == ProcessJobStatus.WAITING_FOR_USER) return false

        updateWorkflowStep(jobId, completedStepKey, ProcessWorkflowStepStatus.COMPLETED)
        updateWorkflowStep(
            jobId,
            waitingStepKey,
            ProcessWorkflowStepStatus.WAITING_FOR_USER,
            description = stageLabel,
            checkpointJson = checkpointJson,
        )

        // Drop all held file/folder locks while awaiting a user decision, but keep the job
        // and its continuation callback in Process Center.
        pauseFlags[jobId]?.set(false)
        lockManager.releaseForJob(jobId)
        _uiState.update { it.copy(activeLocks = lockManager.allLocks()) }
        updateJob(jobId) {
            it.copy(
                status = ProcessJobStatus.WAITING_FOR_USER,
                currentStage = stageLabel,
                currentFile = "",
                checkpointJson = checkpointJson.ifBlank { it.checkpointJson },
                cancelRequested = false,
                completedAtUtcMs = 0L,
            )
        }
        logEvent(
            jobId = jobId,
            severity = ProcessLogSeverity.INFO,
            description = "${currentJob.displayName} is waiting for user action: $stageLabel",
            result = ProcessJobStatus.WAITING_FOR_USER.label,
        )
        return true
    }

    suspend fun resumeWorkflowStep(
        jobId: String,
        stepKey: String,
        stageLabel: String,
        resourceKeys: Set<String> = emptySet(),
        lockMode: JobLockMode = JobLockMode.WRITE,
        supportsPause: Boolean? = null,
        isDestructive: Boolean? = null,
    ): Boolean {
        val job = _uiState.value.jobs.firstOrNull { it.jobId == jobId } ?: return false
        if (job.status != ProcessJobStatus.WAITING_FOR_USER) return false
        val workflowSteps = _uiState.value.workflowStepsByJobId[jobId].orEmpty()
        if (workflowSteps.none { it.key == stepKey }) return false
        if (resourceKeys.isNotEmpty()) {
            val lock = acquireAdditionalLocks(jobId, resourceKeys, lockMode)
            if (!lock.acquired) {
                showFeedback("Cannot continue: selected files or folders are locked by another job.")
                return false
            }
        }
        workflowSteps.firstOrNull {
            it.status == ProcessWorkflowStepStatus.WAITING_FOR_USER && it.key != stepKey
        }?.let { waitingStep ->
            updateWorkflowStep(
                jobId,
                waitingStep.key,
                ProcessWorkflowStepStatus.COMPLETED,
                description = waitingStep.description,
            )
        }
        if (!updateWorkflowStep(jobId, stepKey, ProcessWorkflowStepStatus.CURRENT)) return false
        updateJob(jobId) {
            it.copy(
                status = ProcessJobStatus.RUNNING,
                currentStage = stageLabel,
                startedAtUtcMs = if (it.startedAtUtcMs > 0L) it.startedAtUtcMs else clockUtcMs(),
                completedAtUtcMs = 0L,
                cancelRequested = false,
                errorMessage = "",
                supportsPause = supportsPause ?: it.supportsPause,
                isDestructive = isDestructive ?: it.isDestructive,
            )
        }
        logEvent(
            jobId = jobId,
            severity = ProcessLogSeverity.INFO,
            description = "Workflow resumed by user: $stageLabel",
            result = ProcessJobStatus.RUNNING.label,
        )
        emitNotificationSummary()
        return true
    }

    suspend fun finishWorkflowStep(
        jobId: String,
        stepKey: String,
        finalStatus: ProcessWorkflowStepStatus = ProcessWorkflowStepStatus.COMPLETED,
        description: String? = null,
    ) {
        updateWorkflowStep(jobId, stepKey, finalStatus, description)
    }

    fun registerWorkflowContinueHandler(jobId: String, handler: () -> Unit) {
        workflowContinueCallbacks[jobId] = handler
    }

    fun requestWorkflowContinue(jobId: String): Boolean {
        val job = _uiState.value.jobs.firstOrNull { it.jobId == jobId } ?: return false
        if (job.status != ProcessJobStatus.WAITING_FOR_USER) return false
        val handler = workflowContinueCallbacks[jobId] ?: return false
        handler.invoke()
        return true
    }

    /**
     * Transitions a job status safely using [JobStateMachine].
     */
    suspend fun transitionJobStatus(
        jobId: String,
        targetStatus: ProcessJobStatus,
        stageLabel: String? = null,
    ) {
        updateJob(jobId) { existing ->
            val next = JobStateMachine.coerceTransition(existing.status, targetStatus)
            existing.copy(
                status = next,
                currentStage = stageLabel ?: existing.currentStage,
            )
        }
    }

    fun registerRetryHandler(jobId: String, handler: () -> Unit) {
        retryCallbacks[jobId] = handler
        _uiState.update { it.copy(retryableJobIds = retryCallbacks.keys.toSet()) }
    }

    fun requestRetry(jobId: String): Boolean {
        val job = _uiState.value.jobs.firstOrNull { it.jobId == jobId } ?: return false
        val canRetry = job.status == ProcessJobStatus.FAILED ||
            job.status == ProcessJobStatus.INTERRUPTED ||
            job.status == ProcessJobStatus.NEEDS_ATTENTION ||
            job.status == ProcessJobStatus.CANCELLED
        if (!canRetry) return false
        val handler = retryCallbacks[jobId] ?: return false
        showFeedback("Retrying ${job.displayName}…")
        handler.invoke()
        return true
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
        val wasQueuedOnly = job.status == ProcessJobStatus.PENDING ||
            job.status == ProcessJobStatus.QUEUED ||
            job.status == ProcessJobStatus.WAITING_FOR_RESOURCE ||
            job.status == ProcessJobStatus.WAITING_FOR_USER
        cancelFlags.getOrPut(jobId) { AtomicBoolean(false) }.set(true)
        pauseFlags[jobId]?.set(false)
        queuedSubmissions.remove(jobId)
        cancelCallbacks[jobId]?.invoke()
        scope.launch {
            if (wasQueuedOnly) {
                completeJob(
                    jobId = jobId,
                    finalStatus = ProcessJobStatus.CANCELLED,
                    summaryMessage = "Cancelled queued job: ${job.displayName}",
                )
            } else {
                updateJob(jobId) {
                    it.copy(
                        status = JobStateMachine.coerceTransition(it.status, ProcessJobStatus.CANCEL_REQUESTED),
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

    /**
     * Finalizes a safely stopped workflow even when its worker coroutine was cancelled.
     *
     * Cancellation handlers often need suspendable Room persistence. Running these writes in
     * NonCancellable prevents the worker's cancellation state from interrupting the transition,
     * leaving a permanently active CANCEL_REQUESTED job in Process Center.
     */
    suspend fun completeCancelledJobSafely(
        jobId: String,
        skippedWorkflowSteps: Map<String, String> = emptyMap(),
        completedItems: Int? = null,
        totalItems: Int? = null,
        failedItems: Int? = null,
        skippedItems: Int? = null,
        summaryMessage: String = "Job cancelled",
    ) {
        withContext(NonCancellable) {
            skippedWorkflowSteps.forEach { (stepKey, description) ->
                finishWorkflowStep(
                    jobId = jobId,
                    stepKey = stepKey,
                    finalStatus = ProcessWorkflowStepStatus.SKIPPED,
                    description = description.takeIf { it.isNotBlank() },
                )
            }
            completeJob(
                jobId = jobId,
                finalStatus = ProcessJobStatus.CANCELLED,
                completedItems = completedItems,
                totalItems = totalItems,
                failedItems = failedItems,
                skippedItems = skippedItems,
                summaryMessage = summaryMessage,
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
        dispatchEligibleQueuedJobs()
    }

    /**
     * Automatically dispatches eligible QUEUED / WAITING_FOR_RESOURCE jobs in priority order
     * once locks and concurrency capacity are available.
     */
    private suspend fun dispatchEligibleQueuedJobs() {
        val toDispatch = mutableListOf<Pair<ProcessJobRecord, suspend (ProcessJobRecord) -> Unit>>()
        mutex.withLock {
            val currentJobs = _uiState.value.jobs
            val runningJobs = currentJobs.filter {
                it.status.isActive &&
                    it.status != ProcessJobStatus.PENDING &&
                    it.status != ProcessJobStatus.QUEUED &&
                    it.status != ProcessJobStatus.WAITING_FOR_RESOURCE &&
                    it.status != ProcessJobStatus.WAITING_FOR_USER
            }.toMutableList()
            if (runningJobs.any { it.type == ProcessJobType.IMPORT }) return@withLock

            val candidates = currentJobs.filter {
                it.status == ProcessJobStatus.PENDING ||
                    it.status == ProcessJobStatus.QUEUED ||
                    it.status == ProcessJobStatus.WAITING_FOR_RESOURCE
            }.sortedWith(
                compareByDescending<ProcessJobRecord> { jobPrioritiesMap[it.jobId]?.weight ?: 50 }
                    .thenBy { it.createdAtUtcMs },
            )

            for (candidate in candidates) {
                val req = queuedSubmissions[candidate.jobId] ?: continue
                if (req.isExclusiveDatabaseJob && runningJobs.isNotEmpty()) continue
                val activeIds = runningJobs.map { it.jobId }.toSet()
                val categoryLimit = schedulerPolicy.limitFor(req.type)
                val sameCat = runningJobs.count { it.type == req.type }
                val heavyCount = runningJobs.count { it.type.isHeavy }
                if (sameCat >= categoryLimit) continue
                if (req.type.isHeavy && heavyCount >= maxConcurrentHeavyJobs) continue

                val resources = req.resourceKeys.map { lockManager.normalizeKey(it) }.filter { it.isNotEmpty() }.toSet()
                val lockRes = if (resources.isNotEmpty()) {
                    lockManager.tryAcquire(
                        jobId = candidate.jobId,
                        resources = resources,
                        mode = req.lockMode,
                        activeJobIds = activeIds + candidate.jobId,
                        nowUtcMs = clockUtcMs(),
                    )
                } else {
                    LockAcquisitionResult(acquired = true)
                }
                if (!lockRes.acquired) continue

                queuedSubmissions.remove(candidate.jobId)
                val now = clockUtcMs()
                val started = candidate.copy(
                    status = ProcessJobStatus.RUNNING,
                    startedAtUtcMs = now,
                    updatedAtUtcMs = now,
                    currentStage = "Starting",
                )
                runCatching { store.upsertJob(started.toEntity()) }
                runningJobs.add(started)
                _uiState.update { state ->
                    state.copy(
                        jobs = state.jobs.map { if (it.jobId == started.jobId) started else it },
                        activeLocks = lockManager.allLocks(),
                    )
                }
                req.onDispatched?.let { callback ->
                    toDispatch.add(started to callback)
                }
            }
        }
        if (toDispatch.isNotEmpty()) {
            emitNotificationSummary()
            toDispatch.forEach { (record, callback) ->
                scope.launch(Dispatchers.IO) {
                    callback(record)
                }
            }
        }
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
        lockManager.releaseForJob(jobId)
        queuedSubmissions.remove(jobId)
        cancelCallbacks.remove(jobId)
        cancelFlags.remove(jobId)
        pauseFlags.remove(jobId)
        workflowContinueCallbacks.remove(jobId)
        _uiState.update {
            it.copy(
                activeLocks = lockManager.allLocks(),
                retryableJobIds = retryCallbacks.keys.toSet(),
            )
        }
    }

    private fun emitNotificationSummary() {
        val listener = onNotificationSummaryChanged ?: return
        val snapshot = _uiState.value
        val active = snapshot.jobs.filter { it.status.isActive }
        // WAITING_FOR_USER remains visible in Process Center, but does not require
        // a foreground worker notification or keep the background service alive.
        val notificationJobs = active.filter { it.status != ProcessJobStatus.WAITING_FOR_USER }
        val running = notificationJobs.filter {
            it.status != ProcessJobStatus.PENDING &&
                it.status != ProcessJobStatus.QUEUED &&
                it.status != ProcessJobStatus.WAITING_FOR_RESOURCE
        }
        val queued = notificationJobs.filter {
            it.status == ProcessJobStatus.PENDING ||
                it.status == ProcessJobStatus.QUEUED ||
                it.status == ProcessJobStatus.WAITING_FOR_RESOURCE
        }
        val primary = snapshot.primaryActiveJob
            ?.takeIf { it.status != ProcessJobStatus.WAITING_FOR_USER }
            ?: snapshot.activeJobs.firstOrNull { it.status != ProcessJobStatus.WAITING_FOR_USER }
        val overallPct = if (notificationJobs.size > 1) {
            val fractions = notificationJobs.mapNotNull { it.effectiveProgressFraction }
            if (fractions.size == notificationJobs.size) {
                (fractions.average().toFloat() * 100f).toInt().coerceIn(0, 100)
            } else {
                null
            }
        } else {
            primary?.progressPercent
        }
        listener(
            ProcessCenterNotificationSummary(
                hasActiveJobs = notificationsEnabled && notificationJobs.isNotEmpty(),
                activeCount = notificationJobs.size,
                primaryJobId = primary?.jobId.orEmpty(),
                primaryTitle = primary?.displayName.orEmpty(),
                stageOrFile = primary?.currentFile?.ifBlank { primary.currentStage }.orEmpty(),
                completedItems = primary?.completedItems ?: 0,
                totalItems = primary?.totalItems ?: 0,
                progressPercent = overallPct,
                primaryStage = primary?.currentStage.orEmpty(),
                primaryStatus = primary?.status ?: ProcessJobStatus.RUNNING,
                runningCount = running.size,
                queuedCount = queued.size,
                currentFile = primary?.currentFile.orEmpty(),
                primaryJobType = primary?.type ?: ProcessJobType.SCAN,
            ),
        )
    }
}
