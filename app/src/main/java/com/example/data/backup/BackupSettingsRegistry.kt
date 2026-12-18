package com.example.data.backup

import com.example.browser.BrowserBarDesignConfig
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.HighThicknessBarSpec
import com.example.browser.MenuAnimationSpeed
import com.example.browser.MenuStyle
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
 * automatically join Export/Import without duplicating per-screen glue code.
 */
object BackupSettingsRegistry {

    val APP_DATA_COVERED_PREF_KEYS: Set<String> = setOf("active_tab_id")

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
                    highThicknessBarHeightDp = decoded.highThicknessBarHeightDp,
                )
            },
        ),
        BackupSettingDescriptor(
            backupKey = "highThicknessBarHeightDp",
            prefKeyName = "high_thickness_bar_height_dp",
            extract = { HighThicknessBarSpec.clamp(it.highThicknessBarHeightDp) },
            apply = { state, raw ->
                val num = asIntOrNull(raw) ?: return@BackupSettingDescriptor state
                val clamped = HighThicknessBarSpec.clamp(num)
                state.copy(
                    highThicknessBarHeightDp = clamped,
                    barDesignConfig = state.barDesignConfig.copy(highThicknessBarHeightDp = clamped),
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
    )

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
        record.libraryDirectoriesConfigEncoded?.let { raw["libraryDirectoriesConfigEncoded"] = it }
        record.selectedLibraryDirectoryId?.let { raw["selectedLibraryDirectoryId"] = it }
        record.menuStyleId?.let { raw["menuStyleId"] = it }
        record.menuAnimationEnabled?.let { raw["menuAnimationEnabled"] = it }
        record.menuAnimationSpeedId?.let { raw["menuAnimationSpeedId"] = it }
        record.customLayoutConfigEncoded?.let { raw["customLayoutConfigEncoded"] = it }
        record.barDesignConfigEncoded?.let { raw["barDesignConfigEncoded"] = it }
        record.highThicknessBarHeightDp?.let { raw["highThicknessBarHeightDp"] = HighThicknessBarSpec.clamp(it) }
        record.libraryGridView?.let { raw["libraryGridView"] = it }
        record.confirmBeforeExitingGroup?.let { raw["confirmBeforeExitingGroup"] = it }
        record.extraValues.forEach { (k, v) ->
            if (k !in raw && v != null) {
                raw[k] = v
            }
        }
        return SensitiveBackupGuard.stripSensitiveEntries(raw)
    }

    fun fromRawMap(rawMap: Map<String, Any?>): BackupSettingsRecord {
        val clean = SensitiveBackupGuard.stripSensitiveEntries(rawMap)
        val knownKeys = registeredBackupKeys()
        val extras = LinkedHashMap<String, Any?>()
        clean.forEach { (k, v) ->
            if (k !in knownKeys && v != null) {
                extras[k] = v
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
            libraryDirectoriesConfigEncoded = clean["libraryDirectoriesConfigEncoded"] as? String,
            selectedLibraryDirectoryId = clean["selectedLibraryDirectoryId"] as? String,
            menuStyleId = clean["menuStyleId"] as? String,
            menuAnimationEnabled = asBooleanOrNull(clean["menuAnimationEnabled"]),
            menuAnimationSpeedId = clean["menuAnimationSpeedId"] as? String,
            customLayoutConfigEncoded = clean["customLayoutConfigEncoded"] as? String,
            barDesignConfigEncoded = clean["barDesignConfigEncoded"] as? String,
            highThicknessBarHeightDp = asIntOrNull(clean["highThicknessBarHeightDp"])
                ?.let { HighThicknessBarSpec.clamp(it) },
            libraryGridView = asBooleanOrNull(clean["libraryGridView"]),
            confirmBeforeExitingGroup = asBooleanOrNull(clean["confirmBeforeExitingGroup"]),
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
