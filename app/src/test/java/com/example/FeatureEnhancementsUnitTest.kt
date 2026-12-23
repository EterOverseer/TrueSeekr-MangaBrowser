package com.example

import com.example.browser.AdFilterListUi
import com.example.browser.AdFilterUiState
import com.example.browser.FilterRulesSectionState
import com.example.browser.MenuAnimationConfig
import com.example.browser.MenuAnimationSpeed
import com.example.manga.DefaultDirectoryKind
import com.example.manga.DirectoryMutationResult
import com.example.manga.LibraryDirectoryConfig
import com.example.manga.LibraryDirectoryManager
import io.github.edsuns.adfilter.DownloadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FeatureEnhancementsUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `first initialization creates three protected system directories and selects destination on open`() {
        val synced = LibraryDirectoryManager.initializeOrSync(
            config = LibraryDirectoryConfig(),
            legacyMangaLibraryUri = "content://tree/library",
            legacyConverterOutputUri = "content://tree/output",
            legacyExcluderMangaUri = "content://tree/excluder",
        )

        assertTrue(synced.initialized)
        assertEquals(3, synced.entries.size)
        assertEquals(LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_NAME, synced.entries[0].displayName)
        assertEquals(LibraryDirectoryConfig.DEFAULT_DESTINATION_NAME, synced.entries[1].displayName)
        assertEquals(LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME, synced.entries[2].displayName)
        assertEquals("content://tree/library", synced.entries[0].treeUri)
        assertEquals("content://tree/output", synced.entries[1].treeUri)
        assertEquals("content://tree/excluder", synced.entries[2].treeUri)
        assertTrue(synced.entries.all { it.isSystemProtected && it.effectiveLocked })

        val browsable = LibraryDirectoryManager.browsableEntries(synced)
        assertEquals(3, browsable.size)
        assertTrue(browsable.any { it.defaultKind == DefaultDirectoryKind.MANGA_LIBRARY })
        assertTrue(browsable.any { it.defaultKind == DefaultDirectoryKind.DESTINATION })
        assertTrue(browsable.any { it.defaultKind == DefaultDirectoryKind.EXCLUDER_MANGA })

        val defaultOpenId = LibraryDirectoryManager.defaultEntryIdOnOpen(synced)
        assertEquals(LibraryDirectoryConfig.DEFAULT_DESTINATION_ID, defaultOpenId)
        assertEquals(
            "content://tree/output",
            LibraryDirectoryManager.effectiveTreeUri(synced, defaultOpenId),
        )
        assertEquals(
            "content://tree/library",
            LibraryDirectoryManager.effectiveTreeUri(
                synced,
                LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_ID,
            ),
        )
    }

    @Test
    fun `destination falls back to manga library only when destination uri is unset`() {
        val synced = LibraryDirectoryManager.initializeOrSync(
            config = LibraryDirectoryConfig(),
            legacyMangaLibraryUri = "content://tree/library",
            legacyConverterOutputUri = "",
        )

        assertEquals(
            "content://tree/library",
            LibraryDirectoryManager.effectiveTreeUri(
                synced,
                LibraryDirectoryConfig.DEFAULT_DESTINATION_ID,
            ),
        )

        val customAdded = (
            LibraryDirectoryManager.addDirectory(
                config = synced,
                displayName = "โฟลเดอร์สำรอง",
                treeUri = "content://tree/backup",
                newId = "custom_1",
            ) as DirectoryMutationResult.Success
        ).config

        assertEquals(
            "content://tree/backup",
            LibraryDirectoryManager.effectiveTreeUri(customAdded, "custom_1"),
        )
    }

    @Test
    fun `directory add edit remove enforce validation duplicates and persistence without deleting files`() {
        val realFolder: File = tempFolder.newFolder("MyMangaDir")
        val cbzFile = File(realFolder, "Chapter 001.cbz").apply { writeText("dummy cbz bytes") }

        val base = LibraryDirectoryManager.initializeOrSync(
            config = LibraryDirectoryConfig(),
            legacyMangaLibraryUri = "content://tree/lib",
            legacyConverterOutputUri = "content://tree/out",
        )

        assertEquals(
            DirectoryMutationResult.DuplicateUri,
            LibraryDirectoryManager.addDirectory(
                config = base,
                displayName = "ซ้ำ",
                treeUri = "content://tree/lib/",
                newId = "dup",
            ),
        )
        assertEquals(
            DirectoryMutationResult.InvalidName,
            LibraryDirectoryManager.addDirectory(
                config = base,
                displayName = "   ",
                treeUri = realFolder.toURI().toString(),
                newId = "blank",
            ),
        )

        val addedRes = LibraryDirectoryManager.addDirectory(
            config = base,
            displayName = "มังงะดิบ",
            treeUri = realFolder.toURI().toString(),
            newId = "raw_dir",
        ) as DirectoryMutationResult.Success

        assertEquals(4, addedRes.config.entries.size)

        val editedRes = LibraryDirectoryManager.editDirectory(
            config = addedRes.config,
            entryId = "raw_dir",
            newDisplayName = "มังงะแปลไทย",
            newTreeUri = "content://tree/translated",
        ) as DirectoryMutationResult.Success
        assertEquals("มังงะแปลไทย", editedRes.affectedEntry.displayName)
        assertEquals("content://tree/translated", editedRes.affectedEntry.treeUri)

        // Persistence round-trip
        val encoded = editedRes.config.encode()
        val decoded = LibraryDirectoryConfig.decode(encoded)
        assertEquals(editedRes.config, decoded)

        // Removing the directory entry must NOT touch actual files on disk
        val (afterRemove, fallbackId) = LibraryDirectoryManager.removeDirectory(decoded, "raw_dir")
        assertEquals(3, afterRemove.entries.size)
        assertFalse(afterRemove.entries.any { it.id == "raw_dir" })
        assertEquals(LibraryDirectoryConfig.DEFAULT_DESTINATION_ID, fallbackId)
        assertTrue(realFolder.exists())
        assertTrue(cbzFile.exists())
    }

    @Test
    fun `sync default directory uri from settings preserves custom entries`() {
        val base = LibraryDirectoryManager.initializeOrSync(
            config = LibraryDirectoryConfig(),
            legacyMangaLibraryUri = "content://tree/lib1",
            legacyConverterOutputUri = "",
        )
        val withCustom = (
            LibraryDirectoryManager.addDirectory(
                config = base,
                displayName = "Extra",
                treeUri = "content://tree/extra",
                newId = "extra_1",
            ) as DirectoryMutationResult.Success
        ).config

        val synced = LibraryDirectoryManager.syncDefaultUriFromSettings(
            config = withCustom,
            kind = DefaultDirectoryKind.DESTINATION,
            newUri = "content://tree/dest2",
        )

        assertEquals(
            "content://tree/dest2",
            synced.entries.first { it.defaultKind == DefaultDirectoryKind.DESTINATION }.treeUri,
        )
        assertEquals(
            "content://tree/extra",
            synced.entries.first { it.id == "extra_1" }.treeUri,
        )
    }

    @Test
    fun `menu animation config supports toggle and speed presets`() {
        assertEquals(MenuAnimationSpeed.NORMAL, MenuAnimationSpeed.fromId(null))
        assertEquals(MenuAnimationSpeed.SLOW, MenuAnimationSpeed.fromId("slow"))
        assertEquals(MenuAnimationSpeed.FAST, MenuAnimationSpeed.fromId("fast"))

        assertEquals(450, MenuAnimationConfig(enabled = true, speed = MenuAnimationSpeed.SLOW).effectiveDurationMillis)
        assertEquals(240, MenuAnimationConfig(enabled = true, speed = MenuAnimationSpeed.NORMAL).effectiveDurationMillis)
        assertEquals(100, MenuAnimationConfig(enabled = true, speed = MenuAnimationSpeed.FAST).effectiveDurationMillis)
        assertEquals(0, MenuAnimationConfig(enabled = false, speed = MenuAnimationSpeed.SLOW).effectiveDurationMillis)
        assertEquals(0, MenuAnimationConfig(enabled = false, speed = MenuAnimationSpeed.FAST).effectiveDurationMillis)
    }

    @Test
    fun `filter rules section starts collapsed and toggling does not disable active rules`() {
        val filterState = AdFilterUiState(
            isLibraryInitialized = true,
            hasDownloadedOnce = true,
            filters = listOf(
                AdFilterListUi(
                    id = "1",
                    name = "AdGuard Base",
                    url = "https://example.com/2.txt",
                    isEnabled = true,
                    downloadState = DownloadState.SUCCESS,
                    updateTimeMs = 1000L,
                    filtersCount = 50000,
                    hasDownloaded = true,
                    isDefault = true,
                ),
                AdFilterListUi(
                    id = "2",
                    name = "EasyList Thailand",
                    url = "https://example.com/th.txt",
                    isEnabled = true,
                    downloadState = DownloadState.SUCCESS,
                    updateTimeMs = 1000L,
                    filtersCount = 1200,
                    hasDownloaded = true,
                    isDefault = true,
                ),
            ),
        )

        var sectionState = FilterRulesSectionState()
        assertFalse(sectionState.isExpanded)
        assertEquals(2, filterState.filters.count { it.isEnabled })

        sectionState = sectionState.toggled()
        assertTrue(sectionState.isExpanded)
        assertEquals(2, filterState.filters.count { it.isEnabled })

        sectionState = sectionState.toggled()
        assertFalse(sectionState.isExpanded)
        assertEquals(2, filterState.filters.count { it.isEnabled })
        assertTrue(filterState.isLibraryInitialized)
    }
}
