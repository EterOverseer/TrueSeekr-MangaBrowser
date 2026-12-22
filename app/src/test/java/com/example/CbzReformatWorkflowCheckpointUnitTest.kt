package com.example

import android.net.Uri
import com.example.manga.CbzReformatPlanInput
import com.example.manga.CbzReformatStage
import com.example.manga.CbzReformatUiState
import com.example.manga.CbzReformatPlanItem
import com.example.manga.CbzReformatPreviewEntry
import com.example.manga.CbzReformatWorkflowCheckpointCodec
import com.example.manga.ComicInfoMetadata
import com.example.manga.SafRecursiveCbzEntry
import com.example.media.BrowserMediaController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CbzReformatWorkflowCheckpointUnitTest {

    @Test
    fun reformatRemainsAnActiveJobWhileScanningAndWaitingForReview() {
        assertTrue(
            CbzReformatUiState(
                stage = CbzReformatStage.SCANNING,
                processJobId = "job-scan",
            ).isJobActiveInBackground,
        )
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
    fun reviewCheckpointRoundTripsSafUrisSelectionAndComicInfo() {
        val sourceUri = Uri.parse("content://provider/tree/root/document/root%2FSeries%2Fchapter.cbz")
        val parentUri = Uri.parse("content://provider/tree/root/document/root%2FSeries")
        val ancestorUri = Uri.parse("content://provider/tree/root/document/root")
        val metadata = ComicInfoMetadata(
            series = "Series",
            number = "12.5",
            title = "The chapter title",
            tags = "Action, Fantasy",
            genre = "Adventure",
            seriesGroup = "Arc One",
            rightToLeft = false,
            languageIso = "en",
            web = "https://example.org/series",
            volume = "2",
            writer = "Writer",
            summary = "Summary text",
            pageCount = 28,
            extraRawFields = mapOf("Translator" to "Translator A"),
        )
        val safEntry = SafRecursiveCbzEntry(
            documentUri = sourceUri,
            parentDocUri = parentUri,
            parentFolderName = "Series",
            ancestorDirUris = listOf(ancestorUri),
            fileName = "Series - 12.5.cbz",
            relativePath = "Series/Series - 12.5.cbz",
            sizeBytes = 12_345L,
            lastModifiedMs = 1_700_000_000_000L,
        )
        val input = CbzReformatPlanInput(
            id = sourceUri.toString(),
            relativePath = safEntry.relativePath,
            fileName = safEntry.fileName,
            parentFolderName = safEntry.parentFolderName,
            comicInfo = metadata,
            pageCount = 28,
        )
        val plan = CbzReformatPlanItem(
            input = input,
            targetSeriesFolder = "Series",
            targetFileName = "Series - 012.5.cbz",
            targetRelativePath = "Series/Series - 012.5.cbz",
            isMoveToOtherUnmodified = false,
            updatedMetadata = metadata.copy(number = "12.5", pageCount = 28),
            sortChapterNumber = "12.5",
        )
        val item = CbzReformatPreviewEntry(
            id = sourceUri.toString(),
            safEntry = safEntry,
            plan = plan,
            selected = false,
        )

        val encoded = CbzReformatWorkflowCheckpointCodec.encode(
            targetFolderUri = "content://provider/tree/root/document/root/CBZ",
            targetFolderDisplay = "CBZ",
            totalDiscoveredCbz = 4,
            previewItems = listOf(item),
        )
        val decoded = CbzReformatWorkflowCheckpointCodec.decode(encoded)

        assertNotNull(decoded)
        requireNotNull(decoded)
        assertEquals("content://provider/tree/root/document/root/CBZ", decoded.targetFolderUri)
        assertEquals("CBZ", decoded.targetFolderDisplay)
        assertEquals(4, decoded.totalDiscoveredCbz)
        assertEquals(1, decoded.previewItems.size)
        val restored = decoded.previewItems.single()
        assertFalse(restored.selected)
        assertEquals(sourceUri, restored.safEntry.documentUri)
        assertEquals(parentUri, restored.safEntry.parentDocUri)
        assertEquals(listOf(ancestorUri), restored.safEntry.ancestorDirUris)
        assertEquals(safEntry.sizeBytes, restored.safEntry.sizeBytes)
        assertEquals(metadata, restored.plan.input.comicInfo)
        assertEquals(plan.targetRelativePath, restored.plan.targetRelativePath)
        assertEquals(plan.updatedMetadata, restored.plan.updatedMetadata)
        assertEquals(plan.sortChapterNumber, restored.plan.sortChapterNumber)
    }

    @Test
    fun reviewCheckpointRejectsWrongKindAndUnsupportedVersion() {
        assertNull(CbzReformatWorkflowCheckpointCodec.decode("""{"kind":"other","version":1}"""))
        assertNull(CbzReformatWorkflowCheckpointCodec.decode("""{"kind":"cbz_reformat","version":999}"""))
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
        assertTrue(script.contains("mediaKeys"))
        assertTrue(script.contains("mediaCount"))
    }
}
