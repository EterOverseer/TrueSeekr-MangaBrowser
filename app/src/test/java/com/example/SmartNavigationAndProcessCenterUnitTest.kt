package com.example

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import com.example.browser.BrowserActionId
import com.example.browser.BrowserActionRegistry
import com.example.browser.BrowserActionSpec
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.BrowserCustomLayoutManager
import com.example.browser.NavigationProfileDefaults
import com.example.browser.NavigationProfileId
import com.example.browser.NavigationProfilesConfig
import com.example.browser.ProcessButtonIndicator
import com.example.browser.computeProcessButtonIndicator
import com.example.data.backup.BackupParseResult
import com.example.data.backup.BackupSettingsRecord
import com.example.data.backup.BackupSettingsRegistry
import com.example.data.backup.BrowserBackupSnapshot
import com.example.data.backup.BrowserDataBackupCodec
import com.example.data.backup.SensitiveBackupGuard
import com.example.data.prefs.BrowserPreferences
import com.example.data.prefs.BrowserSettingsState
import com.example.process.ProcessCenterUiState
import com.example.process.ProcessJobRecord
import com.example.process.ProcessJobStatus
import com.example.process.ProcessJobType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartNavigationAndProcessCenterUnitTest {

    @Test
    fun `action registry default 5 buttons and smart press mappings match specification`() {
        val defaults = BrowserActionRegistry.defaultConfig()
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

        // Default Short Press mappings
        assertEquals(BrowserActionId.BACK.id, defaults.shortPressActionFor(BrowserActionId.BACK.id))
        assertEquals(BrowserActionId.FORWARD.id, defaults.shortPressActionFor(BrowserActionId.FORWARD.id))
        assertEquals(BrowserActionId.HOME.id, defaults.shortPressActionFor(BrowserActionId.HOME.id))
        assertEquals(BrowserActionId.TABS.id, defaults.shortPressActionFor(BrowserActionId.TABS.id))
        assertEquals(
            BrowserActionId.PROCESS_CENTER.id,
            defaults.shortPressActionFor(BrowserActionId.PROCESS_CENTER.id),
        )

        // Default Long Press mappings
        assertEquals(BrowserActionId.HISTORY.id, defaults.longPressActionFor(BrowserActionId.BACK.id))
        assertEquals(
            BrowserActionId.RECENT_PAGES.id,
            defaults.longPressActionFor(BrowserActionId.FORWARD.id),
        )
        assertEquals(BrowserActionId.LIBRARY.id, defaults.longPressActionFor(BrowserActionId.HOME.id))
        assertEquals(BrowserActionId.TAB_GROUPS.id, defaults.longPressActionFor(BrowserActionId.TABS.id))
        assertEquals(
            BrowserActionId.PROCESS_LOGS.id,
            defaults.longPressActionFor(BrowserActionId.PROCESS_CENTER.id),
        )

        // Action IDs must be unique
        val ids = BrowserActionRegistry.allActions.map { it.id }
        assertEquals(ids.size, ids.toSet().size)

        // MENU is unlocked in bottom bar and SETTINGS stays locked in menu
        val menuSpec = BrowserActionRegistry.find(BrowserActionId.MENU.id)
        val settingsSpec = BrowserActionRegistry.find(BrowserActionId.SETTINGS.id)
        assertFalse(menuSpec!!.lockedInBottomBar)
        assertTrue(settingsSpec!!.lockedInMenu)

        // Future unavailable actions are filtered out of candidates
        val unavailableAction = BrowserActionSpec(
            id = "future_unavailable_action",
            labelRes = R.string.menu_settings,
            icon = Icons.Rounded.Bolt,
            supportsBottomBar = true,
            supportsShortPress = true,
            supportsLongPress = true,
            isAvailable = false,
        )
        val manager = BrowserCustomLayoutManager(BrowserActionRegistry.allActions + unavailableAction)
        assertFalse(manager.availableForBottomBar(defaults).any { it.id == unavailableAction.id })
        assertFalse(manager.availableShortPressActions().any { it.id == unavailableAction.id })
        assertFalse(manager.availableLongPressActions().any { it.id == unavailableAction.id })
    }

    @Test
    fun `v2 layout encode decode round trip preserves short long press and none`() {
        val manager = BrowserCustomLayoutManager()
        var config = manager.resetToDefaults()
        config = manager.setShortPressAction(config, BrowserActionId.HOME.id, BrowserActionId.LIBRARY.id)
        config = manager.setLongPressAction(config, BrowserActionId.BACK.id, BrowserActionId.NONE.id)
        config = manager.setLongPressAction(config, BrowserActionId.TABS.id, BrowserActionId.BOOKMARKS.id)

        val encoded = config.encode()
        assertTrue(encoded.startsWith("v2|"))

        val report = BrowserCustomLayoutConfig.decodeWithReport(encoded)
        assertFalse(report.migratedFromLegacy)
        assertTrue(report.warnings.isEmpty())
        assertEquals(config, report.config)
        assertEquals(BrowserActionId.LIBRARY.id, report.config.shortPressActionFor(BrowserActionId.HOME.id))
        assertEquals(BrowserActionId.NONE.id, report.config.longPressActionFor(BrowserActionId.BACK.id))
        assertEquals(BrowserActionId.BOOKMARKS.id, report.config.longPressActionFor(BrowserActionId.TABS.id))
    }

    @Test
    fun `legacy v1 default and customized layouts migrate safely with warnings`() {
        val legacyDefault = "back,forward,home,save_manga,tabs,menu|bookmarks,history,library,settings"
        val defaultReport = BrowserCustomLayoutConfig.decodeWithReport(legacyDefault)
        assertTrue(defaultReport.migratedFromLegacy)
        assertEquals(BrowserActionRegistry.defaultConfig().bottomBarIds, defaultReport.config.bottomBarIds)
        assertEquals(
            BrowserActionId.LIBRARY.id,
            defaultReport.config.longPressActionFor(BrowserActionId.HOME.id),
        )
        assertTrue(defaultReport.warnings.isNotEmpty())

        val legacyCustom = "forward,back,home,tabs,menu|bookmarks,settings"
        val customReport = BrowserCustomLayoutConfig.decodeWithReport(legacyCustom)
        assertTrue(customReport.migratedFromLegacy)
        assertEquals(
            listOf("forward", "back", "home", "tabs", "menu"),
            customReport.config.bottomBarIds,
        )
        assertEquals(
            BrowserActionId.RECENT_PAGES.id,
            customReport.config.longPressActionFor(BrowserActionId.FORWARD.id),
        )
        assertEquals(
            BrowserActionId.HISTORY.id,
            customReport.config.longPressActionFor(BrowserActionId.BACK.id),
        )
    }

    @Test
    fun `unknown action IDs are skipped safely with compatibility warnings`() {
        val raw = "v2|b=back,ghost_btn,home,tabs,process_center|m=settings,missing_menu|sp=home:no_such_short|lp=tabs:no_such_long"
        val report = BrowserCustomLayoutConfig.decodeWithReport(raw)
        assertFalse("ghost_btn" in report.config.bottomBarIds)
        assertFalse("missing_menu" in report.config.menuIds)
        assertEquals(BrowserActionId.HOME.id, report.config.shortPressActionFor(BrowserActionId.HOME.id))
        assertEquals(
            BrowserActionId.TAB_GROUPS.id,
            report.config.longPressActionFor(BrowserActionId.TABS.id),
        )
        assertTrue(report.warnings.size >= 3)
        assertTrue(report.warnings.any { it.contains("ghost_btn") })
        assertTrue(report.warnings.any { it.contains("no_such_short") })
        assertTrue(report.warnings.any { it.contains("no_such_long") })
    }

    @Test
    fun `navigation profiles stay independent and support round trip and restore default`() {
        assertEquals(
            setOf(NavigationProfileId.DEFAULT, NavigationProfileId.READING, NavigationProfileId.CUSTOM),
            NavigationProfileId.entries.toSet(),
        )

        val manager = BrowserCustomLayoutManager()
        val initial = NavigationProfilesConfig.defaultConfig()
        val customLayout = manager.setLongPressAction(
            manager.reorderBottomBar(manager.resetToDefaults(), 0, 1),
            BrowserActionId.HOME.id,
            BrowserActionId.BOOKMARKS.id,
        )
        val withCustom = initial.withUpdatedProfile(
            initial.profileFor(NavigationProfileId.CUSTOM).copy(
                layoutConfig = customLayout,
                hapticsEnabled = false,
                showHoldProgressIndicator = false,
            ),
        )

        val withModifiedReading = withCustom.withUpdatedProfile(
            withCustom.profileFor(NavigationProfileId.READING).copy(hapticsEnabled = false),
        )
        val restored = NavigationProfilesConfig.decode(withModifiedReading.encode())
        assertEquals(customLayout, restored.profileFor(NavigationProfileId.CUSTOM).layoutConfig)
        assertFalse(restored.profileFor(NavigationProfileId.CUSTOM).hapticsEnabled)
        assertFalse(restored.profileFor(NavigationProfileId.CUSTOM).showHoldProgressIndicator)
        assertFalse(restored.profileFor(NavigationProfileId.READING).hapticsEnabled)
        assertTrue(restored.profileFor(NavigationProfileId.DEFAULT).hapticsEnabled)

        val afterRestoreReading = restored.restoreDefault(NavigationProfileId.READING)
        assertEquals(
            NavigationProfileDefaults.builtIn(NavigationProfileId.READING),
            afterRestoreReading.profileFor(NavigationProfileId.READING),
        )
        assertEquals(
            customLayout,
            afterRestoreReading.profileFor(NavigationProfileId.CUSTOM).layoutConfig,
        )
    }

    @Test
    fun `process button indicator maps job and unread issue states accurately`() {
        fun sampleJob(id: String, status: ProcessJobStatus) = ProcessJobRecord(
            jobId = id,
            type = ProcessJobType.CBZ_CONVERSION,
            displayName = id,
            createdAtUtcMs = 1L,
            updatedAtUtcMs = 1L,
            status = status,
        )

        assertEquals(ProcessButtonIndicator.Idle, computeProcessButtonIndicator(ProcessCenterUiState()))
        assertEquals(
            ProcessButtonIndicator.SingleActive,
            computeProcessButtonIndicator(
                ProcessCenterUiState(jobs = listOf(sampleJob("j1", ProcessJobStatus.RUNNING))),
            ),
        )
        assertEquals(
            ProcessButtonIndicator.MultiActive(2),
            computeProcessButtonIndicator(
                ProcessCenterUiState(
                    jobs = listOf(
                        sampleJob("j1", ProcessJobStatus.RUNNING),
                        sampleJob("j2", ProcessJobStatus.QUEUED),
                    ),
                ),
            ),
        )
        assertEquals(
            ProcessButtonIndicator.Warning,
            computeProcessButtonIndicator(
                ProcessCenterUiState(unreadWarningCount = 1),
            ),
        )
        assertEquals(
            ProcessButtonIndicator.Warning,
            computeProcessButtonIndicator(
                ProcessCenterUiState(jobs = listOf(sampleJob("j1", ProcessJobStatus.NEEDS_ATTENTION))),
            ),
        )
        assertEquals(
            ProcessButtonIndicator.Error,
            computeProcessButtonIndicator(
                ProcessCenterUiState(unreadWarningCount = 2, unreadErrorCount = 1),
            ),
        )
    }

    @Test
    fun `backup registry covers every declared preference and guards secrets`() {
        val uncovered = BackupSettingsRegistry.findUncoveredPrefKeys(
            BrowserPreferences.declaredPreferenceKeyNames(),
        )
        assertTrue("Uncovered DataStore preference keys: $uncovered", uncovered.isEmpty())

        assertTrue(SensitiveBackupGuard.isSensitiveKey("user_password"))
        assertTrue(SensitiveBackupGuard.isSensitiveKey("auth_token"))
        assertTrue(SensitiveBackupGuard.isSensitiveKey("session_cookie"))
        assertTrue(SensitiveBackupGuard.isSensitiveKey("api_secret_key"))
        assertFalse(SensitiveBackupGuard.isSensitiveKey("smart_nav_haptics_enabled"))
        assertFalse(SensitiveBackupGuard.isSensitiveKey("nav_profiles_config"))
    }

    @Test
    fun `backup v4 round trip preserves smart navigation profiles and v3 backup migrates safely`() {
        assertEquals(4, BrowserBackupSnapshot.CURRENT_VERSION)
        val manager = BrowserCustomLayoutManager()
        val customLayout = manager.setLongPressAction(
            manager.resetToDefaults(),
            BrowserActionId.HOME.id,
            BrowserActionId.RECENT_PAGES.id,
        )
        val profiles = NavigationProfilesConfig.defaultConfig().let { base ->
            base.withUpdatedProfile(
                base.profileFor(NavigationProfileId.CUSTOM).copy(
                    layoutConfig = customLayout,
                    hapticsEnabled = false,
                    showHoldProgressIndicator = false,
                ),
            )
        }
        val settingsState = BrowserSettingsState(
            customLayoutConfig = customLayout,
            smartNavHapticsEnabled = false,
            smartNavShowHoldIndicator = false,
            activeNavProfileId = NavigationProfileId.CUSTOM,
            navProfilesConfig = profiles,
        )
        val snapshot = BrowserBackupSnapshot(
            version = BrowserBackupSnapshot.CURRENT_VERSION,
            exportedAtMs = 1_766_200_000_000L,
            settings = BackupSettingsRecord.fromSettings(settingsState),
        )
        val json = BrowserDataBackupCodec.encode(snapshot)
        val parsed = BrowserDataBackupCodec.decode(json) as BackupParseResult.Success
        assertEquals(4, parsed.snapshot.version)
        val applied = parsed.snapshot.settings!!.applyOnto(BrowserSettingsState())
        assertEquals(customLayout, applied.customLayoutConfig)
        assertFalse(applied.smartNavHapticsEnabled)
        assertFalse(applied.smartNavShowHoldIndicator)
        assertEquals(NavigationProfileId.CUSTOM, applied.activeNavProfileId)
        assertEquals(customLayout, applied.navProfilesConfig.profileFor(NavigationProfileId.CUSTOM).layoutConfig)

        val legacyV3Json = """
            {
              "format": "trueseekr_browser_backup",
              "version": 3,
              "exportedAtMs": 1766100000000,
              "settings": {
                "customLayoutConfig": "back,forward,home,save_manga,tabs,menu|bookmarks,history,library,settings"
              }
            }
        """.trimIndent()
        val legacyParsed = BrowserDataBackupCodec.decode(legacyV3Json) as BackupParseResult.Success
        assertTrue(legacyParsed.snapshot.compatibilityWarnings.isNotEmpty())
        val legacyApplied = legacyParsed.snapshot.settings!!.applyOnto(BrowserSettingsState())
        assertEquals(
            BrowserActionRegistry.defaultConfig().bottomBarIds,
            legacyApplied.customLayoutConfig.bottomBarIds,
        )
        assertTrue(legacyApplied.smartNavHapticsEnabled)
        assertTrue(legacyApplied.smartNavShowHoldIndicator)
        assertEquals(NavigationProfileId.DEFAULT, legacyApplied.activeNavProfileId)
    }
}
