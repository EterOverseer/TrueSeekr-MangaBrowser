package com.example

import com.example.browser.AdBlockProtectionMode
import com.example.browser.BlockingLogBuffer
import com.example.browser.BrowserActionId
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.BrowserCustomLayoutManager
import com.example.browser.NavItemDisplayMode
import com.example.browser.NavigationDecision
import com.example.browser.PopupRedirectGuard
import com.example.manga.CbzDuplicateEngine
import com.example.manga.DuplicateMatchMethod
import com.example.manga.ScannedCbzEntry
import android.media.session.PlaybackState
import com.example.media.BrowserMediaController
import com.example.media.BrowserMediaSessionActionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AdMediaWidgetDuplicateUnitTest {

    @Test
    fun popupGuardRespectsBalancedAggressiveAndMaximumModes() {
        val guard = PopupRedirectGuard(touchWindowMs = 2000L)

        // Balanced allows user-gesture navigation to non-suspicious cross-site target
        guard.protectionMode = AdBlockProtectionMode.BALANCED
        assertEquals(
            NavigationDecision.Allow,
            guard.evaluateNewWindow(
                targetUrl = "https://reader.example.org/ch2",
                isUserGesture = true,
                currentPageUrl = "https://manga.example.com/list",
            ),
        )

        // Aggressive blocks cross-site new window even with gesture
        guard.protectionMode = AdBlockProtectionMode.AGGRESSIVE
        assertTrue(
            guard.evaluateNewWindow(
                targetUrl = "https://reader.example.org/ch2",
                isUserGesture = true,
                currentPageUrl = "https://manga.example.com/list",
            ) is NavigationDecision.Block,
        )
        assertEquals(
            NavigationDecision.Allow,
            guard.evaluateNewWindow(
                targetUrl = "https://manga.example.com/ch2",
                isUserGesture = true,
                currentPageUrl = "https://manga.example.com/list",
            ),
        )

        // Maximum blocks even same-site new window unless allow-once granted
        guard.protectionMode = AdBlockProtectionMode.MAXIMUM
        assertTrue(
            guard.evaluateNewWindow(
                targetUrl = "https://manga.example.com/ch2",
                isUserGesture = true,
                currentPageUrl = "https://manga.example.com/list",
            ) is NavigationDecision.Block,
        )
        guard.grantAllowOnce("https://manga.example.com/ch2")
        assertEquals(
            NavigationDecision.Allow,
            guard.evaluateNewWindow(
                targetUrl = "https://manga.example.com/ch2",
                isUserGesture = true,
                currentPageUrl = "https://manga.example.com/list",
            ),
        )
    }

    @Test
    fun blockingLogBufferStripsQueryStringsAndSecrets() {
        val buffer = BlockingLogBuffer(maxEntries = 10)
        buffer.record(
            rawUrl = "https://ads.tracker.example/pixel?token=secret123&cookie=abc#frag",
            category = "AD",
            reason = "Blocked host",
            mode = AdBlockProtectionMode.AGGRESSIVE,
        )
        val entry = buffer.snapshot().single()
        assertEquals("ads.tracker.example", entry.host)
        assertFalse(entry.host.contains("secret123"))
        assertFalse(entry.host.contains("?"))
    }

    @Test
    fun mediaControllerFormatsTimeAndClampsSpeed() {
        assertEquals("0:05", BrowserMediaController.formatTimeMs(5_000L))
        assertEquals("3:25", BrowserMediaController.formatTimeMs(205_000L))
        assertEquals("1:01:05", BrowserMediaController.formatTimeMs(3_665_000L))

        val ctrl = BrowserMediaController(context = null)
        ctrl.setSpeed(5.0f)
        assertEquals(2.0f, ctrl.state.value.playbackSpeed, 0.001f)
        ctrl.setSpeed(0.1f)
        assertEquals(0.5f, ctrl.state.value.playbackSpeed, 0.001f)
    }

    @Test
    fun mediaSessionAlwaysAdvertisesPreviousPlayPauseAndNextControls() {
        val actions = BrowserMediaSessionActionPolicy.actionsFor(
            com.example.media.BrowserMediaUiState(
                status = com.example.media.MediaPlaybackStatus.PLAYING,
                queue = listOf(
                    com.example.media.MediaQueueItem(
                        id = "current",
                        title = "Current track",
                        sourceHost = "youtube.com",
                        sourceUrl = "https://www.youtube.com/watch?v=current",
                        sourceTabId = 1L,
                    ),
                ),
                currentQueueIndex = 0,
                supportsSeek = true,
            ),
        )

        assertTrue(actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L)
        assertTrue(actions and PlaybackState.ACTION_PLAY_PAUSE != 0L)
        assertTrue(actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L)
    }

    @Test
    fun pageTrackNavigationFallbackTargetsYouTubePlaylistControls() {
        val nextScript = BrowserMediaController.buildPageTrackNavigationScript(next = true)
        val previousScript = BrowserMediaController.buildPageTrackNavigationScript(next = false)

        assertTrue(nextScript.contains(".ytp-next-button"))
        assertTrue(nextScript.contains("ytmusic-player-bar #next-button"))
        assertTrue(previousScript.contains(".ytp-prev-button"))
        assertTrue(previousScript.contains("ytmusic-player-bar #previous-button"))
        assertTrue(nextScript.contains("endsWith('.youtube.com')"))
    }

    @Test
    fun backgroundMediaSessionRemainsPlayingAfterTemporaryWebViewProbeMiss() {
        val ctrl = BrowserMediaController(context = null)
        ctrl.onMediaDetected(
            tabId = 42L,
            title = "Example track",
            sourceUrl = "https://media.example/watch",
            sourceHost = "media.example",
            isVideo = true,
            isPlaying = true,
            positionMs = 12_000L,
            durationMs = 90_000L,
        )

        ctrl.onHostActivityLeaving()
        ctrl.onMediaUnavailable(42L)

        assertEquals(com.example.media.MediaPlaybackStatus.PLAYING, ctrl.state.value.status)
        assertEquals(42L, ctrl.state.value.sourceTabId)
        assertEquals("Example track", ctrl.state.value.title)
        assertTrue(ctrl.state.value.isActive)
        assertTrue(ctrl.state.value.isPlaying)

        // Once the Activity returns, normal missing-source handling can end a stale session.
        ctrl.onHostActivityReturned()
        ctrl.onMediaUnavailable(42L)
        assertEquals(com.example.media.MediaPlaybackStatus.ENDED, ctrl.state.value.status)
        assertEquals(null, ctrl.state.value.sourceTabId)
    }

    @Test
    fun backgroundPlaybackIgnoresTemporaryPausedProbeUntilHostReturns() {
        val ctrl = BrowserMediaController(context = null)
        ctrl.onMediaDetected(
            tabId = 77L,
            title = "Background music",
            sourceUrl = "https://music.example/player",
            sourceHost = "music.example",
            isVideo = false,
            isPlaying = true,
            positionMs = 8_000L,
            durationMs = 120_000L,
        )

        ctrl.onHostActivityLeaving()
        ctrl.onMediaDetected(
            tabId = 77L,
            title = "Background music",
            sourceUrl = "https://music.example/player",
            sourceHost = "music.example",
            isVideo = false,
            isPlaying = false,
            positionMs = 8_000L,
            durationMs = 120_000L,
        )

        assertEquals(com.example.media.MediaPlaybackStatus.PLAYING, ctrl.state.value.status)
        assertTrue(ctrl.state.value.isPlaying)
        assertEquals(77L, ctrl.state.value.sourceTabId)

        ctrl.onHostActivityReturned()
        ctrl.onMediaDetected(
            tabId = 77L,
            title = "Background music",
            sourceUrl = "https://music.example/player",
            sourceHost = "music.example",
            isVideo = false,
            isPlaying = false,
            positionMs = 8_000L,
            durationMs = 120_000L,
        )
        assertEquals(com.example.media.MediaPlaybackStatus.PAUSED, ctrl.state.value.status)
    }

    @Test
    fun playWithoutAvailableWebViewReportsErrorInsteadOfFakePlaying() {
        val ctrl = BrowserMediaController(context = null)
        val keepAliveEvents = mutableListOf<Pair<Long, Boolean>>()
        ctrl.attachKeepAliveListener { tabId, active -> keepAliveEvents.add(tabId to active) }
        ctrl.attachWebViewProvider { null }

        ctrl.onMediaDetected(
            tabId = 99L,
            title = "Track",
            sourceUrl = "https://music.example/t",
            sourceHost = "music.example",
            isVideo = true,
            isPlaying = false,
            positionMs = 1_000L,
            durationMs = 60_000L,
        )
        ctrl.play()

        assertEquals(com.example.media.MediaPlaybackStatus.ERROR, ctrl.state.value.status)
        assertTrue(ctrl.state.value.errorMessage.isNotBlank())
        assertFalse(ctrl.state.value.isPlaying)
        assertTrue(keepAliveEvents.isEmpty())
    }

    @Test
    fun endedMediaInBackgroundReleasesKeepAliveAndDoesNotStayPlaying() {
        val ctrl = BrowserMediaController(context = null)
        val keepAliveState = mutableMapOf<Long, Boolean>()
        ctrl.attachKeepAliveListener { tabId, active -> keepAliveState[tabId] = active }

        ctrl.onMediaDetected(
            tabId = 55L,
            title = "Ending Song",
            sourceUrl = "https://music.example/end",
            sourceHost = "music.example",
            isVideo = false,
            isPlaying = true,
            positionMs = 179_000L,
            durationMs = 180_000L,
        )
        assertEquals(true, keepAliveState[55L])

        ctrl.onHostActivityLeaving()
        ctrl.onMediaDetected(
            tabId = 55L,
            title = "Ending Song",
            sourceUrl = "https://music.example/end",
            sourceHost = "music.example",
            isVideo = false,
            isPlaying = false,
            positionMs = 180_000L,
            durationMs = 180_000L,
            isEnded = true,
        )

        assertEquals(com.example.media.MediaPlaybackStatus.ENDED, ctrl.state.value.status)
        assertEquals(false, keepAliveState[55L])
    }

    @Test
    fun handlePlayScriptResultReportsErrorsPendingPromisesAndEnded() {
        val ctrl = BrowserMediaController(context = null)
        ctrl.onMediaDetected(
            tabId = 12L,
            title = "Clip",
            sourceUrl = "https://video.example/12",
            sourceHost = "video.example",
            isVideo = true,
            isPlaying = true,
            positionMs = 0L,
            durationMs = 30_000L,
        )

        // Pending promise triggers delayed verification poll
        assertTrue(
            ctrl.handlePlayScriptResult(
                token = 0L,
                rawJson = "\"{\\\"found\\\":true,\\\"hasPromise\\\":true,\\\"pending\\\":true}\"",
            ),
        )
        assertEquals(com.example.media.MediaPlaybackStatus.PLAYING, ctrl.state.value.status)

        // Rejection updates status to ERROR with readable detail
        assertFalse(
            ctrl.handlePlayScriptResult(
                token = 0L,
                rawJson = "\"{\\\"found\\\":true,\\\"ok\\\":false,\\\"errorName\\\":\\\"NotAllowedError\\\",\\\"errorMessage\\\":\\\"Blocked\\\"}\"",
            ),
        )
        assertEquals(com.example.media.MediaPlaybackStatus.ERROR, ctrl.state.value.status)
        assertTrue(ctrl.state.value.errorMessage.contains("NotAllowedError"))

        // Missing element reports ERROR instead of silent silence
        assertFalse(
            ctrl.handlePlayScriptResult(
                token = 0L,
                rawJson = "\"{\\\"found\\\":false}\"",
            ),
        )
        assertEquals(com.example.media.MediaPlaybackStatus.ERROR, ctrl.state.value.status)
        assertTrue(ctrl.state.value.errorMessage.contains("No playable media"))

        // Ended media transitions to ENDED
        assertFalse(
            ctrl.handlePlayScriptResult(
                token = 0L,
                rawJson = "\"{\\\"found\\\":true,\\\"ended\\\":true,\\\"ok\\\":false}\"",
            ),
        )
        assertEquals(com.example.media.MediaPlaybackStatus.ENDED, ctrl.state.value.status)
    }

    @Test
    fun transientDuckKeepsPlayingAndVisibilityScriptRespectsFlag() {
        val ctrl = BrowserMediaController(context = null)
        ctrl.onMediaDetected(
            tabId = 15L,
            title = "Podcast",
            sourceUrl = "https://audio.example/ep1",
            sourceHost = "audio.example",
            isVideo = false,
            isPlaying = true,
            positionMs = 5_000L,
            durationMs = 600_000L,
        )

        ctrl.focusChangeListener.onAudioFocusChange(android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(com.example.media.MediaPlaybackStatus.PLAYING, ctrl.state.value.status)

        val enabledScript = com.example.browser.BackgroundPlaybackScripts.buildVisibilityKeepAliveScript(true)
        val disabledScript = com.example.browser.BackgroundPlaybackScripts.buildVisibilityKeepAliveScript(false)
        assertTrue(enabledScript.contains("window.__tsBgPlaybackKeepAlive = true;"))
        assertTrue(disabledScript.contains("window.__tsBgPlaybackKeepAlive = false;"))
        assertTrue(enabledScript.contains("visibilitychange"))
        assertTrue(enabledScript.contains("webkitVisibilityState"))
    }

    @Test
    fun customLayoutKeepsMediaPlayerDisabledByDefaultAndDecouplesDisplayMode() {
        val defaultConfig = BrowserCustomLayoutConfig.decode(null)
        assertFalse(defaultConfig.bottomBarIds.contains(BrowserActionId.MEDIA_PLAYER.id))

        val manager = BrowserCustomLayoutManager()
        val originalShort = defaultConfig.shortPressActionFor(BrowserActionId.PROCESS_CENTER.id)
        val originalLong = defaultConfig.longPressActionFor(BrowserActionId.PROCESS_CENTER.id)

        val updated = manager.setDisplayMode(
            config = defaultConfig,
            buttonId = BrowserActionId.PROCESS_CENTER.id,
            mode = NavItemDisplayMode.PROCESS_BAR,
        )
        assertEquals(NavItemDisplayMode.PROCESS_BAR, updated.displayModeFor(BrowserActionId.PROCESS_CENTER.id))
        assertEquals(originalShort, updated.shortPressActionFor(BrowserActionId.PROCESS_CENTER.id))
        assertEquals(originalLong, updated.longPressActionFor(BrowserActionId.PROCESS_CENTER.id))

        val roundTripped = BrowserCustomLayoutConfig.decode(updated.encode())
        assertEquals(NavItemDisplayMode.PROCESS_BAR, roundTripped.displayModeFor(BrowserActionId.PROCESS_CENTER.id))
    }

    @Test
    fun duplicateEngineDetectsAllFiveMethodsAndChecksBoundariesAndCas() {
        val entries = listOf(
            ScannedCbzEntry("1", "content://t/document/a", "Series Ch 01.cbz", "Series/Series Ch 01.cbz", 1000L, "sha_exact", 5, "pages_exact", 0b101010L),
            ScannedCbzEntry("2", "content://t/document/b", "Series Ch 01 (1).cbz", "Series/Series Ch 01 (1).cbz", 1000L, "sha_exact", 5, "pages_exact", 0b101010L),
            ScannedCbzEntry("3", "content://t/document/c", "Alpha Ch 02.cbz", "Alpha/Alpha Ch 02.cbz", 1200L, "sha_c", 5, "pages_alpha", 0b111100L),
            ScannedCbzEntry("4", "content://t/document/d", "Beta Ch 02.cbz", "Beta/Beta Ch 02.cbz", 1250L, "sha_d", 5, "pages_alpha", 0b111101L),
            ScannedCbzEntry("5", "content://t/document/e", "SoloLeveling Ch 10.cbz", "Solo/SoloLeveling Ch 10.cbz", 2000L, "sha_e", 3, "p_e", null),
            ScannedCbzEntry("6", "content://t/document/f", "SoloLevelin Ch 10.cbz", "Solo/SoloLevelin Ch 10.cbz", 2100L, "sha_f", 3, "p_f", null),
            ScannedCbzEntry("7", "content://t/document/g", "Bleach Ch 05.cbz", "A/Bleach Ch 05.cbz", 1500L, "sha_g", 10, "", null),
            ScannedCbzEntry("8", "content://t/document/h", "Bleach Ch 05 (1).cbz", "B/Bleach Ch 05 (1).cbz", 1500L, "sha_h", 10, "", null),
        )
        val groups = CbzDuplicateEngine.detectGroups(entries)
        val methods = groups.map { it.method }.toSet()
        assertTrue(DuplicateMatchMethod.EXACT_CONTENT in methods)
        assertTrue(DuplicateMatchMethod.PAGE_CONTENT in methods)
        assertTrue(DuplicateMatchMethod.EXACT_FILENAME in methods)
        assertTrue(DuplicateMatchMethod.VISUAL_SIMILARITY in methods)
        assertTrue(DuplicateMatchMethod.SIMILAR_FILENAME in methods)

        // Canonical & SAF boundary safety
        val root = File(System.getProperty("java.io.tmpdir"), "dup_root_test")
        assertTrue(CbzDuplicateEngine.isCanonicalPathWithinRoot(root, File(root, "Series/ch1.cbz")))
        assertFalse(CbzDuplicateEngine.isCanonicalPathWithinRoot(root, File(root, "../outside.cbz")))
        assertTrue(CbzDuplicateEngine.isSafUriWithinTree("content://auth/tree/primary%3ACBZ", "content://auth/tree/primary%3ACBZ/document/ch1.cbz"))
        assertFalse(CbzDuplicateEngine.isSafUriWithinTree("content://auth/tree/primary%3ACBZ", "content://auth/tree/primary%3AOther/document/ch1.cbz"))

        // CAS duplicate check
        val casHits = CbzDuplicateEngine.checkCasSelectionDuplicates(
            selectedNames = listOf("Ch 01.cbz", "Ch 01 (1).cbz", "Ch 02.cbz"),
            existingConverterNames = listOf("Ch 02 - Copy.cbz"),
        )
        assertTrue(casHits.size >= 2)
    }
}
