package com.example.manga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import com.example.R
import com.example.data.repository.BrowserRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

enum class QuickConverterStage {
    SCANNING_SOURCE,
    PREVIEW,
    CONVERTING,
    REPORT,
}

data class QuickConverterPreviewItem(
    val id: String,
    val documentUri: Uri,
    val zipFileName: String,
    val relativeSourcePath: String,
    val sizeBytes: Long,
    val seriesName: String,
    val chapterNumber: String?,
    val paddedNumber: String?,
    val titleFromTrailingText: String? = null,
    val coverCacheFile: File?,
    val selected: Boolean = true,
    val scanWarning: String? = null,
) {
    val isChapter: Boolean
        get() = chapterNumber != null
}

data class QuickConverterConvertedEntry(
    val sourcePath: String,
    val outputPath: String,
    val pageCount: Int,
    val sizeBytes: Long,
)

data class QuickConverterOutcomeEntry(
    val sourcePath: String,
    val targetPath: String,
    val reason: String,
)

data class QuickConverterUiState(
    val isSheetOpen: Boolean = false,
    val stage: QuickConverterStage = QuickConverterStage.SCANNING_SOURCE,
    val sourceFolderDisplay: String = "",
    val outputFolderDisplay: String = "",
    val scanVisitedCount: Int = 0,
    val previewItems: List<QuickConverterPreviewItem> = emptyList(),
    val currentFileLabel: String = "",
    val processedCount: Int = 0,
    val totalSelectedCount: Int = 0,
    val convertedEntries: List<QuickConverterConvertedEntry> = emptyList(),
    val skippedEntries: List<QuickConverterOutcomeEntry> = emptyList(),
    val failedEntries: List<QuickConverterOutcomeEntry> = emptyList(),
    val wasCancelled: Boolean = false,
    val scanError: String? = null,
) {
    val isJobActiveInBackground: Boolean
        get() = stage == QuickConverterStage.CONVERTING

    val selectedCount: Int
        get() = previewItems.count { it.selected }
}

class QuickConverterCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val onNotify: (String) -> Unit,
    private val onRequestOutputFolderPicker: () -> Unit,
    private val onBatchCompleted: () -> Unit,
) {
    private val _state = MutableStateFlow(QuickConverterUiState())
    val state: StateFlow<QuickConverterUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var convertJob: Job? = null
    private var cancelRequested = false
    private var pendingConvertAfterOutputPick = false
    private var explicitOutputTreeUri: String = ""

    fun reopenSheet() {
        _state.update { it.copy(isSheetOpen = true) }
    }

    fun closeOrMinimizeSheet() {
        val current = _state.value
        if (current.isJobActiveInBackground) {
            _state.update { it.copy(isSheetOpen = false) }
        } else {
            scanJob?.cancel()
            cleanupCoverCache()
            _state.update {
                QuickConverterUiState(isSheetOpen = false)
            }
        }
    }

    fun startFromSourceTree(sourceTreeUri: Uri, preferredOutputTreeUri: String = "") {
        val current = _state.value
        if (current.isJobActiveInBackground) {
            reopenSheet()
            return
        }

        SafLibrarySaver.persistReadTreePermission(context, sourceTreeUri)
        scanJob?.cancel()
        cleanupCoverCache()
        pendingConvertAfterOutputPick = false
        explicitOutputTreeUri = preferredOutputTreeUri.trim()

        val sourceDisplay = SafLibrarySaver.formatTreeDisplayName(context, sourceTreeUri.toString())

        _state.value = QuickConverterUiState(
            isSheetOpen = true,
            stage = QuickConverterStage.SCANNING_SOURCE,
            sourceFolderDisplay = sourceDisplay,
        )

        scanJob = scope.launch {
            val settings = repository.settings.first()
            val effectiveOutputUri = explicitOutputTreeUri.ifBlank {
                settings.converterOutputUri.ifBlank { settings.mangaLibraryUri }
            }
            val outputDisplay = SafLibrarySaver.formatTreeDisplayName(context, effectiveOutputUri)
            val coverDir = File(context.cacheDir, "quick_converter_covers").apply { mkdirs() }
            try {
                val items = scanAllZipsRecursively(
                    rootTreeUri = sourceTreeUri,
                    outputTreeUriString = effectiveOutputUri,
                    coverCacheDir = coverDir,
                    onZipVisited = { count, label ->
                        _state.update {
                            it.copy(
                                scanVisitedCount = count,
                                currentFileLabel = label,
                                outputFolderDisplay = outputDisplay,
                            )
                        }
                    },
                )
                _state.update {
                    it.copy(
                        stage = QuickConverterStage.PREVIEW,
                        outputFolderDisplay = outputDisplay,
                        previewItems = items,
                        currentFileLabel = "",
                        scanError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        stage = QuickConverterStage.PREVIEW,
                        outputFolderDisplay = outputDisplay,
                        previewItems = emptyList(),
                        scanError = e.message ?: "Scan error",
                    )
                }
            }
        }
    }

    fun toggleItemSelected(id: String) {
        _state.update { cur ->
            cur.copy(
                previewItems = cur.previewItems.map { item ->
                    if (item.id == id) item.copy(selected = !item.selected) else item
                },
            )
        }
    }

    fun setAllSelected(selectAll: Boolean) {
        _state.update { cur ->
            cur.copy(
                previewItems = cur.previewItems.map { it.copy(selected = selectAll) },
            )
        }
    }

    fun setExplicitOutputTreeUri(uriString: String) {
        explicitOutputTreeUri = uriString.trim()
        refreshOutputFolderDisplay()
    }

    fun refreshOutputFolderDisplay() {
        scope.launch {
            val outputDisplay = if (explicitOutputTreeUri.isNotBlank()) {
                SafLibrarySaver.formatTreeDisplayName(context, explicitOutputTreeUri)
            } else {
                resolveOutputFolderDisplay()
            }
            _state.update { it.copy(outputFolderDisplay = outputDisplay) }
            if (pendingConvertAfterOutputPick) {
                pendingConvertAfterOutputPick = false
                startConversion()
            }
        }
    }

    fun onOutputFolderPickCancelled() {
        pendingConvertAfterOutputPick = false
    }

    fun startConversion() {
        val current = _state.value
        if (current.isJobActiveInBackground) return
        val selected = current.previewItems.filter { it.selected }
        if (selected.isEmpty()) return

        scope.launch {
            val settings = repository.settings.first()
            val outputTreeUri = explicitOutputTreeUri.ifBlank {
                settings.converterOutputUri.ifBlank { settings.mangaLibraryUri }
            }
            if (!SafLibrarySaver.hasValidTreePermission(context, outputTreeUri)) {
                pendingConvertAfterOutputPick = true
                onRequestOutputFolderPicker()
                return@launch
            }

            launchBatchConversion(selected, outputTreeUri)
        }
    }

    fun cancelConversion() {
        cancelRequested = true
    }

    private fun launchBatchConversion(
        selectedItems: List<QuickConverterPreviewItem>,
        outputTreeUriString: String,
    ) {
        convertJob?.cancel()
        cancelRequested = false

        _state.update {
            it.copy(
                stage = QuickConverterStage.CONVERTING,
                currentFileLabel = selectedItems.firstOrNull()?.relativeSourcePath.orEmpty(),
                processedCount = 0,
                totalSelectedCount = selectedItems.size,
                convertedEntries = emptyList(),
                skippedEntries = emptyList(),
                failedEntries = emptyList(),
                wasCancelled = false,
            )
        }

        convertJob = scope.launch {
            val jobRootDir = File(
                context.cacheDir,
                "quick_converter_work/${System.currentTimeMillis()}",
            ).apply { mkdirs() }

            val converted = mutableListOf<QuickConverterConvertedEntry>()
            val skipped = mutableListOf<QuickConverterOutcomeEntry>()
            val failed = mutableListOf<QuickConverterOutcomeEntry>()
            val handledSeriesChapterKeys = HashSet<String>()

            try {
                for ((index, item) in selectedItems.withIndex()) {
                    if (cancelRequested) {
                        _state.update { it.copy(wasCancelled = true) }
                        break
                    }
                    coroutineContext.ensureActive()

                    _state.update {
                        it.copy(
                            processedCount = index,
                            currentFileLabel = item.relativeSourcePath,
                        )
                    }

                    val targetFileName = MangaMetadataUtils.buildOptionalChapterFileName(
                        series = item.seriesName,
                        number = item.chapterNumber,
                    )
                    val cleanSeries = MangaMetadataUtils.sanitizeFilename(item.seriesName, fallback = "Manga")
                    val proposedRelativePath = "$cleanSeries/$targetFileName"
                    val batchChapterKey =
                        "${MangaMetadataUtils.normalizeSeriesKey(item.seriesName)}|${item.paddedNumber.orEmpty()}"

                    val itemWorkDir = File(jobRootDir, "item_$index")
                    try {
                        if (batchChapterKey in handledSeriesChapterKeys) {
                            skipped.add(
                                QuickConverterOutcomeEntry(
                                    sourcePath = item.relativeSourcePath,
                                    targetPath = proposedRelativePath,
                                    reason = context.getString(R.string.quick_converter_reason_duplicate_in_batch),
                                ),
                            )
                            continue
                        }

                        val existing = SafLibrarySaver.findExistingTargetRelativePath(
                            context = context,
                            outputTreeUriString = outputTreeUriString,
                            seriesName = item.seriesName,
                            chapterNumber = item.chapterNumber,
                        )
                        if (existing != null) {
                            handledSeriesChapterKeys.add(batchChapterKey)
                            skipped.add(
                                QuickConverterOutcomeEntry(
                                    sourcePath = item.relativeSourcePath,
                                    targetPath = existing,
                                    reason = context.getString(R.string.quick_converter_reason_exists),
                                ),
                            )
                        } else {
                            val extractDir = File(itemWorkDir, "extract")
                            val extractedImages = withContext(Dispatchers.IO) {
                                context.contentResolver.openInputStream(item.documentUri)?.use { stream ->
                                    ZipSafety.extractValidatedImagesFromZip(stream, extractDir)
                                } ?: throw IllegalStateException("Cannot open source ZIP")
                            }

                            if (extractedImages.isEmpty()) {
                                failed.add(
                                    QuickConverterOutcomeEntry(
                                        sourcePath = item.relativeSourcePath,
                                        targetPath = proposedRelativePath,
                                        reason = context.getString(R.string.zip_import_no_images),
                                    ),
                                )
                            } else {
                                val pages = extractedImages.map { img ->
                                    CbzPageInput(
                                        file = img.file,
                                        extension = img.type.extension,
                                        sha256 = img.sha256,
                                    )
                                }
                                val meta = ComicInfoMetadata(
                                    series = item.seriesName,
                                    number = item.paddedNumber.orEmpty(),
                                    title = item.titleFromTrailingText.orEmpty(),
                                    pageCount = pages.size,
                                )
                                val tempCbz = File(itemWorkDir, "temp.cbz")
                                val built = withContext(Dispatchers.IO) {
                                    CbzBuilder.buildAndVerify(
                                        pages = pages,
                                        metadata = meta,
                                        tempFile = tempCbz,
                                        minimalQuickConverterXml = true,
                                    )
                                }

                                val saveResult = SafLibrarySaver.saveTempCbzNoOverwrite(
                                    context = context,
                                    tempCbzFile = built.tempFile,
                                    outputTreeUriString = outputTreeUriString,
                                    seriesName = item.seriesName,
                                    chapterNumber = item.chapterNumber,
                                    expectedPageCount = pages.size,
                                )

                                when (saveResult) {
                                    is SafSaveResult.Success -> {
                                        handledSeriesChapterKeys.add(batchChapterKey)
                                        CbzLibraryScanner.invalidateChapterCache(context, saveResult.documentUri)
                                        converted.add(
                                            QuickConverterConvertedEntry(
                                                sourcePath = item.relativeSourcePath,
                                                outputPath = saveResult.displayName,
                                                pageCount = pages.size,
                                                sizeBytes = saveResult.verifiedSizeBytes,
                                            ),
                                        )
                                    }

                                    is SafSaveResult.AlreadyExists -> {
                                        handledSeriesChapterKeys.add(batchChapterKey)
                                        skipped.add(
                                            QuickConverterOutcomeEntry(
                                                sourcePath = item.relativeSourcePath,
                                                targetPath = saveResult.relativePath,
                                                reason = context.getString(R.string.quick_converter_reason_exists),
                                            ),
                                        )
                                    }

                                    SafSaveResult.MissingPermission -> {
                                        failed.add(
                                            QuickConverterOutcomeEntry(
                                                sourcePath = item.relativeSourcePath,
                                                targetPath = proposedRelativePath,
                                                reason = context.getString(R.string.quick_converter_reason_permission),
                                            ),
                                        )
                                    }

                                    is SafSaveResult.Conflict -> {
                                        skipped.add(
                                            QuickConverterOutcomeEntry(
                                                sourcePath = item.relativeSourcePath,
                                                targetPath = proposedRelativePath,
                                                reason = context.getString(R.string.quick_converter_reason_exists),
                                            ),
                                        )
                                    }

                                    is SafSaveResult.Error -> {
                                        failed.add(
                                            QuickConverterOutcomeEntry(
                                                sourcePath = item.relativeSourcePath,
                                                targetPath = proposedRelativePath,
                                                reason = saveResult.reason,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    } catch (unsafe: UnsafeZipPathException) {
                        failed.add(
                            QuickConverterOutcomeEntry(
                                sourcePath = item.relativeSourcePath,
                                targetPath = proposedRelativePath,
                                reason = context.getString(
                                    R.string.zip_import_unsafe_path,
                                    unsafe.entryPath,
                                ),
                            ),
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed.add(
                            QuickConverterOutcomeEntry(
                                sourcePath = item.relativeSourcePath,
                                targetPath = proposedRelativePath,
                                reason = e.message ?: "Error",
                            ),
                        )
                    } finally {
                        itemWorkDir.deleteRecursively()
                    }

                    _state.update {
                        it.copy(
                            processedCount = index + 1,
                            convertedEntries = converted.toList(),
                            skippedEntries = skipped.toList(),
                            failedEntries = failed.toList(),
                        )
                    }
                }
            } finally {
                jobRootDir.deleteRecursively()
            }

            _state.update {
                it.copy(
                    stage = QuickConverterStage.REPORT,
                    currentFileLabel = "",
                    convertedEntries = converted.toList(),
                    skippedEntries = skipped.toList(),
                    failedEntries = failed.toList(),
                    wasCancelled = cancelRequested,
                )
            }

            onBatchCompleted()
            onNotify(
                context.getString(
                    R.string.quick_converter_summary_toast,
                    converted.size,
                    skipped.size,
                    failed.size,
                ),
            )
        }
    }

    private suspend fun resolveOutputFolderDisplay(): String {
        val settings = repository.settings.first()
        val effectiveUri = settings.converterOutputUri.ifBlank { settings.mangaLibraryUri }
        return SafLibrarySaver.formatTreeDisplayName(context, effectiveUri)
    }

    private data class ZipWalkEntry(
        val uri: Uri,
        val displayName: String,
        val relativePath: String,
        val sizeBytes: Long,
    )

    private suspend fun scanAllZipsRecursively(
        rootTreeUri: Uri,
        outputTreeUriString: String,
        coverCacheDir: File,
        onZipVisited: (Int, String) -> Unit,
    ): List<QuickConverterPreviewItem> = withContext(Dispatchers.IO) {
        val rootDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
        val visitedDocIds = HashSet<String>()
        val foundZips = mutableListOf<ZipWalkEntry>()

        fun walkFolder(folderDocId: String, relativePrefix: String) {
            if (!visitedDocIds.add(folderDocId)) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, folderDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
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
                    val rel = if (relativePrefix.isEmpty()) name else "$relativePrefix/$name"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walkFolder(docId, rel)
                    } else if (name.lowercase(Locale.US).endsWith(".zip")) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId)
                        foundZips.add(
                            ZipWalkEntry(
                                uri = docUri,
                                displayName = name,
                                relativePath = rel,
                                sizeBytes = size,
                            ),
                        )
                    }
                }
            }
        }

        walkFolder(rootDocId, "")

        val rootFolderFallback = SafLibrarySaver.formatTreeDisplayName(context, rootTreeUri.toString())
            .substringAfterLast('/')
            .substringAfterLast(':')
            .trim()

        val sortedZips = foundZips.sortedWith(compareBy(NaturalSortComparator) { it.relativePath })
        val canonicalSeriesByKey = HashMap<String, String>()
        val items = mutableListOf<QuickConverterPreviewItem>()

        sortedZips.forEachIndexed { idx, zipEntry ->
            coroutineContext.ensureActive()
            onZipVisited(idx + 1, zipEntry.relativePath)

            val parentFolderName = if ('/' in zipEntry.relativePath) {
                zipEntry.relativePath.substringBeforeLast('/').substringAfterLast('/').trim()
            } else {
                rootFolderFallback
            }

            val parsed = MangaMetadataUtils.parseQuickConverterZipName(
                fileName = zipEntry.displayName,
                parentFolderName = parentFolderName,
            )
            val seriesKey = MangaMetadataUtils.normalizeSeriesKey(parsed.seriesName)
            val canonicalSeries = canonicalSeriesByKey.getOrPut(seriesKey) {
                SafLibrarySaver.findExistingSubfolderDisplayName(
                    context = context,
                    outputTreeUriString = outputTreeUriString,
                    seriesName = parsed.seriesName,
                ) ?: parsed.seriesName
            }

            var coverFile: File? = null
            var warning: String? = null

            try {
                val extractedCover = extractFirstImageCover(
                    docUri = zipEntry.uri,
                    coverCacheDir = coverCacheDir,
                )
                if (extractedCover == null) {
                    warning = context.getString(R.string.zip_import_no_images)
                } else {
                    coverFile = extractedCover
                }
            } catch (unsafe: UnsafeZipPathException) {
                warning = context.getString(R.string.zip_import_unsafe_path, unsafe.entryPath)
            } catch (e: Exception) {
                warning = e.message ?: "ZIP error"
            }

            items.add(
                QuickConverterPreviewItem(
                    id = UUID.randomUUID().toString(),
                    documentUri = zipEntry.uri,
                    zipFileName = zipEntry.displayName,
                    relativeSourcePath = zipEntry.relativePath,
                    sizeBytes = zipEntry.sizeBytes,
                    seriesName = canonicalSeries,
                    chapterNumber = parsed.chapterNumber,
                    paddedNumber = parsed.paddedNumber,
                    titleFromTrailingText = parsed.titleFromTrailingText,
                    coverCacheFile = coverFile,
                    selected = warning == null,
                    scanWarning = warning,
                ),
            )
        }

        items.sortedWith(
            compareBy<QuickConverterPreviewItem, String>(NaturalSortComparator) { it.seriesName }
                .thenComparator { a, b ->
                    MangaMetadataUtils.compareChapterNumbers(a.chapterNumber, b.chapterNumber)
                }
                .thenBy(NaturalSortComparator) { it.relativeSourcePath },
        )
    }

    private fun extractFirstImageCover(
        docUri: Uri,
        coverCacheDir: File,
    ): File? {
        var firstImageEntryName: String? = null
        var firstImageBytes: ByteArray? = null

        context.contentResolver.openInputStream(docUri)?.use { rawIn ->
            ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                while (true) {
                    val entry = zipIn.nextEntry ?: break
                    val name = entry.name
                    if (!ZipSafety.isSafeEntryPath(name)) {
                        throw UnsafeZipPathException(name)
                    }
                    if (entry.isDirectory) {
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

                    val header = ByteArray(128)
                    val headerRead = readUpTo(zipIn, header)
                    val type = if (headerRead > 0) {
                        ImageInspector.detectType(header.copyOf(headerRead))
                    } else {
                        DetectedImageType.OTHER
                    }

                    if (type.isValidImage) {
                        val isBetterCover = firstImageEntryName == null ||
                            NaturalSortComparator.compare(name, firstImageEntryName) < 0
                        if (isBetterCover) {
                            val baos = ByteArrayOutputStream()
                            baos.write(header, 0, headerRead)
                            val buf = ByteArray(16 * 1024)
                            var total = headerRead.toLong()
                            var overflow = false
                            while (true) {
                                val n = zipIn.read(buf)
                                if (n <= 0) break
                                total += n
                                if (total > 20L * 1024L * 1024L) {
                                    overflow = true
                                    break
                                }
                                baos.write(buf, 0, n)
                            }
                            if (!overflow) {
                                firstImageEntryName = name
                                firstImageBytes = baos.toByteArray()
                            }
                        }
                    }
                    zipIn.closeEntry()
                }
            }
        }

        val bytes = firstImageBytes ?: return null
        val hash = sha256Prefix(docUri.toString(), 14)
        val outFile = File(coverCacheDir, "qc_$hash.jpg")
        return if (saveSampledCover(bytes, outFile, targetWidth = 240)) outFile else null
    }

    private fun saveSampledCover(rawBytes: ByteArray, destFile: File, targetWidth: Int): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            var sample = 1
            while (bounds.outWidth / sample > targetWidth * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts) ?: return false
            FileOutputStream(destFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            bmp.recycle()
            destFile.exists()
        } catch (_: Exception) {
            destFile.delete()
            false
        }
    }

    private fun readUpTo(input: ZipInputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun sha256Prefix(raw: String, length: Int): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(Locale.US, it) }.take(length)
    }

    private fun cleanupCoverCache() {
        File(context.cacheDir, "quick_converter_covers").deleteRecursively()
    }

    fun cleanupAllTemp() {
        scanJob?.cancel()
        convertJob?.cancel()
        cleanupCoverCache()
        File(context.cacheDir, "quick_converter_work").deleteRecursively()
    }
}
