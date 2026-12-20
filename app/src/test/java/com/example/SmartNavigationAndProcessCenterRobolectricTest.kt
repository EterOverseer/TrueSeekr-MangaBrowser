package com.example

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.browser.BrowserActionId
import com.example.browser.BrowserActionRegistry
import com.example.browser.MiniProcessWidgetState
import com.example.browser.NavigationProfileId
import com.example.browser.NavigationProfilesConfig
import com.example.browser.ProcessWidgetDisplayMode
import com.example.data.db.BrowserDatabase
import com.example.data.db.ProcessActivityLogEntity
import com.example.data.db.ProcessJobEntity
import com.example.data.prefs.BrowserSettingsState
import com.example.process.GlobalProcessCenter
import com.example.process.JobSubmissionRequest
import com.example.process.JobSubmissionResult
import com.example.process.ProcessJobStatus
import com.example.process.ProcessJobType
import com.example.process.ProcessPanelTab
import com.example.process.ProcessPersistenceStore
import com.example.ui.components.BrowserBottomBar
import com.example.ui.components.CustomLayoutScreen
import com.example.ui.components.ProcessCenterScreen
import com.example.ui.theme.TrueSeekrBrowserTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SmartNavigationAndProcessCenterRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: BrowserDatabase
    private lateinit var store: ProcessPersistenceStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, BrowserDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        store = object : ProcessPersistenceStore {
            override suspend fun upsertJob(job: ProcessJobEntity) = db.processJobDao().upsert(job)
            override suspend fun getJobById(jobId: String): ProcessJobEntity? = db.processJobDao().getById(jobId)
            override suspend fun getUnfinishedJobsOnce(): List<ProcessJobEntity> = db.processJobDao().getUnfinishedOnce()
            override suspend fun getAllJobsOnce(): List<ProcessJobEntity> = db.processJobDao().getAllOnce()
            override suspend fun pruneFinishedJobsOlderThan(cutoffUtcMs: Long): Int = db.processJobDao().pruneFinishedOlderThan(cutoffUtcMs)
            override suspend fun clearFinishedJobs(): Int = db.processJobDao().clearFinished()
            override suspend fun insertLog(log: ProcessActivityLogEntity): Long = db.processActivityLogDao().insert(log)
            override suspend fun getRecentLogsOnce(limit: Int): List<ProcessActivityLogEntity> = db.processActivityLogDao().getRecentOnce(limit)
            override suspend fun pruneLogsOlderThanPreservingUnfinished(cutoffUtcMs: Long): Int =
                db.processActivityLogDao().deleteOlderThanPreservingUnfinished(cutoffUtcMs)
            override suspend fun clearFinishedLogs(): Int = db.processActivityLogDao().clearFinishedLogs()
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `bottom bar has 6 default positions with actual app icon menu and short tap works`() {
        val defaults = BrowserActionRegistry.defaultConfig()
        val executed = mutableListOf<String>()

        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                BrowserBottomBar(
                    buttonIds = defaults.bottomBarIds,
                    shortPressActions = defaults.shortPressActions,
                    longPressActions = defaults.longPressActions,
                    isHome = false,
                    isLoading = false,
                    canGoBack = true,
                    canGoForward = true,
                    canSaveManga = true,
                    mangaJobActive = false,
                    mangaJobProgressText = null,
                    isDesktopMode = false,
                    isAdBlockActive = true,
                    tabCount = 3,
                    onExecuteAction = { executed += it },
                )
            }
        }

        // Verify actual TrueSeekr app icon badge renders in position 6
        composeRule.onNodeWithTag("trueseekr_app_icon_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("process_center_capsule").assertDoesNotExist()
        composeRule.onNodeWithTag("mini_process_widget_standard").assertIsDisplayed()

        val tags = listOf(
            "back_button",
            "forward_button",
            "home_button",
            "tabs_button",
            "process_center_button",
            "menu_button",
        )
        tags.forEach { tag ->
            composeRule.onNodeWithTag(tag).assertIsDisplayed().performTouchInput { click() }
        }
        composeRule.waitForIdle()

        assertEquals(
            listOf(
                BrowserActionId.BACK.id,
                BrowserActionId.FORWARD.id,
                BrowserActionId.HOME.id,
                BrowserActionId.TABS.id,
                BrowserActionId.PROCESS_CENTER.id,
                BrowserActionId.MENU.id,
            ),
            executed,
        )
    }

    @Test
    fun `all 6 default buttons have long press disabled None by default`() {
        val defaults = BrowserActionRegistry.defaultConfig()
        val executed = mutableListOf<String>()

        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                BrowserBottomBar(
                    buttonIds = defaults.bottomBarIds,
                    shortPressActions = defaults.shortPressActions,
                    longPressActions = defaults.longPressActions,
                    isHome = false,
                    isLoading = false,
                    canGoBack = true,
                    canGoForward = true,
                    canSaveManga = false,
                    mangaJobActive = false,
                    mangaJobProgressText = null,
                    isDesktopMode = false,
                    isAdBlockActive = true,
                    tabCount = 2,
                    onExecuteAction = { executed += it },
                )
            }
        }

        val tags = listOf(
            "back_button",
            "forward_button",
            "home_button",
            "tabs_button",
            "process_center_button",
            "menu_button",
        )
        tags.forEach { tag ->
            executed.clear()
            composeRule.onNodeWithTag(tag).performTouchInput {
                down(center)
                advanceEventTime(700L)
                up()
            }
            composeRule.waitForIdle()
            assertTrue("Default long press on $tag must be None (no secondary action)", executed.isEmpty() || executed.size == 1 && executed.first() in defaults.bottomBarIds)
            assertFalse("Default long press must not fire library/history/logs on $tag", executed.any {
                it in listOf(
                    BrowserActionId.HISTORY.id,
                    BrowserActionId.RECENT_PAGES.id,
                    BrowserActionId.LIBRARY.id,
                    BrowserActionId.TAB_GROUPS.id,
                    BrowserActionId.PROCESS_LOGS.id,
                )
            })
        }
    }

    @Test
    fun `custom configured long press fires secondary action without double firing short press`() {
        val defaults = BrowserActionRegistry.defaultConfig()
        val customLongPress = mapOf(
            BrowserActionId.BACK.id to BrowserActionId.HISTORY.id,
            BrowserActionId.FORWARD.id to BrowserActionId.RECENT_PAGES.id,
            BrowserActionId.HOME.id to BrowserActionId.LIBRARY.id,
            BrowserActionId.TABS.id to BrowserActionId.TAB_GROUPS.id,
            BrowserActionId.PROCESS_CENTER.id to BrowserActionId.PROCESS_LOGS.id,
            BrowserActionId.MENU.id to BrowserActionId.SETTINGS.id,
        )
        val executed = mutableListOf<String>()

        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                BrowserBottomBar(
                    buttonIds = defaults.bottomBarIds,
                    shortPressActions = defaults.shortPressActions,
                    longPressActions = customLongPress,
                    isHome = true,
                    isLoading = false,
                    canGoBack = false,
                    canGoForward = false,
                    canSaveManga = false,
                    mangaJobActive = false,
                    mangaJobProgressText = null,
                    isDesktopMode = false,
                    isAdBlockActive = true,
                    tabCount = 1,
                    onExecuteAction = { executed += it },
                )
            }
        }

        val cases = listOf(
            "back_button" to BrowserActionId.HISTORY.id,
            "forward_button" to BrowserActionId.RECENT_PAGES.id,
            "home_button" to BrowserActionId.LIBRARY.id,
            "tabs_button" to BrowserActionId.TAB_GROUPS.id,
            "process_center_button" to BrowserActionId.PROCESS_LOGS.id,
            "menu_button" to BrowserActionId.SETTINGS.id,
        )
        cases.forEach { (tag, expectedAction) ->
            executed.clear()
            composeRule.onNodeWithTag(tag).performTouchInput {
                down(center)
                advanceEventTime(650L)
                up()
            }
            composeRule.waitForIdle()
            assertEquals("Long press on $tag should fire only $expectedAction", listOf(expectedAction), executed)
        }
    }

    @Test
    fun `dragging past touch slop or cancelling fires neither short nor long press`() {
        val defaults = BrowserActionRegistry.defaultConfig()
        val executed = mutableListOf<String>()

        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                BrowserBottomBar(
                    buttonIds = defaults.bottomBarIds,
                    shortPressActions = defaults.shortPressActions,
                    longPressActions = defaults.longPressActions + (BrowserActionId.HOME.id to BrowserActionId.LIBRARY.id),
                    isHome = false,
                    isLoading = false,
                    canGoBack = true,
                    canGoForward = true,
                    canSaveManga = false,
                    mangaJobActive = false,
                    mangaJobProgressText = null,
                    isDesktopMode = false,
                    isAdBlockActive = true,
                    tabCount = 2,
                    onExecuteAction = { executed += it },
                )
            }
        }

        composeRule.onNodeWithTag("home_button").performTouchInput {
            down(center)
            moveBy(Offset(140f, 0f))
            advanceEventTime(700L)
            up()
        }
        composeRule.onNodeWithTag("tabs_button").performTouchInput {
            down(center)
            advanceEventTime(150L)
            cancel()
        }
        composeRule.waitForIdle()

        assertTrue("Cancelled/dragged gestures must not fire any action, got $executed", executed.isEmpty())
    }

    @Test
    fun `mini process widget renders all states and display modes cleanly inside position 5`() {
        val defaults = BrowserActionRegistry.defaultConfig()
        val widgetState = mutableStateOf<MiniProcessWidgetState>(MiniProcessWidgetState.Idle)
        val displayMode = mutableStateOf(ProcessWidgetDisplayMode.STANDARD)

        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                BrowserBottomBar(
                    buttonIds = defaults.bottomBarIds,
                    shortPressActions = defaults.shortPressActions,
                    longPressActions = defaults.longPressActions,
                    processWidgetState = widgetState.value,
                    processWidgetDisplayMode = displayMode.value,
                    processWidgetAnimationsEnabled = true,
                    isHome = true,
                    isLoading = false,
                    canGoBack = false,
                    canGoForward = false,
                    canSaveManga = false,
                    mangaJobActive = false,
                    mangaJobProgressText = null,
                    isDesktopMode = false,
                    isAdBlockActive = true,
                    tabCount = 1,
                    onExecuteAction = {},
                )
            }
        }

        // Idle
        composeRule.onNodeWithTag("mini_process_widget_standard").assertIsDisplayed()
        composeRule.onNodeWithTag("pc_widget_state_idle").assertIsDisplayed()

        // Running determinate with multiple jobs (Standard)
        composeRule.runOnIdle {
            widgetState.value = MiniProcessWidgetState.Running(
                jobName = "Convert Ch1",
                progressPercent = 45,
                completedItems = 9,
                totalItems = 20,
                activeCount = 3,
            )
        }
        composeRule.onNodeWithTag("pc_widget_percent").assertTextContains("45%", substring = true)
        composeRule.onNodeWithTag("pc_widget_progress_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("pc_nav_badge_count").assertIsDisplayed()

        // Expanded mode shows job name & completed/total
        composeRule.runOnIdle { displayMode.value = ProcessWidgetDisplayMode.EXPANDED }
        composeRule.onNodeWithTag("mini_process_widget_expanded").assertIsDisplayed()
        composeRule.onNodeWithTag("pc_widget_job_name").assertIsDisplayed()
        composeRule.onNodeWithTag("pc_widget_expanded_meta").assertIsDisplayed()

        // Compact mode
        composeRule.runOnIdle { displayMode.value = ProcessWidgetDisplayMode.COMPACT }
        composeRule.onNodeWithTag("mini_process_widget_compact").assertIsDisplayed()

        // Indeterminate (no percent text invented!)
        composeRule.runOnIdle {
            displayMode.value = ProcessWidgetDisplayMode.STANDARD
            widgetState.value = MiniProcessWidgetState.Running(
                jobName = "Scan",
                progressPercent = null,
                completedItems = 0,
                totalItems = 0,
                activeCount = 1,
            )
        }
        composeRule.onNodeWithTag("pc_widget_indeterminate").assertIsDisplayed()
        composeRule.onNodeWithTag("pc_widget_percent").assertDoesNotExist()

        // Completed
        composeRule.runOnIdle { widgetState.value = MiniProcessWidgetState.Completed("Convert Ch1") }
        composeRule.onNodeWithTag("pc_widget_state_completed").assertIsDisplayed()

        // Warning & Error
        composeRule.runOnIdle { widgetState.value = MiniProcessWidgetState.Warning(activeCount = 1, isError = false) }
        composeRule.onNodeWithTag("pc_widget_state_warning").assertIsDisplayed()
        composeRule.onNodeWithTag("pc_widget_state_error").assertDoesNotExist()

        composeRule.runOnIdle { widgetState.value = MiniProcessWidgetState.Warning(activeCount = 1, isError = true) }
        composeRule.onNodeWithTag("pc_widget_state_error").assertIsDisplayed()
    }

    @Test
    fun `custom layout edit mode configures widget display mode profiles and button mappings`() {
        val executed = mutableListOf<String>()

        composeRule.setContent {
            var activeProfile by remember { mutableStateOf(NavigationProfileId.DEFAULT) }
            var profiles by remember { mutableStateOf(NavigationProfilesConfig.defaultConfig()) }
            var config by remember { mutableStateOf(profiles.profileFor(activeProfile).layoutConfig) }
            var haptics by remember { mutableStateOf(true) }
            var showIndicator by remember { mutableStateOf(true) }
            var widgetMode by remember { mutableStateOf(profiles.profileFor(activeProfile).processWidgetDisplayMode) }

            TrueSeekrBrowserTheme(darkTheme = true) {
                CustomLayoutScreen(
                    config = config,
                    activeProfileId = activeProfile,
                    profilesConfig = profiles,
                    hapticsEnabled = haptics,
                    showHoldProgressIndicator = showIndicator,
                    processWidgetDisplayMode = widgetMode,
                    onSelectProfile = { target ->
                        activeProfile = target
                        val p = profiles.profileFor(target)
                        config = p.layoutConfig
                        widgetMode = p.processWidgetDisplayMode
                    },
                    onRestoreProfileDefault = { target ->
                        profiles = profiles.restoreDefault(target)
                        if (activeProfile == target) {
                            val p = profiles.profileFor(target)
                            config = p.layoutConfig
                            widgetMode = p.processWidgetDisplayMode
                        }
                    },
                    onToggleHaptics = { haptics = it },
                    onToggleHoldIndicator = { showIndicator = it },
                    onSelectProcessWidgetMode = { mode ->
                        widgetMode = mode
                        profiles = profiles.withUpdatedProfile(
                            profiles.profileFor(activeProfile).copy(processWidgetDisplayMode = mode),
                        )
                    },
                    onUpdateConfig = { next ->
                        config = next
                        profiles = profiles.withUpdatedProfile(
                            profiles.profileFor(activeProfile).copy(layoutConfig = next),
                        )
                    },
                    onResetDefault = {},
                    onBack = { executed += "back_screen" },
                )
            }
        }

        composeRule.onNodeWithTag("nav_profiles_card").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_live_preview_card").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_preview_btn_menu").assertIsDisplayed()

        // Selecting Process Center reveals widget mode selector
        composeRule.onNodeWithTag("nav_preview_btn_process_center").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pc_widget_mode_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pc_widget_mode_chip_expanded").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Select Home and map Long Press to Bookmark
        composeRule.onNodeWithTag("nav_preview_btn_home").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(executed.isEmpty())

        composeRule.onNodeWithTag("nav_long_press_dropdown").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_long_opt_bookmarks").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_preview_hold_summary").performScrollTo()
            .assertTextContains("Bookmark", substring = true, ignoreCase = true)

        // Switching to Reading profile prioritizes Library and stays independent
        composeRule.onNodeWithTag("nav_profile_chip_reading").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_preview_btn_library").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `process center screen separates active and queue tabs and back keeps running job alive`() = runBlocking {
        var cancelled = false
        var closed = false
        val center = GlobalProcessCenter(
            store = store,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
        val runningJob = (center.submitJob(
            JobSubmissionRequest(
                type = ProcessJobType.CBZ_CONVERSION,
                displayName = "Running Job",
                totalItems = 5,
                supportsPause = true,
                onCancelRequested = { cancelled = true },
            ),
        ) as JobSubmissionResult.Accepted).job

        db.processJobDao().upsert(
            ProcessJobEntity(
                jobId = "queued_job_1",
                jobType = ProcessJobType.SCAN.id,
                displayName = "Queued Scan Job",
                createdAtUtcMs = 1_766_200_000_000L,
                updatedAtUtcMs = 1_766_200_000_000L,
                status = ProcessJobStatus.QUEUED.id,
            ),
        )

        composeRule.setContent {
            val uiState by center.uiState.collectAsState()
            TrueSeekrBrowserTheme(darkTheme = true) {
                ProcessCenterScreen(
                    processCenter = center,
                    state = uiState,
                    settings = BrowserSettingsState(),
                    onClose = { closed = true },
                    onRequestExportLogs = {},
                    onClearFinishedLogs = {},
                    onClearFinishedHistory = {},
                )
            }
        }

        composeRule.onNodeWithTag("process_center_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("process_center_capsule").assertDoesNotExist()
        composeRule.onNodeWithTag("pc_active_jobs_list").assertIsDisplayed()
        composeRule.onNodeWithTag("pc_tab_queue").performClick()
        composeRule.waitForIdle()
        assertEquals(ProcessPanelTab.QUEUE, center.uiState.value.selectedTab)

        composeRule.onNodeWithTag("pc_screen_back_button").performClick()
        composeRule.waitForIdle()
        assertTrue(closed)
        assertFalse(cancelled)
        assertFalse(center.isCancelRequested(runningJob.jobId))
        assertEquals(ProcessJobStatus.RUNNING, center.uiState.value.jobs.first().status)
    }
}
