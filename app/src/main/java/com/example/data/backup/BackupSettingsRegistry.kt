package com.example.data.backup

import com.example.browser.BarHeightRegistry
import com.example.browser.BrowserBarDesignConfig
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.MenuAnimationSpeed
import com.example.browser.MenuStyle
import com.example.browser.NavigationProfileId
import com.example.browser.NavigationProfilesConfig
import com.example.browser.ProcessWidgetDisplayMode
import com.example.browser.SearchEngine
import com.example.data.prefs.BrowserSettingsState
import com.example.manga.LibraryDirectoryConfig

/**
 * Security guard enforcing the strict non-export / non-import allowlist rule:
 * passwords, auth tokens, cookies, API keys, private keys, TOTP secrets, and
 * recovery secrets MUST NEVER be serialized into or restored from backup archives.
 */
object SensitiveBackupGuard {
    private val forbiddenKeyPatterns = listOf(
        "password",
        "passcode",
        "passwd",
        "token",
        "cookie",
        "secret",
        "credential",
        "private_key",
        "privatekey",
        "api_key",
        "apikey",
        "totp",
        "recovery",
        "session_id",
        "sessionid",
        "auth_",
    )

    fun isSensitiveKey(key: String): Boolean {
        val normalized = key.trim().lowercase()
        if (normalized.isEmpty()) return false
        return forbiddenKeyPatterns.any { pattern -> normalized.contains(pattern) }
    }

    fun stripSensitiveEntries(raw: Map<String, Any?>): Map<String, Any?> {
        if (raw.isEmpty()) return emptyMap()
        val filtered = LinkedHashMap<String, Any?>()
        raw.forEach { (key, value) ->
            if (!isSensitiveKey(key)) {
                filtered[key] = value
            }
        }
        return filtered
    }
}

/**
 * Descriptor for a single persistent setting that participates in Export/Import.
 *
 * PERMANENT GLOBAL RULE:
 * Every new persistent key added to BrowserPreferences / BrowserSettingsState
 * MUST either be registered here or explicitly added to APP_DATA_COVERED_PREF_KEYS
 * (for runtime entity pointers like `active_tab_id` stored in `data/app-data.json`).
 */
data class BackupSettingDescriptor(
    val backupKey: String,
    val prefKeyName: String,
    val extract: (BrowserSettingsState) -> Any,
    val apply: (BrowserSettingsState, Any?) -> BrowserSettingsState,
)

/**
 * Single centralized registry of all persistent application settings for Backup/Restore.
 * Both JSON and ZIP codecs serialize/deserialize via this registry so new settings
 * (including any future Bar added to BarHeightRegistry) automatically join Export/Import.
 */
object BackupSettingsRegistry {

    // These keys are intentionally device-local and are not serialized into workspace.json.
    // active_tab_id points to a runtime entity stored in app-data.json; workspace_folder_uri
    // is the SAF locator of the Workspace itself and must not recursively back itself up.
    val APP_DATA_COVERED_PREF_KEYS: Set<String> = setOf(
        "active_tab_id",
        "workspace_folder_uri",
    )

    private val STATIC_RECORD_BACKUP_KEYS: Set<String> = setOf(
        "homepageUrl",
        "searchEngineId",
        "globalAdBlockEnabled",
        "popupBlockerEnabled",
        "darkThemeEnabled",
        "mangaLibraryUri",
        "converterOutputUri",
        "excluderMangaUri",
        "initialSetupCompleted",
        "deleteAfterConvertedEnabled",
        "refixDeleteSucceededSources",
        "libraryDirectoriesConfigEncoded",
        "selectedLibraryDirectoryId",
        "menuStyleId",
        "menuAnimationEnabled",
        "menuAnimationSpeedId",
        "customLayoutConfigEncoded",
        "barDesignConfigEncoded",
        "libraryGridView",
        "confirmBeforeExitingGroup",
        "processCenterEnabled",
        "processCenterShowCapsuleWhenIdle",
        "processCenterGlassStyle",
        "processCenterCompactRows",
        "processCenterAutoCollapseOnComplete",
        "processCenterShowCompletedInCapsule",
        "processCenterAnimationsEnabled",
        "processCenterLogRetentionDays",
        "smartNavHapticsEnabled",
        "smartNavShowHoldIndicator",
        "activeNavProfileId",
        "navProfilesConfigEncoded",
        "processWidgetDisplayModeId",
        "enhancerConfigJson",
        "enhancerModelsMetadataJson",
        "schedulerPolicyJson",
        "schedulerNotificationsEnabled",
        "schedulerIncludeHistoryInBackup",
        "adBlockProtectionMode",
        "filterUpdateFrequency",
        "adBlockCosmeticFiltering",
        "adBlockTrackingProtection",
        "adBlockRedirectBlocking",
        "adBlockExternalAppBlocking",
        "mediaAutoDetectEnabled",
        "mediaBackgroundPlaybackEnabled",
        "mediaMiniControlsEnabled",
        "refixScanLimitsEncoded",
        "duplicateAutoSelectConfigEncoded",
    )

    private val barHeightDescriptors: List<BackupSettingDescriptor> =
        BarHeightRegistry.specs.map { spec ->
            BackupSettingDescriptor(
                backupKey = spec.backupKey,
                prefKeyName = spec.prefKeyName,
                extract = { state -> state.barHeightFor(spec.block) },
                apply = { state, raw ->
                    val num = asIntOrNull(raw) ?: return@BackupSettingDescriptor state
                    val clamped = spec.clamp(num)
                    val nextDesign = state.barDesignConfig.withHeight(spec.block, clamped)
                    state.copy(
                        barDesignConfig = nextDesign,
                        barHeights = nextDesign.barHeights,
                    )
                },
            )
        }

    val descriptors: List<BackupSettingDescriptor> = listOf(
        BackupSettingDescriptor(
            backupKey = "homepageUrl",
            prefKeyName = "homepage_url",
            extract = { it.homepageUrl },
            apply = { state, raw ->
                val v = (raw as? String)?.trim() ?: return@BackupSettingDescriptor state
                state.copy(homepageUrl = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "searchEngineId",
            prefKeyName = "search_engine",
            extract = { it.searchEngine.id },
            apply = { state, raw ->
                val id = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(searchEngine = SearchEngine.fromId(id))
            },
        ),
        BackupSettingDescriptor(
            backupKey = "globalAdBlockEnabled",
            prefKeyName = "global_adblock_enabled",
            extract = { it.globalAdBlockEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(globalAdBlockEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "popupBlockerEnabled",
            prefKeyName = "popup_blocker_enabled",
            extract = { it.popupBlockerEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(popupBlockerEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "darkThemeEnabled",
            prefKeyName = "dark_theme_enabled",
            extract = { it.darkThemeEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(darkThemeEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "mangaLibraryUri",
            prefKeyName = "manga_library_uri",
            extract = { it.mangaLibraryUri },
            apply = { state, raw ->
                val v = (raw as? String)?.trim() ?: return@BackupSettingDescriptor state
                state.copy(mangaLibraryUri = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "converterOutputUri",
            prefKeyName = "converter_output_uri",
            extract = { it.converterOutputUri },
            apply = { state, raw ->
                val v = (raw as? String)?.trim() ?: return@BackupSettingDescriptor state
                state.copy(converterOutputUri = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "excluderMangaUri",
            prefKeyName = "excluder_manga_uri",
            extract = { it.excluderMangaUri },
            apply = { state, raw ->
                val v = (raw as? String)?.trim() ?: return@BackupSettingDescriptor state
                state.copy(excluderMangaUri = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "initialSetupCompleted",
            prefKeyName = "initial_setup_completed",
            extract = { it.initialSetupCompleted },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(initialSetupCompleted = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "deleteAfterConvertedEnabled",
            prefKeyName = "delete_after_converted_enabled",
            extract = { it.deleteAfterConvertedEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(deleteAfterConvertedEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "refixDeleteSucceededSources",
            prefKeyName = "refix_delete_succeeded_sources",
            extract = { it.refixDeleteSucceededSources },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(refixDeleteSucceededSources = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "libraryDirectoriesConfigEncoded",
            prefKeyName = "library_directories_config",
            extract = { it.libraryDirectoriesConfig.encode() },
            apply = { state, raw ->
                val encoded = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(libraryDirectoriesConfig = LibraryDirectoryConfig.decode(encoded))
            },
        ),
        BackupSettingDescriptor(
            backupKey = "selectedLibraryDirectoryId",
            prefKeyName = "selected_library_directory_id",
            extract = { it.selectedLibraryDirectoryId },
            apply = { state, raw ->
                val v = (raw as? String)?.trim() ?: return@BackupSettingDescriptor state
                state.copy(selectedLibraryDirectoryId = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "menuStyleId",
            prefKeyName = "menu_style",
            extract = { it.menuStyle.id },
            apply = { state, raw ->
                val id = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(menuStyle = MenuStyle.fromId(id))
            },
        ),
        BackupSettingDescriptor(
            backupKey = "menuAnimationEnabled",
            prefKeyName = "menu_animation_enabled",
            extract = { it.menuAnimationEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(menuAnimationEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "menuAnimationSpeedId",
            prefKeyName = "menu_animation_speed",
            extract = { it.menuAnimationSpeed.id },
            apply = { state, raw ->
                val id = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(menuAnimationSpeed = MenuAnimationSpeed.fromId(id))
            },
        ),
        BackupSettingDescriptor(
            backupKey = "customLayoutConfigEncoded",
            prefKeyName = "custom_layout_config",
            extract = { it.customLayoutConfig.encode() },
            apply = { state, raw ->
                val encoded = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(customLayoutConfig = BrowserCustomLayoutConfig.decode(encoded))
            },
        ),
        BackupSettingDescriptor(
            backupKey = "barDesignConfigEncoded",
            prefKeyName = "bar_design_config",
            extract = { it.barDesignConfig.encode() },
            apply = { state, raw ->
                val encoded = raw as? String ?: return@BackupSettingDescriptor state
                val decoded = BrowserBarDesignConfig.decode(encoded)
                state.copy(
                    barDesignConfig = decoded,
                    barHeights = decoded.barHeights,
                )
            },
        ),
        BackupSettingDescriptor(
            backupKey = "libraryGridView",
            prefKeyName = "library_grid_view",
            extract = { it.libraryGridView },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(libraryGridView = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "confirmBeforeExitingGroup",
            prefKeyName = "confirm_before_exiting_group",
            extract = { it.confirmBeforeExitingGroup },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(confirmBeforeExitingGroup = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "processCenterEnabled",
            prefKeyName = "process_center_enabled",
            extract = { it.processCenterEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(processCenterEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "processCenterShowCapsuleWhenIdle",
            prefKeyName = "process_center_show_capsule_when_idle",
            extract = { it.processCenterShowCapsuleWhenIdle },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(processCenterShowCapsuleWhenIdle = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "processCenterGlassStyle",
            prefKeyName = "process_center_glass_style",
            extract = { it.processCenterGlassStyle },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(processCenterGlassStyle = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "processCenterCompactRows",
            prefKeyName = "process_center_compact_rows",
            extract = { it.processCenterCompactRows },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(processCenterCompactRows = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "processCenterAutoCollapseOnComplete",
            prefKeyName = "process_center_auto_collapse_on_complete",
            extract = { it.processCenterAutoCollapseOnComplete },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(processCenterAutoCollapseOnComplete = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "processCenterShowCompletedInCapsule",
            prefKeyName = "process_center_show_completed_in_capsule",
            extract = { it.processCenterShowCompletedInCapsule },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(processCenterShowCompletedInCapsule = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "processCenterAnimationsEnabled",
            prefKeyName = "process_center_animations_enabled",
            extract = { it.processCenterAnimationsEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(processCenterAnimationsEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "processCenterLogRetentionDays",
            prefKeyName = "process_center_log_retention_days",
            extract = { it.processCenterLogRetentionDays },
            apply = { state, raw ->
                val v = asIntOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(processCenterLogRetentionDays = v.coerceIn(7, 365))
            },
        ),
        BackupSettingDescriptor(
            backupKey = "smartNavHapticsEnabled",
            prefKeyName = "smart_nav_haptics_enabled",
            extract = { it.smartNavHapticsEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(smartNavHapticsEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "smartNavShowHoldIndicator",
            prefKeyName = "smart_nav_show_hold_indicator",
            extract = { it.smartNavShowHoldIndicator },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(smartNavShowHoldIndicator = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "activeNavProfileId",
            prefKeyName = "active_nav_profile_id",
            extract = { it.activeNavProfileId.id },
            apply = { state, raw ->
                val id = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(activeNavProfileId = NavigationProfileId.fromId(id))
            },
        ),
        BackupSettingDescriptor(
            backupKey = "navProfilesConfigEncoded",
            prefKeyName = "nav_profiles_config",
            extract = { it.navProfilesConfig.encode() },
            apply = { state, raw ->
                val encoded = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(navProfilesConfig = NavigationProfilesConfig.decode(encoded))
            },
        ),
        BackupSettingDescriptor(
            backupKey = "processWidgetDisplayModeId",
            prefKeyName = "process_widget_display_mode",
            extract = { it.processWidgetDisplayMode.id },
            apply = { state, raw ->
                val id = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(processWidgetDisplayMode = ProcessWidgetDisplayMode.fromId(id))
            },
        ),
        BackupSettingDescriptor(
            backupKey = "enhancerConfigJson",
            prefKeyName = "enhancer_config_json",
            extract = { it.enhancerConfigJson },
            apply = { state, raw ->
                val v = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(enhancerConfigJson = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "enhancerModelsMetadataJson",
            prefKeyName = "enhancer_models_metadata_json",
            extract = { it.enhancerModelsMetadataJson },
            apply = { state, raw ->
                val v = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(enhancerModelsMetadataJson = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "schedulerPolicyJson",
            prefKeyName = "scheduler_policy_json",
            extract = { it.schedulerPolicyJson },
            apply = { state, raw ->
                val v = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(schedulerPolicyJson = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "schedulerNotificationsEnabled",
            prefKeyName = "scheduler_notifications_enabled",
            extract = { it.schedulerNotificationsEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(schedulerNotificationsEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "schedulerIncludeHistoryInBackup",
            prefKeyName = "scheduler_include_history_in_backup",
            extract = { it.schedulerIncludeHistoryInBackup },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(schedulerIncludeHistoryInBackup = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "adBlockProtectionMode",
            prefKeyName = "adblock_protection_mode",
            extract = { it.adBlockProtectionMode },
            apply = { state, raw ->
                val v = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(adBlockProtectionMode = com.example.browser.AdBlockProtectionMode.fromId(v).id)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "filterUpdateFrequency",
            prefKeyName = "adblock_filter_update_frequency",
            extract = { it.filterUpdateFrequency },
            apply = { state, raw ->
                val v = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(filterUpdateFrequency = com.example.browser.FilterUpdateFrequency.fromId(v).id)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "adBlockCosmeticFiltering",
            prefKeyName = "adblock_cosmetic_filtering",
            extract = { it.adBlockCosmeticFiltering },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(adBlockCosmeticFiltering = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "adBlockTrackingProtection",
            prefKeyName = "adblock_tracking_protection",
            extract = { it.adBlockTrackingProtection },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(adBlockTrackingProtection = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "adBlockRedirectBlocking",
            prefKeyName = "adblock_redirect_blocking",
            extract = { it.adBlockRedirectBlocking },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(adBlockRedirectBlocking = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "adBlockExternalAppBlocking",
            prefKeyName = "adblock_external_app_blocking",
            extract = { it.adBlockExternalAppBlocking },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(adBlockExternalAppBlocking = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "mediaAutoDetectEnabled",
            prefKeyName = "media_auto_detect",
            extract = { it.mediaAutoDetectEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(mediaAutoDetectEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "mediaBackgroundPlaybackEnabled",
            prefKeyName = "media_background_play",
            extract = { it.mediaBackgroundPlaybackEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(mediaBackgroundPlaybackEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "mediaMiniControlsEnabled",
            prefKeyName = "media_mini_controls",
            extract = { it.mediaMiniControlsEnabled },
            apply = { state, raw ->
                val v = asBooleanOrNull(raw) ?: return@BackupSettingDescriptor state
                state.copy(mediaMiniControlsEnabled = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "refixScanLimitsEncoded",
            prefKeyName = "refix_scan_limits",
            extract = { it.refixScanLimitsEncoded },
            apply = { state, raw ->
                val v = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(refixScanLimitsEncoded = v)
            },
        ),
        BackupSettingDescriptor(
            backupKey = "duplicateAutoSelectConfigEncoded",
            prefKeyName = "duplicate_auto_select_config",
            extract = { it.duplicateAutoSelectConfigEncoded },
            apply = { state, raw ->
                val v = raw as? String ?: return@BackupSettingDescriptor state
                state.copy(duplicateAutoSelectConfigEncoded = v)
            },
        ),
    ) + barHeightDescriptors

    fun registeredPrefKeyNames(): Set<String> = descriptors.map { it.prefKeyName }.toSet()

    fun registeredBackupKeys(): Set<String> = descriptors.map { it.backupKey }.toSet()

    /**
     * Returns any DataStore preference keys declared in BrowserPreferences that are not
     * covered by this registry (or APP_DATA_COVERED_PREF_KEYS). Unit tests assert this is empty.
     */
    fun findUncoveredPrefKeys(declaredPrefKeys: Set<String>): Set<String> {
        val covered = registeredPrefKeyNames() + APP_DATA_COVERED_PREF_KEYS
        return declaredPrefKeys - covered
    }

    fun toBackupMap(state: BrowserSettingsState): Map<String, Any?> {
        val raw = LinkedHashMap<String, Any?>(descriptors.size)
        descriptors.forEach { descriptor ->
            raw[descriptor.backupKey] = descriptor.extract(state)
        }
        return SensitiveBackupGuard.stripSensitiveEntries(raw)
    }

    fun toBackupMap(record: BackupSettingsRecord): Map<String, Any?> {
        val raw = LinkedHashMap<String, Any?>()
        record.homepageUrl?.let { raw["homepageUrl"] = it }
        record.searchEngineId?.let { raw["searchEngineId"] = it }
        record.globalAdBlockEnabled?.let { raw["globalAdBlockEnabled"] = it }
        record.popupBlockerEnabled?.let { raw["popupBlockerEnabled"] = it }
        record.darkThemeEnabled?.let { raw["darkThemeEnabled"] = it }
        record.mangaLibraryUri?.let { raw["mangaLibraryUri"] = it }
        record.converterOutputUri?.let { raw["converterOutputUri"] = it }
        record.excluderMangaUri?.let { raw["excluderMangaUri"] = it }
        record.initialSetupCompleted?.let { raw["initialSetupCompleted"] = it }
        record.deleteAfterConvertedEnabled?.let { raw["deleteAfterConvertedEnabled"] = it }
        record.refixDeleteSucceededSources?.let { raw["refixDeleteSucceededSources"] = it }
        record.libraryDirectoriesConfigEncoded?.let { raw["libraryDirectoriesConfigEncoded"] = it }
        record.selectedLibraryDirectoryId?.let { raw["selectedLibraryDirectoryId"] = it }
        record.menuStyleId?.let { raw["menuStyleId"] = it }
        record.menuAnimationEnabled?.let { raw["menuAnimationEnabled"] = it }
        record.menuAnimationSpeedId?.let { raw["menuAnimationSpeedId"] = it }
        record.customLayoutConfigEncoded?.let { raw["customLayoutConfigEncoded"] = it }
        record.barDesignConfigEncoded?.let { raw["barDesignConfigEncoded"] = it }
        record.libraryGridView?.let { raw["libraryGridView"] = it }
        record.confirmBeforeExitingGroup?.let { raw["confirmBeforeExitingGroup"] = it }
        record.processCenterEnabled?.let { raw["processCenterEnabled"] = it }
        record.processCenterShowCapsuleWhenIdle?.let { raw["processCenterShowCapsuleWhenIdle"] = it }
        record.processCenterGlassStyle?.let { raw["processCenterGlassStyle"] = it }
        record.processCenterCompactRows?.let { raw["processCenterCompactRows"] = it }
        record.processCenterAutoCollapseOnComplete?.let { raw["processCenterAutoCollapseOnComplete"] = it }
        record.processCenterShowCompletedInCapsule?.let { raw["processCenterShowCompletedInCapsule"] = it }
        record.processCenterAnimationsEnabled?.let { raw["processCenterAnimationsEnabled"] = it }
        record.processCenterLogRetentionDays?.let { raw["processCenterLogRetentionDays"] = it.coerceIn(7, 365) }
        record.smartNavHapticsEnabled?.let { raw["smartNavHapticsEnabled"] = it }
        record.smartNavShowHoldIndicator?.let { raw["smartNavShowHoldIndicator"] = it }
        record.activeNavProfileId?.let { raw["activeNavProfileId"] = it }
        record.navProfilesConfigEncoded?.let { raw["navProfilesConfigEncoded"] = it }
        record.processWidgetDisplayModeId?.let { raw["processWidgetDisplayModeId"] = it }
        record.enhancerConfigJson?.let { raw["enhancerConfigJson"] = it }
        record.enhancerModelsMetadataJson?.let { raw["enhancerModelsMetadataJson"] = it }
        record.schedulerPolicyJson?.let { raw["schedulerPolicyJson"] = it }
        record.schedulerNotificationsEnabled?.let { raw["schedulerNotificationsEnabled"] = it }
        record.schedulerIncludeHistoryInBackup?.let { raw["schedulerIncludeHistoryInBackup"] = it }
        record.adBlockProtectionMode?.let { raw["adBlockProtectionMode"] = it }
        record.filterUpdateFrequency?.let { raw["filterUpdateFrequency"] = it }
        record.adBlockCosmeticFiltering?.let { raw["adBlockCosmeticFiltering"] = it }
        record.adBlockTrackingProtection?.let { raw["adBlockTrackingProtection"] = it }
        record.adBlockRedirectBlocking?.let { raw["adBlockRedirectBlocking"] = it }
        record.adBlockExternalAppBlocking?.let { raw["adBlockExternalAppBlocking"] = it }
        record.mediaAutoDetectEnabled?.let { raw["mediaAutoDetectEnabled"] = it }
        record.mediaBackgroundPlaybackEnabled?.let { raw["mediaBackgroundPlaybackEnabled"] = it }
        record.mediaMiniControlsEnabled?.let { raw["mediaMiniControlsEnabled"] = it }
        record.refixScanLimitsEncoded?.let { raw["refixScanLimitsEncoded"] = it }
        record.duplicateAutoSelectConfigEncoded?.let { raw["duplicateAutoSelectConfigEncoded"] = it }
        record.extraValues.forEach { (k, v) ->
            if (k !in raw && v != null) {
                val barSpec = BarHeightRegistry.specs.firstOrNull { it.backupKey == k }
                if (barSpec != null) {
                    asIntOrNull(v)?.let { raw[k] = barSpec.clamp(it) }
                } else {
                    raw[k] = v
                }
            }
        }
        return SensitiveBackupGuard.stripSensitiveEntries(raw)
    }

    fun fromRawMap(rawMap: Map<String, Any?>): BackupSettingsRecord {
        val clean = SensitiveBackupGuard.stripSensitiveEntries(rawMap)
        val extras = LinkedHashMap<String, Any?>()
        clean.forEach { (k, v) ->
            if (k !in STATIC_RECORD_BACKUP_KEYS && v != null) {
                val barSpec = BarHeightRegistry.specs.firstOrNull { it.backupKey == k }
                if (barSpec != null) {
                    asIntOrNull(v)?.let { extras[k] = barSpec.clamp(it) }
                } else {
                    extras[k] = v
                }
            }
        }
        return BackupSettingsRecord(
            homepageUrl = clean["homepageUrl"] as? String,
            searchEngineId = clean["searchEngineId"] as? String,
            globalAdBlockEnabled = asBooleanOrNull(clean["globalAdBlockEnabled"]),
            popupBlockerEnabled = asBooleanOrNull(clean["popupBlockerEnabled"]),
            darkThemeEnabled = asBooleanOrNull(clean["darkThemeEnabled"]),
            mangaLibraryUri = clean["mangaLibraryUri"] as? String,
            converterOutputUri = clean["converterOutputUri"] as? String,
            excluderMangaUri = clean["excluderMangaUri"] as? String,
            initialSetupCompleted = asBooleanOrNull(clean["initialSetupCompleted"]),
            deleteAfterConvertedEnabled = asBooleanOrNull(clean["deleteAfterConvertedEnabled"]),
            refixDeleteSucceededSources = asBooleanOrNull(clean["refixDeleteSucceededSources"]),
            libraryDirectoriesConfigEncoded = clean["libraryDirectoriesConfigEncoded"] as? String,
            selectedLibraryDirectoryId = clean["selectedLibraryDirectoryId"] as? String,
            menuStyleId = clean["menuStyleId"] as? String,
            menuAnimationEnabled = asBooleanOrNull(clean["menuAnimationEnabled"]),
            menuAnimationSpeedId = clean["menuAnimationSpeedId"] as? String,
            customLayoutConfigEncoded = clean["customLayoutConfigEncoded"] as? String,
            barDesignConfigEncoded = clean["barDesignConfigEncoded"] as? String,
            libraryGridView = asBooleanOrNull(clean["libraryGridView"]),
            confirmBeforeExitingGroup = asBooleanOrNull(clean["confirmBeforeExitingGroup"]),
            processCenterEnabled = asBooleanOrNull(clean["processCenterEnabled"]),
            processCenterShowCapsuleWhenIdle = asBooleanOrNull(clean["processCenterShowCapsuleWhenIdle"]),
            processCenterGlassStyle = asBooleanOrNull(clean["processCenterGlassStyle"]),
            processCenterCompactRows = asBooleanOrNull(clean["processCenterCompactRows"]),
            processCenterAutoCollapseOnComplete = asBooleanOrNull(clean["processCenterAutoCollapseOnComplete"]),
            processCenterShowCompletedInCapsule = asBooleanOrNull(clean["processCenterShowCompletedInCapsule"]),
            processCenterAnimationsEnabled = asBooleanOrNull(clean["processCenterAnimationsEnabled"]),
            processCenterLogRetentionDays = asIntOrNull(clean["processCenterLogRetentionDays"])?.coerceIn(7, 365),
            smartNavHapticsEnabled = asBooleanOrNull(clean["smartNavHapticsEnabled"]),
            smartNavShowHoldIndicator = asBooleanOrNull(clean["smartNavShowHoldIndicator"]),
            activeNavProfileId = clean["activeNavProfileId"] as? String,
            navProfilesConfigEncoded = clean["navProfilesConfigEncoded"] as? String,
            processWidgetDisplayModeId = clean["processWidgetDisplayModeId"] as? String,
            enhancerConfigJson = clean["enhancerConfigJson"] as? String,
            enhancerModelsMetadataJson = clean["enhancerModelsMetadataJson"] as? String,
            schedulerPolicyJson = clean["schedulerPolicyJson"] as? String,
            schedulerNotificationsEnabled = asBooleanOrNull(clean["schedulerNotificationsEnabled"]),
            schedulerIncludeHistoryInBackup = asBooleanOrNull(clean["schedulerIncludeHistoryInBackup"]),
            adBlockProtectionMode = clean["adBlockProtectionMode"] as? String,
            filterUpdateFrequency = clean["filterUpdateFrequency"] as? String,
            adBlockCosmeticFiltering = asBooleanOrNull(clean["adBlockCosmeticFiltering"]),
            adBlockTrackingProtection = asBooleanOrNull(clean["adBlockTrackingProtection"]),
            adBlockRedirectBlocking = asBooleanOrNull(clean["adBlockRedirectBlocking"]),
            adBlockExternalAppBlocking = asBooleanOrNull(clean["adBlockExternalAppBlocking"]),
            mediaAutoDetectEnabled = asBooleanOrNull(clean["mediaAutoDetectEnabled"]),
            mediaBackgroundPlaybackEnabled = asBooleanOrNull(clean["mediaBackgroundPlaybackEnabled"]),
            mediaMiniControlsEnabled = asBooleanOrNull(clean["mediaMiniControlsEnabled"]),
            refixScanLimitsEncoded = clean["refixScanLimitsEncoded"] as? String,
            duplicateAutoSelectConfigEncoded = clean["duplicateAutoSelectConfigEncoded"] as? String,
            extraValues = extras,
        )
    }

    fun applyOnto(
        record: BackupSettingsRecord,
        base: BrowserSettingsState,
    ): BrowserSettingsState {
        val valueMap = toBackupMap(record)
        var result = base
        descriptors.forEach { descriptor ->
            if (descriptor.backupKey in valueMap) {
                result = descriptor.apply(result, valueMap[descriptor.backupKey])
            }
        }
        return result
    }

    fun countPresentSettings(record: BackupSettingsRecord?): Int {
        if (record == null) return 0
        return toBackupMap(record).count { it.value != null }
    }

    private fun asBooleanOrNull(raw: Any?): Boolean? = raw as? Boolean

    private fun asIntOrNull(raw: Any?): Int? = when (raw) {
        is Int -> raw
        is Number -> raw.toInt()
        else -> null
    }
}
