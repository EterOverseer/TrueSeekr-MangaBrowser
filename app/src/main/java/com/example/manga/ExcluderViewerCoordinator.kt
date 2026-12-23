package com.example.manga

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.R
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
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

enum class ExcluderStatusFilter {
    ALL,
    RECOVERABLE,
    FAILED,
    PARTIAL_RECOVERY,
    READY_FOR_REFIX,
}

enum class ExcluderItemStatus {
    RECOVERABLE,
    FAILED,
    PARTIAL_RECOVERY,
    READY_FOR_REFIX,
}

data class ExcluderFailureMetadata(
    val itemName: String = "",
    val timestamp: String = "",
    val reason: String = "",
    val recoveredReadableImages: Int = 0,
    val recoveryStatusRaw: String = "",
    val originalFileName: String = "",
    val originalSourceFolder: String = "",
    val originalRelativePath: String = "",
    val originalSourceUri: String = "",
    val fileTypeLabel: String = "",
    val rawText: String = "",
)

data class ExcluderBreadcrumb(
    val docUri: Uri,
    val displayName: String,
)

data class ExcluderEntryItem(
    val id: String,
    val docUri: Uri,
    val name: String,
    val isDirectory: Boolean,
    val mimeType: String,
    val extension: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val status: ExcluderItemStatus,
    val recoverableImageCount: Int,
    val childFileCount: Int,
    val failureMetadata: ExcluderFailureMetadata? = null,
) {
    val isImageFile: Boolean
        get() = !isDirectory && extension in EXCLUDER_IMAGE_EXTENSIONS

    val readableType: LibraryFileType?
        get() = if (isDirectory) null else LibraryFileType.fromFileName(name)

    val isTextFile: Boolean
        get() = !isDirectory && extension == "txt"
}

data class ExcluderImagePreviewState(
    val fileName: String,
    val imageFile: File,
    val sizeBytes: Long,
)

data class ExcluderViewerUiState(
    val isOpen: Boolean = false,
    val isLoading: Boolean = false,
    val isExcluderConfigured: Boolean = false,
    val excluderTreeUri: String = "",
    val excluderDisplayName: String = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME,
    val breadcrumbs: List<ExcluderBreadcrumb> = emptyList(),
    val allEntriesInFolder: List<ExcluderEntryItem> = emptyList(),
    val selectedFilter: ExcluderStatusFilter = ExcluderStatusFilter.ALL,
    val selectedItemForDetails: ExcluderEntryItem? = null,
    val pendingDeleteItem: ExcluderEntryItem? = null,
    val imagePreview: ExcluderImagePreviewState? = null,
    val isLoadingPreview: Boolean = false,
    val isDeleting: Boolean = false,
    val errorMessage: String? = null,
) {
    val filteredEntries: List<ExcluderEntryItem>
        get() = when (selectedFilter) {
            ExcluderStatusFilter.ALL -> allEntriesInFolder
            ExcluderStatusFilter.RECOVERABLE -> allEntriesInFolder.filter {
                it.status == ExcluderItemStatus.RECOVERABLE ||
                    it.status == ExcluderItemStatus.READY_FOR_REFIX
            }
            ExcluderStatusFilter.FAILED -> allEntriesInFolder.filter {
                it.status == ExcluderItemStatus.FAILED
            }
            ExcluderStatusFilter.PARTIAL_RECOVERY -> allEntriesInFolder.filter {
                it.status == ExcluderItemStatus.PARTIAL_RECOVERY
            }
            ExcluderStatusFilter.READY_FOR_REFIX -> allEntriesInFolder.filter {
                it.status == ExcluderItemStatus.READY_FOR_REFIX
            }
        }

    val canNavigateUp: Boolean
        get() = breadcrumbs.size > 1
}

private val EXCLUDER_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

fun parseFailureInfoTxt(raw: String): ExcluderFailureMetadata {
    var itemName = ""
    var timestamp = ""
    var reason = ""
    var recoveredCount = 0
    var recoveryStatusRaw = ""
    var originalFileName = ""
    var originalSourceFolder = ""
    var originalRelativePath = ""
    var originalSourceUri = ""
    var fileTypeLabel = ""

    raw.lineSequence().forEach { line ->
        val idx = line.indexOf(':')
        if (idx <= 0) return@forEach
        val key = line.substring(0, idx).trim().lowercase(Locale.US)
        val value = line.substring(idx + 1).trim()
        when (key) {
            "item" -> itemName = value
            "timestamp" -> timestamp = value
            "reason" -> reason = value
            "recoveredreadableimages" -> recoveredCount = value.toIntOrNull() ?: 0
            "recoverystatus" -> recoveryStatusRaw = value
            "originalfilename" -> originalFileName = value
            "originalsourcefolder" -> originalSourceFolder = value
            "originalrelativepath" -> originalRelativePath = value
            "originalsourceuri" -> originalSourceUri = value
            "filetype" -> fileTypeLabel = value
        }
    }

    return ExcluderFailureMetadata(
        itemName = itemName,
        timestamp = timestamp,
        reason = reason,
        recoveredReadableImages = recoveredCount,
        recoveryStatusRaw = recoveryStatusRaw,
        originalFileName = originalFileName,
        originalSourceFolder = originalSourceFolder,
        originalRelativePath = originalRelativePath,
        originalSourceUri = originalSourceUri,
        fileTypeLabel = fileTypeLabel,
        rawText = raw.trim(),
    )
}

fun classifyExcluderStatus(
    isDirectory: Boolean,
    extension: String,
    recoverableImageCount: Int,
    hasReadablePdfOrArchive: Boolean,
    metadata: ExcluderFailureMetadata?,
    isTopLevelFolder: Boolean = false,
): ExcluderItemStatus {
    val rawStatus = metadata?.recoveryStatusRaw?.uppercase(Locale.US).orEmpty()
    if (isDirectory) {
        return when {
            isTopLevelFolder && (recoverableImageCount > 0 || hasReadablePdfOrArchive) ->
                ExcluderItemStatus.READY_FOR_REFIX
            rawStatus == "PARTIAL_RECOVERY" || recoverableImageCount > 0 ->
                ExcluderItemStatus.PARTIAL_RECOVERY
            hasReadablePdfOrArchive -> ExcluderItemStatus.RECOVERABLE
            else -> ExcluderItemStatus.FAILED
        }
    }
    return when {
        extension in EXCLUDER_IMAGE_EXTENSIONS -> ExcluderItemStatus.RECOVERABLE
        extension == "cbz" || extension == "zip" || extension == "pdf" ->
            ExcluderItemStatus.RECOVERABLE
        rawStatus == "PARTIAL_RECOVERY" -> ExcluderItemStatus.PARTIAL_RECOVERY
        else -> ExcluderItemStatus.FAILED
    }
}

class ExcluderViewerCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val onNotify: (String) -> Unit,
    private val processCenter: com.example.process.GlobalProcessCenter? = null,
) {
    private val _state = MutableStateFlow(ExcluderViewerUiState())
    val state: StateFlow<ExcluderViewerUiState> = _state.asStateFlow()

    private val previewTempDir = File(context.cacheDir, "excluder_preview").apply { mkdirs() }
    private var scanJob: Job? = null
    private var previewJob: Job? = null

    fun openViewer() {
        _state.update {
            it.copy(
                isOpen = true,
                isLoading = true,
                errorMessage = null,
                selectedFilter = ExcluderStatusFilter.ALL,
                selectedItemForDetails = null,
                pendingDeleteItem = null,
                imagePreview = null,
            )
        }
        scanJob?.cancel()
        scanJob = scope.launch {
            val settings = repository.settings.first()
            val synced = LibraryDirectoryManager.initializeOrSync(
                config = settings.libraryDirectoriesConfig,
                legacyMangaLibraryUri = settings.mangaLibraryUri,
                legacyConverterOutputUri = settings.converterOutputUri,
                legacyExcluderMangaUri = settings.excluderMangaUri,
            )
            val excluderEntry = LibraryDirectoryManager.systemEntry(
                synced,
                DefaultDirectoryKind.EXCLUDER_MANGA,
            )
            val excluderUri = excluderEntry?.treeUri?.trim().orEmpty()
                .ifBlank { settings.excluderMangaUri.trim() }
            val displayName = excluderEntry?.displayName?.ifBlank {
                LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME
            } ?: LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME

            if (excluderUri.isBlank() || !SafLibrarySaver.hasReadTreePermission(context, excluderUri)) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        isExcluderConfigured = false,
                        excluderTreeUri = excluderUri,
                        excluderDisplayName = displayName,
                        breadcrumbs = emptyList(),
                        allEntriesInFolder = emptyList(),
                        errorMessage = context.getString(R.string.excluder_viewer_not_configured),
                    )
                }
                return@launch
            }

            val rootTreeUri = Uri.parse(excluderUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(
                rootTreeUri,
                SafLibrarySaver.directoryDocumentId(rootTreeUri),
            )
            val rootCrumb = ExcluderBreadcrumb(rootDocUri, displayName)
            _state.update {
                it.copy(
                    isExcluderConfigured = true,
                    excluderTreeUri = excluderUri,
                    excluderDisplayName = displayName,
                    breadcrumbs = listOf(rootCrumb),
                )
            }
            val scanPcJob = processCenter?.startJobOrNull(
                com.example.process.JobSubmissionRequest(
                    type = com.example.process.ProcessJobType.SCAN,
                    displayName = "Scan $displayName",
                    sourceLocation = excluderUri,
                    dedupeKey = "excluder_scan",
                    resourceKeys = setOf(excluderUri),
                    lockMode = com.example.process.JobLockMode.READ,
                    priority = com.example.process.JobPriority.LOW,
                    onCancelRequested = { scanJob?.cancel() },
                ),
            )
            try {
                loadFolder(rootTreeUri, rootDocUri, isRootLevel = true)
                scanPcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.COMPLETED,
                        completedItems = _state.value.allEntriesInFolder.size,
                        totalItems = _state.value.allEntriesInFolder.size,
                        summaryMessage = "Scanned $displayName (${_state.value.allEntriesInFolder.size} items)",
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                scanPcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        summaryMessage = "Excluder scan cancelled",
                    )
                }
                throw e
            }
        }
    }

    fun closeViewer() {
        scanJob?.cancel()
        previewJob?.cancel()
        cleanupTemp()
        _state.update {
            it.copy(
                isOpen = false,
                selectedItemForDetails = null,
                pendingDeleteItem = null,
                imagePreview = null,
                isLoading = false,
                isLoadingPreview = false,
            )
        }
    }

    fun refreshCurrentFolder() {
        val current = _state.value
        if (current.excluderTreeUri.isBlank() || !current.isExcluderConfigured) {
            openViewer()
            return
        }
        val crumbs = current.breadcrumbs
        if (crumbs.isEmpty()) {
            openViewer()
            return
        }
        val target = crumbs.last()
        val rootTreeUri = Uri.parse(current.excluderTreeUri)
        scanJob?.cancel()
        scanJob = scope.launch {
            loadFolder(rootTreeUri, target.docUri, isRootLevel = crumbs.size == 1)
        }
    }

    fun openSubfolder(item: ExcluderEntryItem) {
        if (!item.isDirectory) return
        val current = _state.value
        if (current.excluderTreeUri.isBlank()) return
        val rootTreeUri = Uri.parse(current.excluderTreeUri)
        val nextCrumbs = current.breadcrumbs + ExcluderBreadcrumb(item.docUri, item.name)
        _state.update {
            it.copy(
                breadcrumbs = nextCrumbs,
                selectedItemForDetails = null,
                imagePreview = null,
            )
        }
        scanJob?.cancel()
        scanJob = scope.launch {
            loadFolder(rootTreeUri, item.docUri, isRootLevel = false)
        }
    }

    fun navigateToBreadcrumb(index: Int) {
        val current = _state.value
        if (current.excluderTreeUri.isBlank() || index !in current.breadcrumbs.indices) return
        if (index == current.breadcrumbs.lastIndex) return
        val nextCrumbs = current.breadcrumbs.take(index + 1)
        val rootTreeUri = Uri.parse(current.excluderTreeUri)
        _state.update {
            it.copy(
                breadcrumbs = nextCrumbs,
                selectedItemForDetails = null,
                imagePreview = null,
            )
        }
        scanJob?.cancel()
        scanJob = scope.launch {
            loadFolder(rootTreeUri, nextCrumbs.last().docUri, isRootLevel = nextCrumbs.size == 1)
        }
    }

    fun navigateBackOrClose(): Boolean {
        val current = _state.value
        if (current.imagePreview != null) {
            dismissImagePreview()
            return true
        }
        if (current.pendingDeleteItem != null) {
            dismissDeleteConfirm()
            return true
        }
        if (current.selectedItemForDetails != null) {
            dismissItemDetails()
            return true
        }
        if (current.breadcrumbs.size > 1) {
            navigateToBreadcrumb(current.breadcrumbs.lastIndex - 1)
            return true
        }
        closeViewer()
        return false
    }

    fun setFilter(filter: ExcluderStatusFilter) {
        _state.update { it.copy(selectedFilter = filter) }
    }

    fun showItemDetails(item: ExcluderEntryItem) {
        _state.update { it.copy(selectedItemForDetails = item) }
    }

    fun dismissItemDetails() {
        _state.update { it.copy(selectedItemForDetails = null) }
    }

    fun requestDeleteItem(item: ExcluderEntryItem) {
        _state.update { it.copy(pendingDeleteItem = item) }
    }

    fun dismissDeleteConfirm() {
        _state.update { it.copy(pendingDeleteItem = null) }
    }

    fun confirmDeletePendingItem() {
        val current = _state.value
        val target = current.pendingDeleteItem ?: return
        val treeUriStr = current.excluderTreeUri
        if (treeUriStr.isBlank()) {
            dismissDeleteConfirm()
            return
        }
        _state.update { it.copy(isDeleting = true) }
        scope.launch {
            val rootTreeUri = Uri.parse(treeUriStr)
            val deleted = if (target.isDirectory) {
                SafLibrarySaver.deleteSafFolderRecursively(context, rootTreeUri, target.docUri)
            } else {
                SafLibrarySaver.deleteSafDocument(context, target.docUri)
            }
            _state.update {
                it.copy(
                    isDeleting = false,
                    pendingDeleteItem = null,
                    selectedItemForDetails = if (it.selectedItemForDetails?.id == target.id) null else it.selectedItemForDetails,
                )
            }
            if (deleted) {
                onNotify(context.getString(R.string.excluder_viewer_deleted_toast, target.name))
                refreshCurrentFolder()
            } else {
                onNotify(context.getString(R.string.excluder_viewer_delete_failed, target.name))
            }
        }
    }

    fun previewImageFile(item: ExcluderEntryItem) {
        if (!item.isImageFile) return
        previewJob?.cancel()
        _state.update { it.copy(isLoadingPreview = true, errorMessage = null) }
        previewJob = scope.launch {
            val cached = withContext(Dispatchers.IO) {
                cleanupTemp()
                previewTempDir.mkdirs()
                val safeExt = item.extension.ifBlank { "jpg" }
                val outFile = File(previewTempDir, "preview_${System.currentTimeMillis()}.$safeExt")
                try {
                    val copied = context.contentResolver.openInputStream(item.docUri)?.use { input ->
                        BufferedOutputStream(FileOutputStream(outFile)).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val r = input.read(buf)
                                if (r <= 0) break
                                output.write(buf, 0, r)
                            }
                            output.flush()
                        }
                        true
                    } ?: false
                    if (copied && outFile.exists() && outFile.length() > 0L) outFile else {
                        outFile.delete()
                        null
                    }
                } catch (_: Throwable) {
                    outFile.delete()
                    null
                }
            }
            if (cached != null) {
                _state.update {
                    it.copy(
                        isLoadingPreview = false,
                        imagePreview = ExcluderImagePreviewState(
                            fileName = item.name,
                            imageFile = cached,
                            sizeBytes = item.sizeBytes,
                        ),
                    )
                }
            } else {
                _state.update { it.copy(isLoadingPreview = false) }
                onNotify(context.getString(R.string.excluder_viewer_preview_failed, item.name))
            }
        }
    }

    fun dismissImagePreview() {
        previewJob?.cancel()
        val prevFile = _state.value.imagePreview?.imageFile
        _state.update { it.copy(imagePreview = null, isLoadingPreview = false) }
        if (prevFile != null) {
            scope.launch(Dispatchers.IO) {
                prevFile.delete()
            }
        }
    }

    fun buildChapterItemForReader(item: ExcluderEntryItem): CbzChapterItem? {
        val fileType = item.readableType ?: return null
        val treeUri = _state.value.excluderTreeUri
        val folderName = _state.value.breadcrumbs.lastOrNull()?.displayName
            ?: LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME
        return CbzChapterItem(
            documentUri = item.docUri,
            sourceTreeUri = treeUri,
            seriesFolder = folderName,
            fileName = item.name,
            chapterKey = "excluder::${item.docUri}",
            sizeBytes = item.sizeBytes,
            lastModifiedMs = item.lastModifiedMs,
            coverCacheFile = null,
            comicInfo = null,
            pageCount = 0,
            fileType = fileType,
            fileStatus = if (fileType == LibraryFileType.CBZ) {
                LibraryFileStatus.NEEDS_VALIDATION
            } else {
                LibraryFileStatus.AWAITING_CONVERSION
            },
        )
    }

    fun cleanupTemp() {
        try {
            previewTempDir.listFiles()?.forEach { it.delete() }
        } catch (_: Throwable) {
        }
    }

    private suspend fun loadFolder(
        rootTreeUri: Uri,
        folderDocUri: Uri,
        isRootLevel: Boolean,
    ) {
        _state.update { it.copy(isLoading = true, errorMessage = null) }
        val result = withContext(Dispatchers.IO) {
            try {
                val entries = listExcluderFolderChildren(
                    context = context,
                    rootTreeUri = rootTreeUri,
                    folderDocUri = folderDocUri,
                    isRootLevel = isRootLevel,
                )
                entries to null
            } catch (e: Throwable) {
                emptyList<ExcluderEntryItem>() to (e.message ?: context.getString(R.string.library_directory_inaccessible))
            }
        }
        _state.update {
            it.copy(
                isLoading = false,
                allEntriesInFolder = result.first,
                errorMessage = result.second,
            )
        }
    }

    private fun listExcluderFolderChildren(
        context: Context,
        rootTreeUri: Uri,
        folderDocUri: Uri,
        isRootLevel: Boolean,
    ): List<ExcluderEntryItem> {
        val parentDocId = DocumentsContract.getDocumentId(folderDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val rawChildren = mutableListOf<RawChild>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (cursor.moveToNext()) {
                if (idIdx < 0 || nameIdx < 0) continue
                val docId = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: continue
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                val lastMod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                val uri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId)
                rawChildren.add(RawChild(docId, uri, name, mime, size, lastMod))
            }
        }

        // Check if current folder itself contains a failure_info.txt for child file context
        val siblingFailureInfo = rawChildren
            .firstOrNull {
                it.mime != DocumentsContract.Document.MIME_TYPE_DIR &&
                    it.name.equals("failure_info.txt", ignoreCase = true)
            }
            ?.let { readFailureInfoSafely(context, it.uri) }

        val items = rawChildren.map { child ->
            val isDir = child.mime == DocumentsContract.Document.MIME_TYPE_DIR
            val ext = if (isDir) "" else child.name.substringAfterLast('.', "").lowercase(Locale.US)
            if (isDir) {
                val stats = inspectSubfolderRecursively(context, rootTreeUri, child.uri)
                val status = classifyExcluderStatus(
                    isDirectory = true,
                    extension = "",
                    recoverableImageCount = maxOf(
                        stats.imageCount,
                        stats.failureInfo?.recoveredReadableImages ?: 0,
                    ),
                    hasReadablePdfOrArchive = stats.hasPdfOrArchive,
                    metadata = stats.failureInfo,
                    isTopLevelFolder = isRootLevel,
                )
                ExcluderEntryItem(
                    id = child.uri.toString(),
                    docUri = child.uri,
                    name = child.name,
                    isDirectory = true,
                    mimeType = child.mime,
                    extension = "",
                    sizeBytes = stats.totalBytes,
                    lastModifiedMs = child.lastMod,
                    status = status,
                    recoverableImageCount = maxOf(
                        stats.imageCount,
                        stats.failureInfo?.recoveredReadableImages ?: 0,
                    ),
                    childFileCount = stats.fileCount,
                    failureMetadata = stats.failureInfo,
                )
            } else {
                val isFailureTxt = child.name.equals("failure_info.txt", ignoreCase = true)
                val meta = if (isFailureTxt) {
                    readFailureInfoSafely(context, child.uri)
                } else {
                    siblingFailureInfo
                }
                val isReadableArchive = ext == "cbz" || ext == "zip" || ext == "pdf"
                val status = classifyExcluderStatus(
                    isDirectory = false,
                    extension = ext,
                    recoverableImageCount = if (ext in EXCLUDER_IMAGE_EXTENSIONS) 1 else 0,
                    hasReadablePdfOrArchive = isReadableArchive,
                    metadata = meta,
                )
                ExcluderEntryItem(
                    id = child.uri.toString(),
                    docUri = child.uri,
                    name = child.name,
                    isDirectory = false,
                    mimeType = child.mime,
                    extension = ext,
                    sizeBytes = child.size,
                    lastModifiedMs = child.lastMod,
                    status = status,
                    recoverableImageCount = if (ext in EXCLUDER_IMAGE_EXTENSIONS) 1 else 0,
                    childFileCount = 0,
                    failureMetadata = meta,
                )
            }
        }

        return items.sortedWith(
            compareByDescending<ExcluderEntryItem> { it.isDirectory }
                .thenBy { it.name.lowercase(Locale.US) },
        )
    }

    private fun inspectSubfolderRecursively(
        context: Context,
        rootTreeUri: Uri,
        dirDocUri: Uri,
        depth: Int = 0,
    ): FolderStats {
        if (depth > 6) return FolderStats()
        var imageCount = 0
        var fileCount = 0
        var totalBytes = 0L
        var hasPdfOrArchive = false
        var failureInfo: ExcluderFailureMetadata? = null

        val parentDocId = DocumentsContract.getDocumentId(dirDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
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
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val sub = inspectSubfolderRecursively(context, rootTreeUri, childUri, depth + 1)
                        imageCount += sub.imageCount
                        fileCount += sub.fileCount
                        totalBytes += sub.totalBytes
                        hasPdfOrArchive = hasPdfOrArchive || sub.hasPdfOrArchive
                        if (failureInfo == null) failureInfo = sub.failureInfo
                    } else {
                        fileCount++
                        totalBytes += size.coerceAtLeast(0L)
                        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                        if (ext in EXCLUDER_IMAGE_EXTENSIONS) imageCount++
                        if (ext == "cbz" || ext == "zip" || ext == "pdf") hasPdfOrArchive = true
                        if (failureInfo == null && name.equals("failure_info.txt", ignoreCase = true)) {
                            failureInfo = readFailureInfoSafely(context, childUri)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return FolderStats(
            imageCount = imageCount,
            fileCount = fileCount,
            totalBytes = totalBytes,
            hasPdfOrArchive = hasPdfOrArchive,
            failureInfo = failureInfo,
        )
    }

    private fun readFailureInfoSafely(context: Context, docUri: Uri): ExcluderFailureMetadata? {
        return try {
            context.contentResolver.openInputStream(docUri)?.use { input ->
                val bytes = input.readBytes()
                val text = String(bytes.take(32 * 1024).toByteArray(), StandardCharsets.UTF_8)
                parseFailureInfoTxt(text)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private data class RawChild(
        val docId: String,
        val uri: Uri,
        val name: String,
        val mime: String,
        val size: Long,
        val lastMod: Long,
    )

    private data class FolderStats(
        val imageCount: Int = 0,
        val fileCount: Int = 0,
        val totalBytes: Long = 0L,
        val hasPdfOrArchive: Boolean = false,
        val failureInfo: ExcluderFailureMetadata? = null,
    )
}
