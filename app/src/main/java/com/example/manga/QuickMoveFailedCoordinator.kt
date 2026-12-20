package com.example.manga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import com.example.data.repository.BrowserRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream

enum class QuickMoveValidationStatus {
    VALID,
    CORRUPTED,
    UNSUPPORTED,
    PERMISSION_OR_IO,
}

data class QuickMoveValidationResult(
    val status: QuickMoveValidationStatus,
    val reason: String = "",
)

data class QuickMoveFailedItem(
    val documentUri: Uri,
    val fileName: String,
    val relativePath: String,
    val fileType: LibraryFileType,
    val sizeBytes: Long,
    val failureReason: String,
)

data class QuickMoveResultSummary(
    val movedCount: Int,
    val failedCount: Int,
    val skippedIoErrorCount: Int,
    val failureDetails: List<String>,
)

data class QuickMoveFailedUiState(
    val isOpen: Boolean = false,
    val isScanning: Boolean = false,
    val isMoving: Boolean = false,
    val scannedDirectoryName: String = "",
    val scannedTreeUri: String = "",
    val excluderTreeUri: String = "",
    val excluderFolderName: String = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME,
    val totalFilesScanned: Int = 0,
    val skippedIoErrorCount: Int = 0,
    val progressText: String = "",
    val failedItems: List<QuickMoveFailedItem> = emptyList(),
    val errorMessage: String? = null,
    val resultSummary: QuickMoveResultSummary? = null,
) {
    val isJobActiveInBackground: Boolean
        get() = (isScanning || isMoving) && !isOpen
}

class QuickMoveFailedCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val onNotify: (String) -> Unit,
    private val onCompleted: () -> Unit,
    private val processCenter: com.example.process.GlobalProcessCenter? = null,
) {
    private val _state = MutableStateFlow(QuickMoveFailedUiState())
    val state: StateFlow<QuickMoveFailedUiState> = _state.asStateFlow()

    private val tempDir = File(context.cacheDir, "quick_move_failed_temp")
    private var scanJob: Job? = null
    private var moveJob: Job? = null
    @Volatile
    private var activeScanProcessJobId: String? = null
    @Volatile
    private var activeMoveProcessJobId: String? = null

    fun reopen() {
        _state.update { it.copy(isOpen = true) }
    }

    fun openAndScan(currentDirectory: LibraryDirectoryEntry?, currentTreeUri: String) {
        val current = _state.value
        if (current.isScanning || current.isMoving) {
            _state.update { it.copy(isOpen = true) }
            return
        }
        scanJob?.cancel()
        if (currentDirectory == null || currentTreeUri.isBlank()) {
            onNotify("ไม่พบโฟลเดอร์ที่เปิดอยู่")
            return
        }
        if (currentDirectory.defaultKind == DefaultDirectoryKind.EXCLUDER_MANGA) {
            onNotify("ไม่สามารถใช้ Quick Move Failed File ภายในโฟลเดอร์ Excluder Manga ได้")
            return
        }
        if (!SafLibrarySaver.hasReadTreePermission(context, currentTreeUri)) {
            onNotify("ไม่สามารถเข้าถึงโฟลเดอร์ที่เปิดอยู่ กรุณาเชื่อมต่อสิทธิ์ใหม่")
            return
        }

        _state.update {
            QuickMoveFailedUiState(
                isOpen = true,
                isScanning = true,
                scannedDirectoryName = currentDirectory.displayName,
                scannedTreeUri = currentTreeUri,
                progressText = "กำลังเตรียมสแกน ${currentDirectory.displayName}…",
            )
        }

        scanJob = scope.launch(Dispatchers.IO) {
            val settings = repository.settings.first()
            val config = LibraryDirectoryManager.initializeOrSync(
                config = settings.libraryDirectoriesConfig,
                legacyMangaLibraryUri = settings.mangaLibraryUri,
                legacyConverterOutputUri = settings.converterOutputUri,
                legacyExcluderMangaUri = settings.excluderMangaUri,
            )
            val excluderEntry = LibraryDirectoryManager.systemEntry(config, DefaultDirectoryKind.EXCLUDER_MANGA)
            val excluderUri = excluderEntry?.treeUri?.trim().orEmpty()
            val excluderName = excluderEntry?.displayName ?: LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME

            if (excluderUri.isNotBlank() && currentTreeUri.equals(excluderUri, ignoreCase = false)) {
                _state.update {
                    it.copy(
                        isScanning = false,
                        errorMessage = "ไม่สามารถสแกนหรือย้ายไฟล์จาก Excluder Manga เข้าหาตัวเองได้",
                    )
                }
                return@launch
            }

            _state.update {
                it.copy(
                    excluderTreeUri = excluderUri,
                    excluderFolderName = excluderName,
                    progressText = "กำลังค้นหาไฟล์ใน ${currentDirectory.displayName}…",
                )
            }

            val docs = walkCurrentDirectoryOnly(currentTreeUri, excluderUri)
            var scannedCount = 0
            var skippedIo = 0
            val failedList = mutableListOf<QuickMoveFailedItem>()
            tempDir.mkdirs()

            val pcJob = if (docs.isNotEmpty()) {
                processCenter?.startJobOrNull(
                    com.example.process.JobSubmissionRequest(
                        type = com.example.process.ProcessJobType.VALIDATION,
                        displayName = "Scan Failed Files (${currentDirectory.displayName})",
                        sourceLocation = currentDirectory.displayName,
                        destinationLocation = excluderName,
                        totalItems = docs.size,
                        supportsPause = true,
                        isDestructive = false,
                        dedupeKey = "quick_move_scan_${currentTreeUri.hashCode()}",
                        onCancelRequested = { scanJob?.cancel() },
                    ),
                )
            } else {
                null
            }
            activeScanProcessJobId = pcJob?.jobId

            try {
                for (doc in docs) {
                    if (pcJob != null) {
                        processCenter?.awaitIfPaused(pcJob.jobId)
                        if (processCenter?.isCancelRequested(pcJob.jobId) == true) {
                            throw kotlinx.coroutines.CancellationException("Quick Move scan cancelled")
                        }
                    }
                    scannedCount++
                    _state.update {
                        it.copy(
                            totalFilesScanned = scannedCount,
                            progressText = "ตรวจสอบ (${scannedCount}/${docs.size}): ${doc.fileName}",
                        )
                    }
                    pcJob?.let {
                        processCenter?.updateProgress(
                            jobId = it.jobId,
                            completedItems = scannedCount,
                            totalItems = docs.size,
                            currentStage = "Validating archive integrity",
                            currentFile = doc.fileName,
                        )
                    }
                    val validation = validateDocument(doc.documentUri, doc.fileName, doc.fileType, doc.sizeBytes)
                    when (validation.status) {
                        QuickMoveValidationStatus.CORRUPTED -> {
                            failedList.add(
                                QuickMoveFailedItem(
                                    documentUri = doc.documentUri,
                                    fileName = doc.fileName,
                                    relativePath = doc.relativePath,
                                    fileType = doc.fileType,
                                    sizeBytes = doc.sizeBytes,
                                    failureReason = validation.reason,
                                ),
                            )
                        }
                        QuickMoveValidationStatus.PERMISSION_OR_IO -> {
                            skippedIo++
                        }
                        QuickMoveValidationStatus.VALID,
                        QuickMoveValidationStatus.UNSUPPORTED -> Unit
                    }
                }

                _state.update {
                    it.copy(
                        isScanning = false,
                        totalFilesScanned = scannedCount,
                        skippedIoErrorCount = skippedIo,
                        failedItems = failedList,
                        progressText = "",
                    )
                }
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = if (skippedIo > 0) {
                            com.example.process.ProcessJobStatus.COMPLETED_WITH_WARNINGS
                        } else {
                            com.example.process.ProcessJobStatus.COMPLETED
                        },
                        completedItems = scannedCount,
                        totalItems = docs.size,
                        warningItems = skippedIo,
                        summaryMessage = "Validation complete: ${failedList.size} corrupted found out of $scannedCount",
                    )
                }
                if (!_state.value.isOpen && docs.isNotEmpty()) {
                    onNotify("Quick Move Failed สแกนเสร็จสิ้น: พบไฟล์เสีย ${failedList.size} ไฟล์")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        completedItems = scannedCount,
                        totalItems = docs.size,
                        summaryMessage = "Quick Move scan cancelled",
                    )
                }
                _state.update {
                    it.copy(
                        isScanning = false,
                        progressText = "ยกเลิกการสแกนแล้ว",
                    )
                }
                throw e
            } finally {
                activeScanProcessJobId = null
            }
        }
    }

    /**
     * Minimizes/closes the Quick Move Failed File dialog WITHOUT cancelling active background
     * scanning or moving jobs.
     */
    fun close() {
        val running = _state.value.isScanning || _state.value.isMoving
        if (running) {
            _state.update { it.copy(isOpen = false) }
            onNotify("Quick Move Failed กำลังทำงานในเบื้องหลัง (ดูความคืบหน้าได้ใน Process Center)")
        } else {
            _state.update { QuickMoveFailedUiState() }
            cleanupTemp()
        }
    }

    fun cancelActiveScan() {
        val jobId = activeScanProcessJobId
        if (!jobId.isNullOrBlank() && processCenter != null) {
            processCenter.requestCancel(jobId)
        } else {
            scanJob?.cancel()
        }
    }

    fun cancelActiveMove() {
        val jobId = activeMoveProcessJobId
        if (!jobId.isNullOrBlank() && processCenter != null) {
            processCenter.requestCancel(jobId)
        } else {
            moveJob?.cancel()
        }
    }

    fun confirmMoveFailedFiles() {
        val current = _state.value
        if (current.isMoving || current.failedItems.isEmpty()) return
        if (current.excluderTreeUri.isBlank() ||
            !SafLibrarySaver.hasValidTreePermission(context, current.excluderTreeUri)
        ) {
            _state.update {
                it.copy(
                    errorMessage = "ยังไม่ได้ตั้งค่าหรืออนุญาตสิทธิ์เขียนโฟลเดอร์ ${current.excluderFolderName}",
                )
            }
            return
        }

        _state.update { it.copy(isMoving = true, errorMessage = null) }
        moveJob = scope.launch(Dispatchers.IO) {
            var movedCount = 0
            var failedCount = 0
            val failureDetails = mutableListOf<String>()
            val pcJob = processCenter?.startJobOrNull(
                com.example.process.JobSubmissionRequest(
                    type = com.example.process.ProcessJobType.MOVE_FAILED_FILES,
                    displayName = "Quick Move Failed (${current.failedItems.size})",
                    sourceLocation = current.scannedDirectoryName,
                    destinationLocation = current.excluderFolderName,
                    totalItems = current.failedItems.size,
                    supportsPause = true,
                    isDestructive = true,
                    dedupeKey = "quick_move_failed_${current.scannedTreeUri.hashCode()}",
                    resourceKeys = current.failedItems.map { it.documentUri.toString() }.toSet(),
                    onCancelRequested = { moveJob?.cancel() },
                ),
            )
            activeMoveProcessJobId = pcJob?.jobId

            try {
                for ((idx, item) in current.failedItems.withIndex()) {
                    if (pcJob != null) {
                        processCenter?.awaitIfPaused(pcJob.jobId)
                        if (processCenter?.isCancelRequested(pcJob.jobId) == true) break
                    }
                    _state.update {
                        it.copy(
                            progressText = "กำลังย้าย (${idx + 1}/${current.failedItems.size}): ${item.fileName}",
                        )
                    }
                    pcJob?.let {
                        processCenter?.updateProgress(
                            jobId = it.jobId,
                            completedItems = movedCount,
                            failedItems = failedCount,
                            totalItems = current.failedItems.size,
                            currentStage = "Moving failed file",
                            currentFile = item.fileName,
                        )
                    }
                    val result = moveSingleFailedFileVerified(
                        item = item,
                        sourceFolderName = current.scannedDirectoryName,
                        excluderTreeUri = current.excluderTreeUri,
                    )
                    if (result == null) {
                        movedCount++
                        pcJob?.let {
                            processCenter?.logEvent(
                                jobId = it.jobId,
                                severity = com.example.process.ProcessLogSeverity.SUCCESS,
                                sourceRef = current.scannedDirectoryName,
                                destinationRef = current.excluderFolderName,
                                fileName = item.fileName,
                                description = "Moved failed file to Excluder: ${item.fileName}",
                                result = item.failureReason,
                            )
                        }
                    } else {
                        failedCount++
                        failureDetails.add("${item.fileName}: $result")
                        pcJob?.let {
                            processCenter?.logEvent(
                                jobId = it.jobId,
                                severity = com.example.process.ProcessLogSeverity.ERROR,
                                sourceRef = current.scannedDirectoryName,
                                destinationRef = current.excluderFolderName,
                                fileName = item.fileName,
                                description = "Failed to move file: ${item.fileName}",
                                result = result,
                            )
                        }
                    }
                }
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = when {
                            failedCount > 0 && movedCount == 0 -> com.example.process.ProcessJobStatus.FAILED
                            failedCount > 0 -> com.example.process.ProcessJobStatus.COMPLETED_WITH_WARNINGS
                            else -> com.example.process.ProcessJobStatus.COMPLETED
                        },
                        completedItems = movedCount,
                        totalItems = current.failedItems.size,
                        failedItems = failedCount,
                        summaryMessage = "Quick Move Failed: $movedCount moved, $failedCount failed",
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        completedItems = movedCount,
                        totalItems = current.failedItems.size,
                        failedItems = failedCount,
                        summaryMessage = "Quick Move Failed cancelled",
                    )
                }
                throw e
            } finally {
                activeMoveProcessJobId = null
            }

            _state.update {
                it.copy(
                    isMoving = false,
                    progressText = "",
                    failedItems = emptyList(),
                    resultSummary = QuickMoveResultSummary(
                        movedCount = movedCount,
                        failedCount = failedCount,
                        skippedIoErrorCount = current.skippedIoErrorCount,
                        failureDetails = failureDetails,
                    ),
                )
            }
            if (movedCount > 0) {
                onCompleted()
                onNotify("ย้ายไฟล์เสียไปยัง ${current.excluderFolderName} แล้ว $movedCount ไฟล์")
            }
        }
    }

    fun cleanupTemp() {
        tempDir.deleteRecursively()
    }

    /**
     * Copy -> Verify exact size -> Delete source.
     * Creates a top-level folder per item inside Excluder Manga with failure_info.txt
     * fully compatible with Excluder Manga Viewer and Re-Fix (1 top-level folder = 1 CBZ).
     */
    private suspend fun moveSingleFailedFileVerified(
        item: QuickMoveFailedItem,
        sourceFolderName: String,
        excluderTreeUri: String,
    ): String? = withContext(Dispatchers.IO) {
        try {
            val rootTreeUri = Uri.parse(excluderTreeUri)
            val rootDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, rootDocId)

            val baseStem = MangaMetadataUtils.stripArchiveExtension(item.fileName)
                .removeSuffix(".pdf").removeSuffix(".PDF")
                .ifBlank { item.fileName }
            val cleanBase = MangaMetadataUtils.sanitizeFilename(baseStem, fallback = "FailedItem")
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

            var folderName = "${cleanBase}_$ts"
            if (folderChildExistsIgnoreCase(rootTreeUri, rootDocUri, folderName)) {
                var n = 2
                while (n <= 999) {
                    val candidate = "${cleanBase}_${ts}_$n"
                    if (!folderChildExistsIgnoreCase(rootTreeUri, rootDocUri, candidate)) {
                        folderName = candidate
                        break
                    }
                    n++
                }
            }

            val itemFolderUri = DocumentsContract.createDocument(
                context.contentResolver,
                rootDocUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                folderName,
            ) ?: return@withContext "ไม่สามารถสร้างโฟลเดอร์ปลายทางใน Excluder Manga ได้"

            val safeFileName = MangaMetadataUtils.sanitizeFilename(item.fileName, fallback = "failed.${item.fileType.extension}")
            val archiveMime = when (item.fileType) {
                LibraryFileType.PDF -> "application/pdf"
                LibraryFileType.CBZ -> "application/vnd.comicbook+zip"
                LibraryFileType.ZIP -> "application/zip"
            }
            val destFileUri = DocumentsContract.createDocument(
                context.contentResolver,
                itemFolderUri,
                archiveMime,
                safeFileName,
            ) ?: run {
                try { DocumentsContract.deleteDocument(context.contentResolver, itemFolderUri) } catch (_: Throwable) {}
                return@withContext "ไม่สามารถสร้างไฟล์ปลายทางได้"
            }

            var bytesCopied = 0L
            val copyOk = try {
                val inputStream = context.contentResolver.openInputStream(item.documentUri)
                val outputStream = if (inputStream != null) {
                    context.contentResolver.openOutputStream(destFileUri, "w")
                } else {
                    null
                }
                if (inputStream == null || outputStream == null) {
                    inputStream?.close()
                    outputStream?.close()
                    false
                } else {
                    inputStream.use { input ->
                        outputStream.use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val r = input.read(buf)
                                if (r <= 0) break
                                output.write(buf, 0, r)
                                bytesCopied += r
                            }
                            output.flush()
                        }
                    }
                    true
                }
            } catch (_: Throwable) {
                false
            }

            if (!copyOk) {
                try { DocumentsContract.deleteDocument(context.contentResolver, itemFolderUri) } catch (_: Throwable) {}
                return@withContext "คัดลอกไฟล์ไปปลายทางไม่สำเร็จ"
            }

            val destSize = queryDocSize(destFileUri)
            if (destSize >= 0L && destSize != bytesCopied) {
                try { DocumentsContract.deleteDocument(context.contentResolver, itemFolderUri) } catch (_: Throwable) {}
                return@withContext "ขนาดไฟล์ปลายทางไม่ตรงกับต้นฉบับ"
            }

            // Record provenance metadata compatible with Excluder Manga Viewer & Re-Fix
            val logUri = DocumentsContract.createDocument(
                context.contentResolver,
                itemFolderUri,
                "text/plain",
                "failure_info.txt",
            )
            if (logUri != null) {
                val logBody = buildString {
                    appendLine("Item: $baseStem")
                    appendLine("Timestamp: $ts")
                    appendLine("Reason: ${item.failureReason}")
                    appendLine("RecoveredReadableImages: 0")
                    appendLine("RecoveryStatus: FAILED")
                    appendLine("OriginalFileName: ${item.fileName}")
                    appendLine("OriginalSourceFolder: $sourceFolderName")
                    appendLine("OriginalRelativePath: ${item.relativePath}")
                    appendLine("OriginalSourceUri: ${item.documentUri}")
                    appendLine("FileType: ${item.fileType.extension.uppercase(Locale.US)}")
                }
                context.contentResolver.openOutputStream(logUri, "w")?.use { out ->
                    out.write(logBody.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }

            // Delete source ONLY after copy + verification succeeded.
            // Never auto-delete empty folders.
            val deleted = SafLibrarySaver.deleteSafDocument(context, item.documentUri)
            if (!deleted) {
                return@withContext "คัดลอกไป Excluder แล้ว แต่ไม่สามารถลบไฟล์ต้นฉบับได้"
            }
            null
        } catch (e: SecurityException) {
            "ไม่มีสิทธิ์เข้าถึงไฟล์: ${e.message ?: "permission denied"}"
        } catch (e: Throwable) {
            e.message ?: "เกิดข้อผิดพลาดระหว่างการย้ายไฟล์"
        }
    }

    private suspend fun validateDocument(
        docUri: Uri,
        fileName: String,
        fileType: LibraryFileType,
        sizeBytes: Long,
    ): QuickMoveValidationResult = withContext(Dispatchers.IO) {
        if (sizeBytes == 0L) {
            return@withContext QuickMoveValidationResult(
                status = QuickMoveValidationStatus.CORRUPTED,
                reason = "ไฟล์ว่าง (0 bytes)",
            )
        }
        when (fileType) {
            LibraryFileType.CBZ, LibraryFileType.ZIP -> validateArchive(docUri)
            LibraryFileType.PDF -> validatePdf(docUri)
        }
    }

    private fun validateArchive(docUri: Uri): QuickMoveValidationResult {
        return try {
            var imageCount = 0
            var corruptImageCount = 0
            var totalEntries = 0
            val stream = context.contentResolver.openInputStream(docUri)
                ?: return QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.PERMISSION_OR_IO,
                    reason = "ไม่สามารถเปิดสตรีมไฟล์ได้ (I/O)",
                )
            stream.use { rawIn ->
                ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                    while (true) {
                        val entry = zipIn.nextEntry ?: break
                        val name = entry.name
                        if (!ZipSafety.isSafeEntryPath(name)) {
                            return QuickMoveValidationResult(
                                status = QuickMoveValidationStatus.CORRUPTED,
                                reason = "พบพาธไฟล์ภายในไม่ปลอดภัยหรือเสียหาย",
                            )
                        }
                        if (entry.isDirectory) {
                            zipIn.closeEntry()
                            continue
                        }
                        totalEntries++
                        if (name.equals("ComicInfo.xml", ignoreCase = true)) {
                            zipIn.readBytes()
                            zipIn.closeEntry()
                            continue
                        }
                        val fileNameOnly = name.replace('\\', '/').substringAfterLast('/')
                        if (name.startsWith("__MACOSX/", ignoreCase = true) ||
                            fileNameOnly.startsWith("._")
                        ) {
                            zipIn.closeEntry()
                            continue
                        }
                        val baos = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        var size = 0L
                        var overflow = false
                        while (true) {
                            val r = zipIn.read(buf)
                            if (r <= 0) break
                            size += r
                            if (size > 24L * 1024L * 1024L) {
                                overflow = true
                                break
                            }
                            baos.write(buf, 0, r)
                        }
                        zipIn.closeEntry()
                        if (overflow) continue
                        val bytes = baos.toByteArray()
                        if (bytes.isEmpty()) continue
                        if (ImageInspector.detectType(bytes).isValidImage) {
                            if (canDecodeImage(bytes)) {
                                imageCount++
                            } else {
                                corruptImageCount++
                            }
                        }
                    }
                }
            }
            when {
                totalEntries == 0 -> QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.CORRUPTED,
                    reason = "ไฟล์ ZIP/CBZ ว่างหรือโครงสร้างเสียหาย",
                )
                corruptImageCount > 0 && imageCount == 0 -> QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.CORRUPTED,
                    reason = "ภาพภายในทั้งหมดเสียหาย ($corruptImageCount ภาพ)",
                )
                corruptImageCount > 0 -> QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.CORRUPTED,
                    reason = "พบภาพเสียหาย $corruptImageCount ภาพภายในไฟล์",
                )
                imageCount == 0 -> QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.CORRUPTED,
                    reason = "ไม่พบไฟล์ภาพที่อ่านได้ภายในไฟล์",
                )
                else -> QuickMoveValidationResult(QuickMoveValidationStatus.VALID)
            }
        } catch (_: SecurityException) {
            QuickMoveValidationResult(
                status = QuickMoveValidationStatus.PERMISSION_OR_IO,
                reason = "ไม่มีสิทธิ์อ่านไฟล์",
            )
        } catch (e: IOException) {
            val msg = e.message?.lowercase(Locale.US).orEmpty()
            val isZipFormatCorruption = e is java.util.zip.ZipException ||
                e is java.io.EOFException ||
                msg.contains("zip") ||
                msg.contains("crc") ||
                msg.contains("deflate") ||
                msg.contains("unexpected end")
            if (isZipFormatCorruption) {
                QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.CORRUPTED,
                    reason = "โครงสร้างไฟล์ ZIP/CBZ เสียหาย: ${e.message ?: "invalid archive"}",
                )
            } else {
                QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.PERMISSION_OR_IO,
                    reason = "ข้อผิดพลาด I/O ชั่วคราว: ${e.message ?: "I/O error"}",
                )
            }
        } catch (e: Throwable) {
            QuickMoveValidationResult(
                status = QuickMoveValidationStatus.CORRUPTED,
                reason = "ไม่สามารถอ่านไฟล์ archive ได้: ${e.message ?: "corrupt"}",
            )
        }
    }

    private fun validatePdf(docUri: Uri): QuickMoveValidationResult {
        tempDir.mkdirs()
        val tempPdf = File(tempDir, "val_${System.nanoTime()}.pdf")
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            val stream = context.contentResolver.openInputStream(docUri)
                ?: return QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.PERMISSION_OR_IO,
                    reason = "ไม่สามารถเปิดสตรีมไฟล์ PDF ได้",
                )
            stream.use { input ->
                BufferedOutputStream(FileOutputStream(tempPdf)).use { out ->
                    input.copyTo(out)
                }
            }
            if (!tempPdf.exists() || tempPdf.length() <= 0L) {
                return QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.CORRUPTED,
                    reason = "ไฟล์ PDF ว่าง",
                )
            }
            pfd = ParcelFileDescriptor.open(tempPdf, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount <= 0) {
                QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.CORRUPTED,
                    reason = "ไฟล์ PDF ไม่มีหน้ากระดาษ",
                )
            } else {
                val page = renderer.openPage(0)
                page.close()
                QuickMoveValidationResult(QuickMoveValidationStatus.VALID)
            }
        } catch (_: SecurityException) {
            QuickMoveValidationResult(
                status = QuickMoveValidationStatus.PERMISSION_OR_IO,
                reason = "ไม่มีสิทธิ์อ่านไฟล์ PDF",
            )
        } catch (e: IOException) {
            val msg = e.message?.lowercase(Locale.US).orEmpty()
            if (msg.contains("pdf") || msg.contains("corrupt") || msg.contains("password") || msg.contains("not in pdf format")) {
                QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.CORRUPTED,
                    reason = "ไฟล์ PDF เสียหายหรือเปิดไม่ได้: ${e.message ?: "invalid PDF"}",
                )
            } else {
                QuickMoveValidationResult(
                    status = QuickMoveValidationStatus.PERMISSION_OR_IO,
                    reason = "ข้อผิดพลาด I/O: ${e.message ?: "I/O error"}",
                )
            }
        } catch (e: Throwable) {
            QuickMoveValidationResult(
                status = QuickMoveValidationStatus.CORRUPTED,
                reason = "โครงสร้างไฟล์ PDF เสียหาย: ${e.message ?: "invalid PDF"}",
            )
        } finally {
            try { renderer?.close() } catch (_: Throwable) {}
            try { pfd?.close() } catch (_: Throwable) {}
            tempPdf.delete()
        }
    }

    private fun canDecodeImage(bytes: ByteArray): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
            val sample = (maxOf(bounds.outWidth, bounds.outHeight) / 256).coerceAtLeast(1)
            val bmp = BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                },
            ) ?: return false
            bmp.recycle()
            true
        } catch (_: Throwable) {
            false
        }
    }

    private suspend fun walkCurrentDirectoryOnly(
        treeUriString: String,
        excluderTreeUri: String,
    ): List<CompareSourceDoc> = withContext(Dispatchers.IO) {
        val rootTreeUri = Uri.parse(treeUriString)
        val rootDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
        val visited = HashSet<String>()
        val results = mutableListOf<CompareSourceDoc>()

        fun recurse(dirDocId: String, prefix: String) {
            if (!visited.add(dirDocId)) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, dirDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            try {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext()) {
                        if (idIdx < 0 || nameIdx < 0) continue
                        val childId = cursor.getString(idIdx) ?: continue
                        val name = cursor.getString(nameIdx) ?: continue
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, childId)
                        if (excluderTreeUri.isNotBlank() && childUri.toString().startsWith(excluderTreeUri)) {
                            continue
                        }
                        val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            recurse(childId, rel)
                        } else {
                            // Unsupported extensions are ignored and NEVER marked corrupted
                            val fileType = LibraryFileType.fromFileName(name) ?: continue
                            val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                            results.add(
                                CompareSourceDoc(
                                    documentUri = childUri,
                                    fileName = name,
                                    relativePath = rel,
                                    fileType = fileType,
                                    sizeBytes = size,
                                ),
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
                // Unreadable subfolder is skipped rather than classifying contents as corrupt
            }
        }

        recurse(rootDocId, "")
        results.sortedWith(compareBy(NaturalSortComparator) { it.relativePath })
    }

    private fun folderChildExistsIgnoreCase(rootTreeUri: Uri, parentDocUri: Uri, displayName: String): Boolean {
        val parentDocId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
        return try {
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (idx >= 0 && cursor.getString(idx)?.equals(displayName, ignoreCase = true) == true) {
                        return true
                    }
                }
                false
            } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    private fun queryDocSize(docUri: Uri): Long {
        return try {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else -1L
                } else {
                    -1L
                }
            } ?: -1L
        } catch (_: Throwable) {
            -1L
        }
    }

    companion object {
        /**
         * Pure JVM helper for classifying error categories without falsely treating
         * unsupported formats or permission/I/O errors as file corruption.
         */
        fun classifyErrorForTest(
            fileName: String,
            isPermissionError: Boolean = false,
            isTransientIoError: Boolean = false,
            isFormatCorruption: Boolean = false,
            reason: String = "",
        ): QuickMoveValidationResult {
            if (LibraryFileType.fromFileName(fileName) == null) {
                return QuickMoveValidationResult(QuickMoveValidationStatus.UNSUPPORTED, reason)
            }
            if (isPermissionError || isTransientIoError) {
                return QuickMoveValidationResult(QuickMoveValidationStatus.PERMISSION_OR_IO, reason)
            }
            if (isFormatCorruption) {
                return QuickMoveValidationResult(QuickMoveValidationStatus.CORRUPTED, reason)
            }
            return QuickMoveValidationResult(QuickMoveValidationStatus.VALID, reason)
        }
    }
}
