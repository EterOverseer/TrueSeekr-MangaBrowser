package com.example.manga

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File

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
        } catch (_: Exception) {
            // Transient read grant may still work during the current session
            true
        }
    }

    fun hasValidTreePermission(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return false
        return try {
            val treeUri = Uri.parse(uriString)
            val persisted = context.contentResolver.persistedUriPermissions
            val hasFlags = persisted.any {
                it.uri == treeUri && it.isReadPermission && it.isWritePermission
            }
            if (!hasFlags) return false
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
            )?.use { cursor ->
                cursor.moveToFirst()
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun formatTreeDisplayName(context: Context, uriString: String): String {
        if (uriString.isBlank()) return ""
        return try {
            val treeUri = Uri.parse(uriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            docId.substringAfter(':', docId).ifBlank { treeUri.lastPathSegment.orEmpty() }
        } catch (_: Exception) {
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
            DocumentsContract.getTreeDocumentId(rootTreeUri),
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
            DocumentsContract.getTreeDocumentId(rootTreeUri),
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
        val rootDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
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
    ): SafSaveResult = withContext(Dispatchers.IO) {
        if (!hasValidTreePermission(context, libraryTreeUriString)) {
            return@withContext SafSaveResult.MissingPermission
        }
        if (!tempCbzFile.exists() || tempCbzFile.length() <= 0L) {
            return@withContext SafSaveResult.Error("Temporary CBZ file is missing")
        }

        val cleanSeries = MangaMetadataUtils.sanitizeFilename(newSeriesName, fallback = "Manga")
        val targetFileName = if (allowEmptyNumber) {
            MangaMetadataUtils.buildOptionalChapterFileName(newSeriesName, newChapterNumber)
        } else {
            MangaMetadataUtils.buildChapterFileName(newSeriesName, newChapterNumber)
        }
        val newRelativePath = "$cleanSeries/$targetFileName"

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
            val rootTreeUri = Uri.parse(libraryTreeUriString)
            val folderDocUri = findOrCreateSubfolder(context, rootTreeUri, cleanSeries)
                ?: return@withContext SafSaveResult.Error("Cannot access series folder")
            val deletedOld = try {
                DocumentsContract.deleteDocument(context.contentResolver, oldDocumentUri)
            } catch (_: Exception) {
                false
            }
            if (!deletedOld) {
                return@withContext SafSaveResult.Error("Cannot overwrite existing CBZ file")
            }

            val recreatedUri = createCbzDocument(context, folderDocUri, targetFileName)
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
                // Rollback attempt from backup if write failed
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, recreatedUri)
                } catch (_: Exception) {
                }
            }

            if (backupOldFile != null && backupOldFile.exists()) {
                val restoreUri = createCbzDocument(context, folderDocUri, targetFileName)
                if (restoreUri != null) {
                    copyFileToUri(context, backupOldFile, restoreUri, "w")
                }
            }
            return@withContext SafSaveResult.Error("Failed to replace existing CBZ")
        }

        // Destination series/number changed: write and verify the new file first, then delete the old one
        val saveResult = saveTempCbzToLibrary(
            context = context,
            tempCbzFile = tempCbzFile,
            libraryTreeUriString = libraryTreeUriString,
            seriesName = newSeriesName,
            chapterNumber = newChapterNumber,
            conflictResolution = conflictResolution,
            allowEmptyNumber = allowEmptyNumber,
        )
        if (saveResult is SafSaveResult.Success) {
            if (!verifySafZipReadable(context, saveResult.documentUri, expectedPageCount)) {
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, saveResult.documentUri)
                } catch (_: Exception) {
                }
                return@withContext SafSaveResult.Error("Saved CBZ verification failed")
            }
            if (saveResult.documentUri != oldDocumentUri) {
                try {
                    val deleted = DocumentsContract.deleteDocument(context.contentResolver, oldDocumentUri)
                    if (deleted && oldSeriesFolder.isNotBlank() && oldSeriesFolder != cleanSeries) {
                        deleteSubfolderIfEmpty(
                            context = context,
                            rootTreeUri = Uri.parse(libraryTreeUriString),
                            folderName = oldSeriesFolder,
                        )
                    }
                } catch (_: Exception) {
                    // Non-fatal if provider already replaced it
                }
            }
        }
        saveResult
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
                DocumentsContract.getTreeDocumentId(rootTreeUri),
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
        val targetFileName = MangaMetadataUtils.buildOptionalChapterFileName(newSeriesName, chapterNumber)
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

    fun deleteSubfolderIfEmpty(
        context: Context,
        rootTreeUri: Uri,
        folderName: String,
    ) {
        if (folderName.isBlank()) return
        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, rootDocId)
            val subUri = findChildDocument(context, rootTreeUri, rootDocUri, folderName) ?: return
            val subDocId = DocumentsContract.getDocumentId(subUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, subDocId)
            val isEmpty = context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { !it.moveToFirst() } ?: false
            if (isEmpty) {
                DocumentsContract.deleteDocument(context.contentResolver, subUri)
            }
        } catch (_: Exception) {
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
}
