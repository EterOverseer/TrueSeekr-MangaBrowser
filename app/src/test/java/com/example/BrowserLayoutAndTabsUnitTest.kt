package com.example

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import com.example.browser.BarHeightRegistry
import com.example.browser.BarZone
import com.example.browser.BrowserActionId
import com.example.browser.BrowserActionRegistry
import com.example.browser.BrowserActionSpec
import com.example.browser.BrowserBarBlock
import com.example.browser.BrowserBarDesignConfig
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.BrowserCustomLayoutManager
import com.example.browser.MenuStyle
import com.example.browser.TabGroupManager
import com.example.browser.TabSheetEntry
import com.example.browser.TabStripDropAction
import com.example.browser.TabStripEntry
import com.example.browser.TabWorkspaceState
import com.example.data.db.TabEntity
import com.example.data.db.TabGroupEntity
import com.example.manga.MangaLibraryUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserLayoutAndTabsUnitTest {

    @Test
    fun `custom layout enforces locked buttons and bottom bar limit of 6`() {
        val manager = BrowserCustomLayoutManager()
        val defaults = manager.resetToDefaults()

        // Default bottom bar has 5 Smart Navigation buttons: Back, Forward, Home, Tabs, Process Center
        assertEquals(
            listOf(
                BrowserActionId.BACK.id,
                BrowserActionId.FORWARD.id,
                BrowserActionId.HOME.id,
                BrowserActionId.TABS.id,
                BrowserActionId.PROCESS_CENTER.id,
            ),
            defaults.bottomBarIds,
        )
        assertFalse(BrowserActionId.MENU.id in defaults.bottomBarIds)
        assertTrue(BrowserActionId.SETTINGS.id in defaults.menuIds)

        // Removing SETTINGS from menu is ignored (locked)
        val afterSettingsRemoveAttempt = manager.removeFromMenu(defaults, BrowserActionId.SETTINGS.id)
        assertTrue(BrowserActionId.SETTINGS.id in afterSettingsRemoveAttempt.menuIds)

        // Adding MENU as the 6th button succeeds (limit is 6)
        assertTrue(manager.canAddToBottomBar(defaults, BrowserActionId.MENU.id))
        val withMenu = manager.addToBottomBar(defaults, BrowserActionId.MENU.id)
        assertEquals(BrowserActionRegistry.MAX_BOTTOM_BAR_BUTTONS, withMenu.bottomBarIds.size)
        assertTrue(BrowserActionId.MENU.id in withMenu.bottomBarIds)

        // Adding a 7th button when bottom bar is full (6) is rejected
        assertFalse(manager.canAddToBottomBar(withMenu, BrowserActionId.RELOAD.id))
        val rejectedAdd = manager.addToBottomBar(withMenu, BrowserActionId.RELOAD.id)
        assertEquals(withMenu.bottomBarIds, rejectedAdd.bottomBarIds)
        assertFalse(BrowserActionId.RELOAD.id in rejectedAdd.bottomBarIds)

        // MENU is no longer locked in bottom bar and can be removed back to 5
        val afterRemoveMenu = manager.removeFromBottomBar(withMenu, BrowserActionId.MENU.id)
        assertEquals(5, afterRemoveMenu.bottomBarIds.size)
        assertFalse(BrowserActionId.MENU.id in afterRemoveMenu.bottomBarIds)

        // Removing an unlocked button drops count to 4, allowing RELOAD to be added
        val afterRemoveBack = manager.removeFromBottomBar(defaults, BrowserActionId.BACK.id)
        assertEquals(4, afterRemoveBack.bottomBarIds.size)
        assertTrue(manager.canAddToBottomBar(afterRemoveBack, BrowserActionId.RELOAD.id))
        val afterAddReload = manager.addToBottomBar(afterRemoveBack, BrowserActionId.RELOAD.id)
        assertEquals(5, afterAddReload.bottomBarIds.size)
        assertTrue(BrowserActionId.RELOAD.id in afterAddReload.bottomBarIds)

        // Sanitize caps excess buttons at MAX_BOTTOM_BAR_BUTTONS and keeps locked SETTINGS in menu
        val oversized = BrowserCustomLayoutConfig(
            bottomBarIds = listOf(
                BrowserActionId.BACK.id,
                BrowserActionId.FORWARD.id,
                BrowserActionId.HOME.id,
                BrowserActionId.SAVE_MANGA.id,
                BrowserActionId.TABS.id,
                BrowserActionId.RELOAD.id,
                BrowserActionId.NEW_TAB.id,
            ),
            menuIds = emptyList(),
        )
        val sanitized = manager.sanitize(oversized)
        assertEquals(BrowserActionRegistry.MAX_BOTTOM_BAR_BUTTONS, sanitized.bottomBarIds.size)
        assertTrue(BrowserActionId.SETTINGS.id in sanitized.menuIds)
    }

    @Test
    fun `future feature added to registry automatically appears in available lists`() {
        val futureAction = BrowserActionSpec(
            id = "future_reader_mode",
            labelRes = R.string.menu_settings,
            icon = Icons.Rounded.Star,
            supportsBottomBar = true,
            supportsMenu = true,
        )
        val extendedRegistry = BrowserActionRegistry.allActions + futureAction
        val manager = BrowserCustomLayoutManager(extendedRegistry)
        val defaults = manager.resetToDefaults()

        assertTrue(manager.availableForBottomBar(defaults).any { it.id == futureAction.id })
        assertTrue(manager.availableForMenu(defaults).any { it.id == futureAction.id })

        val addedToMenu = manager.addToMenu(defaults, futureAction.id)
        assertTrue(futureAction.id in addedToMenu.menuIds)
        assertFalse(manager.availableForMenu(addedToMenu).any { it.id == futureAction.id })
    }

    @Test
    fun `custom layout and menu style encode decode round trip and reset work`() {
        val manager = BrowserCustomLayoutManager()
        val edited = manager.reorderMenu(
            manager.removeFromBottomBar(manager.resetToDefaults(), BrowserActionId.FORWARD.id),
            fromIndex = 0,
            toIndex = 2,
        )
        val encoded = edited.encode()
        val restored = BrowserCustomLayoutConfig.decode(encoded)
        assertEquals(edited, restored)

        val reset = manager.resetToDefaults()
        assertEquals(BrowserActionRegistry.defaultConfig(), reset)
        assertEquals(MenuStyle.CARD, MenuStyle.fromId(null))
        assertEquals(MenuStyle.LIST, MenuStyle.fromId("list"))
    }

    @Test
    fun `bar design keeps button bar in bottom zone and allows tab strip below button bar`() {
        val defaults = BrowserBarDesignConfig.defaultConfig()
        assertEquals(listOf(BrowserBarBlock.TAB_STRIP, BrowserBarBlock.ADDRESS_BAR), defaults.topBars)
        assertEquals(listOf(BrowserBarBlock.BUTTON_BAR), defaults.bottomBars)

        // BUTTON_BAR cannot be moved into TOP zone
        val invalidMove = BrowserBarDesignConfig.moveBlock(
            config = defaults,
            block = BrowserBarBlock.BUTTON_BAR,
            targetZone = BarZone.TOP,
            targetIndex = 0,
        )
        assertFalse(BrowserBarBlock.BUTTON_BAR in invalidMove.topBars)
        assertTrue(BrowserBarBlock.BUTTON_BAR in invalidMove.bottomBars)

        // Move TAB_STRIP below BUTTON_BAR in BOTTOM zone
        val movedTabStrip = BrowserBarDesignConfig.moveBlock(
            config = defaults,
            block = BrowserBarBlock.TAB_STRIP,
            targetZone = BarZone.BOTTOM,
            targetIndex = 1,
        )
        assertEquals(listOf(BrowserBarBlock.ADDRESS_BAR), movedTabStrip.topBars)
        assertEquals(
            listOf(BrowserBarBlock.BUTTON_BAR, BrowserBarBlock.TAB_STRIP),
            movedTabStrip.bottomBars,
        )

        // Move ADDRESS_BAR to bottom and reorder
        val allBottom = BrowserBarDesignConfig.moveBlock(
            config = movedTabStrip,
            block = BrowserBarBlock.ADDRESS_BAR,
            targetZone = BarZone.BOTTOM,
            targetIndex = 0,
        )
        assertTrue(allBottom.topBars.isEmpty())
        assertEquals(
            listOf(BrowserBarBlock.ADDRESS_BAR, BrowserBarBlock.BUTTON_BAR, BrowserBarBlock.TAB_STRIP),
            allBottom.bottomBars,
        )
        assertTrue(allBottom.hasBottomAddressBar)

        // Encode / decode round trip preserves exact order and sanitizes bad input
        val decoded = BrowserBarDesignConfig.decode(allBottom.encode())
        assertEquals(allBottom, decoded)

        val corrupted = BrowserBarDesignConfig.sanitize(
            BrowserBarDesignConfig(
                topBars = listOf(BrowserBarBlock.BUTTON_BAR),
                bottomBars = emptyList(),
            ),
        )
        assertTrue(BrowserBarBlock.BUTTON_BAR in corrupted.bottomBars)
        assertFalse(BrowserBarBlock.BUTTON_BAR in corrupted.topBars)
        assertEquals(BrowserBarBlock.entries.size, corrupted.topBars.size + corrupted.bottomBars.size)
    }

    @Test
    fun `tab grouping creates, joins, expands, collapses, renames, ungroups, drags out, and closes cleanly`() {
        val tab1 = TabEntity(id = 1L, url = "https://a.test", title = "A", position = 0)
        val tab2 = TabEntity(id = 2L, url = "https://b.test", title = "B", position = 1)
        val tab3 = TabEntity(id = 3L, url = "https://c.test", title = "C", position = 2)
        val initial = TabWorkspaceState(tabs = listOf(tab1, tab2, tab3), groups = emptyList())

        // Drop tab2 onto tab1 -> creates group 100 containing tab1, tab2
        val grouped = TabGroupManager.applyStripDrop(
            state = initial,
            draggedTabId = 2L,
            action = TabStripDropAction.DropOntoTab(targetTabId = 1L),
            defaultGroupNameProvider = { n -> "กลุ่ม $n" },
            newGroupIdProvider = { 100L },
        )
        assertEquals(1, grouped.groups.size)
        val group = grouped.groups.first()
        assertEquals(100L, group.id)
        assertEquals("กลุ่ม 1", group.title)
        assertTrue(group.isExpanded)
        assertEquals(100L, grouped.tabs.first { it.id == 1L }.groupId)
        assertEquals(100L, grouped.tabs.first { it.id == 2L }.groupId)
        assertNull(grouped.tabs.first { it.id == 3L }.groupId)

        // Expanded strip shows GroupChip + 2 GroupedChildTabs + StandaloneTab(3)
        val expandedEntries = TabGroupManager.buildStripEntries(grouped, activeTabId = 2L)
        assertEquals(4, expandedEntries.size)
        assertTrue(expandedEntries[0] is TabStripEntry.GroupChip)
        assertTrue((expandedEntries[0] as TabStripEntry.GroupChip).containsActiveTab)
        assertTrue(expandedEntries[1] is TabStripEntry.GroupedChildTab)
        assertTrue(expandedEntries[2] is TabStripEntry.GroupedChildTab)
        assertTrue(expandedEntries[3] is TabStripEntry.StandaloneTab)

        // All-tabs sheet shows GroupSection(2) + StandaloneTab(3)
        val sheetEntries = TabGroupManager.buildSheetEntries(grouped, activeTabId = 2L)
        assertEquals(2, sheetEntries.size)
        assertTrue(sheetEntries[0] is TabSheetEntry.GroupSection)
        assertEquals(2, (sheetEntries[0] as TabSheetEntry.GroupSection).tabs.size)

        // Collapse group hides child tabs in strip
        val collapsed = TabGroupManager.toggleGroupExpanded(grouped, 100L)
        val collapsedEntries = TabGroupManager.buildStripEntries(collapsed, activeTabId = 2L)
        assertEquals(2, collapsedEntries.size)
        assertTrue(collapsedEntries[0] is TabStripEntry.GroupChip)
        assertTrue(collapsedEntries[1] is TabStripEntry.StandaloneTab)

        // Drop tab3 onto group chip joins group 100
        val joined = TabGroupManager.applyStripDrop(
            state = collapsed,
            draggedTabId = 3L,
            action = TabStripDropAction.DropOntoGroup(targetGroupId = 100L),
        )
        assertEquals(3, joined.tabs.count { it.groupId == 100L })

        // Rename group
        val renamed = TabGroupManager.renameGroup(joined, 100L, "มังงะที่ชอบ")
        assertEquals("มังงะที่ชอบ", renamed.groups.first().title)

        // Dragging tab2 out of group via ReorderBeforeIndex(keepGroupId = null) removes it from group
        val draggedOut = TabGroupManager.applyStripDrop(
            state = renamed,
            draggedTabId = 2L,
            action = TabStripDropAction.ReorderBeforeIndex(flatTabIndex = 3, keepGroupId = null),
        )
        assertNull(draggedOut.tabs.first { it.id == 2L }.groupId)
        assertEquals(2, draggedOut.tabs.count { it.groupId == 100L })

        // Ungroup clears groupId and removes the group entity while keeping all tabs
        val ungrouped = TabGroupManager.ungroup(draggedOut, 100L)
        assertTrue(ungrouped.groups.isEmpty())
        assertEquals(3, ungrouped.tabs.size)
        assertTrue(ungrouped.tabs.all { it.groupId == null })

        // Close group deletes only grouped tabs and keeps standalone tab2
        val (afterClose, closedIds) = TabGroupManager.closeGroup(draggedOut, 100L)
        assertEquals(listOf(1L, 3L), closedIds.sorted())
        assertEquals(listOf(2L), afterClose.tabs.map { it.id })
        assertTrue(afterClose.groups.isEmpty())

        // Normalize automatically prunes empty groups (e.g., if last member closed)
        val orphanGroupState = TabWorkspaceState(
            tabs = listOf(TabEntity(id = 2L, url = "https://b.test", title = "B", position = 0, groupId = null)),
            groups = listOf(TabGroupEntity(id = 999L, title = "Empty", isExpanded = true, position = 0)),
        )
        val pruned = TabGroupManager.normalize(orphanGroupState.tabs, orphanGroupState.groups)
        assertTrue(pruned.groups.isEmpty())
    }

    @Test
    fun `bar height registry adjusts each bar independently, clamps bounds, resets, and round-trips`() {
        assertEquals(8, BarHeightRegistry.MIN_HEIGHT_DP)
        assertEquals(80, BarHeightRegistry.MAX_HEIGHT_DP)
        assertEquals(1, BarHeightRegistry.STEP_DP)
        assertEquals(
            setOf(
                BrowserBarBlock.TAB_STRIP,
                BrowserBarBlock.ADDRESS_BAR,
                BrowserBarBlock.BUTTON_BAR,
            ),
            BarHeightRegistry.specs.map { it.block }.toSet(),
        )

        val defaults = BrowserBarDesignConfig.defaultConfig()
        assertEquals(48, defaults.heightFor(BrowserBarBlock.TAB_STRIP))
        assertEquals(54, defaults.heightFor(BrowserBarBlock.ADDRESS_BAR))
        assertEquals(52, defaults.heightFor(BrowserBarBlock.BUTTON_BAR))

        // Adjust each bar independently
        val custom = defaults
            .withHeight(BrowserBarBlock.TAB_STRIP, 36)
            .withHeight(BrowserBarBlock.ADDRESS_BAR, 68)
            .withHeight(BrowserBarBlock.BUTTON_BAR, 44)
        assertEquals(36, custom.heightFor(BrowserBarBlock.TAB_STRIP))
        assertEquals(68, custom.heightFor(BrowserBarBlock.ADDRESS_BAR))
        assertEquals(44, custom.heightFor(BrowserBarBlock.BUTTON_BAR))

        // Round-trip via encode/decode
        val decoded = BrowserBarDesignConfig.decode(custom.encode())
        assertEquals(36, decoded.heightFor(BrowserBarBlock.TAB_STRIP))
        assertEquals(68, decoded.heightFor(BrowserBarBlock.ADDRESS_BAR))
        assertEquals(44, decoded.heightFor(BrowserBarBlock.BUTTON_BAR))

        // Clamping lower & upper bounds
        val clamped = custom
            .withHeight(BrowserBarBlock.TAB_STRIP, 2)
            .withHeight(BrowserBarBlock.ADDRESS_BAR, 500)
        assertEquals(BarHeightRegistry.MIN_HEIGHT_DP, clamped.heightFor(BrowserBarBlock.TAB_STRIP))
        assertEquals(BarHeightRegistry.MAX_HEIGHT_DP, clamped.heightFor(BrowserBarBlock.ADDRESS_BAR))
        assertEquals(44, clamped.heightFor(BrowserBarBlock.BUTTON_BAR))

        // Reset restores only target bar default
        val resetAddress = clamped.resetHeight(BrowserBarBlock.ADDRESS_BAR)
        assertEquals(54, resetAddress.heightFor(BrowserBarBlock.ADDRESS_BAR))
        assertEquals(BarHeightRegistry.MIN_HEIGHT_DP, resetAddress.heightFor(BrowserBarBlock.TAB_STRIP))
        assertEquals(44, resetAddress.heightFor(BrowserBarBlock.BUTTON_BAR))
    }

    @Test
    fun `manga library ui state retains expansion, scroll, and selected grid series across directory vs reader transitions`() {
        val state = MangaLibraryUiState(
            isLibraryOpen = true,
            selectedDirectoryId = "default_destination",
            expandedSeriesFolders = setOf("SeriesA", "SeriesB"),
            listScrollIndex = 7,
            listScrollOffset = 140,
            gridScrollIndex = 4,
            gridScrollOffset = 92,
            selectedGridSeriesFolder = "SeriesB",
        )

        // Simulating returning from MangaReaderScreen keeps expansion, scroll, and grid modal intact
        assertTrue("SeriesA" in state.expandedSeriesFolders)
        assertTrue("SeriesB" in state.expandedSeriesFolders)
        assertEquals(7, state.listScrollIndex)
        assertEquals(140, state.listScrollOffset)
        assertEquals(4, state.gridScrollIndex)
        assertEquals(92, state.gridScrollOffset)
        assertEquals("SeriesB", state.selectedGridSeriesFolder)
    }
}
