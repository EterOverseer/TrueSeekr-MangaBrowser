package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.browser.BrowserBarDesignConfig
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.MenuAnimationSpeed
import com.example.browser.MenuStyle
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
    val libraryDirectoriesConfig: LibraryDirectoryConfig = LibraryDirectoryConfig(),
    val menuStyle: MenuStyle = MenuStyle.CARD,
    val menuAnimationEnabled: Boolean = true,
    val menuAnimationSpeed: MenuAnimationSpeed = MenuAnimationSpeed.NORMAL,
    val customLayoutConfig: BrowserCustomLayoutConfig = BrowserCustomLayoutConfig.decode(null),
    val barDesignConfig: BrowserBarDesignConfig = BrowserBarDesignConfig.defaultConfig(),
    val libraryGridView: Boolean = false,
)

class BrowserPreferences(private val context: Context) {

    private object Keys {
        val ACTIVE_TAB_ID = longPreferencesKey("active_tab_id")
        val HOMEPAGE_URL = stringPreferencesKey("homepage_url")
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val GLOBAL_ADBLOCK = booleanPreferencesKey("global_adblock_enabled")
        val POPUP_BLOCKER = booleanPreferencesKey("popup_blocker_enabled")
        val DARK_THEME = booleanPreferencesKey("dark_theme_enabled")
        val MANGA_LIBRARY_URI = stringPreferencesKey("manga_library_uri")
        val CONVERTER_OUTPUT_URI = stringPreferencesKey("converter_output_uri")
        val LIBRARY_DIRECTORIES_CONFIG = stringPreferencesKey("library_directories_config")
        val MENU_STYLE = stringPreferencesKey("menu_style")
        val MENU_ANIMATION_ENABLED = booleanPreferencesKey("menu_animation_enabled")
        val MENU_ANIMATION_SPEED = stringPreferencesKey("menu_animation_speed")
        val CUSTOM_LAYOUT_CONFIG = stringPreferencesKey("custom_layout_config")
        val BAR_DESIGN_CONFIG = stringPreferencesKey("bar_design_config")
        val LIBRARY_GRID_VIEW = booleanPreferencesKey("library_grid_view")
    }

    val activeTabId: Flow<Long> = context.browserDataStore.data.map { prefs ->
        prefs[Keys.ACTIVE_TAB_ID] ?: -1L
    }

    val settings: Flow<BrowserSettingsState> = context.browserDataStore.data.map { prefs ->
        BrowserSettingsState(
            homepageUrl = prefs[Keys.HOMEPAGE_URL].orEmpty(),
            searchEngine = SearchEngine.fromId(prefs[Keys.SEARCH_ENGINE]),
            globalAdBlockEnabled = prefs[Keys.GLOBAL_ADBLOCK] ?: true,
            popupBlockerEnabled = prefs[Keys.POPUP_BLOCKER] ?: true,
            darkThemeEnabled = prefs[Keys.DARK_THEME] ?: true,
            mangaLibraryUri = prefs[Keys.MANGA_LIBRARY_URI].orEmpty(),
            converterOutputUri = prefs[Keys.CONVERTER_OUTPUT_URI].orEmpty(),
            libraryDirectoriesConfig = LibraryDirectoryConfig.decode(prefs[Keys.LIBRARY_DIRECTORIES_CONFIG]),
            menuStyle = MenuStyle.fromId(prefs[Keys.MENU_STYLE]),
            menuAnimationEnabled = prefs[Keys.MENU_ANIMATION_ENABLED] ?: true,
            menuAnimationSpeed = MenuAnimationSpeed.fromId(prefs[Keys.MENU_ANIMATION_SPEED]),
            customLayoutConfig = BrowserCustomLayoutConfig.decode(prefs[Keys.CUSTOM_LAYOUT_CONFIG]),
            barDesignConfig = BrowserBarDesignConfig.decode(prefs[Keys.BAR_DESIGN_CONFIG]),
            libraryGridView = prefs[Keys.LIBRARY_GRID_VIEW] ?: false,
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

    suspend fun setLibraryDirectoriesConfig(config: LibraryDirectoryConfig) {
        context.browserDataStore.edit { it[Keys.LIBRARY_DIRECTORIES_CONFIG] = config.encode() }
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
        context.browserDataStore.edit { it[Keys.BAR_DESIGN_CONFIG] = config.encode() }
    }

    suspend fun setLibraryGridView(isGrid: Boolean) {
        context.browserDataStore.edit { it[Keys.LIBRARY_GRID_VIEW] = isGrid }
    }
}
