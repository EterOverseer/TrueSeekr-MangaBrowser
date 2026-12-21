package com.example.data.backup

import com.example.browser.BarHeightRegistry
import com.example.browser.TabGroupManager
import com.example.browser.TabWorkspaceState
import com.example.browser.UrlUtils
import com.example.data.db.BookmarkEntity
import com.example.data.db.CustomBlockRuleEntity
import com.example.data.db.HistoryEntity
import com.example.data.db.MangaTagEntity
import com.example.data.db.ReadingProgressEntity
import com.example.data.db.SeriesPresetEntity
import com.example.data.db.SiteSettingEntity
import com.example.data.db.TabEntity
import com.example.data.db.TabGroupEntity
import com.example.data.prefs.BrowserSettingsState
import com.example.manga.DefaultDirectoryKind
import com.example.manga.LibraryDirectoryConfig
import com.example.manga.LibraryDirectoryEntry
import com.example.manga.LibraryDirectoryManager

enum class ImportMode {
    MERGE,
    REPLACE,
}

data class BackupBookmarkRecord(
    val title: String,
    val url: String,
    val createdAt: Long = 0L,
)

data class BackupHistoryRecord(
    val title: String,
    val url: String,
    val visitedAt: Long = 0L,
)

data class BackupTabGroupRecord(
    val id: Long,
    val title: String,
    val isExpanded: Boolean = true,
    val position: Int = 0,
    val createdAt: Long = 0L,
)

data class BackupTabRecord(
    val id: Long,
    val url: String,
    val title: String,
    val isDesktopMode: Boolean = false,
    val position: Int = 0,
    val lastAccessedAt: Long = 0L,
    val groupId: Long? = null,
)

data class BackupSiteSettingRecord(
    val host: String,
    val adBlockEnabled: Boolean,
    val updatedAt: Long = 0L,
)

data class BackupCustomBlockRuleRecord(
    val siteHost: String,
    val pattern: String,
    val isHostRule: Boolean,
    val createdAt: Long = 0L,
)

data class BackupSeriesPresetRecord(
    val seriesName: String,
    val tags: String = "",
    val genre: String = "",
    val seriesGroup: String = "",
    val languageIso: String = "th",
    val rightToLeft: Boolean = true,
    val writer: String = "",
    val updatedAt: Long = 0L,
)

data class BackupMangaTagRecord(
    val tag: String,
    val lastUsedAt: Long = 0L,
)

data class BackupReadingProgressRecord(
    val chapterKey: String,
    val lastPageIndex: Int = 0,
    val totalPages: Int = 0,
    val updatedAt: Long = 0L,
)

data class BackupDirectoryRecord(
    val id: String,
    val displayName: String,
    val treeUri: String,
    val isDefault: Boolean = false,
    val defaultKindId: String? = null,
    val providerAuthority: String = "",
    val pathHint: String = "",
    val orderIndex: Int = 0,
    val isLocked: Boolean = false,
) {
    fun toEntry(): LibraryDirectoryEntry {
        val kind = DefaultDirectoryKind.fromId(defaultKindId)
        val normalizedName = LibraryDirectoryConfig.normalizedDefaultName(kind, displayName)
        val effectiveLocked = isLocked || isDefault || kind != null
        return LibraryDirectoryEntry(
            id = id,
            displayName = normalizedName,
            treeUri = treeUri,
            isDefault = isDefault,
            defaultKind = kind,
            providerAuthority = providerAuthority.ifBlank {
                LibraryDirectoryConfig.extractAuthorityFromUri(treeUri)
            },
            pathHint = pathHint.ifBlank {
                LibraryDirectoryConfig.extractPathHintFromUri(treeUri)
            },
            isLocked = effectiveLocked,
        )
    }

    companion object {
        fun fromEntry(entry: LibraryDirectoryEntry, index: Int): BackupDirectoryRecord =
            BackupDirectoryRecord(
                id = entry.id,
                displayName = entry.displayName,
                treeUri = entry.treeUri,
                isDefault = entry.isDefault,
                defaultKindId = entry.defaultKind?.id,
                providerAuthority = entry.providerAuthority.ifBlank {
                    LibraryDirectoryConfig.extractAuthorityFromUri(entry.treeUri)
                },
                pathHint = entry.pathHint.ifBlank {
                    LibraryDirectoryConfig.extractPathHintFromUri(entry.treeUri)
                },
                orderIndex = index,
                isLocked = entry.effectiveLocked,
            )
    }
}

data class BackupAdFilterRecord(
    val name: String,
    val url: String,
    val isEnabled: Boolean = true,
)

data class BackupSettingsRecord(
    val homepageUrl: String? = null,
    val searchEngineId: String? = null,
    val globalAdBlockEnabled: Boolean? = null,
    val popupBlockerEnabled: Boolean? = null,
    val darkThemeEnabled: Boolean? = null,
    val mangaLibraryUri: String? = null,
    val converterOutputUri: String? = null,
    val excluderMangaUri: String? = null,
    val initialSetupCompleted: Boolean? = null,
    val deleteAfterConvertedEnabled: Boolean? = null,
    val refixDeleteSucceededSources: Boolean? = null,
    val libraryDirectoriesConfigEncoded: String? = null,
    val selectedLibraryDirectoryId: String? = null,
    val menuStyleId: String? = null,
    val menuAnimationEnabled: Boolean? = null,
    val menuAnimationSpeedId: String? = null,
    val customLayoutConfigEncoded: String? = null,
    val barDesignConfigEncoded: String? = null,
    val libraryGridView: Boolean? = null,
    val confirmBeforeExitingGroup: Boolean? = null,
    val processCenterEnabled: Boolean? = null,
    val processCenterShowCapsuleWhenIdle: Boolean? = null,
    val processCenterGlassStyle: Boolean? = null,
    val processCenterCompactRows: Boolean? = null,
    val processCenterAutoCollapseOnComplete: Boolean? = null,
    val processCenterShowCompletedInCapsule: Boolean? = null,
    val processCenterAnimationsEnabled: Boolean? = null,
    val processCenterLogRetentionDays: Int? = null,
    val smartNavHapticsEnabled: Boolean? = null,
    val smartNavShowHoldIndicator: Boolean? = null,
    val activeNavProfileId: String? = null,
    val navProfilesConfigEncoded: String? = null,
    val processWidgetDisplayModeId: String? = null,
    val enhancerConfigJson: String? = null,
    val enhancerModelsMetadataJson: String? = null,
    val schedulerPolicyJson: String? = null,
    val schedulerNotificationsEnabled: Boolean? = null,
    val schedulerIncludeHistoryInBackup: Boolean? = null,
    val adBlockProtectionMode: String? = null,
    val filterUpdateFrequency: String? = null,
    val adBlockCosmeticFiltering: Boolean? = null,
    val adBlockTrackingProtection: Boolean? = null,
    val adBlockRedirectBlocking: Boolean? = null,
    val adBlockExternalAppBlocking: Boolean? = null,
    val mediaAutoDetectEnabled: Boolean? = null,
    val mediaBackgroundPlaybackEnabled: Boolean? = null,
    val mediaMiniControlsEnabled: Boolean? = null,
    val refixScanLimitsEncoded: String? = null,
    val duplicateAutoSelectConfigEncoded: String? = null,
    val extraValues: Map<String, Any?> = emptyMap(),
) {
    companion object {
        fun fromSettings(state: BrowserSettingsState): BackupSettingsRecord {
            val dynamicBarHeights = BarHeightRegistry.specs.associate { spec ->
                spec.backupKey to state.barHeightFor(spec.block)
            }
            return BackupSettingsRecord(
                homepageUrl = state.homepageUrl,
                searchEngineId = state.searchEngine.id,
                globalAdBlockEnabled = state.globalAdBlockEnabled,
                popupBlockerEnabled = state.popupBlockerEnabled,
                darkThemeEnabled = state.darkThemeEnabled,
                mangaLibraryUri = state.mangaLibraryUri,
                converterOutputUri = state.converterOutputUri,
                excluderMangaUri = state.excluderMangaUri,
                initialSetupCompleted = state.initialSetupCompleted,
                deleteAfterConvertedEnabled = state.deleteAfterConvertedEnabled,
                refixDeleteSucceededSources = state.refixDeleteSucceededSources,
                libraryDirectoriesConfigEncoded = state.libraryDirectoriesConfig.encode(),
                selectedLibraryDirectoryId = state.selectedLibraryDirectoryId,
                menuStyleId = state.menuStyle.id,
                menuAnimationEnabled = state.menuAnimationEnabled,
                menuAnimationSpeedId = state.menuAnimationSpeed.id,
                customLayoutConfigEncoded = state.customLayoutConfig.encode(),
                barDesignConfigEncoded = state.barDesignConfig.encode(),
                libraryGridView = state.libraryGridView,
                confirmBeforeExitingGroup = state.confirmBeforeExitingGroup,
                processCenterEnabled = state.processCenterEnabled,
                processCenterShowCapsuleWhenIdle = state.processCenterShowCapsuleWhenIdle,
                processCenterGlassStyle = state.processCenterGlassStyle,
                processCenterCompactRows = state.processCenterCompactRows,
                processCenterAutoCollapseOnComplete = state.processCenterAutoCollapseOnComplete,
                processCenterShowCompletedInCapsule = state.processCenterShowCompletedInCapsule,
                processCenterAnimationsEnabled = state.processCenterAnimationsEnabled,
                processCenterLogRetentionDays = state.processCenterLogRetentionDays,
                smartNavHapticsEnabled = state.smartNavHapticsEnabled,
                smartNavShowHoldIndicator = state.smartNavShowHoldIndicator,
                activeNavProfileId = state.activeNavProfileId.id,
                navProfilesConfigEncoded = state.navProfilesConfig.encode(),
                processWidgetDisplayModeId = state.processWidgetDisplayMode.id,
                enhancerConfigJson = state.enhancerConfigJson,
                enhancerModelsMetadataJson = state.enhancerModelsMetadataJson,
                schedulerPolicyJson = state.schedulerPolicyJson,
                schedulerNotificationsEnabled = state.schedulerNotificationsEnabled,
                schedulerIncludeHistoryInBackup = state.schedulerIncludeHistoryInBackup,
                adBlockProtectionMode = state.adBlockProtectionMode,
                filterUpdateFrequency = state.filterUpdateFrequency,
                adBlockCosmeticFiltering = state.adBlockCosmeticFiltering,
                adBlockTrackingProtection = state.adBlockTrackingProtection,
                adBlockRedirectBlocking = state.adBlockRedirectBlocking,
                adBlockExternalAppBlocking = state.adBlockExternalAppBlocking,
                mediaAutoDetectEnabled = state.mediaAutoDetectEnabled,
                mediaBackgroundPlaybackEnabled = state.mediaBackgroundPlaybackEnabled,
                mediaMiniControlsEnabled = state.mediaMiniControlsEnabled,
                refixScanLimitsEncoded = state.refixScanLimitsEncoded,
                duplicateAutoSelectConfigEncoded = state.duplicateAutoSelectConfigEncoded,
                extraValues = dynamicBarHeights,
            )
        }
    }

    fun applyOnto(base: BrowserSettingsState): BrowserSettingsState =
        BackupSettingsRegistry.applyOnto(this, base)
}

data class BrowserBackupSnapshot(
    val format: String = CURRENT_FORMAT,
    val version: Int = CURRENT_VERSION,
    val exportedAtMs: Long = 0L,
    val appVersionName: String = "",
    val appVersionCode: Int = 0,
    val activeTabId: Long? = null,
    val settings: BackupSettingsRecord? = null,
    val bookmarks: List<BackupBookmarkRecord> = emptyList(),
    val history: List<BackupHistoryRecord> = emptyList(),
    val tabGroups: List<BackupTabGroupRecord> = emptyList(),
    val tabs: List<BackupTabRecord> = emptyList(),
    val siteSettings: List<BackupSiteSettingRecord> = emptyList(),
    val customBlockRules: List<BackupCustomBlockRuleRecord> = emptyList(),
    val seriesPresets: List<BackupSeriesPresetRecord> = emptyList(),
    val mangaTags: List<BackupMangaTagRecord> = emptyList(),
    val readingProgress: List<BackupReadingProgressRecord> = emptyList(),
    val directories: List<BackupDirectoryRecord> = emptyList(),
    val adFilterLists: List<BackupAdFilterRecord> = emptyList(),
    val compatibilityWarnings: List<String> = emptyList(),
) {
    fun countsSummary(): BackupCountsSummary {
        val settingsItemCount = BackupSettingsRegistry.countPresentSettings(settings)
        return BackupCountsSummary(
            bookmarksCount = bookmarks.size,
            historyCount = history.size,
            tabGroupsCount = tabGroups.size,
            tabsCount = tabs.size,
            siteSettingsCount = siteSettings.size,
            customBlockRulesCount = customBlockRules.size,
            seriesPresetsCount = seriesPresets.size,
            mangaTagsCount = mangaTags.size,
            readingProgressCount = readingProgress.size,
            directoriesCount = directories.size,
            adFilterListsCount = adFilterLists.size,
            settingsCount = settingsItemCount,
            hasSettings = settings != null,
        )
    }

    companion object {
        const val CURRENT_FORMAT = "trueseekr_browser_backup"
        const val LEGACY_FORMAT = "trueseekr_backup"
        const val ZIP_MANIFEST_FORMAT = "trueseekr_manga_browser_backup"
        const val CURRENT_VERSION = 7
    }
}

data class BackupCountsSummary(
    val bookmarksCount: Int,
    val historyCount: Int = 0,
    val tabGroupsCount: Int,
    val tabsCount: Int,
    val siteSettingsCount: Int,
    val customBlockRulesCount: Int,
    val seriesPresetsCount: Int,
    val mangaTagsCount: Int,
    val readingProgressCount: Int,
    val directoriesCount: Int = 0,
    val adFilterListsCount: Int = 0,
    val settingsCount: Int = 0,
    val hasSettings: Boolean,
) {
    val totalRecords: Int
        get() = bookmarksCount +
            historyCount +
            tabGroupsCount +
            tabsCount +
            siteSettingsCount +
            customBlockRulesCount +
            seriesPresetsCount +
            mangaTagsCount +
            readingProgressCount +
            directoriesCount +
            adFilterListsCount +
            settingsCount
}

sealed interface BackupParseResult {
    data class Success(val snapshot: BrowserBackupSnapshot) : BackupParseResult
    data class Invalid(val reason: BackupInvalidReason) : BackupParseResult
}

enum class BackupInvalidReason {
    EMPTY_OR_MALFORMED_JSON,
    UNRECOGNIZED_STRUCTURE,
    UNSUPPORTED_VERSION,
    CHECKSUM_MISMATCH,
    CORRUPT_ARCHIVE,
}

data class BackupApplyReport(
    val importedBookmarks: Int,
    val importedHistory: Int = 0,
    val importedTabs: Int,
    val importedTabGroups: Int,
    val importedSeriesPresets: Int,
    val importedTags: Int,
    val importedReadingProgress: Int,
    val importedSiteRules: Int,
    val importedDirectories: Int = 0,
    val importedAdFilters: Int = 0,
    val directoriesNeedingReconnection: Int = 0,
    val settingsApplied: Boolean,
)

/**
 * Pure-Kotlin JSON serializer, validator, recursive-descent parser, and merge helper
 * for TrueSeekr Browser user data backup & restore.
 */
object BrowserDataBackupCodec {

    private val recognizedFormats = setOf(
        BrowserBackupSnapshot.CURRENT_FORMAT,
        BrowserBackupSnapshot.LEGACY_FORMAT,
        BrowserBackupSnapshot.ZIP_MANIFEST_FORMAT,
    )

    private val recognizedSectionKeys = setOf(
        "settings",
        "bookmarks",
        "history",
        "tabGroups",
        "tabs",
        "siteSettings",
        "customBlockRules",
        "seriesPresets",
        "mangaTags",
        "readingProgress",
        "directories",
        "adFilterLists",
    )

    fun encode(snapshot: BrowserBackupSnapshot): String {
        val sb = StringBuilder(4096)
        val writer = JsonWriter(sb)
        writer.beginObject()
        writer.keyString("format", snapshot.format.ifBlank { BrowserBackupSnapshot.CURRENT_FORMAT })
        writer.keyInt("version", snapshot.version.coerceAtLeast(1))
        writer.keyLong("exportedAtMs", snapshot.exportedAtMs)
        if (snapshot.appVersionName.isNotBlank()) {
            writer.keyString("appVersionName", snapshot.appVersionName)
        }
        if (snapshot.appVersionCode > 0) {
            writer.keyInt("appVersionCode", snapshot.appVersionCode)
        }
        snapshot.activeTabId?.let { writer.keyLong("activeTabId", it) }

        if (snapshot.settings != null) {
            writer.key("settings")
            writeSettings(writer, snapshot.settings)
        }

        writeAppDataArrays(writer, snapshot)
        writeDirectoriesArray(writer, snapshot.directories)
        writeAdFilterListsArray(writer, snapshot.adFilterLists)

        writer.endObject()
        return sb.toString()
    }

    internal fun writeAppDataArrays(writer: JsonWriter, snapshot: BrowserBackupSnapshot) {
        writer.key("bookmarks")
        writer.beginArray()
        snapshot.bookmarks.forEach { b ->
            writer.beginObject()
            writer.keyString("title", b.title)
            writer.keyString("url", b.url)
            writer.keyLong("createdAt", b.createdAt)
            writer.endObject()
        }
        writer.endArray()

        writer.key("history")
        writer.beginArray()
        snapshot.history.forEach { h ->
            writer.beginObject()
            writer.keyString("title", h.title)
            writer.keyString("url", h.url)
            writer.keyLong("visitedAt", h.visitedAt)
            writer.endObject()
        }
        writer.endArray()

        writer.key("tabGroups")
        writer.beginArray()
        snapshot.tabGroups.forEach { g ->
            writer.beginObject()
            writer.keyLong("id", g.id)
            writer.keyString("title", g.title)
            writer.keyBoolean("isExpanded", g.isExpanded)
            writer.keyInt("position", g.position)
            writer.keyLong("createdAt", g.createdAt)
            writer.endObject()
        }
        writer.endArray()

        writer.key("tabs")
        writer.beginArray()
        snapshot.tabs.forEach { t ->
            writer.beginObject()
            writer.keyLong("id", t.id)
            writer.keyString("url", t.url)
            writer.keyString("title", t.title)
            writer.keyBoolean("isDesktopMode", t.isDesktopMode)
            writer.keyInt("position", t.position)
            writer.keyLong("lastAccessedAt", t.lastAccessedAt)
            writer.keyNullableLong("groupId", t.groupId)
            writer.endObject()
        }
        writer.endArray()

        writer.key("siteSettings")
        writer.beginArray()
        snapshot.siteSettings.forEach { s ->
            writer.beginObject()
            writer.keyString("host", s.host)
            writer.keyBoolean("adBlockEnabled", s.adBlockEnabled)
            writer.keyLong("updatedAt", s.updatedAt)
            writer.endObject()
        }
        writer.endArray()

        writer.key("customBlockRules")
        writer.beginArray()
        snapshot.customBlockRules.forEach { r ->
            writer.beginObject()
            writer.keyString("siteHost", r.siteHost)
            writer.keyString("pattern", r.pattern)
            writer.keyBoolean("isHostRule", r.isHostRule)
            writer.keyLong("createdAt", r.createdAt)
            writer.endObject()
        }
        writer.endArray()

        writer.key("seriesPresets")
        writer.beginArray()
        snapshot.seriesPresets.forEach { p ->
            writer.beginObject()
            writer.keyString("seriesName", p.seriesName)
            writer.keyString("tags", p.tags)
            writer.keyString("genre", p.genre)
            writer.keyString("seriesGroup", p.seriesGroup)
            writer.keyString("languageIso", p.languageIso)
            writer.keyBoolean("rightToLeft", p.rightToLeft)
            writer.keyString("writer", p.writer)
            writer.keyLong("updatedAt", p.updatedAt)
            writer.endObject()
        }
        writer.endArray()

        writer.key("mangaTags")
        writer.beginArray()
        snapshot.mangaTags.forEach { tag ->
            writer.beginObject()
            writer.keyString("tag", tag.tag)
            writer.keyLong("lastUsedAt", tag.lastUsedAt)
            writer.endObject()
        }
        writer.endArray()

        writer.key("readingProgress")
        writer.beginArray()
        snapshot.readingProgress.forEach { rp ->
            writer.beginObject()
            writer.keyString("chapterKey", rp.chapterKey)
            writer.keyInt("lastPageIndex", rp.lastPageIndex)
            writer.keyInt("totalPages", rp.totalPages)
            writer.keyLong("updatedAt", rp.updatedAt)
            writer.endObject()
        }
        writer.endArray()
    }

    internal fun writeDirectoriesArray(writer: JsonWriter, directories: List<BackupDirectoryRecord>) {
        writer.key("directories")
        writer.beginArray()
        directories.forEach { d ->
            writer.beginObject()
            writer.keyString("id", d.id)
            writer.keyString("displayName", d.displayName)
            writer.keyString("treeUri", d.treeUri)
            writer.keyBoolean("isDefault", d.isDefault)
            d.defaultKindId?.let { writer.keyString("defaultKindId", it) }
            writer.keyString("providerAuthority", d.providerAuthority)
            writer.keyString("pathHint", d.pathHint)
            writer.keyInt("orderIndex", d.orderIndex)
            writer.keyBoolean("isLocked", d.isLocked)
            writer.endObject()
        }
        writer.endArray()
    }

    internal fun writeAdFilterListsArray(writer: JsonWriter, filterLists: List<BackupAdFilterRecord>) {
        writer.key("adFilterLists")
        writer.beginArray()
        filterLists.forEach { f ->
            writer.beginObject()
            writer.keyString("name", f.name)
            writer.keyString("url", f.url)
            writer.keyBoolean("isEnabled", f.isEnabled)
            writer.endObject()
        }
        writer.endArray()
    }

    internal fun writeSettings(writer: JsonWriter, s: BackupSettingsRecord) {
        val cleanMap = BackupSettingsRegistry.toBackupMap(s)
        writer.beginObject()
        cleanMap.forEach { (key, value) ->
            when (value) {
                is String -> writer.keyString(key, value)
                is Boolean -> writer.keyBoolean(key, value)
                is Int -> writer.keyInt(key, value)
                is Long -> writer.keyLong(key, value)
                is Number -> writer.keyLong(key, value.toLong())
            }
        }
        writer.endObject()
    }

    fun decode(raw: String): BackupParseResult {
        val cleaned = raw.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) {
            return BackupParseResult.Invalid(BackupInvalidReason.EMPTY_OR_MALFORMED_JSON)
        }

        val parsedRoot = try {
            JsonParser(cleaned).parseRootObject()
        } catch (_: IllegalArgumentException) {
            return BackupParseResult.Invalid(BackupInvalidReason.EMPTY_OR_MALFORMED_JSON)
        }

        val format = parsedRoot.stringOrNull("format")?.trim()
        val hasRecognizedFormat = format != null && format in recognizedFormats
        val hasAnySection = recognizedSectionKeys.any { it in parsedRoot.map }

        if (!hasRecognizedFormat && !hasAnySection) {
            return BackupParseResult.Invalid(BackupInvalidReason.UNRECOGNIZED_STRUCTURE)
        }
        if (format != null && format !in recognizedFormats) {
            return BackupParseResult.Invalid(BackupInvalidReason.UNRECOGNIZED_STRUCTURE)
        }

        val versionRaw = parsedRoot.map["version"]
        val version = when (versionRaw) {
            null -> BrowserBackupSnapshot.CURRENT_VERSION
            is Number -> {
                val asDouble = versionRaw.toDouble()
                val asInt = versionRaw.toInt()
                if (asDouble != asInt.toDouble() || asInt < 1) {
                    return BackupParseResult.Invalid(BackupInvalidReason.UNSUPPORTED_VERSION)
                }
                asInt
            }

            else -> return BackupParseResult.Invalid(BackupInvalidReason.UNSUPPORTED_VERSION)
        }
        if (version > BrowserBackupSnapshot.CURRENT_VERSION) {
            return BackupParseResult.Invalid(BackupInvalidReason.UNSUPPORTED_VERSION)
        }

        val exportedAtMs = parsedRoot.longOrDefault("exportedAtMs", 0L)
        val appVersionName = parsedRoot.stringOrNull("appVersionName").orEmpty()
        val appVersionCode = parsedRoot.intOrDefault("appVersionCode", 0)
        val activeTabId = parsedRoot.longOrNull("activeTabId")
        val settingsObj = parsedRoot.objectOrNull("settings")
        val settings = settingsObj?.let { parseSettings(it) }

        val bookmarks = parseBookmarks(parsedRoot)
        val history = parseHistory(parsedRoot)
        val tabGroups = parseTabGroups(parsedRoot)
        val validGroupIds = tabGroups.map { it.id }.toSet()
        val tabs = parseTabs(parsedRoot, validGroupIds)
        val siteSettings = parseSiteSettings(parsedRoot)
        val customBlockRules = parseCustomBlockRules(parsedRoot)
        val seriesPresets = parseSeriesPresets(parsedRoot)
        val mangaTags = parseMangaTags(parsedRoot)
        val readingProgress = parseReadingProgress(parsedRoot)
        val directories = parseDirectories(parsedRoot)
        val adFilterLists = parseAdFilterLists(parsedRoot)

        val compatibilityWarnings = buildList {
            if (version < BrowserBackupSnapshot.CURRENT_VERSION) {
                add("Backup schema v$version migrated safely to v${BrowserBackupSnapshot.CURRENT_VERSION} defaults.")
            }
            val rawLayout = settings?.customLayoutConfigEncoded
                ?: settingsObj?.stringOrNull("customLayoutConfig")
            if (!rawLayout.isNullOrBlank()) {
                val report = com.example.browser.BrowserCustomLayoutConfig.decodeWithReport(rawLayout)
                addAll(report.warnings)
            }
        }
        val normalizedSettings = settings?.let { rec ->
            if (rec.customLayoutConfigEncoded == null) {
                val legacyLayout = settingsObj?.stringOrNull("customLayoutConfig")
                if (!legacyLayout.isNullOrBlank()) {
                    rec.copy(customLayoutConfigEncoded = legacyLayout)
                } else {
                    rec
                }
            } else {
                rec
            }
        }

        return BackupParseResult.Success(
            BrowserBackupSnapshot(
                format = format ?: BrowserBackupSnapshot.CURRENT_FORMAT,
                version = version,
                exportedAtMs = exportedAtMs,
                appVersionName = appVersionName,
                appVersionCode = appVersionCode,
                activeTabId = activeTabId,
                settings = normalizedSettings,
                bookmarks = bookmarks,
                history = history,
                tabGroups = tabGroups,
                tabs = tabs,
                siteSettings = siteSettings,
                customBlockRules = customBlockRules,
                seriesPresets = seriesPresets,
                mangaTags = mangaTags,
                readingProgress = readingProgress,
                directories = directories,
                adFilterLists = adFilterLists,
                compatibilityWarnings = compatibilityWarnings,
            ),
        )
    }

    internal fun parseBookmarks(root: JsonObj): List<BackupBookmarkRecord> =
        root.arrayOfObjects("bookmarks").mapNotNull { obj ->
            val url = obj.stringOrNull("url")?.trim().orEmpty()
            if (!UrlUtils.isHttpOrHttps(url)) return@mapNotNull null
            val title = obj.stringOrNull("title")?.trim().orEmpty().ifBlank {
                UrlUtils.displayHostOrUrl(url)
            }
            BackupBookmarkRecord(
                title = title,
                url = url,
                createdAt = obj.longOrDefault("createdAt", System.currentTimeMillis()),
            )
        }.distinctBy { it.url }

    internal fun parseHistory(root: JsonObj): List<BackupHistoryRecord> =
        root.arrayOfObjects("history").mapNotNull { obj ->
            val url = obj.stringOrNull("url")?.trim().orEmpty()
            if (!UrlUtils.isHttpOrHttps(url)) return@mapNotNull null
            val title = obj.stringOrNull("title")?.trim().orEmpty().ifBlank {
                UrlUtils.displayHostOrUrl(url)
            }
            BackupHistoryRecord(
                title = title,
                url = url,
                visitedAt = obj.longOrDefault("visitedAt", System.currentTimeMillis()),
            )
        }.distinctBy { it.url to it.visitedAt }

    internal fun parseTabGroups(root: JsonObj): List<BackupTabGroupRecord> =
        root.arrayOfObjects("tabGroups").mapNotNull { obj ->
            val id = obj.longOrNull("id") ?: return@mapNotNull null
            val title = obj.stringOrNull("title")?.trim().orEmpty()
            if (title.isEmpty()) return@mapNotNull null
            BackupTabGroupRecord(
                id = id,
                title = title,
                isExpanded = obj.booleanOrDefault("isExpanded", true),
                position = obj.intOrDefault("position", 0),
                createdAt = obj.longOrDefault("createdAt", System.currentTimeMillis()),
            )
        }.distinctBy { it.id }

    internal fun parseTabs(root: JsonObj, validGroupIds: Set<Long>): List<BackupTabRecord> =
        root.arrayOfObjects("tabs").mapNotNull { obj ->
            val id = obj.longOrNull("id") ?: return@mapNotNull null
            val url = obj.stringOrNull("url")?.trim().orEmpty()
            if (url.isEmpty() || (!UrlUtils.isHomeUrl(url) && !UrlUtils.isHttpOrHttps(url))) {
                return@mapNotNull null
            }
            val title = obj.stringOrNull("title")?.trim().orEmpty()
            val groupId = obj.longOrNull("groupId")?.takeIf { it in validGroupIds }
            BackupTabRecord(
                id = id,
                url = url,
                title = title,
                isDesktopMode = obj.booleanOrDefault("isDesktopMode", false),
                position = obj.intOrDefault("position", 0),
                lastAccessedAt = obj.longOrDefault("lastAccessedAt", System.currentTimeMillis()),
                groupId = groupId,
            )
        }.distinctBy { it.id }

    internal fun parseSiteSettings(root: JsonObj): List<BackupSiteSettingRecord> =
        root.arrayOfObjects("siteSettings").mapNotNull { obj ->
            val host = obj.stringOrNull("host")?.trim()?.lowercase().orEmpty()
            val adBlock = obj.booleanOrNull("adBlockEnabled") ?: return@mapNotNull null
            if (host.isEmpty()) return@mapNotNull null
            BackupSiteSettingRecord(
                host = host,
                adBlockEnabled = adBlock,
                updatedAt = obj.longOrDefault("updatedAt", System.currentTimeMillis()),
            )
        }.distinctBy { it.host }

    internal fun parseCustomBlockRules(root: JsonObj): List<BackupCustomBlockRuleRecord> =
        root.arrayOfObjects("customBlockRules").mapNotNull { obj ->
            val siteHost = obj.stringOrNull("siteHost")?.trim()?.lowercase().orEmpty()
            val pattern = obj.stringOrNull("pattern")?.trim().orEmpty()
            val isHostRule = obj.booleanOrNull("isHostRule") ?: return@mapNotNull null
            if (siteHost.isEmpty() || pattern.isEmpty()) return@mapNotNull null
            BackupCustomBlockRuleRecord(
                siteHost = siteHost,
                pattern = pattern,
                isHostRule = isHostRule,
                createdAt = obj.longOrDefault("createdAt", System.currentTimeMillis()),
            )
        }.distinctBy { Triple(it.siteHost, it.pattern, it.isHostRule) }

    internal fun parseSeriesPresets(root: JsonObj): List<BackupSeriesPresetRecord> =
        root.arrayOfObjects("seriesPresets").mapNotNull { obj ->
            val seriesName = obj.stringOrNull("seriesName")?.trim().orEmpty()
            if (seriesName.isEmpty()) return@mapNotNull null
            BackupSeriesPresetRecord(
                seriesName = seriesName,
                tags = obj.stringOrNull("tags").orEmpty(),
                genre = obj.stringOrNull("genre").orEmpty(),
                seriesGroup = obj.stringOrNull("seriesGroup").orEmpty(),
                languageIso = obj.stringOrNull("languageIso")?.ifBlank { "th" } ?: "th",
                rightToLeft = obj.booleanOrDefault("rightToLeft", true),
                writer = obj.stringOrNull("writer").orEmpty(),
                updatedAt = obj.longOrDefault("updatedAt", System.currentTimeMillis()),
            )
        }.distinctBy { it.seriesName }

    internal fun parseMangaTags(root: JsonObj): List<BackupMangaTagRecord> =
        root.arrayOfObjects("mangaTags").mapNotNull { obj ->
            val tag = obj.stringOrNull("tag")?.trim().orEmpty()
            if (tag.isEmpty()) return@mapNotNull null
            BackupMangaTagRecord(
                tag = tag,
                lastUsedAt = obj.longOrDefault("lastUsedAt", System.currentTimeMillis()),
            )
        }.distinctBy { it.tag }

    internal fun parseReadingProgress(root: JsonObj): List<BackupReadingProgressRecord> =
        root.arrayOfObjects("readingProgress").mapNotNull { obj ->
            val key = obj.stringOrNull("chapterKey")?.trim().orEmpty()
            val totalPages = obj.intOrDefault("totalPages", 0)
            if (key.isEmpty() || totalPages <= 0) return@mapNotNull null
            val lastPage = obj.intOrDefault("lastPageIndex", 0).coerceIn(0, totalPages - 1)
            BackupReadingProgressRecord(
                chapterKey = key,
                lastPageIndex = lastPage,
                totalPages = totalPages,
                updatedAt = obj.longOrDefault("updatedAt", System.currentTimeMillis()),
            )
        }.distinctBy { it.chapterKey }

    internal fun parseDirectories(root: JsonObj): List<BackupDirectoryRecord> =
        root.arrayOfObjects("directories").mapIndexedNotNull { idx, obj ->
            val id = obj.stringOrNull("id")?.trim().orEmpty()
            val displayName = obj.stringOrNull("displayName")?.trim().orEmpty()
            val treeUri = obj.stringOrNull("treeUri")?.trim().orEmpty()
            if (id.isEmpty() || displayName.isEmpty()) return@mapIndexedNotNull null
            val isDefault = obj.booleanOrDefault("isDefault", false)
            val defaultKindId = obj.stringOrNull("defaultKindId")?.takeIf { it.isNotBlank() }
            val isLocked = obj.booleanOrDefault("isLocked", isDefault || !defaultKindId.isNullOrBlank())
            BackupDirectoryRecord(
                id = id,
                displayName = displayName,
                treeUri = treeUri,
                isDefault = isDefault,
                defaultKindId = defaultKindId,
                providerAuthority = obj.stringOrNull("providerAuthority")
                    ?.takeIf { it.isNotBlank() }
                    ?: LibraryDirectoryConfig.extractAuthorityFromUri(treeUri),
                pathHint = obj.stringOrNull("pathHint")
                    ?.takeIf { it.isNotBlank() }
                    ?: LibraryDirectoryConfig.extractPathHintFromUri(treeUri),
                orderIndex = obj.intOrDefault("orderIndex", idx),
                isLocked = isLocked,
            )
        }.distinctBy { it.id }.sortedBy { it.orderIndex }

    internal fun parseAdFilterLists(root: JsonObj): List<BackupAdFilterRecord> =
        root.arrayOfObjects("adFilterLists").mapNotNull { obj ->
            val url = obj.stringOrNull("url")?.trim().orEmpty()
            if (!UrlUtils.isHttpOrHttps(url)) return@mapNotNull null
            val name = obj.stringOrNull("name")?.trim().orEmpty().ifBlank { url }
            BackupAdFilterRecord(
                name = name,
                url = url,
                isEnabled = obj.booleanOrDefault("isEnabled", true),
            )
        }.distinctBy { it.url.trim().lowercase() }

    internal fun parseSettings(obj: JsonObj): BackupSettingsRecord =
        BackupSettingsRegistry.fromRawMap(obj.map)

    // ---- Pure-Kotlin Merge Helpers (preserving existing user data) ----

    fun mergeBookmarks(
        existing: List<BookmarkEntity>,
        imported: List<BackupBookmarkRecord>,
    ): List<BookmarkEntity> {
        val existingUrls = existing.map { it.url }.toSet()
        return imported
            .filter { it.url !in existingUrls }
            .map { rec ->
                BookmarkEntity(
                    title = rec.title,
                    url = rec.url,
                    createdAt = rec.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                )
            }
    }

    fun mergeHistory(
        existing: List<HistoryEntity>,
        imported: List<BackupHistoryRecord>,
    ): List<HistoryEntity> {
        val existingKeys = existing.map { it.url to it.visitedAt }.toSet()
        return imported
            .filter { (it.url to it.visitedAt) !in existingKeys }
            .map { rec ->
                HistoryEntity(
                    title = rec.title,
                    url = rec.url,
                    visitedAt = rec.visitedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                )
            }
    }

    fun mergeDirectories(
        existing: LibraryDirectoryConfig,
        imported: List<BackupDirectoryRecord>,
    ): LibraryDirectoryConfig {
        if (imported.isEmpty()) return existing
        val existingIds = existing.entries.map { it.id }.toMutableSet()
        val existingUris = existing.entries
            .map { LibraryDirectoryManager.normalizeUriKey(it.treeUri) }
            .filter { it.isNotEmpty() }
            .toMutableSet()
        val merged = existing.entries.toMutableList()
        imported.sortedBy { it.orderIndex }.forEach { rec ->
            val uriKey = LibraryDirectoryManager.normalizeUriKey(rec.treeUri)
            if (rec.id in existingIds) {
                // If existing default entry has empty URI, restore URI reference from backup without overwriting display name
                val idx = merged.indexOfFirst { it.id == rec.id }
                if (idx >= 0 && merged[idx].treeUri.isBlank() && rec.treeUri.isNotBlank() && uriKey !in existingUris) {
                    merged[idx] = merged[idx].copy(
                        treeUri = rec.treeUri,
                        providerAuthority = rec.providerAuthority,
                        pathHint = rec.pathHint,
                    )
                    existingUris.add(uriKey)
                }
            } else if (uriKey.isEmpty() || uriKey !in existingUris) {
                merged.add(rec.toEntry())
                existingIds.add(rec.id)
                if (uriKey.isNotEmpty()) existingUris.add(uriKey)
            }
        }
        return LibraryDirectoryConfig(entries = merged, initialized = true)
    }

    fun restoreDirectories(imported: List<BackupDirectoryRecord>): LibraryDirectoryConfig {
        if (imported.isEmpty()) return LibraryDirectoryConfig()
        val entries = imported.sortedBy { it.orderIndex }.map { it.toEntry() }.distinctBy { it.id }
        return LibraryDirectoryConfig(entries = entries, initialized = true)
    }

    fun mergeSiteSettings(
        existing: List<SiteSettingEntity>,
        imported: List<BackupSiteSettingRecord>,
    ): List<SiteSettingEntity> {
        val existingHosts = existing.map { it.host }.toSet()
        return imported
            .filter { it.host !in existingHosts }
            .map { SiteSettingEntity(it.host, it.adBlockEnabled, it.updatedAt) }
    }

    fun mergeCustomBlockRules(
        existing: List<CustomBlockRuleEntity>,
        imported: List<BackupCustomBlockRuleRecord>,
    ): List<CustomBlockRuleEntity> {
        val existingKeys = existing.map { Triple(it.siteHost, it.pattern, it.isHostRule) }.toSet()
        return imported
            .filter { Triple(it.siteHost, it.pattern, it.isHostRule) !in existingKeys }
            .map {
                CustomBlockRuleEntity(
                    siteHost = it.siteHost,
                    pattern = it.pattern,
                    isHostRule = it.isHostRule,
                    createdAt = it.createdAt.takeIf { ts -> ts > 0L } ?: System.currentTimeMillis(),
                )
            }
    }

    fun mergeSeriesPresets(
        existing: List<SeriesPresetEntity>,
        imported: List<BackupSeriesPresetRecord>,
    ): List<SeriesPresetEntity> {
        val existingNames = existing.map { it.seriesName }.toSet()
        return imported
            .filter { it.seriesName !in existingNames }
            .map {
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
    }

    fun mergeMangaTags(
        existing: List<MangaTagEntity>,
        imported: List<BackupMangaTagRecord>,
    ): List<MangaTagEntity> {
        val existingTags = existing.map { it.tag }.toSet()
        return imported
            .filter { it.tag !in existingTags }
            .map { MangaTagEntity(tag = it.tag, lastUsedAt = it.lastUsedAt) }
    }

    fun mergeReadingProgress(
        existing: List<ReadingProgressEntity>,
        imported: List<BackupReadingProgressRecord>,
    ): List<ReadingProgressEntity> {
        val existingKeys = existing.map { it.chapterKey }.toSet()
        return imported
            .filter { it.chapterKey !in existingKeys }
            .map {
                ReadingProgressEntity(
                    chapterKey = it.chapterKey,
                    lastPageIndex = it.lastPageIndex,
                    totalPages = it.totalPages,
                    updatedAt = it.updatedAt,
                )
            }
    }

    fun mergeTabWorkspace(
        existing: TabWorkspaceState,
        importedTabs: List<BackupTabRecord>,
        importedGroups: List<BackupTabGroupRecord>,
    ): TabWorkspaceState {
        if (importedTabs.isEmpty()) {
            return TabGroupManager.normalize(existing.tabs, existing.groups)
        }
        val existingTabIds = existing.tabs.map { it.id }.toMutableSet()
        val existingGroupIds = existing.groups.map { it.id }.toMutableSet()
        var nextIdSeed = ((existingTabIds + existingGroupIds).maxOrNull() ?: 0L) + 1L

        val groupIdMap = mutableMapOf<Long, Long>()
        val mappedGroups = importedGroups.map { g ->
            val newId = if (g.id !in existingGroupIds) {
                existingGroupIds.add(g.id)
                g.id
            } else {
                while (nextIdSeed in existingGroupIds || nextIdSeed in existingTabIds) nextIdSeed++
                val allocated = nextIdSeed++
                existingGroupIds.add(allocated)
                allocated
            }
            groupIdMap[g.id] = newId
            TabGroupEntity(
                id = newId,
                title = g.title,
                isExpanded = g.isExpanded,
                position = existing.tabs.size + g.position,
                createdAt = g.createdAt,
            )
        }

        val basePos = (existing.tabs.maxOfOrNull { it.position } ?: -1) + 1
        val mappedTabs = importedTabs.sortedBy { it.position }.mapIndexed { index, t ->
            val newTabId = if (t.id !in existingTabIds) {
                existingTabIds.add(t.id)
                t.id
            } else {
                while (nextIdSeed in existingTabIds || nextIdSeed in existingGroupIds) nextIdSeed++
                val allocated = nextIdSeed++
                existingTabIds.add(allocated)
                allocated
            }
            TabEntity(
                id = newTabId,
                url = t.url,
                title = t.title,
                isDesktopMode = t.isDesktopMode,
                position = basePos + index,
                lastAccessedAt = t.lastAccessedAt,
                savedStateBlob = null,
                groupId = t.groupId?.let { groupIdMap[it] },
            )
        }

        return TabGroupManager.normalize(
            tabs = existing.tabs + mappedTabs,
            groups = existing.groups + mappedGroups,
        )
    }

    // ---- Pure-Kotlin JSON Writer & Recursive-Descent Parser ----

    private enum class ContainerKind {
        OBJECT,
        ARRAY,
    }

    internal class JsonWriter(private val sb: StringBuilder) {
        private var indent = 0
        private val kindStack = ArrayDeque<ContainerKind>()
        private val firstItemStack = ArrayDeque<Boolean>()

        fun beginObject() {
            prepareArrayItemIfNeeded()
            sb.append('{')
            indent += 2
            kindStack.addLast(ContainerKind.OBJECT)
            firstItemStack.addLast(true)
        }

        fun endObject() {
            kindStack.removeLast()
            val empty = firstItemStack.removeLast()
            indent -= 2
            if (!empty) {
                sb.append('\n').append(" ".repeat(indent))
            }
            sb.append('}')
        }

        fun beginArray() {
            prepareArrayItemIfNeeded()
            sb.append('[')
            indent += 2
            kindStack.addLast(ContainerKind.ARRAY)
            firstItemStack.addLast(true)
        }

        fun endArray() {
            kindStack.removeLast()
            val empty = firstItemStack.removeLast()
            indent -= 2
            if (!empty) {
                sb.append('\n').append(" ".repeat(indent))
            }
            sb.append(']')
        }

        fun key(name: String) {
            val isFirst = firstItemStack.last()
            if (!isFirst) {
                sb.append(',')
            } else {
                firstItemStack[firstItemStack.lastIndex] = false
            }
            sb.append('\n').append(" ".repeat(indent))
            appendEscapedString(name)
            sb.append(": ")
        }

        fun keyString(name: String, value: String) {
            key(name)
            appendEscapedString(value)
        }

        fun keyInt(name: String, value: Int) {
            key(name)
            sb.append(value)
        }

        fun keyLong(name: String, value: Long) {
            key(name)
            sb.append(value)
        }

        fun keyBoolean(name: String, value: Boolean) {
            key(name)
            sb.append(if (value) "true" else "false")
        }

        fun keyNullableLong(name: String, value: Long?) {
            key(name)
            if (value == null) sb.append("null") else sb.append(value)
        }

        private fun prepareArrayItemIfNeeded() {
            if (kindStack.lastOrNull() == ContainerKind.ARRAY) {
                val isFirst = firstItemStack.last()
                if (!isFirst) {
                    sb.append(',')
                } else {
                    firstItemStack[firstItemStack.lastIndex] = false
                }
                sb.append('\n').append(" ".repeat(indent))
            }
        }

        private fun appendEscapedString(value: String) {
            sb.append('"')
            value.forEach { ch ->
                when (ch) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> if (ch.code < 0x20) {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
            sb.append('"')
        }
    }

    internal class JsonObj(val map: Map<String, Any?>) {
        fun stringOrNull(key: String): String? = map[key] as? String
        fun booleanOrNull(key: String): Boolean? = map[key] as? Boolean
        fun booleanOrDefault(key: String, default: Boolean): Boolean =
            (map[key] as? Boolean) ?: default

        fun longOrNull(key: String): Long? = (map[key] as? Number)?.toLong()
        fun longOrDefault(key: String, default: Long): Long =
            (map[key] as? Number)?.toLong() ?: default

        fun intOrNull(key: String): Int? = (map[key] as? Number)?.toInt()
        fun intOrDefault(key: String, default: Int): Int =
            (map[key] as? Number)?.toInt() ?: default

        fun objectOrNull(key: String): JsonObj? {
            @Suppress("UNCHECKED_CAST")
            val raw = map[key] as? Map<String, Any?> ?: return null
            return JsonObj(raw)
        }

        fun arrayOfObjects(key: String): List<JsonObj> {
            val rawList = map[key] as? List<*> ?: return emptyList()
            return rawList.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val m = item as? Map<String, Any?> ?: return@mapNotNull null
                JsonObj(m)
            }
        }
    }

    internal class JsonParser(private val src: String) {
        private var pos = 0

        fun parseRootObject(): JsonObj {
            skipWhitespace()
            if (peek() != '{') throw IllegalArgumentException("Expected '{'")
            val obj = parseObject()
            skipWhitespace()
            if (pos != src.length) throw IllegalArgumentException("Trailing content")
            return JsonObj(obj)
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected EOF")
            return when (val ch = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected char: $ch")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val result = LinkedHashMap<String, Any?>()
            if (peek() == '}') {
                pos++
                return result
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') throw IllegalArgumentException("Expected object key")
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                result[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return result
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}'")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            skipWhitespace()
            val list = mutableListOf<Any?>()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']'")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Bad unicode")
                                val hex = src.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw IllegalArgumentException("Bad unicode hex")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Invalid escape: $esc")
                        }
                    }
                    else -> {
                        if (ch.code < 0x20) throw IllegalArgumentException("Unescaped control char")
                        sb.append(ch)
                    }
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseBoolean(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4
                true
            } else if (src.startsWith("false", pos)) {
                pos += 5
                false
            } else {
                throw IllegalArgumentException("Invalid boolean")
            }
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) {
                pos += 4
                return null
            }
            throw IllegalArgumentException("Invalid null")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            if (pos >= src.length || src[pos] !in '0'..'9') {
                throw IllegalArgumentException("Invalid number")
            }
            if (src[pos] == '0') {
                pos++
            } else {
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                if (pos >= src.length || src[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Invalid fraction")
                }
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                if (pos >= src.length || src[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Invalid exponent")
                }
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) {
                token.toDoubleOrNull() ?: throw IllegalArgumentException("Invalid double")
            } else {
                token.toLongOrNull() ?: token.toDoubleOrNull()
                    ?: throw IllegalArgumentException("Invalid integer")
            }
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun peek(): Char = if (pos < src.length) src[pos] else '\u0000'

        private fun expect(c: Char) {
            if (pos >= src.length || src[pos] != c) {
                throw IllegalArgumentException("Expected '$c'")
            }
            pos++
        }
    }
}
