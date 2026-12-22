package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.manga.CbzChapterItem
import com.example.manga.CbzReformatUiState
import com.example.manga.CompareAndDeleteUiState
import com.example.manga.DirectoryAccessStatus
import com.example.manga.DirectoryHealthSnapshot
import com.example.manga.LibrarySeriesGroup
import com.example.manga.MangaLibraryUiState
import com.example.manga.QuickConverterUiState
import com.example.manga.QuickMoveFailedUiState
import com.example.manga.SeriesEditUiState
import com.example.manga.SystemDirectoryRoleStatus
import com.example.manga.enhancer.Anime4kKotlinAdapter
import com.example.manga.enhancer.CbzEnhancementProcessor
import com.example.manga.enhancer.DeviceCapabilityDetector
import com.example.manga.enhancer.EnhancementCandidate
import com.example.manga.enhancer.EnhancementConfig
import com.example.manga.enhancer.EnhancementEngineId
import com.example.manga.enhancer.EnhancementJobPhase
import com.example.manga.enhancer.EnhancementModelManager
import com.example.manga.enhancer.EnhancementPreset
import com.example.manga.enhancer.EnhancementWorkspaceManager
import com.example.manga.enhancer.MangaEnhancerUiState
import com.example.ui.components.CompareAndDeleteScreen
import com.example.ui.components.EnhancementCenterScreen
import com.example.ui.components.InitialSetupScreen
import com.example.ui.components.MangaLibraryScreen
import com.example.ui.components.QuickMoveFailedDialog
import com.example.ui.theme.TrueSeekrBrowserTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MangaEnhancerAndSetupRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun testCapabilities() = DeviceCapabilityDetector.evaluateCapabilities(
        androidSdkInt = 34,
        primaryAbi = "arm64-v8a",
        supportedAbis = listOf("arm64-v8a"),
        cpuCoreCount = 8,
        totalRamMb = 4096,
        availableRamMb = 2048,
        availableStorageMb = 4000,
        vulkanSupported = false,
        vulkanApiVersion = "No",
        vulkanHardwareLevel = -1,
        realEsrganNativeAvailable = false,
        waifu2xNativeAvailable = false,
    )

    @Test
    fun initialSetupScreen_displaysImportBackupCardAndInvokesCallback() {
        var importClicked = false
        var rootFolderPicked = false
        val emptyRole = com.example.manga.SystemDirectoryRoleStatus(
            kind = com.example.manga.DefaultDirectoryKind.MANGA_LIBRARY,
            title = "MangaFolder",
            treeUri = "",
            isConfigured = false,
            accessStatus = DirectoryAccessStatus.ACCESS_MISSING,
            folderDisplayHint = "Not selected",
        )
        val health = DirectoryHealthSnapshot(
            mangaFolder = emptyRole,
            cbzConverterPath = emptyRole.copy(
                kind = com.example.manga.DefaultDirectoryKind.DESTINATION,
                title = "CBZ Converter Path",
            ),
            excluderManga = emptyRole.copy(
                kind = com.example.manga.DefaultDirectoryKind.EXCLUDER_MANGA,
                title = "Excluder Manga",
            ),
            notificationPermissionGranted = false,
        )
        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                InitialSetupScreen(
                    health = health,
                    canDismissBack = false,
                    onChooseRootFolder = { rootFolderPicked = true },
                    onChooseMangaFolder = {},
                    onChooseConverterPath = {},
                    onChooseExcluderManga = {},
                    onNotificationPermissionResult = {},
                    onContinueAllReady = {},
                    onContinueLimited = {},
                    onImportBackup = { importClicked = true },
                )
            }
        }
        composeRule.onNodeWithTag("setup_root_folder_card").assertIsDisplayed()
        composeRule.onNodeWithTag("setup_root_folder_button").performClick()
        assertTrue(rootFolderPicked)
        composeRule.onNodeWithTag("setup_import_backup_card").assertIsDisplayed()
        composeRule.onNodeWithTag("setup_import_backup_button").performClick()
        assertTrue(importClicked)
    }

    @Test
    fun mangaLibrary_showsMultiSelectEnhanceButtonAndBackgroundBanners() {
        var enhanceClicked = false
        var reopenCompareClicked = false
        var reopenQuickMoveClicked = false
        var reopenEnhancerClicked = false
        val chapter = CbzChapterItem(
            documentUri = Uri.parse("content://example/ch1.cbz"),
            sourceTreeUri = "content://example",
            seriesFolder = "Demo",
            fileName = "ch1.cbz",
            chapterKey = "ch1",
            sizeBytes = 1024L,
            lastModifiedMs = 1L,
            coverCacheFile = null,
            comicInfo = null,
            pageCount = 10,
        )
        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                MangaLibraryScreen(
                    state = MangaLibraryUiState(
                        isLibraryOpen = true,
                        hasValidPermission = true,
                        isSelectionMode = true,
                        selectedChapterKeys = setOf("ch1"),
                        seriesGroups = listOf(LibrarySeriesGroup("Demo", "Demo", null, listOf(chapter))),
                    ),
                    isGridView = false,
                    onToggleViewMode = {},
                    quickConverterState = QuickConverterUiState(),
                    seriesEditState = SeriesEditUiState(),
                    cbzReformatState = CbzReformatUiState(),
                    onClose = {},
                    onSearchQueryChange = {},
                    onChooseFolder = {},
                    onRefresh = {},
                    onImportZipClick = {},
                    onQuickConverterClick = {},
                    onCbzReformatClick = {},
                    onEnhanceSelectedClick = { enhanceClicked = true },
                    compareAndDeleteActiveInBackground = true,
                    onReopenCompareAndDelete = { reopenCompareClicked = true },
                    quickMoveFailedActiveInBackground = true,
                    onReopenQuickMoveFailed = { reopenQuickMoveClicked = true },
                    enhancerActiveInBackground = true,
                    enhancerStatusText = "Enhancing page 2/10",
                    onOpenEnhancementCenter = { reopenEnhancerClicked = true },
                    onReopenSeriesEdit = {},
                    onEditSeries = {},
                    onOpenChapter = { _, _ -> },
                    onEditChapterInfo = {},
                )
            }
        }
        composeRule.onNodeWithTag("library_selection_enhance_button").assertIsDisplayed().performClick()
        assertTrue(enhanceClicked)
        composeRule.onNodeWithTag("library_compare_active_banner").assertIsDisplayed().performClick()
        assertTrue(reopenCompareClicked)
        composeRule.onNodeWithTag("library_quick_move_active_banner").assertIsDisplayed().performClick()
        assertTrue(reopenQuickMoveClicked)
        composeRule.onNodeWithTag("library_enhancer_active_banner").assertIsDisplayed().performClick()
        assertTrue(reopenEnhancerClicked)
    }

    @Test
    fun compareAndDeleteScreen_exposesRunInBackgroundAndCancelWhileActive() {
        var compareCancelled = false

        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                CompareAndDeleteScreen(
                    state = CompareAndDeleteUiState(isOpen = true, isScanning = true, scanStatusText = "Scanning…"),
                    onClose = {},
                    onRescan = {},
                    onSelectFilter = {},
                    onToggleSelectItem = {},
                    onToggleSelectAllExact = {},
                    onPreviewItem = {},
                    onDismissPreview = {},
                    onRequestDelete = {},
                    onConfirmDelete = {},
                    onDismissDeleteConfirm = {},
                    onDismissDeleteSummary = {},
                    onCancelActive = { compareCancelled = true },
                )
            }
        }
        composeRule.onNodeWithTag("compare_run_background_button").assertIsDisplayed()
        composeRule.onNodeWithTag("compare_cancel_job_button").assertIsDisplayed().performClick()
        assertTrue(compareCancelled)
    }

    @Test
    fun quickMoveFailedDialog_exposesRunInBackgroundAndCancelWhileActive() {
        var quickMoveCancelled = false

        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                QuickMoveFailedDialog(
                    state = QuickMoveFailedUiState(isOpen = true, isMoving = true, progressText = "Moving 1/5"),
                    onConfirmMove = {},
                    onDismiss = {},
                    onCancelActive = { quickMoveCancelled = true },
                )
            }
        }
        composeRule.onNodeWithTag("quick_move_cancel_button").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_move_cancel_job_button").assertIsDisplayed().performClick()
        assertTrue(quickMoveCancelled)
    }

    @Test
    fun enhancementCenterScreen_rendersCapabilitiesPresetsAndTriggersPresetSelection() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val caps = testCapabilities()
        val mgr = EnhancementModelManager(context)
        var selectedPreset: EnhancementPreset? = null

        val uiState = MangaEnhancerUiState(
            isCenterOpen = true,
            capabilities = caps,
            modelItems = mgr.buildModelItems(caps, EnhancementConfig.DEFAULT_BUILTIN_MODEL_ID),
            config = EnhancementConfig(),
            candidates = listOf(
                EnhancementCandidate(
                    candidateId = "cand1",
                    jobId = "job1",
                    fileName = "Vol1_Ch1.cbz",
                    originalUriString = "content://example/ch1.cbz",
                    originalSizeBytes = 1000L,
                    originalSha256 = "abc",
                    workspaceSourceCopyPath = "",
                    outputCbzPath = "",
                    outputSizeBytes = 2500L,
                    outputSha256 = "def",
                    engineId = EnhancementEngineId.ANIME4K_KOTLIN,
                    modelId = EnhancementConfig.DEFAULT_BUILTIN_MODEL_ID,
                    scale = 2,
                    phase = EnhancementJobPhase.AWAITING_APPROVAL,
                    pageCount = 12,
                    processedPages = 12,
                    verificationPassed = true,
                    verificationSummary = "Verified 12/12 pages • ComicInfo preserved",
                    createdAtUtcMs = 1L,
                    updatedAtUtcMs = 2L,
                ),
            ),
        )

        composeRule.setContent {
            TrueSeekrBrowserTheme(darkTheme = true) {
                EnhancementCenterScreen(
                    state = uiState,
                    onClose = {},
                    onRefreshCapabilities = {},
                    onSelectPreset = { selectedPreset = it },
                    onSelectEngine = {},
                    onSelectModel = {},
                    onUpdateConfig = {},
                    onDownloadModel = {},
                    onPauseModelDownload = {},
                    onCancelModelDownload = {},
                    onDeleteModel = {},
                    onStartEnhancement = {},
                    onCancelCandidateJob = {},
                    onOpenPreview = {},
                    onDismissPreview = {},
                    onApproveReplace = {},
                    onKeepOriginal = {},
                    onDismissCandidate = {},
                    onOpenProcessCenter = {},
                )
            }
        }
        composeRule.onNodeWithTag("enhancement_center_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("enhancer_capabilities_card").assertIsDisplayed()
        composeRule.onNodeWithTag("enhancer_preset_old_scan_recovery").performClick()
        assertEquals(EnhancementPreset.OLD_SCAN_RECOVERY, selectedPreset)
    }

    @Test
    fun cbzEnhancementProcessor_preservesOrderComicInfoAndAttachmentsAndVerifiesPages() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val root = File(context.cacheDir, "test_cbz_enh_${System.nanoTime()}").apply { mkdirs() }
            val ws = EnhancementWorkspaceManager(root).apply { ensureDirectories() }
            val sourceCbz = ws.sourceCopyFile("t1")

            // Create a real CBZ with 2 pages, ComicInfo.xml, and an attachment
            val comicXml = "<ComicInfo><Series>Test Manga</Series><Number>1</Number></ComicInfo>".toByteArray(Charsets.UTF_8)
            val noteBytes = "translator notes".toByteArray(Charsets.UTF_8)
            val bmp = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
            val pngBytes = ByteArrayOutputStream().use { baos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
                baos.toByteArray()
            }
            bmp.recycle()

            ZipOutputStream(FileOutputStream(sourceCbz)).use { zout ->
                zout.putNextEntry(ZipEntry("ComicInfo.xml"))
                zout.write(comicXml)
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("notes.txt"))
                zout.write(noteBytes)
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("002.png"))
                zout.write(pngBytes)
                zout.closeEntry()
                zout.putNextEntry(ZipEntry("001.png"))
                zout.write(pngBytes)
                zout.closeEntry()
            }

            val result = CbzEnhancementProcessor.enhanceCbzFromLocalCopy(
                candidateId = "t1",
                jobId = "jt1",
                fileName = "test.cbz",
                originalUriString = sourceCbz.toURI().toString(),
                sourceCopyFile = sourceCbz,
                workspace = ws,
                adapter = Anime4kKotlinAdapter(),
                config = EnhancementConfig(scale = 2, denoiseStrength = 0.2f, sharpenStrength = 0.2f),
                capability = testCapabilities(),
                modelFile = null,
            )

            assertTrue("Expected CBZ verification to pass: ${result.errorMessage}", result.verificationPassed)
            assertEquals(EnhancementJobPhase.AWAITING_APPROVAL, result.phase)
            assertEquals(2, result.processedPages)
            assertTrue(File(result.previewOriginalPath).exists())
            assertTrue(File(result.previewEnhancedPath).exists())

            ZipFile(File(result.outputCbzPath)).use { zip ->
                assertEquals(String(comicXml, Charsets.UTF_8), String(zip.getInputStream(zip.getEntry("ComicInfo.xml")).readBytes(), Charsets.UTF_8))
                assertEquals("translator notes", String(zip.getInputStream(zip.getEntry("notes.txt")).readBytes(), Charsets.UTF_8))
                val pageNames = zip.entries().toList().map { it.name }.filter { it.endsWith(".png") }
                assertEquals(listOf("001.png", "002.png"), pageNames)
            }
            root.deleteRecursively()
        }
    }

    @Test
    fun backupCodec_roundTripsV6EnhancerMetadataAndMigratesLegacyV5() {
        val cfg = EnhancementConfig(
            preset = EnhancementPreset.OLD_SCAN_RECOVERY,
            engineId = EnhancementEngineId.ANIME4K_KOTLIN,
            scale = 2,
            denoiseStrength = 0.78f,
            deblockEnabled = true,
            outputFormat = com.example.manga.enhancer.EnhancementOutputFormat.WEBP,
        )
        val modelMeta = com.example.manga.enhancer.InstalledModelRecord.encodeList(
            listOf(
                com.example.manga.enhancer.InstalledModelRecord(
                    modelId = "realesrgan-x4plus-anime",
                    engineId = EnhancementEngineId.REAL_ESRGAN_NCNN,
                    version = "0.2.5.0",
                    sha256 = "a".repeat(64),
                    fileName = "realesrgan-x4plus-anime.zip",
                    sizeBytes = 47_000_000L,
                    installedAtUtcMs = 123456L,
                    status = com.example.manga.enhancer.ModelDownloadStatus.INSTALLED,
                ),
            ),
        )
        val state = com.example.data.prefs.BrowserSettingsState(
            enhancerConfigJson = cfg.toJson(),
            enhancerModelsMetadataJson = modelMeta,
        )
        val encoded = com.example.data.backup.BrowserDataBackupCodec.encode(
            com.example.data.backup.BrowserBackupSnapshot(
                version = com.example.data.backup.BrowserBackupSnapshot.CURRENT_VERSION,
                settings = com.example.data.backup.BackupSettingsRecord.fromSettings(state),
            ),
        )
        assertEquals(7, com.example.data.backup.BrowserBackupSnapshot.CURRENT_VERSION)
        val parsed = com.example.data.backup.BrowserDataBackupCodec.decode(encoded)
        assertTrue(parsed is com.example.data.backup.BackupParseResult.Success)
        val restoredSettings = (parsed as com.example.data.backup.BackupParseResult.Success).snapshot.settings!!.applyOnto(com.example.data.prefs.BrowserSettingsState())
        assertEquals(EnhancementPreset.OLD_SCAN_RECOVERY, EnhancementConfig.fromJson(restoredSettings.enhancerConfigJson).preset)
        assertEquals(com.example.manga.enhancer.EnhancementOutputFormat.WEBP, EnhancementConfig.fromJson(restoredSettings.enhancerConfigJson).outputFormat)
        val restoredModels = com.example.manga.enhancer.InstalledModelRecord.decodeList(restoredSettings.enhancerModelsMetadataJson)
        assertEquals(1, restoredModels.size)
        assertEquals("realesrgan-x4plus-anime", restoredModels[0].modelId)

        // Legacy v5 backup still imports cleanly with compatibility warning
        val v5Json = """{"format":"trueseekr_browser_backup","version":5,"settings":{"homepageUrl":"https://example.org"}}"""
        val v5Parsed = com.example.data.backup.BrowserDataBackupCodec.decode(v5Json)
        assertTrue(v5Parsed is com.example.data.backup.BackupParseResult.Success)
        assertTrue((v5Parsed as com.example.data.backup.BackupParseResult.Success).snapshot.compatibilityWarnings.isNotEmpty())
    }
}
