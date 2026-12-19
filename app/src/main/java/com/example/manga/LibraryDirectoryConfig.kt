package com.example.manga

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class DefaultDirectoryKind(val id: String) {
    MANGA_LIBRARY("manga_library"),
    DESTINATION("destination"),
    EXCLUDER_MANGA("excluder_manga"),
    ;

    companion object {
        fun fromId(id: String?): DefaultDirectoryKind? =
            entries.firstOrNull { it.id == id }
    }
}

data class LibraryDirectoryEntry(
    val id: String,
    val displayName: String,
    val treeUri: String,
    val isDefault: Boolean = false,
    val defaultKind: DefaultDirectoryKind? = null,
    val providerAuthority: String = "",
    val pathHint: String = "",
    val isLocked: Boolean = false,
) {
    val isSystemProtected: Boolean
        get() = defaultKind != null || isDefault

    val effectiveLocked: Boolean
        get() = isSystemProtected || isLocked
}

data class LibraryDirectoryConfig(
    val entries: List<LibraryDirectoryEntry> = emptyList(),
    val initialized: Boolean = false,
) {
    fun encode(): String {
        val initFlag = if (initialized) "1" else "0"
        val encodedEntries = entries.joinToString(";") { entry ->
            val cols = mutableListOf(
                encodeToken(entry.id),
                encodeToken(entry.displayName),
                encodeToken(entry.treeUri),
                if (entry.isDefault) "1" else "0",
                encodeToken(entry.defaultKind?.id.orEmpty()),
                encodeToken(entry.providerAuthority),
                encodeToken(entry.pathHint),
                if (entry.effectiveLocked) "1" else "0",
            )
            cols.joinToString(",")
        }
        return "v2|i=$initFlag|e=$encodedEntries"
    }

    companion object {
        const val DEFAULT_MANGA_LIBRARY_ID = "default_manga_library"
        const val DEFAULT_DESTINATION_ID = "default_destination"
        const val DEFAULT_EXCLUDER_MANGA_ID = "default_excluder_manga"

        const val DEFAULT_MANGA_LIBRARY_NAME = "MangaFolder"
        const val DEFAULT_DESTINATION_NAME = "CBZ Converter Path"
        const val DEFAULT_EXCLUDER_MANGA_NAME = "Excluder Manga"

        private val LEGACY_MANGA_NAMES = setOf("คลังมังงะ", "โฟลเดอร์คลังมังงะ")
        private val LEGACY_DEST_NAMES = setOf("โฟลเดอร์ปลายทาง", "โฟลเดอร์ปลายทาง Converter")

        fun normalizedDefaultName(kind: DefaultDirectoryKind?, existingName: String): String =
            when (kind) {
                DefaultDirectoryKind.MANGA_LIBRARY ->
                    if (existingName.isBlank() || existingName in LEGACY_MANGA_NAMES) {
                        DEFAULT_MANGA_LIBRARY_NAME
                    } else {
                        existingName
                    }

                DefaultDirectoryKind.DESTINATION ->
                    if (existingName.isBlank() || existingName in LEGACY_DEST_NAMES) {
                        DEFAULT_DESTINATION_NAME
                    } else {
                        existingName
                    }

                DefaultDirectoryKind.EXCLUDER_MANGA ->
                    existingName.ifBlank { DEFAULT_EXCLUDER_MANGA_NAME }

                null -> existingName
            }

        fun extractAuthorityFromUri(uriString: String): String {
            if (uriString.isBlank()) return ""
            val afterScheme = uriString.substringAfter("://", "")
            if (afterScheme.isEmpty()) return ""
            return afterScheme.substringBefore('/').substringBefore('?').trim()
        }

        fun extractPathHintFromUri(uriString: String): String {
            if (uriString.isBlank()) return ""
            val treeSegment = uriString.substringAfter("/tree/", "")
                .ifBlank { uriString.substringAfterLast('/', "") }
            if (treeSegment.isBlank()) return ""
            return decodeToken(treeSegment).substringBefore('?').trim()
        }

        fun decode(raw: String?): LibraryDirectoryConfig {
            if (raw.isNullOrBlank()) return LibraryDirectoryConfig()
            var initialized = false
            var entriesRaw = ""
            raw.split("|").forEach { part ->
                when {
                    part.startsWith("i=") -> initialized = part.removePrefix("i=") == "1"
                    part.startsWith("e=") -> entriesRaw = part.removePrefix("e=")
                }
            }
            val parsedEntries = if (entriesRaw.isBlank()) {
                emptyList()
            } else {
                entriesRaw.split(";").mapNotNull { row ->
                    val cols = row.split(",")
                    if (cols.size < 5) return@mapNotNull null
                    val id = decodeToken(cols[0]).trim()
                    val rawName = decodeToken(cols[1]).trim()
                    val uri = decodeToken(cols[2]).trim()
                    val isDefault = cols[3] == "1"
                    val kind = DefaultDirectoryKind.fromId(decodeToken(cols[4]))
                    val authority = if (cols.size >= 6) {
                        decodeToken(cols[5]).trim()
                    } else {
                        ""
                    }
                    val pathHint = if (cols.size >= 7) {
                        decodeToken(cols[6]).trim()
                    } else {
                        ""
                    }
                    val lockedFlag = if (cols.size >= 8) {
                        cols[7] == "1"
                    } else {
                        isDefault || kind != null
                    }
                    val cleanName = normalizedDefaultName(kind, rawName)
                    if (id.isEmpty() || cleanName.isEmpty()) return@mapNotNull null
                    LibraryDirectoryEntry(
                        id = id,
                        displayName = cleanName,
                        treeUri = uri,
                        isDefault = isDefault,
                        defaultKind = kind,
                        providerAuthority = authority,
                        pathHint = pathHint,
                        isLocked = lockedFlag || isDefault || kind != null,
                    )
                }.distinctBy { it.id }
            }
            return LibraryDirectoryConfig(
                entries = parsedEntries,
                initialized = initialized,
            )
        }

        private fun encodeToken(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name())

        private fun decodeToken(value: String): String =
            try {
                URLDecoder.decode(value, StandardCharsets.UTF_8.name())
            } catch (_: Exception) {
                value
            }
    }
}

sealed interface DirectoryMutationResult {
    data class Success(
        val config: LibraryDirectoryConfig,
        val affectedEntry: LibraryDirectoryEntry,
    ) : DirectoryMutationResult

    data object DuplicateUri : DirectoryMutationResult
    data object InvalidName : DirectoryMutationResult
    data object InvalidUri : DirectoryMutationResult
    data object NotFound : DirectoryMutationResult
    data object ProtectedOrLocked : DirectoryMutationResult
}

object LibraryDirectoryManager {

    fun initializeOrSync(
        config: LibraryDirectoryConfig,
        legacyMangaLibraryUri: String,
        legacyConverterOutputUri: String,
        legacyExcluderMangaUri: String = "",
    ): LibraryDirectoryConfig {
        val cleanLibUri = legacyMangaLibraryUri.trim()
        val cleanConvUri = legacyConverterOutputUri.trim()
        val cleanExcluderUri = legacyExcluderMangaUri.trim()
        val effectiveLegacyConv = if (cleanConvUri == cleanLibUri) "" else cleanConvUri

        if (!config.initialized) {
            val defaults = listOf(
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_NAME,
                    treeUri = cleanLibUri,
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.MANGA_LIBRARY,
                    providerAuthority = LibraryDirectoryConfig.extractAuthorityFromUri(cleanLibUri),
                    pathHint = LibraryDirectoryConfig.extractPathHintFromUri(cleanLibUri),
                    isLocked = true,
                ),
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_DESTINATION_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_DESTINATION_NAME,
                    treeUri = effectiveLegacyConv,
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.DESTINATION,
                    providerAuthority = LibraryDirectoryConfig.extractAuthorityFromUri(effectiveLegacyConv),
                    pathHint = LibraryDirectoryConfig.extractPathHintFromUri(effectiveLegacyConv),
                    isLocked = true,
                ),
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME,
                    treeUri = cleanExcluderUri,
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.EXCLUDER_MANGA,
                    providerAuthority = LibraryDirectoryConfig.extractAuthorityFromUri(cleanExcluderUri),
                    pathHint = LibraryDirectoryConfig.extractPathHintFromUri(cleanExcluderUri),
                    isLocked = true,
                ),
            )
            return LibraryDirectoryConfig(entries = defaults, initialized = true)
        }

        val updated = config.entries.map { entry ->
            when (entry.defaultKind) {
                DefaultDirectoryKind.MANGA_LIBRARY -> {
                    val migratedName = LibraryDirectoryConfig.normalizedDefaultName(
                        entry.defaultKind,
                        entry.displayName,
                    )
                    val nextUri = if (cleanLibUri.isNotEmpty() && entry.treeUri.isBlank()) {
                        cleanLibUri
                    } else {
                        entry.treeUri
                    }
                    entry.copy(
                        displayName = migratedName,
                        treeUri = nextUri,
                        isDefault = true,
                        isLocked = true,
                    )
                }

                DefaultDirectoryKind.DESTINATION -> {
                    val migratedName = LibraryDirectoryConfig.normalizedDefaultName(
                        entry.defaultKind,
                        entry.displayName,
                    )
                    val nextUri = if (effectiveLegacyConv.isNotEmpty() && entry.treeUri.isBlank()) {
                        effectiveLegacyConv
                    } else {
                        entry.treeUri
                    }
                    entry.copy(
                        displayName = migratedName,
                        treeUri = nextUri,
                        isDefault = true,
                        isLocked = true,
                    )
                }

                DefaultDirectoryKind.EXCLUDER_MANGA -> {
                    val migratedName = LibraryDirectoryConfig.normalizedDefaultName(
                        entry.defaultKind,
                        entry.displayName,
                    )
                    val nextUri = if (cleanExcluderUri.isNotEmpty() && entry.treeUri.isBlank()) {
                        cleanExcluderUri
                    } else {
                        entry.treeUri
                    }
                    entry.copy(
                        displayName = migratedName,
                        treeUri = nextUri,
                        isDefault = true,
                        isLocked = true,
                    )
                }

                null -> entry
            }
        }.toMutableList()

        // Ensure all 3 protected system roles exist even when upgrading from v1 config
        if (updated.none { it.defaultKind == DefaultDirectoryKind.MANGA_LIBRARY }) {
            updated.add(
                0,
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_NAME,
                    treeUri = cleanLibUri,
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.MANGA_LIBRARY,
                    isLocked = true,
                ),
            )
        }
        if (updated.none { it.defaultKind == DefaultDirectoryKind.DESTINATION }) {
            updated.add(
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_DESTINATION_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_DESTINATION_NAME,
                    treeUri = effectiveLegacyConv,
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.DESTINATION,
                    isLocked = true,
                ),
            )
        }
        if (updated.none { it.defaultKind == DefaultDirectoryKind.EXCLUDER_MANGA }) {
            updated.add(
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME,
                    treeUri = cleanExcluderUri,
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.EXCLUDER_MANGA,
                    isLocked = true,
                ),
            )
        }

        return config.copy(entries = updated, initialized = true)
    }

    fun browsableEntries(config: LibraryDirectoryConfig): List<LibraryDirectoryEntry> =
        config.entries.filter { it.defaultKind != DefaultDirectoryKind.EXCLUDER_MANGA }

    fun customSourceEntries(config: LibraryDirectoryConfig): List<LibraryDirectoryEntry> =
        config.entries.filter { !it.isSystemProtected }

    fun converterSourceEntries(config: LibraryDirectoryConfig): List<LibraryDirectoryEntry> {
        val mangaFolder = config.entries.firstOrNull {
            it.defaultKind == DefaultDirectoryKind.MANGA_LIBRARY
        }
        val customs = config.entries.filter { !it.isSystemProtected }
        return buildList {
            if (mangaFolder != null) add(mangaFolder)
            addAll(customs)
        }
    }

    fun systemEntry(config: LibraryDirectoryConfig, kind: DefaultDirectoryKind): LibraryDirectoryEntry? =
        config.entries.firstOrNull { it.defaultKind == kind }

    fun defaultEntryIdOnOpen(config: LibraryDirectoryConfig): String? {
        val entries = browsableEntries(config)
        if (entries.isEmpty()) return null
        return entries.firstOrNull {
            it.defaultKind == DefaultDirectoryKind.DESTINATION ||
                it.id == LibraryDirectoryConfig.DEFAULT_DESTINATION_ID
        }?.id ?: entries.first().id
    }

    fun resolveSelectedEntry(
        config: LibraryDirectoryConfig,
        selectedId: String?,
    ): LibraryDirectoryEntry? {
        val browsable = browsableEntries(config)
        if (browsable.isEmpty()) return null
        if (!selectedId.isNullOrBlank()) {
            browsable.firstOrNull { it.id == selectedId }?.let { return it }
        }
        val defaultId = defaultEntryIdOnOpen(config)
        return browsable.firstOrNull { it.id == defaultId } ?: browsable.firstOrNull()
    }

    fun effectiveTreeUri(
        config: LibraryDirectoryConfig,
        entryId: String?,
    ): String {
        val entry = config.entries.firstOrNull { it.id == entryId }
            ?: resolveSelectedEntry(config, entryId)
            ?: return ""
        if (entry.treeUri.isNotBlank()) return entry.treeUri.trim()
        if (entry.defaultKind == DefaultDirectoryKind.DESTINATION) {
            return config.entries
                .firstOrNull { it.defaultKind == DefaultDirectoryKind.MANGA_LIBRARY }
                ?.treeUri
                ?.trim()
                .orEmpty()
        }
        return ""
    }

    fun normalizeUriKey(uri: String): String = uri.trim().trimEnd('/')

    fun hasDuplicateUri(
        config: LibraryDirectoryConfig,
        candidateUri: String,
        excludeEntryId: String? = null,
    ): Boolean {
        val key = normalizeUriKey(candidateUri)
        if (key.isEmpty()) return false
        return config.entries.any { entry ->
            entry.id != excludeEntryId &&
                entry.treeUri.isNotBlank() &&
                normalizeUriKey(entry.treeUri) == key
        }
    }

    fun addDirectory(
        config: LibraryDirectoryConfig,
        displayName: String,
        treeUri: String,
        newId: String = "dir_${System.currentTimeMillis()}",
        isLocked: Boolean = false,
    ): DirectoryMutationResult {
        val cleanName = displayName.trim()
        val cleanUri = treeUri.trim()
        if (cleanName.isEmpty()) return DirectoryMutationResult.InvalidName
        if (cleanUri.isEmpty()) return DirectoryMutationResult.InvalidUri
        if (hasDuplicateUri(config, cleanUri)) return DirectoryMutationResult.DuplicateUri

        val uniqueId = if (config.entries.none { it.id == newId }) {
            newId
        } else {
            "${newId}_${config.entries.size + 1}"
        }
        val entry = LibraryDirectoryEntry(
            id = uniqueId,
            displayName = cleanName,
            treeUri = cleanUri,
            isDefault = false,
            defaultKind = null,
            providerAuthority = LibraryDirectoryConfig.extractAuthorityFromUri(cleanUri),
            pathHint = LibraryDirectoryConfig.extractPathHintFromUri(cleanUri),
            isLocked = isLocked,
        )
        return DirectoryMutationResult.Success(
            config = config.copy(
                entries = config.entries + entry,
                initialized = true,
            ),
            affectedEntry = entry,
        )
    }

    fun editDirectory(
        config: LibraryDirectoryConfig,
        entryId: String,
        newDisplayName: String,
        newTreeUri: String?,
        newLocked: Boolean? = null,
    ): DirectoryMutationResult {
        val existing = config.entries.firstOrNull { it.id == entryId }
            ?: return DirectoryMutationResult.NotFound
        val cleanName = if (existing.isSystemProtected) {
            existing.displayName
        } else {
            newDisplayName.trim()
        }
        if (cleanName.isEmpty()) return DirectoryMutationResult.InvalidName

        val resolvedUri = newTreeUri?.trim() ?: existing.treeUri
        if (newTreeUri != null && resolvedUri.isEmpty()) {
            return DirectoryMutationResult.InvalidUri
        }
        if (resolvedUri.isNotEmpty() && hasDuplicateUri(config, resolvedUri, excludeEntryId = entryId)) {
            return DirectoryMutationResult.DuplicateUri
        }

        val resolvedLocked = if (existing.isSystemProtected) {
            true
        } else {
            newLocked ?: existing.isLocked
        }

        val updatedEntry = existing.copy(
            displayName = cleanName,
            treeUri = resolvedUri,
            providerAuthority = if (newTreeUri != null) {
                LibraryDirectoryConfig.extractAuthorityFromUri(resolvedUri)
            } else {
                existing.providerAuthority
            },
            pathHint = if (newTreeUri != null) {
                LibraryDirectoryConfig.extractPathHintFromUri(resolvedUri)
            } else {
                existing.pathHint
            },
            isLocked = resolvedLocked,
        )
        val updatedList = config.entries.map { if (it.id == entryId) updatedEntry else it }
        return DirectoryMutationResult.Success(
            config = config.copy(entries = updatedList, initialized = true),
            affectedEntry = updatedEntry,
        )
    }

    fun setDirectoryLocked(
        config: LibraryDirectoryConfig,
        entryId: String,
        locked: Boolean,
    ): DirectoryMutationResult {
        val existing = config.entries.firstOrNull { it.id == entryId }
            ?: return DirectoryMutationResult.NotFound
        if (existing.isSystemProtected && !locked) {
            return DirectoryMutationResult.ProtectedOrLocked
        }
        val updatedEntry = existing.copy(isLocked = if (existing.isSystemProtected) true else locked)
        val updatedList = config.entries.map { if (it.id == entryId) updatedEntry else it }
        return DirectoryMutationResult.Success(
            config = config.copy(entries = updatedList, initialized = true),
            affectedEntry = updatedEntry,
        )
    }

    fun assignTreeUriToEntry(
        config: LibraryDirectoryConfig,
        entryId: String,
        newTreeUri: String,
    ): DirectoryMutationResult {
        val existing = config.entries.firstOrNull { it.id == entryId }
            ?: return DirectoryMutationResult.NotFound
        val cleanUri = newTreeUri.trim()
        if (cleanUri.isEmpty()) return DirectoryMutationResult.InvalidUri
        if (hasDuplicateUri(config, cleanUri, excludeEntryId = entryId)) {
            return DirectoryMutationResult.DuplicateUri
        }
        val updatedEntry = existing.copy(
            treeUri = cleanUri,
            providerAuthority = LibraryDirectoryConfig.extractAuthorityFromUri(cleanUri),
            pathHint = LibraryDirectoryConfig.extractPathHintFromUri(cleanUri),
        )
        val updatedList = config.entries.map { if (it.id == entryId) updatedEntry else it }
        return DirectoryMutationResult.Success(
            config = config.copy(entries = updatedList, initialized = true),
            affectedEntry = updatedEntry,
        )
    }

    fun syncDefaultUriFromSettings(
        config: LibraryDirectoryConfig,
        kind: DefaultDirectoryKind,
        newUri: String,
    ): LibraryDirectoryConfig {
        val cleanUri = newUri.trim()
        val existing = config.entries.firstOrNull { it.defaultKind == kind } ?: return config
        if (cleanUri.isNotEmpty() && hasDuplicateUri(config, cleanUri, excludeEntryId = existing.id)) {
            return config
        }
        return config.copy(
            entries = config.entries.map { entry ->
                if (entry.id == existing.id) {
                    entry.copy(
                        treeUri = cleanUri,
                        providerAuthority = LibraryDirectoryConfig.extractAuthorityFromUri(cleanUri),
                        pathHint = LibraryDirectoryConfig.extractPathHintFromUri(cleanUri),
                    )
                } else {
                    entry
                }
            },
            initialized = true,
        )
    }

    /**
     * Removes ONLY an unlocked custom directory reference entry from configuration.
     * Protected system directories (MangaFolder, CBZ Converter Path, Excluder Manga) and
     * locked custom folders CANNOT be removed.
     * Underlying folders and files on device storage are NEVER modified or deleted.
     */
    fun removeDirectory(
        config: LibraryDirectoryConfig,
        entryId: String,
    ): Pair<LibraryDirectoryConfig, String?> {
        val target = config.entries.firstOrNull { it.id == entryId }
        if (target == null || target.effectiveLocked) {
            return config to defaultEntryIdOnOpen(config)
        }
        val remaining = config.entries.filterNot { it.id == entryId }
        val nextConfig = config.copy(entries = remaining, initialized = true)
        val fallbackId = defaultEntryIdOnOpen(nextConfig)
        return nextConfig to fallbackId
    }
}
