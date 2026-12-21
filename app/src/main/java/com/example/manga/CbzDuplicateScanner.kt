package com.example.manga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.repository.BrowserRepository
import com.example.process.GlobalProcessCenter
import com.example.process.JobLockMode
import com.example.process.JobPriority
import com.example.process.JobSubmissionRequest
import com.example.process.ProcessJobStatus
import com.example.process.ProcessJobType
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
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

enum class DuplicateMatchMethod(
    val id: String,
    val label: String,
    val isPotentialOnly: Boolean,
) {
    EXACT_CONTENT("exact_content", "Exact File Content", isPotentialOnly = false),
    PAGE_CONTENT("page_content", "Matching Page Content", isPotentialOnly = false),
    EXACT_FILENAME("exact_filename", "Exact Filename Pattern", isPotentialOnly = false),
    VISUAL_SIMILARITY("visual_similarity", "Visual Similarity", isPotentialOnly = true),
    SIMILAR_FILENAME("similar_filename", "Similar Filename", isPotentialOnly = true),
}

data class ScannedCbzEntry(
    val id: String,
    val docUriString: String,
    val displayName: String,
    val relativePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val pageCount: Int,
    val pageSequenceDigest: String,
    val coverDHash: Long?,
)

data class DuplicateGroup(
    val id: String,
    val method: DuplicateMatchMethod,
    val reason: String,
    val items: List<ScannedCbzEntry>,
)

data class DuplicateDeleteSummary(
    val deletedCount: Int,
    val reclaimedBytes: Long,
    val failedCount: Int,
)

data class DuplicateScannerUiState(
    val isOpen: Boolean = false,
    val isScanning: Boolean = false,
    val isDeleting: Boolean = false,
    val rootDisplayName: String = "",
    val scannedCount: Int = 0,
    val totalToScan: Int = 0,
    val groups: List<DuplicateGroup> = emptyList(),
    val selectedForDeletionIds: Set<String> = emptySet(),
    val activeFilter: DuplicateMatchMethod? = null,
    val errorMessage: String? = null,
    val deleteSummary: DuplicateDeleteSummary? = null,
) {
    val filteredGroups: List<DuplicateGroup>
        get() = if (activeFilter == null) groups else groups.filter { it.method == activeFilter }
}

data class CasDuplicateHit(
    val fileName: String,
    val reason: String,
    val existingMatch: String? = null,
)

/**
 * Pure-Kotlin, JVM-testable duplicate detection and canonical boundary verification engine.
 */
object CbzDuplicateEngine {

    private val duplicateSuffixRegex = Regex(
        """(?:\s*\(\d+\)|\s*-\s*copy(?:\s*\d+)?|\s+copy(?:\s*\d+)?|_copy(?:\d+)?)+$""",
        RegexOption.IGNORE_CASE,
    )

    fun normalizeFileNameBase(fileName: String): String {
        val noExt = fileName.trim()
            .removeSuffix(".cbz")
            .removeSuffix(".CBZ")
            .substringBeforeLast('.')
        val stripped = noExt.replace(duplicateSuffixRegex, "").trim()
        return stripped
            .lowercase(Locale.ROOT)
            .replace(Regex("""[\s_\-]+"""), " ")
            .trim()
    }

    fun isCanonicalPathWithinRoot(rootDir: File, candidate: File): Boolean {
        return try {
            val rootCanonical = rootDir.canonicalPath.trimEnd(File.separatorChar) + File.separatorChar
            val candCanonical = candidate.canonicalPath
            candCanonical.startsWith(rootCanonical) || candCanonical == rootDir.canonicalPath
        } catch (_: Throwable) {
            false
        }
    }

    fun isSafUriWithinTree(rootTreeUriString: String, docUriString: String): Boolean {
        if (rootTreeUriString.isBlank() || docUriString.isBlank()) return false
        return try {
            val rootPrefix = rootTreeUriString.substringBefore("/document/").trimEnd('/')
            docUriString.startsWith(rootPrefix) &&
                !docUriString.contains("..") &&
                !docUriString.contains("%2e%2e", ignoreCase = true)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Computes 64-bit perceptual difference hash (dHash) from a 9x8 grayscale luminance matrix.
     */
    fun computeDHashFromLuminance9x8(luminance9x8: IntArray): Long {
        if (luminance9x8.size < 72) return 0L
        var hash = 0L
        var bit = 0
        for (row in 0 until 8) {
            val rowOffset = row * 9
            for (col in 0 until 8) {
                val left = luminance9x8[rowOffset + col]
                val right = luminance9x8[rowOffset + col + 1]
                if (left < right) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun filenameSimilarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val dist = levenshteinDistance(a, b)
        val maxLen = maxOf(a.length, b.length)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(
                    cur[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost,
                )
            }
            System.arraycopy(cur, 0, prev, 0, prev.size)
        }
        return prev[b.length]
    }

    /**
     * Groups scanned CBZ files using all 5 detection methods without duplicating identical pairs
     * under weaker methods unnecessarily.
     */
    fun detectGroups(entries: List<ScannedCbzEntry>): List<DuplicateGroup> {
        if (entries.size < 2) return emptyList()
        val result = mutableListOf<DuplicateGroup>()
        val exactContentGroupKeys = HashSet<String>()

        // 1. Exact File Content (size pre-filter + SHA-256)
        entries.filter { it.sha256.isNotBlank() }
            .groupBy { "${it.sizeBytes}|${it.sha256}" }
            .filterValues { it.size >= 2 }
            .forEach { (key, list) ->
                exactContentGroupKeys.add(key)
                result.add(
                    DuplicateGroup(
                        id = "exact_content_${key.hashCode()}",
                        method = DuplicateMatchMethod.EXACT_CONTENT,
                        reason = "Identical file size (${formatBytes(list.first().sizeBytes)}) and SHA-256",
                        items = list.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                    ),
                )
            }

        // 2. Matching Manga Page Content (page count + normalized page SHA-256 order)
        entries.filter { it.pageCount > 0 && it.pageSequenceDigest.isNotBlank() }
            .groupBy { "${it.pageCount}|${it.pageSequenceDigest}" }
            .filterValues { it.size >= 2 }
            .forEach { (key, list) ->
                val sameExact = list.all { "${it.sizeBytes}|${it.sha256}" in exactContentGroupKeys } &&
                    list.map { it.sha256 }.toSet().size == 1
                if (!sameExact) {
                    result.add(
                        DuplicateGroup(
                            id = "page_content_${key.hashCode()}",
                            method = DuplicateMatchMethod.PAGE_CONTENT,
                            reason = "All ${list.first().pageCount} page image hash(es) match in natural order",
                            items = list.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                        ),
                    )
                }
            }

        // 3. Exact Filename Pattern (normalized, stripping (1), (2), Copy suffixes)
        entries.groupBy { normalizeFileNameBase(it.displayName) }
            .filter { (base, list) -> base.isNotEmpty() && list.size >= 2 }
            .forEach { (base, list) ->
                result.add(
                    DuplicateGroup(
                        id = "exact_name_${base.hashCode()}",
                        method = DuplicateMatchMethod.EXACT_FILENAME,
                        reason = "Same normalized name: \"$base\"",
                        items = list.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                    ),
                )
            }

        // 4. Visual Similarity (perceptual dHash on cover — potential match only!)
        val withHash = entries.filter { it.coverDHash != null }
        val visualVisited = HashSet<String>()
        for (i in withHash.indices) {
            val a = withHash[i]
            if (a.id in visualVisited) continue
            val matches = mutableListOf(a)
            for (j in i + 1 until withHash.size) {
                val b = withHash[j]
                if (b.id in visualVisited) continue
                if (a.sha256 == b.sha256 && a.sha256.isNotBlank()) continue
                val dist = hammingDistance(a.coverDHash!!, b.coverDHash!!)
                if (dist <= 6) {
                    matches.add(b)
                }
            }
            if (matches.size >= 2) {
                matches.forEach { visualVisited.add(it.id) }
                result.add(
                    DuplicateGroup(
                        id = "visual_${a.id.hashCode()}",
                        method = DuplicateMatchMethod.VISUAL_SIMILARITY,
                        reason = "Similar cover perceptual hash (potential duplicate — review pages)",
                        items = matches.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                    ),
                )
            }
        }

        // 5. Similar Filename (normalized Levenshtein >= 0.80 — potential match only!)
        val nameVisited = HashSet<String>()
        val normalizedList = entries.map { it to normalizeFileNameBase(it.displayName) }
        for (i in normalizedList.indices) {
            val (a, baseA) = normalizedList[i]
            if (baseA.length < 4 || a.id in nameVisited) continue
            val cluster = mutableListOf(a)
            for (j in i + 1 until normalizedList.size) {
                val (b, baseB) = normalizedList[j]
                if (baseB.length < 4 || baseA == baseB || b.id in nameVisited) continue
                val sim = filenameSimilarity(baseA, baseB)
                if (sim >= 0.80 && abs(baseA.length - baseB.length) <= 6) {
                    cluster.add(b)
                }
            }
            if (cluster.size >= 2) {
                cluster.forEach { nameVisited.add(it.id) }
                result.add(
                    DuplicateGroup(
                        id = "sim_name_${a.id.hashCode()}",
                        method = DuplicateMatchMethod.SIMILAR_FILENAME,
                        reason = "Similar filename pattern (potential duplicate — review manually)",
                        items = cluster.sortedWith(compareBy(NaturalSortComparator) { it.relativePath }),
                    ),
                )
            }
        }

        return result
    }

    /**
     * Checks a CAS selection for potential duplicates both within the selection itself
     * and against existing CBZ files in the CBZ Converter Path.
     * Never discards or deletes any file.
     */
    fun checkCasSelectionDuplicates(
        selectedNames: List<String>,
        existingConverterNames: List<String>,
    ): List<CasDuplicateHit> {
        val hits = mutableListOf<CasDuplicateHit>()
        val seenInSelection = mutableMapOf<String, String>()
        val existingNormalized = existingConverterNames.associateBy { normalizeFileNameBase(it) }

        selectedNames.forEach { rawName ->
            val norm = normalizeFileNameBase(rawName)
            if (norm.isEmpty()) return@forEach
            val dupInSelection = seenInSelection[norm]
            if (dupInSelection != null) {
                hits.add(
                    CasDuplicateHit(
                        fileName = rawName,
                        reason = "Duplicate pattern inside selected items",
                        existingMatch = dupInSelection,
                    ),
                )
            } else {
                seenInSelection[norm] = rawName
            }

            val existingMatch = existingNormalized[norm]
            if (existingMatch != null && !existingMatch.equals(rawName, ignoreCase = true)) {
                hits.add(
                    CasDuplicateHit(
                        fileName = rawName,
                        reason = "Matches existing file in CBZ Converter Path",
                        existingMatch = existingMatch,
                    ),
                )
            }
        }
        return hits
    }

    fun formatBytes(bytes: Long): String {
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.2f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.1f KB", kb)
            else -> "$bytes B"
        }
    }
}

class CbzDuplicateScannerCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val processCenter: GlobalProcessCenter? = null,
    private val onCompletedRefresh: () -> Unit = {},
) {
    private val _state = MutableStateFlow(DuplicateScannerUiState())
    val state: StateFlow<DuplicateScannerUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var lastScannedEntries: Map<String, ScannedCbzEntry> = emptyMap()
    private var lastRootUri: String = ""

    fun openAndScan() {
        scanJob?.cancel()
        _state.value = DuplicateScannerUiState(isOpen = true, isScanning = true)
        scanJob = scope.launch {
            val settings = repository.settings.first()
            val converterUriStr = settings.converterOutputUri.trim()
            if (converterUriStr.isBlank() || !SafLibrarySaver.hasValidTreePermission(context, converterUriStr)) {
                _state.update {
                    it.copy(
                        isScanning = false,
                        errorMessage = "CBZ Converter Path is not configured or lacks permission.",
                    )
                }
                return@launch
            }
            lastRootUri = converterUriStr
            val displayName = SafLibrarySaver.formatTreeDisplayName(context, converterUriStr)
            _state.update { it.copy(rootDisplayName = displayName) }

            val pcJob = processCenter?.startJobOrNull(
                JobSubmissionRequest(
                    type = ProcessJobType.CBZ_DUPLICATE_SCAN,
                    displayName = "CBZ Duplicate Scan",
                    sourceLocation = displayName,
                    destinationLocation = displayName,
                    totalItems = 0,
                    supportsPause = false,
                    isDestructive = false,
                    dedupeKey = "cbz_dup_scan_${converterUriStr.hashCode()}",
                    resourceKeys = setOf(converterUriStr),
                    lockMode = JobLockMode.READ,
                    priority = JobPriority.LOW,
                ),
            )

            try {
                val scanned = scanConverterPathRecursively(converterUriStr) { done, total ->
                    _state.update { it.copy(scannedCount = done, totalToScan = total) }
                    pcJob?.let {
                        processCenter?.updateProgress(
                            jobId = it.jobId,
                            completedItems = done,
                            failedItems = 0,
                            totalItems = total,
                            currentStage = "Fingerprinting CBZ archives",
                        )
                    }
                }
                lastScannedEntries = scanned.associateBy { it.id }
                val groups = withContext(Dispatchers.Default) {
                    CbzDuplicateEngine.detectGroups(scanned)
                }
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = ProcessJobStatus.COMPLETED,
                        completedItems = scanned.size,
                        totalItems = scanned.size,
                        summaryMessage = "Scanned ${scanned.size} CBZ file(s), found ${groups.size} duplicate group(s)",
                    )
                }
                _state.update {
                    it.copy(
                        isScanning = false,
                        groups = groups,
                        scannedCount = scanned.size,
                        totalToScan = scanned.size,
                    )
                }
            } catch (e: CancellationException) {
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = ProcessJobStatus.CANCELLED,
                        summaryMessage = "Duplicate scan cancelled",
                    )
                }
                throw e
            } catch (e: Throwable) {
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = ProcessJobStatus.FAILED,
                        summaryMessage = "Duplicate scan failed: ${e.message}",
                    )
                }
                _state.update {
                    it.copy(isScanning = false, errorMessage = e.message ?: "Scan error")
                }
            }
        }
    }

    fun dismiss() {
        scanJob?.cancel()
        _state.update { it.copy(isOpen = false) }
    }

    fun setFilter(method: DuplicateMatchMethod?) {
        _state.update { it.copy(activeFilter = method) }
    }

    fun toggleDeleteSelection(entryId: String, group: DuplicateGroup) {
        _state.update { cur ->
            val currentSet = cur.selectedForDeletionIds
            if (entryId in currentSet) {
                cur.copy(selectedForDeletionIds = currentSet - entryId)
            } else {
                // Safety guard: never allow selecting every copy in a duplicate group!
                val selectedInGroup = group.items.count { it.id in currentSet }
                if (selectedInGroup >= group.items.size - 1) {
                    cur
                } else {
                    cur.copy(selectedForDeletionIds = currentSet + entryId)
                }
            }
        }
    }

    fun clearDeleteSummary() {
        _state.update { it.copy(deleteSummary = null) }
    }

    fun deleteSelectedDuplicates() {
        val cur = _state.value
        val toDeleteIds = cur.selectedForDeletionIds
        if (toDeleteIds.isEmpty() || lastRootUri.isBlank()) return

        _state.update { it.copy(isDeleting = true) }
        scope.launch {
            var deleted = 0
            var reclaimed = 0L
            var failed = 0

            withContext(Dispatchers.IO) {
                for (id in toDeleteIds) {
                    val entry = lastScannedEntries[id] ?: continue
                    if (!CbzDuplicateEngine.isSafUriWithinTree(lastRootUri, entry.docUriString)) {
                        failed++
                        continue
                    }
                    val docUri = Uri.parse(entry.docUriString)
                    // Pre-delete revalidation: confirm size & SHA-256 still match the scanned snapshot
                    val stillValid = try {
                        val tmp = File.createTempFile("dup_reval_", ".cbz", context.cacheDir)
                        try {
                            val copied = context.contentResolver.openInputStream(docUri)?.use { input ->
                                FileOutputStream(tmp).use { out -> input.copyTo(out) }
                                true
                            } ?: false
                            copied && tmp.length() == entry.sizeBytes &&
                                ImageInspector.sha256Hex(tmp) == entry.sha256
                        } finally {
                            tmp.delete()
                        }
                    } catch (_: Throwable) {
                        false
                    }
                    if (!stillValid) {
                        failed++
                        continue
                    }
                    val removed = try {
                        DocumentsContract.deleteDocument(context.contentResolver, docUri)
                    } catch (_: Throwable) {
                        false
                    }
                    if (removed) {
                        deleted++
                        reclaimed += entry.sizeBytes
                    } else {
                        failed++
                    }
                }
            }

            _state.update {
                it.copy(
                    isDeleting = false,
                    selectedForDeletionIds = emptySet(),
                    deleteSummary = DuplicateDeleteSummary(deleted, reclaimed, failed),
                )
            }
            if (deleted > 0) {
                onCompletedRefresh()
                openAndScan()
            }
        }
    }

    private suspend fun scanConverterPathRecursively(
        rootTreeUriStr: String,
        onProgress: suspend (done: Int, total: Int) -> Unit,
    ): List<ScannedCbzEntry> = withContext(Dispatchers.IO) {
        val rootTreeUri = Uri.parse(rootTreeUriStr)
        val rootDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
        val visited = HashSet<String>()
        val cbzTargets = mutableListOf<Triple<Uri, String, String>>() // uri, name, relPath

        fun walk(docId: String, prefix: String) {
            if (!visited.add(docId)) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    if (idIdx < 0 || nameIdx < 0) continue
                    val childId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walk(childId, rel)
                    } else if (name.lowercase(Locale.US).endsWith(".cbz")) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, childId)
                        if (CbzDuplicateEngine.isSafUriWithinTree(rootTreeUriStr, docUri.toString())) {
                            cbzTargets.add(Triple(docUri, name, rel))
                        }
                    }
                }
            }
        }

        walk(rootDocId, "")
        onProgress(0, cbzTargets.size)

        val entries = mutableListOf<ScannedCbzEntry>()
        for ((idx, triple) in cbzTargets.withIndex()) {
            coroutineContext.ensureActive()
            val (docUri, name, relPath) = triple
            val tmp = File.createTempFile("cbz_dup_", ".cbz", context.cacheDir)
            try {
                val copied = context.contentResolver.openInputStream(docUri)?.use { input ->
                    FileOutputStream(tmp).use { out -> input.copyTo(out) }
                    true
                } ?: false
                if (copied && tmp.length() > 0L) {
                    val fileHash = ImageInspector.sha256Hex(tmp)
                    val (pageCount, pageDigest, dHash) = fingerprintCbz(tmp)
                    entries.add(
                        ScannedCbzEntry(
                            id = docUri.toString(),
                            docUriString = docUri.toString(),
                            displayName = name,
                            relativePath = relPath,
                            sizeBytes = tmp.length(),
                            sha256 = fileHash,
                            pageCount = pageCount,
                            pageSequenceDigest = pageDigest,
                            coverDHash = dHash,
                        ),
                    )
                }
            } catch (_: Throwable) {
            } finally {
                tmp.delete()
            }
            onProgress(idx + 1, cbzTargets.size)
        }
        entries
    }

    private fun fingerprintCbz(file: File): Triple<Int, String, Long?> {
        val pageHashes = mutableListOf<Pair<String, String>>()
        var coverDHash: Long? = null
        try {
            ZipInputStream(BufferedInputStream(file.inputStream())).use { zis ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory && ImageInspector.isSupportedImageExtension(entry.name)) {
                        val md = MessageDigest.getInstance("SHA-256")
                        val coverOut = if (coverDHash == null) java.io.ByteArrayOutputStream() else null
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            md.update(buf, 0, n)
                            if (coverOut != null && coverOut.size() < 4 * 1024 * 1024) {
                                coverOut.write(buf, 0, n)
                            }
                        }
                        val hex = md.digest().joinToString("") { "%02x".format(Locale.US, it) }
                        pageHashes.add(entry.name to hex)
                        if (coverDHash == null && coverOut != null) {
                            coverDHash = computeBitmapDHash(coverOut.toByteArray())
                        }
                    }
                    zis.closeEntry()
                }
            }
        } catch (_: Throwable) {
            return Triple(0, "", null)
        }
        if (pageHashes.isEmpty()) return Triple(0, "", coverDHash)
        val sortedHashes = pageHashes.sortedWith(compareBy(NaturalSortComparator) { it.first })
        val seqMd = MessageDigest.getInstance("SHA-256")
        sortedHashes.forEach { (_, h) -> seqMd.update(h.toByteArray(Charsets.UTF_8)) }
        val seqDigest = seqMd.digest().joinToString("") { "%02x".format(Locale.US, it) }
        return Triple(sortedHashes.size, seqDigest, coverDHash)
    }

    private fun computeBitmapDHash(bytes: ByteArray): Long? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = (maxOf(bounds.outWidth, bounds.outHeight) / 128).coerceAtLeast(1)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val scaled = Bitmap.createScaledBitmap(decoded, 9, 8, true)
            if (scaled !== decoded) decoded.recycle()
            val lum = IntArray(72)
            for (y in 0 until 8) {
                for (x in 0 until 9) {
                    val px = scaled.getPixel(x, y)
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    lum[y * 9 + x] = (r * 299 + g * 587 + b * 114) / 1000
                }
            }
            scaled.recycle()
            CbzDuplicateEngine.computeDHashFromLuminance9x8(lum)
        } catch (_: Throwable) {
            null
        }
    }
}
