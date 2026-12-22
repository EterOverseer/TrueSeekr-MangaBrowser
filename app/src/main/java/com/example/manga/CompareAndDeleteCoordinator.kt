package com.example.manga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream

enum class CompareFilter {
    EXACT_MATCHES,
    PROBABLE_MATCHES,
    INSPECTION_REQUIRED,
    NO_MATCH,
}

data class CompareSourceDoc(
    val documentUri: Uri,
    val fileName: String,
    val relativePath: String,
    val fileType: LibraryFileType,
    val sizeBytes: Long,
)

data class CompareMatchItem(
    val id: String,
    val sourceUri: Uri,
    val sourceFileName: String,
    val sourceRelativePath: String,
    val sourceFileType: LibraryFileType,
    val sourcePageCount: Int,
    val sourceSizeBytes: Long,
    val sourceSequenceHash: String,
    val matchedDestUri: Uri?,
    val matchedDestFileName: String,
    val matchedDestRelativePath: String,
    val matchedDestPageCount: Int,
    val matchedDestSequenceHash: String,
    val classification: MatchClassification,
    val exactPageRatioPercent: Int,
    val similarityPercent: Int,
    val detailReason: String,
) {
    /**
     * Never authorize deletion from perceptual similarity alone.
     * Only exact content matches with a verified destination CBZ can be selected.
     */
    val canSelectForDelete: Boolean
        get() = classification == MatchClassification.EXACT_MATCH && matchedDestUri != null
}

data class ComparePreviewState(
    val item: CompareMatchItem,
    val sourceCoverFile: File?,
    val destCoverFile: File?,
    val isLoading: Boolean,
    val errorMessage: String? = null,
)

data class CompareDeleteSummary(
    val deletedCount: Int,
    val failedCount: Int,
    val failureDetails: List<String>,
)

data class CompareAndDeleteUiState(
    val isOpen: Boolean = false,
    val isScanning: Boolean = false,
    val isDeleting: Boolean = false,
    val processJobId: String? = null,
    val scanStatusText: String = "",
    val scanCompleted: Int = 0,
    val scanTotal: Int = 0,
    val sourceFolderName: String = "",
    val destFolderName: String = "",
    val sourceTreeUri: String = "",
    val destTreeUri: String = "",
    val errorMessage: String? = null,
    val results: List<CompareMatchItem> = emptyList(),
    val selectedFilter: CompareFilter = CompareFilter.EXACT_MATCHES,
    val selectedSourceIds: Set<String> = emptySet(),
    val showDeleteConfirmDialog: Boolean = false,
    val lastDeleteSummary: CompareDeleteSummary? = null,
    val previewState: ComparePreviewState? = null,
) {
    val isJobActiveInBackground: Boolean
        get() = (isScanning || isDeleting || !processJobId.isNullOrBlank()) && !isOpen

    val exactCount: Int get() = results.count { it.classification == MatchClassification.EXACT_MATCH }
    val probableCount: Int get() = results.count { it.classification == MatchClassification.PROBABLE_MATCH }
    val inspectionCount: Int get() = results.count { it.classification == MatchClassification.INSPECTION_REQUIRED }
    val noMatchCount: Int get() = results.count { it.classification == MatchClassification.NO_MATCH }

    val filteredResults: List<CompareMatchItem>
        get() = when (selectedFilter) {
            CompareFilter.EXACT_MATCHES ->
                results.filter { it.classification == MatchClassification.EXACT_MATCH }
            CompareFilter.PROBABLE_MATCHES ->
                results.filter { it.classification == MatchClassification.PROBABLE_MATCH }
            CompareFilter.INSPECTION_REQUIRED ->
                results.filter { it.classification == MatchClassification.INSPECTION_REQUIRED }
            CompareFilter.NO_MATCH ->
                results.filter { it.classification == MatchClassification.NO_MATCH }
        }

    val selectableExactItems: List<CompareMatchItem>
        get() = results.filter { it.canSelectForDelete }
}

class CompareAndDeleteCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val onNotify: (String) -> Unit,
    private val onLibraryChanged: () -> Unit,
    private val processCenter: com.example.process.GlobalProcessCenter? = null,
) {
    private val _state = MutableStateFlow(CompareAndDeleteUiState())
    val state: StateFlow<CompareAndDeleteUiState> = _state.asStateFlow()

    private val tempDir = File(context.cacheDir, "compare_delete_temp")
    private var scanJob: Job? = null
    private var deleteJob: Job? = null
    private var previewJob: Job? = null
    @Volatile
    private var activeScanProcessJobId: String? = null
    @Volatile
    private var activeDeleteProcessJobId: String? = null

    fun reopen() {
        _state.update { it.copy(isOpen = true) }
    }

    /** Opens Compare & Delete without scanning until the user presses Activate. */
    fun openWithoutScanning() {
        val current = _state.value
        if (current.isScanning || current.isDeleting || !current.processJobId.isNullOrBlank()) {
            _state.update { it.copy(isOpen = true) }
            return
        }
        if (current.results.isEmpty() && restoreWaitingWorkflow(isOpen = true)) return
        _state.update { it.copy(isOpen = true, errorMessage = null) }
    }

    fun restoreWaitingWorkflowOnStartup() {
        restoreWaitingWorkflow(isOpen = false)
    }

    private fun restoreWaitingWorkflow(isOpen: Boolean): Boolean {
        val waitingJob = processCenter?.uiState?.value?.jobs?.firstOrNull { job ->
            job.type == com.example.process.ProcessJobType.COMPARE &&
                job.status == com.example.process.ProcessJobStatus.WAITING_FOR_USER &&
                runCatching { JSONObject(job.checkpointJson).optString("kind") == "compare_delete" }.getOrDefault(false)
        } ?: return false
        return try {
            val json = JSONObject(waitingJob.checkpointJson)
            val resultsJson = json.getJSONArray("results")
            val results = buildList {
                for (index in 0 until resultsJson.length()) {
                    val item = resultsJson.getJSONObject(index)
                    val fileType = LibraryFileType.entries.firstOrNull { it.name == item.optString("sourceFileType") }
                        ?: continue
                    val classification = MatchClassification.entries.firstOrNull { it.name == item.optString("classification") }
                        ?: MatchClassification.INSPECTION_REQUIRED
                    val src = item.optString("sourceUri")
                    if (src.isBlank()) continue
                    val dest = item.optString("matchedDestUri")
                    add(
                        CompareMatchItem(
                            id = item.optString("id", src),
                            sourceUri = Uri.parse(src),
                            sourceFileName = item.optString("sourceFileName"),
                            sourceRelativePath = item.optString("sourceRelativePath"),
                            sourceFileType = fileType,
                            sourcePageCount = item.optInt("sourcePageCount"),
                            sourceSizeBytes = item.optLong("sourceSizeBytes"),
                            sourceSequenceHash = item.optString("sourceSequenceHash"),
                            matchedDestUri = dest.takeIf { it.isNotBlank() }?.let(Uri::parse),
                            matchedDestFileName = item.optString("matchedDestFileName"),
                            matchedDestRelativePath = item.optString("matchedDestRelativePath"),
                            matchedDestPageCount = item.optInt("matchedDestPageCount"),
                            matchedDestSequenceHash = item.optString("matchedDestSequenceHash"),
                            classification = classification,
                            exactPageRatioPercent = item.optInt("exactPageRatioPercent"),
                            similarityPercent = item.optInt("similarityPercent"),
                            detailReason = item.optString("detailReason"),
                        ),
                    )
                }
            }
            if (results.isEmpty()) return false
            val sourceUri = json.optString("sourceTreeUri")
            val destUri = json.optString("destTreeUri")
            _state.value = CompareAndDeleteUiState(
                isOpen = isOpen,
                processJobId = waitingJob.jobId,
                sourceFolderName = json.optString("sourceFolderName"),
                destFolderName = json.optString("destFolderName"),
                sourceTreeUri = sourceUri,
                destTreeUri = destUri,
                scanCompleted = json.optInt("scanCompleted"),
                scanTotal = json.optInt("scanTotal"),
                results = results,
                selectedFilter = CompareFilter.entries.firstOrNull { it.name == json.optString("selectedFilter") }
                    ?: CompareFilter.EXACT_MATCHES,
                selectedSourceIds = buildSet {
                    val selected = json.optJSONArray("selectedSourceIds") ?: JSONArray()
                    for (index in 0 until selected.length()) add(selected.optString(index))
                }.filter { id -> results.any { it.id == id && it.canSelectForDelete } }.toSet(),
                scanStatusText = "กู้คืนผลการเปรียบเทียบจาก Process Center",
            )
            processCenter.registerWorkflowContinueHandler(waitingJob.jobId) {
                _state.update { it.copy(isOpen = true) }
            }
            processCenter.registerCancelCallback(waitingJob.jobId) {
                _state.update { it.copy(processJobId = null, isOpen = false) }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun buildWorkflowCheckpoint(state: CompareAndDeleteUiState): String =
        JSONObject().apply {
            put("kind", "compare_delete")
            put("version", 1)
            put("sourceFolderName", state.sourceFolderName)
            put("destFolderName", state.destFolderName)
            put("sourceTreeUri", state.sourceTreeUri)
            put("destTreeUri", state.destTreeUri)
            put("scanCompleted", state.scanCompleted)
            put("scanTotal", state.scanTotal)
            put("selectedFilter", state.selectedFilter.name)
            put("selectedSourceIds", JSONArray().apply { state.selectedSourceIds.forEach(::put) })
            put("results", JSONArray().apply {
                state.results.forEach { item ->
                    put(
                        JSONObject().apply {
                            put("id", item.id)
                            put("sourceUri", item.sourceUri.toString())
                            put("sourceFileName", item.sourceFileName)
                            put("sourceRelativePath", item.sourceRelativePath)
                            put("sourceFileType", item.sourceFileType.name)
                            put("sourcePageCount", item.sourcePageCount)
                            put("sourceSizeBytes", item.sourceSizeBytes)
                            put("sourceSequenceHash", item.sourceSequenceHash)
                            put("matchedDestUri", item.matchedDestUri?.toString().orEmpty())
                            put("matchedDestFileName", item.matchedDestFileName)
                            put("matchedDestRelativePath", item.matchedDestRelativePath)
                            put("matchedDestPageCount", item.matchedDestPageCount)
                            put("matchedDestSequenceHash", item.matchedDestSequenceHash)
                            put("classification", item.classification.name)
                            put("exactPageRatioPercent", item.exactPageRatioPercent)
                            put("similarityPercent", item.similarityPercent)
                            put("detailReason", item.detailReason)
                        },
                    )
                }
            })
        }.toString()

    private fun persistReviewCheckpoint() {
        val snapshot = _state.value
        val jobId = snapshot.processJobId ?: return
        val checkpoint = runCatching { buildWorkflowCheckpoint(snapshot) }.getOrNull() ?: return
        scope.launch(Dispatchers.IO) {
            val status = processCenter?.uiState?.value?.jobs?.firstOrNull { it.jobId == jobId }?.status
            if (status == com.example.process.ProcessJobStatus.WAITING_FOR_USER) {
                processCenter?.updateProgress(
                    jobId = jobId,
                    checkpointJson = checkpoint,
                )
            }
        }
    }

    fun openAndStartScan(forceRescan: Boolean = false) {
        val current = _state.value
        val activeWorkflowJob = current.processJobId?.let { id ->
            processCenter?.uiState?.value?.jobs?.firstOrNull { it.jobId == id && it.status.isActive }
        }
        if (current.isScanning || current.isDeleting || activeWorkflowJob != null) {
            _state.update { it.copy(isOpen = true) }
            return
        }
        if (!forceRescan && current.processJobId != null && current.results.isNotEmpty()) {
            _state.update { it.copy(isOpen = true) }
            return
        }
        if (!forceRescan && current.results.isEmpty() && restoreWaitingWorkflow(isOpen = true)) return
        if (!forceRescan && (current.isScanning || current.isDeleting)) {
            _state.update { it.copy(isOpen = true) }
            return
        }
        if (current.isDeleting) {
            onNotify("กำลังลบไฟล์ในเบื้องหลัง กรุณารอสักครู่")
            _state.update { it.copy(isOpen = true) }
            return
        }
        scanJob?.cancel()
        _state.update {
            CompareAndDeleteUiState(
                isOpen = true,
                isScanning = true,
                scanStatusText = "กำลังเตรียมสแกนโฟลเดอร์…",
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
            val sourceEntry = LibraryDirectoryManager.systemEntry(config, DefaultDirectoryKind.MANGA_LIBRARY)
            val destEntry = LibraryDirectoryManager.systemEntry(config, DefaultDirectoryKind.DESTINATION)

            val sourceUri = sourceEntry?.treeUri?.trim().orEmpty()
            val destUri = destEntry?.treeUri?.trim().orEmpty()
            val sourceName = sourceEntry?.displayName ?: LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_NAME
            val destName = destEntry?.displayName ?: LibraryDirectoryConfig.DEFAULT_DESTINATION_NAME

            if (sourceUri.isBlank() || !SafLibrarySaver.hasReadTreePermission(context, sourceUri)) {
                _state.update {
                    it.copy(
                        isScanning = false,
                        sourceFolderName = sourceName,
                        destFolderName = destName,
                        errorMessage = "ไม่พบสิทธิ์อ่านโฟลเดอร์ $sourceName กรุณาตั้งค่าหรือเชื่อมต่อใหม่",
                    )
                }
                return@launch
            }
            if (destUri.isBlank() || !SafLibrarySaver.hasReadTreePermission(context, destUri)) {
                _state.update {
                    it.copy(
                        isScanning = false,
                        sourceFolderName = sourceName,
                        destFolderName = destName,
                        errorMessage = "ไม่พบสิทธิ์อ่านโฟลเดอร์ $destName กรุณาตั้งค่าหรือเชื่อมต่อใหม่",
                    )
                }
                return@launch
            }

            _state.update {
                it.copy(
                    sourceFolderName = sourceName,
                    destFolderName = destName,
                    sourceTreeUri = sourceUri,
                    destTreeUri = destUri,
                    scanStatusText = "กำลังค้นหาไฟล์ใน $sourceName และ $destName…",
                )
            }

            val sourceDocs = walkSupportedDocsRecursively(
                context = context,
                treeUriString = sourceUri,
                cbzOnly = false,
            )
            val destDocs = walkSupportedDocsRecursively(
                context = context,
                treeUriString = destUri,
                cbzOnly = true,
            )
            val totalFiles = sourceDocs.size + destDocs.size
            if (sourceDocs.isEmpty()) {
                _state.update {
                    it.copy(
                        isScanning = false,
                        scanCompleted = 0,
                        scanTotal = 0,
                        scanStatusText = "ไม่พบไฟล์ ZIP/PDF/CBZ ใน $sourceName",
                        results = emptyList(),
                    )
                }
                return@launch
            }

            _state.update { it.copy(scanTotal = totalFiles, scanCompleted = 0) }
            tempDir.mkdirs()

            val pcJob = processCenter?.startJobOrNull(
                com.example.process.JobSubmissionRequest(
                    type = com.example.process.ProcessJobType.COMPARE,
                    displayName = "Compare Scan ($sourceName ↔ $destName)",
                    sourceLocation = sourceName,
                    destinationLocation = destName,
                    totalItems = totalFiles,
                    supportsPause = true,
                    isDestructive = false,
                    dedupeKey = "compare_scan_${sourceUri.hashCode()}_${destUri.hashCode()}",
                    resourceKeys = setOf(sourceUri, destUri),
                    lockMode = com.example.process.JobLockMode.READ,
                    onCancelRequested = { scanJob?.cancel() },
                ),
            )
            if (processCenter != null && pcJob == null) {
                _state.update { it.copy(isScanning = false, errorMessage = "Process Center ไม่สามารถเริ่ม Scan ได้ กรุณาลองใหม่") }
                return@launch
            }
            pcJob?.let { job ->
                processCenter?.defineWorkflow(
                    jobId = job.jobId,
                    steps = listOf(
                        com.example.process.ProcessWorkflowStepSpec("scan", "Compare MangaFolder and CBZ Converter Path"),
                        com.example.process.ProcessWorkflowStepSpec("select", "Review exact matches", requiresUserAction = true),
                        com.example.process.ProcessWorkflowStepSpec("delete", "Re-verify and delete source files"),
                        com.example.process.ProcessWorkflowStepSpec("report", "Deletion report"),
                    ),
                )
            }
            activeScanProcessJobId = pcJob?.jobId
            _state.update { it.copy(processJobId = pcJob?.jobId) }

            try {
                // Step 1: Fingerprint destination CBZ files in CBZ Converter Path
                val destByHash = linkedMapOf<String, MutableList<Pair<CompareSourceDoc, ArchiveContentFingerprint>>>()
                val allDestFingerprints = mutableListOf<Pair<CompareSourceDoc, ArchiveContentFingerprint>>()
                var processed = 0
                for (doc in destDocs) {
                    if (pcJob != null) {
                        processCenter?.awaitIfPaused(pcJob.jobId)
                        if (processCenter?.isCancelRequested(pcJob.jobId) == true) {
                            throw kotlinx.coroutines.CancellationException("Compare scan cancelled")
                        }
                    }
                    processed++
                    _state.update {
                        it.copy(
                            scanCompleted = processed,
                            scanStatusText = "วิเคราะห์ไฟล์ปลายทาง ($processed/$totalFiles): ${doc.fileName}",
                        )
                    }
                    pcJob?.let {
                        processCenter?.updateProgress(
                            jobId = it.jobId,
                            completedItems = processed,
                            totalItems = totalFiles,
                            currentStage = "Scanning destination CBZ",
                            currentFile = doc.fileName,
                        )
                    }
                    val fp = ContentFingerprintEngine.computeFingerprint(
                        context = context,
                        docUri = doc.documentUri,
                        fileType = LibraryFileType.CBZ,
                        tempDir = tempDir,
                    ) ?: continue
                    allDestFingerprints.add(doc to fp)
                    destByHash.getOrPut(fp.orderedSequenceSha256) { mutableListOf() }.add(doc to fp)
                }

                // Step 2: Fingerprint each source file in MangaFolder and match against destination CBZ
                val matchItems = mutableListOf<CompareMatchItem>()
                for (src in sourceDocs) {
                    if (pcJob != null) {
                        processCenter?.awaitIfPaused(pcJob.jobId)
                        if (processCenter?.isCancelRequested(pcJob.jobId) == true) {
                            throw kotlinx.coroutines.CancellationException("Compare scan cancelled")
                        }
                    }
                    processed++
                    _state.update {
                        it.copy(
                            scanCompleted = processed,
                            scanStatusText = "เปรียบเทียบไฟล์ต้นทาง ($processed/$totalFiles): ${src.fileName}",
                        )
                    }
                    pcJob?.let {
                        processCenter?.updateProgress(
                            jobId = it.jobId,
                            completedItems = processed,
                            totalItems = totalFiles,
                            currentStage = "Comparing source files",
                            currentFile = src.fileName,
                        )
                    }
                    val srcFp = ContentFingerprintEngine.computeFingerprint(
                        context = context,
                        docUri = src.documentUri,
                        fileType = src.fileType,
                        tempDir = tempDir,
                    )
                if (srcFp == null) {
                    matchItems.add(
                        CompareMatchItem(
                            id = src.documentUri.toString(),
                            sourceUri = src.documentUri,
                            sourceFileName = src.fileName,
                            sourceRelativePath = src.relativePath,
                            sourceFileType = src.fileType,
                            sourcePageCount = 0,
                            sourceSizeBytes = src.sizeBytes,
                            sourceSequenceHash = "",
                            matchedDestUri = null,
                            matchedDestFileName = "",
                            matchedDestRelativePath = "",
                            matchedDestPageCount = 0,
                            matchedDestSequenceHash = "",
                            classification = MatchClassification.INSPECTION_REQUIRED,
                            exactPageRatioPercent = 0,
                            similarityPercent = 0,
                            detailReason = "ไม่สามารถอ่านหรือถอดรหัสภาพในไฟล์ต้นทางได้",
                        ),
                    )
                    continue
                }

                val exactCandidate = destByHash[srcFp.orderedSequenceSha256]?.firstOrNull()
                if (exactCandidate != null) {
                    val (dstDoc, dstFp) = exactCandidate
                    val cmp = ContentFingerprintEngine.compareFingerprints(srcFp, dstFp)
                    matchItems.add(
                        CompareMatchItem(
                            id = src.documentUri.toString(),
                            sourceUri = src.documentUri,
                            sourceFileName = src.fileName,
                            sourceRelativePath = src.relativePath,
                            sourceFileType = src.fileType,
                            sourcePageCount = srcFp.pageCount,
                            sourceSizeBytes = src.sizeBytes,
                            sourceSequenceHash = srcFp.orderedSequenceSha256,
                            matchedDestUri = dstDoc.documentUri,
                            matchedDestFileName = dstDoc.fileName,
                            matchedDestRelativePath = dstDoc.relativePath,
                            matchedDestPageCount = dstFp.pageCount,
                            matchedDestSequenceHash = dstFp.orderedSequenceSha256,
                            classification = cmp.classification,
                            exactPageRatioPercent = (cmp.exactPageRatio * 100f).toInt(),
                            similarityPercent = (cmp.avgSimilarity * 100f).toInt(),
                            detailReason = cmp.detailReason,
                        ),
                    )
                    continue
                }

                var bestDest: CompareSourceDoc? = null
                var bestDestFp: ArchiveContentFingerprint? = null
                var bestCmp: FingerprintComparisonResult? = null
                for ((dstDoc, dstFp) in allDestFingerprints) {
                    val cmp = ContentFingerprintEngine.compareFingerprints(srcFp, dstFp)
                    val isBetter = bestCmp == null ||
                        classificationRank(cmp.classification) > classificationRank(bestCmp.classification) ||
                        (classificationRank(cmp.classification) == classificationRank(bestCmp.classification) &&
                            cmp.avgSimilarity > bestCmp.avgSimilarity)
                    if (isBetter) {
                        bestDest = dstDoc
                        bestDestFp = dstFp
                        bestCmp = cmp
                    }
                }

                val finalClassification = bestCmp?.classification ?: MatchClassification.NO_MATCH
                val showMatchedDest = bestDest != null && finalClassification != MatchClassification.NO_MATCH
                matchItems.add(
                    CompareMatchItem(
                        id = src.documentUri.toString(),
                        sourceUri = src.documentUri,
                        sourceFileName = src.fileName,
                        sourceRelativePath = src.relativePath,
                        sourceFileType = src.fileType,
                        sourcePageCount = srcFp.pageCount,
                        sourceSizeBytes = src.sizeBytes,
                        sourceSequenceHash = srcFp.orderedSequenceSha256,
                        matchedDestUri = if (showMatchedDest) bestDest?.documentUri else null,
                        matchedDestFileName = if (showMatchedDest) bestDest?.fileName.orEmpty() else "",
                        matchedDestRelativePath = if (showMatchedDest) bestDest?.relativePath.orEmpty() else "",
                        matchedDestPageCount = if (showMatchedDest) bestDestFp?.pageCount ?: 0 else 0,
                        matchedDestSequenceHash = if (showMatchedDest) bestDestFp?.orderedSequenceSha256.orEmpty() else "",
                        classification = finalClassification,
                        exactPageRatioPercent = ((bestCmp?.exactPageRatio ?: 0f) * 100f).toInt(),
                        similarityPercent = ((bestCmp?.avgSimilarity ?: 0f) * 100f).toInt(),
                        detailReason = bestCmp?.detailReason ?: "ไม่พบไฟล์ CBZ ที่ตรงกันใน $destName",
                    ),
                )
            }

            val sortedResults = matchItems.sortedWith(
                compareByDescending<CompareMatchItem> { classificationRank(it.classification) }
                    .thenByDescending { it.similarityPercent }
                    .thenBy(NaturalSortComparator) { it.sourceRelativePath },
            )
            val initialFilter = when {
                sortedResults.any { it.classification == MatchClassification.EXACT_MATCH } ->
                    CompareFilter.EXACT_MATCHES
                sortedResults.any { it.classification == MatchClassification.PROBABLE_MATCH } ->
                    CompareFilter.PROBABLE_MATCHES
                sortedResults.any { it.classification == MatchClassification.INSPECTION_REQUIRED } ->
                    CompareFilter.INSPECTION_REQUIRED
                else -> CompareFilter.NO_MATCH
            }
                _state.update {
                    it.copy(
                        isScanning = false,
                        results = sortedResults,
                        selectedFilter = initialFilter,
                        scanStatusText = "สแกนเสร็จสิ้น (${sortedResults.size} ไฟล์ต้นทาง เทียบกับ ${allDestFingerprints.size} CBZ)",
                    )
                }
                pcJob?.let { job ->
                    if (sortedResults.isNotEmpty()) {
                        val checkpoint = buildWorkflowCheckpoint(_state.value.copy(processJobId = job.jobId))
                        val parked = processCenter?.waitForUser(
                            jobId = job.jobId,
                            completedStepKey = "scan",
                            waitingStepKey = "select",
                            stageLabel = "Review ${sortedResults.size} comparison result(s) and select exact matches to delete",
                            checkpointJson = checkpoint,
                        ) == true
                        if (!parked) error("Could not persist Compare & Delete review checkpoint")
                        processCenter?.registerWorkflowContinueHandler(job.jobId) {
                            _state.update { state -> state.copy(isOpen = true) }
                        }
                        processCenter?.registerCancelCallback(job.jobId) {
                            _state.update { state -> state.copy(processJobId = null, isOpen = false) }
                        }
                        _state.update { it.copy(processJobId = job.jobId) }
                    } else {
                        processCenter?.finishWorkflowStep(job.jobId, "scan")
                        processCenter?.finishWorkflowStep(job.jobId, "select", com.example.process.ProcessWorkflowStepStatus.SKIPPED, "No source files found to compare")
                        processCenter?.finishWorkflowStep(job.jobId, "delete", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                        processCenter?.finishWorkflowStep(job.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                        processCenter?.completeJob(
                            jobId = job.jobId,
                            finalStatus = com.example.process.ProcessJobStatus.COMPLETED,
                            completedItems = processed,
                            totalItems = totalFiles,
                            summaryMessage = "Compare scan complete: no source matches to review",
                        )
                        _state.update { it.copy(processJobId = null) }
                    }
                }
                if (!_state.value.isOpen) {
                    val exact = sortedResults.count { it.classification == MatchClassification.EXACT_MATCH }
                    onNotify("Compare & Delete สแกนเสร็จสิ้น: ตรงกัน 100% จำนวน $exact ไฟล์")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                pcJob?.let {
                    processCenter?.finishWorkflowStep(it.jobId, "scan", com.example.process.ProcessWorkflowStepStatus.SKIPPED, "Scan cancelled")
                    processCenter?.finishWorkflowStep(it.jobId, "select", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "delete", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        summaryMessage = "Compare scan cancelled",
                    )
                }
                _state.update {
                    it.copy(
                        isScanning = false,
                        processJobId = null,
                        scanStatusText = "ยกเลิกการสแกนแล้ว",
                    )
                }
                throw e
            } catch (e: Throwable) {
                pcJob?.let {
                    processCenter?.finishWorkflowStep(it.jobId, "scan", com.example.process.ProcessWorkflowStepStatus.FAILED, e.message ?: "Compare scan failed")
                    processCenter?.finishWorkflowStep(it.jobId, "select", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "delete", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.finishWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.FAILED,
                        summaryMessage = "Compare scan failed",
                        errorMessage = e.message.orEmpty(),
                    )
                }
                _state.update {
                    it.copy(
                        isScanning = false,
                        processJobId = null,
                        errorMessage = e.message ?: "Compare scan failed",
                    )
                }
            } finally {
                activeScanProcessJobId = null
            }
        }
    }

    /**
     * Minimizes/closes the Compare & Delete UI WITHOUT cancelling any active background
     * scan or delete job. Active jobs continue in Global Process Center.
     */
    fun close() {
        previewJob?.cancel()
        val running = _state.value.isScanning || _state.value.isDeleting || _state.value.processJobId != null
        if (running) {
            _state.update { it.copy(isOpen = false, previewState = null) }
            onNotify("Compare & Delete กำลังทำงานในเบื้องหลัง (ดูความคืบหน้าได้ใน Process Center)")
        } else {
            _state.update { CompareAndDeleteUiState() }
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

    fun cancelActiveDelete() {
        val jobId = activeDeleteProcessJobId
        if (!jobId.isNullOrBlank() && processCenter != null) {
            processCenter.requestCancel(jobId)
        } else {
            deleteJob?.cancel()
        }
    }

    fun selectFilter(filter: CompareFilter) {
        _state.update { it.copy(selectedFilter = filter) }
        persistReviewCheckpoint()
    }

    fun toggleSelectItem(item: CompareMatchItem) {
        if (!item.canSelectForDelete) return
        _state.update { current ->
            val updated = if (item.id in current.selectedSourceIds) {
                current.selectedSourceIds - item.id
            } else {
                current.selectedSourceIds + item.id
            }
            current.copy(selectedSourceIds = updated)
        }
        persistReviewCheckpoint()
    }

    fun toggleSelectAllExact() {
        _state.update { current ->
            val exactIds = current.selectableExactItems.map { it.id }.toSet()
            val updated = if (current.selectedSourceIds.containsAll(exactIds) && exactIds.isNotEmpty()) {
                current.selectedSourceIds - exactIds
            } else {
                current.selectedSourceIds + exactIds
            }
            current.copy(selectedSourceIds = updated)
        }
        persistReviewCheckpoint()
    }

    fun requestDeleteSelected() {
        val current = _state.value
        val validSelection = current.selectedSourceIds.filter { id ->
            current.results.any { it.id == id && it.canSelectForDelete }
        }
        if (validSelection.isEmpty()) return
        _state.update {
            it.copy(
                selectedSourceIds = validSelection.toSet(),
                showDeleteConfirmDialog = true,
            )
        }
    }

    fun dismissDeleteConfirm() {
        _state.update { it.copy(showDeleteConfirmDialog = false) }
    }

    fun dismissDeleteSummary() {
        _state.update { it.copy(lastDeleteSummary = null) }
    }

    /**
     * Re-verifies BOTH destination CBZ existence + readability + exact content fingerprint
     * right before deleting each selected MangaFolder source file.
     * NEVER deletes destination CBZ files in CBZ Converter Path.
     */
    fun confirmDeleteSelectedVerifiedSources() {
        if (_state.value.isDeleting) return
        val snapshot = _state.value
        val targets = snapshot.results.filter { it.id in snapshot.selectedSourceIds && it.canSelectForDelete }
        if (targets.isEmpty()) {
            _state.update { it.copy(showDeleteConfirmDialog = false) }
            return
        }

        _state.update { it.copy(showDeleteConfirmDialog = false, isDeleting = true) }
        deleteJob = scope.launch(Dispatchers.IO) {
            var deletedCount = 0
            var failedCount = 0
            var cancelled = false
            val failureDetails = mutableListOf<String>()
            val deletedIds = mutableSetOf<String>()
            val existingJob = snapshot.processJobId?.let { id ->
                processCenter?.uiState?.value?.jobs?.firstOrNull { it.jobId == id }
            }
            val resumed = existingJob?.status == com.example.process.ProcessJobStatus.WAITING_FOR_USER &&
                processCenter?.resumeWorkflowStep(
                    jobId = existingJob.jobId,
                    stepKey = "delete",
                    stageLabel = "Re-verifying exact matches and deleting source files",
                    resourceKeys = targets.map { it.sourceUri.toString() }.toSet() + snapshot.destTreeUri,
                    lockMode = com.example.process.JobLockMode.WRITE,
                    supportsPause = true,
                    isDestructive = true,
                ) == true
            if (processCenter != null && !resumed) {
                _state.update { it.copy(isDeleting = false, errorMessage = "ไม่สามารถดำเนินการต่อใน Process Center ได้ กรุณาลองใหม่") }
                onNotify("ไม่สามารถดำเนินการต่อได้ เนื่องจากมีงานอื่นล็อกไฟล์หรือโฟลเดอร์อยู่")
                return@launch
            }
            val pcJob = existingJob?.takeIf { resumed }
            if (pcJob != null) {
                processCenter?.registerCancelCallback(pcJob.jobId) { deleteJob?.cancel() }
                processCenter?.updateProgress(
                    jobId = pcJob.jobId,
                    completedItems = 0,
                    failedItems = 0,
                    totalItems = targets.size,
                    currentStage = "Re-verifying selected files",
                )
            }
            activeDeleteProcessJobId = pcJob?.jobId

            try {
                for (item in targets) {
                    if (pcJob != null) {
                        processCenter?.awaitIfPaused(pcJob.jobId)
                        if (processCenter?.isCancelRequested(pcJob.jobId) == true) {
                            cancelled = true
                            break
                        }
                    }
                    pcJob?.let {
                        processCenter?.updateProgress(
                            jobId = it.jobId,
                            completedItems = deletedCount,
                            failedItems = failedCount,
                            totalItems = targets.size,
                            currentStage = "Verifying & deleting source",
                            currentFile = item.sourceFileName,
                        )
                    }
                    val destUri = item.matchedDestUri
                    if (destUri == null) {
                        failedCount++
                        failureDetails.add("${item.sourceFileName}: ไม่พบไฟล์ CBZ ปลายทาง")
                        continue
                    }
                    // Guardrail: never allow deleting a destination URI or a URI outside MangaFolder
                    if (item.sourceUri == destUri) {
                        failedCount++
                        failureDetails.add("${item.sourceFileName}: ยกเลิกเพื่อความปลอดภัย (ต้นทางและปลายทางเป็นไฟล์เดียวกัน)")
                        continue
                    }
                    if (snapshot.destTreeUri.isNotBlank() &&
                        item.sourceUri.toString().startsWith(snapshot.destTreeUri) &&
                        !snapshot.sourceTreeUri.equals(snapshot.destTreeUri, ignoreCase = false)
                    ) {
                        failedCount++
                        failureDetails.add("${item.sourceFileName}: ปฏิเสธการลบไฟล์ใน CBZ Converter Path")
                        continue
                    }

                    // Step A: Re-verify destination CBZ exists and opens with exact matching content fingerprint
                    val dstFp = ContentFingerprintEngine.computeFingerprint(
                        context = context,
                        docUri = destUri,
                        fileType = LibraryFileType.CBZ,
                        tempDir = tempDir,
                    )
                    if (dstFp == null) {
                        failedCount++
                        failureDetails.add("${item.sourceFileName}: ไฟล์ CBZ ปลายทางหายไปหรือเปิดอ่านไม่ได้แล้ว")
                        continue
                    }

                    // Step B: Re-verify source file content fingerprint still matches destination
                    val srcFp = ContentFingerprintEngine.computeFingerprint(
                        context = context,
                        docUri = item.sourceUri,
                        fileType = item.sourceFileType,
                        tempDir = tempDir,
                    )
                    if (srcFp == null) {
                        failedCount++
                        failureDetails.add("${item.sourceFileName}: ไม่สามารถอ่านไฟล์ต้นทางเพื่อยืนยันซ้ำได้")
                        continue
                    }

                    val recheck = ContentFingerprintEngine.compareFingerprints(srcFp, dstFp)
                    if (recheck.classification != MatchClassification.EXACT_MATCH) {
                        failedCount++
                        failureDetails.add("${item.sourceFileName}: ยกเลิกการลบเพราะเนื้อหาไม่ตรงกับปลายทาง 100% แล้ว")
                        continue
                    }

                    // Step C: Delete ONLY the verified MangaFolder source file
                    val deleted = SafLibrarySaver.deleteSafDocument(context, item.sourceUri)
                    if (deleted) {
                        deletedCount++
                        deletedIds.add(item.id)
                        pcJob?.let {
                            processCenter?.logEvent(
                                jobId = it.jobId,
                                severity = com.example.process.ProcessLogSeverity.SUCCESS,
                                sourceRef = snapshot.sourceFolderName,
                                destinationRef = snapshot.destFolderName,
                                fileName = item.sourceFileName,
                                description = "Deleted verified duplicate source: ${item.sourceFileName}",
                                result = "Matched ${item.matchedDestFileName}",
                            )
                        }
                    } else {
                        failedCount++
                        failureDetails.add("${item.sourceFileName}: ระบบไม่อนุญาตให้ลบไฟล์ต้นทาง")
                        pcJob?.let {
                            processCenter?.logEvent(
                                jobId = it.jobId,
                                severity = com.example.process.ProcessLogSeverity.ERROR,
                                sourceRef = snapshot.sourceFolderName,
                                fileName = item.sourceFileName,
                                description = "Failed to delete source: ${item.sourceFileName}",
                                result = "SAF delete denied",
                            )
                        }
                    }
                }
                pcJob?.let {
                    processCenter?.finishWorkflowStep(
                        it.jobId,
                        "delete",
                        when {
                            cancelled -> com.example.process.ProcessWorkflowStepStatus.SKIPPED
                            failedCount > 0 && deletedCount == 0 -> com.example.process.ProcessWorkflowStepStatus.FAILED
                            else -> com.example.process.ProcessWorkflowStepStatus.COMPLETED
                        },
                        description = "$deletedCount deleted, $failedCount failed",
                    )
                    if (cancelled) {
                        processCenter?.finishWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    } else {
                        processCenter?.updateWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.CURRENT)
                        processCenter?.finishWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.COMPLETED)
                    }
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = when {
                            cancelled -> com.example.process.ProcessJobStatus.CANCELLED
                            failedCount > 0 && deletedCount == 0 -> com.example.process.ProcessJobStatus.FAILED
                            failedCount > 0 -> com.example.process.ProcessJobStatus.COMPLETED_WITH_WARNINGS
                            else -> com.example.process.ProcessJobStatus.COMPLETED
                        },
                        completedItems = deletedCount,
                        totalItems = targets.size,
                        failedItems = failedCount,
                        summaryMessage = if (cancelled) {
                            "Compare & Delete cancelled after $deletedCount file(s)"
                        } else {
                            "Compare & Delete: $deletedCount deleted, $failedCount failed"
                        },
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                pcJob?.let {
                    processCenter?.finishWorkflowStep(it.jobId, "delete", com.example.process.ProcessWorkflowStepStatus.SKIPPED, "Cancelled by user")
                    processCenter?.finishWorkflowStep(it.jobId, "report", com.example.process.ProcessWorkflowStepStatus.SKIPPED)
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        completedItems = deletedCount,
                        totalItems = targets.size,
                        failedItems = failedCount,
                        summaryMessage = "Compare & Delete cancelled",
                    )
                }
                _state.update { it.copy(isDeleting = false, processJobId = null) }
                throw e
            } catch (e: Throwable) {
                pcJob?.let {
                    processCenter?.finishWorkflowStep(
                        it.jobId,
                        "delete",
                        com.example.process.ProcessWorkflowStepStatus.FAILED,
                        e.message ?: "Delete failed unexpectedly",
                    )
                    processCenter?.finishWorkflowStep(
                        it.jobId,
                        "report",
                        com.example.process.ProcessWorkflowStepStatus.COMPLETED,
                        description = "Report created with deletion error",
                    )
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.FAILED,
                        completedItems = deletedCount,
                        totalItems = targets.size,
                        failedItems = failedCount + 1,
                        summaryMessage = "Compare & Delete failed unexpectedly",
                        errorMessage = e.message.orEmpty(),
                    )
                }
                _state.update {
                    it.copy(
                        isDeleting = false,
                        processJobId = null,
                        lastDeleteSummary = CompareDeleteSummary(
                            deletedCount = deletedCount,
                            failedCount = failedCount + 1,
                            failureDetails = failureDetails + (e.message ?: "Unexpected delete error"),
                        ),
                    )
                }
                return@launch
            } finally {
                activeDeleteProcessJobId = null
            }

            _state.update { cur ->
                cur.copy(
                    isDeleting = false,
                    processJobId = null,
                    results = cur.results.filterNot { it.id in deletedIds },
                    selectedSourceIds = cur.selectedSourceIds - deletedIds,
                    lastDeleteSummary = CompareDeleteSummary(
                        deletedCount = deletedCount,
                        failedCount = failedCount,
                        failureDetails = failureDetails,
                    ),
                )
            }
            if (deletedCount > 0) {
                onLibraryChanged()
                onNotify("ลบไฟล์ต้นทางที่ยืนยันแล้ว $deletedCount ไฟล์")
            } else if (failedCount > 0) {
                onNotify("ไม่สามารถลบไฟล์ที่เลือกได้ ($failedCount ไฟล์)")
            }
        }
    }

    fun openPreview(item: CompareMatchItem) {
        previewJob?.cancel()
        _state.update {
            it.copy(
                previewState = ComparePreviewState(
                    item = item,
                    sourceCoverFile = null,
                    destCoverFile = null,
                    isLoading = true,
                ),
            )
        }
        previewJob = scope.launch {
            tempDir.mkdirs()
            val srcCover = extractFirstPagePreview(context, item.sourceUri, item.sourceFileType, File(tempDir, "prev_src.jpg"))
            val dstCover = item.matchedDestUri?.let { dst ->
                extractFirstPagePreview(context, dst, LibraryFileType.CBZ, File(tempDir, "prev_dst.jpg"))
            }
            _state.update {
                it.copy(
                    previewState = ComparePreviewState(
                        item = item,
                        sourceCoverFile = srcCover,
                        destCoverFile = dstCover,
                        isLoading = false,
                        errorMessage = if (srcCover == null && dstCover == null) "ไม่สามารถแสดงตัวอย่างภาพได้" else null,
                    ),
                )
            }
        }
    }

    fun dismissPreview() {
        previewJob?.cancel()
        _state.update { it.copy(previewState = null) }
    }

    fun cleanupTemp() {
        tempDir.deleteRecursively()
    }

    private fun classificationRank(c: MatchClassification): Int = when (c) {
        MatchClassification.EXACT_MATCH -> 3
        MatchClassification.PROBABLE_MATCH -> 2
        MatchClassification.INSPECTION_REQUIRED -> 1
        MatchClassification.NO_MATCH -> 0
    }

    private suspend fun extractFirstPagePreview(
        context: Context,
        docUri: Uri,
        fileType: LibraryFileType,
        outFile: File,
    ): File? = withContext(Dispatchers.IO) {
        outFile.delete()
        try {
            if (fileType == LibraryFileType.PDF) {
                val tmpPdf = File(outFile.parentFile ?: tempDir, "prev_${System.nanoTime()}.pdf")
                var pfd: ParcelFileDescriptor? = null
                var renderer: PdfRenderer? = null
                try {
                    context.contentResolver.openInputStream(docUri)?.use { input ->
                        BufferedOutputStream(FileOutputStream(tmpPdf)).use { out ->
                            input.copyTo(out)
                        }
                    } ?: return@withContext null
                    pfd = ParcelFileDescriptor.open(tmpPdf, ParcelFileDescriptor.MODE_READ_ONLY)
                    renderer = PdfRenderer(pfd)
                    if (renderer.pageCount <= 0) return@withContext null
                    val page = renderer.openPage(0)
                    try {
                        val scale = (540f / page.width.coerceAtLeast(1)).coerceIn(0.25f, 2f)
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                        bmp.recycle()
                    } finally {
                        page.close()
                    }
                    return@withContext if (outFile.exists()) outFile else null
                } finally {
                    try { renderer?.close() } catch (_: Throwable) {}
                    try { pfd?.close() } catch (_: Throwable) {}
                    tmpPdf.delete()
                }
            } else {
                var bestName: String? = null
                var bestBytes: ByteArray? = null
                context.contentResolver.openInputStream(docUri)?.use { rawIn ->
                    ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                        while (true) {
                            val entry = zipIn.nextEntry ?: break
                            val name = entry.name
                            if (!ZipSafety.isSafeEntryPath(name) || entry.isDirectory) {
                                zipIn.closeEntry()
                                continue
                            }
                            if (name.equals("ComicInfo.xml", ignoreCase = true)) {
                                zipIn.closeEntry()
                                continue
                            }
                            val fileNameOnly = name.replace('\\', '/').substringAfterLast('/')
                            if (name.startsWith("__MACOSX/", ignoreCase = true) || fileNameOnly.startsWith("._")) {
                                zipIn.closeEntry()
                                continue
                            }
                            val isBetter = bestName == null || NaturalSortComparator.compare(name, bestName) < 0
                            if (isBetter) {
                                val baos = ByteArrayOutputStream()
                                val buf = ByteArray(16 * 1024)
                                var total = 0L
                                var valid = true
                                while (true) {
                                    val n = zipIn.read(buf)
                                    if (n <= 0) break
                                    total += n
                                    if (total > 20L * 1024L * 1024L) {
                                        valid = false
                                        break
                                    }
                                    baos.write(buf, 0, n)
                                }
                                if (valid) {
                                    val bytes = baos.toByteArray()
                                    if (ImageInspector.detectType(bytes).isValidImage) {
                                        bestName = name
                                        bestBytes = bytes
                                    }
                                }
                            }
                            zipIn.closeEntry()
                        }
                    }
                } ?: return@withContext null
                val raw = bestBytes ?: return@withContext null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
                var sample = 1
                while (bounds.outWidth / sample > 540 * 2) sample *= 2
                val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: return@withContext null
                FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                bmp.recycle()
                if (outFile.exists()) outFile else null
            }
        } catch (_: Throwable) {
            outFile.delete()
            null
        }
    }

    suspend fun walkSupportedDocsRecursively(
        context: Context,
        treeUriString: String,
        cbzOnly: Boolean,
    ): List<CompareSourceDoc> = withContext(Dispatchers.IO) {
        if (!SafLibrarySaver.hasReadTreePermission(context, treeUriString)) return@withContext emptyList()
        val rootTreeUri = Uri.parse(treeUriString)
        val rootDocId = SafLibrarySaver.directoryDocumentId(rootTreeUri)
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
                        val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            recurse(childId, rel)
                        } else {
                            val type = LibraryFileType.fromFileName(name) ?: continue
                            if (cbzOnly && type != LibraryFileType.CBZ) continue
                            val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                            val uri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, childId)
                            results.add(
                                CompareSourceDoc(
                                    documentUri = uri,
                                    fileName = name,
                                    relativePath = rel,
                                    fileType = type,
                                    sizeBytes = size,
                                ),
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
                // Skip unreadable subfolder defensively
            }
        }

        recurse(rootDocId, "")
        results.sortedWith(compareBy(NaturalSortComparator) { it.relativePath })
    }
}
