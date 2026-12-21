package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.manga.MangaBackgroundWorkService
import com.example.process.JobConcurrencyPolicy
import com.example.process.ProcessCenterNotificationSummary
import com.example.process.ProcessJobStatus
import com.example.process.ProcessJobType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GlobalJobSchedulerRobolectricTest {

    @Test
    fun processCenterNotificationHasZeroActionButtonsAndTargetsJobId() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val summary = ProcessCenterNotificationSummary(
            hasActiveJobs = true,
            activeCount = 2,
            primaryJobId = "job_refix_42",
            primaryTitle = "Re-Fix Manga",
            stageOrFile = "chapter_01.cbz",
            completedItems = 3,
            totalItems = 10,
            progressPercent = 30,
            primaryStage = "Converting",
            primaryStatus = ProcessJobStatus.RUNNING,
            runningCount = 1,
            queuedCount = 1,
            currentFile = "chapter_01.cbz",
            primaryJobType = ProcessJobType.RE_FIX,
        )

        val notification = MangaBackgroundWorkService.buildProcessCenterNotification(context, summary)
        assertNotNull(notification.contentIntent)
        val actionsCount = notification.actions?.size ?: 0
        assertEquals("Notification must have ZERO Cancel/Stop/Delete action buttons", 0, actionsCount)

        val openIntent = MangaBackgroundWorkService.createOpenProcessCenterIntent(context, "job_refix_42")
        assertTrue(openIntent.getBooleanExtra(MangaBackgroundWorkService.EXTRA_OPEN_PROCESS_CENTER, false))
        assertEquals(
            "job_refix_42",
            openIntent.getStringExtra(MangaBackgroundWorkService.EXTRA_OPEN_PROCESS_CENTER_JOB_ID),
        )
    }

    @Test
    fun jobConcurrencyPolicyJsonRoundTripInAndroidRuntime() {
        val original = JobConcurrencyPolicy(
            maxEnhancerJobs = 2,
            maxCbzConverterJobs = 1,
            maxReFixJobs = 2,
            maxLargeArchiveJobs = 2,
            maxModelDownloads = 3,
            maxIndependentLightJobs = 5,
            prioritizeRecoveryAndEnhancement = false,
            backgroundExecutionEnabled = true,
            notificationMinUpdateIntervalMs = 500L,
        )
        val restored = JobConcurrencyPolicy.fromJson(original.toJson())
        assertEquals(original, restored)
    }
}
