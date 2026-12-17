package com.example.data.repository

import com.example.browser.AdBlockEngine
import com.example.browser.BrowserBarDesignConfig
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.MenuAnimationSpeed
import com.example.browser.MenuStyle
import com.example.browser.SearchEngine
import com.example.browser.TabWorkspaceState
import com.example.browser.UrlUtils
import com.example.manga.LibraryDirectoryConfig
import com.example.data.db.BookmarkEntity
import com.example.data.db.BrowserDatabase
import com.example.data.db.CustomBlockRuleEntity
import com.example.data.db.DownloadEntity
import com.example.data.db.HistoryEntity
import com.example.data.db.MangaTagEntity
import com.example.data.db.ReadingProgressEntity
import com.example.data.db.SeriesPresetEntity
import com.example.data.db.SiteSettingEntity
import com.example.data.db.TabEntity
import com.example.data.db.TabGroupEntity
import com.example.data.prefs.BrowserPreferences
import com.example.data.prefs.BrowserSettingsState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class BrowserRepository(
    database: BrowserDatabase,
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

    suspend fun setLibraryDirectoriesConfig(config: LibraryDirectoryConfig) =
        preferences.setLibraryDirectoriesConfig(config)

    suspend fun setMenuStyle(style: MenuStyle) = preferences.setMenuStyle(style)

    suspend fun setMenuAnimationEnabled(enabled: Boolean) =
        preferences.setMenuAnimationEnabled(enabled)

    suspend fun setMenuAnimationSpeed(speed: MenuAnimationSpeed) =
        preferences.setMenuAnimationSpeed(speed)

    suspend fun setCustomLayoutConfig(config: BrowserCustomLayoutConfig) =
        preferences.setCustomLayoutConfig(config)

    suspend fun setBarDesignConfig(config: BrowserBarDesignConfig) =
        preferences.setBarDesignConfig(config)

    suspend fun setLibraryGridView(isGrid: Boolean) = preferences.setLibraryGridView(isGrid)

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
}
