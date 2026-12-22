package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.browser.BarHeightRegistry
import com.example.browser.BrowserBarBlock
import com.example.browser.BrowserBarDesignConfig
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.MenuAnimationSpeed
import com.example.browser.MenuStyle
import com.example.browser.NavigationProfileId
import com.example.browser.NavigationProfilesConfig
import com.example.browser.ProcessWidgetDisplayMode
import com.example.browser.SearchEngine
import com.example.manga.LibraryDirectoryConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.browserDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "trueseekr_preferences",
)

data class BrowserSettingsState(
    val homepageUrl: String = "",
    val searchEngine: SearchEngine = SearchEngine.GOOGLE,
    val globalAdBlockEnabled: Boolean = true,
    val popupBlockerEnabled: Boolean = true,
    val darkThemeEnabled: Boolean = true,
    val mangaLibraryUri: String = "",
    val converterOutputUri: String = "",
    val excluderMangaUri: String = "",
    val workspaceFolderUri: String = "",
    val initialSetupCompleted: Boolean = false,
    val deleteAfterConvertedEnabled: Boolean = false,
    val refixDeleteSucceededSources: Boolean = false,
    val libraryDirectoriesConfig: LibraryDirectoryConfig = LibraryDirectoryConfig(),
    val selectedLibraryDirectoryId: String = "",
    val menuStyle: MenuStyle = MenuStyle.CARD,
    val menuAnimationEnabled: Boolean = true,
    val menuAnimationSpeed: MenuAnimationSpeed = MenuAnimationSpeed.NORMAL,
    val customLayoutConfig: BrowserCustomLayoutConfig = BrowserCustomLayoutConfig.decode(null),
    val barDesignConfig: BrowserBarDesignConfig = BrowserBarDesignConfig.defaultConfig(),
    val barHeights: Map<BrowserBarBlock, Int> = BarHeightRegistry.defaultHeightsMap(),
    val libraryGridView: Boolean = false,
    val confirmBeforeExitingGroup: Boolean = true,
    val processCenterEnabled: Boolean = true,
    val processCenterShowCapsuleWhenIdle: Boolean = false,
    val processCenterGlassStyle: Boolean = true,
    val processCenterCompactRows: Boolean = false,
    val processCenterAutoCollapseOnComplete: Boolean = true,
    val processCenterShowCompletedInCapsule: Boolean = true,
    val processCenterAnimationsEnabled: Boolean = true,
    val processCenterLogRetentionDays: Int = 90,
    val smartNavHapticsEnabled: Boolean = true,
    val smartNavShowHoldIndicator: Boolean = true,
    val activeNavProfileId: NavigationProfileId = NavigationProfileId.DEFAULT,
    val navProfilesConfig: NavigationProfilesConfig = NavigationProfilesConfig.defaultConfig(),
    val processWidgetDisplayMode: ProcessWidgetDisplayMode = ProcessWidgetDisplayMode.STANDARD,
    val enhancerConfigJson: String = "",
    val enhancerModelsMetadataJson: String = "",
    val schedulerPolicyJson: String = "",
    val schedulerNotificationsEnabled: Boolean = true,
    val schedulerIncludeHistoryInBackup: Boolean = false,
    val adBlockProtectionMode: String = "aggressive",
    val filterUpdateFrequency: String = "weekly",
    val adBlockCosmeticFiltering: Boolean = true,
    val adBlockTrackingProtection: Boolean = true,
    val adBlockRedirectBlocking: Boolean = true,
    val adBlockExternalAppBlocking: Boolean = true,
    val mediaAutoDetectEnabled: Boolean = true,
    val mediaBackgroundPlaybackEnabled: Boolean = true,
    val mediaMiniControlsEnabled: Boolean = true,
    val refixScanLimitsEncoded: String = "",
    val duplicateAutoSelectConfigEncoded: String = "",
) {
    fun barHeightFor(block: BrowserBarBlock): Int =
        BarHeightRegistry.clamp(
            block,
            barHeights[block] ?: barDesignConfig.heightFor(block),
        )
}

class BrowserPreferences(private val context: Context) {

    object Keys {
        val ACTIVE_TAB_ID = longPreferencesKey("active_tab_id")
        val HOMEPAGE_URL = stringPreferencesKey("homepage_url")
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val GLOBAL_ADBLOCK = booleanPreferencesKey("global_adblock_enabled")
        val POPUP_BLOCKER = booleanPreferencesKey("popup_blocker_enabled")
        val DARK_THEME = booleanPreferencesKey("dark_theme_enabled")
        val MANGA_LIBRARY_URI = stringPreferencesKey("manga_library_uri")
        val CONVERTER_OUTPUT_URI = stringPreferencesKey("converter_output_uri")
        val EXCLUDER_MANGA_URI = stringPreferencesKey("excluder_manga_uri")
        val WORKSPACE_FOLDER_URI = stringPreferencesKey("workspace_folder_uri")
        val INITIAL_SETUP_COMPLETED = booleanPreferencesKey("initial_setup_completed")
        val DELETE_AFTER_CONVERTED_ENABLED = booleanPreferencesKey("delete_after_converted_enabled")
        val REFIX_DELETE_SUCCEEDED_SOURCES = booleanPreferencesKey("refix_delete_succeeded_sources")
        val LIBRARY_DIRECTORIES_CONFIG = stringPreferencesKey("library_directories_config")
        val SELECTED_LIBRARY_DIRECTORY_ID = stringPreferencesKey("selected_library_directory_id")
        val MENU_STYLE = stringPreferencesKey("menu_style")
        val MENU_ANIMATION_ENABLED = booleanPreferencesKey("menu_animation_enabled")
        val MENU_ANIMATION_SPEED = stringPreferencesKey("menu_animation_speed")
        val CUSTOM_LAYOUT_CONFIG = stringPreferencesKey("custom_layout_config")
        val BAR_DESIGN_CONFIG = stringPreferencesKey("bar_design_config")
        val BAR_HEIGHT_KEYS: Map<BrowserBarBlock, Preferences.Key<Int>> =
            BarHeightRegistry.specs.associate { spec ->
                spec.block to intPreferencesKey(spec.prefKeyName)
            }
        val LIBRARY_GRID_VIEW = booleanPreferencesKey("library_grid_view")
        val CONFIRM_BEFORE_EXITING_GROUP = booleanPreferencesKey("confirm_before_exiting_group")
        val PROCESS_CENTER_ENABLED = booleanPreferencesKey("process_center_enabled")
        val PROCESS_CENTER_SHOW_CAPSULE_WHEN_IDLE = booleanPreferencesKey("process_center_show_capsule_when_idle")
        val PROCESS_CENTER_GLASS_STYLE = booleanPreferencesKey("process_center_glass_style")
        val PROCESS_CENTER_COMPACT_ROWS = booleanPreferencesKey("process_center_compact_rows")
        val PROCESS_CENTER_AUTO_COLLAPSE_ON_COMPLETE = booleanPreferencesKey("process_center_auto_collapse_on_complete")
        val PROCESS_CENTER_SHOW_COMPLETED_IN_CAPSULE = booleanPreferencesKey("process_center_show_completed_in_capsule")
        val PROCESS_CENTER_ANIMATIONS_ENABLED = booleanPreferencesKey("process_center_animations_enabled")
        val PROCESS_CENTER_LOG_RETENTION_DAYS = intPreferencesKey("process_center_log_retention_days")
        val SMART_NAV_HAPTICS_ENABLED = booleanPreferencesKey("smart_nav_haptics_enabled")
        val SMART_NAV_SHOW_HOLD_INDICATOR = booleanPreferencesKey("smart_nav_show_hold_indicator")
        val ACTIVE_NAV_PROFILE_ID = stringPreferencesKey("active_nav_profile_id")
        val NAV_PROFILES_CONFIG = stringPreferencesKey("nav_profiles_config")
        val PROCESS_WIDGET_DISPLAY_MODE = stringPreferencesKey("process_widget_display_mode")
        val ENHANCER_CONFIG_JSON = stringPreferencesKey("enhancer_config_json")
        val ENHANCER_MODELS_METADATA_JSON = stringPreferencesKey("enhancer_models_metadata_json")
        val SCHEDULER_POLICY_JSON = stringPreferencesKey("scheduler_policy_json")
        val SCHEDULER_NOTIFICATIONS_ENABLED = booleanPreferencesKey("scheduler_notifications_enabled")
        val SCHEDULER_INCLUDE_HISTORY_IN_BACKUP = booleanPreferencesKey("scheduler_include_history_in_backup")
        val ADBLOCK_PROTECTION_MODE = stringPreferencesKey("adblock_protection_mode")
        val ADBLOCK_FILTER_UPDATE_FREQUENCY = stringPreferencesKey("adblock_filter_update_frequency")
        val ADBLOCK_COSMETIC_FILTERING = booleanPreferencesKey("adblock_cosmetic_filtering")
        val ADBLOCK_TRACKING_PROTECTION = booleanPreferencesKey("adblock_tracking_protection")
        val ADBLOCK_REDIRECT_BLOCKING = booleanPreferencesKey("adblock_redirect_blocking")
        val ADBLOCK_EXTERNAL_APP_BLOCKING = booleanPreferencesKey("adblock_external_app_blocking")
        val MEDIA_AUTO_DETECT = booleanPreferencesKey("media_auto_detect")
        val MEDIA_BACKGROUND_PLAY = booleanPreferencesKey("media_background_play")
        val MEDIA_MINI_CONTROLS = booleanPreferencesKey("media_mini_controls")
        val REFIX_SCAN_LIMITS = stringPreferencesKey("refix_scan_limits")
        val DUPLICATE_AUTO_SELECT_CONFIG = stringPreferencesKey("duplicate_auto_select_config")

        val ALL_DECLARED_KEY_NAMES: Set<String> = setOf(
            ACTIVE_TAB_ID.name,
            HOMEPAGE_URL.name,
            SEARCH_ENGINE.name,
            GLOBAL_ADBLOCK.name,
            POPUP_BLOCKER.name,
            DARK_THEME.name,
            MANGA_LIBRARY_URI.name,
            CONVERTER_OUTPUT_URI.name,
            EXCLUDER_MANGA_URI.name,
            WORKSPACE_FOLDER_URI.name,
            INITIAL_SETUP_COMPLETED.name,
            DELETE_AFTER_CONVERTED_ENABLED.name,
            REFIX_DELETE_SUCCEEDED_SOURCES.name,
            LIBRARY_DIRECTORIES_CONFIG.name,
            SELECTED_LIBRARY_DIRECTORY_ID.name,
            MENU_STYLE.name,
            MENU_ANIMATION_ENABLED.name,
            MENU_ANIMATION_SPEED.name,
            CUSTOM_LAYOUT_CONFIG.name,
            BAR_DESIGN_CONFIG.name,
            LIBRARY_GRID_VIEW.name,
            CONFIRM_BEFORE_EXITING_GROUP.name,
            PROCESS_CENTER_ENABLED.name,
            PROCESS_CENTER_SHOW_CAPSULE_WHEN_IDLE.name,
            PROCESS_CENTER_GLASS_STYLE.name,
            PROCESS_CENTER_COMPACT_ROWS.name,
            PROCESS_CENTER_AUTO_COLLAPSE_ON_COMPLETE.name,
            PROCESS_CENTER_SHOW_COMPLETED_IN_CAPSULE.name,
            PROCESS_CENTER_ANIMATIONS_ENABLED.name,
            PROCESS_CENTER_LOG_RETENTION_DAYS.name,
            SMART_NAV_HAPTICS_ENABLED.name,
            SMART_NAV_SHOW_HOLD_INDICATOR.name,
            ACTIVE_NAV_PROFILE_ID.name,
            NAV_PROFILES_CONFIG.name,
            PROCESS_WIDGET_DISPLAY_MODE.name,
            ENHANCER_CONFIG_JSON.name,
            ENHANCER_MODELS_METADATA_JSON.name,
            SCHEDULER_POLICY_JSON.name,
            SCHEDULER_NOTIFICATIONS_ENABLED.name,
            SCHEDULER_INCLUDE_HISTORY_IN_BACKUP.name,
            ADBLOCK_PROTECTION_MODE.name,
            ADBLOCK_FILTER_UPDATE_FREQUENCY.name,
            ADBLOCK_COSMETIC_FILTERING.name,
            ADBLOCK_TRACKING_PROTECTION.name,
            ADBLOCK_REDIRECT_BLOCKING.name,
            ADBLOCK_EXTERNAL_APP_BLOCKING.name,
            MEDIA_AUTO_DETECT.name,
            MEDIA_BACKGROUND_PLAY.name,
            MEDIA_MINI_CONTROLS.name,
            REFIX_SCAN_LIMITS.name,
            DUPLICATE_AUTO_SELECT_CONFIG.name,
        ) + BAR_HEIGHT_KEYS.values.map { it.name }
    }

    val activeTabId: Flow<Long> = context.browserDataStore.data.map { prefs ->
        prefs[Keys.ACTIVE_TAB_ID] ?: -1L
    }

    val settings: Flow<BrowserSettingsState> = context.browserDataStore.data.map { prefs ->
        val rawDesign = BrowserBarDesignConfig.decode(prefs[Keys.BAR_DESIGN_CONFIG])
        val mergedHeights = BrowserBarBlock.entries.associateWith { block ->
            val key = Keys.BAR_HEIGHT_KEYS[block]
            val stored = key?.let { prefs[it] }
            BarHeightRegistry.clamp(block, stored ?: rawDesign.heightFor(block))
        }
        val synchronizedDesign = BrowserBarDesignConfig.sanitize(
            rawDesign.copy(barHeights = mergedHeights),
        )
        BrowserSettingsState(
            homepageUrl = prefs[Keys.HOMEPAGE_URL].orEmpty(),
            searchEngine = SearchEngine.fromId(prefs[Keys.SEARCH_ENGINE]),
            globalAdBlockEnabled = prefs[Keys.GLOBAL_ADBLOCK] ?: true,
            popupBlockerEnabled = prefs[Keys.POPUP_BLOCKER] ?: true,
            darkThemeEnabled = prefs[Keys.DARK_THEME] ?: true,
            mangaLibraryUri = prefs[Keys.MANGA_LIBRARY_URI].orEmpty(),
            converterOutputUri = prefs[Keys.CONVERTER_OUTPUT_URI].orEmpty(),
            excluderMangaUri = prefs[Keys.EXCLUDER_MANGA_URI].orEmpty(),
            workspaceFolderUri = prefs[Keys.WORKSPACE_FOLDER_URI].orEmpty(),
            initialSetupCompleted = prefs[Keys.INITIAL_SETUP_COMPLETED] ?: false,
            deleteAfterConvertedEnabled = prefs[Keys.DELETE_AFTER_CONVERTED_ENABLED] ?: false,
            refixDeleteSucceededSources = prefs[Keys.REFIX_DELETE_SUCCEEDED_SOURCES] ?: false,
            libraryDirectoriesConfig = LibraryDirectoryConfig.decode(prefs[Keys.LIBRARY_DIRECTORIES_CONFIG]),
            selectedLibraryDirectoryId = prefs[Keys.SELECTED_LIBRARY_DIRECTORY_ID].orEmpty(),
            menuStyle = MenuStyle.fromId(prefs[Keys.MENU_STYLE]),
            menuAnimationEnabled = prefs[Keys.MENU_ANIMATION_ENABLED] ?: true,
            menuAnimationSpeed = MenuAnimationSpeed.fromId(prefs[Keys.MENU_ANIMATION_SPEED]),
            customLayoutConfig = BrowserCustomLayoutConfig.decode(prefs[Keys.CUSTOM_LAYOUT_CONFIG]),
            barDesignConfig = synchronizedDesign,
            barHeights = synchronizedDesign.barHeights,
            libraryGridView = prefs[Keys.LIBRARY_GRID_VIEW] ?: false,
            confirmBeforeExitingGroup = prefs[Keys.CONFIRM_BEFORE_EXITING_GROUP] ?: true,
            processCenterEnabled = prefs[Keys.PROCESS_CENTER_ENABLED] ?: true,
            processCenterShowCapsuleWhenIdle = prefs[Keys.PROCESS_CENTER_SHOW_CAPSULE_WHEN_IDLE] ?: false,
            processCenterGlassStyle = prefs[Keys.PROCESS_CENTER_GLASS_STYLE] ?: true,
            processCenterCompactRows = prefs[Keys.PROCESS_CENTER_COMPACT_ROWS] ?: false,
            processCenterAutoCollapseOnComplete = prefs[Keys.PROCESS_CENTER_AUTO_COLLAPSE_ON_COMPLETE] ?: true,
            processCenterShowCompletedInCapsule = prefs[Keys.PROCESS_CENTER_SHOW_COMPLETED_IN_CAPSULE] ?: true,
            processCenterAnimationsEnabled = prefs[Keys.PROCESS_CENTER_ANIMATIONS_ENABLED] ?: true,
            processCenterLogRetentionDays = (prefs[Keys.PROCESS_CENTER_LOG_RETENTION_DAYS] ?: 90).coerceIn(7, 365),
            smartNavHapticsEnabled = prefs[Keys.SMART_NAV_HAPTICS_ENABLED] ?: true,
            smartNavShowHoldIndicator = prefs[Keys.SMART_NAV_SHOW_HOLD_INDICATOR] ?: true,
            activeNavProfileId = NavigationProfileId.fromId(prefs[Keys.ACTIVE_NAV_PROFILE_ID]),
            navProfilesConfig = NavigationProfilesConfig.decode(prefs[Keys.NAV_PROFILES_CONFIG]),
            processWidgetDisplayMode = ProcessWidgetDisplayMode.fromId(prefs[Keys.PROCESS_WIDGET_DISPLAY_MODE]),
            enhancerConfigJson = prefs[Keys.ENHANCER_CONFIG_JSON].orEmpty(),
            enhancerModelsMetadataJson = prefs[Keys.ENHANCER_MODELS_METADATA_JSON].orEmpty(),
            schedulerPolicyJson = prefs[Keys.SCHEDULER_POLICY_JSON].orEmpty(),
            schedulerNotificationsEnabled = prefs[Keys.SCHEDULER_NOTIFICATIONS_ENABLED] ?: true,
            schedulerIncludeHistoryInBackup = prefs[Keys.SCHEDULER_INCLUDE_HISTORY_IN_BACKUP] ?: false,
            adBlockProtectionMode = prefs[Keys.ADBLOCK_PROTECTION_MODE] ?: "aggressive",
            filterUpdateFrequency = prefs[Keys.ADBLOCK_FILTER_UPDATE_FREQUENCY] ?: "weekly",
            adBlockCosmeticFiltering = prefs[Keys.ADBLOCK_COSMETIC_FILTERING] ?: true,
            adBlockTrackingProtection = prefs[Keys.ADBLOCK_TRACKING_PROTECTION] ?: true,
            adBlockRedirectBlocking = prefs[Keys.ADBLOCK_REDIRECT_BLOCKING] ?: true,
            adBlockExternalAppBlocking = prefs[Keys.ADBLOCK_EXTERNAL_APP_BLOCKING] ?: true,
            mediaAutoDetectEnabled = prefs[Keys.MEDIA_AUTO_DETECT] ?: true,
            mediaBackgroundPlaybackEnabled = prefs[Keys.MEDIA_BACKGROUND_PLAY] ?: true,
            mediaMiniControlsEnabled = prefs[Keys.MEDIA_MINI_CONTROLS] ?: true,
            refixScanLimitsEncoded = prefs[Keys.REFIX_SCAN_LIMITS].orEmpty(),
            duplicateAutoSelectConfigEncoded = prefs[Keys.DUPLICATE_AUTO_SELECT_CONFIG].orEmpty(),
        )
    }

    suspend fun setActiveTabId(tabId: Long) {
        context.browserDataStore.edit { it[Keys.ACTIVE_TAB_ID] = tabId }
    }

    suspend fun setHomepageUrl(url: String) {
        context.browserDataStore.edit { it[Keys.HOMEPAGE_URL] = url.trim() }
    }

    suspend fun setSearchEngine(engine: SearchEngine) {
        context.browserDataStore.edit { it[Keys.SEARCH_ENGINE] = engine.id }
    }

    suspend fun setGlobalAdBlockEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.GLOBAL_ADBLOCK] = enabled }
    }

    suspend fun setPopupBlockerEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.POPUP_BLOCKER] = enabled }
    }

    suspend fun setDarkThemeEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun setMangaLibraryUri(uri: String) {
        context.browserDataStore.edit { it[Keys.MANGA_LIBRARY_URI] = uri }
    }

    suspend fun setConverterOutputUri(uri: String) {
        context.browserDataStore.edit { it[Keys.CONVERTER_OUTPUT_URI] = uri }
    }

    suspend fun setExcluderMangaUri(uri: String) {
        context.browserDataStore.edit { it[Keys.EXCLUDER_MANGA_URI] = uri }
    }

    suspend fun setWorkspaceFolderUri(uri: String) {
        context.browserDataStore.edit { it[Keys.WORKSPACE_FOLDER_URI] = uri.trim() }
    }

    suspend fun setInitialSetupCompleted(completed: Boolean) {
        context.browserDataStore.edit { it[Keys.INITIAL_SETUP_COMPLETED] = completed }
    }

    suspend fun setDeleteAfterConvertedEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.DELETE_AFTER_CONVERTED_ENABLED] = enabled }
    }

    suspend fun setRefixDeleteSucceededSources(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.REFIX_DELETE_SUCCEEDED_SOURCES] = enabled }
    }

    suspend fun setLibraryDirectoriesConfig(config: LibraryDirectoryConfig) {
        context.browserDataStore.edit { it[Keys.LIBRARY_DIRECTORIES_CONFIG] = config.encode() }
    }

    suspend fun setSelectedLibraryDirectoryId(directoryId: String) {
        context.browserDataStore.edit { it[Keys.SELECTED_LIBRARY_DIRECTORY_ID] = directoryId.trim() }
    }

    suspend fun setMenuStyle(style: MenuStyle) {
        context.browserDataStore.edit { it[Keys.MENU_STYLE] = style.id }
    }

    suspend fun setMenuAnimationEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.MENU_ANIMATION_ENABLED] = enabled }
    }

    suspend fun setMenuAnimationSpeed(speed: MenuAnimationSpeed) {
        context.browserDataStore.edit { it[Keys.MENU_ANIMATION_SPEED] = speed.id }
    }

    suspend fun setCustomLayoutConfig(config: BrowserCustomLayoutConfig) {
        context.browserDataStore.edit { it[Keys.CUSTOM_LAYOUT_CONFIG] = config.encode() }
    }

    suspend fun setBarDesignConfig(config: BrowserBarDesignConfig) {
        val sanitized = BrowserBarDesignConfig.sanitize(config)
        context.browserDataStore.edit { prefs ->
            prefs[Keys.BAR_DESIGN_CONFIG] = sanitized.encode()
            Keys.BAR_HEIGHT_KEYS.forEach { (block, key) ->
                prefs[key] = sanitized.heightFor(block)
            }
        }
    }

    suspend fun setBarHeightDp(block: BrowserBarBlock, heightDp: Int) {
        val clamped = BarHeightRegistry.clamp(block, heightDp)
        context.browserDataStore.edit { prefs ->
            Keys.BAR_HEIGHT_KEYS[block]?.let { prefs[it] = clamped }
            val currentDesign = BrowserBarDesignConfig.decode(prefs[Keys.BAR_DESIGN_CONFIG])
            prefs[Keys.BAR_DESIGN_CONFIG] = currentDesign.withHeight(block, clamped).encode()
        }
    }

    suspend fun setLibraryGridView(isGrid: Boolean) {
        context.browserDataStore.edit { it[Keys.LIBRARY_GRID_VIEW] = isGrid }
    }

    suspend fun setConfirmBeforeExitingGroup(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.CONFIRM_BEFORE_EXITING_GROUP] = enabled }
    }

    suspend fun setProcessCenterEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.PROCESS_CENTER_ENABLED] = enabled }
    }

    suspend fun setProcessCenterShowCapsuleWhenIdle(show: Boolean) {
        context.browserDataStore.edit { it[Keys.PROCESS_CENTER_SHOW_CAPSULE_WHEN_IDLE] = show }
    }

    suspend fun setProcessCenterGlassStyle(glass: Boolean) {
        context.browserDataStore.edit { it[Keys.PROCESS_CENTER_GLASS_STYLE] = glass }
    }

    suspend fun setProcessCenterCompactRows(compact: Boolean) {
        context.browserDataStore.edit { it[Keys.PROCESS_CENTER_COMPACT_ROWS] = compact }
    }

    suspend fun setProcessCenterAutoCollapseOnComplete(autoCollapse: Boolean) {
        context.browserDataStore.edit { it[Keys.PROCESS_CENTER_AUTO_COLLAPSE_ON_COMPLETE] = autoCollapse }
    }

    suspend fun setProcessCenterShowCompletedInCapsule(show: Boolean) {
        context.browserDataStore.edit { it[Keys.PROCESS_CENTER_SHOW_COMPLETED_IN_CAPSULE] = show }
    }

    suspend fun setProcessCenterAnimationsEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.PROCESS_CENTER_ANIMATIONS_ENABLED] = enabled }
    }

    suspend fun setProcessCenterLogRetentionDays(days: Int) {
        context.browserDataStore.edit { it[Keys.PROCESS_CENTER_LOG_RETENTION_DAYS] = days.coerceIn(7, 365) }
    }

    suspend fun setSmartNavHapticsEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.SMART_NAV_HAPTICS_ENABLED] = enabled }
    }

    suspend fun setSmartNavShowHoldIndicator(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.SMART_NAV_SHOW_HOLD_INDICATOR] = enabled }
    }

    suspend fun setActiveNavProfileId(profileId: NavigationProfileId) {
        context.browserDataStore.edit { it[Keys.ACTIVE_NAV_PROFILE_ID] = profileId.id }
    }

    suspend fun setNavProfilesConfig(config: NavigationProfilesConfig) {
        context.browserDataStore.edit { it[Keys.NAV_PROFILES_CONFIG] = config.encode() }
    }

    suspend fun setProcessWidgetDisplayMode(mode: ProcessWidgetDisplayMode) {
        context.browserDataStore.edit { it[Keys.PROCESS_WIDGET_DISPLAY_MODE] = mode.id }
    }

    suspend fun setEnhancerConfigJson(json: String) {
        context.browserDataStore.edit { it[Keys.ENHANCER_CONFIG_JSON] = json }
    }

    suspend fun setEnhancerModelsMetadataJson(json: String) {
        context.browserDataStore.edit { it[Keys.ENHANCER_MODELS_METADATA_JSON] = json }
    }

    suspend fun setSchedulerPolicyJson(json: String) {
        context.browserDataStore.edit { it[Keys.SCHEDULER_POLICY_JSON] = json }
    }

    suspend fun setSchedulerNotificationsEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.SCHEDULER_NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setSchedulerIncludeHistoryInBackup(include: Boolean) {
        context.browserDataStore.edit { it[Keys.SCHEDULER_INCLUDE_HISTORY_IN_BACKUP] = include }
    }

    suspend fun setAdBlockProtectionMode(modeId: String) {
        context.browserDataStore.edit { it[Keys.ADBLOCK_PROTECTION_MODE] = modeId }
    }

    suspend fun setFilterUpdateFrequency(freqId: String) {
        context.browserDataStore.edit { it[Keys.ADBLOCK_FILTER_UPDATE_FREQUENCY] = freqId }
    }

    suspend fun setAdBlockCosmeticFiltering(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.ADBLOCK_COSMETIC_FILTERING] = enabled }
    }

    suspend fun setAdBlockTrackingProtection(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.ADBLOCK_TRACKING_PROTECTION] = enabled }
    }

    suspend fun setAdBlockRedirectBlocking(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.ADBLOCK_REDIRECT_BLOCKING] = enabled }
    }

    suspend fun setAdBlockExternalAppBlocking(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.ADBLOCK_EXTERNAL_APP_BLOCKING] = enabled }
    }

    suspend fun setMediaAutoDetectEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.MEDIA_AUTO_DETECT] = enabled }
    }

    suspend fun setMediaBackgroundPlaybackEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.MEDIA_BACKGROUND_PLAY] = enabled }
    }

    suspend fun setMediaMiniControlsEnabled(enabled: Boolean) {
        context.browserDataStore.edit { it[Keys.MEDIA_MINI_CONTROLS] = enabled }
    }

    suspend fun setRefixScanLimitsEncoded(encoded: String) {
        context.browserDataStore.edit { it[Keys.REFIX_SCAN_LIMITS] = encoded }
    }

    suspend fun setDuplicateAutoSelectConfigEncoded(encoded: String) {
        context.browserDataStore.edit { it[Keys.DUPLICATE_AUTO_SELECT_CONFIG] = encoded }
    }

    companion object {
        fun declaredPreferenceKeyNames(): Set<String> = Keys.ALL_DECLARED_KEY_NAMES
    }
}
