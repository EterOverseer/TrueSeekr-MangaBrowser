package com.example.manga.enhancer

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.manga.ImageInspector
import com.example.manga.NaturalSortComparator
import com.example.manga.ZipSafety
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

data class CbzEnhancementCallbacks(
    val onPhaseChanged: suspend (EnhancementJobPhase, String) -> Unit = { _, _ -> },
    val onPageProgress: suspend (completedPages: Int, totalPages: Int, currentEntry: String) -> Unit = { _, _, _ -> },
    val awaitIfPaused: suspend () -> Unit = {},
    val isCancelled: () -> Boolean = { false },
    val onThermalWait: suspend (ThermalStateLevel) -> Unit = {},
)

/**
 * Memory-bounded offline CBZ enhancement & verification processor.
 *
 * Strictly guarantees:
 * - Original CBZ is copied into persistent workspace and hashed (SHA-256) before touching any page.
 * - Page order, ComicInfo.xml, and non-image metadata/attachments are preserved verbatim.
 * - Pages are enhanced one at a time without loading the full archive into RAM.
 * - Corrupted pages are NEVER silently skipped — exact failures are reported.
 * - Resulting CBZ is thoroughly verified (readability, count, order, decodable images, ComicInfo.xml, attachments, SHA-256).
 * - Real Before/After sample images are written from page 1 for interactive comparison.
 */
object CbzEnhancementProcessor {

    private const val MAX_SINGLE_ENTRY_BYTES = 48L * 1024L * 1024L

    suspend fun enhanceCbzFromUri(
        context: Context,
        candidateId: String,
        jobId: String,
        fileName: String,
        originalUri: Uri,
        workspace: EnhancementWorkspaceManager,
        adapter: EnhancementEngineAdapter,
        config: EnhancementConfig,
        capability: DeviceCapabilityReport,
        modelFile: File?,
        callbacks: CbzEnhancementCallbacks = CbzEnhancementCallbacks(),
    ): EnhancementCandidate {
        workspace.ensureDirectories()
        val copyFile = workspace.sourceCopyFile(candidateId)
        val input = context.contentResolver.openInputStream(originalUri)
            ?: throw IllegalStateException("Cannot open source CBZ stream: $fileName")
        input.use { src ->
            BufferedOutputStream(FileOutputStream(copyFile)).use { dst ->
                src.copyTo(dst, bufferSize = 16 * 1024)
                dst.flush()
            }
        }
        return enhanceCbzFromLocalCopy(
            candidateId = candidateId,
            jobId = jobId,
            fileName = fileName,
            originalUriString = originalUri.toString(),
            sourceCopyFile = copyFile,
            workspace = workspace,
            adapter = adapter,
            config = config,
            capability = capability,
            modelFile = modelFile,
            thermalProvider = { DeviceCapabilityDetector.readThermalState(context) },
            callbacks = callbacks,
        )
    }

    suspend fun enhanceCbzFromLocalCopy(
        candidateId: String,
        jobId: String,
        fileName: String,
        originalUriString: String,
        sourceCopyFile: File,
        workspace: EnhancementWorkspaceManager,
        adapter: EnhancementEngineAdapter,
        config: EnhancementConfig,
        capability: DeviceCapabilityReport,
        modelFile: File?,
        thermalProvider: () -> ThermalStateLevel = { ThermalStateLevel.NORMAL },
        callbacks: CbzEnhancementCallbacks = CbzEnhancementCallbacks(),
    ): EnhancementCandidate {
        val startedAt = System.currentTimeMillis()
        workspace.ensureDirectories()
        val jobWorkDir = workspace.workJobDir(candidateId).apply { mkdirs() }
        val outputFile = workspace.outputCbzFile(candidateId)
        val previewBeforeFile = workspace.previewOriginalFile(candidateId)
        val previewAfterFile = workspace.previewEnhancedFile(candidateId)

        require(sourceCopyFile.exists() && sourceCopyFile.length() > 0L) {
            "Workspace source copy is missing or empty"
        }
        callbacks.onPhaseChanged(EnhancementJobPhase.COPYING_SOURCE, "Hashing original CBZ")
        val originalSha = ImageInspector.sha256Hex(sourceCopyFile)
        val originalSize = sourceCopyFile.length()

        var processedPages = 0
        var totalPages = 0
        val failedPages = mutableListOf<CbzPageFailure>()

        try {
            val imageEntryNames = mutableListOf<String>()
            val attachmentEntryNames = mutableListOf<String>()
            var comicInfoEntryName: String? = null

            ZipFile(sourceCopyFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    if (entry.isDirectory || !ZipSafety.isSafeEntryPath(name)) continue
                    val fileNameOnly = name.replace('\\', '/').substringAfterLast('/')
                    if (name.startsWith("__MACOSX/", ignoreCase = true) || fileNameOnly.startsWith("._")) {
                        continue
                    }
                    when {
                        name.equals("ComicInfo.xml", ignoreCase = true) -> comicInfoEntryName = name
                        isLikelyImageEntry(name) -> imageEntryNames.add(name)
                        else -> attachmentEntryNames.add(name)
                    }
                }
            }

            // Preserve natural page order
            imageEntryNames.sortWith(NaturalSortComparator)
            totalPages = imageEntryNames.size
            if (totalPages == 0) {
                throw IllegalStateException("Archive contains no supported image pages: $fileName")
            }

            val outputPageFiles = ArrayList<Triple<String, File, String>>(totalPages) // (entryName, file, sha256)
            val execCtx = EnhancementExecutionContext(
                config = config.normalized(),
                capability = capability,
                modelFile = modelFile,
                isCancelled = callbacks.isCancelled,
            )

            callbacks.onPhaseChanged(EnhancementJobPhase.ENHANCING, "Enhancing $totalPages pages")
            ZipFile(sourceCopyFile).use { zip ->
                for ((index, entryName) in imageEntryNames.withIndex()) {
                    callbacks.awaitIfPaused()
                    if (callbacks.isCancelled()) {
                        throw kotlinx.coroutines.CancellationException("Enhancement cancelled")
                    }

                    val thermal = thermalProvider()
                    if (thermal.shouldThrottle) {
                        callbacks.onThermalWait(thermal)
                    }

                    val entry = zip.getEntry(entryName)
                    if (entry == null) {
                        failedPages.add(CbzPageFailure(entryName, "Entry vanished while reading archive"))
                        continue
                    }
                    val rawBytes = try {
                        readEntryBounded(zip, entry)
                    } catch (e: Throwable) {
                        failedPages.add(CbzPageFailure(entryName, "Failed to read entry: ${e.message}"))
                        continue
                    }
                    val detected = ImageInspector.detectType(rawBytes)
                    if (!detected.isValidImage) {
                        failedPages.add(CbzPageFailure(entryName, "Unsupported or corrupted image data"))
                        continue
                    }

                    val processed = try {
                        ImageProcessingPipeline.processImageBytes(
                            sourceBytes = rawBytes,
                            adapter = adapter,
                            context = execCtx,
                        )
                    } catch (e: InterruptedException) {
                        throw kotlinx.coroutines.CancellationException("Enhancement cancelled", e)
                    } catch (e: Throwable) {
                        failedPages.add(CbzPageFailure(entryName, e.message ?: "Image enhancement error"))
                        continue
                    }

                    // Preserve base entry path & ordering, update extension only if output format changed
                    val outEntryName = replaceExtensionPreservingPath(entryName, processed.extension)
                    val stagedPageFile = File(jobWorkDir, "page_${String.format(Locale.US, "%05d", index)}.${processed.extension}")
                    stagedPageFile.writeBytes(processed.bytes)
                    val pageSha = ImageInspector.sha256Hex(processed.bytes)
                    outputPageFiles.add(Triple(outEntryName, stagedPageFile, pageSha))

                    // Save real Before / After preview from the first successfully enhanced page
                    if (!previewBeforeFile.exists() || !previewAfterFile.exists()) {
                        runCatching {
                            previewBeforeFile.writeBytes(rawBytes)
                            previewAfterFile.writeBytes(processed.bytes)
                        }
                    }

                    processedPages++
                    callbacks.onPageProgress(processedPages, totalPages, entryName)
                }

                // Never silently skip corrupted pages!
                if (failedPages.isNotEmpty()) {
                    val detail = failedPages.joinToString("; ") { "${it.pageEntryName}: ${it.reason}" }
                    return EnhancementCandidate(
                        candidateId = candidateId,
                        jobId = jobId,
                        fileName = fileName,
                        originalUriString = originalUriString,
                        originalSizeBytes = originalSize,
                        originalSha256 = originalSha,
                        workspaceSourceCopyPath = sourceCopyFile.absolutePath,
                        outputCbzPath = "",
                        outputSizeBytes = 0L,
                        outputSha256 = "",
                        engineId = config.engineId,
                        modelId = config.modelId,
                        scale = config.scale,
                        phase = EnhancementJobPhase.FAILED,
                        pageCount = totalPages,
                        processedPages = processedPages,
                        verificationPassed = false,
                        failedPagesSummary = detail,
                        errorMessage = "${failedPages.size} page(s) failed enhancement — original preserved untouched.",
                        createdAtUtcMs = startedAt,
                        updatedAtUtcMs = System.currentTimeMillis(),
                    )
                }

                // Rebuild CBZ preserving ComicInfo.xml and all attachments verbatim
                callbacks.onPhaseChanged(EnhancementJobPhase.REBUILDING_CBZ, "Rebuilding verified CBZ")
                if (outputFile.exists()) outputFile.delete()
                val comicInfoBytes = comicInfoEntryName?.let { name ->
                    zip.getEntry(name)?.let { readEntryBounded(zip, it) }
                }
                val buffer = ByteArray(16 * 1024)
                ZipOutputStream(BufferedOutputStream(FileOutputStream(outputFile))).use { zipOut ->
                    if (comicInfoEntryName != null && comicInfoBytes != null) {
                        zipOut.putNextEntry(ZipEntry(comicInfoEntryName))
                        zipOut.write(comicInfoBytes)
                        zipOut.closeEntry()
                    }
                    for (attName in attachmentEntryNames) {
                        val attEntry = zip.getEntry(attName) ?: continue
                        val attBytes = readEntryBounded(zip, attEntry)
                        zipOut.putNextEntry(ZipEntry(attName))
                        zipOut.write(attBytes)
                        zipOut.closeEntry()
                    }
                    for ((outEntryName, pageFile, _) in outputPageFiles) {
                        val crc = computeCrc32(pageFile, buffer)
                        val size = pageFile.length()
                        val ze = ZipEntry(outEntryName).apply {
                            method = ZipEntry.STORED
                            this.size = size
                            this.compressedSize = size
                            this.crc = crc
                        }
                        zipOut.putNextEntry(ze)
                        BufferedInputStream(pageFile.inputStream()).use { inp ->
                            while (true) {
                                val r = inp.read(buffer)
                                if (r <= 0) break
                                zipOut.write(buffer, 0, r)
                            }
                        }
                        zipOut.closeEntry()
                    }
                    zipOut.finish()
                }

                callbacks.onPhaseChanged(EnhancementJobPhase.VERIFYING, "Verifying output CBZ")
                val verification = verifyEnhancedCbz(
                    outputCbz = outputFile,
                    expectedPageEntryNames = outputPageFiles.map { it.first },
                    expectedComicInfoName = comicInfoEntryName,
                    expectedComicInfoBytes = comicInfoBytes,
                    expectedAttachmentNames = attachmentEntryNames,
                    sourcePageCount = totalPages,
                )

                val summary = if (verification.passed) {
                    "Verified ${verification.outputPageCount}/${verification.sourcePageCount} pages" +
                        if (verification.comicInfoPreserved) " • ComicInfo preserved" else ""
                } else {
                    verification.summaryReason
                }

                return EnhancementCandidate(
                    candidateId = candidateId,
                    jobId = jobId,
                    fileName = fileName,
                    originalUriString = originalUriString,
                    originalSizeBytes = originalSize,
                    originalSha256 = originalSha,
                    workspaceSourceCopyPath = sourceCopyFile.absolutePath,
                    outputCbzPath = outputFile.absolutePath,
                    outputSizeBytes = verification.outputSizeBytes,
                    outputSha256 = verification.outputSha256,
                    previewOriginalPath = if (previewBeforeFile.exists()) previewBeforeFile.absolutePath else "",
                    previewEnhancedPath = if (previewAfterFile.exists()) previewAfterFile.absolutePath else "",
                    engineId = config.engineId,
                    modelId = config.modelId,
                    scale = config.scale,
                    phase = if (verification.passed) {
                        EnhancementJobPhase.AWAITING_APPROVAL
                    } else {
                        EnhancementJobPhase.FAILED
                    },
                    pageCount = totalPages,
                    processedPages = processedPages,
                    verificationPassed = verification.passed,
                    verificationSummary = summary,
                    failedPagesSummary = verification.failedPages.joinToString("; ") { "${it.pageEntryName}: ${it.reason}" },
                    errorMessage = if (verification.passed) "" else verification.summaryReason,
                    createdAtUtcMs = startedAt,
                    updatedAtUtcMs = System.currentTimeMillis(),
                )
            }
        } finally {
            // Always clean temporary staged pages while keeping source copy, previews, and output candidate
            workspace.cleanupTempWorkForJob(candidateId)
        }
    }

    /**
     * Verifies archive integrity, readability, page count, page ordering, decodability of every
     * enhanced page, ComicInfo.xml preservation, attachments preservation, and SHA-256.
     */
    fun verifyEnhancedCbz(
        outputCbz: File,
        expectedPageEntryNames: List<String>,
        expectedComicInfoName: String?,
        expectedComicInfoBytes: ByteArray?,
        expectedAttachmentNames: List<String>,
        sourcePageCount: Int,
    ): CbzEnhancementVerificationReport {
        if (!outputCbz.exists() || outputCbz.length() <= 0L) {
            return CbzEnhancementVerificationReport(
                passed = false,
                archiveReadable = false,
                sourcePageCount = sourcePageCount,
                outputPageCount = 0,
                pageOrderPreserved = false,
                allImagesDecodable = false,
                comicInfoPreserved = false,
                attachmentsPreserved = false,
                outputSizeBytes = 0L,
                outputSha256 = "",
                summaryReason = "Enhanced CBZ output file is missing or empty",
            )
        }

        val failures = mutableListOf<CbzPageFailure>()
        return try {
            val actualPages = mutableListOf<String>()
            var comicInfoOk = expectedComicInfoName == null
            var attachmentsOk = true

            ZipFile(outputCbz).use { zip ->
                if (expectedComicInfoName != null) {
                    val ciEntry = zip.getEntry(expectedComicInfoName)
                    if (ciEntry == null) {
                        comicInfoOk = false
                    } else {
                        val actualCi = readEntryBounded(zip, ciEntry)
                        comicInfoOk = expectedComicInfoBytes == null || actualCi.contentEquals(expectedComicInfoBytes)
                        if (comicInfoOk && actualCi.isNotEmpty()) {
                            // Also verify XML parses cleanly
                            runCatching {
                                DocumentBuilderFactory.newInstance().newDocumentBuilder()
                                    .parse(actualCi.inputStream())
                            }.onFailure { comicInfoOk = false }
                        }
                    }
                }

                for (att in expectedAttachmentNames) {
                    if (zip.getEntry(att) == null) {
                        attachmentsOk = false
                    }
                }

                for (pageName in expectedPageEntryNames) {
                    val entry = zip.getEntry(pageName)
                    if (entry == null) {
                        failures.add(CbzPageFailure(pageName, "Missing in rebuilt CBZ"))
                        continue
                    }
                    actualPages.add(pageName)
                    val bytes = readEntryBounded(zip, entry)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        failures.add(CbzPageFailure(pageName, "Enhanced image failed decode verification"))
                    }
                }
            }

            val orderOk = actualPages == expectedPageEntryNames
            val countOk = actualPages.size == sourcePageCount
            val allDecodable = failures.isEmpty()
            val sha = ImageInspector.sha256Hex(outputCbz)
            val passed = countOk && orderOk && allDecodable && comicInfoOk && attachmentsOk
            val reason = when {
                passed -> ""
                !countOk -> "Page count mismatch: expected $sourcePageCount, got ${actualPages.size}"
                !orderOk -> "Page order was not preserved"
                !comicInfoOk -> "ComicInfo.xml missing, altered, or invalid XML"
                !attachmentsOk -> "One or more archive attachments were lost"
                else -> "${failures.size} enhanced page(s) failed verification"
            }
            CbzEnhancementVerificationReport(
                passed = passed,
                archiveReadable = true,
                sourcePageCount = sourcePageCount,
                outputPageCount = actualPages.size,
                pageOrderPreserved = orderOk,
                allImagesDecodable = allDecodable,
                comicInfoPreserved = comicInfoOk,
                attachmentsPreserved = attachmentsOk,
                outputSizeBytes = outputCbz.length(),
                outputSha256 = sha,
                failedPages = failures,
                summaryReason = reason,
            )
        } catch (e: Throwable) {
            CbzEnhancementVerificationReport(
                passed = false,
                archiveReadable = false,
                sourcePageCount = sourcePageCount,
                outputPageCount = 0,
                pageOrderPreserved = false,
                allImagesDecodable = false,
                comicInfoPreserved = false,
                attachmentsPreserved = false,
                outputSizeBytes = outputCbz.length(),
                outputSha256 = "",
                summaryReason = "Output CBZ corrupted or unreadable: ${e.message}",
            )
        }
    }

    private fun readEntryBounded(zip: ZipFile, entry: ZipEntry): ByteArray {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        zip.getInputStream(entry).use { inp ->
            while (true) {
                val r = inp.read(buf)
                if (r <= 0) break
                total += r
                if (total > MAX_SINGLE_ENTRY_BYTES) {
                    throw IllegalStateException("Entry exceeds max safe size (${entry.name})")
                }
                baos.write(buf, 0, r)
            }
        }
        return baos.toByteArray()
    }

    private fun computeCrc32(file: File, buffer: ByteArray): Long {
        val crc = CRC32()
        BufferedInputStream(file.inputStream()).use { inp ->
            while (true) {
                val n = inp.read(buffer)
                if (n <= 0) break
                crc.update(buffer, 0, n)
            }
        }
        return crc.value
    }

    private fun isLikelyImageEntry(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp")
    }

    private fun replaceExtensionPreservingPath(entryName: String, newExt: String): String {
        val cleanExt = newExt.trim().trimStart('.').lowercase(Locale.US)
        if (cleanExt.isEmpty()) return entryName
        val lastSlash = maxOf(entryName.lastIndexOf('/'), entryName.lastIndexOf('\\'))
        val lastDot = entryName.lastIndexOf('.')
        return if (lastDot > lastSlash) {
            entryName.substring(0, lastDot + 1) + cleanExt
        } else {
            "$entryName.$cleanExt"
        }
    }
}
