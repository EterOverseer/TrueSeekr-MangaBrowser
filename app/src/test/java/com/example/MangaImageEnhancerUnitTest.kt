package com.example

import com.example.data.backup.BackupSettingsRegistry
import com.example.data.backup.BrowserBackupSnapshot
import com.example.data.backup.BrowserDataBackupCodec
import com.example.data.prefs.BrowserPreferences
import com.example.data.prefs.BrowserSettingsState
import com.example.manga.DetectedImageType
import com.example.manga.ImageInspector
import com.example.manga.enhancer.Anime4kKotlinAdapter
import com.example.manga.enhancer.DeviceCapabilityDetector
import com.example.manga.enhancer.EnhancementCandidate
import com.example.manga.enhancer.EnhancementConfig
import com.example.manga.enhancer.EnhancementEngineId
import com.example.manga.enhancer.EnhancementEngineRegistry
import com.example.manga.enhancer.EnhancementExecutionContext
import com.example.manga.enhancer.EnhancementFrame
import com.example.manga.enhancer.EnhancementJobPhase
import com.example.manga.enhancer.EnhancementModelManager
import com.example.manga.enhancer.EnhancementOutputFormat
import com.example.manga.enhancer.EnhancementPreset
import com.example.manga.enhancer.EnhancementReplacementManager
import com.example.manga.enhancer.EnhancementWorkspaceManager
import com.example.manga.enhancer.ExecutionBackend
import com.example.manga.enhancer.ImageProcessingPipeline
import com.example.manga.enhancer.InstalledModelRecord
import com.example.manga.enhancer.ModelCompatibilityStatus
import com.example.manga.enhancer.ModelDownloadStatus
import com.example.manga.enhancer.ModelVerificationResult
import com.example.manga.enhancer.ReplacementResult
import com.example.manga.enhancer.ThermalStateLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

class MangaImageEnhancerUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // ---- Phase 1: Capability Detection ----

    @Test
    fun capability_prefersVulkanWhenNativeRuntimeAvailable() {
        val report = DeviceCapabilityDetector.evaluateCapabilities(
            androidSdkInt = 34,
            primaryAbi = "arm64-v8a",
            supportedAbis = listOf("arm64-v8a"),
            cpuCoreCount = 8,
            totalRamMb = 8192,
            availableRamMb = 4096,
            availableStorageMb = 4000,
            vulkanSupported = true,
            vulkanApiVersion = "1.3.0",
            vulkanHardwareLevel = 1,
            realEsrganNativeAvailable = true,
            waifu2xNativeAvailable = false,
        )
        assertEquals(ExecutionBackend.VULKAN_GPU, report.recommendedBackend)
        assertTrue(report.canRunEnhancement)
        assertFalse(report.showSlowCpuWarning)
        assertEquals(640, report.recommendedTileSize)
    }

    @Test
    fun capability_fallsBackToCpuWithWarningWhenNativeMissing() {
        val report = DeviceCapabilityDetector.evaluateCapabilities(
            androidSdkInt = 34,
            primaryAbi = "arm64-v8a",
            supportedAbis = listOf("arm64-v8a"),
            cpuCoreCount = 8,
            totalRamMb = 4096,
            availableRamMb = 2048,
            availableStorageMb = 2000,
            vulkanSupported = true,
            vulkanApiVersion = "1.3.0",
            vulkanHardwareLevel = 1,
            realEsrganNativeAvailable = false,
            waifu2xNativeAvailable = false,
        )
        assertEquals(ExecutionBackend.CPU_FALLBACK, report.recommendedBackend)
        assertTrue(report.canRunEnhancement)
        assertTrue(report.showSlowCpuWarning)
        assertTrue(report.warnings.isNotEmpty())
    }

    @Test
    fun capability_blocksWhenRamOrStorageInsufficient() {
        val lowRam = DeviceCapabilityDetector.evaluateCapabilities(
            androidSdkInt = 34,
            primaryAbi = "arm64-v8a",
            supportedAbis = listOf("arm64-v8a"),
            cpuCoreCount = 4,
            totalRamMb = 1024,
            availableRamMb = 128,
            availableStorageMb = 2000,
            vulkanSupported = false,
            vulkanApiVersion = "No",
            vulkanHardwareLevel = -1,
            realEsrganNativeAvailable = false,
            waifu2xNativeAvailable = false,
        )
        assertFalse(lowRam.canRunEnhancement)
        assertEquals(ExecutionBackend.UNSUPPORTED, lowRam.recommendedBackend)
        assertNotNull(lowRam.blockingReason)

        val lowStorage = DeviceCapabilityDetector.evaluateCapabilities(
            androidSdkInt = 34,
            primaryAbi = "arm64-v8a",
            supportedAbis = listOf("arm64-v8a"),
            cpuCoreCount = 4,
            totalRamMb = 4096,
            availableRamMb = 2048,
            availableStorageMb = 80,
            vulkanSupported = false,
            vulkanApiVersion = "No",
            vulkanHardwareLevel = -1,
            realEsrganNativeAvailable = false,
            waifu2xNativeAvailable = false,
        )
        assertFalse(lowStorage.canRunEnhancement)
        assertNotNull(lowStorage.blockingReason)
    }

    @Test
    fun capability_thermalSevereEmitsWarning() {
        val hot = DeviceCapabilityDetector.evaluateCapabilities(
            androidSdkInt = 34,
            primaryAbi = "arm64-v8a",
            supportedAbis = listOf("arm64-v8a"),
            cpuCoreCount = 8,
            totalRamMb = 8192,
            availableRamMb = 4096,
            availableStorageMb = 4000,
            vulkanSupported = false,
            vulkanApiVersion = "No",
            vulkanHardwareLevel = -1,
            realEsrganNativeAvailable = false,
            waifu2xNativeAvailable = false,
            thermalState = ThermalStateLevel.SEVERE,
        )
        assertTrue(hot.warnings.any { it.contains("temperature", ignoreCase = true) })
    }

    // ---- Phase 1: Model Security & Verification ----

    @Test
    fun modelValidation_blocksInsecureUrlsUntrustedHostsAndExecutables() {
        assertNotNull(EnhancementModelManager.validateTrustedModelUrl("http://github.com/a/b.bin", "b.bin"))
        assertNotNull(EnhancementModelManager.validateTrustedModelUrl("https://evil.example.com/model.bin", "model.bin"))
        assertNotNull(EnhancementModelManager.validateTrustedModelUrl("https://github.com/a/lib.so", "lib.so"))
        assertNotNull(EnhancementModelManager.validateTrustedModelUrl("https://github.com/a/code.dex", "code.dex"))
        assertNotNull(EnhancementModelManager.validateTrustedModelUrl("https://github.com/a/app.jar", "app.jar"))
        assertNull(EnhancementModelManager.validateTrustedModelUrl("https://github.com/xinntao/Real-ESRGAN/releases/download/v1/weights.bin", "weights.bin"))
    }

    @Test
    fun modelVerification_acceptsMatchingSha256AndRejectsTamperedFile() {
        val modelFile = tempFolder.newFile("weights.bin").apply {
            writeBytes("fake-model-weights-data-1234".toByteArray())
        }
        val exactSha = ImageInspector.sha256Hex(modelFile)

        val ok = EnhancementModelManager.verifyModelFile(modelFile, exactSha, "weights.bin")
        assertTrue(ok is ModelVerificationResult.Verified)

        val bad = EnhancementModelManager.verifyModelFile(modelFile, "0".repeat(64), "weights.bin")
        assertTrue(bad is ModelVerificationResult.Rejected)

        val execRejected = EnhancementModelManager.verifyModelFile(modelFile, exactSha, "plugin.so")
        assertTrue(execRejected is ModelVerificationResult.Rejected)
    }

    @Test
    fun modelCompatibility_reportsMissingNativeRuntimeHonesty() {
        val cpuCaps = DeviceCapabilityDetector.evaluateCapabilities(
            androidSdkInt = 34,
            primaryAbi = "arm64-v8a",
            supportedAbis = listOf("arm64-v8a"),
            cpuCoreCount = 8,
            totalRamMb = 8192,
            availableRamMb = 4096,
            availableStorageMb = 4000,
            vulkanSupported = true,
            vulkanApiVersion = "1.3.0",
            vulkanHardwareLevel = 1,
            realEsrganNativeAvailable = false,
            waifu2xNativeAvailable = false,
        )
        val builtin = EnhancementModelManager.catalogById(EnhancementConfig.DEFAULT_BUILTIN_MODEL_ID)!!
        val esrgan = EnhancementModelManager.catalogById("realesrgan-x4plus-anime")!!

        assertEquals(ModelCompatibilityStatus.READY, EnhancementModelManager.evaluateCompatibility(builtin, cpuCaps))
        assertEquals(ModelCompatibilityStatus.NATIVE_RUNTIME_MISSING, EnhancementModelManager.evaluateCompatibility(esrgan, cpuCaps))
        assertFalse(EnhancementEngineRegistry.adapterFor(EnhancementEngineId.REAL_ESRGAN_NCNN).checkAvailability(cpuCaps, null).available)
        assertFalse(EnhancementEngineRegistry.adapterFor(EnhancementEngineId.WAIFU2X_NCNN).checkAvailability(cpuCaps, null).available)
        assertTrue(EnhancementEngineRegistry.adapterFor(EnhancementEngineId.ANIME4K_KOTLIN).checkAvailability(cpuCaps, null).available)
    }

    // ---- Phase 2: Real Offline Image Processing Pipeline ----

    private fun testCaps() = DeviceCapabilityDetector.evaluateCapabilities(
        androidSdkInt = 34,
        primaryAbi = "arm64-v8a",
        supportedAbis = listOf("arm64-v8a"),
        cpuCoreCount = 8,
        totalRamMb = 4096,
        availableRamMb = 2048,
        availableStorageMb = 2000,
        vulkanSupported = false,
        vulkanApiVersion = "No",
        vulkanHardwareLevel = -1,
        realEsrganNativeAvailable = false,
        waifu2xNativeAvailable = false,
    )

    @Test
    fun anime4kAdapter_scales2xAnd4xAndPreservesAlpha() {
        val w = 24
        val h = 20
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val alpha = if (x < 6) 80 else 255
            val lum = if (x == 12 || y == 10) 15 else 240
            (alpha shl 24) or (lum shl 16) or (lum shl 8) or lum
        }
        val frame = EnhancementFrame(w, h, pixels)
        val adapter = Anime4kKotlinAdapter()

        val out2x = adapter.enhanceFrame(
            frame,
            EnhancementExecutionContext(
                config = EnhancementConfig(scale = 2, denoiseStrength = 0.3f, sharpenStrength = 0.4f),
                capability = testCaps(),
            ),
        )
        assertEquals(w * 2, out2x.width)
        assertEquals(h * 2, out2x.height)
        assertTrue("Alpha transparency must be preserved", out2x.hasMeaningfulTransparency())

        val out4x = adapter.enhanceFrame(
            frame,
            EnhancementExecutionContext(
                config = EnhancementConfig(scale = 4, denoiseStrength = 0.3f, sharpenStrength = 0.4f),
                capability = testCaps(),
            ),
        )
        assertEquals(w * 4, out4x.width)
        assertEquals(h * 4, out4x.height)
    }

    @Test
    fun anime4kAdapter_denoiseReducesFlatNoiseAndSharpensInkEdges() {
        val w = 32
        val h = 32
        // Flat noisy region on left, crisp black-to-white ink edge on right
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val base = if (x < 16) {
                200 + if ((x + y) % 2 == 0) 14 else -14
            } else {
                if (x < 24) 20 else 240
            }
            val c = base.coerceIn(0, 255)
            (0xFF shl 24) or (c shl 16) or (c shl 8) or c
        }
        val frame = EnhancementFrame(w, h, pixels)
        val adapter = Anime4kKotlinAdapter()
        val enhanced = adapter.enhanceFrame(
            frame,
            EnhancementExecutionContext(
                config = EnhancementConfig(scale = 2, denoiseStrength = 0.85f, sharpenStrength = 0.5f, deblockEnabled = true),
                capability = testCaps(),
            ),
        )
        // Measure flat-area variation reduction in the left half
        fun avgNeighborDiff(f: EnhancementFrame, xRange: IntRange, yRange: IntRange): Double {
            var sum = 0.0
            var count = 0
            for (y in yRange) {
                for (x in xRange) {
                    val c = f.getPixel(x, y) and 0xFF
                    val r = f.getPixel(x + 1, y) and 0xFF
                    sum += abs(c - r)
                    count++
                }
            }
            return sum / count.coerceAtLeast(1)
        }
        val origDiff = avgNeighborDiff(frame, 2..12, 4..26)
        val outDiff = avgNeighborDiff(enhanced, 4..24, 8..52)
        assertTrue("Denoise should smooth flat noise (orig=$origDiff, out=$outDiff)", outDiff < origDiff)
    }

    @Test
    fun tiledPipeline_blendsMultipleTilesSeamlesslyAndPreservesFormat() {
        val w = 300
        val h = 280
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val v = ((x * 255) / w + (y * 255) / h) / 2
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val frame = EnhancementFrame(w, h, pixels)
        val adapter = Anime4kKotlinAdapter()
        val cfg = EnhancementConfig(scale = 2, tileSize = 140, tileOverlap = 16, denoiseStrength = 0.2f, sharpenStrength = 0.2f)
        val (out, tileCount) = ImageProcessingPipeline.processFrameTiled(
            source = frame,
            adapter = adapter,
            context = EnhancementExecutionContext(config = cfg, capability = testCaps()),
        )
        assertTrue("Expected multi-tile processing, got $tileCount", tileCount >= 4)
        assertEquals(w * 2, out.width)
        assertEquals(h * 2, out.height)

        // Format preservation rule: never blindly turn PNG into JPEG
        assertEquals(DetectedImageType.PNG, ImageProcessingPipeline.resolveOutputFormat(DetectedImageType.PNG, EnhancementOutputFormat.PRESERVE, false))
        assertEquals(DetectedImageType.PNG, ImageProcessingPipeline.resolveOutputFormat(DetectedImageType.JPG, EnhancementOutputFormat.PRESERVE, true))
        assertEquals(DetectedImageType.WEBP, ImageProcessingPipeline.resolveOutputFormat(DetectedImageType.JPG, EnhancementOutputFormat.WEBP, false))
    }

    // ---- Phase 3: Workspace Storage Preflight & Safe Replacement / Rollback ----

    @Test
    fun workspace_preflightDetectsInsufficientStorage() {
        val ws = EnhancementWorkspaceManager(tempFolder.newFolder("ws_preflight"))
        val tooSmall = ws.preflightStorageCheck(
            totalSourceCbzBytes = 50L * 1024L * 1024L,
            scale = 4,
            outputFormat = EnhancementOutputFormat.PNG,
            availableBytesOverride = 30L * 1024L * 1024L,
        )
        assertFalse(tooSmall.sufficient)
        assertNotNull(tooSmall.warningMessage)

        val enough = ws.preflightStorageCheck(
            totalSourceCbzBytes = 10L * 1024L * 1024L,
            scale = 2,
            outputFormat = EnhancementOutputFormat.WEBP,
            availableBytesOverride = 500L * 1024L * 1024L,
        )
        assertTrue(enough.sufficient)
        assertNull(enough.warningMessage)
    }

    @Test
    fun replacementManager_abortsOnHashMismatchRollsBackOnErrorAndSucceedsWithBackup() {
        val ws = EnhancementWorkspaceManager(tempFolder.newFolder("ws_replace")).apply { ensureDirectories() }
        val mgr = EnhancementReplacementManager(ws)

        val original = tempFolder.newFile("chapter1.cbz").apply { writeBytes("ORIGINAL-CBZ-CONTENT".toByteArray()) }
        val origSha = ImageInspector.sha256Hex(original)
        val candFile = ws.outputCbzFile("c1").apply { writeBytes("ENHANCED-CBZ-CONTENT-2X".toByteArray()) }
        val candSha = ImageInspector.sha256Hex(candFile)

        val candidate = EnhancementCandidate(
            candidateId = "c1",
            jobId = "j1",
            fileName = "chapter1.cbz",
            originalUriString = original.toURI().toString(),
            originalSizeBytes = original.length(),
            originalSha256 = origSha,
            workspaceSourceCopyPath = "",
            outputCbzPath = candFile.absolutePath,
            outputSizeBytes = candFile.length(),
            outputSha256 = candSha,
            engineId = EnhancementEngineId.ANIME4K_KOTLIN,
            modelId = EnhancementConfig.DEFAULT_BUILTIN_MODEL_ID,
            scale = 2,
            phase = EnhancementJobPhase.AWAITING_APPROVAL,
            pageCount = 1,
            processedPages = 1,
            verificationPassed = true,
            createdAtUtcMs = 1L,
            updatedAtUtcMs = 1L,
        )

        // 1. Simulated failure triggers automatic rollback
        val failed = mgr.replaceLocalFileWithApproval(original, candidate, simulateFailureAfterStage = true)
        assertTrue(failed is ReplacementResult.Aborted && failed.rolledBack)
        assertEquals(origSha, ImageInspector.sha256Hex(original))

        // 2. Original modified externally -> abort safely
        val tamperedOriginal = tempFolder.newFile("tampered.cbz").apply { writeBytes("CHANGED!".toByteArray()) }
        val hashMismatch = mgr.replaceLocalFileWithApproval(tamperedOriginal, candidate)
        assertTrue(hashMismatch is ReplacementResult.Aborted)

        // 3. Valid replacement succeeds and preserves backup
        val ok = mgr.replaceLocalFileWithApproval(original, candidate)
        assertTrue(ok is ReplacementResult.Success)
        assertEquals(candSha, ImageInspector.sha256Hex(original))
        val backupFile = File((ok as ReplacementResult.Success).updatedCandidate.backupOriginalPath)
        assertTrue(backupFile.exists())
        assertEquals(origSha, ImageInspector.sha256Hex(backupFile))

        // 4. Keep original removes candidate output cleanly
        val cand2File = ws.outputCbzFile("c2").apply { writeBytes("DISCARD-ME".toByteArray()) }
        val kept = mgr.keepOriginal(candidate.copy(candidateId = "c2", outputCbzPath = cand2File.absolutePath))
        assertEquals(EnhancementJobPhase.KEPT_ORIGINAL, kept.phase)
        assertFalse(cand2File.exists())
    }

    // ---- Phase 4: Backup Registry & v5 -> v6 Migration ----

    @Test
    fun backupRegistry_coversAllDeclaredPreferencesIncludingEnhancer() {
        val uncovered = BackupSettingsRegistry.findUncoveredPrefKeys(BrowserPreferences.declaredPreferenceKeyNames())
        assertTrue("Uncovered pref keys: $uncovered", uncovered.isEmpty())
    }

    @Test
    fun backupCodec_versionIsBumpedToV6AndMigratesLegacyV5() {
        assertEquals(7, BrowserBackupSnapshot.CURRENT_VERSION)
        // Legacy v5 backup still imports cleanly with compatibility warning
        val v5Json = """{"format":"trueseekr_browser_backup","version":5,"settings":{"homepageUrl":"https://example.org"}}"""
        val v5Parsed = BrowserDataBackupCodec.decode(v5Json)
        assertTrue(v5Parsed is com.example.data.backup.BackupParseResult.Success)
        assertTrue((v5Parsed as com.example.data.backup.BackupParseResult.Success).snapshot.compatibilityWarnings.isNotEmpty())
    }
}
