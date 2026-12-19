package com.example

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.prefs.BrowserSettingsState
import com.example.manga.BackgroundJobKind
import com.example.manga.CbzBuilder
import com.example.manga.CbzPageInput
import com.example.manga.ComicInfoMetadata
import com.example.manga.DirectoryAccessStatus
import com.example.manga.DirectoryHealthChecker
import com.example.manga.MangaBackgroundWorkCoordinator
import com.example.manga.QuickConverterPreviewItem
import com.example.manga.QuickConverterUiState
import com.example.manga.SafLibrarySaver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpgradeFeaturesRobolectricTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `manifest declares foreground dataSync and POST_NOTIFICATIONS without broad storage permissions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()

        assertTrue(perms.contains("android.permission.POST_NOTIFICATIONS"))
        assertTrue(perms.contains("android.permission.FOREGROUND_SERVICE"))
        assertTrue(perms.contains("android.permission.FOREGROUND_SERVICE_DATA_SYNC"))
        assertFalse(perms.contains("android.permission.MANAGE_EXTERNAL_STORAGE"))
        assertFalse(perms.contains("android.permission.READ_EXTERNAL_STORAGE"))
        assertFalse(perms.contains("android.permission.READ_MEDIA_IMAGES"))
        assertFalse(perms.contains("android.permission.READ_MEDIA_VIDEO"))
    }

    @Test
    fun `library overflow menu uses exact required labels`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Re-Formatted", context.getString(R.string.cbz_reformat_button))
        assertEquals("Quick CBZ Converter", context.getString(R.string.quick_converter_button))
        assertEquals("Re-Fix", context.getString(R.string.refix_button))
        assertEquals("MangaFolder", context.getString(R.string.settings_manga_folder))
        assertEquals("CBZ Converter Path", context.getString(R.string.settings_converter_output_folder))
        assertEquals("Excluder Manga", context.getString(R.string.settings_excluder_manga_folder))
    }

    @Test
    fun `directory health checker reports ACCESS_MISSING when unset and NEEDS_RECONNECTION when ungranted`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val missingHealth = DirectoryHealthChecker.evaluate(context, BrowserSettingsState())
        assertEquals(DirectoryAccessStatus.ACCESS_MISSING, missingHealth.mangaFolder.accessStatus)
        assertEquals(DirectoryAccessStatus.ACCESS_MISSING, missingHealth.cbzConverterPath.accessStatus)
        assertEquals(DirectoryAccessStatus.ACCESS_MISSING, missingHealth.excluderManga.accessStatus)
        assertFalse(missingHealth.coreLibraryReady)
        assertFalse(missingHealth.isExcluderReady)
        assertFalse(missingHealth.anyConfiguredNeedsReconnection)

        val ungrantedHealth = DirectoryHealthChecker.evaluate(
            context,
            BrowserSettingsState(
                mangaLibraryUri = "content://com.android.externalstorage.documents/tree/primary%3AManga",
                converterOutputUri = "content://com.android.externalstorage.documents/tree/primary%3AOut",
                excluderMangaUri = "content://com.android.externalstorage.documents/tree/primary%3AExcluder",
            ),
        )
        assertEquals(DirectoryAccessStatus.NEEDS_RECONNECTION, ungrantedHealth.mangaFolder.accessStatus)
        assertEquals(DirectoryAccessStatus.NEEDS_RECONNECTION, ungrantedHealth.cbzConverterPath.accessStatus)
        assertEquals(DirectoryAccessStatus.NEEDS_RECONNECTION, ungrantedHealth.excluderManga.accessStatus)
        assertTrue(ungrantedHealth.anyConfiguredNeedsReconnection)
        assertFalse(ungrantedHealth.allRequiredReady)
    }

    @Test
    fun `background work coordinator enforces single active job mutex and writes checkpoint`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var cancelled = false
        val jobId1 = MangaBackgroundWorkCoordinator.tryAcquireJob(
            context = context,
            kind = BackgroundJobKind.QUICK_CONVERTER,
            title = "Quick CBZ Converter",
            total = 5,
            currentLabel = "Ch 1.zip",
            onCancelRequested = { cancelled = true },
        )
        assertNotNull(jobId1)
        assertTrue(MangaBackgroundWorkCoordinator.isAnyJobRunning())

        // Second concurrent job must be rejected
        val jobId2 = MangaBackgroundWorkCoordinator.tryAcquireJob(
            context = context,
            kind = BackgroundJobKind.RE_FIX,
            title = "Re-Fix",
            total = 2,
            currentLabel = "BrokenFolder",
            onCancelRequested = {},
        )
        assertNull(jobId2)

        // Progress updates checkpoint
        MangaBackgroundWorkCoordinator.updateProgress(
            context = context,
            jobId = jobId1!!,
            processed = 3,
            total = 5,
            currentLabel = "Ch 4.zip",
        )
        val cp = MangaBackgroundWorkCoordinator.readCheckpoint(context)
        assertNotNull(cp)
        assertEquals("QUICK_CONVERTER", cp?.kind)
        assertEquals(3, cp?.processed)
        assertEquals(5, cp?.total)

        // Cancellation propagates cleanly
        MangaBackgroundWorkCoordinator.requestCancel()
        assertTrue(cancelled)
        assertTrue(MangaBackgroundWorkCoordinator.isCancelRequested(jobId1))

        // Releasing clears active job and checkpoint
        MangaBackgroundWorkCoordinator.releaseJob(context, jobId1)
        assertFalse(MangaBackgroundWorkCoordinator.isAnyJobRunning())
        assertNull(MangaBackgroundWorkCoordinator.readCheckpoint(context))
    }

    @Test
    fun `verifyLocalCbzDecodable accepts valid PNG CBZ and rejects corrupt archive`() = runBlocking {
        val imgFile = tempFolder.newFile("page1.png")
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.BLUE)
        FileOutputStream(imgFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()

        val realSha256 = MessageDigest.getInstance("SHA-256")
            .digest(imgFile.readBytes())
            .joinToString("") { "%02x".format(it) }

        val validCbz = tempFolder.newFile("valid.cbz")
        CbzBuilder.buildAndVerify(
            pages = listOf(CbzPageInput(file = imgFile, extension = "png", sha256 = realSha256)),
            metadata = ComicInfoMetadata(series = "TestSeries", number = "001", pageCount = 1),
            tempFile = validCbz,
        )
        assertTrue(SafLibrarySaver.verifyLocalCbzDecodable(validCbz, expectedPageCount = 1))

        val corruptCbz = tempFolder.newFile("corrupt.cbz").apply {
            writeText("not a real zip or image")
        }
        assertFalse(SafLibrarySaver.verifyLocalCbzDecodable(corruptCbz, expectedPageCount = 1))
    }

    @Test
    fun `quick converter delete after converted defaults off and requires 3-stage approval flag`() {
        val defaultState = QuickConverterUiState()
        assertFalse(defaultState.deleteAfterConvertedChecked)
        assertFalse(defaultState.deleteAfterConvertedApprovedForJob)

        val item = QuickConverterPreviewItem(
            id = "1",
            sourceFolderId = "src_1",
            sourceFolderName = "SRC",
            documentUri = Uri.EMPTY,
            canonicalDocKey = "doc_1",
            zipFileName = "Ch1.zip",
            relativeSourcePath = "SRC/Ch1.zip",
            sizeBytes = 1024L,
            seriesName = "Series",
            chapterNumber = "1",
            paddedNumber = "001",
            coverCacheFile = null,
            selected = true,
        )

        val readySafe = defaultState.copy(
            previewItems = listOf(item),
            isExcluderReady = true,
            isConverterPathReady = true,
            deleteAfterConvertedChecked = false,
            deleteAfterConvertedApprovedForJob = false,
        )
        assertTrue(readySafe.canStartConversion)

        val unapprovedDelete = readySafe.copy(
            deleteAfterConvertedChecked = true,
            deleteAfterConvertedApprovedForJob = false,
        )
        assertFalse(unapprovedDelete.canStartConversion)

        val approvedDelete = readySafe.copy(
            deleteAfterConvertedChecked = true,
            deleteAfterConvertedApprovedForJob = true,
        )
        assertTrue(approvedDelete.canStartConversion)
    }
}
