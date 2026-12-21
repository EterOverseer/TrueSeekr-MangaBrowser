package com.example.process

import com.example.data.db.ProcessActivityLogEntity
import com.example.data.db.ProcessJobEntity
import com.example.data.db.ProcessWorkflowStepEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class ProcessJobType(
    val id: String,
    val label: String,
    val logCategory: ProcessLogCategory,
    val isHeavy: Boolean = true,
) {
    SCAN("SCAN", "Scan", ProcessLogCategory.SCAN, isHeavy = false),
    COMPARE("COMPARE", "Compare", ProcessLogCategory.COMPARE_DELETE, isHeavy = false),
    DELETE("DELETE", "Delete", ProcessLogCategory.COMPARE_DELETE, isHeavy = true),
    MOVE("MOVE", "Move", ProcessLogCategory.MOVE, isHeavy = true),
    MOVE_FAILED_FILES("MOVE_FAILED_FILES", "Move Failed", ProcessLogCategory.MOVE, isHeavy = true),
    CAS("CAS", "Create As Series", ProcessLogCategory.CAS, isHeavy = true),
    CBZ_CONVERSION("CBZ_CONVERSION", "CBZ Convert", ProcessLogCategory.CONVERT, isHeavy = true),
    RE_FORMATTED("RE_FORMATTED", "Re-Formatted", ProcessLogCategory.CONVERT, isHeavy = true),
    RE_FIX("RE_FIX", "Re-Fix", ProcessLogCategory.RE_FIX, isHeavy = true),
    EXPORT("EXPORT", "Export Backup", ProcessLogCategory.IMPORT_EXPORT, isHeavy = false),
    IMPORT("IMPORT", "Import Backup", ProcessLogCategory.IMPORT_EXPORT, isHeavy = true),
    VALIDATION("VALIDATION", "Validation", ProcessLogCategory.SCAN, isHeavy = false),
    MANGA_IMAGE_ENHANCEMENT("MANGA_IMAGE_ENHANCEMENT", "Enhance", ProcessLogCategory.ENHANCE, isHeavy = true),
    COMICINFO_EDIT("COMICINFO_EDIT", "ComicInfo Edit", ProcessLogCategory.CONVERT, isHeavy = true),
    MODEL_DOWNLOAD("MODEL_DOWNLOAD", "Model Download", ProcessLogCategory.ENHANCE, isHeavy = false),
    FILTER_UPDATE("FILTER_UPDATE", "Filter Update", ProcessLogCategory.SCAN, isHeavy = false),
    CBZ_DUPLICATE_SCAN("CBZ_DUPLICATE_SCAN", "Duplicate Scan", ProcessLogCategory.SCAN, isHeavy = false),
    DUPLICATE_MANAGER_SCAN("DUPLICATE_MANAGER_SCAN", "Duplicate Manager Scan", ProcessLogCategory.SCAN, isHeavy = false),
    ;

    companion object {
        fun fromId(raw: String?): ProcessJobType =
            entries.firstOrNull { it.id == raw } ?: SCAN
    }
}

enum class ProcessJobStatus(val id: String, val label: String) {
    PENDING("PENDING", "Pending"),
    QUEUED("QUEUED", "Queued"),
    WAITING_FOR_RESOURCE("WAITING_FOR_RESOURCE", "Waiting for Resource"),
    RUNNING("RUNNING", "Running"),
    VERIFYING("VERIFYING", "Verifying"),
    WAITING_FOR_USER("WAITING_FOR_USER", "Waiting for you"),
    PAUSE_REQUESTED("PAUSE_REQUESTED", "Pausing"),
    PAUSED("PAUSED", "Paused"),
    CANCEL_REQUESTED("CANCEL_REQUESTED", "Cancel Requested"),
    CANCELLING("CANCELLING", "Cancelling"),
    COMPLETED("COMPLETED", "Completed"),
    COMPLETED_WITH_WARNINGS("COMPLETED_WITH_WARNINGS", "Completed with Warnings"),
    FAILED("FAILED", "Failed"),
    CANCELLED("CANCELLED", "Cancelled"),
    INTERRUPTED("INTERRUPTED", "Interrupted"),
    NEEDS_ATTENTION("NEEDS_ATTENTION", "Needs Attention"),
    ;

    val isActive: Boolean
        get() = when (this) {
            PENDING, QUEUED, WAITING_FOR_RESOURCE, RUNNING, VERIFYING,
            PAUSE_REQUESTED, PAUSED, WAITING_FOR_USER, CANCEL_REQUESTED, CANCELLING -> true
            COMPLETED, COMPLETED_WITH_WARNINGS, FAILED, CANCELLED, INTERRUPTED, NEEDS_ATTENTION -> false
        }

    val isFinished: Boolean
        get() = when (this) {
            COMPLETED, COMPLETED_WITH_WARNINGS, FAILED, CANCELLED -> true
            else -> false
        }

    companion object {
        fun fromId(raw: String?): ProcessJobStatus =
            entries.firstOrNull { it.id == raw } ?: NEEDS_ATTENTION
    }
}

enum class ProcessWorkflowStepStatus(val id: String, val label: String) {
    PENDING("PENDING", "Pending"),
    CURRENT("CURRENT", "In progress"),
    WAITING_FOR_USER("WAITING_FOR_USER", "Waiting for you"),
    COMPLETED("COMPLETED", "Completed"),
    SKIPPED("SKIPPED", "Skipped"),
    FAILED("FAILED", "Failed");

    companion object {
        fun fromId(raw: String?): ProcessWorkflowStepStatus =
            entries.firstOrNull { it.id == raw } ?: PENDING
    }
}

data class ProcessWorkflowStepSpec(
    val key: String,
    val title: String,
    val description: String = "",
    val requiresUserAction: Boolean = false,
)

data class ProcessWorkflowStepRecord(
    val jobId: String,
    val key: String,
    val orderIndex: Int,
    val title: String,
    val description: String = "",
    val status: ProcessWorkflowStepStatus = ProcessWorkflowStepStatus.PENDING,
    val requiresUserAction: Boolean = false,
    val updatedAtUtcMs: Long,
    val checkpointJson: String = "",
) {
    fun toEntity(): ProcessWorkflowStepEntity = ProcessWorkflowStepEntity(
        jobId = jobId,
        stepKey = key,
        orderIndex = orderIndex,
        title = title,
        description = description,
        status = status.id,
        requiresUserAction = requiresUserAction,
        updatedAtUtcMs = updatedAtUtcMs,
        checkpointJson = checkpointJson,
    )

    companion object {
        fun fromEntity(entity: ProcessWorkflowStepEntity): ProcessWorkflowStepRecord =
            ProcessWorkflowStepRecord(
                jobId = entity.jobId,
                key = entity.stepKey,
                orderIndex = entity.orderIndex,
                title = entity.title,
                description = entity.description,
                status = ProcessWorkflowStepStatus.fromId(entity.status),
                requiresUserAction = entity.requiresUserAction,
                updatedAtUtcMs = entity.updatedAtUtcMs,
                checkpointJson = entity.checkpointJson,
            )
    }
}

enum class ProcessLogSeverity(val id: String, val shortLabel: String) {
    INFO("INFO", "INFO"),
    SUCCESS("SUCCESS", "OK"),
    WARNING("WARNING", "WARN"),
    ERROR("ERROR", "ERR"),
    DEBUG("DEBUG", "DBG"),
    ;

    companion object {
        fun fromId(raw: String?): ProcessLogSeverity =
            entries.firstOrNull { it.id == raw } ?: INFO
    }
}

enum class ProcessLogCategory(val id: String, val label: String) {
    SCAN("SCAN", "Scan"),
    CONVERT("CONVERT", "Convert"),
    MOVE("MOVE", "Move"),
    CAS("CAS", "CAS"),
    COMPARE_DELETE("COMPARE_DELETE", "Compare & Delete"),
    RE_FIX("RE_FIX", "Re-Fix"),
    ENHANCE("ENHANCE", "Enhancer"),
    IMPORT_EXPORT("IMPORT_EXPORT", "Import / Export"),
    SYSTEM("SYSTEM", "System"),
    ;

    companion object {
        fun fromId(raw: String?): ProcessLogCategory =
            entries.firstOrNull { it.id == raw } ?: SYSTEM
    }
}

enum class ProcessLogFilter(val id: String, val label: String) {
    ALL("ALL", "All"),
    CURRENT_JOBS("CURRENT_JOBS", "Current Jobs"),
    SCAN("SCAN", "Scan"),
    CONVERT("CONVERT", "Convert"),
    MOVE("MOVE", "Move"),
    CAS("CAS", "CAS"),
    COMPARE_DELETE("COMPARE_DELETE", "Compare & Delete"),
    RE_FIX("RE_FIX", "Re-Fix"),
    ENHANCE("ENHANCE", "Enhancer"),
    IMPORT_EXPORT("IMPORT_EXPORT", "Import / Export"),
    WARNING("WARNING", "Warning"),
    ERROR("ERROR", "Error"),
    SUCCESS("SUCCESS", "Success"),
}

enum class ProcessPanelTab {
    ACTIVE,
    QUEUE,
    LOGS,
    HISTORY,
}

data class ProcessJobRecord(
    val jobId: String,
    val type: ProcessJobType,
    val displayName: String,
    val description: String = "",
    val sourceLocation: String = "",
    val destinationLocation: String = "",
    val createdAtUtcMs: Long,
    val startedAtUtcMs: Long = 0L,
    val updatedAtUtcMs: Long,
    val completedAtUtcMs: Long = 0L,
    val status: ProcessJobStatus,
    val currentStage: String = "",
    val progressPercent: Int? = null,
    val completedItems: Int = 0,
    val totalItems: Int = 0,
    val failedItems: Int = 0,
    val skippedItems: Int = 0,
    val warningItems: Int = 0,
    val currentFile: String = "",
    val errorMessage: String = "",
    val supportsPause: Boolean = false,
    val cancelRequested: Boolean = false,
    val isDestructive: Boolean = false,
    val checkpointJson: String = "",
    val retryPayloadJson: String = "",
    val dedupeKey: String = "",
) {
    val processedCount: Int
        get() = completedItems + failedItems + skippedItems

    val remainingItems: Int
        get() = (totalItems - processedCount).coerceAtLeast(0)

    val effectiveProgressFraction: Float?
        get() {
            val pct = progressPercent
            if (pct != null) return (pct.coerceIn(0, 100) / 100f)
            if (totalItems > 0) return (processedCount.toFloat() / totalItems.toFloat()).coerceIn(0f, 1f)
            return null
        }

    val durationMs: Long
        get() {
            val start = if (startedAtUtcMs > 0L) startedAtUtcMs else createdAtUtcMs
            val end = if (completedAtUtcMs > 0L) completedAtUtcMs else updatedAtUtcMs
            return (end - start).coerceAtLeast(0L)
        }

    fun estimatedRemainingMs(nowUtcMs: Long = System.currentTimeMillis()): Long? {
        if (!status.isActive ||
            status == ProcessJobStatus.PENDING ||
            status == ProcessJobStatus.QUEUED ||
            status == ProcessJobStatus.WAITING_FOR_RESOURCE ||
            status == ProcessJobStatus.WAITING_FOR_USER ||
            status == ProcessJobStatus.PAUSED
        ) {
            return null
        }
        val start = startedAtUtcMs
        val done = processedCount
        if (start <= 0L || totalItems <= 0 || done < 2 || remainingItems <= 0) return null
        val elapsed = (nowUtcMs - start).coerceAtLeast(1L)
        if (elapsed < 1500L) return null
        val avgPerItem = elapsed.toDouble() / done.toDouble()
        val eta = (avgPerItem * remainingItems).toLong()
        return if (eta in 1_000L..(24L * 60L * 60L * 1000L)) eta else null
    }

    fun toEntity(): ProcessJobEntity = ProcessJobEntity(
        jobId = jobId,
        jobType = type.id,
        displayName = displayName,
        description = description,
        sourceLocation = sourceLocation,
        destinationLocation = destinationLocation,
        createdAtUtcMs = createdAtUtcMs,
        startedAtUtcMs = startedAtUtcMs,
        updatedAtUtcMs = updatedAtUtcMs,
        completedAtUtcMs = completedAtUtcMs,
        status = status.id,
        currentStage = currentStage,
        progressPercent = progressPercent?.coerceIn(0, 100),
        completedItems = completedItems,
        totalItems = totalItems,
        failedItems = failedItems,
        skippedItems = skippedItems,
        warningItems = warningItems,
        currentFile = currentFile,
        errorMessage = LogSanitizer.sanitize(errorMessage),
        supportsPause = supportsPause,
        cancelRequested = cancelRequested,
        isDestructive = isDestructive,
        checkpointJson = checkpointJson,
        retryPayloadJson = retryPayloadJson,
        dedupeKey = dedupeKey,
    )

    companion object {
        fun fromEntity(entity: ProcessJobEntity): ProcessJobRecord = ProcessJobRecord(
            jobId = entity.jobId,
            type = ProcessJobType.fromId(entity.jobType),
            displayName = entity.displayName,
            description = entity.description,
            sourceLocation = entity.sourceLocation,
            destinationLocation = entity.destinationLocation,
            createdAtUtcMs = entity.createdAtUtcMs,
            startedAtUtcMs = entity.startedAtUtcMs,
            updatedAtUtcMs = entity.updatedAtUtcMs,
            completedAtUtcMs = entity.completedAtUtcMs,
            status = ProcessJobStatus.fromId(entity.status),
            currentStage = entity.currentStage,
            progressPercent = entity.progressPercent?.coerceIn(0, 100),
            completedItems = entity.completedItems,
            totalItems = entity.totalItems,
            failedItems = entity.failedItems,
            skippedItems = entity.skippedItems,
            warningItems = entity.warningItems,
            currentFile = entity.currentFile,
            errorMessage = entity.errorMessage,
            supportsPause = entity.supportsPause,
            cancelRequested = entity.cancelRequested,
            isDestructive = entity.isDestructive,
            checkpointJson = entity.checkpointJson,
            retryPayloadJson = entity.retryPayloadJson,
            dedupeKey = entity.dedupeKey,
        )
    }
}

data class ProcessActivityLogRecord(
    val id: Long = 0,
    val jobId: String = "",
    val timestampUtcMs: Long,
    val operationType: ProcessJobType,
    val category: ProcessLogCategory,
    val severity: ProcessLogSeverity,
    val sourceRef: String = "",
    val destinationRef: String = "",
    val fileName: String = "",
    val description: String,
    val result: String = "",
    val technicalDetails: String = "",
) {
    fun toEntity(): ProcessActivityLogEntity = ProcessActivityLogEntity(
        id = id,
        jobId = jobId,
        timestampUtcMs = timestampUtcMs,
        operationType = operationType.id,
        category = category.id,
        severity = severity.id,
        sourceRef = LogSanitizer.sanitize(sourceRef),
        destinationRef = LogSanitizer.sanitize(destinationRef),
        fileName = fileName,
        description = LogSanitizer.sanitize(description),
        result = LogSanitizer.sanitize(result),
        technicalDetails = LogSanitizer.sanitize(technicalDetails),
    )

    companion object {
        fun fromEntity(entity: ProcessActivityLogEntity): ProcessActivityLogRecord =
            ProcessActivityLogRecord(
                id = entity.id,
                jobId = entity.jobId,
                timestampUtcMs = entity.timestampUtcMs,
                operationType = ProcessJobType.fromId(entity.operationType),
                category = ProcessLogCategory.fromId(entity.category),
                severity = ProcessLogSeverity.fromId(entity.severity),
                sourceRef = entity.sourceRef,
                destinationRef = entity.destinationRef,
                fileName = entity.fileName,
                description = entity.description,
                result = entity.result,
                technicalDetails = entity.technicalDetails,
            )
    }
}

data class ProcessCenterNotificationSummary(
    val hasActiveJobs: Boolean,
    val activeCount: Int,
    val primaryJobId: String,
    val primaryTitle: String,
    val stageOrFile: String,
    val completedItems: Int,
    val totalItems: Int,
    val progressPercent: Int?,
    val primaryStage: String = "",
    val primaryStatus: ProcessJobStatus = ProcessJobStatus.RUNNING,
    val runningCount: Int = 0,
    val queuedCount: Int = 0,
    val currentFile: String = "",
    val primaryJobType: ProcessJobType = ProcessJobType.SCAN,
)

data class ProcessCenterUiState(
    val jobs: List<ProcessJobRecord> = emptyList(),
    val logs: List<ProcessActivityLogRecord> = emptyList(),
    val workflowStepsByJobId: Map<String, List<ProcessWorkflowStepRecord>> = emptyMap(),
    val isExpanded: Boolean = false,
    val isHidden: Boolean = false,
    val selectedTab: ProcessPanelTab = ProcessPanelTab.ACTIVE,
    val expandedJobId: String? = null,
    val logFilter: ProcessLogFilter = ProcessLogFilter.ALL,
    val logSearchQuery: String = "",
    val filterByJobId: String? = null,
    val showDebugLogs: Boolean = false,
    val selectedLogDetail: ProcessActivityLogRecord? = null,
    val selectedHistoryJobId: String? = null,
    val unreadWarningCount: Int = 0,
    val unreadErrorCount: Int = 0,
    val lastCompletedBannerJobName: String = "",
    val feedbackMessage: String = "",
    val activeLocks: List<JobResourceLock> = emptyList(),
    val retryableJobIds: Set<String> = emptySet(),
    val jobPriorities: Map<String, JobPriority> = emptyMap(),
    val schedulerPolicy: JobConcurrencyPolicy = JobConcurrencyPolicy(),
) {
    val activeJobs: List<ProcessJobRecord>
        get() = jobs.filter {
            it.status.isActive ||
                it.status == ProcessJobStatus.NEEDS_ATTENTION ||
                it.status == ProcessJobStatus.INTERRUPTED
        }.sortedWith(
            compareByDescending<ProcessJobRecord> {
                it.status == ProcessJobStatus.RUNNING || it.status == ProcessJobStatus.VERIFYING
            }.thenByDescending {
                it.status == ProcessJobStatus.NEEDS_ATTENTION || it.status == ProcessJobStatus.INTERRUPTED
            }.thenByDescending { jobPriorities[it.jobId]?.weight ?: 50 }
                .thenByDescending { it.createdAtUtcMs },
        )

    val runningJobs: List<ProcessJobRecord>
        get() = activeJobs.filter {
            it.status != ProcessJobStatus.PENDING &&
                it.status != ProcessJobStatus.QUEUED &&
                it.status != ProcessJobStatus.WAITING_FOR_RESOURCE
        }

    val queuedJobs: List<ProcessJobRecord>
        get() = jobs.filter {
            it.status == ProcessJobStatus.PENDING ||
                it.status == ProcessJobStatus.QUEUED ||
                it.status == ProcessJobStatus.WAITING_FOR_RESOURCE
        }.sortedWith(
            compareByDescending<ProcessJobRecord> { jobPriorities[it.jobId]?.weight ?: 50 }
                .thenBy { it.createdAtUtcMs },
        )

    val runningOrQueuedCount: Int
        get() = jobs.count { it.status.isActive }

    val needsAttentionCount: Int
        get() = jobs.count {
            it.status == ProcessJobStatus.NEEDS_ATTENTION || it.status == ProcessJobStatus.INTERRUPTED
        }

    val completedCount: Int
        get() = jobs.count {
            it.status == ProcessJobStatus.COMPLETED || it.status == ProcessJobStatus.COMPLETED_WITH_WARNINGS
        }

    val historyJobs: List<ProcessJobRecord>
        get() = jobs.filter {
            it.status.isFinished ||
                it.status == ProcessJobStatus.NEEDS_ATTENTION ||
                it.status == ProcessJobStatus.INTERRUPTED
        }.sortedByDescending { if (it.completedAtUtcMs > 0L) it.completedAtUtcMs else it.updatedAtUtcMs }

    val primaryActiveJob: ProcessJobRecord?
        get() = activeJobs.firstOrNull {
            it.status == ProcessJobStatus.RUNNING || it.status == ProcessJobStatus.VERIFYING
        } ?: activeJobs.firstOrNull { it.status.isActive }
            ?: activeJobs.firstOrNull()

    fun locksForJob(jobId: String): List<JobResourceLock> =
        activeLocks.filter { it.ownerJobId == jobId }

    val overallProgressFraction: Float?
        get() {
            val active = jobs.filter { it.status.isActive }
            if (active.isEmpty()) return null
            val fractions = active.mapNotNull { it.effectiveProgressFraction }
            if (fractions.size != active.size) return null
            return (fractions.sum() / fractions.size.toFloat()).coerceIn(0f, 1f)
        }

    val hasUnreadIssues: Boolean
        get() = unreadErrorCount > 0 || unreadWarningCount > 0 || needsAttentionCount > 0

    fun filteredLogs(): List<ProcessActivityLogRecord> {
        val activeJobIds = activeJobs.map { it.jobId }.toSet()
        val query = logSearchQuery.trim().lowercase(Locale.ROOT)
        return logs.filter { log ->
            if (!showDebugLogs && log.severity == ProcessLogSeverity.DEBUG) return@filter false
            if (!filterByJobId.isNullOrBlank() && log.jobId != filterByJobId) return@filter false
            val filterMatch = when (logFilter) {
                ProcessLogFilter.ALL -> true
                ProcessLogFilter.CURRENT_JOBS -> log.jobId in activeJobIds
                ProcessLogFilter.SCAN -> log.category == ProcessLogCategory.SCAN
                ProcessLogFilter.CONVERT -> log.category == ProcessLogCategory.CONVERT
                ProcessLogFilter.MOVE -> log.category == ProcessLogCategory.MOVE
                ProcessLogFilter.CAS -> log.category == ProcessLogCategory.CAS
                ProcessLogFilter.COMPARE_DELETE -> log.category == ProcessLogCategory.COMPARE_DELETE
                ProcessLogFilter.RE_FIX -> log.category == ProcessLogCategory.RE_FIX
                ProcessLogFilter.ENHANCE -> log.category == ProcessLogCategory.ENHANCE
                ProcessLogFilter.IMPORT_EXPORT -> log.category == ProcessLogCategory.IMPORT_EXPORT
                ProcessLogFilter.WARNING -> log.severity == ProcessLogSeverity.WARNING
                ProcessLogFilter.ERROR -> log.severity == ProcessLogSeverity.ERROR
                ProcessLogFilter.SUCCESS -> log.severity == ProcessLogSeverity.SUCCESS
            }
            if (!filterMatch) return@filter false
            if (query.isEmpty()) return@filter true
            log.fileName.lowercase(Locale.ROOT).contains(query) ||
                log.description.lowercase(Locale.ROOT).contains(query) ||
                log.result.lowercase(Locale.ROOT).contains(query) ||
                log.jobId.lowercase(Locale.ROOT).contains(query) ||
                log.sourceRef.lowercase(Locale.ROOT).contains(query) ||
                log.destinationRef.lowercase(Locale.ROOT).contains(query) ||
                log.operationType.label.lowercase(Locale.ROOT).contains(query) ||
                log.severity.shortLabel.lowercase(Locale.ROOT).contains(query)
        }
    }
}

object LogSanitizer {
    private val keyValueSecretRegex = Regex(
        pattern = """(?i)\b(password|passwd|passcode|token|access_token|refresh_token|auth_token|authorization|cookie|set-cookie|secret|api_key|apikey|credential|session_id|sessionid)\s*([=:])\s*(?:(?:bearer|basic)\s+)?([^\s,;&"'}\]]+)""",
    )
    private val bearerRegex = Regex(pattern = """(?i)\b(bearer|basic)\s+[a-z0-9._\-+/=]+""")

    fun sanitize(raw: String): String {
        if (raw.isBlank()) return raw
        val step1 = keyValueSecretRegex.replace(raw) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}[REDACTED]"
        }
        return bearerRegex.replace(step1) { match ->
            "${match.groupValues[1]} [REDACTED]"
        }
    }
}

object ProcessTimestampFormatter {
    private const val DISPLAY_PATTERN = "dd MMM yyyy, HH:mm:ss"
    private const val SHORT_PATTERN = "HH:mm:ss"

    fun formatLocalFull(
        utcEpochMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        if (utcEpochMs <= 0L) return "—"
        return SimpleDateFormat(DISPLAY_PATTERN, Locale.ENGLISH).apply {
            this.timeZone = timeZone
        }.format(Date(utcEpochMs))
    }

    fun formatLocalTime(
        utcEpochMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        if (utcEpochMs <= 0L) return "—"
        return SimpleDateFormat(SHORT_PATTERN, Locale.ENGLISH).apply {
            this.timeZone = timeZone
        }.format(Date(utcEpochMs))
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0L -> String.format(Locale.ENGLISH, "%dh %02dm %02ds", hours, minutes, seconds)
            minutes > 0L -> String.format(Locale.ENGLISH, "%dm %02ds", minutes, seconds)
            durationMs < 1000L -> String.format(Locale.ENGLISH, "%dms", durationMs.coerceAtLeast(0L))
            else -> String.format(Locale.ENGLISH, "%ds", seconds)
        }
    }
}

interface ProcessPersistenceStore {
    suspend fun upsertJob(job: ProcessJobEntity)
    suspend fun getJobById(jobId: String): ProcessJobEntity?
    suspend fun getUnfinishedJobsOnce(): List<ProcessJobEntity>
    suspend fun getAllJobsOnce(): List<ProcessJobEntity>
    suspend fun pruneFinishedJobsOlderThan(cutoffUtcMs: Long): Int
    suspend fun clearFinishedJobs(): Int
    suspend fun insertLog(log: ProcessActivityLogEntity): Long
    suspend fun getRecentLogsOnce(limit: Int): List<ProcessActivityLogEntity>
    suspend fun pruneLogsOlderThanPreservingUnfinished(cutoffUtcMs: Long): Int
    suspend fun clearFinishedLogs(): Int
    suspend fun upsertWorkflowStep(step: ProcessWorkflowStepEntity) {}
    suspend fun upsertWorkflowSteps(steps: List<ProcessWorkflowStepEntity>) {}
    suspend fun getAllWorkflowStepsOnce(): List<ProcessWorkflowStepEntity> = emptyList()
    suspend fun getWorkflowStepsForJobOnce(jobId: String): List<ProcessWorkflowStepEntity> = emptyList()
    suspend fun clearWorkflowStepsForJob(jobId: String) {}
}
