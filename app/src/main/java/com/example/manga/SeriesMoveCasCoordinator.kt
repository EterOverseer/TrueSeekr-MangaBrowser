package com.example.manga

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.repository.BrowserRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class SeriesNameValidationError {
    EMPTY,
    INVALID_CHARS,
    PATH_TRAVERSAL,
    RESERVED_NAME,
    DUPLICATE_EXISTING,
}

data class SeriesNameValidationResult(
    val isValid: Boolean,
    val sanitizedFolderName: String,
    val displaySeriesName: String,
    val error: SeriesNameValidationError? = null,
    val message: String = "",
)

enum class BatchConflictAction {
    RENAME,
    SKIP,
    CANCEL,
}

data class ExistingSeriesFolderOption(
    val id: String,
    val rootTreeUri: String,
    val rootDisplayName: String,
    val folderName: String,
    val folderDocUri: Uri,
)

data class SeriesRootOption(
    val entryId: String,
    val displayName: String,
    val treeUri: String,
)

data class BatchConflictPrompt(
    val fileName: String,
    val destinationSeriesName: String,
    val suggestedRename: String,
)

data class SeriesBatchSummary(
    val operationLabel: String,
    val destinationSeriesName: String,
    val succeededCount: Int,
    val failedCount: Int,
    val skippedCount: Int,
    val failureDetails: List<String>,
)

data class SeriesMoveCasUiState(
    val isMovePickerOpen: Boolean = false,
    val isCasDialogOpen: Boolean = false,
    val isLoadingDestinations: Boolean = false,
    val isPreparing: Boolean = false,
    val isProcessing: Boolean = false,
    val deleteSourceAfterCas: Boolean = false,
    val selectedChapters: List<CbzChapterItem> = emptyList(),
    val existingSeriesFolders: List<ExistingSeriesFolderOption> = emptyList(),
    val availableRoots: List<SeriesRootOption> = emptyList(),
    val selectedRootTreeUri: String = "",
    val casSeriesNameInput: String = "",
    val casValidationError: String? = null,
    val casDuplicateFolderWarning: ExistingSeriesFolderOption? = null,
    val casSelectionDuplicates: List<CasDuplicateHit> = emptyList(),
    val showPostCasScannerPrompt: Boolean = false,
    val progressCurrent: Int = 0,
    val progressTotal: Int = 0,
    val progressText: String = "",
    val activeConflict: BatchConflictPrompt? = null,
    val summary: SeriesBatchSummary? = null,
)

class SeriesMoveCasCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val onNotify: (String) -> Unit,
    private val onBatchCompleted: () -> Unit,
    private val processCenter: com.example.process.GlobalProcessCenter? = null,
) {
    private val _state = MutableStateFlow(SeriesMoveCasUiState())
    val state: StateFlow<SeriesMoveCasUiState> = _state.asStateFlow()

    private val tempDir = File(context.cacheDir, "series_move_cas_temp")
    private var loadJob: Job? = null
    private var casPreparationJob: Job? = null
    private var batchJob: Job? = null
    private var conflictDeferred: CompletableDeferred<Pair<BatchConflictAction, Boolean>>? = null

    fun openMovePicker(selectedChapters: List<CbzChapterItem>, currentTreeUri: String) {
        val cbzOnly = selectedChapters.filter { it.isCbz }
        if (cbzOnly.isEmpty()) {
            onNotify("กรุณาเลือกไฟล์ CBZ อย่างน้อย 1 ไฟล์")
            return
        }
        loadJob?.cancel()
        _state.update {
            SeriesMoveCasUiState(
                isMovePickerOpen = true,
                isLoadingDestinations = true,
                selectedChapters = cbzOnly,
                selectedRootTreeUri = currentTreeUri,
            )
        }
        loadDestinationOptions(currentTreeUri, forCas = false)
    }

    fun openCasDialog(selectedChapters: List<CbzChapterItem>, currentTreeUri: String) {
        casPreparationJob?.cancel()
        val cbzOnly = selectedChapters.filter { it.isCbz }
        if (cbzOnly.isEmpty()) {
            onNotify("กรุณาเลือกไฟล์ CBZ อย่างน้อย 1 ไฟล์")
            return
        }
        loadJob?.cancel()
        _state.update {
            SeriesMoveCasUiState(
                isCasDialogOpen = true,
                isLoadingDestinations = true,
                selectedChapters = cbzOnly,
                selectedRootTreeUri = currentTreeUri,
            )
        }
        loadDestinationOptions(currentTreeUri, forCas = true)
    }

    fun selectCasRoot(treeUri: String) {
        _state.update {
            it.copy(
                selectedRootTreeUri = treeUri,
                casDuplicateFolderWarning = null,
                casValidationError = null,
            )
        }
    }

    fun updateCasSeriesName(name: String) {
        _state.update {
            it.copy(
                casSeriesNameInput = name,
                casValidationError = null,
                casDuplicateFolderWarning = null,
            )
        }
    }

    fun setDeleteSourceAfterCas(enabled: Boolean) {
        _state.update { it.copy(deleteSourceAfterCas = enabled) }
    }

    fun dismissDialogs() {
        if (_state.value.isProcessing || _state.value.isPreparing) return
        loadJob?.cancel()
        casPreparationJob?.cancel()
        _state.update { SeriesMoveCasUiState() }
    }

    fun dismissSummary() {
        _state.update { it.copy(summary = null) }
    }

    fun dismissCasDuplicateWarning() {
        _state.update { it.copy(casSelectionDuplicates = emptyList()) }
    }

    fun dismissPostCasPrompt() {
        _state.update { it.copy(showPostCasScannerPrompt = false) }
    }

    fun resolveConflict(action: BatchConflictAction, applyToAll: Boolean) {
        conflictDeferred?.complete(action to applyToAll)
        conflictDeferred = null
        _state.update { it.copy(activeConflict = null) }
    }

    fun confirmMoveToExistingFolder(targetFolder: ExistingSeriesFolderOption) {
        if (_state.value.isProcessing) return
        val chapters = _state.value.selectedChapters
        if (chapters.isEmpty()) return
        _state.update { it.copy(isMovePickerOpen = false) }
        executeBatch(
            operationLabel = "Move",
            chapters = chapters,
            destRootTreeUri = targetFolder.rootTreeUri,
            destFolderName = targetFolder.folderName,
            destSeriesDisplayName = targetFolder.folderName,
            destFolderDocUri = targetFolder.folderDocUri,
            deleteSourceAfter = true,
        )
    }

    fun confirmCreateAsSeries(
        allowMergeExisting: Boolean = false,
        allowProceedWithDuplicates: Boolean = false,
    ) {
        val current = _state.value
        if (current.isProcessing || current.isPreparing) return
        if (current.selectedChapters.isEmpty()) {
            _state.update { it.copy(casValidationError = "ไม่พบไฟล์ CBZ ที่เลือก กรุณาเลือกไฟล์ใหม่แล้วลองอีกครั้ง") }
            return
        }
        val rootUri = current.selectedRootTreeUri
        if (rootUri.isBlank() || !SafLibrarySaver.hasValidTreePermission(context, rootUri)) {
            _state.update { it.copy(casValidationError = "กรุณาเลือกโฟลเดอร์ปลายทางที่มีสิทธิ์เขียน") }
            return
        }

        val existingInRoot = current.existingSeriesFolders.filter { it.rootTreeUri == rootUri }
        val validation = validateSeriesName(
            rawName = current.casSeriesNameInput,
            existingFolderNames = if (allowMergeExisting) emptySet() else existingInRoot.map { it.folderName }.toSet(),
        )
        if (!validation.isValid) {
            if (validation.error == SeriesNameValidationError.DUPLICATE_EXISTING && !allowMergeExisting) {
                val match = existingInRoot.firstOrNull {
                    MangaMetadataUtils.normalizeSeriesKey(it.folderName) ==
                        MangaMetadataUtils.normalizeSeriesKey(validation.sanitizedFolderName)
                }
                _state.update {
                    it.copy(
                        casValidationError = validation.message,
                        casDuplicateFolderWarning = match,
                    )
                }
                return
            }
            _state.update {
                it.copy(
                    casValidationError = validation.message,
                    casDuplicateFolderWarning = null,
                )
            }
            return
        }

        _state.update {
            it.copy(
                isPreparing = true,
                casValidationError = null,
                progressText = "กำลังตรวจสอบไฟล์และเตรียม CAS…",
            )
        }
        casPreparationJob = scope.launch {
            try {
                if (!allowProceedWithDuplicates) {
                val (existingNames, selectedEntries, existingEntries) = withContext(Dispatchers.IO) {
                    val rootTree = Uri.parse(rootUri)
                    val rootDocId = SafLibrarySaver.directoryDocumentId(rootTree)
                    val existingCbzEntries = mutableListOf<ScannedCbzEntry>()
                    val visited = HashSet<String>()
                    fun walkExisting(dirDocId: String, prefix: String) {
                        if (!visited.add(dirDocId)) return
                        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTree, dirDocId)
                        val proj = arrayOf(
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE,
                        )
                        try {
                            context.contentResolver.query(childrenUri, proj, null, null, null)?.use { c ->
                                val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                                val nIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                                val mIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                                while (c.moveToNext()) {
                                    if (idIdx < 0 || nIdx < 0) continue
                                    val cid = c.getString(idIdx) ?: continue
                                    val cname = c.getString(nIdx) ?: continue
                                    val cmime = if (mIdx >= 0) c.getString(mIdx).orEmpty() else ""
                                    val rel = if (prefix.isEmpty()) cname else "$prefix/$cname"
                                    if (cmime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                        walkExisting(cid, rel)
                                    } else if (cname.lowercase(Locale.US).endsWith(".cbz")) {
                                        val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTree, cid)
                                        val hash = try {
                                            context.contentResolver.openInputStream(docUri)?.use { inp ->
                                                val md = java.security.MessageDigest.getInstance("SHA-256")
                                                val buf = ByteArray(16 * 1024)
                                                while (true) {
                                                    val n = inp.read(buf)
                                                    if (n <= 0) break
                                                    md.update(buf, 0, n)
                                                }
                                                md.digest().joinToString("") { "%02x".format(Locale.US, it) }
                                            }.orEmpty()
                                        } catch (_: Throwable) {
                                            ""
                                        }
                                        existingCbzEntries.add(
                                            ScannedCbzEntry(
                                                id = docUri.toString(),
                                                docUriString = docUri.toString(),
                                                displayName = cname,
                                                relativePath = rel,
                                                sizeBytes = 0L,
                                                sha256 = hash,
                                                pageCount = 0,
                                                pageSequenceDigest = "",
                                                coverDHash = null,
                                            ),
                                        )
                                    }
                                }
                            }
                        } catch (_: Throwable) {
                        }
                    }
                    walkExisting(rootDocId, "")

                    val selEntries = current.selectedChapters.map { ch ->
                        val hash = try {
                            context.contentResolver.openInputStream(ch.documentUri)?.use { inp ->
                                val md = java.security.MessageDigest.getInstance("SHA-256")
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val n = inp.read(buf)
                                    if (n <= 0) break
                                    md.update(buf, 0, n)
                                }
                                md.digest().joinToString("") { "%02x".format(Locale.US, it) }
                            }.orEmpty()
                        } catch (_: Throwable) {
                            ""
                        }
                        val rel = if (ch.seriesFolder.isNotBlank()) "${ch.seriesFolder}/${ch.fileName}" else ch.fileName
                        ScannedCbzEntry(
                            id = ch.documentUri.toString(),
                            docUriString = ch.documentUri.toString(),
                            displayName = ch.fileName,
                            relativePath = rel,
                            sizeBytes = ch.sizeBytes,
                            sha256 = hash,
                            pageCount = ch.pageCount,
                            pageSequenceDigest = "",
                            coverDHash = null,
                        )
                    }
                    Triple(existingCbzEntries.map { it.displayName }, selEntries, existingCbzEntries)
                }
                val dupHits = CbzDuplicateEngine.checkCasSelectionDuplicates(
                    selectedNames = current.selectedChapters.map { it.fileName },
                    existingConverterNames = existingNames,
                    selectedEntries = selectedEntries,
                    existingEntries = existingEntries,
                )
                if (dupHits.isNotEmpty()) {
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            progressText = "",
                            casSelectionDuplicates = dupHits,
                        )
                    }
                    return@launch
                }
            }

            _state.update {
                it.copy(
                    isCasDialogOpen = false,
                    isPreparing = false,
                    progressText = "",
                    casValidationError = null,
                    casDuplicateFolderWarning = null,
                    casSelectionDuplicates = emptyList(),
                )
            }

            val folderDocUri = withContext(Dispatchers.IO) {
                findOrCreatePhysicalFolder(rootUri, validation.sanitizedFolderName)
            }
            if (folderDocUri == null) {
                _state.update {
                    it.copy(
                        isCasDialogOpen = true,
                        isPreparing = false,
                        progressText = "",
                        casValidationError = "ไม่สามารถสร้างโฟลเดอร์ซีรีส์ \"${validation.sanitizedFolderName}\" ได้ กรุณาตรวจสอบสิทธิ์โฟลเดอร์ปลายทาง",
                    )
                }
                return@launch
            }
            executeBatch(
                operationLabel = "Create As Series",
                chapters = current.selectedChapters,
                destRootTreeUri = rootUri,
                destFolderName = validation.sanitizedFolderName,
                destSeriesDisplayName = validation.displaySeriesName,
                destFolderDocUri = folderDocUri,
                deleteSourceAfter = current.deleteSourceAfterCas,
            )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val detail = error.message?.takeIf { it.isNotBlank() }?.take(160)
                val message = if (detail == null) {
                    "เตรียม CAS ไม่สำเร็จ กรุณาลองใหม่"
                } else {
                    "เตรียม CAS ไม่สำเร็จ: $detail"
                }
                _state.update {
                    it.copy(
                        isCasDialogOpen = true,
                        isPreparing = false,
                        progressText = "",
                        casValidationError = message,
                    )
                }
                onNotify(message)
            }
        }
    }

    private fun executeBatch(
        operationLabel: String,
        chapters: List<CbzChapterItem>,
        destRootTreeUri: String,
        destFolderName: String,
        destSeriesDisplayName: String,
        destFolderDocUri: Uri,
        deleteSourceAfter: Boolean = true,
    ) {
        batchJob?.cancel()
        _state.update {
            it.copy(
                isPreparing = false,
                isProcessing = true,
                progressCurrent = 0,
                progressTotal = chapters.size,
                progressText = "กำลังเตรียมไฟล์…",
            )
        }
        batchJob = scope.launch {
            var succeeded = 0
            var failed = 0
            var skipped = 0
            val failureDetails = mutableListOf<String>()
            var stickyConflictAction: BatchConflictAction? = null
            var cancelled = false
            tempDir.mkdirs()
            val jobType = if (operationLabel.contains("CAS", ignoreCase = true) ||
                operationLabel.contains("Create As Series", ignoreCase = true)
            ) {
                com.example.process.ProcessJobType.CAS
            } else {
                com.example.process.ProcessJobType.MOVE
            }
            val pcJob = processCenter?.startJobOrNull(
                com.example.process.JobSubmissionRequest(
                    type = jobType,
                    displayName = "$operationLabel → $destSeriesDisplayName (${chapters.size})",
                    sourceLocation = chapters.firstOrNull()?.seriesFolder.orEmpty(),
                    destinationLocation = destSeriesDisplayName,
                    totalItems = chapters.size,
                    supportsPause = true,
                    isDestructive = deleteSourceAfter,
                    dedupeKey = "${jobType.id}_${destFolderName.lowercase()}",
                    resourceKeys = chapters.map { it.documentUri.toString() }.toSet() + destFolderName,
                    lockMode = com.example.process.JobLockMode.WRITE,
                    priority = com.example.process.JobPriority.NORMAL,
                    onCancelRequested = {
                        cancelled = true
                        conflictDeferred?.complete(BatchConflictAction.CANCEL to true)
                    },
                ),
            )

            try {
                for ((idx, chapter) in chapters.withIndex()) {
                    pcJob?.let { processCenter?.awaitIfPaused(it.jobId) }
                    if (cancelled || (pcJob != null && processCenter?.isCancelRequested(pcJob.jobId) == true)) {
                        cancelled = true
                        skipped++
                        continue
                    }
                    _state.update {
                        it.copy(
                            progressCurrent = idx + 1,
                            progressText = "กำลังดำเนินการ (${idx + 1}/${chapters.size}): ${chapter.fileName}",
                        )
                    }
                    pcJob?.let {
                        processCenter?.updateProgress(
                            jobId = it.jobId,
                            completedItems = succeeded,
                            failedItems = failed,
                            skippedItems = skipped,
                            totalItems = chapters.size,
                            currentStage = operationLabel,
                            currentFile = chapter.fileName,
                        )
                    }
                    if (!chapter.isCbz) {
                        skipped++
                        continue
                    }

                    val rootTreeUri = Uri.parse(destRootTreeUri)
                    var targetFileName = chapter.fileName
                    val existingConflict = withContext(Dispatchers.IO) {
                        findChildDocIgnoreCase(rootTreeUri, destFolderDocUri, targetFileName)
                    }

                    if (existingConflict != null && existingConflict.first != chapter.documentUri) {
                        val chosenAction = stickyConflictAction ?: run {
                            val existingNames = withContext(Dispatchers.IO) {
                                listChildNamesLower(rootTreeUri, destFolderDocUri)
                            }
                            val suggested = buildUniqueConflictFileName(targetFileName, existingNames)
                            val deferred = CompletableDeferred<Pair<BatchConflictAction, Boolean>>()
                            conflictDeferred = deferred
                            _state.update {
                                it.copy(
                                    activeConflict = BatchConflictPrompt(
                                        fileName = targetFileName,
                                        destinationSeriesName = destSeriesDisplayName,
                                        suggestedRename = suggested,
                                    ),
                                )
                            }
                            val (action, applyAll) = deferred.await()
                            if (applyAll) stickyConflictAction = action
                            action
                        }

                        when (chosenAction) {
                            BatchConflictAction.CANCEL -> {
                                cancelled = true
                                skipped++
                                continue
                            }
                            BatchConflictAction.SKIP -> {
                                skipped++
                                continue
                            }
                            BatchConflictAction.RENAME -> {
                                val existingNames = withContext(Dispatchers.IO) {
                                    listChildNamesLower(rootTreeUri, destFolderDocUri)
                                }
                                targetFileName = buildUniqueConflictFileName(targetFileName, existingNames)
                            }
                        }
                    }

                    val isSameSourceDocument = existingConflict?.first == chapter.documentUri
                    if (isSameSourceDocument && jobType == com.example.process.ProcessJobType.CAS) {
                        // CAS is a copy operation: never overwrite the source in-place, even when
                        // the chosen destination folder is the source folder.
                        val existingNames = withContext(Dispatchers.IO) {
                            listChildNamesLower(rootTreeUri, destFolderDocUri)
                        }
                        targetFileName = buildUniqueConflictFileName(targetFileName, existingNames)
                    }

                    val errorMsg = rebuildVerifyAndCopySingleCbz(
                        chapter = chapter,
                        destRootTreeUri = destRootTreeUri,
                        destFolderDocUri = destFolderDocUri,
                        destSeriesDisplayName = destSeriesDisplayName,
                        targetFileName = targetFileName,
                        inPlaceSameDocument = isSameSourceDocument &&
                            jobType != com.example.process.ProcessJobType.CAS,
                        deleteSourceAfter = deleteSourceAfter,
                    )
                    if (errorMsg == null) {
                        succeeded++
                        pcJob?.let {
                            processCenter?.logEvent(
                                jobId = it.jobId,
                                severity = com.example.process.ProcessLogSeverity.SUCCESS,
                                sourceRef = chapter.seriesFolder,
                                destinationRef = destSeriesDisplayName,
                                fileName = targetFileName,
                                description = "$operationLabel verified: $targetFileName",
                                result = if (jobType == com.example.process.ProcessJobType.CAS) {
                                    if (deleteSourceAfter) {
                                        "Copied, verified & deleted source; updated ComicInfo <Series>"
                                    } else {
                                        "Copied & verified; source retained; updated ComicInfo <Series>"
                                    }
                                } else {
                                    "Moved & updated ComicInfo <Series>"
                                },
                            )
                        }
                    } else {
                        failed++
                        failureDetails.add("${chapter.fileName}: $errorMsg")
                        pcJob?.let {
                            processCenter?.logEvent(
                                jobId = it.jobId,
                                severity = com.example.process.ProcessLogSeverity.ERROR,
                                sourceRef = chapter.seriesFolder,
                                destinationRef = destSeriesDisplayName,
                                fileName = chapter.fileName,
                                description = "$operationLabel failed: ${chapter.fileName}",
                                result = errorMsg,
                            )
                        }
                    }
                }
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = when {
                            cancelled -> com.example.process.ProcessJobStatus.CANCELLED
                            failed > 0 && succeeded == 0 -> com.example.process.ProcessJobStatus.FAILED
                            failed > 0 -> com.example.process.ProcessJobStatus.COMPLETED_WITH_WARNINGS
                            else -> com.example.process.ProcessJobStatus.COMPLETED
                        },
                        completedItems = succeeded,
                        totalItems = chapters.size,
                        failedItems = failed,
                        skippedItems = skipped,
                        summaryMessage = "$operationLabel: $succeeded ok, $skipped skipped, $failed failed",
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        completedItems = succeeded,
                        totalItems = chapters.size,
                        failedItems = failed,
                        skippedItems = skipped,
                        summaryMessage = "$operationLabel cancelled",
                    )
                }
                throw e
            }

            val promptScanner = jobType == com.example.process.ProcessJobType.CAS && succeeded > 0 && !cancelled
            _state.update {
                it.copy(
                    isProcessing = false,
                    activeConflict = null,
                    progressText = "",
                    showPostCasScannerPrompt = promptScanner,
                    summary = SeriesBatchSummary(
                        operationLabel = operationLabel,
                        destinationSeriesName = destSeriesDisplayName,
                        succeededCount = succeeded,
                        failedCount = failed,
                        skippedCount = skipped,
                        failureDetails = failureDetails,
                    ),
                )
            }
            if (succeeded > 0) {
                onBatchCompleted()
                onNotify("$operationLabel สำเร็จ $succeeded ไฟล์ → $destSeriesDisplayName")
            }
        }
    }

    /**
     * Full transaction safety:
     * 1. Copy original CBZ to local temp file.
     * 2. Rebuild archive updating ONLY ComicInfo.xml <Series> (preserving all other tags & entries).
     * 3. Validate XML + ZIP integrity + decode-test all images locally.
     * 4. Write to destination physical Series folder (never silent overwrite).
     * 5. Re-verify destination size, XML Series, ZIP integrity & image decode.
     * 6. Delete original ONLY after verified when requested; CAS defaults to Copy.
     */
    private suspend fun rebuildVerifyAndCopySingleCbz(
        chapter: CbzChapterItem,
        destRootTreeUri: String,
        destFolderDocUri: Uri,
        destSeriesDisplayName: String,
        targetFileName: String,
        inPlaceSameDocument: Boolean,
        deleteSourceAfter: Boolean,
    ): String? = withContext(Dispatchers.IO) {
        val rawCopy = File(tempDir, "src_${System.nanoTime()}.cbz")
        val rebuiltFile = File(tempDir, "out_${System.nanoTime()}.cbz")
        var createdDestUri: Uri? = null
        try {
            val copied = context.contentResolver.openInputStream(chapter.documentUri)?.use { input ->
                BufferedOutputStream(FileOutputStream(rawCopy)).use { out ->
                    input.copyTo(out)
                }
                true
            } ?: false
            if (!copied || !rawCopy.exists() || rawCopy.length() <= 0L) {
                return@withContext "ไม่สามารถคัดลอกไฟล์ต้นฉบับเพื่อดำเนินการได้"
            }

            val rebuildResult = rebuildLocalCbzSeriesOnly(
                sourceCbz = rawCopy,
                outputCbz = rebuiltFile,
                newSeriesName = destSeriesDisplayName,
            )
            if (!rebuildResult.first) {
                return@withContext rebuildResult.second
            }

            if (!SafLibrarySaver.verifyLocalCbzDecodable(rebuiltFile, expectedPageCount = 1)) {
                return@withContext "ตรวจสอบภาพในไฟล์ CBZ ที่สร้างใหม่ไม่ผ่าน (ยกเลิกเพื่อรักษาต้นฉบับ)"
            }

            val targetUri = if (inPlaceSameDocument) {
                chapter.documentUri
            } else {
                DocumentsContract.createDocument(
                    context.contentResolver,
                    destFolderDocUri,
                    "application/vnd.comicbook+zip",
                    targetFileName,
                ).also { createdDestUri = it }
                    ?: return@withContext "ไม่สามารถสร้างไฟล์ปลายทางในโฟลเดอร์ซีรีส์ได้"
            }

            val writeMode = if (inPlaceSameDocument) "wt" else "w"
            val wroteOk = context.contentResolver.openOutputStream(targetUri, writeMode)?.use { out ->
                BufferedInputStream(rebuiltFile.inputStream()).use { input ->
                    input.copyTo(out)
                    out.flush()
                }
                true
            } ?: false
            if (!wroteOk) {
                if (createdDestUri != null) {
                    SafLibrarySaver.deleteSafDocument(context, createdDestUri!!)
                }
                return@withContext "เขียนไฟล์ไปปลายทางไม่สำเร็จ"
            }

            val destValid = SafLibrarySaver.verifySafCbzFullyReadableAndDecodable(
                context = context,
                docUri = targetUri,
                expectedPageCount = 1,
                requireComicInfo = true,
            )
            val destSeriesMatches = verifySafComicInfoSeries(targetUri, destSeriesDisplayName)
            if (!destValid || !destSeriesMatches) {
                if (createdDestUri != null) {
                    SafLibrarySaver.deleteSafDocument(context, createdDestUri!!)
                }
                return@withContext "ตรวจสอบไฟล์ปลายทางหรือ ComicInfo.xml ไม่ผ่าน (เก็บต้นฉบับไว้)"
            }

            if (deleteSourceAfter && !inPlaceSameDocument && targetUri != chapter.documentUri) {
                val deleted = SafLibrarySaver.deleteSafDocument(context, chapter.documentUri)
                if (!deleted) {
                    return@withContext "บันทึกปลายทางสำเร็จแล้ว แต่ไม่สามารถลบไฟล์ต้นฉบับได้"
                }
            }
            null
        } catch (e: Throwable) {
            if (createdDestUri != null) {
                SafLibrarySaver.deleteSafDocument(context, createdDestUri!!)
            }
            e.message ?: "เกิดข้อผิดพลาดระหว่างการย้ายไฟล์"
        } finally {
            rawCopy.delete()
            rebuiltFile.delete()
        }
    }

    private fun verifySafComicInfoSeries(docUri: Uri, expectedSeries: String): Boolean {
        return try {
            context.contentResolver.openInputStream(docUri)?.use { rawIn ->
                ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                    while (true) {
                        val entry = zipIn.nextEntry ?: break
                        if (entry.name.equals("ComicInfo.xml", ignoreCase = true)) {
                            val parsed = ComicInfoXmlBuilder.parseXml(zipIn.readBytes())
                            return parsed?.series?.trim() == expectedSeries.trim()
                        }
                        zipIn.closeEntry()
                    }
                }
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun loadDestinationOptions(currentTreeUri: String, forCas: Boolean) {
        loadJob = scope.launch {
            try {
                val (roots, folders) = loadRootsAndSeriesFolders(currentTreeUri)
                _state.update {
                    it.copy(
                        isLoadingDestinations = false,
                        availableRoots = roots,
                        existingSeriesFolders = folders,
                        selectedRootTreeUri = roots.firstOrNull { root -> root.treeUri == currentTreeUri }?.treeUri
                            ?: roots.firstOrNull()?.treeUri.orEmpty(),
                        casValidationError = if (forCas && roots.isEmpty()) {
                            "ไม่พบโฟลเดอร์ปลายทางที่มีสิทธิ์เขียน กรุณาเพิ่มหรือเชื่อมต่อโฟลเดอร์ปลายทาง"
                        } else if (forCas) {
                            null
                        } else {
                            it.casValidationError
                        },
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val detail = error.message?.takeIf { it.isNotBlank() }?.take(120)
                val message = if (detail == null) {
                    "ไม่สามารถโหลดโฟลเดอร์ปลายทางได้"
                } else {
                    "ไม่สามารถโหลดโฟลเดอร์ปลายทางได้: $detail"
                }
                _state.update {
                    it.copy(
                        isLoadingDestinations = false,
                        availableRoots = if (forCas) emptyList() else it.availableRoots,
                        existingSeriesFolders = if (forCas) emptyList() else it.existingSeriesFolders,
                        selectedRootTreeUri = if (forCas) "" else it.selectedRootTreeUri,
                        casValidationError = if (forCas) message else it.casValidationError,
                    )
                }
                onNotify(message)
            }
        }
    }

    private suspend fun loadRootsAndSeriesFolders(currentTreeUri: String): Pair<List<SeriesRootOption>, List<ExistingSeriesFolderOption>> =
        withContext(Dispatchers.IO) {
            val settings = repository.settings.first()
            val config = LibraryDirectoryManager.initializeOrSync(
                config = settings.libraryDirectoriesConfig,
                legacyMangaLibraryUri = settings.mangaLibraryUri,
                legacyConverterOutputUri = settings.converterOutputUri,
                legacyExcluderMangaUri = settings.excluderMangaUri,
            )
            val roots = LibraryDirectoryManager.browsableEntries(config)
                .filter { it.defaultKind != DefaultDirectoryKind.EXCLUDER_MANGA }
                .filter { it.treeUri.isNotBlank() && SafLibrarySaver.hasValidTreePermission(context, it.treeUri) }
                .map { SeriesRootOption(it.id, it.displayName, it.treeUri) }
                .sortedBy { if (it.treeUri == currentTreeUri) 0 else 1 }

            val folders = mutableListOf<ExistingSeriesFolderOption>()
            for (root in roots) {
                val rootTreeUri = Uri.parse(root.treeUri)
                val rootDocId = SafLibrarySaver.directoryDocumentId(rootTreeUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, rootDocId)
                try {
                    context.contentResolver.query(
                        childrenUri,
                        arrayOf(
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE,
                        ),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        while (cursor.moveToNext()) {
                            if (idIdx < 0 || nameIdx < 0 || mimeIdx < 0) continue
                            if (cursor.getString(mimeIdx) != DocumentsContract.Document.MIME_TYPE_DIR) continue
                            val docId = cursor.getString(idIdx) ?: continue
                            val name = cursor.getString(nameIdx) ?: continue
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId)
                            folders.add(
                                ExistingSeriesFolderOption(
                                    id = "${root.entryId}::$name",
                                    rootTreeUri = root.treeUri,
                                    rootDisplayName = root.displayName,
                                    folderName = name,
                                    folderDocUri = docUri,
                                ),
                            )
                        }
                    }
                } catch (_: Throwable) {
                    // Ignore unreadable root
                }
            }
            val sortedFolders = folders.sortedWith(
                compareBy<ExistingSeriesFolderOption> { if (it.rootTreeUri == currentTreeUri) 0 else 1 }
                    .thenBy(NaturalSortComparator) { it.folderName },
            )
            roots to sortedFolders
        }

    private fun findOrCreatePhysicalFolder(rootTreeUriString: String, folderName: String): Uri? {
        val rootTreeUri = Uri.parse(rootTreeUriString)
        val rootDocId = SafLibrarySaver.directoryDocumentId(rootTreeUri)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, rootDocId)
        val existing = findChildDocIgnoreCase(rootTreeUri, rootDocUri, folderName)
        if (existing != null) return existing.first
        return try {
            DocumentsContract.createDocument(
                context.contentResolver,
                rootDocUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                folderName,
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun findChildDocIgnoreCase(rootTreeUri: Uri, parentDocUri: Uri, displayName: String): Pair<Uri, String>? {
        val parentDocId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
        return try {
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                var ignoreCase: Pair<Uri, String>? = null
                while (cursor.moveToNext()) {
                    if (idIdx < 0 || nameIdx < 0) continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val docId = cursor.getString(idIdx) ?: continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId)
                    if (name == displayName) return uri to name
                    if (ignoreCase == null && name.equals(displayName, ignoreCase = true)) {
                        ignoreCase = uri to name
                    }
                }
                ignoreCase
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun listChildNamesLower(rootTreeUri: Uri, parentDocUri: Uri): Set<String> {
        val parentDocId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
        val names = mutableSetOf<String>()
        try {
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.lowercase(Locale.US)?.let(names::add)
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return names
    }

    fun cleanupTemp() {
        conflictDeferred?.cancel()
        conflictDeferred = null
        tempDir.deleteRecursively()
    }

    companion object {
        private val INVALID_FS_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")
        private val RESERVED_NAMES = setOf(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
        )

        /**
         * Pure JVM validator for Create As Series (CAS) names.
         */
        fun validateSeriesName(
            rawName: String,
            existingFolderNames: Set<String> = emptySet(),
        ): SeriesNameValidationResult {
            val trimmed = rawName.trim()
            if (trimmed.isEmpty()) {
                return SeriesNameValidationResult(
                    isValid = false,
                    sanitizedFolderName = "",
                    displaySeriesName = "",
                    error = SeriesNameValidationError.EMPTY,
                    message = "กรุณาระบุชื่อซีรีส์",
                )
            }
            if (trimmed == "." || trimmed == ".." || trimmed.contains("../") || trimmed.contains("..\\")) {
                return SeriesNameValidationResult(
                    isValid = false,
                    sanitizedFolderName = "",
                    displaySeriesName = trimmed,
                    error = SeriesNameValidationError.PATH_TRAVERSAL,
                    message = "ชื่อซีรีส์ต้องไม่มีรูปแบบพาธที่ไม่อนุญาต (เช่น ..)",
                )
            }
            if (INVALID_FS_CHARS.containsMatchIn(trimmed)) {
                return SeriesNameValidationResult(
                    isValid = false,
                    sanitizedFolderName = MangaMetadataUtils.sanitizeFilename(trimmed, fallback = "Series"),
                    displaySeriesName = trimmed,
                    error = SeriesNameValidationError.INVALID_CHARS,
                    message = "ชื่อซีรีส์มีอักขระที่ไม่สามารถใช้เป็นชื่อโฟลเดอร์ได้ (\\ / : * ? \" < > |)",
                )
            }
            val upperBase = trimmed.substringBefore('.').uppercase(Locale.US)
            if (upperBase in RESERVED_NAMES) {
                return SeriesNameValidationResult(
                    isValid = false,
                    sanitizedFolderName = "",
                    displaySeriesName = trimmed,
                    error = SeriesNameValidationError.RESERVED_NAME,
                    message = "ชื่อนี้เป็นชื่อสงวนของระบบ กรุณาใช้ชื่ออื่น",
                )
            }

            val sanitized = MangaMetadataUtils.sanitizeFilename(trimmed, fallback = "Series")
            val normalizedTarget = MangaMetadataUtils.normalizeSeriesKey(sanitized)
            val duplicate = existingFolderNames.any {
                MangaMetadataUtils.normalizeSeriesKey(it) == normalizedTarget
            }
            if (duplicate) {
                return SeriesNameValidationResult(
                    isValid = false,
                    sanitizedFolderName = sanitized,
                    displaySeriesName = trimmed,
                    error = SeriesNameValidationError.DUPLICATE_EXISTING,
                    message = "มีโฟลเดอร์ซีรีส์ \"$sanitized\" อยู่แล้ว กรุณาเลือกย้ายรวมหรือใช้ชื่อใหม่",
                )
            }

            return SeriesNameValidationResult(
                isValid = true,
                sanitizedFolderName = sanitized,
                displaySeriesName = trimmed,
            )
        }

        /**
         * Generates a unique conflict-free filename preserving the .cbz extension.
         */
        fun buildUniqueConflictFileName(
            fileName: String,
            existingLowerNames: Set<String>,
        ): String {
            val lowerExt = if (fileName.lowercase(Locale.US).endsWith(".cbz")) {
                fileName.takeLast(4)
            } else {
                ".cbz"
            }
            val stem = if (fileName.lowercase(Locale.US).endsWith(".cbz")) {
                fileName.dropLast(4)
            } else {
                fileName
            }
            var idx = 2
            while (idx <= 9999) {
                val candidate = "$stem ($idx)$lowerExt"
                if (candidate.lowercase(Locale.US) !in existingLowerNames) return candidate
                idx++
            }
            return "$stem (${System.currentTimeMillis()})$lowerExt"
        }

        /**
         * Rebuilds a local CBZ file updating ONLY ComicInfo.xml <Series>, preserving
         * all image entries, ordering, unrelated entries, and every other XML field.
         * Pure JVM / Robolectric testable.
         */
        fun rebuildLocalCbzSeriesOnly(
            sourceCbz: File,
            outputCbz: File,
            newSeriesName: String,
        ): Pair<Boolean, String?> {
            if (!sourceCbz.exists() || sourceCbz.length() <= 0L) {
                return false to "ไม่พบไฟล์ CBZ ต้นฉบับ"
            }
            return try {
                var existingComicInfoBytes: ByteArray? = null
                var hasAnyEntry = false
                ZipInputStream(BufferedInputStream(sourceCbz.inputStream())).use { zipIn ->
                    while (true) {
                        val entry = zipIn.nextEntry ?: break
                        if (!ZipSafety.isSafeEntryPath(entry.name)) {
                            return false to "พบพาธไฟล์ภายใน CBZ ไม่ปลอดภัย"
                        }
                        if (!entry.isDirectory) hasAnyEntry = true
                        if (entry.name.equals("ComicInfo.xml", ignoreCase = true)) {
                            existingComicInfoBytes = zipIn.readBytes()
                        }
                        zipIn.closeEntry()
                    }
                }
                if (!hasAnyEntry) {
                    return false to "ไฟล์ CBZ ต้นฉบับว่าง"
                }

                val updatedXml = ComicInfoXmlBuilder.updateSeriesInXml(existingComicInfoBytes, newSeriesName)
                val parsedCheck = ComicInfoXmlBuilder.parseXml(updatedXml.toByteArray(StandardCharsets.UTF_8))
                if (parsedCheck == null || parsedCheck.series.trim() != newSeriesName.trim()) {
                    return false to "ไม่สามารถตรวจสอบ ComicInfo.xml ที่อัปเดตได้"
                }

                var wroteComicInfo = false
                ZipInputStream(BufferedInputStream(sourceCbz.inputStream())).use { zipIn ->
                    ZipOutputStream(BufferedOutputStream(FileOutputStream(outputCbz))).use { zipOut ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val entry = zipIn.nextEntry ?: break
                            val entryName = entry.name
                            if (entry.isDirectory) {
                                zipIn.closeEntry()
                                continue
                            }
                            if (entryName.equals("ComicInfo.xml", ignoreCase = true)) {
                                val outEntry = ZipEntry("ComicInfo.xml")
                                zipOut.putNextEntry(outEntry)
                                zipOut.write(updatedXml.toByteArray(StandardCharsets.UTF_8))
                                zipOut.closeEntry()
                                wroteComicInfo = true
                                zipIn.closeEntry()
                                continue
                            }
                            val copyEntry = ZipEntry(entryName)
                            zipOut.putNextEntry(copyEntry)
                            while (true) {
                                val n = zipIn.read(buf)
                                if (n <= 0) break
                                zipOut.write(buf, 0, n)
                            }
                            zipOut.closeEntry()
                            zipIn.closeEntry()
                        }
                        if (!wroteComicInfo) {
                            val outEntry = ZipEntry("ComicInfo.xml")
                            zipOut.putNextEntry(outEntry)
                            zipOut.write(updatedXml.toByteArray(StandardCharsets.UTF_8))
                            zipOut.closeEntry()
                        }
                    }
                }
                true to null
            } catch (e: Throwable) {
                outputCbz.delete()
                false to (e.message ?: "ไม่สามารถสร้างไฟล์ CBZ ใหม่ได้")
            }
        }
    }
}
