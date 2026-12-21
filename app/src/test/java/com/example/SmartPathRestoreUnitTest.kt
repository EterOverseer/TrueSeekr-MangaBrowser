package com.example

import com.example.data.backup.BackupDirectoryRecord
import com.example.data.backup.BackupSettingsRecord
import com.example.data.backup.BrowserBackupSnapshot
import com.example.data.backup.PathValidationStatus
import com.example.data.backup.SmartPathProbeResult
import com.example.data.backup.SmartPathRestoreManager
import com.example.data.prefs.BrowserSettingsState
import com.example.manga.DefaultDirectoryKind
import com.example.manga.LibraryDirectoryConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartPathRestoreUnitTest {

    private fun validProbe(readOnly: Boolean = false) = SmartPathProbeResult(
        status = if (readOnly) PathValidationStatus.VALID_READ_ONLY else PathValidationStatus.VALID_ACCESSIBLE,
        hasReadPermission = true,
        hasWritePermission = !readOnly,
        detailMessage = if (readOnly) "Read-only" else "OK",
    )

    private fun snapshotWithAllThree(
        lib: String = "content://com.android.externalstorage.documents/tree/primary%3AManga",
        conv: String = "content://com.android.externalstorage.documents/tree/primary%3ACBZ",
        excl: String = "content://com.android.externalstorage.documents/tree/primary%3AExcluder",
        version: Int = BrowserBackupSnapshot.CURRENT_VERSION,
    ) = BrowserBackupSnapshot(
        version = version,
        settings = BackupSettingsRecord(
            mangaLibraryUri = lib,
            converterOutputUri = conv,
            excluderMangaUri = excl,
        ),
        directories = listOf(
            BackupDirectoryRecord(
                id = "def_manga",
                displayName = "MangaFolder",
                treeUri = lib,
                isDefault = true,
                defaultKindId = DefaultDirectoryKind.MANGA_LIBRARY.id,
                pathHint = "MangaFolder",
                orderIndex = 0,
                isLocked = true,
            ),
            BackupDirectoryRecord(
                id = "def_cbz",
                displayName = "CBZ Converter Path",
                treeUri = conv,
                isDefault = true,
                defaultKindId = DefaultDirectoryKind.DESTINATION.id,
                pathHint = "CBZ Converter Path",
                orderIndex = 1,
                isLocked = true,
            ),
            BackupDirectoryRecord(
                id = "def_excl",
                displayName = "Excluder Manga",
                treeUri = excl,
                isDefault = true,
                defaultKindId = DefaultDirectoryKind.EXCLUDER_MANGA.id,
                pathHint = "Excluder Manga",
                orderIndex = 2,
                isLocked = true,
            ),
        ),
    )

    @Test
    fun `01 same-device all valid paths enables one-tap restore`() {
        val plan = SmartPathRestoreManager.buildPlan(
            snapshot = snapshotWithAllThree(),
            currentSettings = BrowserSettingsState(),
            currentDirectories = LibraryDirectoryConfig(),
            probe = { _, _ -> validProbe() },
        )
        assertEquals(3, plan.items.size)
        assertEquals(3, plan.validCount)
        assertEquals(0, plan.problemCount)
        assertTrue(plan.canOneTapRestore)
    }

    @Test
    fun `02 one missing path disables one-tap and flags exact item`() {
        val snap = snapshotWithAllThree()
        val plan = SmartPathRestoreManager.buildPlan(
            snapshot = snap,
            currentSettings = BrowserSettingsState(),
            currentDirectories = LibraryDirectoryConfig(),
            probe = { uri, _ ->
                if (uri.contains("CBZ")) {
                    SmartPathProbeResult(PathValidationStatus.MISSING, false, false, "Deleted")
                } else {
                    validProbe()
                }
            },
        )
        assertFalse(plan.canOneTapRestore)
        assertEquals(1, plan.problemCount)
        assertEquals(2, plan.validCount)
    }

    @Test
    fun `03 multiple missing paths are consolidated in one plan`() {
        val plan = SmartPathRestoreManager.buildPlan(
            snapshot = snapshotWithAllThree(),
            currentSettings = BrowserSettingsState(),
            currentDirectories = LibraryDirectoryConfig(),
            probe = { _, _ -> SmartPathProbeResult(PathValidationStatus.MISSING, false, false, "Gone") },
        )
        assertEquals(3, plan.problemCount)
        assertEquals(0, plan.validCount)
    }

    @Test
    fun `04 read-only directory is flagged as VALID_READ_ONLY and usable`() {
        val plan = SmartPathRestoreManager.buildPlan(
            snapshot = snapshotWithAllThree(),
            currentSettings = BrowserSettingsState(),
            currentDirectories = LibraryDirectoryConfig(),
            probe = { _, _ -> validProbe(readOnly = true) },
        )
        assertTrue(plan.items.all { it.status == PathValidationStatus.VALID_READ_ONLY })
        assertTrue(plan.items.all { it.hasReadPermission && !it.hasWritePermission })
        assertTrue(plan.canOneTapRestore)
    }

    @Test
    fun `05 denied SAF permission is reported as PERMISSION_DENIED`() {
        val plan = SmartPathRestoreManager.buildPlan(
            snapshot = snapshotWithAllThree(),
            currentSettings = BrowserSettingsState(),
            currentDirectories = LibraryDirectoryConfig(),
            probe = { _, _ ->
                SmartPathProbeResult(PathValidationStatus.PERMISSION_DENIED, false, false, "No SAF grant")
            },
        )
        assertTrue(plan.items.all { it.status == PathValidationStatus.PERMISSION_DENIED })
        assertFalse(plan.canOneTapRestore)
    }

    @Test
    fun `06 different device paths can be remapped via root folder matching`() {
        val initial = SmartPathRestoreManager.buildPlan(
            snapshot = snapshotWithAllThree(),
            currentSettings = BrowserSettingsState(),
            currentDirectories = LibraryDirectoryConfig(),
            probe = { uri, _ ->
                if (uri.contains("new_device")) validProbe()
                else SmartPathProbeResult(PathValidationStatus.PERMISSION_DENIED, false, false, "Old device URI")
            },
        )
        val (remapped, mappedCount) = SmartPathRestoreManager.suggestSubdirectoryMappings(
            plan = initial,
            childFolderNameToUri = mapOf(
                "MangaFolder" to "content://new_device/MangaFolder",
                "CBZ Converter Path" to "content://new_device/CBZ",
                "Excluder Manga" to "content://new_device/Excluder",
            ),
            probe = { uri, _ ->
                if (uri.contains("new_device")) validProbe()
                else SmartPathProbeResult(PathValidationStatus.MISSING)
            },
        )
        assertEquals(3, mappedCount)
        assertTrue(remapped.canOneTapRestore)
    }

    @Test
    fun `07 older backup version adds compatibility warning safely`() {
        val plan = SmartPathRestoreManager.buildPlan(
            snapshot = snapshotWithAllThree(version = 4),
            currentSettings = BrowserSettingsState(),
            currentDirectories = LibraryDirectoryConfig(),
            probe = { _, _ -> validProbe() },
        )
        assertTrue(plan.warnings.any { it.contains("v4") })
        assertTrue(plan.canOneTapRestore)
    }

    @Test
    fun `08 backup with no saved paths handles empty gracefully`() {
        val emptySnap = BrowserBackupSnapshot(version = BrowserBackupSnapshot.CURRENT_VERSION)
        val plan = SmartPathRestoreManager.buildPlan(
            snapshot = emptySnap,
            currentSettings = BrowserSettingsState(),
            currentDirectories = LibraryDirectoryConfig(),
            probe = { _, _ -> validProbe() },
        )
        assertFalse(plan.hasAnySavedPaths)
        assertTrue(plan.warnings.isNotEmpty())
    }

    @Test
    fun `09 failure during multi-path restore rolls back cleanly`() = runBlocking {
        val current = BrowserSettingsState(mangaLibraryUri = "content://old/lib")
        val plan = SmartPathRestoreManager.buildPlan(
            snapshot = snapshotWithAllThree(),
            currentSettings = current,
            currentDirectories = LibraryDirectoryConfig(),
            probe = { _, _ -> validProbe() },
        )
        var lastWrittenLib = current.mangaLibraryUri
        var callCount = 0
        val res = SmartPathRestoreManager.applyPlanAtomically(
            plan = plan,
            currentSettings = current,
            currentDirectories = LibraryDirectoryConfig(),
            persistPaths = { lib, _, _, _ ->
                callCount++
                if (callCount == 1) throw IllegalStateException("disk error")
                lastWrittenLib = lib
            },
        )
        assertTrue(res.rolledBack)
        assertEquals("content://old/lib", lastWrittenLib)
    }

    @Test
    fun `10 preserves valid existing working paths when backup paths are invalid`() = runBlocking {
        val current = BrowserSettingsState(
            mangaLibraryUri = "content://working/lib",
            converterOutputUri = "content://working/conv",
        )
        val plan = SmartPathRestoreManager.buildPlan(
            snapshot = snapshotWithAllThree(lib = "content://broken/lib", conv = "content://broken/conv"),
            currentSettings = current,
            currentDirectories = LibraryDirectoryConfig(),
            probe = { uri, _ ->
                if (uri.startsWith("content://working")) validProbe()
                else SmartPathProbeResult(PathValidationStatus.MISSING, false, false, "Missing")
            },
        )
        var finalLib = ""
        var finalConv = ""
        val result = SmartPathRestoreManager.applyPlanAtomically(
            plan = plan,
            currentSettings = current,
            currentDirectories = LibraryDirectoryConfig(),
            persistPaths = { lib, conv, _, _ ->
                finalLib = lib
                finalConv = conv
            },
        )
        assertFalse(result.rolledBack)
        assertEquals("content://working/lib", finalLib)
        assertEquals("content://working/conv", finalConv)
        assertEquals(2, result.preservedCount)
    }
}
