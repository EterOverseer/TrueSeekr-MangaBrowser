package com.example

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import com.example.browser.BrowserActionId
import com.example.browser.BrowserActionRegistry
import com.example.browser.BrowserActionSpec
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.BrowserCustomLayoutManager
import com.example.browser.MiniProcessWidgetState
import com.example.browser.NavigationProfileDefaults
import com.example.browser.NavigationProfileId
import com.example.browser.NavigationProfilesConfig
import com.example.browser.ProcessButtonIndicator
import com.example.browser.ProcessWidgetDisplayMode
import com.example.browser.computeMiniProcessWidgetState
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartNavigationAndProcessCenterUnitTest {

    @Test
    fun `action registry default 6 buttons have short press defaults and ALL long press None`() {
        val defaults = BrowserActionRegistry.defaultConfig()
        assertEquals(
            listOf(
                BrowserActionId.BACK.id,
                BrowserActionId.FORWARD.id,
                BrowserActionId.HOME.id,
                BrowserActionId.TABS.id,
                BrowserActionId.PROCESS_CENTER.id,
                BrowserActionId.MENU.id,
            ),
            defaults.bottomBarIds,
        )

        // Default Short Press mappings match spec
        assertEquals(BrowserActionId.BACK.id, defaults.shortPressActionFor(BrowserActionId.BACK.id))
        assertEquals(BrowserActionId.FORWARD.id, defaults.shortPressActionFor(BrowserActionId.FORWARD.id))
        assertEquals(BrowserActionId.HOME.id, defaults.shortPressActionFor(BrowserActionId.HOME.id))
        assertEquals(BrowserActionId.TABS.id, defaults.shortPressActionFor(BrowserActionId.TABS.id))
        assertEquals(BrowserActionId.PROCESS_CENTER.id, defaults.shortPressActionFor(BrowserActionId.PROCESS_CENTER.id))
        assertEquals(BrowserActionId.MENU.id, defaults.shortPressActionFor(BrowserActionId.MENU.id))

        // ALL Long Press mappings MUST default to None
        defaults.bottomBarIds.forEach { buttonId ->
            assertEquals(
                "Expected default long press for '$buttonId' to be NONE",
                BrowserActionId.NONE.id,
                defaults.longPressActionFor(buttonId),
            )
        }

        // Action IDs must be unique
        val ids = BrowserActionRegistry.allActions.map { it.id }
        assertEquals(ids.size, ids.toSet().size)

        // MENU is unlocked in bottom bar and SETTINGS stays locked in menu
        assertFalse(BrowserActionRegistry.find(BrowserActionId.MENU.id)!!.lockedInBottomBar)
        assertTrue(BrowserActionRegistry.find(BrowserActionId.SETTINGS.id)!!.lockedInMenu)

        // Unavailable future actions are excluded from candidates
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
    fun `v2 layout encode decode round trip preserves short long press reorder and none`() {
        val manager = BrowserCustomLayoutManager()
        var config = manager.resetToDefaults()
        // Move PROCESS_CENTER and MENU positions to verify full behavior travels with them
        config = manager.reorderBottomBar(config, 4, 2)
        config = manager.reorderBottomBar(config, 5, 0)
        config = manager.setShortPressAction(config, BrowserActionId.HOME.id, BrowserActionId.LIBRARY.id)
        config = manager.setLongPressAction(config, BrowserActionId.HOME.id, BrowserActionId.BOOKMARKS.id)
        config = manager.setLongPressAction(config, BrowserActionId.PROCESS_CENTER.id, BrowserActionId.PROCESS_LOGS.id)
        config = manager.setLongPressAction(config, BrowserActionId.BACK.id, BrowserActionId.NONE.id)

        val encoded = config.encode()
        assertTrue(encoded.startsWith("v2|"))

        val report = BrowserCustomLayoutConfig.decodeWithReport(encoded)
        assertFalse(report.migratedFromLegacy)
        assertTrue(report.warnings.isEmpty())
        assertEquals(config, report.config)
        assertEquals(BrowserActionId.LIBRARY.id, report.config.shortPressActionFor(BrowserActionId.HOME.id))
        assertEquals(BrowserActionId.BOOKMARKS.id, report.config.longPressActionFor(BrowserActionId.HOME.id))
        assertEquals(BrowserActionId.PROCESS_LOGS.id, report.config.longPressActionFor(BrowserActionId.PROCESS_CENTER.id))
        assertEquals(BrowserActionId.NONE.id, report.config.longPressActionFor(BrowserActionId.BACK.id))
    }

    @Test
    fun `legacy v1 default and 5-button layouts migrate safely to 6-button layout with None long press`() {
        val legacyDefault = "back,forward,home,save_manga,tabs,menu|bookmarks,history,library,settings"
        val defaultReport = BrowserCustomLayoutConfig.decodeWithReport(legacyDefault)
        assertTrue(defaultReport.migratedFromLegacy)
        assertEquals(BrowserActionRegistry.defaultBottomBarIds, defaultReport.config.bottomBarIds)
        defaultReport.config.bottomBarIds.forEach { id ->
            assertEquals(BrowserActionId.NONE.id, defaultReport.config.longPressActionFor(id))
        }
        assertTrue(defaultReport.warnings.isNotEmpty())

        val legacyFiveButton = "v1|b=back,forward,home,tabs,process_center|m=bookmarks,settings"
        val fiveReport = BrowserCustomLayoutConfig.decodeWithReport(legacyFiveButton)
        assertTrue(fiveReport.migratedFromLegacy)
        assertEquals(BrowserActionRegistry.defaultBottomBarIds, fiveReport.config.bottomBarIds)
        fiveReport.config.bottomBarIds.forEach { id ->
            assertEquals(BrowserActionId.NONE.id, fiveReport.config.longPressActionFor(id))
        }

        val legacyCustom = "forward,back,home,tabs,menu|bookmarks,settings"
        val customReport = BrowserCustomLayoutConfig.decodeWithReport(legacyCustom)
        assertTrue(customReport.migratedFromLegacy)
        assertEquals(listOf("forward", "back", "home", "tabs", "menu"), customReport.config.bottomBarIds)
        assertEquals(BrowserActionId.NONE.id, customReport.config.longPressActionFor(BrowserActionId.FORWARD.id))
        assertEquals(BrowserActionId.NONE.id, customReport.config.longPressActionFor(BrowserActionId.BACK.id))
    }

    @Test
    fun `unknown action IDs are skipped safely with compatibility warnings`() {
        val raw = "v2|b=back,ghost_btn,home,tabs,process_center,menu|m=settings,missing_menu|sp=home:no_such_short|lp=tabs:no_such_long"
        val report = BrowserCustomLayoutConfig.decodeWithReport(raw)
        assertFalse("ghost_btn" in report.config.bottomBarIds)
        assertFalse("missing_menu" in report.config.menuIds)
        assertEquals(BrowserActionId.HOME.id, report.config.shortPressActionFor(BrowserActionId.HOME.id))
        assertEquals(BrowserActionId.NONE.id, report.config.longPressActionFor(BrowserActionId.TABS.id))
        assertTrue(report.warnings.size >= 3)
        assertTrue(report.warnings.any { it.contains("ghost_btn") })
        assertTrue(report.warnings.any { it.contains("no_such_short") })
        assertTrue(report.warnings.any { it.contains("no_such_long") })
    }

    @Test
    fun `navigation profiles store widget display mode independently and restore default safely`() {
        assertEquals(
            setOf(NavigationProfileId.DEFAULT, NavigationProfileId.READING, NavigationProfileId.CUSTOM),
            NavigationProfileId.entries.toSet(),
        )

        val defaultProfile = NavigationProfileDefaults.builtIn(NavigationProfileId.DEFAULT)
        val readingProfile = NavigationProfileDefaults.builtIn(NavigationProfileId.READING)
        assertEquals(ProcessWidgetDisplayMode.STANDARD, defaultProfile.processWidgetDisplayMode)
        assertEquals(ProcessWidgetDisplayMode.COMPACT, readingProfile.processWidgetDisplayMode)
        assertEquals(6, defaultProfile.layoutConfig.bottomBarIds.size)
        assertEquals(6, readingProfile.layoutConfig.bottomBarIds.size)
        assertTrue(BrowserActionId.LIBRARY.id in readingProfile.layoutConfig.bottomBarIds)
        defaultProfile.layoutConfig.bottomBarIds.forEach {
            assertEquals(BrowserActionId.NONE.id, defaultProfile.layoutConfig.longPressActionFor(it))
        }
        readingProfile.layoutConfig.bottomBarIds.forEach {
            assertEquals(BrowserActionId.NONE.id, readingProfile.layoutConfig.longPressActionFor(it))
        }

        val manager = BrowserCustomLayoutManager()
        val initial = NavigationProfilesConfig.defaultConfig()
        val customLayout = manager.setLongPressAction(
            manager.reorderBottomBar(manager.resetToDefaults(), 0, 1),
            BrowserActionId.HOME.id,
            BrowserActionId.BOOKMARKS.id,
        )
        val updated = initial
            .withUpdatedProfile(
                initial.profileFor(NavigationProfileId.CUSTOM).copy(
                    layoutConfig = customLayout,
                    hapticsEnabled = false,
                    showHoldProgressIndicator = false,
                    processWidgetDisplayMode = ProcessWidgetDisplayMode.EXPANDED,
                ),
            )
            .withUpdatedProfile(
                initial.profileFor(NavigationProfileId.READING).copy(
                    processWidgetDisplayMode = ProcessWidgetDisplayMode.EXPANDED,
                    hapticsEnabled = false,
                ),
            )

        val restored = NavigationProfilesConfig.decode(updated.encode())
        assertEquals(customLayout, restored.profileFor(NavigationProfileId.CUSTOM).layoutConfig)
        assertEquals(ProcessWidgetDisplayMode.EXPANDED, restored.profileFor(NavigationProfileId.CUSTOM).processWidgetDisplayMode)
        assertFalse(restored.profileFor(NavigationProfileId.CUSTOM).hapticsEnabled)
        assertEquals(ProcessWidgetDisplayMode.STANDARD, restored.profileFor(NavigationProfileId.DEFAULT).processWidgetDisplayMode)

        val afterRestoreReading = restored.restoreDefault(NavigationProfileId.READING)
        assertEquals(
            NavigationProfileDefaults.builtIn(NavigationProfileId.READING),
            afterRestoreReading.profileFor(NavigationProfileId.READING),
        )
        assertEquals(
            ProcessWidgetDisplayMode.EXPANDED,
            afterRestoreReading.profileFor(NavigationProfileId.CUSTOM).processWidgetDisplayMode,
        )
    }

    @Test
    fun `mini process widget state computes idle running indeterminate completed warning error and never merges unrelated jobs`() {
        fun job(
            id: String,
            name: String,
            status: ProcessJobStatus,
            progressPercent: Int? = null,
            completed: Int = 0,
            total: Int = 0,
            createdAt: Long = 100L,
        ) = ProcessJobRecord(
            jobId = id,
            type = ProcessJobType.CBZ_CONVERSION,
            displayName = name,
            createdAtUtcMs = createdAt,
            updatedAtUtcMs = createdAt,
            status = status,
            progressPercent = progressPercent,
            completedItems = completed,
            totalItems = total,
        )

        // Idle
        assertEquals(MiniProcessWidgetState.Idle, computeMiniProcessWidgetState(ProcessCenterUiState()))

        // Running determinate + multiple jobs uses primary running job (never merged average!)
        val multiState = ProcessCenterUiState(
            jobs = listOf(
                job("j1", "Old Move", ProcessJobStatus.RUNNING, progressPercent = 10, completed = 1, total = 10, createdAt = 100L),
                job("j2", "Convert Ch1", ProcessJobStatus.RUNNING, progressPercent = 80, completed = 8, total = 10, createdAt = 200L),
                job("j3", "Queued Scan", ProcessJobStatus.QUEUED, progressPercent = null, createdAt = 300L),
            ),
        )
        val running = computeMiniProcessWidgetState(multiState) as MiniProcessWidgetState.Running
        assertEquals("Convert Ch1", running.jobName)
        assertEquals(80, running.progressPercent)
        assertEquals(8, running.completedItems)
        assertEquals(10, running.totalItems)
        assertEquals(3, running.activeCount)
        assertFalse(running.isIndeterminate)

        // Indeterminate (never invents percentage)
        val indetState = ProcessCenterUiState(
            jobs = listOf(job("j4", "Deep Scan", ProcessJobStatus.RUNNING, progressPercent = null, completed = 0, total = 0)),
        )
        val indet = computeMiniProcessWidgetState(indetState) as MiniProcessWidgetState.Running
        assertNull(indet.progressPercent)
        assertTrue(indet.isIndeterminate)

        // Completed brief feedback then returns to Idle
        val completedUi = ProcessCenterUiState(lastCompletedBannerJobName = "Batch CBZ")
        assertEquals(
            MiniProcessWidgetState.Completed("Batch CBZ"),
            computeMiniProcessWidgetState(completedUi, showCompletedFeedback = true),
        )
        assertEquals(
            MiniProcessWidgetState.Idle,
            computeMiniProcessWidgetState(completedUi, showCompletedFeedback = false),
        )

        // Warning and Error
        assertEquals(
            MiniProcessWidgetState.Warning(activeCount = 1, isError = false),
            computeMiniProcessWidgetState(ProcessCenterUiState(unreadWarningCount = 1)),
        )
        assertEquals(
            MiniProcessWidgetState.Warning(activeCount = 1, isError = true),
            computeMiniProcessWidgetState(ProcessCenterUiState(unreadWarningCount = 2, unreadErrorCount = 1)),
        )

        // Backward-compat indicator check
        assertEquals(ProcessButtonIndicator.MultiActive(3), computeProcessButtonIndicator(multiState))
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
        assertTrue(SensitiveBackupGuard.isSensitiveKey("encryption_private_key"))
        assertFalse(SensitiveBackupGuard.isSensitiveKey("process_widget_display_mode"))
        assertFalse(SensitiveBackupGuard.isSensitiveKey("smart_nav_haptics_enabled"))
        assertFalse(SensitiveBackupGuard.isSensitiveKey("nav_profiles_config"))
    }

    @Test
    fun `backup v5 round trip preserves 6-button layout widget mode and profiles while v3 and v4 migrate safely`() {
        assertEquals(7, BrowserBackupSnapshot.CURRENT_VERSION)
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
                    processWidgetDisplayMode = ProcessWidgetDisplayMode.EXPANDED,
                ),
            )
        }
        val settingsState = BrowserSettingsState(
            customLayoutConfig = customLayout,
            smartNavHapticsEnabled = false,
            smartNavShowHoldIndicator = false,
            activeNavProfileId = NavigationProfileId.CUSTOM,
            navProfilesConfig = profiles,
            processWidgetDisplayMode = ProcessWidgetDisplayMode.EXPANDED,
        )
        val snapshot = BrowserBackupSnapshot(
            version = BrowserBackupSnapshot.CURRENT_VERSION,
            exportedAtMs = 1_766_200_000_000L,
            settings = BackupSettingsRecord.fromSettings(settingsState),
        )
        val json = BrowserDataBackupCodec.encode(snapshot)
        val parsed = BrowserDataBackupCodec.decode(json) as BackupParseResult.Success
        assertEquals(7, parsed.snapshot.version)
        val applied = parsed.snapshot.settings!!.applyOnto(BrowserSettingsState())
        assertEquals(customLayout, applied.customLayoutConfig)
        assertEquals(ProcessWidgetDisplayMode.EXPANDED, applied.processWidgetDisplayMode)
        assertFalse(applied.smartNavHapticsEnabled)
        assertFalse(applied.smartNavShowHoldIndicator)
        assertEquals(NavigationProfileId.CUSTOM, applied.activeNavProfileId)
        assertEquals(
            ProcessWidgetDisplayMode.EXPANDED,
            applied.navProfilesConfig.profileFor(NavigationProfileId.CUSTOM).processWidgetDisplayMode,
        )

        // Legacy v3 backup migrates safely to 6 buttons, ALL long-press = None, STANDARD widget mode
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
        assertEquals(BrowserActionRegistry.defaultBottomBarIds, legacyApplied.customLayoutConfig.bottomBarIds)
        legacyApplied.customLayoutConfig.bottomBarIds.forEach { id ->
            assertEquals(BrowserActionId.NONE.id, legacyApplied.customLayoutConfig.longPressActionFor(id))
        }
        assertEquals(ProcessWidgetDisplayMode.STANDARD, legacyApplied.processWidgetDisplayMode)
        assertTrue(legacyApplied.smartNavHapticsEnabled)
        assertTrue(legacyApplied.smartNavShowHoldIndicator)
        assertEquals(NavigationProfileId.DEFAULT, legacyApplied.activeNavProfileId)

        // Legacy v4 backup without processWidgetDisplayModeId defaults to STANDARD
        val legacyV4Json = """
            {
              "format": "trueseekr_browser_backup",
              "version": 4,
              "exportedAtMs": 1766150000000,
              "settings": {
                "homepageUrl": "https://example.org",
                "customLayoutConfigEncoded": "v1|b=back,forward,home,tabs,process_center|m=settings"
              }
            }
        """.trimIndent()
        val v4Parsed = BrowserDataBackupCodec.decode(legacyV4Json) as BackupParseResult.Success
        assertTrue(v4Parsed.snapshot.compatibilityWarnings.isNotEmpty())
        val v4Applied = v4Parsed.snapshot.settings!!.applyOnto(BrowserSettingsState())
        assertEquals("https://example.org", v4Applied.homepageUrl)
        assertEquals(BrowserActionRegistry.defaultBottomBarIds, v4Applied.customLayoutConfig.bottomBarIds)
        assertEquals(ProcessWidgetDisplayMode.STANDARD, v4Applied.processWidgetDisplayMode)
    }
}
