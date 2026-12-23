package com.example.data.backup

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import com.example.data.prefs.BrowserSettingsState
import com.example.manga.DefaultDirectoryKind
import com.example.manga.LibraryDirectoryConfig
import com.example.manga.LibraryDirectoryEntry
import com.example.manga.LibraryDirectoryManager
import com.example.manga.SafLibrarySaver

enum class PathValidationStatus(val label: String, val isUsable: Boolean) {
    VALID_ACCESSIBLE("Valid", true),
    VALID_READ_ONLY("Read-only", true),
    MISSING("Missing", false),
    PERMISSION_DENIED("Permission denied", false),
    STORAGE_UNAVAILABLE("Storage unavailable", false),
    REQUIRES_REMAPPING("Needs remapping", false),
    INVALID_INCOMPATIBLE("Invalid path", false),
}

enum class SmartPathRole(val defaultTitle: String) {
    MANGA_LIBRARY("Manga Library"),
    CONVERTER_OUTPUT("CBZ Converter Path"),
    EXCLUDER_MANGA("Excluder Manga"),
    CUSTOM_DIRECTORY("Custom Directory"),
}

data class SmartPathProbeResult(
    val status: PathValidationStatus,
    val hasReadPermission: Boolean = false,
    val hasWritePermission: Boolean = false,
    val detailMessage: String = "",
) {
    val isUsable: Boolean
        get() = status.isUsable && hasReadPermission
}

data class SmartPathRestoreItem(
    val id: String,
    val role: SmartPathRole,
    val displayName: String,
    val savedBackupUri: String,
    val savedPathHint: String,
    val currentUri: String,
    val remappedUri: String = "",
    val status: PathValidationStatus,
    val hasReadPermission: Boolean,
    val hasWritePermission: Boolean,
    val isRequired: Boolean,
    val detailMessage: String,
    val willPreserveExistingOnSkip: Boolean,
    val defaultKind: DefaultDirectoryKind? = null,
) {
    val effectiveUri: String
        get() = when {
            remappedUri.isNotBlank() -> remappedUri
            status.isUsable -> savedBackupUri
            willPreserveExistingOnSkip && currentUri.isNotBlank() -> currentUri
            else -> ""
        }

    val isReadyToRestore: Boolean
        get() = remappedUri.isNotBlank() || status.isUsable
}

data class SmartPathRestorePlan(
    val items: List<SmartPathRestoreItem>,
    val warnings: List<String> = emptyList(),
) {
    val validCount: Int get() = items.count { it.isReadyToRestore }
    val problemCount: Int get() = items.count { !it.isReadyToRestore }
    val preservedCount: Int get() = items.count { !it.isReadyToRestore && it.willPreserveExistingOnSkip }
    val allRequiredValid: Boolean get() = items.filter { it.isRequired }.all { it.isReadyToRestore }
    val canOneTapRestore: Boolean get() = items.isNotEmpty() && items.all { it.isReadyToRestore }
    val hasAnySavedPaths: Boolean get() = items.isNotEmpty()
    val hasProblemPaths: Boolean get() = problemCount > 0
}

data class SmartPathRestoreApplyResult(
    val appliedCount: Int,
    val preservedCount: Int,
    val skippedCount: Int,
    val rolledBack: Boolean,
    val errorMessage: String? = null,
    val updatedSettings: BrowserSettingsState? = null,
    val updatedDirectories: LibraryDirectoryConfig? = null,
)

/**
 * Pure-Kotlin validator/planner + Android SAF checker for consolidated Smart Path Restore
 * during backup import. Never creates, deletes, moves, or overwrites user files.
 */
object SmartPathRestoreManager {

    fun buildPlan(
        snapshot: BrowserBackupSnapshot,
        currentSettings: BrowserSettingsState,
        currentDirectories: LibraryDirectoryConfig,
        probe: (uriString: String, pathHint: String) -> SmartPathProbeResult,
    ): SmartPathRestorePlan {
        val warnings = mutableListOf<String>()
        if (snapshot.version < BrowserBackupSnapshot.CURRENT_VERSION) {
            warnings.add(
                "Older backup (v${snapshot.version}): missing path metadata handled safely with defaults.",
            )
        }

        val items = mutableListOf<SmartPathRestoreItem>()
        val seenIds = mutableSetOf<String>()

        fun addItemFor(
            id: String,
            role: SmartPathRole,
            displayName: String,
            savedUri: String,
            savedHint: String,
            currentUri: String,
            isRequired: Boolean,
            defaultKind: DefaultDirectoryKind? = null,
        ) {
            if (!seenIds.add(id)) return
            val trimmedSaved = savedUri.trim()
            val trimmedCurrent = currentUri.trim()
            val currentUsable = trimmedCurrent.isNotBlank() &&
                probe(trimmedCurrent, "").isUsable
            if (trimmedSaved.isBlank()) {
                if (isRequired && trimmedCurrent.isBlank()) {
                    items.add(
                        SmartPathRestoreItem(
                            id = id,
                            role = role,
                            displayName = displayName,
                            savedBackupUri = "",
                            savedPathHint = savedHint,
                            currentUri = trimmedCurrent,
                            status = PathValidationStatus.MISSING,
                            hasReadPermission = false,
                            hasWritePermission = false,
                            isRequired = isRequired,
                            detailMessage = "Backup did not include a saved path for $displayName.",
                            willPreserveExistingOnSkip = false,
                            defaultKind = defaultKind,
                        ),
                    )
                } else if (trimmedCurrent.isNotBlank()) {
                    items.add(
                        SmartPathRestoreItem(
                            id = id,
                            role = role,
                            displayName = displayName,
                            savedBackupUri = "",
                            savedPathHint = savedHint,
                            currentUri = trimmedCurrent,
                            status = PathValidationStatus.MISSING,
                            hasReadPermission = false,
                            hasWritePermission = false,
                            isRequired = false,
                            detailMessage = "Not set in backup — current working path will be preserved.",
                            willPreserveExistingOnSkip = currentUsable,
                            defaultKind = defaultKind,
                        ),
                    )
                }
                return
            }

            val result = probe(trimmedSaved, savedHint)
            val preserveExisting = !result.isUsable && currentUsable
            val detail = buildString {
                if (result.detailMessage.isNotBlank()) {
                    append(result.detailMessage)
                } else {
                    append(result.status.label)
                }
                if (preserveExisting) {
                    append(" • Current working path will be preserved.")
                }
            }
            items.add(
                SmartPathRestoreItem(
                    id = id,
                    role = role,
                    displayName = displayName,
                    savedBackupUri = trimmedSaved,
                    savedPathHint = savedHint.ifBlank {
                        LibraryDirectoryConfig.extractPathHintFromUri(trimmedSaved)
                    },
                    currentUri = trimmedCurrent,
                    status = result.status,
                    hasReadPermission = result.hasReadPermission,
                    hasWritePermission = result.hasWritePermission,
                    isRequired = isRequired,
                    detailMessage = detail,
                    willPreserveExistingOnSkip = preserveExisting,
                    defaultKind = defaultKind,
                ),
            )
        }

        // 1. Default roles from backup settings or directory list
        val backupDirs = snapshot.directories
        val syncedCurrent = LibraryDirectoryManager.initializeOrSync(
            config = currentDirectories,
            legacyMangaLibraryUri = currentSettings.mangaLibraryUri,
            legacyConverterOutputUri = currentSettings.converterOutputUri,
            legacyExcluderMangaUri = currentSettings.excluderMangaUri,
        )

        fun findBackupDirFor(kind: DefaultDirectoryKind): BackupDirectoryRecord? =
            backupDirs.firstOrNull { DefaultDirectoryKind.fromId(it.defaultKindId) == kind }

        fun findCurrentDirFor(kind: DefaultDirectoryKind): LibraryDirectoryEntry? =
            syncedCurrent.entries.firstOrNull { it.defaultKind == kind }

        val libBackupDir = findBackupDirFor(DefaultDirectoryKind.MANGA_LIBRARY)
        val convBackupDir = findBackupDirFor(DefaultDirectoryKind.DESTINATION)
        val exclBackupDir = findBackupDirFor(DefaultDirectoryKind.EXCLUDER_MANGA)

        val savedLibUri = snapshot.settings?.mangaLibraryUri?.takeIf { it.isNotBlank() }
            ?: libBackupDir?.treeUri.orEmpty()
        val savedConvUri = snapshot.settings?.converterOutputUri?.takeIf { it.isNotBlank() }
            ?: convBackupDir?.treeUri.orEmpty()
        val savedExclUri = snapshot.settings?.excluderMangaUri?.takeIf { it.isNotBlank() }
            ?: exclBackupDir?.treeUri.orEmpty()

        val curLibUri = currentSettings.mangaLibraryUri.ifBlank {
            findCurrentDirFor(DefaultDirectoryKind.MANGA_LIBRARY)?.treeUri.orEmpty()
        }
        val curConvUri = currentSettings.converterOutputUri.ifBlank {
            findCurrentDirFor(DefaultDirectoryKind.DESTINATION)?.treeUri.orEmpty()
        }
        val curExclUri = currentSettings.excluderMangaUri.ifBlank {
            findCurrentDirFor(DefaultDirectoryKind.EXCLUDER_MANGA)?.treeUri.orEmpty()
        }

        addItemFor(
            id = libBackupDir?.id ?: "role_manga_library",
            role = SmartPathRole.MANGA_LIBRARY,
            displayName = libBackupDir?.displayName ?: SmartPathRole.MANGA_LIBRARY.defaultTitle,
            savedUri = savedLibUri,
            savedHint = libBackupDir?.pathHint.orEmpty(),
            currentUri = curLibUri,
            isRequired = savedLibUri.isNotBlank() || libBackupDir != null,
            defaultKind = DefaultDirectoryKind.MANGA_LIBRARY,
        )
        addItemFor(
            id = convBackupDir?.id ?: "role_converter_output",
            role = SmartPathRole.CONVERTER_OUTPUT,
            displayName = convBackupDir?.displayName ?: SmartPathRole.CONVERTER_OUTPUT.defaultTitle,
            savedUri = savedConvUri,
            savedHint = convBackupDir?.pathHint.orEmpty(),
            currentUri = curConvUri,
            isRequired = savedConvUri.isNotBlank() || convBackupDir != null,
            defaultKind = DefaultDirectoryKind.DESTINATION,
        )
        addItemFor(
            id = exclBackupDir?.id ?: "role_excluder_manga",
            role = SmartPathRole.EXCLUDER_MANGA,
            displayName = exclBackupDir?.displayName ?: SmartPathRole.EXCLUDER_MANGA.defaultTitle,
            savedUri = savedExclUri,
            savedHint = exclBackupDir?.pathHint.orEmpty(),
            currentUri = curExclUri,
            isRequired = false,
            defaultKind = DefaultDirectoryKind.EXCLUDER_MANGA,
        )

        // 2. Additional custom directories from backup
        backupDirs.sortedBy { it.orderIndex }.forEach { rec ->
            val kind = DefaultDirectoryKind.fromId(rec.defaultKindId)
            if (kind != null) return@forEach
            val existing = syncedCurrent.entries.firstOrNull { it.id == rec.id }
            addItemFor(
                id = rec.id,
                role = SmartPathRole.CUSTOM_DIRECTORY,
                displayName = rec.displayName,
                savedUri = rec.treeUri,
                savedHint = rec.pathHint,
                currentUri = existing?.treeUri.orEmpty(),
                isRequired = false,
                defaultKind = null,
            )
        }

        if (items.isEmpty()) {
            warnings.add("This backup contains no saved folder paths.")
        }

        return SmartPathRestorePlan(items = items, warnings = warnings)
    }

    /**
     * Remaps a single path item after the user picks a folder via SAF.
     * Re-validates the newly chosen URI rather than assuming it is usable.
     */
    fun remapSingleItem(
        plan: SmartPathRestorePlan,
        itemId: String,
        newUri: String,
        probe: (uriString: String, pathHint: String) -> SmartPathProbeResult,
    ): SmartPathRestorePlan {
        val trimmed = newUri.trim()
        val updated = plan.items.map { item ->
            if (item.id != itemId) {
                item
            } else if (trimmed.isBlank()) {
                item
            } else {
                val result = probe(trimmed, "")
                if (result.isUsable) {
                    item.copy(
                        remappedUri = trimmed,
                        status = result.status,
                        hasReadPermission = result.hasReadPermission,
                        hasWritePermission = result.hasWritePermission,
                        detailMessage = "Remapped and verified (${result.status.label}).",
                    )
                } else {
                    item.copy(
                        status = result.status,
                        hasReadPermission = result.hasReadPermission,
                        hasWritePermission = result.hasWritePermission,
                        detailMessage = "Selected folder unusable: ${result.detailMessage.ifBlank { result.status.label }}",
                    )
                }
            }
        }
        return plan.copy(items = updated)
    }

    /**
     * Matches missing/invalid backup paths to existing subdirectories under a newly selected root folder.
     * Never creates folders automatically.
     */
    fun suggestSubdirectoryMappings(
        plan: SmartPathRestorePlan,
        childFolderNameToUri: Map<String, String>,
        probe: (uriString: String, pathHint: String) -> SmartPathProbeResult,
    ): Pair<SmartPathRestorePlan, Int> {
        if (childFolderNameToUri.isEmpty()) return plan to 0
        val normalizedMap = childFolderNameToUri.entries.associate { (name, uri) ->
            normalizeMatchToken(name) to uri
        }
        var mappedCount = 0
        val updated = plan.items.map { item ->
            if (item.isReadyToRestore) return@map item
            val candidateTokens = buildList {
                add(normalizeMatchToken(item.displayName))
                add(normalizeMatchToken(item.role.defaultTitle))
                val hintLast = item.savedPathHint.trim().trimEnd('/').substringAfterLast('/')
                if (hintLast.isNotBlank()) add(normalizeMatchToken(hintLast))
                when (item.role) {
                    SmartPathRole.MANGA_LIBRARY -> {
                        add("mangafolder")
                        add("mangalibrary")
                        add("manga")
                    }
                    SmartPathRole.CONVERTER_OUTPUT -> {
                        add("cbzconverterpath")
                        add("cbzconverter")
                        add("converter")
                    }
                    SmartPathRole.EXCLUDER_MANGA -> {
                        add("excludermanga")
                        add("excluder")
                    }
                    SmartPathRole.CUSTOM_DIRECTORY -> Unit
                }
            }.filter { it.isNotBlank() }.distinct()

            val matchedUri = candidateTokens.firstNotNullOfOrNull { normalizedMap[it] }
                ?: return@map item
            val probeResult = probe(matchedUri, "")
            if (!probeResult.isUsable) return@map item
            mappedCount++
            item.copy(
                remappedUri = matchedUri,
                status = probeResult.status,
                hasReadPermission = probeResult.hasReadPermission,
                hasWritePermission = probeResult.hasWritePermission,
                detailMessage = "Matched existing subfolder and verified (${probeResult.status.label}).",
            )
        }
        return plan.copy(items = updated) to mappedCount
    }

    /**
     * Atomically applies validated/remapped paths from [plan] while preserving any existing
     * valid working paths when backup paths are invalid or unavailable. Rolls back if persistence fails.
     */
    suspend fun applyPlanAtomically(
        plan: SmartPathRestorePlan,
        currentSettings: BrowserSettingsState,
        currentDirectories: LibraryDirectoryConfig,
        persistPaths: suspend (
            mangaLibraryUri: String,
            converterOutputUri: String,
            excluderMangaUri: String,
            directories: LibraryDirectoryConfig,
        ) -> Unit,
    ): SmartPathRestoreApplyResult {
        val prevLib = currentSettings.mangaLibraryUri
        val prevConv = currentSettings.converterOutputUri
        val prevExcl = currentSettings.excluderMangaUri
        val prevDirs = currentDirectories

        var nextLib = prevLib
        var nextConv = prevConv
        var nextExcl = prevExcl
        val dirEntries = prevDirs.entries.toMutableList()
        var applied = 0
        var preserved = 0
        var skipped = 0

        plan.items.forEach { item ->
            val targetUri = when {
                item.remappedUri.isNotBlank() -> {
                    applied++
                    item.remappedUri
                }
                item.status.isUsable && item.savedBackupUri.isNotBlank() -> {
                    applied++
                    item.savedBackupUri
                }
                item.willPreserveExistingOnSkip && item.currentUri.isNotBlank() -> {
                    preserved++
                    item.currentUri
                }
                else -> {
                    skipped++
                    return@forEach
                }
            }

            when (item.role) {
                SmartPathRole.MANGA_LIBRARY -> nextLib = targetUri
                SmartPathRole.CONVERTER_OUTPUT -> nextConv = targetUri
                SmartPathRole.EXCLUDER_MANGA -> nextExcl = targetUri
                SmartPathRole.CUSTOM_DIRECTORY -> Unit
            }

            val existingIdx = dirEntries.indexOfFirst { entry ->
                entry.id == item.id || (item.defaultKind != null && entry.defaultKind == item.defaultKind)
            }
            if (existingIdx >= 0) {
                dirEntries[existingIdx] = dirEntries[existingIdx].copy(
                    treeUri = targetUri,
                    providerAuthority = LibraryDirectoryConfig.extractAuthorityFromUri(targetUri),
                    pathHint = LibraryDirectoryConfig.extractPathHintFromUri(targetUri),
                )
            } else {
                dirEntries.add(
                    LibraryDirectoryEntry(
                        id = item.id,
                        displayName = item.displayName,
                        treeUri = targetUri,
                        isDefault = item.defaultKind != null,
                        defaultKind = item.defaultKind,
                        providerAuthority = LibraryDirectoryConfig.extractAuthorityFromUri(targetUri),
                        pathHint = LibraryDirectoryConfig.extractPathHintFromUri(targetUri),
                        isLocked = item.defaultKind != null,
                    ),
                )
            }
        }

        val syncedNextDirs = LibraryDirectoryManager.initializeOrSync(
            config = LibraryDirectoryConfig(entries = dirEntries, initialized = true),
            legacyMangaLibraryUri = nextLib,
            legacyConverterOutputUri = nextConv,
            legacyExcluderMangaUri = nextExcl,
        )

        return try {
            persistPaths(nextLib, nextConv, nextExcl, syncedNextDirs)
            SmartPathRestoreApplyResult(
                appliedCount = applied,
                preservedCount = preserved,
                skippedCount = skipped,
                rolledBack = false,
                updatedSettings = currentSettings.copy(
                    mangaLibraryUri = nextLib,
                    converterOutputUri = nextConv,
                    excluderMangaUri = nextExcl,
                    libraryDirectoriesConfig = syncedNextDirs,
                ),
                updatedDirectories = syncedNextDirs,
            )
        } catch (t: Throwable) {
            runCatching {
                persistPaths(prevLib, prevConv, prevExcl, prevDirs)
            }
            SmartPathRestoreApplyResult(
                appliedCount = 0,
                preservedCount = preserved,
                skippedCount = plan.items.size,
                rolledBack = true,
                errorMessage = t.message ?: "Failed to restore paths; previous settings preserved.",
            )
        }
    }

    /**
     * Real Android SAF validator: checks URI syntax, persisted permissions, storage mount state,
     * directory existence, and read/write flags. Never trusts a raw URI string alone.
     */
    fun probeWithAndroidSaf(
        context: Context,
        uriString: String,
        @Suppress("UNUSED_PARAMETER") pathHint: String = "",
    ): SmartPathProbeResult {
        val clean = uriString.trim()
        if (clean.isEmpty()) {
            return SmartPathProbeResult(
                status = PathValidationStatus.MISSING,
                detailMessage = "No folder path stored.",
            )
        }
        val parsed = runCatching { Uri.parse(clean) }.getOrNull()
            ?: return SmartPathProbeResult(
                status = PathValidationStatus.INVALID_INCOMPATIBLE,
                detailMessage = "Malformed folder URI.",
            )
        val scheme = parsed.scheme?.lowercase().orEmpty()
        if (scheme != "content" && scheme != "file") {
            return SmartPathProbeResult(
                status = PathValidationStatus.INVALID_INCOMPATIBLE,
                detailMessage = "Unsupported URI scheme: ${scheme.ifBlank { "(none)" }}.",
            )
        }

        if (scheme == "file") {
            val path = parsed.path.orEmpty()
            val dir = java.io.File(path)
            if (!dir.exists()) {
                return SmartPathProbeResult(
                    status = PathValidationStatus.MISSING,
                    detailMessage = "Directory does not exist on this device.",
                )
            }
            if (!dir.isDirectory) {
                return SmartPathProbeResult(
                    status = PathValidationStatus.INVALID_INCOMPATIBLE,
                    detailMessage = "Saved path is not a directory.",
                )
            }
            val canRead = dir.canRead()
            val canWrite = dir.canWrite()
            return when {
                !canRead -> SmartPathProbeResult(
                    status = PathValidationStatus.PERMISSION_DENIED,
                    hasReadPermission = false,
                    hasWritePermission = false,
                    detailMessage = "Read permission denied.",
                )
                !canWrite -> SmartPathProbeResult(
                    status = PathValidationStatus.VALID_READ_ONLY,
                    hasReadPermission = true,
                    hasWritePermission = false,
                    detailMessage = "Directory is accessible (read-only).",
                )
                else -> SmartPathProbeResult(
                    status = PathValidationStatus.VALID_ACCESSIBLE,
                    hasReadPermission = true,
                    hasWritePermission = true,
                    detailMessage = "Directory verified (read & write).",
                )
            }
        }

        // Check external storage mount state when targeting externalstorage provider
        val authority = parsed.authority.orEmpty()
        if (authority.contains("externalstorage", ignoreCase = true) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val state = runCatching { Environment.getExternalStorageState() }.getOrDefault(Environment.MEDIA_MOUNTED)
            if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) {
                return SmartPathProbeResult(
                    status = PathValidationStatus.STORAGE_UNAVAILABLE,
                    detailMessage = "External storage is unavailable ($state).",
                )
            }
        }

        val hasReadPerm = SafLibrarySaver.hasReadTreePermission(context, clean)
        val hasWritePerm = SafLibrarySaver.hasValidTreePermission(context, clean)
        if (!hasReadPerm) {
            return SmartPathProbeResult(
                status = PathValidationStatus.PERMISSION_DENIED,
                hasReadPermission = false,
                hasWritePermission = false,
                detailMessage = "SAF folder permission is missing on this device. Tap Remap to re-grant access.",
            )
        }

        val treeDocId = runCatching { SafLibrarySaver.directoryDocumentId(parsed) }.getOrNull()
            ?: return SmartPathProbeResult(
                status = PathValidationStatus.REQUIRES_REMAPPING,
                hasReadPermission = false,
                hasWritePermission = false,
                detailMessage = "Could not resolve saved SAF tree on this device.",
            )
        val docUri = DocumentsContract.buildDocumentUriUsingTree(parsed, treeDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_FLAGS,
        )
        val queried = runCatching {
            context.contentResolver.query(docUri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val mime = cursor.getString(1).orEmpty()
                val flags = if (!cursor.isNull(2)) cursor.getInt(2) else 0
                mime to flags
            }
        }
        if (queried.isFailure) {
            return SmartPathProbeResult(
                status = PathValidationStatus.PERMISSION_DENIED,
                hasReadPermission = false,
                hasWritePermission = false,
                detailMessage = "Folder exists but cannot be read.",
            )
        }
        val row = queried.getOrNull()
            ?: return SmartPathProbeResult(
                status = PathValidationStatus.MISSING,
                hasReadPermission = hasReadPerm,
                hasWritePermission = false,
                detailMessage = "Saved folder no longer exists.",
            )
        val (mime, flags) = row
        if (mime != DocumentsContract.Document.MIME_TYPE_DIR) {
            return SmartPathProbeResult(
                status = PathValidationStatus.INVALID_INCOMPATIBLE,
                hasReadPermission = hasReadPerm,
                hasWritePermission = false,
                detailMessage = "Saved URI points to a file instead of a folder.",
            )
        }
        val supportsWrite = (flags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) != 0 ||
            (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0
        val canWrite = hasWritePerm && supportsWrite
        return if (!canWrite) {
            SmartPathProbeResult(
                status = PathValidationStatus.VALID_READ_ONLY,
                hasReadPermission = true,
                hasWritePermission = false,
                detailMessage = "Folder verified (read-only access).",
            )
        } else {
            SmartPathRestoreManager.probeResultValid()
        }
    }

    private fun probeResultValid(): SmartPathProbeResult = SmartPathProbeResult(
        status = PathValidationStatus.VALID_ACCESSIBLE,
        hasReadPermission = true,
        hasWritePermission = true,
        detailMessage = "Folder verified (read & write).",
    )

    private fun normalizeMatchToken(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9]"), "")
}
