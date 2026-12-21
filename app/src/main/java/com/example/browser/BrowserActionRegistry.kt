package com.example.browser

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

enum class MenuStyle(val id: String) {
    CARD("card"),
    LIST("list"),
    ;

    companion object {
        fun fromId(id: String?): MenuStyle =
            entries.firstOrNull { it.id == id } ?: CARD
    }
}

enum class MenuAnimationSpeed(val id: String, val durationMillis: Int) {
    SLOW("slow", 450),
    NORMAL("normal", 240),
    FAST("fast", 100),
    ;

    companion object {
        fun fromId(id: String?): MenuAnimationSpeed =
            entries.firstOrNull { it.id == id } ?: NORMAL
    }
}

data class MenuAnimationConfig(
    val enabled: Boolean = true,
    val speed: MenuAnimationSpeed = MenuAnimationSpeed.NORMAL,
) {
    val effectiveDurationMillis: Int
        get() = if (enabled) speed.durationMillis else 0
}

data class FilterRulesSectionState(
    val isExpanded: Boolean = false,
) {
    fun toggled(): FilterRulesSectionState = copy(isExpanded = !isExpanded)
}

enum class BrowserActionId(val id: String) {
    BACK("back"),
    FORWARD("forward"),
    HOME("home"),
    SAVE_MANGA("save_manga"),
    TABS("tabs"),
    TAB_GROUPS("tab_groups"),
    PROCESS_CENTER("process_center"),
    PROCESS_LOGS("process_logs"),
    RECENT_PAGES("recent_pages"),
    MENU("menu"),
    LIBRARY("library"),
    BOOKMARKS("bookmarks"),
    HISTORY("history"),
    DOWNLOADS("downloads"),
    DESKTOP_MODE("desktop_mode"),
    ADBLOCK("adblock"),
    NEW_TAB("new_tab"),
    RELOAD("reload"),
    SETTINGS("settings"),
    MEDIA_PLAYER("media_player"),
    NONE("none"),
    ;

    companion object {
        fun fromId(id: String?): BrowserActionId? =
            entries.firstOrNull { it.id == id }
    }
}

data class BrowserActionSpec(
    val id: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val supportsBottomBar: Boolean = true,
    val supportsMenu: Boolean = true,
    val supportsShortPress: Boolean = true,
    val supportsLongPress: Boolean = true,
    val isAvailable: Boolean = true,
    val lockedInBottomBar: Boolean = false,
    val lockedInMenu: Boolean = false,
)

object BrowserActionRegistry {
    const val MAX_BOTTOM_BAR_BUTTONS = 6

    /**
     * Single source of truth for every browser & Smart Navigation action.
     * Adding a new feature here automatically surfaces it in Custom Layout,
     * Short Press pickers, and Long Press pickers.
     */
    val allActions: List<BrowserActionSpec> = listOf(
        BrowserActionSpec(
            id = BrowserActionId.BACK.id,
            labelRes = R.string.cd_back,
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
        ),
        BrowserActionSpec(
            id = BrowserActionId.FORWARD.id,
            labelRes = R.string.cd_forward,
            icon = Icons.AutoMirrored.Rounded.ArrowForward,
        ),
        BrowserActionSpec(
            id = BrowserActionId.HOME.id,
            labelRes = R.string.cd_home,
            icon = Icons.Rounded.Home,
        ),
        BrowserActionSpec(
            id = BrowserActionId.TABS.id,
            labelRes = R.string.cd_tabs,
            icon = Icons.Rounded.FilterNone,
        ),
        BrowserActionSpec(
            id = BrowserActionId.TAB_GROUPS.id,
            labelRes = R.string.nav_action_tab_groups,
            icon = Icons.Rounded.Workspaces,
            supportsBottomBar = true,
            supportsMenu = true,
        ),
        BrowserActionSpec(
            id = BrowserActionId.PROCESS_CENTER.id,
            labelRes = R.string.nav_action_process_center,
            icon = Icons.Rounded.Sync,
            supportsBottomBar = true,
            supportsMenu = true,
        ),
        BrowserActionSpec(
            id = BrowserActionId.PROCESS_LOGS.id,
            labelRes = R.string.nav_action_process_logs,
            icon = Icons.Rounded.Terminal,
            supportsBottomBar = true,
            supportsMenu = true,
        ),
        BrowserActionSpec(
            id = BrowserActionId.RECENT_PAGES.id,
            labelRes = R.string.nav_action_recent_pages,
            icon = Icons.Rounded.Schedule,
            supportsBottomBar = true,
            supportsMenu = true,
        ),
        BrowserActionSpec(
            id = BrowserActionId.SAVE_MANGA.id,
            labelRes = R.string.manga_save_button,
            icon = Icons.Rounded.CollectionsBookmark,
        ),
        BrowserActionSpec(
            id = BrowserActionId.MENU.id,
            labelRes = R.string.cd_menu,
            icon = Icons.Rounded.MoreVert,
            supportsBottomBar = true,
            supportsMenu = false,
            lockedInBottomBar = false,
        ),
        BrowserActionSpec(
            id = BrowserActionId.LIBRARY.id,
            labelRes = R.string.menu_library,
            icon = Icons.AutoMirrored.Rounded.LibraryBooks,
        ),
        BrowserActionSpec(
            id = BrowserActionId.BOOKMARKS.id,
            labelRes = R.string.menu_bookmark_merged,
            icon = Icons.Rounded.Bookmarks,
        ),
        BrowserActionSpec(
            id = BrowserActionId.HISTORY.id,
            labelRes = R.string.menu_history,
            icon = Icons.Rounded.History,
        ),
        BrowserActionSpec(
            id = BrowserActionId.DOWNLOADS.id,
            labelRes = R.string.menu_downloads,
            icon = Icons.Rounded.Download,
        ),
        BrowserActionSpec(
            id = BrowserActionId.DESKTOP_MODE.id,
            labelRes = R.string.menu_desktop_mode,
            icon = Icons.Rounded.DesktopWindows,
        ),
        BrowserActionSpec(
            id = BrowserActionId.ADBLOCK.id,
            labelRes = R.string.menu_adblock_collapsed,
            icon = Icons.Rounded.Shield,
        ),
        BrowserActionSpec(
            id = BrowserActionId.NEW_TAB.id,
            labelRes = R.string.tabs_new,
            icon = Icons.Rounded.Add,
        ),
        BrowserActionSpec(
            id = BrowserActionId.RELOAD.id,
            labelRes = R.string.cd_reload,
            icon = Icons.Rounded.Refresh,
        ),
        BrowserActionSpec(
            id = BrowserActionId.SETTINGS.id,
            labelRes = R.string.menu_settings,
            icon = Icons.Rounded.Settings,
            supportsBottomBar = true,
            supportsMenu = true,
            lockedInMenu = true,
        ),
        BrowserActionSpec(
            id = BrowserActionId.MEDIA_PLAYER.id,
            labelRes = R.string.nav_action_media_player,
            icon = Icons.Rounded.MusicNote,
            supportsBottomBar = true,
            supportsMenu = true,
        ),
        BrowserActionSpec(
            id = BrowserActionId.NONE.id,
            labelRes = R.string.nav_action_none,
            icon = Icons.Rounded.Block,
            supportsBottomBar = false,
            supportsMenu = false,
            supportsShortPress = false,
            supportsLongPress = true,
        ),
    )

    private val byId: Map<String, BrowserActionSpec> = allActions.associateBy { it.id }

    private val legacyDefaultBottomBarIds: List<String> = listOf(
        BrowserActionId.BACK.id,
        BrowserActionId.FORWARD.id,
        BrowserActionId.HOME.id,
        BrowserActionId.SAVE_MANGA.id,
        BrowserActionId.TABS.id,
        BrowserActionId.MENU.id,
    )

    private val legacyFiveButtonDefaultIds: List<String> = listOf(
        BrowserActionId.BACK.id,
        BrowserActionId.FORWARD.id,
        BrowserActionId.HOME.id,
        BrowserActionId.TABS.id,
        BrowserActionId.PROCESS_CENTER.id,
    )

    val defaultBottomBarIds: List<String> = listOf(
        BrowserActionId.BACK.id,
        BrowserActionId.FORWARD.id,
        BrowserActionId.HOME.id,
        BrowserActionId.TABS.id,
        BrowserActionId.PROCESS_CENTER.id,
        BrowserActionId.MENU.id,
    )

    val defaultMenuIds: List<String> = listOf(
        BrowserActionId.SAVE_MANGA.id,
        BrowserActionId.LIBRARY.id,
        BrowserActionId.PROCESS_CENTER.id,
        BrowserActionId.BOOKMARKS.id,
        BrowserActionId.HISTORY.id,
        BrowserActionId.DOWNLOADS.id,
        BrowserActionId.DESKTOP_MODE.id,
        BrowserActionId.ADBLOCK.id,
        BrowserActionId.SETTINGS.id,
    )

    val defaultShortPressActions: Map<String, String> = mapOf(
        BrowserActionId.BACK.id to BrowserActionId.BACK.id,
        BrowserActionId.FORWARD.id to BrowserActionId.FORWARD.id,
        BrowserActionId.HOME.id to BrowserActionId.HOME.id,
        BrowserActionId.TABS.id to BrowserActionId.TABS.id,
        BrowserActionId.PROCESS_CENTER.id to BrowserActionId.PROCESS_CENTER.id,
        BrowserActionId.MENU.id to BrowserActionId.MENU.id,
    )

    val defaultLongPressActions: Map<String, String> = mapOf(
        BrowserActionId.BACK.id to BrowserActionId.NONE.id,
        BrowserActionId.FORWARD.id to BrowserActionId.NONE.id,
        BrowserActionId.HOME.id to BrowserActionId.NONE.id,
        BrowserActionId.TABS.id to BrowserActionId.NONE.id,
        BrowserActionId.PROCESS_CENTER.id to BrowserActionId.NONE.id,
        BrowserActionId.MENU.id to BrowserActionId.NONE.id,
    )

    fun find(id: String): BrowserActionSpec? = byId[id]

    fun defaultShortPressFor(buttonId: String): String =
        defaultShortPressActions[buttonId] ?: buttonId

    fun defaultLongPressFor(buttonId: String): String =
        defaultLongPressActions[buttonId] ?: BrowserActionId.NONE.id

    fun defaultDisplayModeFor(buttonId: String): NavItemDisplayMode = when (buttonId) {
        BrowserActionId.PROCESS_CENTER.id -> NavItemDisplayMode.MINI_WIDGET
        BrowserActionId.MEDIA_PLAYER.id -> NavItemDisplayMode.MINI_WIDGET
        else -> NavItemDisplayMode.ICON_ONLY
    }

    fun shortPressCandidates(actions: List<BrowserActionSpec> = allActions): List<BrowserActionSpec> =
        actions.filter { it.isAvailable && it.supportsShortPress }

    fun longPressCandidates(actions: List<BrowserActionSpec> = allActions): List<BrowserActionSpec> =
        actions.filter { it.isAvailable && it.supportsLongPress }

    fun isLegacyDefaultBottomBar(bottomBarIds: List<String>): Boolean =
        bottomBarIds == legacyDefaultBottomBarIds || bottomBarIds == legacyFiveButtonDefaultIds

    fun defaultConfig(): BrowserCustomLayoutConfig = BrowserCustomLayoutConfig(
        bottomBarIds = defaultBottomBarIds,
        menuIds = defaultMenuIds,
        shortPressActions = defaultShortPressActions.filterKeys { it in defaultBottomBarIds },
        longPressActions = defaultLongPressActions.filterKeys { it in defaultBottomBarIds },
    )
}

data class BrowserCustomLayoutConfig(
    val bottomBarIds: List<String>,
    val menuIds: List<String>,
    val shortPressActions: Map<String, String> = emptyMap(),
    val longPressActions: Map<String, String> = emptyMap(),
    val displayModes: Map<String, NavItemDisplayMode> = emptyMap(),
) {
    fun shortPressActionFor(buttonId: String): String =
        shortPressActions[buttonId] ?: BrowserActionRegistry.defaultShortPressFor(buttonId)

    fun longPressActionFor(buttonId: String): String =
        longPressActions[buttonId] ?: BrowserActionRegistry.defaultLongPressFor(buttonId)

    fun displayModeFor(buttonId: String): NavItemDisplayMode =
        displayModes[buttonId] ?: BrowserActionRegistry.defaultDisplayModeFor(buttonId)

    fun encode(): String {
        val b = bottomBarIds.joinToString(",")
        val m = menuIds.joinToString(",")
        val sp = bottomBarIds.joinToString(",") { id ->
            "$id:${shortPressActionFor(id)}"
        }
        val lp = bottomBarIds.joinToString(",") { id ->
            "$id:${longPressActionFor(id)}"
        }
        val customDisplayModes = bottomBarIds.mapNotNull { id ->
            val mode = displayModeFor(id)
            if (mode != BrowserActionRegistry.defaultDisplayModeFor(id)) "$id:${mode.id}" else null
        }
        return if (customDisplayModes.isEmpty()) {
            "v2|b=$b|m=$m|sp=$sp|lp=$lp"
        } else {
            "v2|b=$b|m=$m|sp=$sp|lp=$lp|dm=${customDisplayModes.joinToString(",")}"
        }
    }

    companion object {
        fun decode(
            raw: String?,
            actions: List<BrowserActionSpec> = BrowserActionRegistry.allActions,
        ): BrowserCustomLayoutConfig = decodeWithReport(raw, actions).config

        fun decodeWithReport(
            raw: String?,
            actions: List<BrowserActionSpec> = BrowserActionRegistry.allActions,
        ): SmartNavDecodeResult {
            val manager = BrowserCustomLayoutManager(actions)
            if (raw.isNullOrBlank()) {
                return SmartNavDecodeResult(config = manager.resetToDefaults())
            }

            val byId = actions.associateBy { it.id }
            val warnings = mutableListOf<String>()
            val trimmed = raw.trim()
            val isV2 = trimmed.startsWith("v2|")
            val isV1Keyed = trimmed.startsWith("v1|")

            var bottom: List<String>? = null
            var menu: List<String>? = null
            val shortMap = LinkedHashMap<String, String>()
            val longMap = LinkedHashMap<String, String>()
            val displayModeMap = LinkedHashMap<String, NavItemDisplayMode>()
            var migratedFromLegacy = false

            if (isV2 || isV1Keyed) {
                if (isV1Keyed) {
                    migratedFromLegacy = true
                }
                trimmed.split("|").forEach { part ->
                    when {
                        part.startsWith("b=") -> {
                            val content = part.removePrefix("b=")
                            bottom = if (content.isBlank()) emptyList() else content.split(",").filter { it.isNotBlank() }
                        }
                        part.startsWith("m=") -> {
                            val content = part.removePrefix("m=")
                            menu = if (content.isBlank()) emptyList() else content.split(",").filter { it.isNotBlank() }
                        }
                        part.startsWith("sp=") -> {
                            part.removePrefix("sp=").split(",").forEach { entry ->
                                val pair = entry.split(":")
                                if (pair.size == 2 && pair[0].isNotBlank() && pair[1].isNotBlank()) {
                                    shortMap[pair[0]] = pair[1]
                                }
                            }
                        }
                        part.startsWith("lp=") -> {
                            part.removePrefix("lp=").split(",").forEach { entry ->
                                val pair = entry.split(":")
                                if (pair.size == 2 && pair[0].isNotBlank() && pair[1].isNotBlank()) {
                                    longMap[pair[0]] = pair[1]
                                }
                            }
                        }
                        part.startsWith("dm=") -> {
                            part.removePrefix("dm=").split(",").forEach { entry ->
                                val pair = entry.split(":")
                                if (pair.size == 2 && pair[0].isNotBlank() && pair[1].isNotBlank()) {
                                    val mode = NavItemDisplayMode.fromId(pair[1])
                                    if (mode != BrowserActionRegistry.defaultDisplayModeFor(pair[0])) {
                                        displayModeMap[pair[0]] = mode
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (trimmed.contains("|")) {
                // Legacy unversioned "bottom,ids|menu,ids" format
                migratedFromLegacy = true
                val sections = trimmed.split("|")
                bottom = sections.getOrNull(0)?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }
                menu = sections.getOrNull(1)?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }
            } else {
                warnings += "Unrecognized layout format; restored Smart Navigation defaults."
                return SmartNavDecodeResult(config = manager.resetToDefaults(), warnings = warnings)
            }

            val base = manager.resetToDefaults()
            val resolvedBottom = when {
                bottom == null -> base.bottomBarIds
                migratedFromLegacy && BrowserActionRegistry.isLegacyDefaultBottomBar(bottom) -> {
                    warnings += "Legacy default bottom bar migrated to 6-button Smart Navigation layout."
                    base.bottomBarIds
                }
                else -> bottom
            }
            val resolvedMenu = menu ?: base.menuIds

            resolvedBottom.forEach { id ->
                val spec = byId[id]
                if (spec == null || !spec.isAvailable || !spec.supportsBottomBar) {
                    warnings += "Skipped unavailable bottom bar action: $id"
                }
            }
            resolvedMenu.forEach { id ->
                val spec = byId[id]
                if (spec == null || !spec.isAvailable || !spec.supportsMenu) {
                    warnings += "Skipped unavailable menu action: $id"
                }
            }
            shortMap.forEach { (btn, act) ->
                val spec = byId[act]
                if (spec == null || !spec.isAvailable || !spec.supportsShortPress) {
                    warnings += "Reset invalid short-press action '$act' on button '$btn'."
                }
            }
            longMap.forEach { (btn, act) ->
                val spec = byId[act]
                if (spec == null || !spec.isAvailable || !spec.supportsLongPress) {
                    warnings += "Reset invalid long-press action '$act' on button '$btn'."
                }
            }

            if (migratedFromLegacy && warnings.none { it.contains("migrated") }) {
                warnings += "Legacy layout migrated with default Smart Press actions."
            }

            val sanitized = manager.sanitize(
                BrowserCustomLayoutConfig(
                    bottomBarIds = resolvedBottom,
                    menuIds = resolvedMenu,
                    shortPressActions = shortMap,
                    longPressActions = longMap,
                    displayModes = displayModeMap,
                ),
            )
            return SmartNavDecodeResult(
                config = sanitized,
                warnings = warnings,
                migratedFromLegacy = migratedFromLegacy,
            )
        }
    }
}

class BrowserCustomLayoutManager(
    private val actions: List<BrowserActionSpec> = BrowserActionRegistry.allActions,
) {
    private val byId = actions.associateBy { it.id }

    fun resetToDefaults(): BrowserCustomLayoutConfig = sanitize(
        BrowserCustomLayoutConfig(
            bottomBarIds = BrowserActionRegistry.defaultBottomBarIds,
            menuIds = BrowserActionRegistry.defaultMenuIds,
            shortPressActions = BrowserActionRegistry.defaultShortPressActions,
            longPressActions = BrowserActionRegistry.defaultLongPressActions,
        ),
    )

    fun sanitize(config: BrowserCustomLayoutConfig): BrowserCustomLayoutConfig {
        val lockedBottomIds = actions.filter { it.isAvailable && it.supportsBottomBar && it.lockedInBottomBar }.map { it.id }
        val lockedMenuIds = actions.filter { it.isAvailable && it.supportsMenu && it.lockedInMenu }.map { it.id }

        val cleanBottom = config.bottomBarIds
            .filter { id -> byId[id]?.let { it.isAvailable && it.supportsBottomBar } == true }
            .distinct()
            .toMutableList()
        lockedBottomIds.forEach { lockedId ->
            if (lockedId !in cleanBottom) {
                cleanBottom.add(lockedId)
            }
        }
        while (cleanBottom.size > BrowserActionRegistry.MAX_BOTTOM_BAR_BUTTONS) {
            val dropIdx = cleanBottom.indexOfLast { it !in lockedBottomIds }
            if (dropIdx >= 0) {
                cleanBottom.removeAt(dropIdx)
            } else {
                break
            }
        }

        val cleanMenu = config.menuIds
            .filter { id -> byId[id]?.let { it.isAvailable && it.supportsMenu } == true }
            .distinct()
            .toMutableList()
        lockedMenuIds.forEach { lockedId ->
            if (lockedId !in cleanMenu) {
                cleanMenu.add(lockedId)
            }
        }

        val cleanShort = LinkedHashMap<String, String>()
        val cleanLong = LinkedHashMap<String, String>()
        cleanBottom.forEach { buttonId ->
            val shortCandidate = config.shortPressActions[buttonId]
                ?: BrowserActionRegistry.defaultShortPressFor(buttonId)
            val shortSpec = byId[shortCandidate]
            cleanShort[buttonId] = if (shortSpec != null && shortSpec.isAvailable && shortSpec.supportsShortPress) {
                shortSpec.id
            } else {
                buttonId
            }

            val longCandidate = config.longPressActions[buttonId]
                ?: BrowserActionRegistry.defaultLongPressFor(buttonId)
            val longSpec = byId[longCandidate]
            cleanLong[buttonId] = if (longSpec != null && longSpec.isAvailable && longSpec.supportsLongPress) {
                longSpec.id
            } else {
                val fallback = BrowserActionRegistry.defaultLongPressFor(buttonId)
                val fallbackSpec = byId[fallback]
                if (fallbackSpec != null && fallbackSpec.isAvailable && fallbackSpec.supportsLongPress) {
                    fallback
                } else {
                    BrowserActionId.NONE.id
                }
            }
        }

        val cleanDisplayModes = config.displayModes.filter { (id, mode) ->
            id in cleanBottom && mode != BrowserActionRegistry.defaultDisplayModeFor(id)
        }
        return BrowserCustomLayoutConfig(
            bottomBarIds = cleanBottom,
            menuIds = cleanMenu,
            shortPressActions = cleanShort,
            longPressActions = cleanLong,
            displayModes = cleanDisplayModes,
        )
    }

    fun setDisplayMode(
        config: BrowserCustomLayoutConfig,
        buttonId: String,
        mode: NavItemDisplayMode,
    ): BrowserCustomLayoutConfig {
        if (buttonId !in config.bottomBarIds) return sanitize(config)
        // Presentation changes are strictly decoupled from shortPressActions / longPressActions.
        val updatedModes = if (mode == BrowserActionRegistry.defaultDisplayModeFor(buttonId)) {
            config.displayModes - buttonId
        } else {
            config.displayModes + (buttonId to mode)
        }
        return sanitize(config.copy(displayModes = updatedModes))
    }

    fun availableForBottomBar(config: BrowserCustomLayoutConfig): List<BrowserActionSpec> {
        val active = config.bottomBarIds.toSet()
        return actions.filter { it.isAvailable && it.supportsBottomBar && it.id !in active }
    }

    fun availableForMenu(config: BrowserCustomLayoutConfig): List<BrowserActionSpec> {
        val active = config.menuIds.toSet()
        return actions.filter { it.isAvailable && it.supportsMenu && it.id !in active }
    }

    fun availableShortPressActions(): List<BrowserActionSpec> =
        BrowserActionRegistry.shortPressCandidates(actions)

    fun availableLongPressActions(): List<BrowserActionSpec> =
        BrowserActionRegistry.longPressCandidates(actions)

    fun setShortPressAction(
        config: BrowserCustomLayoutConfig,
        buttonId: String,
        actionId: String,
    ): BrowserCustomLayoutConfig {
        val spec = byId[actionId] ?: return sanitize(config)
        if (!spec.isAvailable || !spec.supportsShortPress || buttonId !in config.bottomBarIds) {
            return sanitize(config)
        }
        return sanitize(config.copy(shortPressActions = config.shortPressActions + (buttonId to actionId)))
    }

    fun setLongPressAction(
        config: BrowserCustomLayoutConfig,
        buttonId: String,
        actionId: String,
    ): BrowserCustomLayoutConfig {
        val spec = byId[actionId] ?: return sanitize(config)
        if (!spec.isAvailable || !spec.supportsLongPress || buttonId !in config.bottomBarIds) {
            return sanitize(config)
        }
        return sanitize(config.copy(longPressActions = config.longPressActions + (buttonId to actionId)))
    }

    fun canAddToBottomBar(config: BrowserCustomLayoutConfig, actionId: String): Boolean {
        val spec = byId[actionId] ?: return false
        return spec.isAvailable &&
            spec.supportsBottomBar &&
            actionId !in config.bottomBarIds &&
            config.bottomBarIds.size < BrowserActionRegistry.MAX_BOTTOM_BAR_BUTTONS
    }

    fun addToBottomBar(config: BrowserCustomLayoutConfig, actionId: String): BrowserCustomLayoutConfig {
        if (!canAddToBottomBar(config, actionId)) return sanitize(config)
        return sanitize(
            config.copy(
                bottomBarIds = config.bottomBarIds + actionId,
                shortPressActions = config.shortPressActions + (actionId to BrowserActionRegistry.defaultShortPressFor(actionId)),
                longPressActions = config.longPressActions + (actionId to BrowserActionRegistry.defaultLongPressFor(actionId)),
            ),
        )
    }

    fun removeFromBottomBar(config: BrowserCustomLayoutConfig, actionId: String): BrowserCustomLayoutConfig {
        if (byId[actionId]?.lockedInBottomBar == true) return sanitize(config)
        return sanitize(
            config.copy(
                bottomBarIds = config.bottomBarIds.filterNot { it == actionId },
                shortPressActions = config.shortPressActions - actionId,
                longPressActions = config.longPressActions - actionId,
            ),
        )
    }

    fun reorderBottomBar(
        config: BrowserCustomLayoutConfig,
        fromIndex: Int,
        toIndex: Int,
    ): BrowserCustomLayoutConfig {
        val list = config.bottomBarIds.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) {
            return sanitize(config)
        }
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        return sanitize(config.copy(bottomBarIds = list))
    }

    fun addToMenu(config: BrowserCustomLayoutConfig, actionId: String): BrowserCustomLayoutConfig {
        val spec = byId[actionId] ?: return sanitize(config)
        if (!spec.isAvailable || !spec.supportsMenu || actionId in config.menuIds) return sanitize(config)
        return sanitize(config.copy(menuIds = config.menuIds + actionId))
    }

    fun removeFromMenu(config: BrowserCustomLayoutConfig, actionId: String): BrowserCustomLayoutConfig {
        if (byId[actionId]?.lockedInMenu == true) return sanitize(config)
        return sanitize(config.copy(menuIds = config.menuIds.filterNot { it == actionId }))
    }

    fun reorderMenu(
        config: BrowserCustomLayoutConfig,
        fromIndex: Int,
        toIndex: Int,
    ): BrowserCustomLayoutConfig {
        val list = config.menuIds.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) {
            return sanitize(config)
        }
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        return sanitize(config.copy(menuIds = list))
    }
}
