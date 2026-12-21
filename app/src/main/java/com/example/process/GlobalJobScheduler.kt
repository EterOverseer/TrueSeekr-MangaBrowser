package com.example.process

import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class JobPriority(val weight: Int, val label: String) {
    DEFERRED(10, "Deferred"),
    LOW(25, "Low"),
    NORMAL(50, "Normal"),
    HIGH(75, "High"),
    CRITICAL(100, "Critical"),
    ;

    companion object {
        fun fromWeight(weight: Int): JobPriority =
            entries.minByOrNull { kotlin.math.abs(it.weight - weight) } ?: NORMAL
    }
}

enum class JobLockMode(val id: String, val label: String) {
    READ("READ", "Read"),
    WRITE("WRITE", "Write"),
    ;
}

data class JobResourceLock(
    val resourceKey: String,
    val ownerJobId: String,
    val mode: JobLockMode,
    val acquiredAtUtcMs: Long,
)

data class LockAcquisitionResult(
    val acquired: Boolean,
    val conflictingResources: Set<String> = emptySet(),
    val blockingJobIds: Set<String> = emptySet(),
)

/**
 * Configurable concurrency & priority policy for the Global Job Scheduler.
 * Persisted via BrowserPreferences and included in Backup/Restore v7 (no secrets/temp files).
 */
data class JobConcurrencyPolicy(
    val maxEnhancerJobs: Int = 1,
    val maxCbzConverterJobs: Int = 1,
    val maxReFixJobs: Int = 1,
    val maxLargeArchiveJobs: Int = 1,
    val maxBackupJobs: Int = 1,
    val maxModelDownloads: Int = 2,
    val maxIndependentLightJobs: Int = 3,
    val prioritizeRecoveryAndEnhancement: Boolean = true,
    val backgroundExecutionEnabled: Boolean = true,
    val notificationMinUpdateIntervalMs: Long = 350L,
) {
    fun normalized(): JobConcurrencyPolicy = copy(
        maxEnhancerJobs = maxEnhancerJobs.coerceIn(1, 2),
        maxCbzConverterJobs = maxCbzConverterJobs.coerceIn(1, 2),
        maxReFixJobs = maxReFixJobs.coerceIn(1, 2),
        maxLargeArchiveJobs = maxLargeArchiveJobs.coerceIn(1, 3),
        maxBackupJobs = 1,
        maxModelDownloads = maxModelDownloads.coerceIn(1, 4),
        maxIndependentLightJobs = maxIndependentLightJobs.coerceIn(1, 6),
        notificationMinUpdateIntervalMs = notificationMinUpdateIntervalMs.coerceIn(150L, 2000L),
    )

    fun limitFor(type: ProcessJobType): Int = when (type) {
        ProcessJobType.MANGA_IMAGE_ENHANCEMENT -> maxEnhancerJobs
        ProcessJobType.CBZ_CONVERSION -> maxCbzConverterJobs
        ProcessJobType.RE_FIX -> maxReFixJobs
        ProcessJobType.RE_FORMATTED,
        ProcessJobType.MOVE,
        ProcessJobType.MOVE_FAILED_FILES,
        ProcessJobType.CAS,
        ProcessJobType.DELETE,
        ProcessJobType.COMICINFO_EDIT -> maxLargeArchiveJobs
        ProcessJobType.EXPORT,
        ProcessJobType.IMPORT -> maxBackupJobs
        ProcessJobType.MODEL_DOWNLOAD -> maxModelDownloads
        ProcessJobType.SCAN,
        ProcessJobType.COMPARE,
        ProcessJobType.VALIDATION,
        ProcessJobType.FILTER_UPDATE,
        ProcessJobType.CBZ_DUPLICATE_SCAN,
        ProcessJobType.DUPLICATE_MANAGER_SCAN -> maxIndependentLightJobs
    }

    fun toJson(): String = JSONObject().apply {
        put("maxEnhancerJobs", maxEnhancerJobs)
        put("maxCbzConverterJobs", maxCbzConverterJobs)
        put("maxReFixJobs", maxReFixJobs)
        put("maxLargeArchiveJobs", maxLargeArchiveJobs)
        put("maxBackupJobs", maxBackupJobs)
        put("maxModelDownloads", maxModelDownloads)
        put("maxIndependentLightJobs", maxIndependentLightJobs)
        put("prioritizeRecoveryAndEnhancement", prioritizeRecoveryAndEnhancement)
        put("backgroundExecutionEnabled", backgroundExecutionEnabled)
        put("notificationMinUpdateIntervalMs", notificationMinUpdateIntervalMs)
    }.toString()

    companion object {
        fun fromJson(raw: String?): JobConcurrencyPolicy {
            if (raw.isNullOrBlank()) return JobConcurrencyPolicy()
            return try {
                val obj = JSONObject(raw)
                JobConcurrencyPolicy(
                    maxEnhancerJobs = obj.optInt("maxEnhancerJobs", 1),
                    maxCbzConverterJobs = obj.optInt("maxCbzConverterJobs", 1),
                    maxReFixJobs = obj.optInt("maxReFixJobs", 1),
                    maxLargeArchiveJobs = obj.optInt("maxLargeArchiveJobs", 1),
                    maxBackupJobs = obj.optInt("maxBackupJobs", 1),
                    maxModelDownloads = obj.optInt("maxModelDownloads", 2),
                    maxIndependentLightJobs = obj.optInt("maxIndependentLightJobs", 3),
                    prioritizeRecoveryAndEnhancement = obj.optBoolean("prioritizeRecoveryAndEnhancement", true),
                    backgroundExecutionEnabled = obj.optBoolean("backgroundExecutionEnabled", true),
                    notificationMinUpdateIntervalMs = obj.optLong("notificationMinUpdateIntervalMs", 350L),
                ).normalized()
            } catch (_: Throwable) {
                JobConcurrencyPolicy()
            }
        }
    }
}

/**
 * Pure Kotlin JSON-free fallback codec for JobConcurrencyPolicy used in pure JVM tests
 * when org.json is stubbed. Android runtime uses toJson()/fromJson().
 */
object JobPriorityManager {
    fun defaultPriorityFor(
        type: ProcessJobType,
        policy: JobConcurrencyPolicy = JobConcurrencyPolicy(),
    ): JobPriority = when (type) {
        ProcessJobType.IMPORT -> JobPriority.CRITICAL
        ProcessJobType.RE_FIX -> if (policy.prioritizeRecoveryAndEnhancement) JobPriority.HIGH else JobPriority.NORMAL
        ProcessJobType.CBZ_CONVERSION,
        ProcessJobType.MANGA_IMAGE_ENHANCEMENT,
        ProcessJobType.DELETE,
        ProcessJobType.MOVE_FAILED_FILES,
        ProcessJobType.EXPORT -> JobPriority.HIGH
        ProcessJobType.RE_FORMATTED,
        ProcessJobType.MOVE,
        ProcessJobType.CAS,
        ProcessJobType.COMICINFO_EDIT,
        ProcessJobType.MODEL_DOWNLOAD -> JobPriority.NORMAL
        ProcessJobType.SCAN,
        ProcessJobType.COMPARE,
        ProcessJobType.VALIDATION,
        ProcessJobType.FILTER_UPDATE,
        ProcessJobType.CBZ_DUPLICATE_SCAN,
        ProcessJobType.DUPLICATE_MANAGER_SCAN -> JobPriority.LOW
    }
}

/**
 * Enforces valid job lifecycle transitions so workers cannot accidentally move
 * a cancelled/completed job back to running or produce corrupt states.
 */
object JobStateMachine {
    private val allowedTransitions: Map<ProcessJobStatus, Set<ProcessJobStatus>> = mapOf(
        ProcessJobStatus.PENDING to setOf(
            ProcessJobStatus.QUEUED,
            ProcessJobStatus.WAITING_FOR_RESOURCE,
            ProcessJobStatus.RUNNING,
            ProcessJobStatus.CANCEL_REQUESTED,
            ProcessJobStatus.CANCELLED,
            ProcessJobStatus.FAILED,
        ),
        ProcessJobStatus.QUEUED to setOf(
            ProcessJobStatus.WAITING_FOR_RESOURCE,
            ProcessJobStatus.RUNNING,
            ProcessJobStatus.PAUSE_REQUESTED,
            ProcessJobStatus.PAUSED,
            ProcessJobStatus.CANCEL_REQUESTED,
            ProcessJobStatus.CANCELLED,
            ProcessJobStatus.INTERRUPTED,
            ProcessJobStatus.NEEDS_ATTENTION,
            ProcessJobStatus.FAILED,
        ),
        ProcessJobStatus.WAITING_FOR_RESOURCE to setOf(
            ProcessJobStatus.QUEUED,
            ProcessJobStatus.RUNNING,
            ProcessJobStatus.CANCEL_REQUESTED,
            ProcessJobStatus.CANCELLED,
            ProcessJobStatus.INTERRUPTED,
            ProcessJobStatus.NEEDS_ATTENTION,
            ProcessJobStatus.FAILED,
        ),
        ProcessJobStatus.RUNNING to setOf(
            ProcessJobStatus.WAITING_FOR_USER,
            ProcessJobStatus.PAUSE_REQUESTED,
            ProcessJobStatus.PAUSED,
            ProcessJobStatus.WAITING_FOR_RESOURCE,
            ProcessJobStatus.VERIFYING,
            ProcessJobStatus.CANCEL_REQUESTED,
            ProcessJobStatus.CANCELLING,
            ProcessJobStatus.COMPLETED,
            ProcessJobStatus.COMPLETED_WITH_WARNINGS,
            ProcessJobStatus.FAILED,
            ProcessJobStatus.CANCELLED,
            ProcessJobStatus.INTERRUPTED,
            ProcessJobStatus.NEEDS_ATTENTION,
        ),
        ProcessJobStatus.VERIFYING to setOf(
            ProcessJobStatus.WAITING_FOR_USER,
            ProcessJobStatus.RUNNING,
            ProcessJobStatus.CANCEL_REQUESTED,
            ProcessJobStatus.CANCELLING,
            ProcessJobStatus.COMPLETED,
            ProcessJobStatus.COMPLETED_WITH_WARNINGS,
            ProcessJobStatus.FAILED,
            ProcessJobStatus.CANCELLED,
            ProcessJobStatus.INTERRUPTED,
            ProcessJobStatus.NEEDS_ATTENTION,
        ),
        ProcessJobStatus.PAUSE_REQUESTED to setOf(
            ProcessJobStatus.PAUSED,
            ProcessJobStatus.RUNNING,
            ProcessJobStatus.CANCEL_REQUESTED,
            ProcessJobStatus.CANCELLING,
            ProcessJobStatus.CANCELLED,
            ProcessJobStatus.COMPLETED,
            ProcessJobStatus.COMPLETED_WITH_WARNINGS,
            ProcessJobStatus.FAILED,
            ProcessJobStatus.INTERRUPTED,
            ProcessJobStatus.NEEDS_ATTENTION,
        ),
        ProcessJobStatus.WAITING_FOR_USER to setOf(
            ProcessJobStatus.RUNNING,
            ProcessJobStatus.CANCEL_REQUESTED,
            ProcessJobStatus.CANCELLED,
            ProcessJobStatus.NEEDS_ATTENTION,
        ),
        ProcessJobStatus.PAUSED to setOf(
            ProcessJobStatus.RUNNING,
            ProcessJobStatus.QUEUED,
            ProcessJobStatus.CANCEL_REQUESTED,
            ProcessJobStatus.CANCELLING,
            ProcessJobStatus.CANCELLED,
            ProcessJobStatus.INTERRUPTED,
            ProcessJobStatus.NEEDS_ATTENTION,
            ProcessJobStatus.FAILED,
        ),
        ProcessJobStatus.CANCEL_REQUESTED to setOf(
            ProcessJobStatus.CANCELLING,
            ProcessJobStatus.CANCELLED,
            ProcessJobStatus.COMPLETED,
            ProcessJobStatus.COMPLETED_WITH_WARNINGS,
            ProcessJobStatus.FAILED,
            ProcessJobStatus.INTERRUPTED,
            ProcessJobStatus.NEEDS_ATTENTION,
        ),
        ProcessJobStatus.CANCELLING to setOf(
            ProcessJobStatus.CANCELLED,
            ProcessJobStatus.FAILED,
            ProcessJobStatus.INTERRUPTED,
            ProcessJobStatus.NEEDS_ATTENTION,
        ),
        // Terminal/recoverable states only allow deliberate retry back into PENDING/QUEUED
        ProcessJobStatus.COMPLETED to setOf(ProcessJobStatus.COMPLETED),
        ProcessJobStatus.COMPLETED_WITH_WARNINGS to setOf(ProcessJobStatus.COMPLETED_WITH_WARNINGS),
        ProcessJobStatus.FAILED to setOf(ProcessJobStatus.PENDING, ProcessJobStatus.QUEUED, ProcessJobStatus.RUNNING),
        ProcessJobStatus.CANCELLED to setOf(ProcessJobStatus.PENDING, ProcessJobStatus.QUEUED),
        ProcessJobStatus.INTERRUPTED to setOf(ProcessJobStatus.PENDING, ProcessJobStatus.QUEUED, ProcessJobStatus.NEEDS_ATTENTION),
        ProcessJobStatus.NEEDS_ATTENTION to setOf(ProcessJobStatus.PENDING, ProcessJobStatus.QUEUED, ProcessJobStatus.CANCELLED),
    )

    fun canTransition(from: ProcessJobStatus, to: ProcessJobStatus): Boolean {
        if (from == to) return true
        return allowedTransitions[from]?.contains(to) == true
    }

    fun coerceTransition(from: ProcessJobStatus, to: ProcessJobStatus): ProcessJobStatus =
        if (canTransition(from, to)) to else from
}

/**
 * Centralized file-level & folder-level resource lock manager supporting:
 * - Multiple concurrent READ locks on the same resource.
 * - Exclusive WRITE locks (blocking other READ/WRITE locks on matching or nested resources).
 * - Hierarchical path/URI prefix overlap detection so locking a folder protects nested files.
 * - Stale lock cleanup on restart (no permanent deadlocks after crashes).
 */
class JobResourceLockManager {
    private val locksByResource = ConcurrentHashMap<String, MutableList<JobResourceLock>>()

    fun normalizeKey(raw: String): String {
        return raw.trim()
            .lowercase(Locale.ROOT)
            .replace('\\', '/')
            .trimEnd('/')
    }

    /**
     * Checks whether two normalized resource keys overlap (exact match or folder/child prefix).
     */
    fun resourcesOverlap(aRaw: String, bRaw: String): Boolean {
        val a = normalizeKey(aRaw)
        val b = normalizeKey(bRaw)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        return a.startsWith("$b/") || b.startsWith("$a/") ||
            a.startsWith("$b%2f") || b.startsWith("$a%2f")
    }

    @Synchronized
    fun checkConflicts(
        jobId: String,
        resources: Set<String>,
        mode: JobLockMode,
        activeJobIds: Set<String>,
    ): LockAcquisitionResult {
        val clean = resources.map(::normalizeKey).filter { it.isNotEmpty() }.toSet()
        if (clean.isEmpty()) return LockAcquisitionResult(acquired = true)

        pruneStaleLocksLocked(activeJobIds)
        val conflicts = LinkedHashSet<String>()
        val blockers = LinkedHashSet<String>()

        for (requestedKey in clean) {
            for ((heldKey, holders) in locksByResource) {
                if (!resourcesOverlap(requestedKey, heldKey)) continue
                for (lock in holders) {
                    if (lock.ownerJobId == jobId) continue
                    val incompatible = mode == JobLockMode.WRITE || lock.mode == JobLockMode.WRITE
                    if (incompatible) {
                        conflicts.add(requestedKey)
                        blockers.add(lock.ownerJobId)
                    }
                }
            }
        }

        return if (conflicts.isEmpty()) {
            LockAcquisitionResult(acquired = true)
        } else {
            LockAcquisitionResult(
                acquired = false,
                conflictingResources = conflicts,
                blockingJobIds = blockers,
            )
        }
    }

    @Synchronized
    fun tryAcquire(
        jobId: String,
        resources: Set<String>,
        mode: JobLockMode,
        activeJobIds: Set<String>,
        nowUtcMs: Long = System.currentTimeMillis(),
    ): LockAcquisitionResult {
        val clean = resources.map(::normalizeKey).filter { it.isNotEmpty() }.toSet()
        if (clean.isEmpty()) return LockAcquisitionResult(acquired = true)

        val check = checkConflicts(jobId, clean, mode, activeJobIds)
        if (!check.acquired) return check

        for (key in clean) {
            val list = locksByResource.getOrPut(key) { mutableListOf() }
            if (list.none { it.ownerJobId == jobId && it.mode == mode }) {
                list.add(
                    JobResourceLock(
                        resourceKey = key,
                        ownerJobId = jobId,
                        mode = mode,
                        acquiredAtUtcMs = nowUtcMs,
                    ),
                )
            }
        }
        return LockAcquisitionResult(acquired = true)
    }

    @Synchronized
    fun upgradeOrAddLocks(
        jobId: String,
        resources: Set<String>,
        mode: JobLockMode,
        activeJobIds: Set<String>,
        nowUtcMs: Long = System.currentTimeMillis(),
    ): LockAcquisitionResult {
        return tryAcquire(jobId, resources, mode, activeJobIds, nowUtcMs)
    }

    @Synchronized
    fun releaseForJob(jobId: String) {
        val iter = locksByResource.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            entry.value.removeAll { it.ownerJobId == jobId }
            if (entry.value.isEmpty()) {
                iter.remove()
            }
        }
    }

    @Synchronized
    fun pruneStaleLocks(activeJobIds: Set<String>): Int = pruneStaleLocksLocked(activeJobIds)

    private fun pruneStaleLocksLocked(activeJobIds: Set<String>): Int {
        var removed = 0
        val iter = locksByResource.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            val before = entry.value.size
            entry.value.removeAll { it.ownerJobId !in activeJobIds }
            removed += (before - entry.value.size)
            if (entry.value.isEmpty()) {
                iter.remove()
            }
        }
        return removed
    }

    @Synchronized
    fun locksForJob(jobId: String): List<JobResourceLock> =
        locksByResource.values.flatten().filter { it.ownerJobId == jobId }

    @Synchronized
    fun allLocks(): List<JobResourceLock> =
        locksByResource.values.flatten()

    @Synchronized
    fun clearAll() {
        locksByResource.clear()
    }
}
