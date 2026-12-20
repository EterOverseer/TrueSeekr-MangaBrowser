package com.example

import com.example.browser.BarHeightRegistry
import com.example.browser.BrowserBarBlock
import com.example.browser.BrowserBarDesignConfig
import com.example.browser.GroupManagementExitAction
import com.example.browser.MenuAnimationSpeed
import com.example.browser.MenuStyle
import com.example.browser.SearchEngine
import com.example.browser.TabGroupManager
import com.example.browser.TabWorkspaceState
import com.example.browser.UrlUtils
import com.example.data.backup.BackupAdFilterRecord
import com.example.data.backup.BackupBookmarkRecord
import com.example.data.backup.BackupCustomBlockRuleRecord
import com.example.data.backup.BackupDirectoryRecord
import com.example.data.backup.BackupHistoryRecord
import com.example.data.backup.BackupInvalidReason
import com.example.data.backup.BackupMangaTagRecord
import com.example.data.backup.BackupParseResult
import com.example.data.backup.BackupReadingProgressRecord
import com.example.data.backup.BackupSeriesPresetRecord
import com.example.data.backup.BackupSettingsRecord
import com.example.data.backup.BackupSettingsRegistry
import com.example.data.backup.BackupSiteSettingRecord
import com.example.data.backup.BackupTabGroupRecord
import com.example.data.backup.BackupTabRecord
import com.example.data.backup.BrowserBackupSnapshot
import com.example.data.backup.BrowserBackupZipCodec
import com.example.data.backup.BrowserDataBackupCodec
import com.example.data.backup.SensitiveBackupGuard
import com.example.data.db.BookmarkEntity
import com.example.data.db.HistoryEntity
import com.example.data.db.SeriesPresetEntity
import com.example.data.db.TabEntity
import com.example.data.db.TabGroupEntity
import com.example.data.prefs.BrowserPreferences
import com.example.data.prefs.BrowserSettingsState
import com.example.manga.DefaultDirectoryKind
import com.example.manga.LibraryDirectoryConfig
import com.example.manga.LibraryDirectoryEntry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GroupExitAndBackupUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `confirm before exiting group defaults to ON and controls X action without deleting saved groups`() {
        val defaultSettings = BrowserSettingsState()
        assertTrue(defaultSettings.confirmBeforeExitingGroup)

        assertEquals(
            GroupManagementExitAction.SHOW_CONFIRMATION,
            TabGroupManager.resolveExitRequest(confirmBeforeExitingGroup = true),
        )
        assertEquals(
            GroupManagementExitAction.EXIT_IMMEDIATELY,
            TabGroupManager.resolveExitRequest(confirmBeforeExitingGroup = false),
        )

        val savedGroup = TabGroupEntity(id = 10L, title = "การ์ตูนโปรด", isExpanded = true, position = 0)
        val savedTabs = listOf(
            TabEntity(id = 1L, url = "https://example.com/1", title = "Ch 1", position = 0, groupId = 10L),
            TabEntity(id = 2L, url = "https://example.com/2", title = "Ch 2", position = 1, groupId = null),
        )
        val savedWorkspace = TabWorkspaceState(tabs = savedTabs, groups = listOf(savedGroup))

        // User starts organizing, creates a draft group, renames, ungroups, then discards via X
        val draft = TabGroupManager.startOrganizerDraft(savedWorkspace)
            .createGroup("กลุ่มใหม่") { 99L }
            .renameGroup(10L, "ชื่อชั่วคราว")
            .assignTabToGroup(2L, 99L)
            .ungroup(10L)

        // Discarding draft leaves the original saved Workspace & Groups completely untouched
        assertEquals(1, savedWorkspace.groups.size)
        assertEquals("การ์ตูนโปรด", savedWorkspace.groups.first().title)
        assertEquals(10L, savedWorkspace.tabs.first().groupId)

        // Committing a modified draft normalizes properly
        val committed = draft.buildCommitState()
        assertEquals(1, committed.groups.size)
        assertEquals(99L, committed.groups.first().id)
        assertEquals(2, committed.tabs.size)
    }

    @Test
    fun `export and import backup round-trips via file cleanly including Thai text and escaping`() {
        val settings = BrowserSettingsState(
            homepageUrl = "https://manga.example.org/home",
            searchEngine = SearchEngine.DUCKDUCKGO,
            globalAdBlockEnabled = true,
            popupBlockerEnabled = true,
            darkThemeEnabled = false,
            menuStyle = MenuStyle.LIST,
            menuAnimationEnabled = false,
            menuAnimationSpeed = MenuAnimationSpeed.FAST,
            libraryGridView = true,
            confirmBeforeExitingGroup = false,
        )
        val snapshot = BrowserBackupSnapshot(
            exportedAtMs = 1_760_000_000_000L,
            settings = BackupSettingsRecord.fromSettings(settings),
            bookmarks = listOf(
                BackupBookmarkRecord(
                    title = "มังงะ \"One\" \\ Test\nLine2",
                    url = "https://example.org/manga/1",
                    createdAt = 12345L,
                ),
            ),
            tabGroups = listOf(
                BackupTabGroupRecord(
                    id = 50L,
                    title = "อ่านค้างไว้",
                    isExpanded = false,
                    position = 0,
                    createdAt = 5555L,
                ),
            ),
            tabs = listOf(
                BackupTabRecord(
                    id = 101L,
                    url = "https://example.org/read/10",
                    title = "ตอนที่ 10",
                    isDesktopMode = true,
                    position = 0,
                    lastAccessedAt = 9999L,
                    groupId = 50L,
                ),
                BackupTabRecord(
                    id = 102L,
                    url = UrlUtils.HOME_URL,
                    title = "หน้าเริ่มต้น",
                    isDesktopMode = false,
                    position = 1,
                    lastAccessedAt = 10000L,
                    groupId = null,
                ),
            ),
            siteSettings = listOf(
                BackupSiteSettingRecord(host = "example.org", adBlockEnabled = false, updatedAt = 777L),
            ),
            customBlockRules = listOf(
                BackupCustomBlockRuleRecord(
                    siteHost = "example.org",
                    pattern = "ads.example.org",
                    isHostRule = true,
                    createdAt = 888L,
                ),
            ),
            seriesPresets = listOf(
                BackupSeriesPresetRecord(
                    seriesName = "His Home",
                    tags = "Action, Fantasy",
                    genre = "Shonen",
                    seriesGroup = "Favorites",
                    languageIso = "th",
                    rightToLeft = true,
                    writer = "Author A",
                    updatedAt = 222L,
                ),
            ),
            mangaTags = listOf(
                BackupMangaTagRecord(tag = "Fantasy", lastUsedAt = 333L),
            ),
            readingProgress = listOf(
                BackupReadingProgressRecord(
                    chapterKey = "His Home/002.cbz",
                    lastPageIndex = 14,
                    totalPages = 32,
                    updatedAt = 444L,
                ),
            ),
        )

        val backupFile = tempFolder.newFile("trueseekr_test_backup.json")
        backupFile.writeText(BrowserDataBackupCodec.encode(snapshot), Charsets.UTF_8)

        val decoded = BrowserDataBackupCodec.decode(backupFile.readText(Charsets.UTF_8))
        assertTrue(decoded is BackupParseResult.Success)
        val restored = (decoded as BackupParseResult.Success).snapshot

        assertEquals(snapshot.bookmarks, restored.bookmarks)
        assertEquals(snapshot.tabGroups, restored.tabGroups)
        assertEquals(snapshot.tabs, restored.tabs)
        assertEquals(snapshot.siteSettings, restored.siteSettings)
        assertEquals(snapshot.customBlockRules, restored.customBlockRules)
        assertEquals(snapshot.seriesPresets, restored.seriesPresets)
        assertEquals(snapshot.mangaTags, restored.mangaTags)
        assertEquals(snapshot.readingProgress, restored.readingProgress)
        assertNotNull(restored.settings)
        val appliedSettings = restored.settings!!.applyOnto(BrowserSettingsState())
        assertEquals(settings.homepageUrl, appliedSettings.homepageUrl)
        assertEquals(settings.searchEngine, appliedSettings.searchEngine)
        assertEquals(settings.menuStyle, appliedSettings.menuStyle)
        assertEquals(settings.menuAnimationEnabled, appliedSettings.menuAnimationEnabled)
        assertEquals(settings.menuAnimationSpeed, appliedSettings.menuAnimationSpeed)
        assertEquals(settings.libraryGridView, appliedSettings.libraryGridView)
        assertFalse(appliedSettings.confirmBeforeExitingGroup)
    }

    @Test
    fun `import validation rejects corrupted, non-backup, and unsupported version files safely`() {
        assertEquals(
            BackupParseResult.Invalid(BackupInvalidReason.EMPTY_OR_MALFORMED_JSON),
            BrowserDataBackupCodec.decode(""),
        )
        assertEquals(
            BackupParseResult.Invalid(BackupInvalidReason.EMPTY_OR_MALFORMED_JSON),
            BrowserDataBackupCodec.decode("{ not valid json "),
        )
        assertEquals(
            BackupParseResult.Invalid(BackupInvalidReason.UNRECOGNIZED_STRUCTURE),
            BrowserDataBackupCodec.decode("""{"hello":"world","count":42}"""),
        )
        assertEquals(
            BackupParseResult.Invalid(BackupInvalidReason.UNSUPPORTED_VERSION),
            BrowserDataBackupCodec.decode(
                """{"format":"trueseekr_browser_backup","version":99,"bookmarks":[]}""",
            ),
        )
    }

    @Test
    fun `backward compatibility supports older partial exports and preserves missing defaults`() {
        val legacyPartialJson = """
            {
              "format": "trueseekr_backup",
              "version": 1,
              "settings": {
                "homepageUrl": "https://legacy.example.com",
                "searchEngineId": "bing"
              },
              "bookmarks": [
                { "title": "Legacy Site", "url": "https://legacy.example.com/1" },
                { "title": "Bad Url Should Skip", "url": "javascript:alert(1)" }
              ]
            }
        """.trimIndent()

        val result = BrowserDataBackupCodec.decode(legacyPartialJson)
        assertTrue(result is BackupParseResult.Success)
        val snapshot = (result as BackupParseResult.Success).snapshot
        assertEquals(1, snapshot.bookmarks.size)
        assertEquals("https://legacy.example.com/1", snapshot.bookmarks.first().url)
        assertTrue(snapshot.tabs.isEmpty())
        assertTrue(snapshot.tabGroups.isEmpty())

        val applied = snapshot.settings!!.applyOnto(BrowserSettingsState())
        assertEquals("https://legacy.example.com", applied.homepageUrl)
        assertEquals(SearchEngine.BING, applied.searchEngine)
        // Newer keys omitted in legacy export keep default (confirmBeforeExitingGroup = true)
        assertTrue(applied.confirmBeforeExitingGroup)
    }

    @Test
    fun `merge mode preserves existing bookmarks, presets, tabs, and groups without overwriting`() {
        val existingBookmarks = listOf(
            BookmarkEntity(id = 1L, title = "Existing Title", url = "https://keep.me", createdAt = 100L),
        )
        val importedBookmarks = listOf(
            BackupBookmarkRecord(title = "Should Not Overwrite", url = "https://keep.me", createdAt = 999L),
            BackupBookmarkRecord(title = "New Bookmark", url = "https://new.me", createdAt = 200L),
        )
        val toInsertBookmarks = BrowserDataBackupCodec.mergeBookmarks(existingBookmarks, importedBookmarks)
        assertEquals(1, toInsertBookmarks.size)
        assertEquals("https://new.me", toInsertBookmarks.first().url)

        val existingPresets = listOf(
            SeriesPresetEntity(seriesName = "Room 13", tags = "KeepTag"),
        )
        val importedPresets = listOf(
            BackupSeriesPresetRecord(seriesName = "Room 13", tags = "OverwriteTag"),
            BackupSeriesPresetRecord(seriesName = "Solo", tags = "AddedTag"),
        )
        val toInsertPresets = BrowserDataBackupCodec.mergeSeriesPresets(existingPresets, importedPresets)
        assertEquals(1, toInsertPresets.size)
        assertEquals("Solo", toInsertPresets.first().seriesName)

        // Colliding tab/group IDs are remapped cleanly so existing tabs & groups are untouched
        val existingWorkspace = TabWorkspaceState(
            tabs = listOf(
                TabEntity(id = 1L, url = "https://keep.tab", title = "Keep", position = 0, groupId = 10L),
            ),
            groups = listOf(
                TabGroupEntity(id = 10L, title = "Existing Group", position = 0),
            ),
        )
        val mergedWorkspace = BrowserDataBackupCodec.mergeTabWorkspace(
            existing = existingWorkspace,
            importedTabs = listOf(
                BackupTabRecord(
                    id = 1L,
                    url = "https://imported.tab",
                    title = "Imported",
                    position = 0,
                    groupId = 10L,
                ),
            ),
            importedGroups = listOf(
                BackupTabGroupRecord(id = 10L, title = "Imported Group", position = 0),
            ),
        )

        assertEquals(2, mergedWorkspace.tabs.size)
        assertEquals(2, mergedWorkspace.groups.size)
        assertEquals("https://keep.tab", mergedWorkspace.tabs.first { it.id == 1L }.url)
        assertEquals("Existing Group", mergedWorkspace.groups.first { it.id == 10L }.title)
        val importedTab = mergedWorkspace.tabs.first { it.url == "https://imported.tab" }
        assertTrue(importedTab.id != 1L)
        assertNotNull(importedTab.groupId)
        assertTrue(importedTab.groupId != 10L)
        assertEquals(
            "Imported Group",
            mergedWorkspace.groups.first { it.id == importedTab.groupId }.title,
        )
    }

    @Test
    fun `backup settings registry covers every declared preference key and blocks sensitive keys`() {
        val uncovered = BackupSettingsRegistry.findUncoveredPrefKeys(
            BrowserPreferences.declaredPreferenceKeyNames(),
        )
        assertEquals(
            "All BrowserPreferences keys must be registered in BackupSettingsRegistry or APP_DATA_COVERED_PREF_KEYS",
            emptySet<String>(),
            uncovered,
        )

        val missingCheck = BackupSettingsRegistry.findUncoveredPrefKeys(
            BrowserPreferences.declaredPreferenceKeyNames() + "unregistered_future_setting",
        )
        assertEquals(setOf("unregistered_future_setting"), missingCheck)

        assertTrue(SensitiveBackupGuard.isSensitiveKey("user_password"))
        assertTrue(SensitiveBackupGuard.isSensitiveKey("oauth_token"))
        assertTrue(SensitiveBackupGuard.isSensitiveKey("session_cookie"))
        assertTrue(SensitiveBackupGuard.isSensitiveKey("gemini_api_key"))
        assertTrue(SensitiveBackupGuard.isSensitiveKey("totp_secret"))
        assertTrue(SensitiveBackupGuard.isSensitiveKey("recovery_code"))
        assertFalse(SensitiveBackupGuard.isSensitiveKey("barHeightTabStripDp"))
        assertFalse(SensitiveBackupGuard.isSensitiveKey("barHeightAddressBarDp"))
        assertFalse(SensitiveBackupGuard.isSensitiveKey("barHeightButtonBarDp"))

        val cleaned = SensitiveBackupGuard.stripSensitiveEntries(
            mapOf(
                "homepageUrl" to "https://safe.example",
                "password" to "12345",
                "auth_token" to "tok",
                "cookieJar" to "c=1",
                "api_key" to "secret",
                "totpSecret" to "ABC",
            ),
        )
        assertEquals(setOf("homepageUrl"), cleaned.keys)
    }

    @Test
    fun `zip backup export and import round-trip preserves full structure checksums and Thai content`() {
        val customDesign = BrowserBarDesignConfig.defaultConfig()
            .withHeight(BrowserBarBlock.TAB_STRIP, 38)
            .withHeight(BrowserBarBlock.ADDRESS_BAR, 66)
            .withHeight(BrowserBarBlock.BUTTON_BAR, 46)
        val settings = BrowserSettingsState(
            homepageUrl = "https://manga.example.org/home",
            searchEngine = SearchEngine.DUCKDUCKGO,
            globalAdBlockEnabled = false,
            popupBlockerEnabled = true,
            darkThemeEnabled = true,
            mangaLibraryUri = "content://com.android.externalstorage.documents/tree/primary%3AMangaFolder",
            converterOutputUri = "content://com.android.externalstorage.documents/tree/primary%3ACbzOut",
            excluderMangaUri = "content://com.android.externalstorage.documents/tree/primary%3AExcluder",
            initialSetupCompleted = true,
            deleteAfterConvertedEnabled = false,
            refixDeleteSucceededSources = true,
            selectedLibraryDirectoryId = "custom_dir_1",
            menuStyle = MenuStyle.LIST,
            menuAnimationEnabled = false,
            menuAnimationSpeed = MenuAnimationSpeed.SLOW,
            barDesignConfig = customDesign,
            barHeights = customDesign.barHeights,
            libraryGridView = true,
            confirmBeforeExitingGroup = false,
        )
        val snapshot = BrowserBackupSnapshot(
            format = BrowserBackupSnapshot.ZIP_MANIFEST_FORMAT,
            version = BrowserBackupSnapshot.CURRENT_VERSION,
            exportedAtMs = 1_765_000_000_000L,
            appVersionName = "1.0",
            appVersionCode = 1,
            activeTabId = 202L,
            settings = BackupSettingsRecord.fromSettings(settings),
            bookmarks = listOf(
                BackupBookmarkRecord(title = "มังงะแปลไทย", url = "https://th.example/manga", createdAt = 100L),
            ),
            history = listOf(
                BackupHistoryRecord(title = "ตอนล่าสุด", url = "https://th.example/read/5", visitedAt = 500L),
            ),
            tabGroups = listOf(
                BackupTabGroupRecord(id = 7L, title = "อ่านต่อ", isExpanded = true, position = 0, createdAt = 70L),
            ),
            tabs = listOf(
                BackupTabRecord(id = 202L, url = "https://th.example/read/5", title = "ตอนที่ 5", position = 0, groupId = 7L),
            ),
            siteSettings = listOf(
                BackupSiteSettingRecord(host = "th.example", adBlockEnabled = false, updatedAt = 80L),
            ),
            customBlockRules = listOf(
                BackupCustomBlockRuleRecord(siteHost = "th.example", pattern = "banner.jpg", isHostRule = false, createdAt = 90L),
            ),
            seriesPresets = listOf(
                BackupSeriesPresetRecord(seriesName = "เรื่องทดสอบ", tags = "Action", rightToLeft = true, updatedAt = 120L),
            ),
            mangaTags = listOf(
                BackupMangaTagRecord(tag = "Action", lastUsedAt = 130L),
            ),
            readingProgress = listOf(
                BackupReadingProgressRecord(chapterKey = "เรื่องทดสอบ/ch5.cbz", lastPageIndex = 9, totalPages = 24, updatedAt = 140L),
            ),
            directories = listOf(
                BackupDirectoryRecord(
                    id = "custom_dir_1",
                    displayName = "โฟลเดอร์แปลไทย",
                    treeUri = "content://com.android.externalstorage.documents/tree/primary%3AManga",
                    isDefault = false,
                    defaultKindId = null,
                    providerAuthority = "com.android.externalstorage.documents",
                    pathHint = "primary:Manga",
                    orderIndex = 0,
                    isLocked = true,
                ),
            ),
            adFilterLists = listOf(
                BackupAdFilterRecord(name = "EasyList Thailand", url = "https://filters.example/th.txt", isEnabled = true),
            ),
        )

        val zipBytes = BrowserBackupZipCodec.encodeToZipBytes(snapshot)

        val entryNames = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entryNames.add(entry.name)
                zis.closeEntry()
            }
        }
        assertEquals(
            listOf(
                BrowserBackupZipCodec.ENTRY_MANIFEST,
                BrowserBackupZipCodec.ENTRY_APP_DATA,
                BrowserBackupZipCodec.ENTRY_SETTINGS,
            ),
            entryNames,
        )

        val decoded = BrowserBackupZipCodec.decodeAuto(zipBytes)
        assertTrue(decoded is BackupParseResult.Success)
        val restored = (decoded as BackupParseResult.Success).snapshot

        assertEquals(202L, restored.activeTabId)
        assertEquals(snapshot.bookmarks, restored.bookmarks)
        assertEquals(snapshot.history, restored.history)
        assertEquals(snapshot.tabs, restored.tabs)
        assertEquals(snapshot.tabGroups, restored.tabGroups)
        assertEquals(snapshot.seriesPresets, restored.seriesPresets)
        assertEquals(snapshot.directories, restored.directories)
        assertEquals(snapshot.adFilterLists, restored.adFilterLists)

        val appliedSettings = restored.settings!!.applyOnto(BrowserSettingsState())
        assertEquals(BrowserBackupSnapshot.CURRENT_VERSION, restored.version)
        assertEquals(38, appliedSettings.barHeightFor(BrowserBarBlock.TAB_STRIP))
        assertEquals(66, appliedSettings.barHeightFor(BrowserBarBlock.ADDRESS_BAR))
        assertEquals(46, appliedSettings.barHeightFor(BrowserBarBlock.BUTTON_BAR))
        assertEquals(BarHeightRegistry.clamp(BrowserBarBlock.TAB_STRIP, 38), appliedSettings.barDesignConfig.heightFor(BrowserBarBlock.TAB_STRIP))
        assertEquals(settings.excluderMangaUri, appliedSettings.excluderMangaUri)
        assertTrue(appliedSettings.initialSetupCompleted)
        assertFalse(appliedSettings.deleteAfterConvertedEnabled)
        assertTrue(appliedSettings.refixDeleteSucceededSources)
        assertTrue(restored.directories.first().isLocked)
        assertEquals("custom_dir_1", appliedSettings.selectedLibraryDirectoryId)
        assertEquals(MenuStyle.LIST, appliedSettings.menuStyle)
        assertEquals(MenuAnimationSpeed.SLOW, appliedSettings.menuAnimationSpeed)
        assertFalse(appliedSettings.confirmBeforeExitingGroup)
    }

    @Test
    fun `zip backup rejects tampered checksums, missing entries, corrupt bytes, and still reads legacy v1 json`() {
        val snapshot = BrowserBackupSnapshot(
            bookmarks = listOf(BackupBookmarkRecord(title = "Test", url = "https://example.org")),
        )
        val validZip = BrowserBackupZipCodec.encodeToZipBytes(snapshot)

        // Tamper data/app-data.json inside ZIP -> CHECKSUM_MISMATCH
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(validZip)).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                entries[e.name] = zis.readBytes()
                zis.closeEntry()
            }
        }
        val tamperedOut = ByteArrayOutputStream()
        ZipOutputStream(tamperedOut).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                if (name == BrowserBackupZipCodec.ENTRY_APP_DATA) {
                    val modified = bytes.toString(Charsets.UTF_8).replace("Test", "Evil")
                    zos.write(modified.toByteArray(Charsets.UTF_8))
                } else {
                    zos.write(bytes)
                }
                zos.closeEntry()
            }
        }
        assertEquals(
            BackupParseResult.Invalid(BackupInvalidReason.CHECKSUM_MISMATCH),
            BrowserBackupZipCodec.decodeZip(tamperedOut.toByteArray()),
        )

        // Missing required ZIP entry -> UNRECOGNIZED_STRUCTURE
        val missingOut = ByteArrayOutputStream()
        ZipOutputStream(missingOut).use { zos ->
            zos.putNextEntry(ZipEntry(BrowserBackupZipCodec.ENTRY_MANIFEST))
            zos.write(entries[BrowserBackupZipCodec.ENTRY_MANIFEST])
            zos.closeEntry()
        }
        assertEquals(
            BackupParseResult.Invalid(BackupInvalidReason.UNRECOGNIZED_STRUCTURE),
            BrowserBackupZipCodec.decodeZip(missingOut.toByteArray()),
        )

        // Corrupt random bytes -> CORRUPT_ARCHIVE
        assertEquals(
            BackupParseResult.Invalid(BackupInvalidReason.CORRUPT_ARCHIVE),
            BrowserBackupZipCodec.decodeZip(byteArrayOf(0x01, 0x02, 0x03, 0x04)),
        )

        // Legacy v1 JSON remains compatible via decodeAuto
        val legacyJson = BrowserDataBackupCodec.encode(snapshot).toByteArray(Charsets.UTF_8)
        val legacyResult = BrowserBackupZipCodec.decodeAuto(legacyJson)
        assertTrue(legacyResult is BackupParseResult.Success)
        assertEquals(1, (legacyResult as BackupParseResult.Success).snapshot.bookmarks.size)
    }

    @Test
    fun `mergeHistory and mergeDirectories deduplicate without overwriting existing custom names`() {
        val existingHistory = listOf(
            HistoryEntity(id = 1L, title = "Existing", url = "https://keep.test/1", visitedAt = 100L),
        )
        val toInsertHistory = BrowserDataBackupCodec.mergeHistory(
            existing = existingHistory,
            imported = listOf(
                BackupHistoryRecord(title = "Duplicate", url = "https://keep.test/1", visitedAt = 100L),
                BackupHistoryRecord(title = "New Page", url = "https://new.test/2", visitedAt = 200L),
            ),
        )
        assertEquals(1, toInsertHistory.size)
        assertEquals("https://new.test/2", toInsertHistory.first().url)

        val existingDirs = LibraryDirectoryConfig(
            entries = listOf(
                LibraryDirectoryEntry(
                    id = "default_destination",
                    displayName = "CBZ Converter Path",
                    treeUri = "content://auth/tree/dest",
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.DESTINATION,
                ),
            ),
        )
        val mergedDirs = BrowserDataBackupCodec.mergeDirectories(
            existing = existingDirs,
            imported = listOf(
                BackupDirectoryRecord(
                    id = "default_destination",
                    displayName = "Renamed On Other Device",
                    treeUri = "content://auth/tree/dest",
                    isDefault = true,
                    defaultKindId = DefaultDirectoryKind.DESTINATION.id,
                    orderIndex = 0,
                ),
                BackupDirectoryRecord(
                    id = "extra_dir",
                    displayName = "คลังสำรอง",
                    treeUri = "content://auth/tree/extra",
                    orderIndex = 1,
                ),
            ),
        )
        assertEquals(2, mergedDirs.entries.size)
        assertEquals("CBZ Converter Path", mergedDirs.entries.first { it.id == "default_destination" }.displayName)
        assertEquals("คลังสำรอง", mergedDirs.entries.first { it.id == "extra_dir" }.displayName)
    }
}
