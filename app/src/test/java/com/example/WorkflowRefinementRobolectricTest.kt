package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.manga.CbzChapterItem
import com.example.manga.ExcluderEntryItem
import com.example.manga.ExcluderItemStatus
import com.example.manga.ExcluderStatusFilter
import com.example.manga.ExcluderViewerUiState
import com.example.manga.LibraryFileStatus
import com.example.manga.LibraryFileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkflowRefinementRobolectricTest {

    @Test
    fun `CbzChapterItem isCbz is true only for CBZ files and defaults status accurately`() {
        val uri = Uri.parse("content://test/doc/1")
        val cbz = CbzChapterItem(
            documentUri = uri,
            sourceTreeUri = "content://test/tree",
            seriesFolder = "Series",
            fileName = "ch01.cbz",
            chapterKey = "k1",
            sizeBytes = 100L,
            lastModifiedMs = 1L,
            coverCacheFile = null,
            comicInfo = null,
            pageCount = 10,
        )
        val zip = cbz.copy(fileName = "ch02.zip", fileType = LibraryFileType.ZIP, fileStatus = LibraryFileStatus.AWAITING_CONVERSION)
        val pdf = cbz.copy(fileName = "ch03.pdf", fileType = LibraryFileType.PDF, fileStatus = LibraryFileStatus.AWAITING_CONVERSION)

        assertTrue(cbz.isCbz)
        assertEquals(LibraryFileStatus.READY_TO_READ, cbz.fileStatus)
        assertFalse(zip.isCbz)
        assertEquals(LibraryFileStatus.AWAITING_CONVERSION, zip.fileStatus)
        assertFalse(pdf.isCbz)
        assertEquals(LibraryFileStatus.AWAITING_CONVERSION, pdf.fileStatus)
    }

    @Test
    fun `Excluder Viewer menu label and status strings resolve properly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Excluder Manga Viewer", context.getString(R.string.excluder_viewer_menu_item))
        assertEquals("Ready to Read", context.getString(R.string.library_status_ready_to_read))
        assertEquals("Awaiting Conversion", context.getString(R.string.library_status_awaiting_conversion))
        assertEquals("CBZ • Relocate", context.getString(R.string.qc_kind_cbz_relocate))
        assertEquals("PDF • Convert", context.getString(R.string.qc_kind_pdf_rasterize))
        assertEquals("ZIP • Convert", context.getString(R.string.qc_kind_zip_convert))
    }

    @Test
    fun `ExcluderViewerUiState filters entries with real Android Uri`() {
        val u1 = Uri.parse("content://excluder/ready")
        val u2 = Uri.parse("content://excluder/failed")
        val u3 = Uri.parse("content://excluder/partial")
        val ready = ExcluderEntryItem("1", u1, "Ready", true, "", "", 500L, 1L, ExcluderItemStatus.READY_FOR_REFIX, 4, 4)
        val failed = ExcluderEntryItem("2", u2, "Failed", true, "", "", 50L, 1L, ExcluderItemStatus.FAILED, 0, 1)
        val partial = ExcluderEntryItem("3", u3, "Partial", true, "", "", 200L, 1L, ExcluderItemStatus.PARTIAL_RECOVERY, 2, 3)

        val state = ExcluderViewerUiState(allEntriesInFolder = listOf(ready, failed, partial))
        assertEquals(3, state.copy(selectedFilter = ExcluderStatusFilter.ALL).filteredEntries.size)
        assertEquals(1, state.copy(selectedFilter = ExcluderStatusFilter.READY_FOR_REFIX).filteredEntries.size)
        assertEquals(1, state.copy(selectedFilter = ExcluderStatusFilter.FAILED).filteredEntries.size)
        assertEquals(1, state.copy(selectedFilter = ExcluderStatusFilter.PARTIAL_RECOVERY).filteredEntries.size)
    }
}
