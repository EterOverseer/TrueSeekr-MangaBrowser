package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.BrowserDatabase
import com.example.data.db.ProcessActivityLogEntity
import com.example.data.db.ProcessJobEntity
import com.example.data.prefs.BrowserSettingsState
import com.example.process.GlobalProcessCenter
import com.example.process.JobSubmissionRequest
import com.example.process.JobSubmissionResult
import com.example.process.ProcessJobStatus
import com.example.process.ProcessJobType
import com.example.process.ProcessLogSeverity
import com.example.process.ProcessPersistenceStore
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.process.ProcessPanelTab
import com.example.ui.components.ProcessCenterScreen
import com.example.ui.theme.TrueSeekrBrowserTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GlobalProcessCenterRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: BrowserDatabase
    private lateinit var store: ProcessPersistenceStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, BrowserDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        store = object : ProcessPersistenceStore {
            override suspend fun upsertJob(job: ProcessJobEntity) = db.processJobDao().upsert(job)
            override suspend fun getJobById(jobId: String): ProcessJobEntity? = db.processJobDao().getById(jobId)
            override suspend fun getUnfinishedJobsOnce(): List<ProcessJobEntity> = db.processJobDao().getUnfinishedOnce()
            override suspend fun getAllJobsOnce(): List<ProcessJobEntity> = db.processJobDao().getAllOnce()
            override suspend fun pruneFinishedJobsOlderThan(cutoffUtcMs: Long): Int = db.processJobDao().pruneFinishedOlderThan(cutoffUtcMs)
            override suspend fun clearFinishedJobs(): Int = db.processJobDao().clearFinished()
            override suspend fun insertLog(log: ProcessActivityLogEntity): Long = db.processActivityLogDao().insert(log)
            override suspend fun getRecentLogsOnce(limit: Int): List<ProcessActivityLogEntity> = db.processActivityLogDao().getRecentOnce(limit)
            override suspend fun pruneLogsOlderThanPreservingUnfinished(cutoffUtcMs: Long): Int =
                db.processActivityLogDao().deleteOlderThanPreservingUnfinished(cutoffUtcMs)
            override suspend fun clearFinishedLogs(): Int = db.processActivityLogDao().clearFinishedLogs()
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `startup recovery marks unfinished destructive job NEEDS_ATTENTION`() = runBlocking {
        val now = 1_766_200_000_000L
        db.processJobDao().upsert(
            ProcessJobEntity(
                jobId = "interrupted_delete_1",
                jobType = ProcessJobType.DELETE.id,
                displayName = "Compare & Delete (3)",
                createdAtUtcMs = now - 60_000L,
                startedAtUtcMs = now - 60_000L,
                updatedAtUtcMs = now - 30_000L,
                status = ProcessJobStatus.RUNNING.id,
                isDestructive = true,
            ),
        )

        val center = GlobalProcessCenter(
            store = store,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockUtcMs = { now },
        )
        center.initializeAndRecoverOnStartup()

        val recovered = db.processJobDao().getById("interrupted_delete_1")
        assertEquals(ProcessJobStatus.NEEDS_ATTENTION.id, recovered?.status)
        val logs = db.processActivityLogDao().getByJobIdOnce("interrupted_delete_1")
        assertTrue(logs.any { it.severity == ProcessLogSeverity.WARNING.id })
    }

    @Test
    fun `90 day retention preserves logs for unfinished jobs and prunes old finished logs`() = runBlocking {
        val now = 1_766_200_000_000L
        val oldTs = now - (120L * 24L * 60L * 60L * 1000L)

        db.processJobDao().upsert(
            ProcessJobEntity(
                jobId = "old_finished_job",
                jobType = ProcessJobType.SCAN.id,
                displayName = "Old Scan",
                createdAtUtcMs = oldTs,
                updatedAtUtcMs = oldTs,
                completedAtUtcMs = oldTs,
                status = ProcessJobStatus.COMPLETED.id,
            ),
        )
        db.processJobDao().upsert(
            ProcessJobEntity(
                jobId = "old_attention_job",
                jobType = ProcessJobType.DELETE.id,
                displayName = "Old Interrupted Delete",
                createdAtUtcMs = oldTs,
                updatedAtUtcMs = oldTs,
                status = ProcessJobStatus.NEEDS_ATTENTION.id,
                isDestructive = true,
            ),
        )
        db.processActivityLogDao().insert(
            ProcessActivityLogEntity(
                jobId = "old_finished_job",
                timestampUtcMs = oldTs,
                operationType = ProcessJobType.SCAN.id,
                category = "SCAN",
                severity = "INFO",
                description = "Should be pruned",
            ),
        )
        db.processActivityLogDao().insert(
            ProcessActivityLogEntity(
                jobId = "old_attention_job",
                timestampUtcMs = oldTs,
                operationType = ProcessJobType.DELETE.id,
                category = "COMPARE_DELETE",
                severity = "WARNING",
                description = "Must be preserved",
            ),
        )

        val center = GlobalProcessCenter(
            store = store,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockUtcMs = { now },
        )
        center.initializeAndRecoverOnStartup()

        val remainingLogs = db.processActivityLogDao().getRecentOnce(50)
        assertEquals(1, remainingLogs.size)
        assertEquals("old_attention_job", remainingLogs.first().jobId)
    }

    @Test
    fun `dedicated process center screen shows tabs and back button does not cancel running job`() = runBlocking {
        var cancelled = false
        var closed = false
        val center = GlobalProcessCenter(
            store = store,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
        val job = (center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.CBZ_CONVERSION,
                displayName = "Quick Converter (4)",
                totalItems = 4,
                supportsPause = true,
                onCancelRequested = { cancelled = true },
            ),
        ) as JobSubmissionResult.Accepted).job

        composeRule.setContent {
            val uiState by center.uiState.collectAsState()
            TrueSeekrBrowserTheme(darkTheme = true) {
                ProcessCenterScreen(
                    processCenter = center,
                    state = uiState,
                    settings = BrowserSettingsState(),
                    onClose = { closed = true },
                    onRequestExportLogs = {},
                    onClearFinishedLogs = {},
                    onClearFinishedHistory = {},
                )
            }
        }

        composeRule.onNodeWithTag("process_center_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("process_center_capsule").assertDoesNotExist()
        composeRule.onNodeWithTag("pc_tab_active").assertIsDisplayed()
        composeRule.onNodeWithTag("pc_tab_queue").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ProcessPanelTab.QUEUE, center.uiState.value.selectedTab)
        composeRule.onNodeWithTag("pc_tab_logs").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ProcessPanelTab.LOGS, center.uiState.value.selectedTab)
        composeRule.onNodeWithTag("pc_tab_history").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ProcessPanelTab.HISTORY, center.uiState.value.selectedTab)

        composeRule.onNodeWithTag("pc_screen_back_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(closed)
        assertFalse(cancelled)
        assertFalse(center.isCancelRequested(job.jobId))
        assertEquals(ProcessJobStatus.RUNNING, center.uiState.value.jobs.first().status)
    }
}
