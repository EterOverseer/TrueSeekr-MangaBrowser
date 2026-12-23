package com.example

import com.example.manga.CbzReformatStage
import com.example.manga.CbzReformatUiState
import com.example.media.BrowserMediaController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CbzReformatWorkflowUnitTest {

    @Test
    fun reformatRemainsAnActiveJobWhileScanningAndWaitingForReview() {
        val scanning = CbzReformatUiState(
            stage = CbzReformatStage.SCANNING,
            processJobId = "job-scan",
            isSheetOpen = false,
        )
        assertTrue(scanning.isJobActiveInBackground)
        assertFalse("ReFormatted must not open a blocking Loading sheet during scan", scanning.isSheetOpen)
        assertTrue(
            CbzReformatUiState(
                stage = CbzReformatStage.PREVIEW,
                processJobId = "job-review",
                isSheetOpen = false,
            ).isJobActiveInBackground,
        )
        assertTrue(
            CbzReformatUiState(
                stage = CbzReformatStage.PROGRESS,
                processJobId = "job-run",
            ).isJobActiveInBackground,
        )
        assertFalse(
            CbzReformatUiState(
                stage = CbzReformatStage.SCANNING,
                processJobId = null,
            ).isJobActiveInBackground,
        )
        assertFalse(
            CbzReformatUiState(
                stage = CbzReformatStage.REPORT,
                processJobId = "job-report",
            ).isJobActiveInBackground,
        )
    }

    @Test
    fun leavingActivityDoesNotPauseDetectedMediaPlayback() {
        val controller = BrowserMediaController(context = null)
        controller.onMediaDetected(
            tabId = 7L,
            title = "Background audio",
            sourceUrl = "https://audio.example/track",
            sourceHost = "audio.example",
            isVideo = false,
            isPlaying = true,
            positionMs = 2_000L,
            durationMs = 120_000L,
        )

        controller.onHostActivityLeaving()

        assertTrue(controller.state.value.isPlaying)
        assertEquals(7L, controller.state.value.sourceTabId)
    }

    @Test
    fun pausedMediaInAnotherTabDoesNotReplaceAnAlreadyPlayingSource() {
        val controller = BrowserMediaController(context = null)
        controller.onMediaDetected(
            tabId = 11L,
            title = "Playing video",
            sourceUrl = "https://video.example/watch/1",
            sourceHost = "video.example",
            isVideo = true,
            isPlaying = true,
            positionMs = 3_000L,
            durationMs = 30_000L,
        )

        controller.onMediaDetected(
            tabId = 12L,
            title = "Paused preview",
            sourceUrl = "https://other.example/",
            sourceHost = "other.example",
            isVideo = true,
            isPlaying = false,
            positionMs = 0L,
            durationMs = 10_000L,
        )

        assertEquals(11L, controller.state.value.sourceTabId)
        assertTrue(controller.state.value.isPlaying)
        assertEquals("Playing video", controller.state.value.title)
    }

    @Test
    fun mediaProbeSelectsPlayingOrReadyHtml5MediaAndReportsDrmStatus() {
        val script = BrowserMediaController.buildProbeScript()

        assertTrue(script.contains("querySelectorAll('video,audio')"))
        assertTrue(script.contains("!x.paused&&!x.ended"))
        assertTrue(script.contains("readyState"))
        assertTrue(script.contains("currentSrc"))
        assertTrue(script.contains("navigator.mediaSession"))
        assertTrue(script.contains("playing.find"))
        assertTrue(script.contains("mediaKeys"))
        assertTrue(script.contains("mediaCount"))
    }
}
