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
import com.example.browser.NavigationProfileId
import com.example.browser.NavigationProfilesConfig
import com.example.browser.ProcessButtonIndicator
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
    fun `bottom bar short tap executes only short press actions for all 5 default buttons`() {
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

        val tags = listOf("back_button", "forward_button", "home_button", "tabs_button", "process_center_button")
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
            ),
            executed,
        )
    }

    @Test
    fun `bottom bar long press fires secondary actions without double firing short press`() {
        val defaults = BrowserActionRegistry.defaultConfig()
        val executed = mutableListOf<String>()

        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                BrowserBottomBar(
                    buttonIds = defaults.bottomBarIds,
                    shortPressActions = defaults.shortPressActions,
                    longPressActions = defaults.longPressActions,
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
    fun `disabled long press none does not execute a secondary action on hold`() {
        val defaults = BrowserActionRegistry.defaultConfig()
        val executed = mutableListOf<String>()

        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                BrowserBottomBar(
                    buttonIds = defaults.bottomBarIds,
                    shortPressActions = defaults.shortPressActions,
                    longPressActions = defaults.longPressActions + (BrowserActionId.HOME.id to BrowserActionId.NONE.id),
                    isHome = false,
                    isLoading = false,
                    canGoBack = true,
                    canGoForward = true,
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

        composeRule.onNodeWithTag("home_button").performTouchInput {
            down(center)
            advanceEventTime(700L)
            up()
        }
        composeRule.waitForIdle()

        assertFalse(BrowserActionId.LIBRARY.id in executed)
    }

    @Test
    fun `process center button renders subtle badges for active multi warning error and idle`() {
        val defaults = BrowserActionRegistry.defaultConfig()
        val indicatorState = mutableStateOf<ProcessButtonIndicator>(ProcessButtonIndicator.Idle)

        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                BrowserBottomBar(
                    buttonIds = defaults.bottomBarIds,
                    shortPressActions = defaults.shortPressActions,
                    longPressActions = defaults.longPressActions,
                    processButtonIndicator = indicatorState.value,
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

        composeRule.onNodeWithTag("pc_nav_badge_active").assertDoesNotExist()
        composeRule.onNodeWithTag("pc_nav_badge_count").assertDoesNotExist()
        composeRule.onNodeWithTag("pc_nav_badge_warning").assertDoesNotExist()
        composeRule.onNodeWithTag("pc_nav_badge_error").assertDoesNotExist()

        composeRule.runOnIdle { indicatorState.value = ProcessButtonIndicator.SingleActive }
        composeRule.onNodeWithTag("pc_nav_badge_active").assertIsDisplayed()

        composeRule.runOnIdle { indicatorState.value = ProcessButtonIndicator.MultiActive(3) }
        composeRule.onNodeWithTag("pc_nav_badge_count").assertIsDisplayed()

        composeRule.runOnIdle { indicatorState.value = ProcessButtonIndicator.Warning }
        composeRule.onNodeWithTag("pc_nav_badge_warning").assertIsDisplayed()

        composeRule.runOnIdle { indicatorState.value = ProcessButtonIndicator.Error }
        composeRule.onNodeWithTag("pc_nav_badge_error").assertIsDisplayed()
    }

    @Test
    fun `custom layout edit mode switches profiles selects preview button and updates mappings`() {
        val executed = mutableListOf<String>()

        composeRule.setContent {
            var activeProfile by remember { mutableStateOf(NavigationProfileId.DEFAULT) }
            var profiles by remember { mutableStateOf(NavigationProfilesConfig.defaultConfig()) }
            var config by remember { mutableStateOf(profiles.profileFor(activeProfile).layoutConfig) }
            var haptics by remember { mutableStateOf(true) }
            var showIndicator by remember { mutableStateOf(true) }

            TrueSeekrBrowserTheme(darkTheme = true) {
                CustomLayoutScreen(
                    config = config,
                    activeProfileId = activeProfile,
                    profilesConfig = profiles,
                    hapticsEnabled = haptics,
                    showHoldProgressIndicator = showIndicator,
                    onSelectProfile = { target ->
                        activeProfile = target
                        config = profiles.profileFor(target).layoutConfig
                    },
                    onRestoreProfileDefault = { target ->
                        profiles = profiles.restoreDefault(target)
                        if (activeProfile == target) {
                            config = profiles.profileFor(target).layoutConfig
                        }
                    },
                    onToggleHaptics = { haptics = it },
                    onToggleHoldIndicator = { showIndicator = it },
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

        composeRule.onNodeWithTag("nav_preview_btn_home").performClick()
        composeRule.waitForIdle()
        assertTrue(executed.isEmpty())

        composeRule.onNodeWithTag("nav_long_press_dropdown").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_long_opt_bookmarks").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_preview_hold_summary").performScrollTo().assertTextContains("Bookmark", substring = true, ignoreCase = true)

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
