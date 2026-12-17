package com.example.browser

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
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
    val lockedInBottomBar: Boolean = false,
    val lockedInMenu: Boolean = false,
)

object BrowserActionRegistry {
    const val MAX_BOTTOM_BAR_BUTTONS = 6

    /**
     * Single source of truth for every browser action.
     * Adding a new feature here automatically surfaces it in Custom Layout's available list.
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
            id = BrowserActionId.SAVE_MANGA.id,
            labelRes = R.string.manga_save_button,
            icon = Icons.Rounded.CollectionsBookmark,
        ),
        BrowserActionSpec(
            id = BrowserActionId.TABS.id,
            labelRes = R.string.cd_tabs,
            icon = Icons.Rounded.FilterNone,
        ),
        BrowserActionSpec(
            id = BrowserActionId.MENU.id,
            labelRes = R.string.cd_menu,
            icon = Icons.Rounded.MoreVert,
            supportsBottomBar = true,
            supportsMenu = false,
            lockedInBottomBar = true,
        ),
        BrowserActionSpec(
            id = BrowserActionId.LIBRARY.id,
            labelRes = R.string.menu_library,
            icon = Icons.Rounded.LibraryBooks,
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
    )

    private val byId: Map<String, BrowserActionSpec> = allActions.associateBy { it.id }

    fun find(id: String): BrowserActionSpec? = byId[id]

    fun defaultConfig(): BrowserCustomLayoutConfig = BrowserCustomLayoutConfig(
        bottomBarIds = listOf(
            BrowserActionId.BACK.id,
            BrowserActionId.FORWARD.id,
            BrowserActionId.HOME.id,
            BrowserActionId.SAVE_MANGA.id,
            BrowserActionId.TABS.id,
            BrowserActionId.MENU.id,
        ),
        menuIds = listOf(
            BrowserActionId.SAVE_MANGA.id,
            BrowserActionId.LIBRARY.id,
            BrowserActionId.BOOKMARKS.id,
            BrowserActionId.HISTORY.id,
            BrowserActionId.DOWNLOADS.id,
            BrowserActionId.DESKTOP_MODE.id,
            BrowserActionId.ADBLOCK.id,
            BrowserActionId.SETTINGS.id,
        ),
    )
}

data class BrowserCustomLayoutConfig(
    val bottomBarIds: List<String>,
    val menuIds: List<String>,
) {
    fun encode(): String = "v1|b=${bottomBarIds.joinToString(",")}|m=${menuIds.joinToString(",")}"

    companion object {
        fun decode(
            raw: String?,
            actions: List<BrowserActionSpec> = BrowserActionRegistry.allActions,
        ): BrowserCustomLayoutConfig {
            if (raw.isNullOrBlank()) {
                return BrowserCustomLayoutManager(actions).resetToDefaults()
            }
            var bottom: List<String>? = null
            var menu: List<String>? = null
            raw.split("|").forEach { part ->
                when {
                    part.startsWith("b=") -> {
                        val content = part.removePrefix("b=")
                        bottom = if (content.isBlank()) emptyList() else content.split(",")
                    }

                    part.startsWith("m=") -> {
                        val content = part.removePrefix("m=")
                        menu = if (content.isBlank()) emptyList() else content.split(",")
                    }
                }
            }
            val base = BrowserCustomLayoutManager(actions).resetToDefaults()
            val candidate = BrowserCustomLayoutConfig(
                bottomBarIds = bottom ?: base.bottomBarIds,
                menuIds = menu ?: base.menuIds,
            )
            return BrowserCustomLayoutManager(actions).sanitize(candidate)
        }
    }
}

class BrowserCustomLayoutManager(
    private val actions: List<BrowserActionSpec> = BrowserActionRegistry.allActions,
) {
    private val byId = actions.associateBy { it.id }

    fun resetToDefaults(): BrowserCustomLayoutConfig {
        val base = BrowserCustomLayoutConfig(
            bottomBarIds = listOf(
                BrowserActionId.BACK.id,
                BrowserActionId.FORWARD.id,
                BrowserActionId.HOME.id,
                BrowserActionId.SAVE_MANGA.id,
                BrowserActionId.TABS.id,
                BrowserActionId.MENU.id,
            ),
            menuIds = listOf(
                BrowserActionId.SAVE_MANGA.id,
                BrowserActionId.LIBRARY.id,
                BrowserActionId.BOOKMARKS.id,
                BrowserActionId.HISTORY.id,
                BrowserActionId.DOWNLOADS.id,
                BrowserActionId.DESKTOP_MODE.id,
                BrowserActionId.ADBLOCK.id,
                BrowserActionId.SETTINGS.id,
            ),
        )
        return sanitize(base)
    }

    fun sanitize(config: BrowserCustomLayoutConfig): BrowserCustomLayoutConfig {
        val lockedBottomIds = actions.filter { it.supportsBottomBar && it.lockedInBottomBar }.map { it.id }
        val lockedMenuIds = actions.filter { it.supportsMenu && it.lockedInMenu }.map { it.id }

        val cleanBottom = config.bottomBarIds
            .filter { id -> byId[id]?.supportsBottomBar == true }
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
            .filter { id -> byId[id]?.supportsMenu == true }
            .distinct()
            .toMutableList()
        lockedMenuIds.forEach { lockedId ->
            if (lockedId !in cleanMenu) {
                cleanMenu.add(lockedId)
            }
        }

        return BrowserCustomLayoutConfig(
            bottomBarIds = cleanBottom,
            menuIds = cleanMenu,
        )
    }

    fun availableForBottomBar(config: BrowserCustomLayoutConfig): List<BrowserActionSpec> {
        val active = config.bottomBarIds.toSet()
        return actions.filter { it.supportsBottomBar && it.id !in active }
    }

    fun availableForMenu(config: BrowserCustomLayoutConfig): List<BrowserActionSpec> {
        val active = config.menuIds.toSet()
        return actions.filter { it.supportsMenu && it.id !in active }
    }

    fun canAddToBottomBar(config: BrowserCustomLayoutConfig, actionId: String): Boolean {
        val spec = byId[actionId] ?: return false
        return spec.supportsBottomBar &&
            actionId !in config.bottomBarIds &&
            config.bottomBarIds.size < BrowserActionRegistry.MAX_BOTTOM_BAR_BUTTONS
    }

    fun addToBottomBar(config: BrowserCustomLayoutConfig, actionId: String): BrowserCustomLayoutConfig {
        if (!canAddToBottomBar(config, actionId)) return sanitize(config)
        return sanitize(config.copy(bottomBarIds = config.bottomBarIds + actionId))
    }

    fun removeFromBottomBar(config: BrowserCustomLayoutConfig, actionId: String): BrowserCustomLayoutConfig {
        if (byId[actionId]?.lockedInBottomBar == true) return sanitize(config)
        return sanitize(config.copy(bottomBarIds = config.bottomBarIds.filterNot { it == actionId }))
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
        if (!spec.supportsMenu || actionId in config.menuIds) return sanitize(config)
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
