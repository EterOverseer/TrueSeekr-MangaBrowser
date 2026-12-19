package com.example

import com.example.browser.BarHeightRegistry
import com.example.browser.BrowserBarBlock
import com.example.browser.BrowserBarDesignConfig
import com.example.data.backup.BackupDirectoryRecord
import com.example.data.backup.BackupParseResult
import com.example.data.backup.BrowserBackupZipCodec
import com.example.data.backup.BrowserDataBackupCodec
import com.example.manga.DefaultDirectoryKind
import com.example.manga.DirectoryMutationResult
import com.example.manga.LibraryDirectoryConfig
import com.example.manga.LibraryDirectoryManager
import com.example.manga.MangaMetadataUtils
import com.example.manga.ReFixFolderResult
import com.example.manga.ReFixFolderStatus
import com.example.manga.ReFixUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpgradeFeaturesUnitTest {

    @Test
    fun `system directories cannot be unlocked, renamed, or removed`() {
        val base = LibraryDirectoryManager.initializeOrSync(
            config = LibraryDirectoryConfig(),
            legacyMangaLibraryUri = "content://tree/manga",
            legacyConverterOutputUri = "content://tree/cbz_out",
            legacyExcluderMangaUri = "content://tree/excluder",
        )

        val mangaEntry = base.entries.first { it.defaultKind == DefaultDirectoryKind.MANGA_LIBRARY }
        val converterEntry = base.entries.first { it.defaultKind == DefaultDirectoryKind.DESTINATION }
        val excluderEntry = base.entries.first { it.defaultKind == DefaultDirectoryKind.EXCLUDER_MANGA }

        listOf(mangaEntry, converterEntry, excluderEntry).forEach { sys ->
            assertTrue(sys.isSystemProtected)
            assertTrue(sys.effectiveLocked)

            // Cannot unlock a system directory
            val unlockRes = LibraryDirectoryManager.setDirectoryLocked(base, sys.id, locked = false)
            assertEquals(DirectoryMutationResult.ProtectedOrLocked, unlockRes)

            // Editing cannot rename or unlock a system directory
            val editRes = LibraryDirectoryManager.editDirectory(
                config = base,
                entryId = sys.id,
                newDisplayName = "HackedName",
                newTreeUri = null,
                newLocked = false,
            ) as DirectoryMutationResult.Success
            assertEquals(sys.displayName, editRes.affectedEntry.displayName)
            assertTrue(editRes.affectedEntry.effectiveLocked)

            // Removing a system directory leaves it intact
            val (afterRemove, _) = LibraryDirectoryManager.removeDirectory(base, sys.id)
            assertEquals(3, afterRemove.entries.size)
            assertTrue(afterRemove.entries.any { it.id == sys.id })
        }
    }

    @Test
    fun `custom source folder lock blocks removal until unlocked and persists lock flag`() {
        val base = LibraryDirectoryManager.initializeOrSync(
            config = LibraryDirectoryConfig(),
            legacyMangaLibraryUri = "content://tree/manga",
            legacyConverterOutputUri = "content://tree/cbz_out",
        )

        val added = (
            LibraryDirectoryManager.addDirectory(
                config = base,
                displayName = "RAW Scans",
                treeUri = "content://tree/raw",
                newId = "src_raw",
                isLocked = true,
            ) as DirectoryMutationResult.Success
        ).config

        val custom = added.entries.first { it.id == "src_raw" }
        assertFalse(custom.isSystemProtected)
        assertTrue(custom.isLocked)
        assertTrue(custom.effectiveLocked)

        // Round-trip preserves lock flag
        val decoded = LibraryDirectoryConfig.decode(added.encode())
        assertTrue(decoded.entries.first { it.id == "src_raw" }.isLocked)

        // Locked custom folder cannot be removed
        val (blockedRemove, _) = LibraryDirectoryManager.removeDirectory(decoded, "src_raw")
        assertTrue(blockedRemove.entries.any { it.id == "src_raw" })

        // Unlock then remove succeeds
        val unlocked = (
            LibraryDirectoryManager.setDirectoryLocked(decoded, "src_raw", locked = false)
                as DirectoryMutationResult.Success
        ).config
        assertFalse(unlocked.entries.first { it.id == "src_raw" }.effectiveLocked)

        val (afterRemove, _) = LibraryDirectoryManager.removeDirectory(unlocked, "src_raw")
        assertFalse(afterRemove.entries.any { it.id == "src_raw" })
    }

    @Test
    fun `legacy directory config upgrades Thai names and ensures Excluder Manga role exists`() {
        val legacyEncoded = "v1|i=1|e=default_manga_library,%E0%B8%84%E0%B8%A5%E0%B8%B1%E0%B8%87%E0%B8%A1%E0%B8%B1%E0%B8%87%E0%B8%87%E0%B8%B0,content%3A%2F%2Ftree%2Flib,1,manga_library;default_destination,%E0%B9%82%E0%B8%9F%E0%B8%A5%E0%B9%80%E0%B8%94%E0%B8%AD%E0%B8%A3%E0%B9%8C%E0%B8%9B%E0%B8%A5%E0%B8%B2%E0%B8%A2%E0%B8%97%E0%B8%B2%E0%B8%87,content%3A%2F%2Ftree%2Fdest,1,destination"
        val decoded = LibraryDirectoryConfig.decode(legacyEncoded)
        val synced = LibraryDirectoryManager.initializeOrSync(
            config = decoded,
            legacyMangaLibraryUri = "content://tree/lib",
            legacyConverterOutputUri = "content://tree/dest",
            legacyExcluderMangaUri = "",
        )
        assertEquals(3, synced.entries.size)
        assertEquals(
            "MangaFolder",
            synced.entries.first { it.defaultKind == DefaultDirectoryKind.MANGA_LIBRARY }.displayName,
        )
        assertEquals(
            "CBZ Converter Path",
            synced.entries.first { it.defaultKind == DefaultDirectoryKind.DESTINATION }.displayName,
        )
        assertEquals(
            "Excluder Manga",
            synced.entries.first { it.defaultKind == DefaultDirectoryKind.EXCLUDER_MANGA }.displayName,
        )
        assertTrue(synced.entries.all { it.isSystemProtected && it.effectiveLocked })
    }

    @Test
    fun `stripTimestampSuffixForRecovery strips Excluder timestamps cleanly`() {
        assertEquals(
            "Solo Leveling Ch 10",
            MangaMetadataUtils.stripTimestampSuffixForRecovery("Solo Leveling Ch 10_20261218_164500"),
        )
        assertEquals(
            "My Manga",
            MangaMetadataUtils.stripTimestampSuffixForRecovery("My Manga_20261218_164500_2"),
        )
        assertEquals(
            "Plain Folder",
            MangaMetadataUtils.stripTimestampSuffixForRecovery("Plain Folder"),
        )
        assertEquals(
            "_20261218_164500",
            MangaMetadataUtils.stripTimestampSuffixForRecovery("_20261218_164500"),
        )
    }

    @Test
    fun `refix state defaults cleanup off and reports deletable succeeded folders accurately`() {
        val defaultState = ReFixUiState()
        assertFalse(defaultState.deleteSucceededSourcesChecked)
        assertFalse(defaultState.hasDeletableSucceededSources)

        val onlyFailed = defaultState.copy(
            results = listOf(
                ReFixFolderResult(
                    folderId = "f1",
                    folderName = "CorruptFolder",
                    status = ReFixFolderStatus.FAILED,
                    hasZeroReadableMedia = true,
                    failureReason = "Zero readable images",
                ),
            ),
        )
        assertFalse(onlyFailed.hasDeletableSucceededSources)

        val mixed = defaultState.copy(
            results = listOf(
                ReFixFolderResult(
                    folderId = "f1",
                    folderName = "CorruptFolder",
                    status = ReFixFolderStatus.FAILED,
                    hasZeroReadableMedia = true,
                ),
                ReFixFolderResult(
                    folderId = "f2",
                    folderName = "RecoveredFolder",
                    status = ReFixFolderStatus.SUCCEEDED_VERIFIED,
                    outputPath = "Series/RecoveredFolder.cbz",
                    sourceDeleted = false,
                ),
            ),
        )
        assertTrue(mixed.hasDeletableSucceededSources)
    }

    @Test
    fun `legacy backup json v1 and v2 bar design encoding remain safely decodable`() {
        val legacyJson = """
            {
              "format": "trueseekr_browser_backup",
              "version": 2,
              "settings": {
                "homepageUrl": "https://example.org",
                "highThicknessBarHeightDp": 36,
                "barDesignConfigEncoded": "v1|t=tab_strip,address_bar|b=high_thickness_bar,button_bar|h=36"
              },
              "bookmarks": []
            }
        """.trimIndent()
        val parsed = BrowserBackupZipCodec.decodeAuto(legacyJson.toByteArray(Charsets.UTF_8))
        assertTrue(parsed is BackupParseResult.Success)
        val snap = (parsed as BackupParseResult.Success).snapshot
        val decodedDesign = BrowserBarDesignConfig.decode(snap.settings?.barDesignConfigEncoded)
        // Legacy high_thickness_bar token is dropped cleanly; only real registered bars remain
        assertEquals(
            setOf(
                BrowserBarBlock.TAB_STRIP,
                BrowserBarBlock.ADDRESS_BAR,
                BrowserBarBlock.BUTTON_BAR,
            ),
            (decodedDesign.topBars + decodedDesign.bottomBars).toSet(),
        )
        assertEquals(
            BarHeightRegistry.specFor(BrowserBarBlock.ADDRESS_BAR).defaultHeightDp,
            decodedDesign.heightFor(BrowserBarBlock.ADDRESS_BAR),
        )
        // BackupDirectoryRecord preserves lock state
        val lockedRec = BackupDirectoryRecord(
            id = "custom_locked",
            displayName = "MyLocked",
            treeUri = "content://tree/locked",
            isLocked = true,
        )
        assertTrue(lockedRec.toEntry().isLocked)
        assertTrue(lockedRec.toEntry().effectiveLocked)
        // BrowserDataBackupCodec remains healthy
        val roundTrip = BrowserDataBackupCodec.decode(BrowserDataBackupCodec.encode(snap))
        assertTrue(roundTrip is BackupParseResult.Success)
    }
}
