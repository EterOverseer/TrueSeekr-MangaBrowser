package com.example.manga

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.util.Locale

enum class ConflictResolution {
    REPLACE,
    KEEP_BOTH,
    CANCEL,
}

sealed interface SafSaveResult {
    data class Success(
        val documentUri: Uri,
        val displayName: String,
        val verifiedSizeBytes: Long,
    ) : SafSaveResult

    data class Conflict(
        val existingUri: Uri,
        val proposedFileName: String,
        val folderDocUri: Uri,
    ) : SafSaveResult

    data class AlreadyExists(
        val existingUri: Uri,
        val relativePath: String,
    ) : SafSaveResult

    data object MissingPermission : SafSaveResult
    data class Error(val reason: String) : SafSaveResult
}

data class SafRecursiveCbzEntry(
    val documentUri: Uri,
    val parentDocUri: Uri,
    val parentFolderName: String,
    val ancestorDirUris: List<Uri>,
    val fileName: String,
    val relativePath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
)

object SafLibrarySaver {

    fun persistTreePermission(context: Context, treeUri: Uri): Boolean {
        return try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun persistReadTreePermission(context: Context, treeUri: Uri): Boolean {
        return try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
            true
        } catch (_: Throwable) {
            try {
                context.contentResolver.persistedUriPermissions.any {
                    it.uri == treeUri && it.isReadPermission
                }
            } catch (_: Throwable) {
                false
            }
        }
    }

    /** Returns the selected directory ID even when [uri] points to a child under a granted tree URI. */
    fun directoryDocumentId(uri: Uri): String = try {
        DocumentsContract.getDocumentId(uri).ifBlank { DocumentsContract.getTreeDocumentId(uri) }
    } catch (_: Throwable) {
        DocumentsContract.getTreeDocumentId(uri)
    }

    private fun findPersistedTreeGrant(
        context: Context,
        requestedUri: Uri,
        requireWrite: Boolean,
    ): Uri? {
        val rootTreeId = DocumentsContract.getTreeDocumentId(requestedUri)
        return context.contentResolver.persistedUriPermissions.firstOrNull { permission ->
            permission.uri.authority == requestedUri.authority &&
                permission.isReadPermission &&
                (!requireWrite || permission.isWritePermission) &&
                runCatching { DocumentsContract.getTreeDocumentId(permission.uri) == rootTreeId }.getOrDefault(false)
        }?.uri
    }

    fun hasValidTreePermission(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return false
        return try {
            val requestedUri = Uri.parse(uriString)
            val grantedTreeUri = findPersistedTreeGrant(context, requestedUri, requireWrite = true) ?: return false
            val targetDocId = directoryDocumentId(requestedUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(grantedTreeUri, targetDocId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { cursor -> cursor.moveToFirst() } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    fun hasReadTreePermission(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return false
        return try {
            val requestedUri = Uri.parse(uriString)
            val grantedTreeUri = findPersistedTreeGrant(context, requestedUri, requireWrite = false) ?: return false
            val targetDocId = directoryDocumentId(requestedUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(grantedTreeUri, targetDocId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { cursor -> cursor.moveToFirst() } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Finds an existing child directory by its preferred name or aliases, or creates the
     * preferred name when none exists. The returned URI remains under the original tree grant.
     */
    fun ensureSubdirectoryTreeUri(
        context: Context,
        parentTreeUri: Uri,
        preferredName: String,
        aliases: Set<String> = emptySet(),
    ): Uri? {
        if (preferredName.isBlank()) return null
        val parentDocId = directoryDocumentId(parentTreeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(parentTreeUri, parentDocId)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(parentTreeUri, parentDocId)
        val acceptedNames = (aliases + preferredName).map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.lowercase(Locale.ROOT) }
            .toSet()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        var existingId: String? = null
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                if (idIdx < 0 || nameIdx < 0 || mimeIdx < 0) continue
                if (cursor.getString(mimeIdx) != DocumentsContract.Document.MIME_TYPE_DIR) continue
                val name = cursor.getString(nameIdx)?.trim().orEmpty()
                if (name.lowercase(Locale.ROOT) !in acceptedNames) continue
                existingId = cursor.getString(idIdx)
                if (name.equals(preferredName, ignoreCase = true)) break
            }
        }
        val childDocId = existingId ?: try {
            val created = DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                preferredName,
            ) ?: return null
            DocumentsContract.getDocumentId(created)
        } catch (_: Throwable) {
            return null
        }
        return runCatching {
            DocumentsContract.buildDocumentUriUsingTree(parentTreeUri, childDocId)
        }.getOrNull()
    }

    fun suggestFolderDisplayName(context: Context, treeUri: Uri): String {
        return try {
            val docId = directoryDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val queried = queryDocumentDisplayName(context, docUri).trim()
            if (queried.isNotEmpty()) return queried
            docId.substringAfter(':', docId)
                .trimEnd('/')
                .substringAfterLast('/')
                .trim()
                .ifBlank { "โฟลเดอร์ใหม่" }
        } catch (_: Throwable) {
            "โฟลเดอร์ใหม่"
        }
    }

    fun formatTreeDisplayName(context: Context, uriString: String): String {
        if (uriString.isBlank()) return ""
        return try {
            val selectedUri = Uri.parse(uriString)
            val docId = directoryDocumentId(selectedUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(selectedUri, docId)
            queryDocumentDisplayName(context, docUri).trim().ifBlank {
                docId.substringAfter(':', docId).trimEnd('/').substringAfterLast('/')
            }
        } catch (_: Throwable) {
            uriString
        }
    }

    suspend fun saveTempCbzToLibrary(
        context: Context,
        tempCbzFile: File,
        libraryTreeUriString: String,
        seriesName: String,
        chapterNumber: String,
        conflictResolution: ConflictResolution? = null,
        allowEmptyNumber: Boolean = false,
    ): SafSaveResult = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, libraryTreeUriString)) {
            return@withContext SafSaveResult.MissingPermission
        }
        if (!tempCbzFile.exists() || tempCbzFile.length() <= 0L) {
            return@withContext SafSaveResult.Error("Temporary CBZ file is missing")
        }

        val rootTreeUri = Uri.parse(libraryTreeUriString)
        val cleanSeries = MangaMetadataUtils.sanitizeFilename(seriesName, fallback = "Manga")
        val folderDocUri = findOrCreateSubfolder(context, rootTreeUri, cleanSeries)
            ?: return@withContext SafSaveResult.Error("Cannot create series folder")

        val baseFileName = if (allowEmptyNumber) {
            MangaMetadataUtils.buildOptionalChapterFileName(seriesName, chapterNumber)
        } else {
            MangaMetadataUtils.buildChapterFileName(seriesName, chapterNumber)
        }
        val existingUri = findChildDocument(context, rootTreeUri, folderDocUri, baseFileName)

        if (existingUri != null && conflictResolution == null) {
            return@withContext SafSaveResult.Conflict(
                existingUri = existingUri,
                proposedFileName = baseFileName,
                folderDocUri = folderDocUri,
            )
        }

        if (conflictResolution == ConflictResolution.CANCEL) {
            return@withContext SafSaveResult.Error("Cancelled")
        }

        val targetUri: Uri
        val targetDisplayName: String

        if (existingUri != null && conflictResolution == ConflictResolution.REPLACE) {
            // Delete and recreate to guarantee clean exact size and no stale trailing bytes
            val deleted = try {
                DocumentsContract.deleteDocument(context.contentResolver, existingUri)
            } catch (_: Exception) {
                false
            }
            if (deleted) {
                targetDisplayName = baseFileName
                targetUri = createCbzDocument(context, folderDocUri, targetDisplayName)
                    ?: return@withContext SafSaveResult.Error("Failed to create replacement CBZ")
            } else {
                targetDisplayName = baseFileName
                targetUri = existingUri
            }
        } else if (existingUri != null && conflictResolution == ConflictResolution.KEEP_BOTH) {
            targetDisplayName = findNextAvailableFileName(
                context = context,
                rootTreeUri = rootTreeUri,
                folderDocUri = folderDocUri,
                seriesName = seriesName,
                chapterNumber = chapterNumber,
            )
            targetUri = createCbzDocument(context, folderDocUri, targetDisplayName)
                ?: return@withContext SafSaveResult.Error("Failed to create CBZ file")
        } else {
            targetDisplayName = baseFileName
            targetUri = createCbzDocument(context, folderDocUri, targetDisplayName)
                ?: return@withContext SafSaveResult.Error("Failed to create CBZ file")
        }

        try {
            val writeMode = if (existingUri != null && conflictResolution == ConflictResolution.REPLACE && targetUri == existingUri) {
                "wt"
            } else {
                "w"
            }
            context.contentResolver.openOutputStream(targetUri, writeMode)?.use { out ->
                BufferedInputStream(tempCbzFile.inputStream()).use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        out.write(buffer, 0, n)
                    }
                    out.flush()
                }
            } ?: return@withContext SafSaveResult.Error("Cannot open destination output stream")

            val expectedSize = tempCbzFile.length()
            val actualSize = queryDocumentSize(context, targetUri)
            if (actualSize != expectedSize) {
                return@withContext SafSaveResult.Error(
                    "Size verification failed (expected $expectedSize, got $actualSize)",
                )
            }

            SafSaveResult.Success(
                documentUri = targetUri,
                displayName = "$cleanSeries/$targetDisplayName",
                verifiedSizeBytes = actualSize,
            )
        } catch (e: Exception) {
            SafSaveResult.Error(e.message ?: "Failed to write CBZ to library")
        }
    }

    suspend fun findExistingSubfolderDisplayName(
        context: Context,
        outputTreeUriString: String,
        seriesName: String,
    ): String? = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, outputTreeUriString)) return@withContext null
        val rootTreeUri = Uri.parse(outputTreeUriString)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(
            rootTreeUri,
            directoryDocumentId(rootTreeUri),
        )
        val cleanSeries = MangaMetadataUtils.sanitizeFilename(seriesName, fallback = "Manga")
        findMatchingSubfolder(context, rootTreeUri, rootDocUri, cleanSeries)?.second
    }

    suspend fun findExistingTargetRelativePath(
        context: Context,
        outputTreeUriString: String,
        seriesName: String,
        chapterNumber: String?,
    ): String? = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, outputTreeUriString)) return@withContext null
        val rootTreeUri = Uri.parse(outputTreeUriString)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(
            rootTreeUri,
            directoryDocumentId(rootTreeUri),
        )
        val cleanSeries = MangaMetadataUtils.sanitizeFilename(seriesName, fallback = "Manga")
        val (folderDocUri, matchedFolderName) = findMatchingSubfolder(
            context = context,
            rootTreeUri = rootTreeUri,
            parentDocUri = rootDocUri,
            seriesName = cleanSeries,
        ) ?: return@withContext null
        val targetFileName = MangaMetadataUtils.buildOptionalChapterFileName(matchedFolderName, chapterNumber)
        val existing = findChildDocumentIgnoreCase(context, rootTreeUri, folderDocUri, targetFileName)
        if (existing != null) "$matchedFolderName/${existing.second}" else null
    }

    suspend fun saveTempCbzNoOverwrite(
        context: Context,
        tempCbzFile: File,
        outputTreeUriString: String,
        seriesName: String,
        chapterNumber: String?,
        expectedPageCount: Int,
    ): SafSaveResult = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, outputTreeUriString)) {
            return@withContext SafSaveResult.MissingPermission
        }
        if (!tempCbzFile.exists() || tempCbzFile.length() <= 0L) {
            return@withContext SafSaveResult.Error("Temporary CBZ file is missing")
        }

        val rootTreeUri = Uri.parse(outputTreeUriString)
        val cleanSeries = MangaMetadataUtils.sanitizeFilename(seriesName, fallback = "Manga")
        val folderDocUri = findOrCreateSubfolder(context, rootTreeUri, cleanSeries)
            ?: return@withContext SafSaveResult.Error("Cannot create series folder")

        val targetFileName = MangaMetadataUtils.buildOptionalChapterFileName(seriesName, chapterNumber)
        val existing = findChildDocumentIgnoreCase(context, rootTreeUri, folderDocUri, targetFileName)
        if (existing != null) {
            return@withContext SafSaveResult.AlreadyExists(
                existingUri = existing.first,
                relativePath = "$cleanSeries/${existing.second}",
            )
        }

        val targetUri = createCbzDocument(context, folderDocUri, targetFileName)
            ?: return@withContext SafSaveResult.Error("Failed to create CBZ file")

        val verifiedSize = tryWriteAndVerifyUri(
            context = context,
            targetUri = targetUri,
            sourceFile = tempCbzFile,
            writeMode = "w",
            expectedPageCount = expectedPageCount,
        )
        if (verifiedSize == null) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, targetUri)
            } catch (_: Exception) {
            }
            return@withContext SafSaveResult.Error("Failed to verify copied CBZ in destination folder")
        }

        SafSaveResult.Success(
            documentUri = targetUri,
            displayName = "$cleanSeries/$targetFileName",
            verifiedSizeBytes = verifiedSize,
        )
    }

    private fun findOrCreateSubfolder(
        context: Context,
        rootTreeUri: Uri,
        folderName: String,
    ): Uri? {
        val rootDocId = directoryDocumentId(rootTreeUri)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, rootDocId)
        val existing = findMatchingSubfolder(context, rootTreeUri, rootDocUri, folderName)?.first
        if (existing != null) return existing
        return try {
            DocumentsContract.createDocument(
                context.contentResolver,
                rootDocUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                folderName,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun findMatchingSubfolder(
        context: Context,
        rootTreeUri: Uri,
        parentDocUri: Uri,
        seriesName: String,
    ): Pair<Uri, String>? {
        val parentDocId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
        val targetKey = MangaMetadataUtils.normalizeSeriesKey(seriesName)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        var normalizedMatch: Pair<Uri, String>? = null
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                if (idIdx < 0 || nameIdx < 0) continue
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                if (mime != DocumentsContract.Document.MIME_TYPE_DIR) continue
                val name = cursor.getString(nameIdx) ?: continue
                val docId = cursor.getString(idIdx) ?: continue
                val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId)
                if (name == seriesName) {
                    return docUri to name
                }
                if (normalizedMatch == null &&
                    MangaMetadataUtils.normalizeSeriesKey(name) == targetKey
                ) {
                    normalizedMatch = docUri to name
                }
            }
        }
        return normalizedMatch
    }

    private fun findChildDocumentIgnoreCase(
        context: Context,
        rootTreeUri: Uri,
        parentDocUri: Uri,
        displayName: String,
    ): Pair<Uri, String>? {
        val parentDocId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        var ignoreCaseMatch: Pair<Uri, String>? = null
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                if (idIdx < 0 || nameIdx < 0) continue
                val name = cursor.getString(nameIdx) ?: continue
                val docId = cursor.getString(idIdx) ?: continue
                val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId)
                if (name == displayName) {
                    return docUri to name
                }
                if (ignoreCaseMatch == null && name.equals(displayName, ignoreCase = true)) {
                    ignoreCaseMatch = docUri to name
                }
            }
        }
        return ignoreCaseMatch
    }

    private fun findChildDocument(
        context: Context,
        rootTreeUri: Uri,
        parentDocUri: Uri,
        displayName: String,
    ): Uri? {
        val parentDocId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                if (idIdx < 0 || nameIdx < 0) continue
                val name = cursor.getString(nameIdx)
                if (name == displayName) {
                    val docId = cursor.getString(idIdx)
                    return DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId)
                }
            }
        }
        return null
    }

    private fun findNextAvailableFileName(
        context: Context,
        rootTreeUri: Uri,
        folderDocUri: Uri,
        seriesName: String,
        chapterNumber: String,
    ): String {
        for (idx in 2..999) {
            val candidate = MangaMetadataUtils.buildChapterFileName(
                series = seriesName,
                number = chapterNumber,
                duplicateIndex = idx,
            )
            if (findChildDocument(context, rootTreeUri, folderDocUri, candidate) == null) {
                return candidate
            }
        }
        return MangaMetadataUtils.buildChapterFileName(
            series = seriesName,
            number = chapterNumber,
            duplicateIndex = (System.currentTimeMillis() % 10000).toInt(),
        )
    }

    private fun createCbzDocument(
        context: Context,
        folderDocUri: Uri,
        fileName: String,
    ): Uri? {
        return try {
            DocumentsContract.createDocument(
                context.contentResolver,
                folderDocUri,
                "application/vnd.comicbook+zip",
                fileName,
            )
        } catch (_: Exception) {
            try {
                DocumentsContract.createDocument(
                    context.contentResolver,
                    folderDocUri,
                    "application/octet-stream",
                    fileName,
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    fun queryDocumentDisplayName(context: Context, docUri: Uri): String {
        return try {
            context.contentResolver.query(
                docUri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx).orEmpty() else ""
                } else {
                    ""
                }
            } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun replaceExistingCbzAndVerify(
        context: Context,
        tempCbzFile: File,
        backupOldFile: File?,
        oldDocumentUri: Uri,
        oldRelativePath: String,
        oldSeriesFolder: String,
        libraryTreeUriString: String,
        newSeriesName: String,
        newChapterNumber: String,
        expectedPageCount: Int,
        conflictResolution: ConflictResolution? = null,
        allowEmptyNumber: Boolean = true,
        overrideFileName: String? = null,
        overrideSeriesFolder: String? = null,
        noOverwriteTargetFile: Boolean = false,
    ): SafSaveResult = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, libraryTreeUriString)) {
            return@withContext SafSaveResult.MissingPermission
        }
        if (!tempCbzFile.exists() || tempCbzFile.length() <= 0L) {
            return@withContext SafSaveResult.Error("Temporary CBZ file is missing")
        }

        val cleanSeries = overrideSeriesFolder ?: MangaMetadataUtils.sanitizeFilename(
            newSeriesName,
            fallback = "Manga",
        )
        val targetFileName = overrideFileName?.takeIf { it.isNotBlank() } ?: if (allowEmptyNumber) {
            MangaMetadataUtils.buildOptionalChapterFileName(newSeriesName, newChapterNumber)
        } else {
            MangaMetadataUtils.buildChapterFileName(newSeriesName, newChapterNumber)
        }
        val newRelativePath = if (cleanSeries.isBlank()) {
            targetFileName
        } else {
            "$cleanSeries/$targetFileName"
        }

        val rootTreeUri = Uri.parse(libraryTreeUriString)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(
            rootTreeUri,
            directoryDocumentId(rootTreeUri),
        )
        val targetFolderDocUri = if (cleanSeries.isBlank()) {
            rootDocUri
        } else {
            findOrCreateSubfolder(context, rootTreeUri, cleanSeries)
                ?: return@withContext SafSaveResult.Error("Cannot access series folder")
        }

        if (newRelativePath == oldRelativePath) {
            // Same target path: replace old file in-place (with verification and backup fallback)
            val wroteDirect = tryWriteAndVerifyUri(
                context = context,
                targetUri = oldDocumentUri,
                sourceFile = tempCbzFile,
                writeMode = "wt",
                expectedPageCount = expectedPageCount,
            )
            if (wroteDirect != null) {
                return@withContext SafSaveResult.Success(
                    documentUri = oldDocumentUri,
                    displayName = newRelativePath,
                    verifiedSizeBytes = wroteDirect,
                )
            }

            // Fallback if provider doesn't support "wt": recreate inside series folder
            val deletedOld = try {
                DocumentsContract.deleteDocument(context.contentResolver, oldDocumentUri)
            } catch (_: Exception) {
                false
            }
            if (!deletedOld) {
                return@withContext SafSaveResult.Error("Cannot overwrite existing CBZ file")
            }

            val recreatedUri = createCbzDocument(context, targetFolderDocUri, targetFileName)
            if (recreatedUri != null) {
                val verifiedSize = tryWriteAndVerifyUri(
                    context = context,
                    targetUri = recreatedUri,
                    sourceFile = tempCbzFile,
                    writeMode = "w",
                    expectedPageCount = expectedPageCount,
                )
                if (verifiedSize != null) {
                    return@withContext SafSaveResult.Success(
                        documentUri = recreatedUri,
                        displayName = newRelativePath,
                        verifiedSizeBytes = verifiedSize,
                    )
                }
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, recreatedUri)
                } catch (_: Exception) {
                }
            }

            if (backupOldFile != null && backupOldFile.exists()) {
                val restoreUri = createCbzDocument(context, targetFolderDocUri, targetFileName)
                if (restoreUri != null) {
                    copyFileToUri(context, backupOldFile, restoreUri, "w")
                }
            }
            return@withContext SafSaveResult.Error("Failed to replace existing CBZ")
        }

        if (noOverwriteTargetFile) {
            val existing = findChildDocumentIgnoreCase(context, rootTreeUri, targetFolderDocUri, targetFileName)
            if (existing != null && existing.first != oldDocumentUri) {
                val conflictRel = if (cleanSeries.isBlank()) existing.second else "$cleanSeries/${existing.second}"
                return@withContext SafSaveResult.AlreadyExists(
                    existingUri = existing.first,
                    relativePath = conflictRel,
                )
            }
            val newUri = createCbzDocument(context, targetFolderDocUri, targetFileName)
                ?: return@withContext SafSaveResult.Error("Failed to create CBZ file")
            val verifiedSize = tryWriteAndVerifyUri(
                context = context,
                targetUri = newUri,
                sourceFile = tempCbzFile,
                writeMode = "w",
                expectedPageCount = expectedPageCount,
            )
            if (verifiedSize == null) {
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, newUri)
                } catch (_: Exception) {
                }
                return@withContext SafSaveResult.Error("Saved CBZ verification failed")
            }
            if (newUri != oldDocumentUri) {
                try {
                    val deleted = DocumentsContract.deleteDocument(context.contentResolver, oldDocumentUri)
                    if (deleted && oldSeriesFolder.isNotBlank() && oldSeriesFolder != cleanSeries) {
                        deleteSubfolderIfEmpty(
                            context = context,
                            rootTreeUri = rootTreeUri,
                            folderName = oldSeriesFolder,
                        )
                    }
                } catch (_: Exception) {
                }
            }
            return@withContext SafSaveResult.Success(
                documentUri = newUri,
                displayName = newRelativePath,
                verifiedSizeBytes = verifiedSize,
            )
        }

        // Destination series/number changed without custom filename override
        val existingUri = findChildDocument(context, rootTreeUri, targetFolderDocUri, targetFileName)
        if (existingUri != null && existingUri != oldDocumentUri && conflictResolution == null) {
            return@withContext SafSaveResult.Conflict(
                existingUri = existingUri,
                proposedFileName = targetFileName,
                folderDocUri = targetFolderDocUri,
            )
        }
        if (conflictResolution == ConflictResolution.CANCEL) {
            return@withContext SafSaveResult.Error("Cancelled")
        }

        val resolvedFileName: String
        val resolvedUri: Uri
        val writeMode: String
        if (existingUri != null && existingUri != oldDocumentUri && conflictResolution == ConflictResolution.REPLACE) {
            val deleted = try {
                DocumentsContract.deleteDocument(context.contentResolver, existingUri)
            } catch (_: Exception) {
                false
            }
            if (deleted) {
                resolvedFileName = targetFileName
                resolvedUri = createCbzDocument(context, targetFolderDocUri, resolvedFileName)
                    ?: return@withContext SafSaveResult.Error("Failed to create replacement CBZ")
                writeMode = "w"
            } else {
                resolvedFileName = targetFileName
                resolvedUri = existingUri
                writeMode = "wt"
            }
        } else if (existingUri != null && existingUri != oldDocumentUri && conflictResolution == ConflictResolution.KEEP_BOTH) {
            resolvedFileName = findNextAvailableFileName(
                context = context,
                rootTreeUri = rootTreeUri,
                folderDocUri = targetFolderDocUri,
                seriesName = newSeriesName,
                chapterNumber = newChapterNumber,
            )
            resolvedUri = createCbzDocument(context, targetFolderDocUri, resolvedFileName)
                ?: return@withContext SafSaveResult.Error("Failed to create CBZ file")
            writeMode = "w"
        } else {
            resolvedFileName = targetFileName
            resolvedUri = createCbzDocument(context, targetFolderDocUri, resolvedFileName)
                ?: return@withContext SafSaveResult.Error("Failed to create CBZ file")
            writeMode = "w"
        }

        val verifiedSize = tryWriteAndVerifyUri(
            context = context,
            targetUri = resolvedUri,
            sourceFile = tempCbzFile,
            writeMode = writeMode,
            expectedPageCount = expectedPageCount,
        )
        if (verifiedSize == null) {
            if (resolvedUri != existingUri) {
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, resolvedUri)
                } catch (_: Exception) {
                }
            }
            return@withContext SafSaveResult.Error("Saved CBZ verification failed")
        }

        if (resolvedUri != oldDocumentUri) {
            try {
                val deleted = DocumentsContract.deleteDocument(context.contentResolver, oldDocumentUri)
                if (deleted && oldSeriesFolder.isNotBlank() && oldSeriesFolder != cleanSeries) {
                    deleteSubfolderIfEmpty(
                        context = context,
                        rootTreeUri = rootTreeUri,
                        folderName = oldSeriesFolder,
                    )
                }
            } catch (_: Exception) {
            }
        }

        val finalDisplayPath = if (cleanSeries.isBlank()) {
            resolvedFileName
        } else {
            "$cleanSeries/$resolvedFileName"
        }
        SafSaveResult.Success(
            documentUri = resolvedUri,
            displayName = finalDisplayPath,
            verifiedSizeBytes = verifiedSize,
        )
    }

    suspend fun moveOrReplaceCbzNoOverwrite(
        context: Context,
        tempCbzFile: File,
        backupOldFile: File?,
        oldDocumentUri: Uri,
        oldRelativePath: String,
        oldSeriesFolder: String,
        libraryTreeUriString: String,
        newSeriesName: String,
        chapterNumber: String?,
        renameAndMove: Boolean,
        expectedPageCount: Int,
        overrideFileName: String? = null,
    ): SafSaveResult = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, libraryTreeUriString)) {
            return@withContext SafSaveResult.MissingPermission
        }
        if (!tempCbzFile.exists() || tempCbzFile.length() <= 0L) {
            return@withContext SafSaveResult.Error("Temporary CBZ file is missing")
        }

        if (!renameAndMove) {
            // Keep exact path/filename, rewrite in place via temp verification
            val existingRelative = oldRelativePath
            val wroteDirect = tryWriteAndVerifyUri(
                context = context,
                targetUri = oldDocumentUri,
                sourceFile = tempCbzFile,
                writeMode = "wt",
                expectedPageCount = expectedPageCount,
            )
            if (wroteDirect != null) {
                return@withContext SafSaveResult.Success(
                    documentUri = oldDocumentUri,
                    displayName = existingRelative,
                    verifiedSizeBytes = wroteDirect,
                )
            }
            val rootTreeUri = Uri.parse(libraryTreeUriString)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(
                rootTreeUri,
                directoryDocumentId(rootTreeUri),
            )
            val folderDocUri = if (oldSeriesFolder.isBlank()) {
                rootDocUri
            } else {
                findOrCreateSubfolder(context, rootTreeUri, oldSeriesFolder)
                    ?: return@withContext SafSaveResult.Error("Cannot access series folder")
            }
            val oldFileName = existingRelative.substringAfterLast('/')
            val deletedOld = try {
                DocumentsContract.deleteDocument(context.contentResolver, oldDocumentUri)
            } catch (_: Exception) {
                false
            }
            if (!deletedOld) {
                return@withContext SafSaveResult.Error("Cannot overwrite existing CBZ file")
            }
            val recreatedUri = createCbzDocument(context, folderDocUri, oldFileName)
            if (recreatedUri != null) {
                val verifiedSize = tryWriteAndVerifyUri(
                    context = context,
                    targetUri = recreatedUri,
                    sourceFile = tempCbzFile,
                    writeMode = "w",
                    expectedPageCount = expectedPageCount,
                )
                if (verifiedSize != null) {
                    return@withContext SafSaveResult.Success(
                        documentUri = recreatedUri,
                        displayName = existingRelative,
                        verifiedSizeBytes = verifiedSize,
                    )
                }
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, recreatedUri)
                } catch (_: Exception) {
                }
            }
            if (backupOldFile != null && backupOldFile.exists()) {
                val restoreUri = createCbzDocument(context, folderDocUri, oldFileName)
                if (restoreUri != null) {
                    copyFileToUri(context, backupOldFile, restoreUri, "w")
                }
            }
            return@withContext SafSaveResult.Error("Failed to replace existing CBZ")
        }

        // Rename/move path: never overwrite!
        val cleanSeries = MangaMetadataUtils.sanitizeFilename(newSeriesName, fallback = "Manga")
        val targetFileName = overrideFileName?.takeIf { it.isNotBlank() }
            ?: MangaMetadataUtils.buildOptionalChapterFileName(newSeriesName, chapterNumber)
        val newRelativePath = "$cleanSeries/$targetFileName"

        if (newRelativePath == oldRelativePath) {
            return@withContext moveOrReplaceCbzNoOverwrite(
                context = context,
                tempCbzFile = tempCbzFile,
                backupOldFile = backupOldFile,
                oldDocumentUri = oldDocumentUri,
                oldRelativePath = oldRelativePath,
                oldSeriesFolder = oldSeriesFolder,
                libraryTreeUriString = libraryTreeUriString,
                newSeriesName = newSeriesName,
                chapterNumber = chapterNumber,
                renameAndMove = false,
                expectedPageCount = expectedPageCount,
                overrideFileName = overrideFileName,
            )
        }

        val rootTreeUri = Uri.parse(libraryTreeUriString)
        val folderDocUri = findOrCreateSubfolder(context, rootTreeUri, cleanSeries)
            ?: return@withContext SafSaveResult.Error("Cannot create target series folder")
        val existingTarget = findChildDocumentIgnoreCase(context, rootTreeUri, folderDocUri, targetFileName)
        if (existingTarget != null && existingTarget.first != oldDocumentUri) {
            return@withContext SafSaveResult.AlreadyExists(
                existingUri = existingTarget.first,
                relativePath = "$cleanSeries/${existingTarget.second}",
            )
        }

        val newUri = createCbzDocument(context, folderDocUri, targetFileName)
            ?: return@withContext SafSaveResult.Error("Cannot create target CBZ file")
        val verifiedSize = tryWriteAndVerifyUri(
            context = context,
            targetUri = newUri,
            sourceFile = tempCbzFile,
            writeMode = "w",
            expectedPageCount = expectedPageCount,
        )
        if (verifiedSize == null) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, newUri)
            } catch (_: Exception) {
            }
            return@withContext SafSaveResult.Error("Saved CBZ verification failed")
        }

        if (newUri != oldDocumentUri) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, oldDocumentUri)
            } catch (_: Exception) {
            }
        }

        SafSaveResult.Success(
            documentUri = newUri,
            displayName = newRelativePath,
            verifiedSizeBytes = verifiedSize,
        )
    }

    suspend fun listRootSubfoldersByKey(
        context: Context,
        treeUriString: String,
    ): Map<String, String> = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, treeUriString)) return@withContext emptyMap()
        val rootTreeUri = Uri.parse(treeUriString)
        val rootDocId = directoryDocumentId(rootTreeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, rootDocId)
        val result = linkedMapOf<String, String>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                if (nameIdx < 0) continue
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                if (mime != DocumentsContract.Document.MIME_TYPE_DIR) continue
                val name = cursor.getString(nameIdx) ?: continue
                val key = MangaMetadataUtils.normalizeSeriesKey(name)
                if (key.isNotEmpty()) {
                    result.putIfAbsent(key, name)
                }
            }
        }
        result
    }

    suspend fun walkCbzFilesRecursively(
        context: Context,
        treeUriString: String,
    ): List<SafRecursiveCbzEntry> = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, treeUriString)) return@withContext emptyList()
        val rootTreeUri = Uri.parse(treeUriString)
        val rootDocId = directoryDocumentId(rootTreeUri)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, rootDocId)
        val visitedDirs = HashSet<String>()
        val results = mutableListOf<SafRecursiveCbzEntry>()

        fun recurse(
            dirUri: Uri,
            dirDocId: String,
            relativePrefix: String,
            parentFolderName: String,
            ancestors: List<Uri>,
        ) {
            if (!visitedDirs.add(dirDocId)) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, dirDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (cursor.moveToNext()) {
                    if (idIdx < 0 || nameIdx < 0) continue
                    val childId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, childId)
                    val relPath = if (relativePrefix.isEmpty()) name else "$relativePrefix/$name"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        recurse(
                            dirUri = childUri,
                            dirDocId = childId,
                            relativePrefix = relPath,
                            parentFolderName = name,
                            ancestors = ancestors + childUri,
                        )
                    } else if (name.lowercase(java.util.Locale.US).endsWith(".cbz")) {
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                        results.add(
                            SafRecursiveCbzEntry(
                                documentUri = childUri,
                                parentDocUri = dirUri,
                                parentFolderName = parentFolderName,
                                ancestorDirUris = ancestors,
                                fileName = name,
                                relativePath = relPath,
                                sizeBytes = size,
                                lastModifiedMs = mod,
                            ),
                        )
                    }
                }
            }
        }

        recurse(
            dirUri = rootDocUri,
            dirDocId = rootDocId,
            relativePrefix = "",
            parentFolderName = "",
            ancestors = emptyList(),
        )
        results.sortedWith(compareBy(NaturalSortComparator) { it.relativePath })
    }

    suspend fun copyRawCbzNoOverwriteAndVerify(
        context: Context,
        oldDocumentUri: Uri,
        tempRawFile: File,
        outputTreeUriString: String,
        targetFolderName: String,
        targetFileName: String,
    ): SafSaveResult = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, outputTreeUriString)) {
            return@withContext SafSaveResult.MissingPermission
        }
        if (!tempRawFile.exists() || tempRawFile.length() <= 0L) {
            return@withContext SafSaveResult.Error("Temporary CBZ file is missing")
        }

        val rootTreeUri = Uri.parse(outputTreeUriString)
        val cleanFolder = MangaMetadataUtils.sanitizeFilename(targetFolderName, fallback = "Other")
        val folderDocUri = findOrCreateSubfolder(context, rootTreeUri, cleanFolder)
            ?: return@withContext SafSaveResult.Error("Cannot create target folder")
        val existingTarget = findChildDocumentIgnoreCase(context, rootTreeUri, folderDocUri, targetFileName)
        if (existingTarget != null) {
            if (existingTarget.first == oldDocumentUri) {
                return@withContext SafSaveResult.Success(
                    documentUri = oldDocumentUri,
                    displayName = "$cleanFolder/$targetFileName",
                    verifiedSizeBytes = tempRawFile.length(),
                )
            }
            return@withContext SafSaveResult.AlreadyExists(
                existingUri = existingTarget.first,
                relativePath = "$cleanFolder/${existingTarget.second}",
            )
        }

        val expectedEntries = countZipNonDirectoryEntries(tempRawFile)
        val newUri = createCbzDocument(context, folderDocUri, targetFileName)
            ?: return@withContext SafSaveResult.Error("Cannot create target CBZ file")

        if (!copyFileToUri(context, tempRawFile, newUri, "w")) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, newUri)
            } catch (_: Exception) {
            }
            return@withContext SafSaveResult.Error("Failed to copy CBZ")
        }

        val expectedSize = tempRawFile.length()
        val actualSize = queryDocumentSize(context, newUri)
        val zipReadable = actualSize == expectedSize &&
            expectedEntries >= 0 &&
            countSafZipNonDirectoryEntries(context, newUri) == expectedEntries
        if (!zipReadable) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, newUri)
            } catch (_: Exception) {
            }
            return@withContext SafSaveResult.Error("Saved CBZ verification failed")
        }

        if (newUri != oldDocumentUri) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, oldDocumentUri)
            } catch (_: Exception) {
            }
        }

        SafSaveResult.Success(
            documentUri = newUri,
            displayName = "$cleanFolder/$targetFileName",
            verifiedSizeBytes = actualSize,
        )
    }

    fun deleteSubfolderIfEmpty(
        context: Context,
        rootTreeUri: Uri,
        folderName: String,
    ) {
        if (folderName.isBlank()) return
        try {
            val rootDocId = directoryDocumentId(rootTreeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, rootDocId)
            val subUri = findChildDocument(context, rootTreeUri, rootDocUri, folderName) ?: return
            deleteSafFolderIfEmpty(context, rootTreeUri, subUri)
        } catch (_: Exception) {
        }
    }

    fun deleteSafFolderIfEmpty(
        context: Context,
        rootTreeUri: Uri,
        folderDocUri: Uri,
    ): Boolean {
        return try {
            val rootDocId = directoryDocumentId(rootTreeUri)
            val folderDocId = DocumentsContract.getDocumentId(folderDocUri)
            if (folderDocId == rootDocId) return false
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, folderDocId)
            val isEmpty = context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { !it.moveToFirst() } ?: false
            if (isEmpty) {
                DocumentsContract.deleteDocument(context.contentResolver, folderDocUri)
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun countZipNonDirectoryEntries(file: File): Int {
        return try {
            var count = 0
            java.util.zip.ZipInputStream(BufferedInputStream(file.inputStream())).use { zipIn ->
                while (true) {
                    val entry = zipIn.nextEntry ?: break
                    if (!entry.isDirectory) count++
                    zipIn.closeEntry()
                }
            }
            count
        } catch (_: Exception) {
            -1
        }
    }

    private fun countSafZipNonDirectoryEntries(context: Context, docUri: Uri): Int {
        return try {
            var count = 0
            context.contentResolver.openInputStream(docUri)?.use { rawIn ->
                java.util.zip.ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                    while (true) {
                        val entry = zipIn.nextEntry ?: break
                        if (!entry.isDirectory) count++
                        zipIn.closeEntry()
                    }
                }
            } ?: return -1
            count
        } catch (_: Exception) {
            -1
        }
    }

    private fun tryWriteAndVerifyUri(
        context: Context,
        targetUri: Uri,
        sourceFile: File,
        writeMode: String,
        expectedPageCount: Int,
    ): Long? {
        return try {
            if (!copyFileToUri(context, sourceFile, targetUri, writeMode)) return null
            val expectedSize = sourceFile.length()
            val actualSize = queryDocumentSize(context, targetUri)
            if (actualSize != expectedSize) return null
            if (!verifySafZipReadable(context, targetUri, expectedPageCount)) return null
            actualSize
        } catch (_: Exception) {
            null
        }
    }

    private fun copyFileToUri(
        context: Context,
        sourceFile: File,
        targetUri: Uri,
        writeMode: String,
    ): Boolean {
        return try {
            context.contentResolver.openOutputStream(targetUri, writeMode)?.use { out ->
                BufferedInputStream(sourceFile.inputStream()).use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        out.write(buffer, 0, n)
                    }
                    out.flush()
                }
            } ?: return false
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun verifySafZipReadable(
        context: Context,
        docUri: Uri,
        expectedPageCount: Int,
    ): Boolean {
        return try {
            var hasComicInfo = false
            var entryCount = 0
            context.contentResolver.openInputStream(docUri)?.use { rawIn ->
                java.util.zip.ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                    while (true) {
                        val entry = zipIn.nextEntry ?: break
                        if (entry.name.equals("ComicInfo.xml", ignoreCase = true)) {
                            val xml = zipIn.readBytes()
                            hasComicInfo = ComicInfoXmlBuilder.parseXml(xml) != null
                        } else if (!entry.isDirectory) {
                            entryCount++
                        }
                        zipIn.closeEntry()
                    }
                }
            } ?: return false
            hasComicInfo && entryCount >= expectedPageCount
        } catch (_: Exception) {
            false
        }
    }

    private fun queryDocumentSize(context: Context, docUri: Uri): Long {
        context.contentResolver.query(
            docUri,
            arrayOf(DocumentsContract.Document.COLUMN_SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                if (idx >= 0 && !cursor.isNull(idx)) {
                    val size = cursor.getLong(idx)
                    if (size >= 0L) return size
                }
            }
        }
        return try {
            context.contentResolver.openFileDescriptor(docUri, "r")?.use { it.statSize } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    suspend fun verifySafCbzFullyReadableAndDecodable(
        context: Context,
        docUri: Uri,
        expectedPageCount: Int,
        requireComicInfo: Boolean = false,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            var imageCount = 0
            var hasComicInfo = false
            context.contentResolver.openInputStream(docUri)?.use { rawIn ->
                java.util.zip.ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                    while (true) {
                        val entry = zipIn.nextEntry ?: break
                        val name = entry.name
                        if (!ZipSafety.isSafeEntryPath(name)) {
                            return@withContext false
                        }
                        if (entry.isDirectory) {
                            zipIn.closeEntry()
                            continue
                        }
                        if (name.equals("ComicInfo.xml", ignoreCase = true)) {
                            val xml = zipIn.readBytes()
                            hasComicInfo = ComicInfoXmlBuilder.parseXml(xml) != null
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
                        val entryBytes = zipIn.readBytes()
                        zipIn.closeEntry()
                        if (entryBytes.isEmpty()) continue
                        if (!ImageInspector.detectType(entryBytes).isValidImage) continue
                        if (!canDecodeImageBytes(entryBytes)) {
                            return@withContext false
                        }
                        imageCount++
                    }
                }
            } ?: return@withContext false
            val comicInfoOk = !requireComicInfo || hasComicInfo
            comicInfoOk && imageCount > 0 && imageCount >= expectedPageCount
        } catch (_: Throwable) {
            false
        }
    }

    fun verifyLocalCbzDecodable(cbzFile: File, expectedPageCount: Int): Boolean {
        if (!cbzFile.exists() || cbzFile.length() <= 0L) return false
        return try {
            var imageCount = 0
            java.util.zip.ZipInputStream(BufferedInputStream(cbzFile.inputStream())).use { zipIn ->
                while (true) {
                    val entry = zipIn.nextEntry ?: break
                    val name = entry.name
                    if (!ZipSafety.isSafeEntryPath(name)) return false
                    if (entry.isDirectory) {
                        zipIn.closeEntry()
                        continue
                    }
                    if (name.equals("ComicInfo.xml", ignoreCase = true)) {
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
                    val entryBytes = zipIn.readBytes()
                    zipIn.closeEntry()
                    if (entryBytes.isEmpty()) continue
                    if (!ImageInspector.detectType(entryBytes).isValidImage) continue
                    if (!canDecodeImageBytes(entryBytes)) return false
                    imageCount++
                }
            }
            imageCount > 0 && imageCount >= expectedPageCount
        } catch (_: Throwable) {
            false
        }
    }

    private fun canDecodeImageBytes(bytes: ByteArray): Boolean {
        return try {
            val bounds = android.graphics.BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            // Use the same sampling/configuration policy as Manga Reader. A forced
            // RGB_565 decoder can reject image types that the reader displays correctly.
            var sample = 1
            while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) {
                sample *= 2
            }
            val opts = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sample
            }
            val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                ?: return false
            bmp.recycle()
            true
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun deleteSafDocument(context: Context, docUri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            DocumentsContract.deleteDocument(context.contentResolver, docUri)
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun deleteSafFolderRecursively(
        context: Context,
        rootTreeUri: Uri,
        folderDocUri: Uri,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val rootDocId = directoryDocumentId(rootTreeUri)
            val folderDocId = DocumentsContract.getDocumentId(folderDocUri)
            if (folderDocId == rootDocId) return@withContext false
            DocumentsContract.deleteDocument(context.contentResolver, folderDocUri)
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun saveTempCbzAutoSuffixNoOverwrite(
        context: Context,
        tempCbzFile: File,
        outputTreeUriString: String,
        seriesFolderName: String,
        baseCbzStem: String,
        expectedPageCount: Int,
    ): SafSaveResult = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, outputTreeUriString)) {
            return@withContext SafSaveResult.MissingPermission
        }
        if (!tempCbzFile.exists() || tempCbzFile.length() <= 0L) {
            return@withContext SafSaveResult.Error("Temporary CBZ file is missing")
        }

        val rootTreeUri = Uri.parse(outputTreeUriString)
        val cleanSeries = MangaMetadataUtils.sanitizeFilename(seriesFolderName, fallback = "Recovered")
        val cleanStem = MangaMetadataUtils.sanitizeFilename(baseCbzStem, fallback = cleanSeries)
        val folderDocUri = findOrCreateSubfolder(context, rootTreeUri, cleanSeries)
            ?: return@withContext SafSaveResult.Error("Cannot create target folder")

        var chosenFileName = "$cleanStem.cbz"
        if (findChildDocumentIgnoreCase(context, rootTreeUri, folderDocUri, chosenFileName) != null) {
            var idx = 2
            while (idx <= 999) {
                val candidate = "$cleanStem ($idx).cbz"
                if (findChildDocumentIgnoreCase(context, rootTreeUri, folderDocUri, candidate) == null) {
                    chosenFileName = candidate
                    break
                }
                idx++
            }
        }

        val targetUri = createCbzDocument(context, folderDocUri, chosenFileName)
            ?: return@withContext SafSaveResult.Error("Failed to create CBZ file")

        val verifiedSize = tryWriteAndVerifyUri(
            context = context,
            targetUri = targetUri,
            sourceFile = tempCbzFile,
            writeMode = "w",
            expectedPageCount = expectedPageCount,
        )
        val deepOk = verifiedSize != null && verifySafCbzFullyReadableAndDecodable(
            context = context,
            docUri = targetUri,
            expectedPageCount = expectedPageCount,
            requireComicInfo = false,
        )
        if (!deepOk || verifiedSize == null) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, targetUri)
            } catch (_: Throwable) {
            }
            return@withContext SafSaveResult.Error("Destination CBZ image decode verification failed")
        }

        SafSaveResult.Success(
            documentUri = targetUri,
            displayName = "$cleanSeries/$chosenFileName",
            verifiedSizeBytes = verifiedSize,
        )
    }

    suspend fun relocateValidCbzWithoutRecompress(
        context: Context,
        sourceDocUri: Uri,
        sourceTempFile: File,
        outputTreeUriString: String,
        seriesName: String,
        chapterNumber: String?,
        overrideFileName: String? = null,
        expectedPageCount: Int,
        deleteSourceAfterVerified: Boolean = false,
    ): SafSaveResult = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, outputTreeUriString)) {
            return@withContext SafSaveResult.MissingPermission
        }
        if (!sourceTempFile.exists() || sourceTempFile.length() <= 0L) {
            return@withContext SafSaveResult.Error("Source CBZ copy is missing")
        }

        val rootTreeUri = Uri.parse(outputTreeUriString)
        val cleanSeries = MangaMetadataUtils.sanitizeFilename(seriesName, fallback = "Manga")
        val targetFileName = overrideFileName?.takeIf { it.isNotBlank() }
            ?: MangaMetadataUtils.buildOptionalChapterFileName(seriesName, chapterNumber)
        val folderDocUri = findOrCreateSubfolder(context, rootTreeUri, cleanSeries)
            ?: return@withContext SafSaveResult.Error("Cannot create target series folder")

        val existingTarget = findChildDocumentIgnoreCase(context, rootTreeUri, folderDocUri, targetFileName)
        if (existingTarget != null) {
            return@withContext SafSaveResult.AlreadyExists(
                existingUri = existingTarget.first,
                relativePath = "$cleanSeries/${existingTarget.second}",
            )
        }

        val expectedSize = sourceTempFile.length()
        val newUri = createCbzDocument(context, folderDocUri, targetFileName)
            ?: return@withContext SafSaveResult.Error("Cannot create destination CBZ file")

        if (!copyFileToUri(context, sourceTempFile, newUri, "w")) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, newUri)
            } catch (_: Exception) {
            }
            return@withContext SafSaveResult.Error("Failed to copy CBZ to destination")
        }

        val actualSize = queryDocumentSize(context, newUri)
        val deepVerified = actualSize == expectedSize &&
            verifySafCbzFullyReadableAndDecodable(
                context = context,
                docUri = newUri,
                expectedPageCount = expectedPageCount,
                requireComicInfo = false,
            )
        if (!deepVerified) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, newUri)
            } catch (_: Exception) {
            }
            return@withContext SafSaveResult.Error("Destination CBZ verification failed")
        }

        if (deleteSourceAfterVerified && newUri != sourceDocUri) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, sourceDocUri)
            } catch (_: Exception) {
            }
        }

        SafSaveResult.Success(
            documentUri = newUri,
            displayName = "$cleanSeries/$targetFileName",
            verifiedSizeBytes = actualSize,
        )
    }

    suspend fun preserveFailedItemInExcluder(
        context: Context,
        excluderTreeUriString: String,
        baseName: String,
        sourceArchiveUri: Uri?,
        sourceArchiveFileName: String?,
        recoveredImageFiles: List<File>,
        errorReason: String,
        sourceFolderName: String = "",
        sourceRelativePath: String = "",
        fileTypeLabel: String = "",
    ): String? = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, excluderTreeUriString)) return@withContext null
        try {
            val rootTreeUri = Uri.parse(excluderTreeUriString)
            val rootDocId = directoryDocumentId(rootTreeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, rootDocId)
            val cleanBase = MangaMetadataUtils.sanitizeFilename(baseName, fallback = "FailedItem")
            val ts = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
                .format(java.util.Date())
            var folderName = "${cleanBase}_$ts"
            if (findChildDocumentIgnoreCase(context, rootTreeUri, rootDocUri, folderName) != null) {
                var n = 2
                while (n <= 999) {
                    val candidate = "${cleanBase}_${ts}_$n"
                    if (findChildDocumentIgnoreCase(context, rootTreeUri, rootDocUri, candidate) == null) {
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
            ) ?: return@withContext null

            if (sourceArchiveUri != null) {
                val archiveName = MangaMetadataUtils.sanitizeFilename(
                    sourceArchiveFileName?.ifBlank { "original.zip" } ?: "original.zip",
                    fallback = "original.zip",
                )
                val lowerArchive = archiveName.lowercase(java.util.Locale.US)
                val archiveMime = when {
                    lowerArchive.endsWith(".pdf") -> "application/pdf"
                    lowerArchive.endsWith(".cbz") -> "application/vnd.comicbook+zip"
                    else -> "application/zip"
                }
                val outArchiveUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    itemFolderUri,
                    archiveMime,
                    archiveName,
                )
                if (outArchiveUri != null) {
                    context.contentResolver.openInputStream(sourceArchiveUri)?.use { input ->
                        context.contentResolver.openOutputStream(outArchiveUri, "w")?.use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val r = input.read(buf)
                                if (r <= 0) break
                                output.write(buf, 0, r)
                            }
                            output.flush()
                        }
                    }
                }
            }

            if (recoveredImageFiles.isNotEmpty()) {
                val imagesDirUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    itemFolderUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    "Recovered Images",
                )
                if (imagesDirUri != null) {
                    recoveredImageFiles.forEachIndexed { idx, imgFile ->
                        if (imgFile.exists() && imgFile.length() > 0L) {
                            val ext = imgFile.extension.lowercase(java.util.Locale.US).ifBlank { "jpg" }
                            val mime = when (ext) {
                                "png" -> "image/png"
                                "webp" -> "image/webp"
                                else -> "image/jpeg"
                            }
                            val imgDocUri = DocumentsContract.createDocument(
                                context.contentResolver,
                                imagesDirUri,
                                mime,
                                String.format(java.util.Locale.US, "%03d.%s", idx + 1, ext),
                            )
                            if (imgDocUri != null) {
                                copyFileToUri(context, imgFile, imgDocUri, "w")
                            }
                        }
                    }
                }
            }

            val logUri = DocumentsContract.createDocument(
                context.contentResolver,
                itemFolderUri,
                "text/plain",
                "failure_info.txt",
            )
            if (logUri != null) {
                val statusLabel = if (recoveredImageFiles.isNotEmpty()) {
                    "PARTIAL_RECOVERY"
                } else {
                    "FAILED"
                }
                val logBody = buildString {
                    appendLine("Item: $baseName")
                    appendLine("Timestamp: $ts")
                    appendLine("Reason: $errorReason")
                    appendLine("RecoveredReadableImages: ${recoveredImageFiles.size}")
                    appendLine("RecoveryStatus: $statusLabel")
                    if (sourceArchiveFileName != null) {
                        appendLine("OriginalFileName: $sourceArchiveFileName")
                    }
                    if (sourceFolderName.isNotBlank()) {
                        appendLine("OriginalSourceFolder: $sourceFolderName")
                    }
                    if (sourceRelativePath.isNotBlank()) {
                        appendLine("OriginalRelativePath: $sourceRelativePath")
                    }
                    if (sourceArchiveUri != null) {
                        appendLine("OriginalSourceUri: $sourceArchiveUri")
                    }
                    if (fileTypeLabel.isNotBlank()) {
                        appendLine("FileType: $fileTypeLabel")
                    }
                }
                context.contentResolver.openOutputStream(logUri, "w")?.use { out ->
                    out.write(logBody.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }

            folderName
        } catch (_: Throwable) {
            null
        }
    }
}
