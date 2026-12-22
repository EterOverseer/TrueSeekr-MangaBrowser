package com.example

import com.example.data.backup.BackupSettingsRegistry
import com.example.data.backup.BackupSettingsRecord
import com.example.data.backup.BrowserBackupSnapshot
import com.example.data.backup.BrowserDataBackupCodec
import com.example.data.backup.BackupParseResult
import com.example.data.db.ProcessActivityLogEntity
import com.example.data.db.ProcessJobEntity
import com.example.data.db.ProcessWorkflowStepEntity
import com.example.data.prefs.BrowserPreferences
import com.example.data.prefs.BrowserSettingsState
import com.example.process.GlobalProcessCenter
import com.example.process.JobSubmissionRequest
import com.example.process.JobSubmissionResult
import com.example.process.LogSanitizer
import com.example.process.ProcessJobStatus
import com.example.process.ProcessJobType
import com.example.process.ProcessLogFilter
import com.example.process.ProcessLogSeverity
import com.example.process.ProcessPersistenceStore
import com.example.process.ProcessTimestampFormatter
import com.example.process.ProcessWorkflowStepSpec
import com.example.process.ProcessWorkflowStepStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

private class InMemoryProcessStore : ProcessPersistenceStore {
    val jobs = linkedMapOf<String, ProcessJobEntity>()
    val logs = mutableListOf<ProcessActivityLogEntity>()
    val workflowSteps = linkedMapOf<Pair<String, String>, ProcessWorkflowStepEntity>()
    private var nextLogId = 1L

    override suspend fun upsertJob(job: ProcessJobEntity) {
        jobs[job.jobId] = job
    }

    override suspend fun getJobById(jobId: String): ProcessJobEntity? = jobs[jobId]

    override suspend fun getUnfinishedJobsOnce(): List<ProcessJobEntity> =
        jobs.values.filter {
            it.status in setOf("QUEUED", "RUNNING", "PAUSE_REQUESTED", "PAUSED", "WAITING_FOR_USER", "CANCEL_REQUESTED", "CANCELLING")
        }

    override suspend fun getAllJobsOnce(): List<ProcessJobEntity> =
        jobs.values.sortedByDescending { it.createdAtUtcMs }

    override suspend fun pruneFinishedJobsOlderThan(cutoffUtcMs: Long): Int {
        val toRemove = jobs.values.filter {
            it.status in setOf("COMPLETED", "COMPLETED_WITH_WARNINGS", "FAILED", "CANCELLED") &&
                it.completedAtUtcMs in 1 until cutoffUtcMs
        }.map { it.jobId }
        toRemove.forEach { jobs.remove(it) }
        return toRemove.size
    }

    override suspend fun clearFinishedJobs(): Int {
        val toRemove = jobs.values.filter {
            it.status in setOf("COMPLETED", "COMPLETED_WITH_WARNINGS", "FAILED", "CANCELLED")
        }.map { it.jobId }
        toRemove.forEach { jobs.remove(it) }
        return toRemove.size
    }

    override suspend fun insertLog(log: ProcessActivityLogEntity): Long {
        val id = nextLogId++
        logs.add(log.copy(id = id))
        return id
    }

    override suspend fun getRecentLogsOnce(limit: Int): List<ProcessActivityLogEntity> =
        logs.sortedWith(compareByDescending<ProcessActivityLogEntity> { it.timestampUtcMs }.thenByDescending { it.id })
            .take(limit)

    override suspend fun pruneLogsOlderThanPreservingUnfinished(cutoffUtcMs: Long): Int {
        val protectedIds = jobs.values.filter {
            it.status in setOf(
                "QUEUED", "RUNNING", "PAUSE_REQUESTED", "PAUSED",
                "CANCEL_REQUESTED", "CANCELLING", "WAITING_FOR_USER", "NEEDS_ATTENTION",
            )
        }.map { it.jobId }.toSet()
        val before = logs.size
        logs.removeAll { it.timestampUtcMs < cutoffUtcMs && it.jobId !in protectedIds }
        return before - logs.size
    }

    override suspend fun clearFinishedLogs(): Int {
        val protectedIds = jobs.values.filter {
            it.status in setOf(
                "QUEUED", "RUNNING", "PAUSE_REQUESTED", "PAUSED",
                "CANCEL_REQUESTED", "CANCELLING", "WAITING_FOR_USER", "NEEDS_ATTENTION",
            )
        }.map { it.jobId }.toSet()
        val before = logs.size
        logs.removeAll { it.jobId !in protectedIds }
        return before - logs.size
    }

    override suspend fun upsertWorkflowStep(step: ProcessWorkflowStepEntity) {
        workflowSteps[step.jobId to step.stepKey] = step
    }

    override suspend fun upsertWorkflowSteps(steps: List<ProcessWorkflowStepEntity>) {
        steps.forEach { upsertWorkflowStep(it) }
    }

    override suspend fun getAllWorkflowStepsOnce(): List<ProcessWorkflowStepEntity> =
        workflowSteps.values.sortedWith(compareBy<ProcessWorkflowStepEntity> { it.jobId }.thenBy { it.orderIndex })

    override suspend fun getWorkflowStepsForJobOnce(jobId: String): List<ProcessWorkflowStepEntity> =
        workflowSteps.values.filter { it.jobId == jobId }.sortedBy { it.orderIndex }

    override suspend fun clearWorkflowStepsForJob(jobId: String) {
        workflowSteps.keys.removeAll { it.first == jobId }
    }
}

class GlobalProcessCenterUnitTest {

    private fun newCenter(
        store: InMemoryProcessStore = InMemoryProcessStore(),
        nowProvider: () -> Long = { 1_766_151_912_000L },
        maxHeavy: Int = 2,
    ): GlobalProcessCenter {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        return GlobalProcessCenter(
            store = store,
            scope = scope,
            clockUtcMs = nowProvider,
            maxConcurrentHeavyJobs = maxHeavy,
        )
    }

    @Test
    fun `duplicate dedupeKey job submission is blocked while active`() = runBlocking {
        val center = newCenter()
        val first = center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.CBZ_CONVERSION,
                displayName = "Quick Converter",
                dedupeKey = "qc_batch",
            ),
        )
        assertTrue(first is JobSubmissionResult.Accepted)

        val second = center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.CBZ_CONVERSION,
                displayName = "Quick Converter",
                dedupeKey = "qc_batch",
            ),
        )
        assertTrue(second is JobSubmissionResult.DuplicateBlocked)
    }

    @Test
    fun `resource locking prevents conflicting edits and releases on completion`() = runBlocking {
        val center = newCenter(maxHeavy = 3)
        val first = center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.MOVE,
                displayName = "Move Series",
                resourceKeys = setOf("content://manga/ch01.cbz"),
            ),
        ) as JobSubmissionResult.Accepted

        val conflict = center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.DELETE,
                displayName = "Compare & Delete",
                resourceKeys = setOf("content://manga/ch01.cbz"),
                isDestructive = true,
            ),
        )
        assertTrue(conflict is JobSubmissionResult.ResourceConflict)

        center.completeJob(first.job.jobId, finalStatus = ProcessJobStatus.COMPLETED, completedItems = 1, totalItems = 1)

        val afterRelease = center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.DELETE,
                displayName = "Compare & Delete",
                resourceKeys = setOf("content://manga/ch01.cbz"),
                isDestructive = true,
            ),
        )
        assertTrue(afterRelease is JobSubmissionResult.Accepted)
    }

    @Test
    fun `exclusive database import job cannot run alongside active jobs`() = runBlocking {
        val center = newCenter(maxHeavy = 3)
        val scan = center.submitJob(
            JobSubmissionRequest(type = ProcessJobType.SCAN, displayName = "Scan"),
        ) as JobSubmissionResult.Accepted

        val blockedImport = center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.IMPORT,
                displayName = "Backup Import",
                isExclusiveDatabaseJob = true,
            ),
        )
        assertTrue(blockedImport is JobSubmissionResult.ConcurrencyLimitReached)

        center.completeJob(scan.job.jobId, finalStatus = ProcessJobStatus.COMPLETED)

        val acceptedImport = center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.IMPORT,
                displayName = "Backup Import",
                isExclusiveDatabaseJob = true,
            ),
        )
        assertTrue(acceptedImport is JobSubmissionResult.Accepted)
    }

    @Test
    fun `hide minimize close never cancel running jobs`() = runBlocking {
        var cancelInvoked = false
        val center = newCenter()
        val job = (center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.RE_FIX,
                displayName = "Re-Fix",
                totalItems = 5,
                onCancelRequested = { cancelInvoked = true },
            ),
        ) as JobSubmissionResult.Accepted).job

        center.expandPanel()
        center.minimizePanel()
        center.hideOverlay()
        center.closePanel()

        assertFalse(cancelInvoked)
        assertFalse(center.isCancelRequested(job.jobId))
        assertEquals(ProcessJobStatus.RUNNING, center.uiState.value.jobs.first().status)

        center.requestCancel(job.jobId)
        assertTrue(cancelInvoked)
        assertTrue(center.isCancelRequested(job.jobId))
    }

    @Test
    fun `indeterminate progress when total items unknown and pause only when supported`() = runBlocking {
        val center = newCenter()
        val nonPausable = (center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.SCAN,
                displayName = "Scan",
                totalItems = 0,
                supportsPause = false,
            ),
        ) as JobSubmissionResult.Accepted).job

        assertNull(nonPausable.progressPercent)
        assertNull(nonPausable.effectiveProgressFraction)
        center.requestPause(nonPausable.jobId)
        assertFalse(center.isPauseRequested(nonPausable.jobId))

        val pausable = (center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.CBZ_CONVERSION,
                displayName = "Convert",
                totalItems = 4,
                supportsPause = true,
            ),
        ) as JobSubmissionResult.Accepted).job

        center.requestPause(pausable.jobId)
        assertTrue(center.isPauseRequested(pausable.jobId))
    }

    @Test
    fun `workflow waits for user action without holding locks and resumes the same job`() = runBlocking {
        val store = InMemoryProcessStore()
        val center = newCenter(store, maxHeavy = 3)
        val job = (center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.RE_FIX,
                displayName = "Re-Fix",
                resourceKeys = setOf("content://excluder/tree"),
                lockMode = com.example.process.JobLockMode.READ,
            ),
        ) as JobSubmissionResult.Accepted).job

        center.defineWorkflow(
            jobId = job.jobId,
            steps = listOf(
                ProcessWorkflowStepSpec("scan", "Scan"),
                ProcessWorkflowStepSpec("select", "Review", requiresUserAction = true),
                ProcessWorkflowStepSpec("repair", "Repair"),
            ),
        )
        var continueInvoked = false
        center.registerWorkflowContinueHandler(job.jobId) { continueInvoked = true }

        assertTrue(
            center.waitForUser(
                jobId = job.jobId,
                completedStepKey = "scan",
                waitingStepKey = "select",
                stageLabel = "Review recovered folders",
                checkpointJson = """{"kind":"refix","folderCount":2}""",
            ),
        )
        assertEquals(ProcessJobStatus.WAITING_FOR_USER, center.uiState.value.jobs.first().status)
        assertTrue(center.uiState.value.runningJobs.any { it.jobId == job.jobId })
        assertTrue(center.uiState.value.activeLocks.none { it.ownerJobId == job.jobId })
        assertTrue(center.requestWorkflowContinue(job.jobId))
        assertTrue(continueInvoked)

        val independent = center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.MOVE,
                displayName = "Other work",
                resourceKeys = setOf("content://excluder/tree"),
            ),
        )
        assertTrue("Waiting-for-user jobs must release locks", independent is JobSubmissionResult.Accepted)
        center.completeJob((independent as JobSubmissionResult.Accepted).job.jobId)

        assertTrue(
            center.resumeWorkflowStep(
                jobId = job.jobId,
                stepKey = "repair",
                stageLabel = "Repairing CBZ",
                resourceKeys = setOf("content://excluder/tree"),
                supportsPause = true,
                isDestructive = true,
            ),
        )
        val resumed = center.uiState.value.jobs.first { it.jobId == job.jobId }
        assertEquals(ProcessJobStatus.RUNNING, resumed.status)
        assertTrue(resumed.supportsPause)
        assertTrue(resumed.isDestructive)
        assertEquals(
            ProcessWorkflowStepStatus.COMPLETED,
            center.uiState.value.workflowStepsByJobId[job.jobId]?.first { it.key == "select" }?.status,
        )
        assertEquals(
            ProcessWorkflowStepStatus.CURRENT,
            center.uiState.value.workflowStepsByJobId[job.jobId]?.first { it.key == "repair" }?.status,
        )
        assertTrue(center.uiState.value.activeLocks.any { it.ownerJobId == job.jobId })
    }

    @Test
    fun `cancelled worker can finalize a re-formatted job into history`() = runBlocking {
        val center = newCenter()
        val job = (center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.RE_FORMATTED,
                displayName = "CBZ Re-Formatted",
                totalItems = 12,
                isDestructive = true,
            ),
        ) as JobSubmissionResult.Accepted).job
        center.defineWorkflow(
            jobId = job.jobId,
            steps = listOf(
                ProcessWorkflowStepSpec("scan", "Scan CBZ files"),
                ProcessWorkflowStepSpec("select", "Review planned changes", requiresUserAction = true),
                ProcessWorkflowStepSpec("reformat", "Reformat and move CBZ files"),
                ProcessWorkflowStepSpec("report", "Re-Formatted report"),
            ),
        )

        val workerStarted = CompletableDeferred<Unit>()
        val cancelledWorker = launch {
            try {
                workerStarted.complete(Unit)
                awaitCancellation()
            } catch (_: kotlinx.coroutines.CancellationException) {
                center.completeCancelledJobSafely(
                    jobId = job.jobId,
                    skippedWorkflowSteps = mapOf(
                        "scan" to "Scan cancelled",
                        "select" to "Cancelled before review",
                        "reformat" to "Cancelled before reformat",
                        "report" to "No report generated",
                    ),
                    summaryMessage = "Re-Formatted scan cancelled",
                )
            }
        }
        workerStarted.await()
        cancelledWorker.cancelAndJoin()

        val cancelled = center.uiState.value.jobs.first { it.jobId == job.jobId }
        assertEquals(ProcessJobStatus.CANCELLED, cancelled.status)
        assertFalse(center.uiState.value.activeJobs.any { it.jobId == job.jobId })
        assertTrue(center.uiState.value.historyJobs.any { it.jobId == job.jobId })
    }

    @Test
    fun `waiting workflow checkpoint and stepper survive process restart`() = runBlocking {
        val store = InMemoryProcessStore()
        val firstCenter = newCenter(store)
        val job = (firstCenter.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.RE_FIX,
                displayName = "Re-Fix",
                resourceKeys = setOf("content://excluder/tree"),
            ),
        ) as JobSubmissionResult.Accepted).job
        firstCenter.defineWorkflow(
            job.jobId,
            listOf(
                ProcessWorkflowStepSpec("scan", "Scan"),
                ProcessWorkflowStepSpec("select", "Review", requiresUserAction = true),
                ProcessWorkflowStepSpec("repair", "Repair"),
            ),
        )
        firstCenter.waitForUser(
            jobId = job.jobId,
            completedStepKey = "scan",
            waitingStepKey = "select",
            stageLabel = "Review recovered folders",
            checkpointJson = """{"kind":"refix","folders":[{"id":"one"}]}""",
        )

        val restartedCenter = newCenter(store)
        restartedCenter.initializeAndRecoverOnStartup()
        val recoveredJob = restartedCenter.uiState.value.jobs.first { it.jobId == job.jobId }
        assertEquals(ProcessJobStatus.WAITING_FOR_USER, recoveredJob.status)
        assertTrue(recoveredJob.checkpointJson.contains("\"kind\":\"refix\""))
        val steps = restartedCenter.uiState.value.workflowStepsByJobId[job.jobId].orEmpty()
        assertEquals(3, steps.size)
        assertEquals(ProcessWorkflowStepStatus.COMPLETED, steps.first().status)
        assertEquals(ProcessWorkflowStepStatus.WAITING_FOR_USER, steps[1].status)
        assertEquals(ProcessWorkflowStepStatus.PENDING, steps[2].status)
    }

    @Test
    fun `log sanitizer redacts secrets tokens cookies passwords`() {
        val raw = "token=abc123 password=mySecretValue cookie=SID=xyz api_key=AIza12345 Authorization: Bearer eyJhbGciOiJIUzI1NiJ9"
        val clean = LogSanitizer.sanitize(raw)
        assertFalse(clean.contains("abc123"))
        assertFalse(clean.contains("mySecretValue"))
        assertFalse(clean.contains("AIza12345"))
        assertFalse(clean.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertTrue(clean.contains("[REDACTED]"))
    }

    @Test
    fun `timestamp formatter converts UTC epoch to local display string`() {
        val utcMs = 1_766_151_912_000L // 2025-12-19 13:45:12 UTC
        val bkk = ProcessTimestampFormatter.formatLocalFull(utcMs, TimeZone.getTimeZone("Asia/Bangkok"))
        assertEquals("19 Dec 2025, 20:45:12", bkk)
        assertEquals("1m 05s", ProcessTimestampFormatter.formatDuration(65_000L))
    }

    @Test
    fun `log filtering hides debug by default and supports search and severity filters`() = runBlocking {
        val center = newCenter()
        val job = (center.submitJob(
            JobSubmissionRequest(type = ProcessJobType.MOVE, displayName = "Move"),
        ) as JobSubmissionResult.Accepted).job

        center.logEvent(jobId = job.jobId, severity = ProcessLogSeverity.DEBUG, description = "Internal trace")
        center.logEvent(jobId = job.jobId, severity = ProcessLogSeverity.WARNING, fileName = "ch02.cbz", description = "Retry needed")
        center.logEvent(jobId = job.jobId, severity = ProcessLogSeverity.ERROR, fileName = "ch03.cbz", description = "Read failed")

        val defaultLogs = center.uiState.value.filteredLogs()
        assertTrue(defaultLogs.none { it.severity == ProcessLogSeverity.DEBUG })

        center.updateLogFilter(ProcessLogFilter.WARNING)
        val warnLogs = center.uiState.value.filteredLogs()
        assertEquals(1, warnLogs.size)
        assertEquals("ch02.cbz", warnLogs.first().fileName)

        center.updateLogFilter(ProcessLogFilter.ALL)
        center.updateLogSearch("ch03")
        assertEquals(1, center.uiState.value.filteredLogs().size)

        center.updateLogSearch("")
        center.toggleShowDebugLogs()
        assertTrue(center.uiState.value.filteredLogs().any { it.severity == ProcessLogSeverity.DEBUG })
    }

    @Test
    fun `all Process Center preferences are registered in backup registry and round-trip`() {
        val uncovered = BackupSettingsRegistry.findUncoveredPrefKeys(
            BrowserPreferences.declaredPreferenceKeyNames(),
        )
        assertTrue("Uncovered pref keys: $uncovered", uncovered.isEmpty())

        val original = BrowserSettingsState(
            processCenterEnabled = false,
            processCenterShowCapsuleWhenIdle = true,
            processCenterGlassStyle = false,
            processCenterCompactRows = true,
            processCenterAutoCollapseOnComplete = false,
            processCenterShowCompletedInCapsule = false,
            processCenterAnimationsEnabled = false,
            processCenterLogRetentionDays = 180,
        )
        val snapshot = BrowserBackupSnapshot(
            exportedAtMs = 123456L,
            settings = BackupSettingsRecord.fromSettings(original),
        )
        val encoded = BrowserDataBackupCodec.encode(snapshot)
        val decoded = BrowserDataBackupCodec.decode(encoded)
        assertTrue(decoded is BackupParseResult.Success)
        val restoredSettings = (decoded as BackupParseResult.Success).snapshot.settings?.applyOnto(BrowserSettingsState())
        assertNotNull(restoredSettings)
        assertEquals(false, restoredSettings?.processCenterEnabled)
        assertEquals(true, restoredSettings?.processCenterShowCapsuleWhenIdle)
        assertEquals(false, restoredSettings?.processCenterGlassStyle)
        assertEquals(true, restoredSettings?.processCenterCompactRows)
        assertEquals(false, restoredSettings?.processCenterAutoCollapseOnComplete)
        assertEquals(false, restoredSettings?.processCenterShowCompletedInCapsule)
        assertEquals(false, restoredSettings?.processCenterAnimationsEnabled)
        assertEquals(180, restoredSettings?.processCenterLogRetentionDays)
    }
}
