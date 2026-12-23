package com.example.data.workspace

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.backup.BackupParseResult
import com.example.data.backup.BrowserBackupSnapshot
import com.example.data.backup.BrowserDataBackupCodec
import com.example.manga.LibraryDirectoryConfig
import com.example.manga.SafLibrarySaver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * SAF-backed application workspace. workspace.json is the authoritative restore snapshot;
 * split JSON files remain readable for inspection and future migrations.
 * All serialized settings pass through the existing sensitive-data allowlist.
 */
object WorkspaceDataManager {
    const val WORKSPACE_FOLDER_NAME = "2seekr"
    const val WORKSPACE_SNAPSHOT_FILE = "workspace.json"
    const val SETTINGS_FILE = "settings.json"
    const val HISTORY_FILE = "history.json"
    const val APP_DATA_FILE = "app-data.json"
    const val MANIFEST_FILE = "manifest.json"
    const val CACHE_FOLDER_NAME = "cache"
    const val COMIC_COVERS_FOLDER_NAME = "comic-covers"

    data class WriteResult(
        val bytesWritten: Long,
        val updatedAtMs: Long,
    )

    /**
     * Older installations saved only the MangaFolder child URI. If it is a child of a SAF tree
     * and its name matches the protected Manga folder, reconstruct the selected parent tree URI
     * so Workspace can be created beside MangaFolder rather than inside it.
     */
    fun legacyRootTreeUriFromMangaFolder(context: Context, mangaFolderUri: String): Uri? {
        if (mangaFolderUri.isBlank()) return null
        return runCatching {
            val mangaUri = Uri.parse(mangaFolderUri)
            val treeDocumentId = DocumentsContract.getTreeDocumentId(mangaUri)
            val mangaDocumentId = SafLibrarySaver.directoryDocumentId(mangaUri)
            if (treeDocumentId.isBlank() || mangaDocumentId.isBlank() || treeDocumentId == mangaDocumentId) {
                return@runCatching null
            }
            val name = SafLibrarySaver.suggestFolderDisplayName(context, mangaUri)
            if (!name.equals(LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_NAME, ignoreCase = true) &&
                !name.equals("Manga", ignoreCase = true)
            ) {
                return@runCatching null
            }
            val authority = mangaUri.authority ?: return@runCatching null
            DocumentsContract.buildTreeDocumentUri(authority, treeDocumentId)
        }.getOrNull()
    }

    data class EnsureWorkspaceResult(
        val treeUri: Uri,
        val created: Boolean,
    )

    fun workspaceFolderExists(context: Context, parentTreeUri: Uri): Boolean = runCatching {
        val parentDocId = SafLibrarySaver.directoryDocumentId(parentTreeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(parentTreeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        var found = false
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            if (nameIndex >= 0 && mimeIndex >= 0) {
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIndex)?.trim().orEmpty()
                    val mime = cursor.getString(mimeIndex)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR &&
                        name.equals(WORKSPACE_FOLDER_NAME, ignoreCase = true)
                    ) {
                        found = true
                        break
                    }
                }
            }
        }
        found
    }.getOrDefault(false)

    fun ensureWorkspaceTreeUri(context: Context, parentTreeUri: Uri): Uri? =
        ensureWorkspaceTreeUriWithStatus(context, parentTreeUri)?.treeUri

    fun ensureWorkspaceTreeUriWithStatus(
        context: Context,
        parentTreeUri: Uri,
    ): EnsureWorkspaceResult? = runCatching {
        val existedBefore = workspaceFolderExists(context, parentTreeUri)
        val workspace = SafLibrarySaver.ensureSubdirectoryTreeUri(
            context = context,
            parentTreeUri = parentTreeUri,
            preferredName = WORKSPACE_FOLDER_NAME,
        ) ?: return@runCatching null

        val cache = runCatching {
            SafLibrarySaver.ensureSubdirectoryTreeUri(
                context = context,
                parentTreeUri = workspace,
                preferredName = CACHE_FOLDER_NAME,
            )
        }.getOrNull()
        if (cache != null) {
            runCatching {
                SafLibrarySaver.ensureSubdirectoryTreeUri(
                    context = context,
                    parentTreeUri = cache,
                    preferredName = COMIC_COVERS_FOLDER_NAME,
                )
            }
        }
        EnsureWorkspaceResult(treeUri = workspace, created = !existedBefore)
    }.getOrNull()

    suspend fun writeSnapshot(
        context: Context,
        workspaceTreeUri: String,
        snapshot: BrowserBackupSnapshot,
    ): Result<WriteResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(SafLibrarySaver.hasValidTreePermission(context, workspaceTreeUri)) {
                "Workspace folder permission is unavailable"
            }
            val root = Uri.parse(workspaceTreeUri)
            val settingsJson = BrowserDataBackupCodec.encode(
                snapshot.copy(
                    activeTabId = null,
                    bookmarks = emptyList(),
                    history = emptyList(),
                    tabGroups = emptyList(),
                    tabs = emptyList(),
                    siteSettings = emptyList(),
                    customBlockRules = emptyList(),
                    seriesPresets = emptyList(),
                    mangaTags = emptyList(),
                    readingProgress = emptyList(),
                ),
            )
            val historyJson = BrowserDataBackupCodec.encode(
                snapshot.copy(
                    activeTabId = null,
                    settings = null,
                    bookmarks = emptyList(),
                    tabGroups = emptyList(),
                    tabs = emptyList(),
                    siteSettings = emptyList(),
                    customBlockRules = emptyList(),
                    seriesPresets = emptyList(),
                    mangaTags = emptyList(),
                    readingProgress = emptyList(),
                    directories = emptyList(),
                    adFilterLists = emptyList(),
                ),
            )
            val appDataJson = BrowserDataBackupCodec.encode(
                snapshot.copy(
                    settings = null,
                    history = emptyList(),
                    directories = emptyList(),
                    adFilterLists = emptyList(),
                ),
            )
            val completeJson = BrowserDataBackupCodec.encode(snapshot)
            val now = System.currentTimeMillis()
            val manifest = """{"format":"trueseekr_workspace","version":1,"updatedAtMs":$now,"snapshot":"$WORKSPACE_SNAPSHOT_FILE"}"""

            var totalBytes = 0L
            totalBytes += writeTextFile(context, root, SETTINGS_FILE, settingsJson)
            totalBytes += writeTextFile(context, root, HISTORY_FILE, historyJson)
            totalBytes += writeTextFile(context, root, APP_DATA_FILE, appDataJson)
            // Write the authoritative snapshot after the split files.
            totalBytes += writeTextFile(context, root, WORKSPACE_SNAPSHOT_FILE, completeJson)
            totalBytes += writeTextFile(context, root, MANIFEST_FILE, manifest)
            WriteResult(totalBytes, now)
        }
    }

    suspend fun readSnapshot(
        context: Context,
        workspaceTreeUri: String,
    ): BackupParseResult? = withContext(Dispatchers.IO) {
        runCatching {
            if (!SafLibrarySaver.hasReadTreePermission(context, workspaceTreeUri)) return@runCatching null
            val root = Uri.parse(workspaceTreeUri)
            val fileUri = findChildDocument(context, root, WORKSPACE_SNAPSHOT_FILE)
                ?: return@runCatching null
            val text = context.contentResolver.openInputStream(fileUri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            } ?: return@runCatching null
            BrowserDataBackupCodec.decode(text)
        }.getOrNull()
    }

    private fun writeTextFile(
        context: Context,
        parentTreeUri: Uri,
        fileName: String,
        text: String,
    ): Long {
        val parentDocId = SafLibrarySaver.directoryDocumentId(parentTreeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(parentTreeUri, parentDocId)
        val existing = findChildDocument(context, parentTreeUri, fileName)
        val target = existing ?: DocumentsContract.createDocument(
            context.contentResolver,
            parentDocUri,
            "application/json",
            fileName,
        ) ?: error("Unable to create $fileName in Workspace")

        val bytes = text.toByteArray(Charsets.UTF_8)
        context.contentResolver.openOutputStream(target, "wt")?.use { output ->
            output.write(bytes)
            output.flush()
        } ?: error("Unable to write $fileName in Workspace")
        return bytes.size.toLong()
    }

    private fun findChildDocument(
        context: Context,
        parentTreeUri: Uri,
        displayName: String,
    ): Uri? {
        val parentDocId = SafLibrarySaver.directoryDocumentId(parentTreeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(parentTreeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            if (idIndex < 0 || nameIndex < 0 || mimeIndex < 0) return null
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIndex) ?: continue
                if (!name.equals(displayName, ignoreCase = true)) continue
                if (cursor.getString(mimeIndex) == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val childId = cursor.getString(idIndex) ?: continue
                return DocumentsContract.buildDocumentUriUsingTree(parentTreeUri, childId)
            }
        }
        return null
    }
}
