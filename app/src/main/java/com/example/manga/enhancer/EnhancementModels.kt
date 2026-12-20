package com.example.manga.enhancer

import org.json.JSONArray
import org.json.JSONObject

enum class EnhancementEngineId(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val isNeuralRestoration: Boolean,
) {
    ANIME4K_KOTLIN(
        id = "anime4k_kotlin",
        displayName = "Anime4K Edge-Directed (Offline Kotlin)",
        shortLabel = "Anime4K Fast",
        isNeuralRestoration = false,
    ),
    REAL_ESRGAN_NCNN(
        id = "realesrgan_ncnn",
        displayName = "Real-ESRGAN Anime (NCNN/Vulkan)",
        shortLabel = "Real-ESRGAN",
        isNeuralRestoration = true,
    ),
    WAIFU2X_NCNN(
        id = "waifu2x_ncnn",
        displayName = "waifu2x Anime (NCNN/Vulkan)",
        shortLabel = "waifu2x",
        isNeuralRestoration = true,
    ),
    ;

    companion object {
        fun fromId(raw: String?): EnhancementEngineId =
            entries.firstOrNull { it.id == raw } ?: ANIME4K_KOTLIN
    }
}

enum class EnhancementPreset(
    val id: String,
    val displayName: String,
    val description: String,
    val defaultScale: Int,
    val defaultDenoise: Float,
    val defaultSharpen: Float,
    val defaultDeblock: Boolean,
) {
    MANGA_CLEAN(
        id = "manga_clean",
        displayName = "Manga Clean",
        description = "2x upscale • Medium denoise • Moderate detail recovery",
        defaultScale = 2,
        defaultDenoise = 0.45f,
        defaultSharpen = 0.35f,
        defaultDeblock = false,
    ),
    OLD_SCAN_RECOVERY(
        id = "old_scan_recovery",
        displayName = "Old Scan Recovery",
        description = "2x upscale • High denoise • JPEG artifact reduction • Conservative sharpen",
        defaultScale = 2,
        defaultDenoise = 0.78f,
        defaultSharpen = 0.22f,
        defaultDeblock = true,
    ),
    MAXIMUM_QUALITY(
        id = "maximum_quality",
        displayName = "Maximum Quality",
        description = "4x upscale • Medium denoise • High detail recovery • Higher RAM & storage",
        defaultScale = 4,
        defaultDenoise = 0.48f,
        defaultSharpen = 0.50f,
        defaultDeblock = true,
    ),
    CUSTOM(
        id = "custom",
        displayName = "Custom",
        description = "Configure engine, model, scale, denoise, sharpen, tile size, and output format",
        defaultScale = 2,
        defaultDenoise = 0.45f,
        defaultSharpen = 0.35f,
        defaultDeblock = false,
    ),
    ;

    companion object {
        fun fromId(raw: String?): EnhancementPreset =
            entries.firstOrNull { it.id == raw } ?: MANGA_CLEAN
    }
}

enum class EnhancementOutputFormat(
    val id: String,
    val label: String,
    val extension: String,
) {
    PRESERVE("preserve", "Preserve Source", ""),
    PNG("png", "PNG (Lossless)", "png"),
    JPEG("jpeg", "JPEG", "jpg"),
    WEBP("webp", "WebP", "webp"),
    ;

    companion object {
        fun fromId(raw: String?): EnhancementOutputFormat =
            entries.firstOrNull { it.id == raw } ?: PRESERVE
    }
}

data class EnhancementConfig(
    val preset: EnhancementPreset = EnhancementPreset.MANGA_CLEAN,
    val engineId: EnhancementEngineId = EnhancementEngineId.ANIME4K_KOTLIN,
    val modelId: String = DEFAULT_BUILTIN_MODEL_ID,
    val scale: Int = 2,
    val denoiseStrength: Float = 0.45f,
    val sharpenStrength: Float = 0.35f,
    val deblockEnabled: Boolean = false,
    val tileSize: Int = 512,
    val tileOverlap: Int = 24,
    val outputFormat: EnhancementOutputFormat = EnhancementOutputFormat.PRESERVE,
    val compressionQuality: Int = 92,
    val preserveAlpha: Boolean = true,
) {
    fun normalized(): EnhancementConfig {
        val clampedScale = if (scale >= 4) 4 else 2
        val clampedTile = tileSize.coerceIn(128, 1024)
        val clampedOverlap = tileOverlap.coerceIn(8, (clampedTile / 4).coerceAtLeast(8))
        return copy(
            scale = clampedScale,
            denoiseStrength = denoiseStrength.coerceIn(0f, 1f),
            sharpenStrength = sharpenStrength.coerceIn(0f, 1f),
            tileSize = clampedTile,
            tileOverlap = clampedOverlap,
            compressionQuality = compressionQuality.coerceIn(60, 100),
        )
    }

    fun applyPreset(target: EnhancementPreset): EnhancementConfig {
        if (target == EnhancementPreset.CUSTOM) return copy(preset = target)
        return copy(
            preset = target,
            scale = target.defaultScale,
            denoiseStrength = target.defaultDenoise,
            sharpenStrength = target.defaultSharpen,
            deblockEnabled = target.defaultDeblock,
        ).normalized()
    }

    fun toJson(): String = JSONObject().apply {
        put("preset", preset.id)
        put("engineId", engineId.id)
        put("modelId", modelId)
        put("scale", scale)
        put("denoiseStrength", denoiseStrength.toDouble())
        put("sharpenStrength", sharpenStrength.toDouble())
        put("deblockEnabled", deblockEnabled)
        put("tileSize", tileSize)
        put("tileOverlap", tileOverlap)
        put("outputFormat", outputFormat.id)
        put("compressionQuality", compressionQuality)
        put("preserveAlpha", preserveAlpha)
    }.toString()

    companion object {
        const val DEFAULT_BUILTIN_MODEL_ID = "anime4k-manga-fast-v1"

        fun fromJson(raw: String?): EnhancementConfig {
            if (raw.isNullOrBlank()) return EnhancementConfig()
            return try {
                val obj = JSONObject(raw)
                EnhancementConfig(
                    preset = EnhancementPreset.fromId(obj.optString("preset")),
                    engineId = EnhancementEngineId.fromId(obj.optString("engineId")),
                    modelId = obj.optString("modelId").ifBlank { DEFAULT_BUILTIN_MODEL_ID },
                    scale = obj.optInt("scale", 2),
                    denoiseStrength = obj.optDouble("denoiseStrength", 0.45).toFloat(),
                    sharpenStrength = obj.optDouble("sharpenStrength", 0.35).toFloat(),
                    deblockEnabled = obj.optBoolean("deblockEnabled", false),
                    tileSize = obj.optInt("tileSize", 512),
                    tileOverlap = obj.optInt("tileOverlap", 24),
                    outputFormat = EnhancementOutputFormat.fromId(obj.optString("outputFormat")),
                    compressionQuality = obj.optInt("compressionQuality", 92),
                    preserveAlpha = obj.optBoolean("preserveAlpha", true),
                ).normalized()
            } catch (_: Throwable) {
                EnhancementConfig()
            }
        }
    }
}

enum class ExecutionBackend(val id: String, val label: String) {
    VULKAN_GPU("vulkan_gpu", "GPU / Vulkan"),
    CPU_FALLBACK("cpu_fallback", "CPU Fallback"),
    UNSUPPORTED("unsupported", "Unsupported"),
    ;
}

enum class ThermalStateLevel(val label: String, val shouldThrottle: Boolean) {
    NORMAL("Normal", false),
    MODERATE("Warm", false),
    SEVERE("Hot — throttling", true),
    CRITICAL("Critical — paused", true),
    UNKNOWN("Unknown", false),
}

data class DeviceCapabilityReport(
    val androidSdkInt: Int,
    val primaryAbi: String,
    val supportedAbis: List<String>,
    val cpuCoreCount: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val availableStorageMb: Long,
    val vulkanSupported: Boolean,
    val vulkanApiVersion: String,
    val vulkanHardwareLevel: Int,
    val realEsrganNativeAvailable: Boolean,
    val waifu2xNativeAvailable: Boolean,
    val anime4kKotlinAvailable: Boolean = true,
    val recommendedBackend: ExecutionBackend,
    val recommendedTileSize: Int,
    val canRunEnhancement: Boolean,
    val showSlowCpuWarning: Boolean,
    val thermalState: ThermalStateLevel = ThermalStateLevel.NORMAL,
    val warnings: List<String> = emptyList(),
    val blockingReason: String? = null,
)

enum class ModelDownloadStatus(val id: String, val label: String) {
    BUILTIN_READY("builtin_ready", "Built-in Ready"),
    NOT_INSTALLED("not_installed", "Not Installed"),
    DOWNLOADING("downloading", "Downloading"),
    PAUSED("paused", "Paused"),
    VERIFYING("verifying", "Verifying SHA-256"),
    INSTALLED("installed", "Installed"),
    FAILED("failed", "Failed"),
    CORRUPTED("corrupted", "Corrupted"),
    MISSING_AFTER_RESTORE("missing_after_restore", "Missing (Re-download)"),
    ;

    companion object {
        fun fromId(raw: String?): ModelDownloadStatus =
            entries.firstOrNull { it.id == raw } ?: NOT_INSTALLED
    }
}

enum class ModelCompatibilityStatus(val label: String, val isUsable: Boolean) {
    READY("Compatible & Ready", true),
    NATIVE_RUNTIME_MISSING("Requires NDK Native Runtime", false),
    LOW_MEMORY("Insufficient RAM", false),
    UNSUPPORTED_ABI("Unsupported ABI", false),
}

data class EnhancementModelSpec(
    val modelId: String,
    val engineId: EnhancementEngineId,
    val displayName: String,
    val description: String,
    val version: String,
    val fileName: String,
    val downloadUrl: String,
    val expectedSizeBytes: Long,
    /**
     * Pinned SHA-256 hex digest when verified from an official release.
     * Blank means the hash must be supplied/pinned before loading external files
     * (prevents unverified tampering).
     */
    val expectedSha256: String,
    val isBuiltIn: Boolean = false,
    val supportedScales: List<Int> = listOf(2, 4),
    val minRamMb: Long = 512L,
    val requiresNativeRuntime: Boolean = false,
    val licenseNote: String = "",
)

data class InstalledModelRecord(
    val modelId: String,
    val engineId: EnhancementEngineId,
    val version: String,
    val sha256: String,
    val fileName: String,
    val sizeBytes: Long,
    val installedAtUtcMs: Long,
    val localPath: String = "",
    val status: ModelDownloadStatus = ModelDownloadStatus.INSTALLED,
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("modelId", modelId)
        put("engineId", engineId.id)
        put("version", version)
        put("sha256", sha256)
        put("fileName", fileName)
        put("sizeBytes", sizeBytes)
        put("installedAtUtcMs", installedAtUtcMs)
        put("localPath", localPath)
        put("status", status.id)
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): InstalledModelRecord? {
            val id = obj.optString("modelId").trim()
            if (id.isEmpty()) return null
            return InstalledModelRecord(
                modelId = id,
                engineId = EnhancementEngineId.fromId(obj.optString("engineId")),
                version = obj.optString("version", "1.0.0"),
                sha256 = obj.optString("sha256"),
                fileName = obj.optString("fileName"),
                sizeBytes = obj.optLong("sizeBytes", 0L),
                installedAtUtcMs = obj.optLong("installedAtUtcMs", 0L),
                localPath = obj.optString("localPath"),
                status = ModelDownloadStatus.fromId(obj.optString("status")),
            )
        }

        fun encodeList(records: List<InstalledModelRecord>): String {
            val arr = JSONArray()
            records.forEach { arr.put(it.toJsonObject()) }
            return arr.toString()
        }

        fun decodeList(raw: String?): List<InstalledModelRecord> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        fromJsonObject(obj)?.let { add(it) }
                    }
                }
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }
}

data class ModelListItemState(
    val spec: EnhancementModelSpec,
    val status: ModelDownloadStatus,
    val compatibility: ModelCompatibilityStatus,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = spec.expectedSizeBytes,
    val verifiedSha256: String = "",
    val errorMessage: String = "",
    val isSelected: Boolean = false,
) {
    val progressFraction: Float?
        get() = if (totalBytes > 0L && (status == ModelDownloadStatus.DOWNLOADING || status == ModelDownloadStatus.PAUSED)) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
}

enum class EnhancementJobPhase(val id: String, val label: String) {
    PENDING("pending", "Pending"),
    QUEUED("queued", "Queued"),
    COPYING_SOURCE("copying_source", "Copying Original"),
    ENHANCING("enhancing", "Enhancing"),
    REBUILDING_CBZ("rebuilding_cbz", "Rebuilding CBZ"),
    VERIFYING("verifying", "Verification"),
    AWAITING_APPROVAL("awaiting_approval", "Awaiting Approval"),
    REPLACED("replaced", "Replaced"),
    KEPT_ORIGINAL("kept_original", "Kept Original"),
    FAILED("failed", "Failed"),
    CANCELLED("cancelled", "Cancelled"),
    ;

    companion object {
        fun fromId(raw: String?): EnhancementJobPhase =
            entries.firstOrNull { it.id == raw } ?: PENDING
    }
}

data class CbzPageFailure(
    val pageEntryName: String,
    val reason: String,
)

data class CbzEnhancementVerificationReport(
    val passed: Boolean,
    val archiveReadable: Boolean,
    val sourcePageCount: Int,
    val outputPageCount: Int,
    val pageOrderPreserved: Boolean,
    val allImagesDecodable: Boolean,
    val comicInfoPreserved: Boolean,
    val attachmentsPreserved: Boolean,
    val outputSizeBytes: Long,
    val outputSha256: String,
    val failedPages: List<CbzPageFailure> = emptyList(),
    val summaryReason: String = "",
)

data class EnhancementCandidate(
    val candidateId: String,
    val jobId: String,
    val fileName: String,
    val originalUriString: String,
    val originalSizeBytes: Long,
    val originalSha256: String,
    val workspaceSourceCopyPath: String,
    val outputCbzPath: String,
    val outputSizeBytes: Long,
    val outputSha256: String,
    val backupOriginalPath: String = "",
    val previewOriginalPath: String = "",
    val previewEnhancedPath: String = "",
    val engineId: EnhancementEngineId,
    val modelId: String,
    val scale: Int,
    val phase: EnhancementJobPhase,
    val pageCount: Int,
    val processedPages: Int,
    val verificationPassed: Boolean,
    val verificationSummary: String = "",
    val failedPagesSummary: String = "",
    val errorMessage: String = "",
    val createdAtUtcMs: Long,
    val updatedAtUtcMs: Long,
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("candidateId", candidateId)
        put("jobId", jobId)
        put("fileName", fileName)
        put("originalUriString", originalUriString)
        put("originalSizeBytes", originalSizeBytes)
        put("originalSha256", originalSha256)
        put("workspaceSourceCopyPath", workspaceSourceCopyPath)
        put("outputCbzPath", outputCbzPath)
        put("outputSizeBytes", outputSizeBytes)
        put("outputSha256", outputSha256)
        put("backupOriginalPath", backupOriginalPath)
        put("previewOriginalPath", previewOriginalPath)
        put("previewEnhancedPath", previewEnhancedPath)
        put("engineId", engineId.id)
        put("modelId", modelId)
        put("scale", scale)
        put("phase", phase.id)
        put("pageCount", pageCount)
        put("processedPages", processedPages)
        put("verificationPassed", verificationPassed)
        put("verificationSummary", verificationSummary)
        put("failedPagesSummary", failedPagesSummary)
        put("errorMessage", errorMessage)
        put("createdAtUtcMs", createdAtUtcMs)
        put("updatedAtUtcMs", updatedAtUtcMs)
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): EnhancementCandidate? {
            val id = obj.optString("candidateId").trim()
            if (id.isEmpty()) return null
            return EnhancementCandidate(
                candidateId = id,
                jobId = obj.optString("jobId"),
                fileName = obj.optString("fileName"),
                originalUriString = obj.optString("originalUriString"),
                originalSizeBytes = obj.optLong("originalSizeBytes", 0L),
                originalSha256 = obj.optString("originalSha256"),
                workspaceSourceCopyPath = obj.optString("workspaceSourceCopyPath"),
                outputCbzPath = obj.optString("outputCbzPath"),
                outputSizeBytes = obj.optLong("outputSizeBytes", 0L),
                outputSha256 = obj.optString("outputSha256"),
                backupOriginalPath = obj.optString("backupOriginalPath"),
                previewOriginalPath = obj.optString("previewOriginalPath"),
                previewEnhancedPath = obj.optString("previewEnhancedPath"),
                engineId = EnhancementEngineId.fromId(obj.optString("engineId")),
                modelId = obj.optString("modelId"),
                scale = obj.optInt("scale", 2),
                phase = EnhancementJobPhase.fromId(obj.optString("phase")),
                pageCount = obj.optInt("pageCount", 0),
                processedPages = obj.optInt("processedPages", 0),
                verificationPassed = obj.optBoolean("verificationPassed", false),
                verificationSummary = obj.optString("verificationSummary"),
                failedPagesSummary = obj.optString("failedPagesSummary"),
                errorMessage = obj.optString("errorMessage"),
                createdAtUtcMs = obj.optLong("createdAtUtcMs", 0L),
                updatedAtUtcMs = obj.optLong("updatedAtUtcMs", 0L),
            )
        }

        fun encodeList(items: List<EnhancementCandidate>): String {
            val arr = JSONArray()
            items.forEach { arr.put(it.toJsonObject()) }
            return arr.toString()
        }

        fun decodeList(raw: String?): List<EnhancementCandidate> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        fromJsonObject(obj)?.let { add(it) }
                    }
                }
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }
}

data class StoragePreflightResult(
    val sufficient: Boolean,
    val requiredBytes: Long,
    val availableBytes: Long,
    val breakdownSummary: String,
    val warningMessage: String? = null,
)
