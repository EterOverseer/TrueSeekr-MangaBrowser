package com.example.manga.enhancer

import android.content.Context
import com.example.manga.ImageInspector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

sealed interface ModelVerificationResult {
    data class Verified(val sha256: String, val sizeBytes: Long) : ModelVerificationResult
    data class Rejected(val reason: String) : ModelVerificationResult
}

/**
 * Manages trusted model catalog, resumable HTTPS downloads, SHA-256 verification,
 * Play-Policy-safe data-only validation, persistent storage accounting, and
 * restoration awareness after Backup/Restore.
 *
 * SECURITY:
 * - Only allows HTTPS URLs from explicitly allowlisted trusted hosts.
 * - Rejects executable extensions (.so, .dex, .jar, .apk, .sh, .exe) to obey Play DCL policy.
 * - Verifies SHA-256 checksum before marking a model INSTALLED or allowing load.
 * - Uses persistent filesDir storage (never evictable cacheDir).
 */
class EnhancementModelManager(
    context: Context,
    private val modelsRootDir: File = File(context.filesDir, "manga_enhancer/models"),
) {
    private val metadataFile = File(modelsRootDir, "installed_models.json")
    private val _installedRecords = MutableStateFlow<Map<String, InstalledModelRecord>>(emptyMap())
    val installedRecords: StateFlow<Map<String, InstalledModelRecord>> = _installedRecords.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Map<String, Pair<Long, Long>>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Pair<Long, Long>>> = _downloadProgress.asStateFlow()

    private val _downloadStatuses = MutableStateFlow<Map<String, ModelDownloadStatus>>(emptyMap())
    val downloadStatuses: StateFlow<Map<String, ModelDownloadStatus>> = _downloadStatuses.asStateFlow()

    private val _downloadErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val downloadErrors: StateFlow<Map<String, String>> = _downloadErrors.asStateFlow()

    private val pauseFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val activeDownloads = ConcurrentHashMap<String, Job>()

    init {
        modelsRootDir.mkdirs()
        reloadFromDisk()
    }

    fun reloadFromDisk() {
        val loaded = try {
            if (metadataFile.exists()) {
                InstalledModelRecord.decodeList(metadataFile.readText(Charsets.UTF_8))
            } else {
                emptyList()
            }
        } catch (_: Throwable) {
            emptyList()
        }
        val reconciled = LinkedHashMap<String, InstalledModelRecord>()
        loaded.forEach { rec ->
            val spec = catalogById(rec.modelId)
            val file = if (rec.localPath.isNotBlank()) File(rec.localPath) else modelFileFor(rec.modelId)
            val nextStatus = when {
                spec?.isBuiltIn == true -> ModelDownloadStatus.BUILTIN_READY
                file.exists() && file.length() > 0L -> ModelDownloadStatus.INSTALLED
                else -> ModelDownloadStatus.MISSING_AFTER_RESTORE
            }
            reconciled[rec.modelId] = rec.copy(status = nextStatus, localPath = file.absolutePath)
        }
        _installedRecords.value = reconciled
    }

    fun buildModelItems(
        capability: DeviceCapabilityReport,
        selectedModelId: String,
    ): List<ModelListItemState> {
        val records = _installedRecords.value
        val progress = _downloadProgress.value
        val statuses = _downloadStatuses.value
        val errors = _downloadErrors.value
        return MODEL_CATALOG.map { spec ->
            val rec = records[spec.modelId]
            val compat = evaluateCompatibility(spec, capability)
            val liveStatus = statuses[spec.modelId]
            val status = when {
                spec.isBuiltIn -> ModelDownloadStatus.BUILTIN_READY
                liveStatus != null -> liveStatus
                rec != null -> rec.status
                else -> ModelDownloadStatus.NOT_INSTALLED
            }
            val (dl, tot) = progress[spec.modelId] ?: ((rec?.sizeBytes ?: 0L) to spec.expectedSizeBytes)
            ModelListItemState(
                spec = spec,
                status = status,
                compatibility = compat,
                downloadedBytes = dl,
                totalBytes = tot.coerceAtLeast(spec.expectedSizeBytes),
                verifiedSha256 = rec?.sha256.orEmpty(),
                errorMessage = errors[spec.modelId].orEmpty(),
                isSelected = spec.modelId == selectedModelId,
            )
        }
    }

    fun totalStorageUsedBytes(): Long {
        if (!modelsRootDir.exists()) return 0L
        return modelsRootDir.walkTopDown()
            .filter { it.isFile && it.name != metadataFile.name }
            .sumOf { it.length() }
    }

    fun getVerifiedModelFile(modelId: String): File? {
        val spec = catalogById(modelId) ?: return null
        if (spec.isBuiltIn) return null
        val rec = _installedRecords.value[modelId] ?: return null
        if (rec.status != ModelDownloadStatus.INSTALLED) return null
        val file = if (rec.localPath.isNotBlank()) File(rec.localPath) else modelFileFor(modelId)
        if (!file.exists() || file.length() <= 0L) return null
        val actualSha = try {
            ImageInspector.sha256Hex(file)
        } catch (_: Throwable) {
            return null
        }
        return if (rec.sha256.isNotBlank() && actualSha.equals(rec.sha256, ignoreCase = true)) {
            file
        } else {
            null
        }
    }

    fun exportInstalledMetadata(): List<InstalledModelRecord> =
        _installedRecords.value.values.toList()

    /**
     * Restores model metadata from Backup/Restore WITHOUT importing binaries.
     * Any non-built-in model whose binary is missing on this device is flagged
     * MISSING_AFTER_RESTORE so the user can re-download it safely.
     */
    fun restoreMetadataFromBackup(restored: List<InstalledModelRecord>) {
        val current = _installedRecords.value.toMutableMap()
        restored.forEach { rec ->
            if (!isAllowedModelFileName(rec.fileName) && rec.fileName.isNotBlank()) return@forEach
            val existing = current[rec.modelId]
            val localFile = modelFileFor(rec.modelId)
            val validOnDisk = localFile.exists() && localFile.length() > 0L &&
                rec.sha256.isNotBlank() &&
                runCatching { ImageInspector.sha256Hex(localFile).equals(rec.sha256, ignoreCase = true) }
                    .getOrDefault(false)
            val status = when {
                catalogById(rec.modelId)?.isBuiltIn == true -> ModelDownloadStatus.BUILTIN_READY
                validOnDisk -> ModelDownloadStatus.INSTALLED
                existing?.status == ModelDownloadStatus.INSTALLED -> existing.status
                else -> ModelDownloadStatus.MISSING_AFTER_RESTORE
            }
            current[rec.modelId] = rec.copy(
                localPath = localFile.absolutePath,
                status = status,
            )
        }
        _installedRecords.value = current
        persistMetadata()
    }

    /**
     * Downloads a model file over HTTPS from a trusted host using Range-header resume
     * and verifies its integrity before promoting it from `.part` to persistent storage.
     */
    suspend fun downloadModel(
        modelId: String,
        overrideExpectedSha256: String? = null,
    ): ModelVerificationResult = withContext(Dispatchers.IO) {
        val spec = catalogById(modelId)
            ?: return@withContext ModelVerificationResult.Rejected("Unknown model ID: $modelId")
        if (spec.isBuiltIn) {
            return@withContext ModelVerificationResult.Verified("builtin", 0L)
        }
        val urlCheck = validateTrustedModelUrl(spec.downloadUrl, spec.fileName)
        if (urlCheck != null) {
            _downloadStatuses.update { it + (modelId to ModelDownloadStatus.FAILED) }
            _downloadErrors.update { it + (modelId to urlCheck) }
            return@withContext ModelVerificationResult.Rejected(urlCheck)
        }
        val expectedSha = (overrideExpectedSha256 ?: spec.expectedSha256).trim().lowercase(Locale.US)
        if (expectedSha.isEmpty()) {
            val msg = "No pinned SHA-256 digest configured for ${spec.displayName}. Supply/pin an official checksum before downloading."
            _downloadStatuses.update { it + (modelId to ModelDownloadStatus.FAILED) }
            _downloadErrors.update { it + (modelId to msg) }
            return@withContext ModelVerificationResult.Rejected(msg)
        }

        modelsRootDir.mkdirs()
        val partFile = File(modelsRootDir, "${spec.modelId}.part")
        val targetFile = modelFileFor(spec.modelId)
        val pauseFlag = pauseFlags.getOrPut(modelId) { AtomicBoolean(false) }.also { it.set(false) }
        val cancelFlag = cancelFlags.getOrPut(modelId) { AtomicBoolean(false) }.also { it.set(false) }

        _downloadErrors.update { it - modelId }
        _downloadStatuses.update { it + (modelId to ModelDownloadStatus.DOWNLOADING) }

        var existingBytes = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
        var conn: HttpURLConnection? = null
        try {
            val url = URL(spec.downloadUrl)
            conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                if (existingBytes > 0L) {
                    setRequestProperty("Range", "bytes=$existingBytes-")
                }
            }
            val code = conn.responseCode
            val resolvedHost = conn.url.host.lowercase(Locale.US)
            if (conn.url.protocol.lowercase(Locale.US) != "https" || !isTrustedHost(resolvedHost)) {
                throw SecurityException("Blocked redirect to untrusted host: $resolvedHost")
            }
            val resumeAccepted = code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L
            if (code !in 200..299) {
                throw IllegalStateException("Download server returned HTTP $code")
            }
            if (!resumeAccepted) {
                existingBytes = 0L
            }
            val contentLen = conn.contentLengthLong.takeIf { it > 0L } ?: 0L
            val totalExpected = when {
                resumeAccepted && contentLen > 0L -> existingBytes + contentLen
                contentLen > 0L -> contentLen
                else -> spec.expectedSizeBytes
            }
            _downloadProgress.update { it + (modelId to (existingBytes to totalExpected)) }

            val buf = ByteArray(16 * 1024)
            var downloaded = existingBytes
            conn.inputStream.use { input ->
                FileOutputStream(partFile, resumeAccepted).use { out ->
                    while (true) {
                        coroutineContext.ensureActive()
                        if (cancelFlag.get()) {
                            throw CancellationException("Model download cancelled")
                        }
                        if (pauseFlag.get()) {
                            _downloadStatuses.update { it + (modelId to ModelDownloadStatus.PAUSED) }
                            return@withContext ModelVerificationResult.Rejected("Paused")
                        }
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        downloaded += read
                        _downloadProgress.update { it + (modelId to (downloaded to totalExpected)) }
                    }
                    out.flush()
                }
            }

            _downloadStatuses.update { it + (modelId to ModelDownloadStatus.VERIFYING) }
            val verify = verifyModelFile(partFile, expectedSha, spec.fileName)
            when (verify) {
                is ModelVerificationResult.Verified -> {
                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                    val record = InstalledModelRecord(
                        modelId = spec.modelId,
                        engineId = spec.engineId,
                        version = spec.version,
                        sha256 = verify.sha256,
                        fileName = spec.fileName,
                        sizeBytes = verify.sizeBytes,
                        installedAtUtcMs = System.currentTimeMillis(),
                        localPath = targetFile.absolutePath,
                        status = ModelDownloadStatus.INSTALLED,
                    )
                    _installedRecords.update { it + (modelId to record) }
                    persistMetadata()
                    _downloadStatuses.update { it + (modelId to ModelDownloadStatus.INSTALLED) }
                    _downloadProgress.update { it + (modelId to (verify.sizeBytes to verify.sizeBytes)) }
                    verify
                }

                is ModelVerificationResult.Rejected -> {
                    partFile.delete()
                    _downloadStatuses.update { it + (modelId to ModelDownloadStatus.CORRUPTED) }
                    _downloadErrors.update { it + (modelId to verify.reason) }
                    verify
                }
            }
        } catch (e: CancellationException) {
            partFile.delete()
            _downloadStatuses.update { it + (modelId to ModelDownloadStatus.NOT_INSTALLED) }
            _downloadProgress.update { it - modelId }
            throw e
        } catch (e: Throwable) {
            val msg = e.message ?: "Download failed"
            _downloadStatuses.update { it + (modelId to ModelDownloadStatus.FAILED) }
            _downloadErrors.update { it + (modelId to msg) }
            ModelVerificationResult.Rejected(msg)
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
            activeDownloads.remove(modelId)
        }
    }

    /**
     * Verifies and installs a model data file from a local InputStream (e.g., user-selected file).
     * Rejects executables, empty files, and SHA-256 mismatches.
     */
    suspend fun importLocalModelStream(
        modelId: String,
        fileName: String,
        expectedSha256: String,
        inputStream: InputStream,
    ): ModelVerificationResult = withContext(Dispatchers.IO) {
        val spec = catalogById(modelId)
            ?: return@withContext ModelVerificationResult.Rejected("Unknown model ID")
        if (!isAllowedModelFileName(fileName)) {
            return@withContext ModelVerificationResult.Rejected("Disallowed model file extension: $fileName")
        }
        val cleanExpected = expectedSha256.trim().lowercase(Locale.US)
        if (cleanExpected.length != 64 || !cleanExpected.all { it in '0'..'9' || it in 'a'..'f' }) {
            return@withContext ModelVerificationResult.Rejected("Invalid SHA-256 digest format (must be 64 hex chars)")
        }

        modelsRootDir.mkdirs()
        val tempFile = File(modelsRootDir, "${spec.modelId}.import.tmp")
        val targetFile = modelFileFor(spec.modelId)
        try {
            FileOutputStream(tempFile).use { out ->
                inputStream.copyTo(out, bufferSize = 16 * 1024)
                out.flush()
            }
            val verify = verifyModelFile(tempFile, cleanExpected, fileName)
            if (verify is ModelVerificationResult.Verified) {
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                val record = InstalledModelRecord(
                    modelId = spec.modelId,
                    engineId = spec.engineId,
                    version = spec.version,
                    sha256 = verify.sha256,
                    fileName = fileName,
                    sizeBytes = verify.sizeBytes,
                    installedAtUtcMs = System.currentTimeMillis(),
                    localPath = targetFile.absolutePath,
                    status = ModelDownloadStatus.INSTALLED,
                )
                _installedRecords.update { it + (modelId to record) }
                _downloadStatuses.update { it + (modelId to ModelDownloadStatus.INSTALLED) }
                _downloadErrors.update { it - modelId }
                persistMetadata()
            } else {
                tempFile.delete()
            }
            verify
        } catch (e: Throwable) {
            tempFile.delete()
            ModelVerificationResult.Rejected(e.message ?: "Failed to import model")
        }
    }

    fun pauseDownload(modelId: String) {
        pauseFlags[modelId]?.set(true)
    }

    fun cancelDownload(modelId: String) {
        cancelFlags[modelId]?.set(true)
        activeDownloads[modelId]?.cancel()
        File(modelsRootDir, "$modelId.part").delete()
        _downloadStatuses.update { it + (modelId to ModelDownloadStatus.NOT_INSTALLED) }
        _downloadProgress.update { it - modelId }
    }

    fun deleteInstalledModel(modelId: String): Boolean {
        val spec = catalogById(modelId) ?: return false
        if (spec.isBuiltIn) return false
        cancelDownload(modelId)
        val file = modelFileFor(modelId)
        val deleted = !file.exists() || file.delete()
        _installedRecords.update { it - modelId }
        _downloadStatuses.update { it - modelId }
        _downloadProgress.update { it - modelId }
        _downloadErrors.update { it - modelId }
        persistMetadata()
        return deleted
    }

    private fun modelFileFor(modelId: String): File {
        val safeName = catalogById(modelId)?.fileName ?: "$modelId.bin"
        return File(modelsRootDir, "${modelId}_$safeName")
    }

    private fun persistMetadata() {
        try {
            modelsRootDir.mkdirs()
            val tmp = File(modelsRootDir, "installed_models.json.tmp")
            tmp.writeText(InstalledModelRecord.encodeList(_installedRecords.value.values.toList()), Charsets.UTF_8)
            if (metadataFile.exists()) metadataFile.delete()
            if (!tmp.renameTo(metadataFile)) {
                tmp.copyTo(metadataFile, overwrite = true)
                tmp.delete()
            }
        } catch (_: Throwable) {
        }
    }

    companion object {
        private val TRUSTED_HOSTS = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "raw.githubusercontent.com",
            "huggingface.co",
        )

        private val FORBIDDEN_EXTENSIONS = setOf(
            "so", "dex", "jar", "apk", "sh", "exe", "dll", "dylib", "bat", "elf",
        )

        private val ALLOWED_MODEL_EXTENSIONS = setOf(
            "bin", "param", "onnx", "zip", "json", "weights",
        )

        val MODEL_CATALOG: List<EnhancementModelSpec> = listOf(
            EnhancementModelSpec(
                modelId = EnhancementConfig.DEFAULT_BUILTIN_MODEL_ID,
                engineId = EnhancementEngineId.ANIME4K_KOTLIN,
                displayName = "Anime4K Manga Edge Profile v1",
                description = "Built-in offline edge-directed upscaling, bilateral denoising, JPEG deblocking, and halo-clamped sharpening. Works immediately without native NCNN libraries.",
                version = "1.0.0",
                fileName = "anime4k_builtin.json",
                downloadUrl = "",
                expectedSizeBytes = 0L,
                expectedSha256 = "builtin",
                isBuiltIn = true,
                supportedScales = listOf(2, 4),
                minRamMb = 256L,
                requiresNativeRuntime = false,
                licenseNote = "Built-in TrueSeekr pure-Kotlin implementation",
            ),
            EnhancementModelSpec(
                modelId = "realesrgan-x4plus-anime",
                engineId = EnhancementEngineId.REAL_ESRGAN_NCNN,
                displayName = "Real-ESRGAN x4plus Anime",
                description = "High-fidelity neural anime/manga restoration model (NCNN param+bin). Requires bundled NCNN/Vulkan native runtime (.so) built with Android NDK.",
                version = "0.2.5.0",
                fileName = "realesrgan-x4plus-anime.zip",
                downloadUrl = "https://github.com/xinntao/Real-ESRGAN/releases/download/v0.2.5.0/realesrgan-ncnn-vulkan-20220424-ubuntu.zip",
                expectedSizeBytes = 47_000_000L,
                expectedSha256 = "", // Intentionally blank until official SHA-256 is pinned for model weights pack
                isBuiltIn = false,
                supportedScales = listOf(4),
                minRamMb = 1536L,
                requiresNativeRuntime = true,
                licenseNote = "BSD-3-Clause (xinntao/Real-ESRGAN)",
            ),
            EnhancementModelSpec(
                modelId = "realesr-animevideov3-x2",
                engineId = EnhancementEngineId.REAL_ESRGAN_NCNN,
                displayName = "Real-ESRGAN AnimeVideo v3 (2x)",
                description = "Compact fast neural 2x anime/manga model for NCNN/Vulkan. Requires bundled NCNN/Vulkan native runtime (.so).",
                version = "0.2.5.0",
                fileName = "realesr-animevideov3-x2.bin",
                downloadUrl = "https://github.com/xinntao/Real-ESRGAN/releases/download/v0.2.5.0/realesr-animevideov3.pth",
                expectedSizeBytes = 2_500_000L,
                expectedSha256 = "",
                isBuiltIn = false,
                supportedScales = listOf(2, 4),
                minRamMb = 1024L,
                requiresNativeRuntime = true,
                licenseNote = "BSD-3-Clause (xinntao/Real-ESRGAN)",
            ),
            EnhancementModelSpec(
                modelId = "waifu2x-cunet-anime",
                engineId = EnhancementEngineId.WAIFU2X_NCNN,
                displayName = "waifu2x CUnet Anime",
                description = "Classic manga/anime denoise + 2x neural model (NCNN). Requires bundled libtrueseekr_waifu2x_ncnn.so runtime.",
                version = "20220728",
                fileName = "waifu2x-cunet.bin",
                downloadUrl = "https://github.com/nihui/waifu2x-ncnn-vulkan/releases/tag/20220728",
                expectedSizeBytes = 10_000_000L,
                expectedSha256 = "",
                isBuiltIn = false,
                supportedScales = listOf(2),
                minRamMb = 1024L,
                requiresNativeRuntime = true,
                licenseNote = "MIT (nihui/waifu2x-ncnn-vulkan)",
            ),
        )

        fun catalogById(modelId: String): EnhancementModelSpec? =
            MODEL_CATALOG.firstOrNull { it.modelId == modelId }

        fun evaluateCompatibility(
            spec: EnhancementModelSpec,
            capability: DeviceCapabilityReport,
        ): ModelCompatibilityStatus {
            if (spec.requiresNativeRuntime) {
                val available = when (spec.engineId) {
                    EnhancementEngineId.REAL_ESRGAN_NCNN -> capability.realEsrganNativeAvailable
                    EnhancementEngineId.WAIFU2X_NCNN -> capability.waifu2xNativeAvailable
                    EnhancementEngineId.ANIME4K_KOTLIN -> true
                }
                if (!available) return ModelCompatibilityStatus.NATIVE_RUNTIME_MISSING
            }
            if (capability.totalRamMb in 1 until spec.minRamMb) {
                return ModelCompatibilityStatus.LOW_MEMORY
            }
            if (spec.requiresNativeRuntime &&
                capability.supportedAbis.none { it.startsWith("arm64") || it.startsWith("armeabi") || it.startsWith("x86_64") }
            ) {
                return ModelCompatibilityStatus.UNSUPPORTED_ABI
            }
            return ModelCompatibilityStatus.READY
        }

        fun isTrustedHost(host: String): Boolean {
            val normalized = host.trim().lowercase(Locale.US)
            return normalized in TRUSTED_HOSTS
        }

        fun isAllowedModelFileName(fileName: String): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext.isEmpty()) return false
            if (ext in FORBIDDEN_EXTENSIONS) return false
            return ext in ALLOWED_MODEL_EXTENSIONS
        }

        fun validateTrustedModelUrl(url: String, fileName: String): String? {
            if (url.isBlank()) return "Model download URL is empty"
            val parsed = try {
                URI(url)
            } catch (_: Throwable) {
                return "Malformed model URL"
            }
            if (!parsed.scheme.equals("https", ignoreCase = true)) {
                return "Only HTTPS model URLs are permitted"
            }
            val host = parsed.host?.lowercase(Locale.US).orEmpty()
            if (!isTrustedHost(host)) {
                return "Untrusted model host blocked: $host"
            }
            if (!isAllowedModelFileName(fileName)) {
                return "Disallowed model file extension for Play Policy compliance: $fileName"
            }
            return null
        }

        fun verifyModelFile(
            file: File,
            expectedSha256: String,
            fileName: String,
        ): ModelVerificationResult {
            if (!isAllowedModelFileName(fileName)) {
                return ModelVerificationResult.Rejected("Disallowed executable or unknown file extension: $fileName")
            }
            if (!file.exists() || !file.isFile || file.length() <= 0L) {
                return ModelVerificationResult.Rejected("Model file is missing or empty")
            }
            val cleanExpected = expectedSha256.trim().lowercase(Locale.US)
            if (cleanExpected.isEmpty()) {
                return ModelVerificationResult.Rejected("Expected SHA-256 digest is missing")
            }
            val actual = try {
                ImageInspector.sha256Hex(file).lowercase(Locale.US)
            } catch (e: Throwable) {
                return ModelVerificationResult.Rejected("Failed to compute SHA-256: ${e.message}")
            }
            return if (actual == cleanExpected) {
                ModelVerificationResult.Verified(actual, file.length())
            } else {
                ModelVerificationResult.Rejected("SHA-256 mismatch (expected ${cleanExpected.take(12)}…, got ${actual.take(12)}…)")
            }
        }
    }
}
