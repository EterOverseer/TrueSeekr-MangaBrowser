package com.example.data.repository

import androidx.room.withTransaction
import com.example.browser.AdBlockEngine
import com.example.browser.BrowserBarBlock
import com.example.browser.BrowserBarDesignConfig
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.BrowserCustomLayoutManager
import com.example.browser.MenuAnimationSpeed
import com.example.browser.MenuStyle
import com.example.browser.SearchEngine
import com.example.browser.TabGroupManager
import com.example.browser.TabWorkspaceState
import com.example.browser.UrlUtils
import com.example.data.backup.BackupAdFilterRecord
import com.example.data.backup.BackupApplyReport
import com.example.data.backup.BackupBookmarkRecord
import com.example.data.backup.BackupCustomBlockRuleRecord
import com.example.data.backup.BackupDirectoryRecord
import com.example.data.backup.BackupHistoryRecord
import com.example.data.backup.BackupMangaTagRecord
import com.example.data.backup.BackupReadingProgressRecord
import com.example.data.backup.BackupSeriesPresetRecord
import com.example.data.backup.BackupSettingsRecord
import com.example.data.backup.BackupSiteSettingRecord
import com.example.data.backup.BackupTabGroupRecord
import com.example.data.backup.BackupTabRecord
import com.example.data.backup.BrowserBackupSnapshot
import com.example.data.backup.BrowserDataBackupCodec
import com.example.data.backup.ImportMode
import com.example.manga.LibraryDirectoryConfig
import com.example.manga.LibraryDirectoryManager
import com.example.data.db.BookmarkEntity
import com.example.data.db.BrowserDatabase
import com.example.data.db.CustomBlockRuleEntity
import com.example.data.db.DownloadEntity
import com.example.data.db.HistoryEntity
import com.example.data.db.MangaTagEntity
import com.example.data.db.ProcessActivityLogEntity
import com.example.data.db.ProcessJobEntity
import com.example.data.db.ProcessWorkflowStepEntity
import com.example.data.db.ReadingProgressEntity
import com.example.data.db.SeriesPresetEntity
import com.example.data.db.SiteSettingEntity
import com.example.data.db.TabEntity
import com.example.data.db.TabGroupEntity
import com.example.data.prefs.BrowserPreferences
import com.example.data.prefs.BrowserSettingsState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class BrowserRepository(
    private val database: BrowserDatabase,
    private val preferences: BrowserPreferences,
) {
    private val tabDao = database.tabDao()
    private val tabGroupDao = database.tabGroupDao()
    private val bookmarkDao = database.bookmarkDao()
    private val historyDao = database.historyDao()
    private val siteSettingDao = database.siteSettingDao()
    private val downloadDao = database.downloadDao()
    private val seriesPresetDao = database.seriesPresetDao()
    private val mangaTagDao = database.mangaTagDao()
    private val readingProgressDao = database.readingProgressDao()
    private val customBlockRuleDao = database.customBlockRuleDao()
    private val processJobDao = database.processJobDao()
    private val processActivityLogDao = database.processActivityLogDao()
    private val processWorkflowStepDao = database.processWorkflowStepDao()

    val tabs: Flow<List<TabEntity>> = tabDao.observeAll()
    val tabGroups: Flow<List<TabGroupEntity>> = tabGroupDao.observeAll()
    val bookmarks: Flow<List<BookmarkEntity>> = bookmarkDao.observeAll()
    val history: Flow<List<HistoryEntity>> = historyDao.observeRecent()
    val downloads: Flow<List<DownloadEntity>> = downloadDao.observeAll()
    val seriesPresets: Flow<List<SeriesPresetEntity>> = seriesPresetDao.observeAll()
    val mangaTags: Flow<List<MangaTagEntity>> = mangaTagDao.observeRecent()
    val readingProgressMap: Flow<Map<String, ReadingProgressEntity>> =
        readingProgressDao.observeAll().map { list -> list.associateBy { it.chapterKey } }
    val customBlockRules: Flow<List<CustomBlockRuleEntity>> = customBlockRuleDao.observeAll()
    val processJobs: Flow<List<ProcessJobEntity>> = processJobDao.observeAll()
    val processActivityLogs: Flow<List<ProcessActivityLogEntity>> = processActivityLogDao.observeRecent()
    val activeTabId: Flow<Long> = preferences.activeTabId
    val settings: Flow<BrowserSettingsState> = preferences.settings

    val siteAdBlockOverrides: Flow<Map<String, Boolean>> =
        siteSettingDao.observeAll().map { list ->
            list.associate { it.host to it.adBlockEnabled }
        }

    suspend fun getTabsOnce(): List<TabEntity> = tabDao.getAllOnce()

    suspend fun getTabGroupsOnce(): List<TabGroupEntity> = tabGroupDao.getAllOnce()

    suspend fun upsertTab(tab: TabEntity) = tabDao.upsert(tab)

    suspend fun saveTabWorkspace(state: TabWorkspaceState, deletedTabIds: List<Long> = emptyList()) {
        if (deletedTabIds.isNotEmpty()) {
            tabDao.deleteByIds(deletedTabIds)
        }
        if (state.tabs.isNotEmpty()) {
            tabDao.upsertAll(state.tabs)
        }
        val activeGroupIds = state.groups.map { it.id }.toSet()
        val existingGroupIds = tabGroupDao.getAllOnce().map { it.id }
        existingGroupIds.filterNot { it in activeGroupIds }.forEach { removedId ->
            tabGroupDao.deleteById(removedId)
        }
        if (state.groups.isNotEmpty()) {
            tabGroupDao.upsertAll(state.groups)
        }
    }

    suspend fun updateTabState(
        tabId: Long,
        url: String,
        title: String,
        savedStateBlob: ByteArray?,
    ) {
        tabDao.updateState(
            tabId = tabId,
            url = url,
            title = title,
            lastAccessedAt = System.currentTimeMillis(),
            savedStateBlob = savedStateBlob,
        )
    }

    suspend fun updateTabDesktopMode(tabId: Long, isDesktopMode: Boolean) =
        tabDao.updateDesktopMode(tabId, isDesktopMode)

    suspend fun deleteTab(tabId: Long) = tabDao.deleteById(tabId)

    suspend fun setActiveTabId(tabId: Long) = preferences.setActiveTabId(tabId)

    suspend fun toggleBookmark(url: String, title: String): Boolean {
        if (!UrlUtils.isHttpOrHttps(url)) return false
        val existing = bookmarkDao.findByUrl(url)
        return if (existing != null) {
            bookmarkDao.deleteByUrl(url)
            false
        } else {
            bookmarkDao.insert(
                BookmarkEntity(
                    title = title.ifBlank { UrlUtils.displayHostOrUrl(url) },
                    url = url,
                ),
            )
            true
        }
    }

    suspend fun addBookmarkIfMissing(url: String, title: String): Boolean {
        if (!UrlUtils.isHttpOrHttps(url)) return false
        if (bookmarkDao.findByUrl(url) != null) return false
        bookmarkDao.insert(
            BookmarkEntity(
                title = title.ifBlank { UrlUtils.displayHostOrUrl(url) },
                url = url,
            ),
        )
        return true
    }

    suspend fun deleteBookmark(id: Long) = bookmarkDao.deleteById(id)

    suspend fun recordHistory(url: String, title: String) {
        if (!UrlUtils.isHttpOrHttps(url)) return
        val cleanTitle = title.ifBlank { UrlUtils.displayHostOrUrl(url) }
        val latest = historyDao.getLatest()
        val now = System.currentTimeMillis()
        if (latest != null && latest.url == url && (now - latest.visitedAt) < 10_000L) {
            historyDao.updateEntry(latest.id, cleanTitle, now)
        } else {
            historyDao.insert(HistoryEntity(title = cleanTitle, url = url, visitedAt = now))
        }
    }

    suspend fun deleteHistoryEntry(id: Long) = historyDao.deleteById(id)

    suspend fun clearHistory() = historyDao.clearAll()

    suspend fun setSiteAdBlock(hostOrUrl: String, enabled: Boolean) {
        val key = AdBlockEngine.normalizeSiteKey(hostOrUrl)
        if (key.isEmpty()) return
        siteSettingDao.upsert(SiteSettingEntity(host = key, adBlockEnabled = enabled))
    }

    suspend fun getSiteOverridesOnce(): Map<String, Boolean> =
        siteSettingDao.getAllOnce().associate { it.host to it.adBlockEnabled }

    suspend fun recordDownload(id: Long, fileName: String, url: String, mimeType: String) {
        downloadDao.insert(
            DownloadEntity(
                downloadManagerId = id,
                fileName = fileName,
                url = url,
                mimeType = mimeType,
            ),
        )
    }

    suspend fun removeDownloadRecord(id: Long) = downloadDao.deleteById(id)

    suspend fun saveSeriesPresetAndTags(preset: SeriesPresetEntity, tagsList: List<String>) {
        if (preset.seriesName.isNotBlank()) {
            seriesPresetDao.upsert(preset)
        }
        val now = System.currentTimeMillis()
        val tagEntities = tagsList
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .map { MangaTagEntity(tag = it, lastUsedAt = now) }
        if (tagEntities.isNotEmpty()) {
            mangaTagDao.upsertAll(tagEntities)
        }
    }

    suspend fun setHomepageUrl(url: String) = preferences.setHomepageUrl(url)

    suspend fun setSearchEngine(engine: SearchEngine) = preferences.setSearchEngine(engine)

    suspend fun setGlobalAdBlockEnabled(enabled: Boolean) =
        preferences.setGlobalAdBlockEnabled(enabled)

    suspend fun setPopupBlockerEnabled(enabled: Boolean) =
        preferences.setPopupBlockerEnabled(enabled)

    suspend fun setDarkThemeEnabled(enabled: Boolean) =
        preferences.setDarkThemeEnabled(enabled)

    suspend fun saveReadingProgress(chapterKey: String, lastPageIndex: Int, totalPages: Int) {
        if (chapterKey.isBlank() || totalPages <= 0) return
        readingProgressDao.upsert(
            ReadingProgressEntity(
                chapterKey = chapterKey,
                lastPageIndex = lastPageIndex.coerceIn(0, (totalPages - 1).coerceAtLeast(0)),
                totalPages = totalPages,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun getReadingProgressOnce(chapterKey: String): ReadingProgressEntity? {
        if (chapterKey.isBlank()) return null
        return readingProgressDao.getByKey(chapterKey)
    }

    suspend fun migrateReadingProgress(oldKey: String, newKey: String) {
        if (oldKey.isBlank() || newKey.isBlank() || oldKey == newKey) return
        val existing = readingProgressDao.getByKey(oldKey) ?: return
        readingProgressDao.upsert(existing.copy(chapterKey = newKey, updatedAt = System.currentTimeMillis()))
        readingProgressDao.deleteByKey(oldKey)
    }

    suspend fun setMangaLibraryUri(uri: String) = preferences.setMangaLibraryUri(uri)

    suspend fun setConverterOutputUri(uri: String) = preferences.setConverterOutputUri(uri)

    suspend fun setExcluderMangaUri(uri: String) = preferences.setExcluderMangaUri(uri)

    suspend fun setWorkspaceFolderUri(uri: String) = preferences.setWorkspaceFolderUri(uri)

    suspend fun setInitialSetupCompleted(completed: Boolean) =
        preferences.setInitialSetupCompleted(completed)

    suspend fun setDeleteAfterConvertedEnabled(enabled: Boolean) =
        preferences.setDeleteAfterConvertedEnabled(enabled)

    suspend fun setRefixDeleteSucceededSources(enabled: Boolean) =
        preferences.setRefixDeleteSucceededSources(enabled)

    suspend fun setLibraryDirectoriesConfig(config: LibraryDirectoryConfig) =
        preferences.setLibraryDirectoriesConfig(config)

    suspend fun setSelectedLibraryDirectoryId(directoryId: String) =
        preferences.setSelectedLibraryDirectoryId(directoryId)

    suspend fun setMenuStyle(style: MenuStyle) = preferences.setMenuStyle(style)

    suspend fun setMenuAnimationEnabled(enabled: Boolean) =
        preferences.setMenuAnimationEnabled(enabled)

    suspend fun setMenuAnimationSpeed(speed: MenuAnimationSpeed) =
        preferences.setMenuAnimationSpeed(speed)

    suspend fun setCustomLayoutConfig(config: BrowserCustomLayoutConfig) =
        preferences.setCustomLayoutConfig(config)

    suspend fun setBarDesignConfig(config: BrowserBarDesignConfig) =
        preferences.setBarDesignConfig(config)

    suspend fun setBarHeightDp(block: BrowserBarBlock, heightDp: Int) =
        preferences.setBarHeightDp(block, heightDp)

    suspend fun setLibraryGridView(isGrid: Boolean) = preferences.setLibraryGridView(isGrid)

    suspend fun setConfirmBeforeExitingGroup(enabled: Boolean) =
        preferences.setConfirmBeforeExitingGroup(enabled)

    suspend fun setProcessCenterEnabled(enabled: Boolean) =
        preferences.setProcessCenterEnabled(enabled)

    suspend fun setProcessCenterShowCapsuleWhenIdle(show: Boolean) =
        preferences.setProcessCenterShowCapsuleWhenIdle(show)

    suspend fun setProcessCenterGlassStyle(glass: Boolean) =
        preferences.setProcessCenterGlassStyle(glass)

    suspend fun setProcessCenterCompactRows(compact: Boolean) =
        preferences.setProcessCenterCompactRows(compact)

    suspend fun setProcessCenterAutoCollapseOnComplete(autoCollapse: Boolean) =
        preferences.setProcessCenterAutoCollapseOnComplete(autoCollapse)

    suspend fun setProcessCenterShowCompletedInCapsule(show: Boolean) =
        preferences.setProcessCenterShowCompletedInCapsule(show)

    suspend fun setProcessCenterAnimationsEnabled(enabled: Boolean) =
        preferences.setProcessCenterAnimationsEnabled(enabled)

    suspend fun setProcessCenterLogRetentionDays(days: Int) =
        preferences.setProcessCenterLogRetentionDays(days)

    suspend fun upsertProcessJob(job: ProcessJobEntity) = processJobDao.upsert(job)

    suspend fun getProcessJobById(jobId: String): ProcessJobEntity? = processJobDao.getById(jobId)

    suspend fun getUnfinishedProcessJobsOnce(): List<ProcessJobEntity> =
        processJobDao.getUnfinishedOnce()

    suspend fun getAllProcessJobsOnce(): List<ProcessJobEntity> = processJobDao.getAllOnce()

    suspend fun pruneFinishedProcessJobsOlderThan(cutoffUtcMs: Long): Int {
        val removed = processJobDao.pruneFinishedOlderThan(cutoffUtcMs)
        processWorkflowStepDao.deleteOrphaned()
        return removed
    }

    suspend fun clearFinishedProcessJobs(): Int {
        val removed = processJobDao.clearFinished()
        processWorkflowStepDao.deleteOrphaned()
        return removed
    }

    suspend fun insertProcessActivityLog(log: ProcessActivityLogEntity): Long =
        processActivityLogDao.insert(log)

    suspend fun getRecentProcessActivityLogsOnce(limit: Int = 2000): List<ProcessActivityLogEntity> =
        processActivityLogDao.getRecentOnce(limit)

    suspend fun getProcessLogsForJobOnce(jobId: String): List<ProcessActivityLogEntity> =
        processActivityLogDao.getByJobIdOnce(jobId)

    suspend fun pruneProcessActivityLogsOlderThan(cutoffUtcMs: Long): Int =
        processActivityLogDao.deleteOlderThanPreservingUnfinished(cutoffUtcMs)

    suspend fun clearFinishedProcessActivityLogs(): Int =
        processActivityLogDao.clearFinishedLogs()

    suspend fun upsertProcessWorkflowStep(step: ProcessWorkflowStepEntity) =
        processWorkflowStepDao.upsert(step)

    suspend fun upsertProcessWorkflowSteps(steps: List<ProcessWorkflowStepEntity>) =
        processWorkflowStepDao.upsertAll(steps)

    suspend fun getAllProcessWorkflowStepsOnce(): List<ProcessWorkflowStepEntity> =
        processWorkflowStepDao.getAllOnce()

    suspend fun getProcessWorkflowStepsForJobOnce(jobId: String): List<ProcessWorkflowStepEntity> =
        processWorkflowStepDao.getForJobOnce(jobId)

    suspend fun clearProcessWorkflowStepsForJob(jobId: String) =
        processWorkflowStepDao.deleteForJob(jobId)

    suspend fun recordMangaTags(tagsList: List<String>) {
        val now = System.currentTimeMillis()
        val existing = mangaTagDao.getAllOnce().map { it.tag.lowercase(java.util.Locale.ROOT) }.toSet()
        val newTags = tagsList.map { it.trim() }
            .filter { it.isNotEmpty() && it.lowercase(java.util.Locale.ROOT) !in existing }
            .distinctBy { it.lowercase(java.util.Locale.ROOT) }
            .map { MangaTagEntity(tag = it, lastUsedAt = now) }
        if (newTags.isNotEmpty()) mangaTagDao.upsertAll(newTags)
    }

    suspend fun exportBackupSnapshot(
        appVersionName: String = "",
        appVersionCode: Int = 0,
        adFilterLists: List<BackupAdFilterRecord> = emptyList(),
    ): BrowserBackupSnapshot {
        val currentSettings = settings.first()
        val currentActiveTabId = activeTabId.first().takeIf { it > 0L }
        val tabs = tabDao.getAllOnce()
        val groups = tabGroupDao.getAllOnce()
        val bookmarks = bookmarkDao.getAllOnce()
        val historyEntries = historyDao.getAllOnce()
        val siteSettings = siteSettingDao.getAllOnce()
        val customRules = customBlockRuleDao.getAllOnce()
        val seriesPresets = seriesPresetDao.getAllOnce()
        val mangaTags = mangaTagDao.getAllOnce()
        val readingProgress = readingProgressDao.getAllOnce()

        val syncedDirectories = LibraryDirectoryManager.initializeOrSync(
            config = currentSettings.libraryDirectoriesConfig,
            legacyMangaLibraryUri = currentSettings.mangaLibraryUri,
            legacyConverterOutputUri = currentSettings.converterOutputUri,
            legacyExcluderMangaUri = currentSettings.excluderMangaUri,
        )

        return BrowserBackupSnapshot(
            format = BrowserBackupSnapshot.ZIP_MANIFEST_FORMAT,
            version = BrowserBackupSnapshot.CURRENT_VERSION,
            exportedAtMs = System.currentTimeMillis(),
            appVersionName = appVersionName,
            appVersionCode = appVersionCode,
            activeTabId = currentActiveTabId,
            settings = BackupSettingsRecord.fromSettings(currentSettings),
            bookmarks = bookmarks.map {
                BackupBookmarkRecord(
                    title = it.title,
                    url = it.url,
                    createdAt = it.createdAt,
                )
            },
            history = historyEntries.map {
                BackupHistoryRecord(
                    title = it.title,
                    url = it.url,
                    visitedAt = it.visitedAt,
                )
            },
            tabGroups = groups.map {
                BackupTabGroupRecord(
                    id = it.id,
                    title = it.title,
                    isExpanded = it.isExpanded,
                    position = it.position,
                    createdAt = it.createdAt,
                )
            },
            tabs = tabs.map {
                BackupTabRecord(
                    id = it.id,
                    url = it.url,
                    title = it.title,
                    isDesktopMode = it.isDesktopMode,
                    position = it.position,
                    lastAccessedAt = it.lastAccessedAt,
                    groupId = it.groupId,
                )
            },
            siteSettings = siteSettings.map {
                BackupSiteSettingRecord(
                    host = it.host,
                    adBlockEnabled = it.adBlockEnabled,
                    updatedAt = it.updatedAt,
                )
            },
            customBlockRules = customRules.map {
                BackupCustomBlockRuleRecord(
                    siteHost = it.siteHost,
                    pattern = it.pattern,
                    isHostRule = it.isHostRule,
                    createdAt = it.createdAt,
                )
            },
            seriesPresets = seriesPresets.map {
                BackupSeriesPresetRecord(
                    seriesName = it.seriesName,
                    tags = it.tags,
                    genre = it.genre,
                    seriesGroup = it.seriesGroup,
                    languageIso = it.languageIso,
                    rightToLeft = it.rightToLeft,
                    writer = it.writer,
                    updatedAt = it.updatedAt,
                )
            },
            mangaTags = mangaTags.map {
                BackupMangaTagRecord(
                    tag = it.tag,
                    lastUsedAt = it.lastUsedAt,
                )
            },
            readingProgress = readingProgress.map {
                BackupReadingProgressRecord(
                    chapterKey = it.chapterKey,
                    lastPageIndex = it.lastPageIndex,
                    totalPages = it.totalPages,
                    updatedAt = it.updatedAt,
                )
            },
            directories = syncedDirectories.entries.mapIndexed { idx, entry ->
                BackupDirectoryRecord.fromEntry(entry, idx)
            },
            adFilterLists = adFilterLists,
        )
    }

    suspend fun applyBackupSnapshot(
        snapshot: BrowserBackupSnapshot,
        mode: ImportMode,
        fallbackHomeTitle: String,
        permissionChecker: (String) -> Boolean = { true },
    ): BackupApplyReport {
        val currentSettings = settings.first()
        var importedBookmarksCount = 0
        var importedHistoryCount = 0
        var importedTabsCount = 0
        var importedGroupsCount = 0
        var importedPresetsCount = 0
        var importedTagsCount = 0
        var importedProgressCount = 0
        var importedSiteRulesCount = 0
        var importedDirectoriesCount = 0

        var activeTabToSelect: Long? = null

        database.withTransaction {
            when (mode) {
                ImportMode.MERGE -> {
                    val newBookmarks = BrowserDataBackupCodec.mergeBookmarks(
                        bookmarkDao.getAllOnce(),
                        snapshot.bookmarks,
                    )
                    if (newBookmarks.isNotEmpty()) {
                        bookmarkDao.insertAll(newBookmarks)
                    }
                    importedBookmarksCount = newBookmarks.size

                    val newHistory = BrowserDataBackupCodec.mergeHistory(
                        historyDao.getAllOnce(),
                        snapshot.history,
                    )
                    if (newHistory.isNotEmpty()) {
                        historyDao.insertAll(newHistory)
                    }
                    importedHistoryCount = newHistory.size

                    val newSiteSettings = BrowserDataBackupCodec.mergeSiteSettings(
                        siteSettingDao.getAllOnce(),
                        snapshot.siteSettings,
                    )
                    newSiteSettings.forEach { siteSettingDao.upsert(it) }

                    val newBlockRules = BrowserDataBackupCodec.mergeCustomBlockRules(
                        customBlockRuleDao.getAllOnce(),
                        snapshot.customBlockRules,
                    )
                    if (newBlockRules.isNotEmpty()) {
                        customBlockRuleDao.insertAll(newBlockRules)
                    }
                    importedSiteRulesCount = newSiteSettings.size + newBlockRules.size

                    val newPresets = BrowserDataBackupCodec.mergeSeriesPresets(
                        seriesPresetDao.getAllOnce(),
                        snapshot.seriesPresets,
                    )
                    if (newPresets.isNotEmpty()) {
                        seriesPresetDao.upsertAll(newPresets)
                    }
                    importedPresetsCount = newPresets.size

                    val newTags = BrowserDataBackupCodec.mergeMangaTags(
                        mangaTagDao.getAllOnce(),
                        snapshot.mangaTags,
                    )
                    if (newTags.isNotEmpty()) {
                        mangaTagDao.upsertAll(newTags)
                    }
                    importedTagsCount = newTags.size

                    val newProgress = BrowserDataBackupCodec.mergeReadingProgress(
                        readingProgressDao.getAllOnce(),
                        snapshot.readingProgress,
                    )
                    if (newProgress.isNotEmpty()) {
                        readingProgressDao.upsertAll(newProgress)
                    }
                    importedProgressCount = newProgress.size

                    val existingWorkspace = TabWorkspaceState(
                        tabs = tabDao.getAllOnce(),
                        groups = tabGroupDao.getAllOnce(),
                    )
                    val mergedWorkspace = BrowserDataBackupCodec.mergeTabWorkspace(
                        existing = existingWorkspace,
                        importedTabs = snapshot.tabs,
                        importedGroups = snapshot.tabGroups,
                    )
                    if (snapshot.tabs.isNotEmpty()) {
                        tabDao.upsertAll(mergedWorkspace.tabs)
                        if (mergedWorkspace.groups.isNotEmpty()) {
                            tabGroupDao.upsertAll(mergedWorkspace.groups)
                        }
                    }
                    importedTabsCount = (mergedWorkspace.tabs.size - existingWorkspace.tabs.size)
                        .coerceAtLeast(0)
                    importedGroupsCount = (mergedWorkspace.groups.size - existingWorkspace.groups.size)
                        .coerceAtLeast(0)
                }

                ImportMode.REPLACE -> {
                    bookmarkDao.clearAll()
                    val bookmarksToInsert = snapshot.bookmarks.map {
                        BookmarkEntity(
                            title = it.title,
                            url = it.url,
                            createdAt = it.createdAt.takeIf { ts -> ts > 0L }
                                ?: System.currentTimeMillis(),
                        )
                    }
                    if (bookmarksToInsert.isNotEmpty()) {
                        bookmarkDao.insertAll(bookmarksToInsert)
                    }
                    importedBookmarksCount = bookmarksToInsert.size

                    historyDao.clearAll()
                    val historyToInsert = snapshot.history.map {
                        HistoryEntity(
                            title = it.title,
                            url = it.url,
                            visitedAt = it.visitedAt.takeIf { ts -> ts > 0L }
                                ?: System.currentTimeMillis(),
                        )
                    }
                    if (historyToInsert.isNotEmpty()) {
                        historyDao.insertAll(historyToInsert)
                    }
                    importedHistoryCount = historyToInsert.size

                    siteSettingDao.clearAll()
                    snapshot.siteSettings.forEach {
                        siteSettingDao.upsert(
                            SiteSettingEntity(
                                host = it.host,
                                adBlockEnabled = it.adBlockEnabled,
                                updatedAt = it.updatedAt,
                            ),
                        )
                    }

                    customBlockRuleDao.clearAll()
                    val rulesToInsert = snapshot.customBlockRules.map {
                        CustomBlockRuleEntity(
                            siteHost = it.siteHost,
                            pattern = it.pattern,
                            isHostRule = it.isHostRule,
                            createdAt = it.createdAt.takeIf { ts -> ts > 0L }
                                ?: System.currentTimeMillis(),
                        )
                    }
                    if (rulesToInsert.isNotEmpty()) {
                        customBlockRuleDao.insertAll(rulesToInsert)
                    }
                    importedSiteRulesCount = snapshot.siteSettings.size + rulesToInsert.size

                    seriesPresetDao.clearAll()
                    val presetsToInsert = snapshot.seriesPresets.map {
                        SeriesPresetEntity(
                            seriesName = it.seriesName,
                            tags = it.tags,
                            genre = it.genre,
                            seriesGroup = it.seriesGroup,
                            languageIso = it.languageIso,
                            rightToLeft = it.rightToLeft,
                            writer = it.writer,
                            updatedAt = it.updatedAt,
                        )
                    }
                    if (presetsToInsert.isNotEmpty()) {
                        seriesPresetDao.upsertAll(presetsToInsert)
                    }
                    importedPresetsCount = presetsToInsert.size

                    mangaTagDao.clearAll()
                    val tagsToInsert = snapshot.mangaTags.map {
                        MangaTagEntity(tag = it.tag, lastUsedAt = it.lastUsedAt)
                    }
                    if (tagsToInsert.isNotEmpty()) {
                        mangaTagDao.upsertAll(tagsToInsert)
                    }
                    importedTagsCount = tagsToInsert.size

                    readingProgressDao.clearAll()
                    val progressToInsert = snapshot.readingProgress.map {
                        ReadingProgressEntity(
                            chapterKey = it.chapterKey,
                            lastPageIndex = it.lastPageIndex,
                            totalPages = it.totalPages,
                            updatedAt = it.updatedAt,
                        )
                    }
                    if (progressToInsert.isNotEmpty()) {
                        readingProgressDao.upsertAll(progressToInsert)
                    }
                    importedProgressCount = progressToInsert.size

                    tabDao.clearAll()
                    tabGroupDao.clearAll()
                    val importedRawTabs = snapshot.tabs.map {
                        TabEntity(
                            id = it.id,
                            url = it.url,
                            title = it.title,
                            isDesktopMode = it.isDesktopMode,
                            position = it.position,
                            lastAccessedAt = it.lastAccessedAt,
                            savedStateBlob = null,
                            groupId = it.groupId,
                        )
                    }
                    val importedRawGroups = snapshot.tabGroups.map {
                        TabGroupEntity(
                            id = it.id,
                            title = it.title,
                            isExpanded = it.isExpanded,
                            position = it.position,
                            createdAt = it.createdAt,
                        )
                    }
                    val normalizedWorkspace = if (importedRawTabs.isNotEmpty()) {
                        TabGroupManager.normalize(importedRawTabs, importedRawGroups)
                    } else {
                        val homeUrl = snapshot.settings?.homepageUrl
                            ?.takeIf { it.isNotBlank() }
                            ?: UrlUtils.HOME_URL
                        TabWorkspaceState(
                            tabs = listOf(
                                TabEntity(
                                    id = System.currentTimeMillis(),
                                    url = homeUrl,
                                    title = fallbackHomeTitle,
                                    position = 0,
                                ),
                            ),
                            groups = emptyList(),
                        )
                    }
                    tabDao.upsertAll(normalizedWorkspace.tabs)
                    if (normalizedWorkspace.groups.isNotEmpty()) {
                        tabGroupDao.upsertAll(normalizedWorkspace.groups)
                    }
                    val preferredActive = snapshot.activeTabId
                        ?.takeIf { desired -> normalizedWorkspace.tabs.any { it.id == desired } }
                    activeTabToSelect = preferredActive ?: normalizedWorkspace.tabs.firstOrNull()?.id
                    importedTabsCount = if (importedRawTabs.isNotEmpty()) normalizedWorkspace.tabs.size else 0
                    importedGroupsCount = normalizedWorkspace.groups.size
                }
            }
        }

        if (activeTabToSelect != null) {
            preferences.setActiveTabId(activeTabToSelect!!)
        }

        val currentDirs = LibraryDirectoryManager.initializeOrSync(
            config = currentSettings.libraryDirectoriesConfig,
            legacyMangaLibraryUri = currentSettings.mangaLibraryUri,
            legacyConverterOutputUri = currentSettings.converterOutputUri,
            legacyExcluderMangaUri = currentSettings.excluderMangaUri,
        )

        var resultingDirsConfig = currentDirs
        val settingsApplied = snapshot.settings != null && mode == ImportMode.REPLACE
        if (snapshot.settings != null || snapshot.directories.isNotEmpty()) {
            val baseNext = if (snapshot.settings != null) {
                when (mode) {
                    ImportMode.REPLACE -> snapshot.settings.applyOnto(BrowserSettingsState())
                    ImportMode.MERGE -> {
                        currentSettings.copy(
                            homepageUrl = currentSettings.homepageUrl.ifBlank {
                                snapshot.settings.homepageUrl.orEmpty()
                            },
                            mangaLibraryUri = currentSettings.mangaLibraryUri.ifBlank {
                                snapshot.settings.mangaLibraryUri.orEmpty()
                            },
                            converterOutputUri = currentSettings.converterOutputUri.ifBlank {
                                snapshot.settings.converterOutputUri.orEmpty()
                            },
                            excluderMangaUri = currentSettings.excluderMangaUri.ifBlank {
                                snapshot.settings.excluderMangaUri.orEmpty()
                            },
                            selectedLibraryDirectoryId = currentSettings.selectedLibraryDirectoryId.ifBlank {
                                snapshot.settings.selectedLibraryDirectoryId.orEmpty()
                            },
                        )
                    }
                }
            } else {
                currentSettings
            }

            if (mode == ImportMode.REPLACE) {
                val restoredDirConfig = if (snapshot.directories.isNotEmpty()) {
                    LibraryDirectoryManager.initializeOrSync(
                        config = BrowserDataBackupCodec.restoreDirectories(snapshot.directories),
                        legacyMangaLibraryUri = baseNext.mangaLibraryUri,
                        legacyConverterOutputUri = baseNext.converterOutputUri,
                        legacyExcluderMangaUri = baseNext.excluderMangaUri,
                    )
                } else {
                    LibraryDirectoryManager.initializeOrSync(
                        config = baseNext.libraryDirectoriesConfig,
                        legacyMangaLibraryUri = baseNext.mangaLibraryUri,
                        legacyConverterOutputUri = baseNext.converterOutputUri,
                        legacyExcluderMangaUri = baseNext.excluderMangaUri,
                    )
                }
                resultingDirsConfig = restoredDirConfig
                importedDirectoriesCount = restoredDirConfig.entries.size
                val sanitizedDesign = BrowserBarDesignConfig.sanitize(
                    baseNext.barDesignConfig.copy(barHeights = baseNext.barHeights),
                )

                preferences.setHomepageUrl(baseNext.homepageUrl)
                preferences.setSearchEngine(baseNext.searchEngine)
                preferences.setGlobalAdBlockEnabled(baseNext.globalAdBlockEnabled)
                preferences.setPopupBlockerEnabled(baseNext.popupBlockerEnabled)
                preferences.setDarkThemeEnabled(baseNext.darkThemeEnabled)
                preferences.setMangaLibraryUri(baseNext.mangaLibraryUri)
                preferences.setConverterOutputUri(baseNext.converterOutputUri)
                preferences.setExcluderMangaUri(baseNext.excluderMangaUri)
                preferences.setInitialSetupCompleted(baseNext.initialSetupCompleted)
                preferences.setDeleteAfterConvertedEnabled(baseNext.deleteAfterConvertedEnabled)
                preferences.setRefixDeleteSucceededSources(baseNext.refixDeleteSucceededSources)
                preferences.setLibraryDirectoriesConfig(restoredDirConfig)
                val restoredSelectedDirId = baseNext.selectedLibraryDirectoryId
                    .takeIf { id -> id.isNotBlank() && restoredDirConfig.entries.any { it.id == id } }
                    ?: LibraryDirectoryManager.defaultEntryIdOnOpen(restoredDirConfig).orEmpty()
                preferences.setSelectedLibraryDirectoryId(restoredSelectedDirId)
                preferences.setMenuStyle(baseNext.menuStyle)
                preferences.setMenuAnimationEnabled(baseNext.menuAnimationEnabled)
                preferences.setMenuAnimationSpeed(baseNext.menuAnimationSpeed)
                preferences.setCustomLayoutConfig(
                    BrowserCustomLayoutManager().sanitize(baseNext.customLayoutConfig),
                )
                preferences.setBarDesignConfig(sanitizedDesign)
                preferences.setLibraryGridView(baseNext.libraryGridView)
                preferences.setConfirmBeforeExitingGroup(baseNext.confirmBeforeExitingGroup)
                preferences.setProcessCenterEnabled(baseNext.processCenterEnabled)
                preferences.setProcessCenterShowCapsuleWhenIdle(baseNext.processCenterShowCapsuleWhenIdle)
                preferences.setProcessCenterGlassStyle(baseNext.processCenterGlassStyle)
                preferences.setProcessCenterCompactRows(baseNext.processCenterCompactRows)
                preferences.setProcessCenterAutoCollapseOnComplete(baseNext.processCenterAutoCollapseOnComplete)
                preferences.setProcessCenterShowCompletedInCapsule(baseNext.processCenterShowCompletedInCapsule)
                preferences.setProcessCenterAnimationsEnabled(baseNext.processCenterAnimationsEnabled)
                preferences.setProcessCenterLogRetentionDays(baseNext.processCenterLogRetentionDays)
                preferences.setSmartNavHapticsEnabled(baseNext.smartNavHapticsEnabled)
                preferences.setSmartNavShowHoldIndicator(baseNext.smartNavShowHoldIndicator)
                preferences.setActiveNavProfileId(baseNext.activeNavProfileId)
                preferences.setNavProfilesConfig(baseNext.navProfilesConfig)
                preferences.setProcessWidgetDisplayMode(baseNext.processWidgetDisplayMode)
                preferences.setEnhancerConfigJson(baseNext.enhancerConfigJson)
                preferences.setEnhancerModelsMetadataJson(baseNext.enhancerModelsMetadataJson)
                preferences.setSchedulerPolicyJson(baseNext.schedulerPolicyJson)
                preferences.setSchedulerNotificationsEnabled(baseNext.schedulerNotificationsEnabled)
                preferences.setSchedulerIncludeHistoryInBackup(baseNext.schedulerIncludeHistoryInBackup)
                preferences.setAdBlockProtectionMode(baseNext.adBlockProtectionMode)
                preferences.setFilterUpdateFrequency(baseNext.filterUpdateFrequency)
                preferences.setAdBlockCosmeticFiltering(baseNext.adBlockCosmeticFiltering)
                preferences.setAdBlockTrackingProtection(baseNext.adBlockTrackingProtection)
                preferences.setAdBlockRedirectBlocking(baseNext.adBlockRedirectBlocking)
                preferences.setAdBlockExternalAppBlocking(baseNext.adBlockExternalAppBlocking)
                preferences.setMediaAutoDetectEnabled(baseNext.mediaAutoDetectEnabled)
                preferences.setMediaBackgroundPlaybackEnabled(baseNext.mediaBackgroundPlaybackEnabled)
                preferences.setMediaMiniControlsEnabled(baseNext.mediaMiniControlsEnabled)
                preferences.setRefixScanLimitsEncoded(baseNext.refixScanLimitsEncoded)
                preferences.setDuplicateAutoSelectConfigEncoded(baseNext.duplicateAutoSelectConfigEncoded)
            } else {
                val mergedDirs = if (snapshot.directories.isNotEmpty()) {
                    BrowserDataBackupCodec.mergeDirectories(currentDirs, snapshot.directories)
                } else {
                    currentDirs
                }
                if (mergedDirs != currentDirs) {
                    preferences.setLibraryDirectoriesConfig(mergedDirs)
                    importedDirectoriesCount = (mergedDirs.entries.size - currentDirs.entries.size)
                        .coerceAtLeast(0)
                }
                resultingDirsConfig = mergedDirs
                if (baseNext.homepageUrl != currentSettings.homepageUrl) {
                    preferences.setHomepageUrl(baseNext.homepageUrl)
                }
                if (baseNext.mangaLibraryUri != currentSettings.mangaLibraryUri) {
                    preferences.setMangaLibraryUri(baseNext.mangaLibraryUri)
                }
                if (baseNext.converterOutputUri != currentSettings.converterOutputUri) {
                    preferences.setConverterOutputUri(baseNext.converterOutputUri)
                }
                if (baseNext.excluderMangaUri != currentSettings.excluderMangaUri) {
                    preferences.setExcluderMangaUri(baseNext.excluderMangaUri)
                }
                if (baseNext.selectedLibraryDirectoryId != currentSettings.selectedLibraryDirectoryId) {
                    preferences.setSelectedLibraryDirectoryId(baseNext.selectedLibraryDirectoryId)
                }
            }
        }

        val reconnectionNeededCount = resultingDirsConfig.entries.count { entry ->
            entry.treeUri.isNotBlank() && !permissionChecker(entry.treeUri)
        }

        return BackupApplyReport(
            importedBookmarks = importedBookmarksCount,
            importedHistory = importedHistoryCount,
            importedTabs = importedTabsCount,
            importedTabGroups = importedGroupsCount,
            importedSeriesPresets = importedPresetsCount,
            importedTags = importedTagsCount,
            importedReadingProgress = importedProgressCount,
            importedSiteRules = importedSiteRulesCount,
            importedDirectories = importedDirectoriesCount,
            importedAdFilters = snapshot.adFilterLists.size,
            directoriesNeedingReconnection = reconnectionNeededCount,
            settingsApplied = settingsApplied,
        )
    }

    suspend fun getCustomBlockRulesOnce(): List<CustomBlockRuleEntity> =
        customBlockRuleDao.getAllOnce()

    suspend fun addCustomBlockRule(
        siteHost: String,
        pattern: String,
        isHostRule: Boolean,
    ): Long {
        val cleanSite = AdBlockEngine.normalizeSiteKey(siteHost)
        val cleanPattern = if (isHostRule) {
            AdBlockEngine.normalizeSiteKey(pattern)
        } else {
            pattern.trim()
        }
        if (cleanSite.isEmpty() || cleanPattern.isEmpty()) return -1L
        val existing = customBlockRuleDao.findExact(cleanSite, cleanPattern, isHostRule)
        if (existing != null) return existing.id
        return customBlockRuleDao.insert(
            CustomBlockRuleEntity(
                siteHost = cleanSite,
                pattern = cleanPattern,
                isHostRule = isHostRule,
            ),
        )
    }

    suspend fun removeCustomBlockRule(id: Long) = customBlockRuleDao.deleteById(id)

    suspend fun setSmartNavHapticsEnabled(enabled: Boolean) =
        preferences.setSmartNavHapticsEnabled(enabled)

    suspend fun setSmartNavShowHoldIndicator(enabled: Boolean) =
        preferences.setSmartNavShowHoldIndicator(enabled)

    suspend fun setActiveNavProfileId(profileId: com.example.browser.NavigationProfileId) =
        preferences.setActiveNavProfileId(profileId)

    suspend fun setNavProfilesConfig(config: com.example.browser.NavigationProfilesConfig) =
        preferences.setNavProfilesConfig(config)

    suspend fun setProcessWidgetDisplayMode(mode: com.example.browser.ProcessWidgetDisplayMode) =
        preferences.setProcessWidgetDisplayMode(mode)

    suspend fun setEnhancerConfigJson(json: String) =
        preferences.setEnhancerConfigJson(json)

    suspend fun setEnhancerModelsMetadataJson(json: String) =
        preferences.setEnhancerModelsMetadataJson(json)

    suspend fun setSchedulerPolicyJson(json: String) =
        preferences.setSchedulerPolicyJson(json)

    suspend fun setSchedulerNotificationsEnabled(enabled: Boolean) =
        preferences.setSchedulerNotificationsEnabled(enabled)

    suspend fun setSchedulerIncludeHistoryInBackup(include: Boolean) =
        preferences.setSchedulerIncludeHistoryInBackup(include)

    suspend fun setAdBlockProtectionMode(modeId: String) =
        preferences.setAdBlockProtectionMode(modeId)

    suspend fun setFilterUpdateFrequency(freqId: String) =
        preferences.setFilterUpdateFrequency(freqId)

    suspend fun setAdBlockCosmeticFiltering(enabled: Boolean) =
        preferences.setAdBlockCosmeticFiltering(enabled)

    suspend fun setAdBlockTrackingProtection(enabled: Boolean) =
        preferences.setAdBlockTrackingProtection(enabled)

    suspend fun setAdBlockRedirectBlocking(enabled: Boolean) =
        preferences.setAdBlockRedirectBlocking(enabled)

    suspend fun setAdBlockExternalAppBlocking(enabled: Boolean) =
        preferences.setAdBlockExternalAppBlocking(enabled)

    suspend fun setMediaAutoDetectEnabled(enabled: Boolean) =
        preferences.setMediaAutoDetectEnabled(enabled)

    suspend fun setMediaBackgroundPlaybackEnabled(enabled: Boolean) =
        preferences.setMediaBackgroundPlaybackEnabled(enabled)

    suspend fun setMediaMiniControlsEnabled(enabled: Boolean) =
        preferences.setMediaMiniControlsEnabled(enabled)

    suspend fun setRefixScanLimitsEncoded(encoded: String) =
        preferences.setRefixScanLimitsEncoded(encoded)

    suspend fun setDuplicateAutoSelectConfigEncoded(encoded: String) =
        preferences.setDuplicateAutoSelectConfigEncoded(encoded)
}
