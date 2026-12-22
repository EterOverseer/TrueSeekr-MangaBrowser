package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.manga.CbzChapterItem
import com.example.manga.CompareMatchItem
import com.example.manga.ContentFingerprintEngine
import com.example.manga.LibraryFileType
import com.example.manga.MangaLibraryUiState
import com.example.manga.QuickConverterUiState
import com.example.manga.SeriesEditUiState
import com.example.manga.CbzReformatUiState
import com.example.manga.LibrarySeriesGroup
import com.example.ui.components.MangaLibraryScreen
import com.example.manga.MatchClassification
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdvancedMangaManagementRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun contentFingerprint_ignoresFilenameAndComicInfoXml() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pngBytes1 = createSolidPng(Color.rgb(20, 120, 220))
        val pngBytes2 = createSolidPng(Color.rgb(220, 80, 40))

        val zipFile = File.createTempFile("OriginalName_01_", ".zip")
        val cbzFile = File.createTempFile("RenamedManga_Ch001_", ".cbz")
        try {
            ZipOutputStream(zipFile.outputStream()).use { zout ->
                zout.putNextEntry(ZipEntry("page_01.png"))
                zout.write(pngBytes1)
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("page_02.png"))
                zout.write(pngBytes2)
                zout.closeEntry()
            }
            ZipOutputStream(cbzFile.outputStream()).use { zout ->
                zout.putNextEntry(ZipEntry("ComicInfo.xml"))
                zout.write("<ComicInfo><Series>Different Metadata</Series><Writer>Someone</Writer></ComicInfo>".toByteArray(StandardCharsets.UTF_8))
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("001.png"))
                zout.write(pngBytes1)
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("002.png"))
                zout.write(pngBytes2)
                zout.closeEntry()
            }

            val fpZip = ContentFingerprintEngine.computeArchiveFingerprint(
                context = context,
                docUri = Uri.fromFile(zipFile),
                fileType = LibraryFileType.ZIP,
            )
            val fpCbz = ContentFingerprintEngine.computeArchiveFingerprint(
                context = context,
                docUri = Uri.fromFile(cbzFile),
                fileType = LibraryFileType.CBZ,
            )
            assertNotNull(fpZip)
            assertNotNull(fpCbz)
            val cmp = ContentFingerprintEngine.compareFingerprints(fpZip!!, fpCbz!!)
            assertEquals(MatchClassification.EXACT_MATCH, cmp.classification)
            assertEquals(2, fpZip.pageCount)
        } finally {
            zipFile.delete()
            cbzFile.delete()
        }
    }

    @Test
    fun compareMatchItem_probableMatchCannotBeSelectedForDelete() {
        val probable = CompareMatchItem(
            id = "1",
            sourceUri = Uri.parse("content://src/1"),
            sourceFileName = "a.zip",
            sourceRelativePath = "a.zip",
            sourceFileType = LibraryFileType.ZIP,
            sourcePageCount = 5,
            sourceSizeBytes = 1000L,
            sourceSequenceHash = "aaa",
            matchedDestUri = Uri.parse("content://dst/1"),
            matchedDestFileName = "a.cbz",
            matchedDestRelativePath = "Series/a.cbz",
            matchedDestPageCount = 5,
            matchedDestSequenceHash = "bbb",
            classification = MatchClassification.PROBABLE_MATCH,
            exactPageRatioPercent = 0,
            similarityPercent = 96,
            detailReason = "probable",
        )
        assertFalse(probable.canSelectForDelete)

        val exact = probable.copy(classification = MatchClassification.EXACT_MATCH)
        assertTrue(exact.canSelectForDelete)
    }

    @Test
    fun multiSelectEligibility_acceptsOnlyCbzItems() {
        val cbz = CbzChapterItem(
            documentUri = Uri.parse("content://lib/ch1.cbz"),
            sourceTreeUri = "content://lib",
            seriesFolder = "S",
            fileName = "ch1.cbz",
            chapterKey = "k1",
            sizeBytes = 100L,
            lastModifiedMs = 1L,
            coverCacheFile = null,
            comicInfo = null,
            pageCount = 1,
            fileType = LibraryFileType.CBZ,
        )
        val zip = cbz.copy(documentUri = Uri.parse("content://lib/ch2.zip"), fileName = "ch2.zip", chapterKey = "k2", fileType = LibraryFileType.ZIP)
        val pdf = cbz.copy(documentUri = Uri.parse("content://lib/ch3.pdf"), fileName = "ch3.pdf", chapterKey = "k3", fileType = LibraryFileType.PDF)

        val eligible = listOf(cbz, zip, pdf).filter { it.isCbz }
        assertEquals(listOf("ch1.cbz"), eligible.map { it.fileName })
    }

    @Test
    fun casSelectionAction_remainsClickableAndDispatchesWithEmptySelection() {
        var casClickCount = 0
        composeRule.setContent {
            MaterialTheme {
                MangaLibraryScreen(
                    state = MangaLibraryUiState(
                        isLibraryOpen = true,
                        isSelectionMode = true,
                    ),
                    isGridView = false,
                    onToggleViewMode = {},
                    quickConverterState = QuickConverterUiState(),
                    seriesEditState = SeriesEditUiState(),
                    cbzReformatState = CbzReformatUiState(),
                    isBackEnabled = false,
                    onClose = {},
                    onSearchQueryChange = {},
                    onChooseFolder = {},
                    onRefresh = {},
                    onImportZipClick = {},
                    onQuickConverterClick = {},
                    onCbzReformatClick = {},
                    onReopenSeriesEdit = {},
                    onEditSeries = { _: LibrarySeriesGroup -> },
                    onOpenChapter = { _, _ -> },
                    onEditChapterInfo = {},
                    onCasSelectedClick = { casClickCount += 1 },
                )
            }
        }

        composeRule.onNodeWithTag("library_selection_cas_button")
            .assertIsEnabled()
            .performClick()
        composeRule.runOnIdle {
            assertEquals(1, casClickCount)
        }
    }

    @Test
    fun newStringResources_existAndAreNonBlank() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val ids = listOf(
            R.string.compare_delete_menu_item,
            R.string.compare_delete_title,
            R.string.quick_move_failed_menu_item,
            R.string.quick_move_failed_title,
            R.string.library_multiselect_cd,
            R.string.library_multiselect_move,
            R.string.library_multiselect_cas,
            R.string.library_move_dialog_title,
            R.string.library_cas_dialog_title,
            R.string.library_conflict_title,
        )
        ids.forEach { id ->
            assertTrue("Missing/blank string resource $id", context.getString(id).isNotBlank())
        }
    }

    private fun createSolidPng(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
        bmp.recycle()
        return baos.toByteArray()
    }
}
