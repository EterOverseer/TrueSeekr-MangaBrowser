package com.example.manga

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * Configurable safety & resource limits for recursive archive scanning.
 * Serialized into Backup/Restore via BackupSettingsRegistry.
 */
data class RecursiveScanLimits(
    val maxDepth: Int = DEFAULT_MAX_DEPTH,
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    val maxTotalDecompressedBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    val maxSingleEntryBytes: Long = DEFAULT_MAX_SINGLE_ENTRY_BYTES,
    val maxNestedArchiveBytes: Long = DEFAULT_MAX_NESTED_ARCHIVE_BYTES,
    val maxCompressionRatio: Int = DEFAULT_MAX_COMPRESSION_RATIO,
) {
    fun sanitized(): RecursiveScanLimits = copy(
        maxDepth = maxDepth.coerceIn(1, 16),
        maxEntries = maxEntries.coerceIn(10, 50_000),
        maxTotalDecompressedBytes = maxTotalDecompressedBytes.coerceIn(1L * MB, 4L * GB),
        maxSingleEntryBytes = maxSingleEntryBytes.coerceIn(256L * 1024L, 512L * MB),
        maxNestedArchiveBytes = maxNestedArchiveBytes.coerceIn(1L * MB, 1L * GB),
        maxCompressionRatio = maxCompressionRatio.coerceIn(5, 1_000),
    )

    companion object {
        private const val MB = 1024L * 1024L
        private const val GB = 1024L * MB
        const val DEFAULT_MAX_DEPTH = 6
        const val DEFAULT_MAX_ENTRIES = 5_000
        const val DEFAULT_MAX_TOTAL_BYTES = 1_536L * MB
        const val DEFAULT_MAX_SINGLE_ENTRY_BYTES = 100L * MB
        const val DEFAULT_MAX_NESTED_ARCHIVE_BYTES = 1_024L * MB
        val ARCHIVE_SIZE_OPTIONS_MB = listOf(250L, 500L, 750L, 1_024L)
        const val DEFAULT_MAX_COMPRESSION_RATIO = 200

        fun encode(limits: RecursiveScanLimits): String {
            val s = limits.sanitized()
            return "v1|d=${s.maxDepth}|e=${s.maxEntries}|t=${s.maxTotalDecompressedBytes}|s=${s.maxSingleEntryBytes}|n=${s.maxNestedArchiveBytes}|r=${s.maxCompressionRatio}"
        }

        fun decode(raw: String?): RecursiveScanLimits {
            if (raw.isNullOrBlank()) return RecursiveScanLimits()
            var d = DEFAULT_MAX_DEPTH
            var e = DEFAULT_MAX_ENTRIES
            var t = DEFAULT_MAX_TOTAL_BYTES
            var s = DEFAULT_MAX_SINGLE_ENTRY_BYTES
            var n = DEFAULT_MAX_NESTED_ARCHIVE_BYTES
            var r = DEFAULT_MAX_COMPRESSION_RATIO
            raw.trim().split("|").forEach { part ->
                when {
                    part.startsWith("d=") -> part.removePrefix("d=").toIntOrNull()?.let { d = it }
                    part.startsWith("e=") -> part.removePrefix("e=").toIntOrNull()?.let { e = it }
                    part.startsWith("t=") -> part.removePrefix("t=").toLongOrNull()?.let { t = it }
                    part.startsWith("s=") -> part.removePrefix("s=").toLongOrNull()?.let { s = it }
                    part.startsWith("n=") -> part.removePrefix("n=").toLongOrNull()?.let { n = it }
                    part.startsWith("r=") -> part.removePrefix("r=").toIntOrNull()?.let { r = it }
                }
            }
            return RecursiveScanLimits(d, e, t, s, n, r).sanitized()
        }
    }
}

enum class DiscoveredMediaKind {
    IMAGE,
    PDF,
}

data class DiscoveredMediaEntry(
    val file: File,
    val displayName: String,
    val logicalPath: String,
    val archiveNestingPath: String,
    val kind: DiscoveredMediaKind,
    val detectedImageType: DetectedImageType,
    val sizeBytes: Long,
    val sha256: String,
)

data class RecursiveScanDiagnostics(
    val sourceFolder: String,
    val lastArchiveInspected: String = "",
    val maxDepthReached: Int = 0,
    val directoriesInspected: Int = 0,
    val archivesInspected: Int = 0,
    val imagesByFormat: Map<String, Int> = emptyMap(),
    val pdfsDiscovered: Int = 0,
    val unsupportedFilesIgnored: Int = 0,
    val corruptEntries: Int = 0,
    val unsupportedCompressionEntries: Int = 0,
    val emptyArchives: Int = 0,
    val suspiciousPathEntries: Int = 0,
    val limitHitReasons: List<String> = emptyList(),
    val pdfErrors: List<String> = emptyList(),
    val archiveErrors: List<String> = emptyList(),
    val accessErrors: List<String> = emptyList(),
) {
    val totalImagesDiscovered: Int get() = imagesByFormat.values.sum()

    fun primaryNoMediaReason(): String {
        return when {
            limitHitReasons.isNotEmpty() ->
                "Scan limit reached: ${limitHitReasons.first()}"
            unsupportedCompressionEntries > 0 ->
                "Unsupported archive compression method found ($unsupportedCompressionEntries entry/entries)"
            corruptEntries > 0 && archiveErrors.isNotEmpty() ->
                "Corrupt or unreadable nested archive: ${archiveErrors.first()}"
            corruptEntries > 0 ->
                "Found $corruptEntries corrupt or unreadable entry/entries"
            suspiciousPathEntries > 0 ->
                "Blocked $suspiciousPathEntries unsafe archive path entry/entries"
            pdfErrors.isNotEmpty() ->
                "PDF inspection error: ${pdfErrors.first()}"
            accessErrors.isNotEmpty() ->
                "Access error: ${accessErrors.first()}"
            emptyArchives > 0 && totalImagesDiscovered == 0 && pdfsDiscovered == 0 ->
                "Archive(s) inspected ($emptyArchives) contained no supported images or PDFs"
            else ->
                "No supported PNG/JPG/WEBP/PDF pages found after inspecting $directoriesInspected folder(s) and $archivesInspected archive(s)"
        }
    }

    fun formatSummaryLine(): String {
        val fmtPart = if (imagesByFormat.isEmpty()) {
            "0 img"
        } else {
            imagesByFormat.entries.sortedBy { it.key }.joinToString(", ") { "${it.value} ${it.key.uppercase(Locale.US)}" }
        }
        return "Dirs: $directoriesInspected • Archives: $archivesInspected (max depth $maxDepthReached) • " +
            "Media: $fmtPart, $pdfsDiscovered PDF • Ignored: $unsupportedFilesIgnored • Corrupt: $corruptEntries"
    }
}

data class RecursiveScanResult(
    val mediaEntries: List<DiscoveredMediaEntry>,
    val comicInfoXmlBytes: ByteArray?,
    val diagnostics: RecursiveScanDiagnostics,
) {
    val hasValidMedia: Boolean get() = mediaEntries.isNotEmpty()
}

/**
 * Pure-Kotlin streaming recursive directory & archive discovery engine.
 * Supports arbitrary mixes of directories, ZIP/CBZ archives, nested ZIP-in-ZIP archives,
 * images (PNG, JPG, JPEG, WEBP + extended formats detected via magic bytes), PDFs, and ComicInfo.xml.
 *
 * Defends against:
 * - Path traversal / Zip Slip entries
 * - Archive loops (SHA-256 cycle detection)
 * - ZIP bombs (entry count, single-entry size, total decompressed size, compression ratio)
 * - Unbounded recursion depth
 * - Unbounded memory usage (streams directly to temp files on disk)
 */
object RecursiveArchiveScanner {

    private const val BUFFER_SIZE = 16 * 1024

    fun isArchiveExtension(lowerName: String): Boolean =
        lowerName.endsWith(".zip") || lowerName.endsWith(".cbz")

    fun isIgnoredMetadataFile(name: String): Boolean {
        val clean = name.replace('\\', '/')
        val leaf = clean.substringAfterLast('/')
        if (leaf.isEmpty()) return true
        if (clean.startsWith("__MACOSX/", ignoreCase = true) || leaf.startsWith("._")) return true
        if (leaf.equals("Thumbs.db", ignoreCase = true) || leaf.equals(".DS_Store", ignoreCase = true)) return true
        val lower = leaf.lowercase(Locale.US)
        return lower.endsWith(".txt") || lower.endsWith(".log") || lower.endsWith(".json") ||
            lower.endsWith(".nfo") || lower.endsWith(".md") || lower.endsWith(".db") ||
            lower.endsWith(".url") || lower.endsWith(".ini") || lower.endsWith(".sfv")
    }

    fun isSafeNestedPath(rawName: String): Boolean {
        if (rawName.isBlank()) return false
        if (rawName.contains('\u0000')) return false
        val normalized = rawName.replace('\\', '/')
        if (normalized.startsWith("/")) return false
        // Reject Windows drive prefixes like C:/
        if (normalized.length >= 2 && normalized[1] == ':' && normalized[0].isLetter()) return false
        if (!ZipSafety.isSafeEntryPath(rawName)) return false
        return normalized.split('/').none { it == ".." }
    }

    fun isPdfMagic(bytes: ByteArray): Boolean {
        if (bytes.size < 5) return false
        return bytes[0] == '%'.code.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[4] == '-'.code.toByte()
    }

    fun isZipMagic(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        return b0 == 0x50 && b1 == 0x4B && (
            (b2 == 0x03 && b3 == 0x04) ||
                (b2 == 0x05 && b3 == 0x06) ||
                (b2 == 0x07 && b3 == 0x08)
            )
    }

    fun scanDirectory(
        sourceDir: File,
        stagingDir: File,
        limits: RecursiveScanLimits = RecursiveScanLimits(),
        onProgress: ((currentArchive: String, depth: Int) -> Unit)? = null,
    ): RecursiveScanResult {
        stagingDir.mkdirs()
        val ctx = ScanContext(
            sourceFolder = sourceDir.name,
            stagingDir = stagingDir,
            limits = limits.sanitized(),
            onProgress = onProgress,
        )
        if (!sourceDir.exists()) {
            ctx.accessErrors.add("Source directory does not exist: ${sourceDir.name}")
            return ctx.buildResult()
        }
        if (!sourceDir.canRead()) {
            ctx.accessErrors.add("Permission denied reading directory: ${sourceDir.name}")
            return ctx.buildResult()
        }
        walkFileDirectory(ctx, sourceDir, logicalPrefix = "", archiveNesting = "", depth = 0)
        return ctx.buildResult()
    }

    fun scanArchiveFile(
        archiveFile: File,
        displayPath: String,
        stagingDir: File,
        limits: RecursiveScanLimits = RecursiveScanLimits(),
        onProgress: ((currentArchive: String, depth: Int) -> Unit)? = null,
    ): RecursiveScanResult {
        stagingDir.mkdirs()
        val ctx = ScanContext(
            sourceFolder = displayPath,
            stagingDir = stagingDir,
            limits = limits.sanitized(),
            onProgress = onProgress,
        )
        inspectArchiveFile(
            ctx = ctx,
            archiveFile = archiveFile,
            logicalPrefix = displayPath,
            archiveNesting = displayPath,
            depth = 1,
        )
        return ctx.buildResult()
    }

    /**
     * Discovers chapter subdirectories inside a local folder (mirrors Re-Fix chapter-folder separation).
     * Returns separate folders if the root contains chapter directories with media/archives.
     */
    fun discoverChapterFolders(rootDir: File): List<File> {
        if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()
        val children = rootDir.listFiles().orEmpty()
        val childDirs = children.filter { it.isDirectory }
            .sortedWith(compareBy(NaturalSortComparator) { it.name })
        val directNonMetadata = children.filter {
            it.isFile && !it.name.equals("ComicInfo.xml", ignoreCase = true) && !isIgnoredMetadataFile(it.name)
        }
        return if (childDirs.isNotEmpty() && directNonMetadata.isEmpty()) {
            childDirs
        } else if (childDirs.size >= 2) {
            // Multiple chapter folders present alongside stray files — keep each chapter separate.
            childDirs
        } else {
            listOf(rootDir)
        }
    }

    private fun walkFileDirectory(
        ctx: ScanContext,
        dir: File,
        logicalPrefix: String,
        archiveNesting: String,
        depth: Int,
    ) {
        if (depth > ctx.limits.maxDepth) {
            ctx.addLimitHit("Max directory/archive recursion depth (${ctx.limits.maxDepth}) exceeded at $logicalPrefix")
            return
        }
        val canonical = try {
            dir.canonicalPath
        } catch (_: Throwable) {
            dir.absolutePath
        }
        if (!ctx.visitedDirs.add(canonical)) return
        ctx.directoriesInspected++
        if (depth > ctx.maxDepthReached) ctx.maxDepthReached = depth

        val children = try {
            dir.listFiles()
        } catch (e: SecurityException) {
            ctx.accessErrors.add("Cannot read folder ${dir.name}: ${e.message}")
            return
        } ?: run {
            ctx.accessErrors.add("Unreadable directory: ${dir.name}")
            return
        }

        val sorted = children.sortedWith(compareBy(NaturalSortComparator) { it.name })
        for (child in sorted) {
            if (ctx.limitAborted()) break
            val rel = if (logicalPrefix.isEmpty()) child.name else "$logicalPrefix/${child.name}"
            if (child.isDirectory) {
                walkFileDirectory(ctx, child, rel, archiveNesting, depth + 1)
            } else {
                inspectLocalFile(ctx, child, rel, archiveNesting, depth)
            }
        }
    }

    private fun inspectLocalFile(
        ctx: ScanContext,
        file: File,
        logicalPath: String,
        archiveNesting: String,
        depth: Int,
    ) {
        if (ctx.totalEntriesProcessed >= ctx.limits.maxEntries) {
            ctx.addLimitHit("Max entry count (${ctx.limits.maxEntries}) reached")
            return
        }
        ctx.totalEntriesProcessed++
        val name = file.name
        val lower = name.lowercase(Locale.US)

        if (name.equals("ComicInfo.xml", ignoreCase = true)) {
            if (ctx.comicInfoXmlBytes == null && file.length() in 1L..(2L * 1024L * 1024L)) {
                try {
                    ctx.comicInfoXmlBytes = file.readBytes()
                } catch (_: Throwable) {
                }
            }
            return
        }
        if (isIgnoredMetadataFile(name)) {
            ctx.unsupportedFilesIgnored++
            return
        }
        if (!file.exists() || !file.canRead()) {
            ctx.accessErrors.add("Cannot read file: $logicalPath")
            ctx.corruptEntries++
            return
        }
        if (file.length() == 0L) {
            ctx.corruptEntries++
            ctx.archiveErrors.add("Empty file (0 bytes): $logicalPath")
            return
        }

        val header = readHeaderBytes(file, 128)
        when {
            isArchiveExtension(lower) || isZipMagic(header) -> {
                inspectArchiveFile(ctx, file, logicalPath, if (archiveNesting.isEmpty()) name else "$archiveNesting/$name", depth + 1)
            }
            lower.endsWith(".pdf") || isPdfMagic(header) -> {
                ctx.pdfsDiscovered++
                val copyOut = ctx.allocateTempFile("pdf", "pdf")
                try {
                    file.inputStream().use { input ->
                        copyBoundedStream(ctx, input, copyOut, compressedHintBytes = -1L, entryName = logicalPath)
                    }
                    val hash = ImageInspector.sha256Hex(copyOut)
                    ctx.addMedia(
                        DiscoveredMediaEntry(
                            file = copyOut,
                            displayName = name,
                            logicalPath = logicalPath,
                            archiveNestingPath = archiveNesting,
                            kind = DiscoveredMediaKind.PDF,
                            detectedImageType = DetectedImageType.OTHER,
                            sizeBytes = copyOut.length(),
                            sha256 = hash,
                        ),
                    )
                } catch (e: LimitExceededException) {
                    copyOut.delete()
                    ctx.addLimitHit(e.message ?: "PDF size limit exceeded")
                } catch (e: Throwable) {
                    copyOut.delete()
                    ctx.corruptEntries++
                    ctx.pdfErrors.add("Unreadable PDF $logicalPath: ${e.message}")
                }
            }
            else -> {
                val detected = ImageInspector.detectType(header)
                if (detected.isValidImage) {
                    val copyOut = ctx.allocateTempFile("img", detected.extension)
                    try {
                        file.inputStream().use { input ->
                            copyBoundedStream(ctx, input, copyOut, compressedHintBytes = -1L, entryName = logicalPath)
                        }
                        val hash = ImageInspector.sha256Hex(copyOut)
                        ctx.recordImageFormat(detected)
                        ctx.addMedia(
                            DiscoveredMediaEntry(
                                file = copyOut,
                                displayName = name,
                                logicalPath = logicalPath,
                                archiveNestingPath = archiveNesting,
                                kind = DiscoveredMediaKind.IMAGE,
                                detectedImageType = detected,
                                sizeBytes = copyOut.length(),
                                sha256 = hash,
                            ),
                        )
                    } catch (e: LimitExceededException) {
                        copyOut.delete()
                        ctx.addLimitHit(e.message ?: "Image size limit exceeded")
                    } catch (_: Throwable) {
                        copyOut.delete()
                        ctx.corruptEntries++
                    }
                } else if (ImageInspector.isSupportedImageExtension(lower)) {
                    // Had image extension but invalid/corrupt header bytes
                    ctx.corruptEntries++
                } else {
                    ctx.unsupportedFilesIgnored++
                }
            }
        }
    }

    private fun inspectArchiveFile(
        ctx: ScanContext,
        archiveFile: File,
        logicalPrefix: String,
        archiveNesting: String,
        depth: Int,
    ) {
        if (depth > ctx.limits.maxDepth) {
            ctx.addLimitHit("Max nested archive depth (${ctx.limits.maxDepth}) exceeded at $archiveNesting")
            return
        }
        if (archiveFile.length() > ctx.limits.maxNestedArchiveBytes) {
            ctx.addLimitHit("Archive exceeds size limit (${archiveFile.name})")
            return
        }
        val archiveHash = try {
            ImageInspector.sha256Hex(archiveFile)
        } catch (e: Throwable) {
            ctx.corruptEntries++
            ctx.archiveErrors.add("Cannot hash archive $archiveNesting: ${e.message}")
            return
        }
        if (!ctx.visitedArchiveHashes.add(archiveHash)) {
            // Cycle / duplicate nested archive loop prevented safely.
            ctx.archiveErrors.add("Skipped recursive archive loop: $archiveNesting")
            return
        }

        ctx.archivesInspected++
        ctx.lastArchiveInspected = archiveNesting
        if (depth > ctx.maxDepthReached) ctx.maxDepthReached = depth
        ctx.onProgress?.invoke(archiveNesting, depth)

        // Prefer ZipFile first so we can inspect compression method accurately (e.g. Deflate64, BZIP2, LZMA)
        // and fall back to streaming ZipInputStream if needed.
        val beforeMediaCount = ctx.mediaEntries.size
        var entriesSeenInArchive = 0
        var openedWithZipFile = false
        var entryReadFailure = false
        try {
            ZipFile(archiveFile).use { zipFile ->
                openedWithZipFile = true
                val enumEntries = zipFile.entries()
                while (enumEntries.hasMoreElements()) {
                    if (ctx.limitAborted()) break
                    if (ctx.totalEntriesProcessed >= ctx.limits.maxEntries) {
                        ctx.addLimitHit("Max entry count (${ctx.limits.maxEntries}) reached inside $archiveNesting")
                        break
                    }
                    val entry = try {
                        enumEntries.nextElement()
                    } catch (e: Throwable) {
                        entryReadFailure = true
                        ctx.corruptEntries++
                        ctx.archiveErrors.add("Corrupt entry table in $archiveNesting: ${e.message}")
                        break
                    }
                    entriesSeenInArchive++
                    val rawName = entry.name
                    if (!isSafeNestedPath(rawName)) {
                        ctx.suspiciousPathEntries++
                        ctx.archiveErrors.add("Blocked unsafe path in $archiveNesting: $rawName")
                        continue
                    }
                    if (entry.isDirectory) {
                        ctx.directoriesInspected++
                        continue
                    }
                    ctx.totalEntriesProcessed++

                    // Check compression method: ZipFile supports only STORED (0) and DEFLATED (8)
                    val method = entry.method
                    if (method != ZipEntry.STORED && method != ZipEntry.DEFLATED && method != -1) {
                        entryReadFailure = true
                        ctx.unsupportedCompressionEntries++
                        ctx.corruptEntries++
                        ctx.archiveErrors.add("Unsupported compression method ($method) for $rawName in $archiveNesting")
                        continue
                    }

                    val leaf = rawName.replace('\\', '/').substringAfterLast('/')
                    val lower = leaf.lowercase(Locale.US)
                    val entryLogicalPath = "$logicalPrefix/$rawName".replace('\\', '/')

                    if (leaf.equals("ComicInfo.xml", ignoreCase = true)) {
                        if (ctx.comicInfoXmlBytes == null) {
                            try {
                                zipFile.getInputStream(entry).use { zin ->
                                    ctx.comicInfoXmlBytes = readBoundedBytes(zin, 2 * 1024 * 1024)
                                }
                            } catch (_: Throwable) {
                                entryReadFailure = true
                            }
                        }
                        continue
                    }
                    if (isIgnoredMetadataFile(rawName)) {
                        ctx.unsupportedFilesIgnored++
                        continue
                    }

                    // Stream entry to a temporary file under bounded limits
                    val tempEntry = ctx.allocateTempFile("ze", "tmp")
                    val extractedOk = try {
                        zipFile.getInputStream(entry).use { zin ->
                            copyBoundedStream(
                                ctx = ctx,
                                input = zin,
                                outFile = tempEntry,
                                compressedHintBytes = entry.compressedSize,
                                entryName = entryLogicalPath,
                            )
                        }
                        true
                    } catch (e: LimitExceededException) {
                        tempEntry.delete()
                        ctx.addLimitHit(e.message ?: "Archive expansion limit hit in $archiveNesting")
                        false
                    } catch (e: ZipException) {
                        entryReadFailure = true
                        tempEntry.delete()
                        val msg = e.message.orEmpty()
                        if (msg.contains("method", ignoreCase = true) || msg.contains("unsupported", ignoreCase = true)) {
                            ctx.unsupportedCompressionEntries++
                        }
                        ctx.corruptEntries++
                        ctx.archiveErrors.add("Corrupt entry $rawName in $archiveNesting: $msg")
                        false
                    } catch (e: Throwable) {
                        entryReadFailure = true
                        tempEntry.delete()
                        ctx.corruptEntries++
                        ctx.archiveErrors.add("Unreadable entry $rawName in $archiveNesting: ${e.message}")
                        false
                    }
                    if (!extractedOk) continue

                    classifyExtractedEntry(
                        ctx = ctx,
                        tempEntry = tempEntry,
                        leafName = leaf,
                        lowerLeaf = lower,
                        logicalPath = entryLogicalPath,
                        archiveNesting = archiveNesting,
                        depth = depth,
                    )
                }
            }
        } catch (e: Throwable) {
            if (!openedWithZipFile) {
                // Attempt tolerant streaming ZipInputStream fallback for partially damaged central directories.
                val fallbackCount = inspectArchiveViaStreamFallback(
                    ctx = ctx,
                    archiveFile = archiveFile,
                    logicalPrefix = logicalPrefix,
                    archiveNesting = archiveNesting,
                    depth = depth,
                    primaryError = e.message,
                )
                entriesSeenInArchive += fallbackCount
                if (fallbackCount > 0) {
                    ctx.archiveErrors.add(
                        "Recovered $fallbackCount entry/entries using ZipInputStream fallback in $archiveNesting",
                    )
                }
            } else {
                entryReadFailure = true
                ctx.corruptEntries++
                ctx.archiveErrors.add("Error reading archive $archiveNesting: ${e.message}")
            }
        }

        // Some CBZ archives have a central directory that ZipFile can open, while
        // individual entries still fail to inflate/read. The Manga Reader streams
        // entries with ZipInputStream, so retry with that same tolerant path only
        // when this archive produced no usable media and no safety limit was hit.
        // The retry receives only the remaining global budgets, so it cannot bypass
        // entry-count, single-entry, nested-size, or total-decompressed-byte limits.
        if (
            openedWithZipFile &&
            entryReadFailure &&
            !ctx.limitAborted()
        ) {
            val remainingEntries = ctx.limits.maxEntries - ctx.totalEntriesProcessed
            val remainingBytes = ctx.limits.maxTotalDecompressedBytes - ctx.totalDecompressedBytes
            if (remainingEntries > 0 && remainingBytes > 0L) {
                val fallbackCtx = ScanContext(
                    sourceFolder = ctx.sourceFolder,
                    stagingDir = File(
                        ctx.stagingDir,
                        "zipstream_fallback_${System.nanoTime()}",
                    ).apply { mkdirs() },
                    limits = ctx.limits.copy(
                        maxEntries = remainingEntries,
                        maxTotalDecompressedBytes = remainingBytes,
                    ),
                    onProgress = ctx.onProgress,
                )
                fallbackCtx.visitedArchiveHashes.addAll(ctx.visitedArchiveHashes)
                val fallbackCount = inspectArchiveViaStreamFallback(
                    ctx = fallbackCtx,
                    archiveFile = archiveFile,
                    logicalPrefix = logicalPrefix,
                    archiveNesting = archiveNesting,
                    depth = depth,
                    primaryError = "ZipFile opened the central directory but could not read one or more entries",
                )
                entriesSeenInArchive += fallbackCount
                // ZipFile may already have recovered some pages before failing on a later
                // entry. Merge only new content hashes so the streaming retry repairs missing
                // pages without duplicating pages already found in the first pass.
                val knownEntries = ctx.mediaEntries.mapTo(HashSet()) { it.logicalPath to it.sha256 }
                val newlyRecovered = fallbackCtx.mediaEntries.filter {
                    knownEntries.add(it.logicalPath to it.sha256)
                }
                ctx.mediaEntries.addAll(newlyRecovered)
                if (ctx.comicInfoXmlBytes == null) ctx.comicInfoXmlBytes = fallbackCtx.comicInfoXmlBytes
                newlyRecovered.forEach { entry ->
                    when (entry.kind) {
                        DiscoveredMediaKind.IMAGE -> ctx.recordImageFormat(entry.detectedImageType)
                        DiscoveredMediaKind.PDF -> ctx.pdfsDiscovered++
                    }
                }
                ctx.visitedArchiveHashes.addAll(fallbackCtx.visitedArchiveHashes)
                ctx.lastArchiveInspected = fallbackCtx.lastArchiveInspected.ifBlank { ctx.lastArchiveInspected }
                ctx.maxDepthReached = maxOf(ctx.maxDepthReached, fallbackCtx.maxDepthReached)
                ctx.directoriesInspected += fallbackCtx.directoriesInspected
                ctx.archivesInspected += fallbackCtx.archivesInspected
                ctx.unsupportedFilesIgnored += fallbackCtx.unsupportedFilesIgnored
                ctx.corruptEntries += fallbackCtx.corruptEntries
                ctx.unsupportedCompressionEntries += fallbackCtx.unsupportedCompressionEntries
                ctx.emptyArchives += fallbackCtx.emptyArchives
                ctx.suspiciousPathEntries += fallbackCtx.suspiciousPathEntries
                ctx.totalEntriesProcessed += fallbackCtx.totalEntriesProcessed
                ctx.totalDecompressedBytes += fallbackCtx.totalDecompressedBytes
                ctx.limitHitReasons.addAll(fallbackCtx.limitHitReasons)
                ctx.pdfErrors.addAll(fallbackCtx.pdfErrors)
                ctx.archiveErrors.addAll(fallbackCtx.archiveErrors)
                ctx.accessErrors.addAll(fallbackCtx.accessErrors)
                if (newlyRecovered.isNotEmpty()) {
                    ctx.archiveErrors.add(
                        "Recovered ${newlyRecovered.size} additional media entry/entries using ZipInputStream fallback in $archiveNesting",
                    )
                }
            }
        }

        if (entriesSeenInArchive == 0 && ctx.mediaEntries.size == beforeMediaCount) {
            ctx.emptyArchives++
        }
    }

    private fun inspectArchiveViaStreamFallback(
        ctx: ScanContext,
        archiveFile: File,
        logicalPrefix: String,
        archiveNesting: String,
        depth: Int,
        primaryError: String?,
    ): Int {
        var count = 0
        try {
            ZipInputStream(BufferedInputStream(archiveFile.inputStream())).use { zis ->
                while (true) {
                    if (ctx.limitAborted()) break
                    if (ctx.totalEntriesProcessed >= ctx.limits.maxEntries) {
                        ctx.addLimitHit("Max entry count (${ctx.limits.maxEntries}) reached in $archiveNesting")
                        break
                    }
                    val entry = zis.nextEntry ?: break
                    count++
                    val rawName = entry.name
                    if (!isSafeNestedPath(rawName)) {
                        ctx.suspiciousPathEntries++
                        ctx.archiveErrors.add("Blocked unsafe path in $archiveNesting: $rawName")
                        zis.closeEntry()
                        continue
                    }
                    if (entry.isDirectory) {
                        ctx.directoriesInspected++
                        zis.closeEntry()
                        continue
                    }
                    ctx.totalEntriesProcessed++
                    val leaf = rawName.replace('\\', '/').substringAfterLast('/')
                    val lower = leaf.lowercase(Locale.US)
                    val entryLogicalPath = "$logicalPrefix/$rawName".replace('\\', '/')
                    if (leaf.equals("ComicInfo.xml", ignoreCase = true)) {
                        if (ctx.comicInfoXmlBytes == null) {
                            ctx.comicInfoXmlBytes = readBoundedBytes(zis, 2 * 1024 * 1024)
                        }
                        zis.closeEntry()
                        continue
                    }
                    if (isIgnoredMetadataFile(rawName)) {
                        ctx.unsupportedFilesIgnored++
                        zis.closeEntry()
                        continue
                    }
                    val tempEntry = ctx.allocateTempFile("zs", "tmp")
                    try {
                        copyBoundedStream(
                            ctx = ctx,
                            input = zis,
                            outFile = tempEntry,
                            compressedHintBytes = entry.compressedSize,
                            entryName = entryLogicalPath,
                        )
                        val closeError = runCatching { zis.closeEntry() }.exceptionOrNull()
                        if (closeError != null) {
                            tempEntry.delete()
                            ctx.corruptEntries++
                            ctx.archiveErrors.add("Corrupt stream entry $rawName in $archiveNesting: ${closeError.message}")
                        } else {
                            val compressedSize = entry.compressedSize
                            val expandedSize = tempEntry.length()
                            val ratioExceeded = compressedSize > 0L &&
                                expandedSize > 64L * 1024L &&
                                expandedSize / compressedSize.coerceAtLeast(1L) > ctx.limits.maxCompressionRatio
                            if (ratioExceeded) {
                                tempEntry.delete()
                                ctx.addLimitHit(
                                    "ZIP bomb protection triggered (ratio ${expandedSize / compressedSize}x) at $entryLogicalPath",
                                )
                            } else {
                                classifyExtractedEntry(ctx, tempEntry, leaf, lower, entryLogicalPath, archiveNesting, depth)
                            }
                        }
                    } catch (e: LimitExceededException) {
                        tempEntry.delete()
                        ctx.addLimitHit(e.message ?: "Archive expansion limit hit in $archiveNesting")
                    } catch (e: Throwable) {
                        tempEntry.delete()
                        ctx.corruptEntries++
                        ctx.archiveErrors.add("Corrupt stream entry $rawName in $archiveNesting: ${e.message}")
                    }
                    try { zis.closeEntry() } catch (_: Throwable) {}
                }
            }
            if (count == 0 && !primaryError.isNullOrBlank() && archiveFile.length() > 0L) {
                ctx.corruptEntries++
                ctx.archiveErrors.add("Corrupt archive $archiveNesting: $primaryError")
            }
        } catch (fallbackErr: Throwable) {
            ctx.corruptEntries++
            ctx.archiveErrors.add(
                "Corrupt archive $archiveNesting: ${primaryError ?: fallbackErr.message ?: "unreadable ZIP"}",
            )
        }
        return count
    }

    private fun classifyExtractedEntry(
        ctx: ScanContext,
        tempEntry: File,
        leafName: String,
        lowerLeaf: String,
        logicalPath: String,
        archiveNesting: String,
        depth: Int,
    ) {
        if (tempEntry.length() == 0L) {
            tempEntry.delete()
            ctx.corruptEntries++
            return
        }
        val header = readHeaderBytes(tempEntry, 128)
        when {
            isArchiveExtension(lowerLeaf) || isZipMagic(header) -> {
                try {
                    inspectArchiveFile(
                        ctx = ctx,
                        archiveFile = tempEntry,
                        logicalPrefix = logicalPath,
                        archiveNesting = "$archiveNesting/$leafName",
                        depth = depth + 1,
                    )
                } finally {
                    tempEntry.delete()
                }
            }
            lowerLeaf.endsWith(".pdf") || isPdfMagic(header) -> {
                val renamed = ctx.allocateTempFile("npdf", "pdf")
                if (!tempEntry.renameTo(renamed)) {
                    tempEntry.copyTo(renamed, overwrite = true)
                    tempEntry.delete()
                }
                ctx.pdfsDiscovered++
                val hash = try { ImageInspector.sha256Hex(renamed) } catch (_: Throwable) { "" }
                ctx.addMedia(
                    DiscoveredMediaEntry(
                        file = renamed,
                        displayName = leafName,
                        logicalPath = logicalPath,
                        archiveNestingPath = archiveNesting,
                        kind = DiscoveredMediaKind.PDF,
                        detectedImageType = DetectedImageType.OTHER,
                        sizeBytes = renamed.length(),
                        sha256 = hash,
                    ),
                )
            }
            else -> {
                val detected = ImageInspector.detectType(header)
                if (detected.isValidImage) {
                    val renamed = ctx.allocateTempFile("nimg", detected.extension)
                    if (!tempEntry.renameTo(renamed)) {
                        tempEntry.copyTo(renamed, overwrite = true)
                        tempEntry.delete()
                    }
                    val hash = try { ImageInspector.sha256Hex(renamed) } catch (_: Throwable) { "" }
                    ctx.recordImageFormat(detected)
                    ctx.addMedia(
                        DiscoveredMediaEntry(
                            file = renamed,
                            displayName = leafName,
                            logicalPath = logicalPath,
                            archiveNestingPath = archiveNesting,
                            kind = DiscoveredMediaKind.IMAGE,
                            detectedImageType = detected,
                            sizeBytes = renamed.length(),
                            sha256 = hash,
                        ),
                    )
                } else {
                    tempEntry.delete()
                    if (ImageInspector.isSupportedImageExtension(lowerLeaf)) {
                        ctx.corruptEntries++
                    } else {
                        ctx.unsupportedFilesIgnored++
                    }
                }
            }
        }
    }

    private fun copyBoundedStream(
        ctx: ScanContext,
        input: InputStream,
        outFile: File,
        compressedHintBytes: Long,
        entryName: String,
    ) {
        var entryBytes = 0L
        val buf = ByteArray(BUFFER_SIZE)
        BufferedOutputStream(FileOutputStream(outFile)).use { out ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                entryBytes += n
                ctx.totalDecompressedBytes += n
                if (entryBytes > ctx.limits.maxSingleEntryBytes) {
                    throw LimitExceededException("Single entry limit exceeded: $entryName")
                }
                if (ctx.totalDecompressedBytes > ctx.limits.maxTotalDecompressedBytes) {
                    throw LimitExceededException("Total decompressed size limit exceeded at $entryName")
                }
                if (compressedHintBytes > 0L && entryBytes > 64L * 1024L) {
                    val ratio = entryBytes / compressedHintBytes.coerceAtLeast(1L)
                    if (ratio > ctx.limits.maxCompressionRatio) {
                        throw LimitExceededException("ZIP bomb protection triggered (ratio ${ratio}x) at $entryName")
                    }
                }
                out.write(buf, 0, n)
            }
            out.flush()
        }
    }

    private fun readHeaderBytes(file: File, maxBytes: Int): ByteArray {
        return try {
            val buf = ByteArray(maxBytes)
            var total = 0
            file.inputStream().use { input ->
                while (total < maxBytes) {
                    val n = input.read(buf, total, maxBytes - total)
                    if (n <= 0) break
                    total += n
                }
            }
            buf.copyOf(total)
        } catch (_: Throwable) {
            ByteArray(0)
        }
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
        return try {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                if (out.size() + n > maxBytes) return null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } catch (_: Throwable) {
            null
        }
    }

    private class LimitExceededException(message: String) : Exception(message)

    private class ScanContext(
        val sourceFolder: String,
        val stagingDir: File,
        val limits: RecursiveScanLimits,
        val onProgress: ((currentArchive: String, depth: Int) -> Unit)?,
    ) {
        val visitedDirs = HashSet<String>()
        val visitedArchiveHashes = HashSet<String>()
        val mediaEntries = mutableListOf<DiscoveredMediaEntry>()
        val imagesByFormat = LinkedHashMap<String, Int>()
        val limitHitReasons = mutableListOf<String>()
        val pdfErrors = mutableListOf<String>()
        val archiveErrors = mutableListOf<String>()
        val accessErrors = mutableListOf<String>()
        var comicInfoXmlBytes: ByteArray? = null
        var lastArchiveInspected: String = ""
        var maxDepthReached: Int = 0
        var directoriesInspected: Int = 0
        var archivesInspected: Int = 0
        var pdfsDiscovered: Int = 0
        var unsupportedFilesIgnored: Int = 0
        var corruptEntries: Int = 0
        var unsupportedCompressionEntries: Int = 0
        var emptyArchives: Int = 0
        var suspiciousPathEntries: Int = 0
        var totalEntriesProcessed: Int = 0
        var totalDecompressedBytes: Long = 0L
        private var tempSeq: Int = 0

        fun allocateTempFile(prefix: String, ext: String): File {
            tempSeq++
            return File(stagingDir, "${prefix}_$tempSeq.$ext")
        }

        fun addLimitHit(reason: String) {
            if (reason !in limitHitReasons) {
                limitHitReasons.add(reason)
            }
        }

        fun limitAborted(): Boolean = limitHitReasons.isNotEmpty()

        fun recordImageFormat(type: DetectedImageType) {
            val key = type.extension.lowercase(Locale.US)
            imagesByFormat[key] = (imagesByFormat[key] ?: 0) + 1
        }

        fun addMedia(entry: DiscoveredMediaEntry) {
            mediaEntries.add(entry)
        }

        fun buildResult(): RecursiveScanResult {
            val sorted = mediaEntries.sortedWith(compareBy(NaturalSortComparator) { it.logicalPath })
            return RecursiveScanResult(
                mediaEntries = sorted,
                comicInfoXmlBytes = comicInfoXmlBytes,
                diagnostics = RecursiveScanDiagnostics(
                    sourceFolder = sourceFolder,
                    lastArchiveInspected = lastArchiveInspected,
                    maxDepthReached = maxDepthReached,
                    directoriesInspected = directoriesInspected,
                    archivesInspected = archivesInspected,
                    imagesByFormat = imagesByFormat.toMap(),
                    pdfsDiscovered = pdfsDiscovered,
                    unsupportedFilesIgnored = unsupportedFilesIgnored,
                    corruptEntries = corruptEntries,
                    unsupportedCompressionEntries = unsupportedCompressionEntries,
                    emptyArchives = emptyArchives,
                    suspiciousPathEntries = suspiciousPathEntries,
                    limitHitReasons = limitHitReasons.toList(),
                    pdfErrors = pdfErrors.toList(),
                    archiveErrors = archiveErrors.toList(),
                    accessErrors = accessErrors.toList(),
                ),
            )
        }
    }
}
