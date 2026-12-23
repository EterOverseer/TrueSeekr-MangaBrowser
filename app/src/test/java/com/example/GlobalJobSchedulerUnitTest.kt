package com.example

import com.example.data.backup.BackupSettingsRecord
import com.example.data.backup.BackupSettingsRegistry
import com.example.data.backup.BrowserBackupSnapshot
import com.example.data.backup.BrowserDataBackupCodec
import com.example.data.backup.BackupParseResult
import com.example.data.prefs.BrowserPreferences
import com.example.data.prefs.BrowserSettingsState
import com.example.process.JobConcurrencyPolicy
import com.example.process.JobLockMode
import com.example.process.JobPriority
import com.example.process.JobPriorityManager
import com.example.process.JobResourceLockManager
import com.example.process.JobStateMachine
import com.example.process.ProcessJobStatus
import com.example.process.ProcessJobType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalJobSchedulerUnitTest {

    @Test
    fun concurrencyPolicyMapsAllJobTypesIncludingPatch2And3() {
        val policy = JobConcurrencyPolicy(
            maxEnhancerJobs = 1,
            maxCbzConverterJobs = 1,
            maxReFixJobs = 1,
            maxLargeArchiveJobs = 2,
            maxModelDownloads = 3,
            maxIndependentLightJobs = 4,
        )
        assertEquals(1, policy.limitFor(ProcessJobType.MANGA_IMAGE_ENHANCEMENT))
        assertEquals(1, policy.limitFor(ProcessJobType.CBZ_CONVERSION))
        assertEquals(1, policy.limitFor(ProcessJobType.RE_FIX))
        assertEquals(2, policy.limitFor(ProcessJobType.CAS))
        assertEquals(1, policy.limitFor(ProcessJobType.IMPORT))
        assertEquals(3, policy.limitFor(ProcessJobType.MODEL_DOWNLOAD))
        assertEquals(4, policy.limitFor(ProcessJobType.FILTER_UPDATE))
        assertEquals(4, policy.limitFor(ProcessJobType.CBZ_DUPLICATE_SCAN))
    }

    @Test
    fun priorityManagerOrdersImportAboveReFixAboveScanAndDuplicateScan() {
        assertEquals(JobPriority.CRITICAL, JobPriorityManager.defaultPriorityFor(ProcessJobType.IMPORT))
        assertEquals(JobPriority.HIGH, JobPriorityManager.defaultPriorityFor(ProcessJobType.RE_FIX))
        assertEquals(JobPriority.LOW, JobPriorityManager.defaultPriorityFor(ProcessJobType.FILTER_UPDATE))
        assertEquals(JobPriority.LOW, JobPriorityManager.defaultPriorityFor(ProcessJobType.CBZ_DUPLICATE_SCAN))
        assertTrue(
            JobPriorityManager.defaultPriorityFor(ProcessJobType.RE_FIX).weight >
                JobPriorityManager.defaultPriorityFor(ProcessJobType.CBZ_DUPLICATE_SCAN).weight,
        )
    }

    @Test
    fun resourceLockManagerAllowsConcurrentReadsAndBlocksWriteOverlap() {
        val manager = JobResourceLockManager()
        val active = setOf("jobA", "jobB", "jobC")

        val readA = manager.tryAcquire("jobA", setOf("content://tree/root/manga/ch1.cbz"), JobLockMode.READ, active)
        val readB = manager.tryAcquire("jobB", setOf("content://tree/root/manga/ch1.cbz"), JobLockMode.READ, active)
        assertTrue(readA.acquired)
        assertTrue(readB.acquired)

        val writeParent = manager.tryAcquire("jobC", setOf("content://tree/root/manga"), JobLockMode.WRITE, active)
        assertFalse(writeParent.acquired)
        assertTrue(writeParent.blockingJobIds.contains("jobA"))
        assertTrue(writeParent.blockingJobIds.contains("jobB"))

        manager.releaseForJob("jobA")
        manager.releaseForJob("jobB")
        val retryWrite = manager.tryAcquire("jobC", setOf("content://tree/root/manga"), JobLockMode.WRITE, active)
        assertTrue(retryWrite.acquired)
    }

    @Test
    fun stateMachinePreventsCompletedToRunningTransition() {
        assertTrue(JobStateMachine.canTransition(ProcessJobStatus.QUEUED, ProcessJobStatus.RUNNING))
        assertTrue(JobStateMachine.canTransition(ProcessJobStatus.RUNNING, ProcessJobStatus.COMPLETED))
        assertFalse(JobStateMachine.canTransition(ProcessJobStatus.COMPLETED, ProcessJobStatus.RUNNING))
        assertTrue(JobStateMachine.canTransition(ProcessJobStatus.FAILED, ProcessJobStatus.QUEUED))
        assertTrue(JobStateMachine.canTransition(ProcessJobStatus.RUNNING, ProcessJobStatus.WAITING_FOR_USER))
        assertTrue(JobStateMachine.canTransition(ProcessJobStatus.WAITING_FOR_USER, ProcessJobStatus.RUNNING))
        assertTrue(JobStateMachine.canTransition(ProcessJobStatus.WAITING_FOR_USER, ProcessJobStatus.CANCELLED))
        assertFalse(JobStateMachine.canTransition(ProcessJobStatus.PENDING, ProcessJobStatus.WAITING_FOR_USER))
        assertTrue(ProcessJobStatus.WAITING_FOR_USER.isActive)
    }

    @Test
    fun backupSettingsRegistryCoversEveryDeclaredPreferenceKey() {
        val uncovered = BackupSettingsRegistry.findUncoveredPrefKeys(
            BrowserPreferences.declaredPreferenceKeyNames(),
        )
        assertTrue("Uncovered DataStore keys: $uncovered", uncovered.isEmpty())
    }

    @Test
    fun backupCodecV7RoundTripsSchedulerAdBlockAndMediaSettings() {
        val state = BrowserSettingsState(
            schedulerNotificationsEnabled = false,
            schedulerIncludeHistoryInBackup = true,
            adBlockProtectionMode = "maximum",
            filterUpdateFrequency = "daily",
            adBlockCosmeticFiltering = false,
            adBlockTrackingProtection = true,
            adBlockRedirectBlocking = true,
            adBlockExternalAppBlocking = false,
            mediaAutoDetectEnabled = false,
            mediaBackgroundPlaybackEnabled = true,
            mediaMiniControlsEnabled = false,
        )
        val snapshot = BrowserBackupSnapshot(
            version = BrowserBackupSnapshot.CURRENT_VERSION,
            settings = BackupSettingsRecord.fromSettings(state),
        )
        val encoded = BrowserDataBackupCodec.encode(snapshot)
        val decoded = BrowserDataBackupCodec.decode(encoded)
        assertTrue(decoded is BackupParseResult.Success)
        val restored = (decoded as BackupParseResult.Success).snapshot.settings!!.applyOnto(BrowserSettingsState())
        assertEquals(false, restored.schedulerNotificationsEnabled)
        assertEquals(true, restored.schedulerIncludeHistoryInBackup)
        assertEquals("maximum", restored.adBlockProtectionMode)
        assertEquals("daily", restored.filterUpdateFrequency)
        assertEquals(false, restored.adBlockCosmeticFiltering)
        assertEquals(false, restored.adBlockExternalAppBlocking)
        assertEquals(false, restored.mediaAutoDetectEnabled)
        assertEquals(true, restored.mediaBackgroundPlaybackEnabled)
        assertEquals(false, restored.mediaMiniControlsEnabled)
    }
}
