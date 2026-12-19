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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.Properties
import java.util.zip.ZipInputStream

enum class LibraryFileType(val extension: String) {
    CBZ("cbz"),
    ZIP("zip"),
    PDF("pdf"),
    ;

    companion object {
        fun fromFileName(fileName: String): LibraryFileType? {
            val lower = fileName.lowercase(Locale.US)
            return when {
                lower.endsWith(".cbz") -> CBZ
                lower.endsWith(".zip") -> ZIP
                lower.endsWith(".pdf") -> PDF
                else -> null
            }
        }
    }
}

enum class LibraryFileStatus {
    READY_TO_READ,
    AWAITING_CONVERSION,
    VALID_CBZ,
    NEEDS_VALIDATION,
    FAILED,
}

data class CbzChapterItem(
    val documentUri: Uri,
    val sourceTreeUri: String,
    val seriesFolder: String,
    val fileName: String,
    val chapterKey: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val coverCacheFile: File?,
    val comicInfo: ComicInfoMetadata?,
    val pageCount: Int,
    val fileType: LibraryFileType = LibraryFileType.fromFileName(fileName) ?: LibraryFileType.CBZ,
    val fileStatus: LibraryFileStatus = if (fileType == LibraryFileType.CBZ) {
        LibraryFileStatus.READY_TO_READ
    } else {
        LibraryFileStatus.AWAITING_CONVERSION
    },
) {
    val isCbz: Boolean
        get() = fileType == LibraryFileType.CBZ && fileName.lowercase(Locale.US).endsWith(".cbz")

    val resolvedChapterNumber: String?
        get() = comicInfo?.number?.trim()?.takeIf { it.isNotEmpty() }
            ?: MangaMetadataUtils.extractChapterNumberFromCbzFileName(fileName)

    val displayTitle: String
        get() {
            val number = resolvedChapterNumber.orEmpty()
            val chapterTitle = comicInfo?.title?.takeIf { it.isNotBlank() }
            val stem = MangaMetadataUtils.stripArchiveExtension(fileName)
            return when {
                number.isNotBlank() && chapterTitle != null &&
                    !chapterTitle.equals(stem, ignoreCase = true) ->
                    "ตอนที่ $number • $chapterTitle"
                number.isNotBlank() -> "ตอนที่ $number"
                chapterTitle != null -> chapterTitle
                else -> stem
            }
        }
}

data class LibrarySeriesGroup(
    val seriesFolder: String,
    val displayTitle: String,
    val coverFile: File?,
    val chapters: List<CbzChapterItem>,
    val hasNumberedChapters: Boolean = chapters.any { it.resolvedChapterNumber != null },
)

data class ReaderPageItem(
    val index: Int,
    val entryName: String,
    val file: File,
    val width: Int,
    val height: Int,
)

data class OpenedCbzSession(
    val chapter: CbzChapterItem,
    val comicInfo: ComicInfoMetadata?,
    val pages: List<ReaderPageItem>,
    val rightToLeft: Boolean,
    val sessionDir: File,
)

data class ExtractedCbzForEdit(
    val pages: List<CbzPageInput>,
    val comicInfo: ComicInfoMetadata?,
    val backupCbzFile: File,
)

data class LibraryScanResult(
    val seriesGroups: List<LibrarySeriesGroup>,
    val hasValidLibraryPermission: Boolean,
)

object CbzLibraryScanner {
    private const val COVER_CACHE_DIR = "cbz_covers"
    private const val ROOT_FOLDER_KEY = ""

    private data class SafDocEntry(
        val uri: Uri,
        val displayName: String,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
    )

    suspend fun scanLibrary(
        context: Context,
        libraryTreeUriString: String,
        cbzOnly: Boolean = true,
    ): LibraryScanResult = scanLibraries(context, listOf(libraryTreeUriString), cbzOnly = cbzOnly)

    suspend fun scanLibraries(
        context: Context,
        treeUriStrings: List<String>,
        cbzOnly: Boolean = true,
    ): LibraryScanResult = withContext(Dispatchers.IO) {
        val validTreeUris = treeUriStrings
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .filter { hasReadTreePermission(context, it) }

        if (validTreeUris.isEmpty()) {
            return@withContext LibraryScanResult(emptyList(), hasValidLibraryPermission = false)
        }

        val coverCacheDir = File(context.cacheDir, COVER_CACHE_DIR).apply { mkdirs() }
        val chaptersByMergeKey = linkedMapOf<String, MutableList<CbzChapterItem>>()
        val canonicalFolderNames = linkedMapOf<String, String>()
        val seenDocUris = HashSet<String>()

        fun acceptFileType(name: String): LibraryFileType? {
            val type = LibraryFileType.fromFileName(name) ?: return null
            return if (cbzOnly && type != LibraryFileType.CBZ) null else type
        }

        for (treeUriString in validTreeUris) {
            val rootTreeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
            val rootChildren = queryChildren(context, rootTreeUri, rootDocId)

            for (child in rootChildren) {
                if (child.isDirectory) {
                    val subDocId = DocumentsContract.getDocumentId(child.uri)
                    val subChildren = queryChildren(context, rootTreeUri, subDocId)
                    val supportedEntries = subChildren.mapNotNull { doc ->
                        if (doc.isDirectory) return@mapNotNull null
                        val type = acceptFileType(doc.displayName) ?: return@mapNotNull null
                        doc to type
                    }
                    if (supportedEntries.isNotEmpty()) {
                        val seriesName = MangaMetadataUtils.normalizeSeriesDisplay(child.displayName)
                        val mergeKey = MangaMetadataUtils.normalizeSeriesKey(child.displayName)
                        canonicalFolderNames.putIfAbsent(mergeKey, seriesName)
                        val list = chaptersByMergeKey.getOrPut(mergeKey) { mutableListOf() }
                        for ((doc, fileType) in supportedEntries) {
                            if (!seenDocUris.add(doc.uri.toString())) continue
                            val item = inspectItemWithCache(
                                context = context,
                                doc = doc,
                                fileType = fileType,
                                sourceTreeUri = treeUriString,
                                seriesFolder = child.displayName,
                                coverCacheDir = coverCacheDir,
                            )
                            list.add(item)
                        }
                    }
                } else {
                    val fileType = acceptFileType(child.displayName) ?: continue
                    if (!seenDocUris.add(child.uri.toString())) continue
                    val mergeKey = ROOT_FOLDER_KEY
                    canonicalFolderNames.putIfAbsent(mergeKey, ROOT_FOLDER_KEY)
                    val list = chaptersByMergeKey.getOrPut(mergeKey) { mutableListOf() }
                    val item = inspectItemWithCache(
                        context = context,
                        doc = child,
                        fileType = fileType,
                        sourceTreeUri = treeUriString,
                        seriesFolder = ROOT_FOLDER_KEY,
                        coverCacheDir = coverCacheDir,
                    )
                    list.add(item)
                }
            }
        }

        val chapterComparator = Comparator<CbzChapterItem> { a, b ->
            val numCmp = MangaMetadataUtils.compareChapterNumbers(
                a.resolvedChapterNumber,
                b.resolvedChapterNumber,
            )
            if (numCmp != 0) numCmp else NaturalSortComparator.compare(a.fileName, b.fileName)
        }

        val groups = chaptersByMergeKey.entries.mapNotNull { (mergeKey, items) ->
            if (items.isEmpty()) return@mapNotNull null
            val sortedChapters = items.sortedWith(chapterComparator)
            val cover = sortedChapters.firstOrNull { it.coverCacheFile?.exists() == true }?.coverCacheFile
            val canonicalFolder = canonicalFolderNames[mergeKey].orEmpty()
            val title = if (mergeKey == ROOT_FOLDER_KEY) {
                sortedChapters.firstOrNull()?.comicInfo?.series?.ifBlank { null } ?: "อื่นๆ"
            } else {
                canonicalFolder
            }
            LibrarySeriesGroup(
                seriesFolder = canonicalFolder,
                displayTitle = title,
                coverFile = cover,
                chapters = sortedChapters,
                hasNumberedChapters = sortedChapters.any { it.resolvedChapterNumber != null },
            )
        }.sortedWith(compareBy(NaturalSortComparator) { it.displayTitle })

        LibraryScanResult(seriesGroups = groups, hasValidLibraryPermission = true)
    }

    fun invalidateChapterCache(context: Context, docUri: Uri) {
        val coverDir = File(context.cacheDir, COVER_CACHE_DIR)
        if (!coverDir.exists()) return
        val uriHash = sha256Prefix(docUri.toString(), 12)
        coverDir.listFiles()?.forEach { f ->
            if (f.name.startsWith(uriHash)) {
                f.delete()
            }
        }
    }

    suspend fun openChapterForReading(
        context: Context,
        chapter: CbzChapterItem,
        cacheBaseDir: File,
    ): OpenedCbzSession = withContext(Dispatchers.IO) {
        // Clear previous temporary reader sessions so only active cache exists
        cacheBaseDir.listFiles()?.forEach { it.deleteRecursively() }
        val sessionDir = File(cacheBaseDir, "ch_${System.currentTimeMillis()}").apply { mkdirs() }

        if (chapter.fileType == LibraryFileType.PDF) {
            return@withContext openPdfForReading(context, chapter, sessionDir)
        }

        var comicInfo: ComicInfoMetadata? = null
        val pageEntries = mutableListOf<Pair<String, File>>()
        val buf = ByteArray(16 * 1024)
        var counter = 0

        try {
            context.contentResolver.openInputStream(chapter.documentUri)?.use { rawIn ->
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
                        if (name.equals("ComicInfo.xml", ignoreCase = true)) {
                            val xmlBytes = zipIn.readBytes()
                            comicInfo = ComicInfoXmlBuilder.parseXml(xmlBytes)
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

                        val tmpPage = File(sessionDir, "p_${++counter}.img")
                        var written = 0L
                        BufferedOutputStream(FileOutputStream(tmpPage)).use { out ->
                            while (true) {
                                val n = zipIn.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                written += n
                            }
                            out.flush()
                        }
                        zipIn.closeEntry()

                        if (written <= 0L) {
                            tmpPage.delete()
                            continue
                        }
                        val detected = ImageInspector.detectTypeFromFile(tmpPage)
                        if (!detected.isValidImage) {
                            tmpPage.delete()
                            continue
                        }
                        pageEntries.add(name to tmpPage)
                    }
                }
            } ?: throw IllegalStateException("Cannot open CBZ file from library")
        } catch (e: Exception) {
            sessionDir.deleteRecursively()
            throw e
        }

        if (pageEntries.isEmpty()) {
            sessionDir.deleteRecursively()
            throw IllegalStateException("ไม่พบรูปภาพในไฟล์ CBZ นี้")
        }

        val sorted = pageEntries.sortedWith(compareBy(NaturalSortComparator) { it.first })
        val pages = sorted.mapIndexed { idx, (entryName, file) ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val w = bounds.outWidth.takeIf { it > 0 } ?: 1000
            val h = bounds.outHeight.takeIf { it > 0 } ?: 1400
            ReaderPageItem(
                index = idx,
                entryName = entryName,
                file = file,
                width = w,
                height = h,
            )
        }

        val resolvedMeta = comicInfo ?: chapter.comicInfo
        val rtl = resolvedMeta?.rightToLeft ?: true

        OpenedCbzSession(
            chapter = chapter,
            comicInfo = resolvedMeta,
            pages = pages,
            rightToLeft = rtl,
            sessionDir = sessionDir,
        )
    }

    private fun openPdfForReading(
        context: Context,
        chapter: CbzChapterItem,
        sessionDir: File,
    ): OpenedCbzSession {
        val tempPdf = File(sessionDir, "source.pdf")
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            context.contentResolver.openInputStream(chapter.documentUri)?.use { input ->
                BufferedOutputStream(FileOutputStream(tempPdf)).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            } ?: throw IllegalStateException("Cannot open PDF file from library")

            pfd = ParcelFileDescriptor.open(tempPdf, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val totalPages = renderer.pageCount
            if (totalPages <= 0) {
                throw IllegalStateException("ไม่พบหน้าในไฟล์ PDF นี้")
            }

            val pages = mutableListOf<ReaderPageItem>()
            for (idx in 0 until totalPages) {
                var page: PdfRenderer.Page? = null
                var bitmap: Bitmap? = null
                try {
                    page = renderer.openPage(idx)
                    val maxDim = 2048f
                    val rawW = (page.width * 2f).coerceAtLeast(1f)
                    val rawH = (page.height * 2f).coerceAtLeast(1f)
                    val scale = minOf(1f, maxDim / maxOf(rawW, rawH))
                    val w = (rawW * scale).toInt().coerceAtLeast(1)
                    val h = (rawH * scale).toInt().coerceAtLeast(1)
                    bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(bitmap).drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    val pageFile = File(sessionDir, String.format(Locale.US, "pdf_p_%04d.png", idx + 1))
                    FileOutputStream(pageFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                    }
                    pages.add(
                        ReaderPageItem(
                            index = idx,
                            entryName = String.format(Locale.US, "page_%04d.png", idx + 1),
                            file = pageFile,
                            width = w,
                            height = h,
                        ),
                    )
                } finally {
                    bitmap?.recycle()
                    page?.close()
                }
            }

            return OpenedCbzSession(
                chapter = chapter,
                comicInfo = chapter.comicInfo,
                pages = pages,
                rightToLeft = false,
                sessionDir = sessionDir,
            )
        } catch (se: SecurityException) {
            sessionDir.deleteRecursively()
            throw IllegalStateException("ไฟล์ PDF นี้ถูกเข้ารหัสหรือไม่สามารถอ่านได้", se)
        } catch (e: Exception) {
            sessionDir.deleteRecursively()
            throw IllegalStateException(e.message ?: "ไม่สามารถเปิดไฟล์ PDF นี้ได้", e)
        } finally {
            try {
                renderer?.close()
            } catch (_: Throwable) {
            }
            try {
                pfd?.close()
            } catch (_: Throwable) {
            }
            tempPdf.delete()
        }
    }

    suspend fun extractCbzForEdit(
        context: Context,
        chapterUri: Uri,
        workDir: File,
    ): ExtractedCbzForEdit = withContext(Dispatchers.IO) {
        if (workDir.exists()) workDir.deleteRecursively()
        workDir.mkdirs()

        val backupFile = File(workDir, "backup_original.cbz")
        context.contentResolver.openInputStream(chapterUri)?.use { rawIn ->
            BufferedOutputStream(FileOutputStream(backupFile)).use { out ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = rawIn.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                out.flush()
            }
        } ?: throw IllegalStateException("Cannot read existing CBZ file")

        var comicInfo: ComicInfoMetadata? = null
        val pageEntries = mutableListOf<Triple<String, File, CbzPageInput>>()
        val buf = ByteArray(16 * 1024)
        var counter = 0

        ZipInputStream(BufferedInputStream(backupFile.inputStream())).use { zipIn ->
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
                if (name.equals("ComicInfo.xml", ignoreCase = true)) {
                    val xmlBytes = zipIn.readBytes()
                    comicInfo = ComicInfoXmlBuilder.parseXml(xmlBytes)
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

                val outFile = File(workDir, "edit_page_${++counter}.raw")
                var written = 0L
                val md = MessageDigest.getInstance("SHA-256")
                BufferedOutputStream(FileOutputStream(outFile)).use { out ->
                    while (true) {
                        val n = zipIn.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        md.update(buf, 0, n)
                        written += n
                    }
                    out.flush()
                }
                zipIn.closeEntry()

                if (written <= 0L) {
                    outFile.delete()
                    continue
                }
                val type = ImageInspector.detectTypeFromFile(outFile)
                if (!type.isValidImage) {
                    outFile.delete()
                    continue
                }
                val sha = md.digest().joinToString("") { "%02x".format(Locale.US, it) }
                pageEntries.add(
                    Triple(
                        name,
                        outFile,
                        CbzPageInput(
                            file = outFile,
                            extension = type.extension,
                            sha256 = sha,
                        ),
                    ),
                )
            }
        }

        if (pageEntries.isEmpty()) {
            throw IllegalStateException("ไม่พบรูปภาพในไฟล์ CBZ นี้")
        }

        val sortedPages = pageEntries
            .sortedWith(compareBy(NaturalSortComparator) { it.first })
            .map { it.third }

        ExtractedCbzForEdit(
            pages = sortedPages,
            comicInfo = comicInfo,
            backupCbzFile = backupFile,
        )
    }

    fun hasReadTreePermission(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return false
        return try {
            val treeUri = Uri.parse(uriString)
            val persisted = context.contentResolver.persistedUriPermissions
            val hasRead = persisted.any { it.uri == treeUri && it.isReadPermission }
            if (!hasRead) return false
            val docUri = DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri),
            )
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { it.moveToFirst() } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun queryChildren(
        context: Context,
        rootTreeUri: Uri,
        parentDocId: String,
    ): List<SafDocEntry> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val result = mutableListOf<SafDocEntry>()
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
                val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                result.add(
                    SafDocEntry(
                        uri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId),
                        displayName = name,
                        isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                        sizeBytes = size,
                        lastModifiedMs = mod,
                    ),
                )
            }
        }
        return result
    }

    private fun inspectItemWithCache(
        context: Context,
        doc: SafDocEntry,
        fileType: LibraryFileType,
        sourceTreeUri: String,
        seriesFolder: String,
        coverCacheDir: File,
    ): CbzChapterItem {
        val chapterKey = if (seriesFolder.isEmpty()) doc.displayName else "$seriesFolder/${doc.displayName}"
        val uriHash = sha256Prefix(doc.uri.toString(), 12)
        val versionHash = sha256Prefix("${doc.uri}|${doc.sizeBytes}|${doc.lastModifiedMs}", 16)
        val coverFile = File(coverCacheDir, "${uriHash}_${versionHash}.jpg")
        val metaFile = File(coverCacheDir, "${uriHash}_${versionHash}.meta")

        if (metaFile.exists()) {
            val cached = readMetaCache(metaFile)
            if (cached != null) {
                val (cachedMeta, cachedPages, cachedStatus) = cached
                val resolvedStatus = cachedStatus ?: resolveStatus(fileType, cachedMeta, cachedPages)
                return CbzChapterItem(
                    documentUri = doc.uri,
                    sourceTreeUri = sourceTreeUri,
                    seriesFolder = seriesFolder,
                    fileName = doc.displayName,
                    chapterKey = chapterKey,
                    sizeBytes = doc.sizeBytes,
                    lastModifiedMs = doc.lastModifiedMs,
                    coverCacheFile = if (coverFile.exists()) coverFile else null,
                    comicInfo = cachedMeta,
                    pageCount = cachedPages,
                    fileType = fileType,
                    fileStatus = resolvedStatus,
                )
            }
        }

        // Remove stale caches for this document URI before writing fresh cache
        coverCacheDir.listFiles()?.forEach { f ->
            if (f.name.startsWith(uriHash)) f.delete()
        }

        if (fileType == LibraryFileType.PDF) {
            return inspectPdfWithCache(
                context = context,
                doc = doc,
                sourceTreeUri = sourceTreeUri,
                seriesFolder = seriesFolder,
                chapterKey = chapterKey,
                coverFile = coverFile,
                metaFile = metaFile,
            )
        }

        var comicInfo: ComicInfoMetadata? = null
        var firstImageEntryName: String? = null
        var firstImageBytes: ByteArray? = null
        var imageCount = 0
        var archiveError = false

        try {
            context.contentResolver.openInputStream(doc.uri)?.use { rawIn ->
                ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                    while (true) {
                        val entry = zipIn.nextEntry ?: break
                        val name = entry.name
                        if (!ZipSafety.isSafeEntryPath(name) || entry.isDirectory) {
                            zipIn.closeEntry()
                            continue
                        }
                        if (name.equals("ComicInfo.xml", ignoreCase = true)) {
                            comicInfo = ComicInfoXmlBuilder.parseXml(zipIn.readBytes())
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

                        // Peek header bytes to verify valid image without loading full non-cover pages
                        val header = ByteArray(128)
                        val headerRead = readUpTo(zipIn, header)
                        val type = if (headerRead > 0) {
                            ImageInspector.detectType(header.copyOf(headerRead))
                        } else {
                            DetectedImageType.OTHER
                        }

                        if (type.isValidImage) {
                            imageCount++
                            val isBetterCover = firstImageEntryName == null ||
                                NaturalSortComparator.compare(name, firstImageEntryName) < 0
                            if (isBetterCover) {
                                // Read remaining bytes for the cover image (bounded to 20 MB)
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
            } ?: run { archiveError = true }
        } catch (_: Exception) {
            archiveError = true
        }

        if (firstImageBytes != null) {
            saveSampledCover(firstImageBytes!!, coverFile, targetWidth = 300)
        }

        val resolvedPageCount = imageCount.takeIf { it > 0 } ?: (comicInfo?.pageCount ?: 0)
        val status = when {
            archiveError || resolvedPageCount <= 0 -> LibraryFileStatus.FAILED
            fileType == LibraryFileType.ZIP -> LibraryFileStatus.AWAITING_CONVERSION
            comicInfo != null -> LibraryFileStatus.READY_TO_READ
            else -> LibraryFileStatus.NEEDS_VALIDATION
        }
        writeMetaCache(metaFile, comicInfo, resolvedPageCount, status)

        return CbzChapterItem(
            documentUri = doc.uri,
            sourceTreeUri = sourceTreeUri,
            seriesFolder = seriesFolder,
            fileName = doc.displayName,
            chapterKey = chapterKey,
            sizeBytes = doc.sizeBytes,
            lastModifiedMs = doc.lastModifiedMs,
            coverCacheFile = if (coverFile.exists()) coverFile else null,
            comicInfo = comicInfo,
            pageCount = resolvedPageCount,
            fileType = fileType,
            fileStatus = status,
        )
    }

    private fun inspectPdfWithCache(
        context: Context,
        doc: SafDocEntry,
        sourceTreeUri: String,
        seriesFolder: String,
        chapterKey: String,
        coverFile: File,
        metaFile: File,
    ): CbzChapterItem {
        var pageCount = 0
        var pdfFailed = false
        val tempPdf = File(coverFile.parentFile ?: context.cacheDir, "tmp_${coverFile.nameWithoutExtension}.pdf")
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            context.contentResolver.openInputStream(doc.uri)?.use { input ->
                BufferedOutputStream(FileOutputStream(tempPdf)).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            } ?: run { pdfFailed = true }

            if (!pdfFailed && tempPdf.exists() && tempPdf.length() > 0L) {
                pfd = ParcelFileDescriptor.open(tempPdf, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                pageCount = renderer.pageCount
                if (pageCount > 0) {
                    val page = renderer.openPage(0)
                    try {
                        val scale = (300f / page.width.coerceAtLeast(1)).coerceIn(0.25f, 2f)
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        FileOutputStream(coverFile).use { out ->
                            bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                        }
                        bmp.recycle()
                    } finally {
                        page.close()
                    }
                } else {
                    pdfFailed = true
                }
            } else {
                pdfFailed = true
            }
        } catch (_: Throwable) {
            pdfFailed = true
            coverFile.delete()
        } finally {
            try {
                renderer?.close()
            } catch (_: Throwable) {
            }
            try {
                pfd?.close()
            } catch (_: Throwable) {
            }
            tempPdf.delete()
        }

        val status = if (pdfFailed) LibraryFileStatus.FAILED else LibraryFileStatus.AWAITING_CONVERSION
        writeMetaCache(metaFile, null, pageCount, status)
        return CbzChapterItem(
            documentUri = doc.uri,
            sourceTreeUri = sourceTreeUri,
            seriesFolder = seriesFolder,
            fileName = doc.displayName,
            chapterKey = chapterKey,
            sizeBytes = doc.sizeBytes,
            lastModifiedMs = doc.lastModifiedMs,
            coverCacheFile = if (coverFile.exists()) coverFile else null,
            comicInfo = null,
            pageCount = pageCount,
            fileType = LibraryFileType.PDF,
            fileStatus = status,
        )
    }

    private fun resolveStatus(
        fileType: LibraryFileType,
        meta: ComicInfoMetadata?,
        pageCount: Int,
    ): LibraryFileStatus = when {
        pageCount <= 0 -> LibraryFileStatus.FAILED
        fileType == LibraryFileType.ZIP || fileType == LibraryFileType.PDF ->
            LibraryFileStatus.AWAITING_CONVERSION
        meta != null -> LibraryFileStatus.READY_TO_READ
        else -> LibraryFileStatus.NEEDS_VALIDATION
    }

    private fun saveSampledCover(rawBytes: ByteArray, destFile: File, targetWidth: Int) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return

            var sample = 1
            while (bounds.outWidth / sample > targetWidth * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts) ?: return
            FileOutputStream(destFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            bmp.recycle()
        } catch (_: Exception) {
            destFile.delete()
        }
    }

    private fun writeMetaCache(
        file: File,
        meta: ComicInfoMetadata?,
        pageCount: Int,
        status: LibraryFileStatus,
    ) {
        try {
            val props = Properties()
            props["pageCount"] = pageCount.toString()
            props["status"] = status.name
            if (meta != null) {
                props["hasMeta"] = "1"
                props["series"] = meta.series
                props["number"] = meta.number
                props["title"] = meta.title
                props["tags"] = meta.tags
                props["genre"] = meta.genre
                props["seriesGroup"] = meta.seriesGroup
                props["rtl"] = meta.rightToLeft.toString()
                props["lang"] = meta.languageIso
                props["web"] = meta.web
                props["volume"] = meta.volume
                props["writer"] = meta.writer
                props["summary"] = meta.summary
            } else {
                props["hasMeta"] = "0"
            }
            file.outputStream().use { props.store(it, null) }
        } catch (_: Exception) {
        }
    }

    private fun readMetaCache(file: File): Triple<ComicInfoMetadata?, Int, LibraryFileStatus?>? {
        return try {
            val props = Properties()
            file.inputStream().use { props.load(it) }
            val pageCount = props.getProperty("pageCount")?.toIntOrNull() ?: 0
            val status = props.getProperty("status")?.let { raw ->
                LibraryFileStatus.entries.firstOrNull { it.name == raw }
            }
            val hasMeta = props.getProperty("hasMeta") == "1"
            val meta = if (hasMeta) {
                ComicInfoMetadata(
                    series = props.getProperty("series").orEmpty(),
                    number = props.getProperty("number").orEmpty(),
                    title = props.getProperty("title").orEmpty(),
                    tags = props.getProperty("tags").orEmpty(),
                    genre = props.getProperty("genre").orEmpty(),
                    seriesGroup = props.getProperty("seriesGroup").orEmpty(),
                    rightToLeft = props.getProperty("rtl")?.toBooleanStrictOrNull() ?: true,
                    languageIso = props.getProperty("lang").orEmpty().ifBlank { "th" },
                    web = props.getProperty("web").orEmpty(),
                    volume = props.getProperty("volume").orEmpty(),
                    writer = props.getProperty("writer").orEmpty(),
                    summary = props.getProperty("summary").orEmpty(),
                    pageCount = pageCount,
                )
            } else {
                null
            }
            Triple(meta, pageCount, status)
        } catch (_: Exception) {
            null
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
}
