package com.example.manga

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class DefaultDirectoryKind(val id: String) {
    MANGA_LIBRARY("manga_library"),
    DESTINATION("destination"),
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
)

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
            )
            if (entry.providerAuthority.isNotBlank() || entry.pathHint.isNotBlank()) {
                cols.add(encodeToken(entry.providerAuthority))
                cols.add(encodeToken(entry.pathHint))
            }
            cols.joinToString(",")
        }
        return "v1|i=$initFlag|e=$encodedEntries"
    }

    companion object {
        const val DEFAULT_MANGA_LIBRARY_ID = "default_manga_library"
        const val DEFAULT_DESTINATION_ID = "default_destination"
        const val DEFAULT_MANGA_LIBRARY_NAME = "คลังมังงะ"
        const val DEFAULT_DESTINATION_NAME = "โฟลเดอร์ปลายทาง"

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
                    val name = decodeToken(cols[1]).trim()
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
                    if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
                    LibraryDirectoryEntry(
                        id = id,
                        displayName = name,
                        treeUri = uri,
                        isDefault = isDefault,
                        defaultKind = kind,
                        providerAuthority = authority,
                        pathHint = pathHint,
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
}

object LibraryDirectoryManager {

    fun initializeOrSync(
        config: LibraryDirectoryConfig,
        legacyMangaLibraryUri: String,
        legacyConverterOutputUri: String,
    ): LibraryDirectoryConfig {
        val cleanLibUri = legacyMangaLibraryUri.trim()
        val cleanConvUri = legacyConverterOutputUri.trim()
        val effectiveLegacyConv = if (cleanConvUri == cleanLibUri) "" else cleanConvUri

        if (!config.initialized) {
            val defaults = listOf(
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_NAME,
                    treeUri = cleanLibUri,
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.MANGA_LIBRARY,
                ),
                LibraryDirectoryEntry(
                    id = LibraryDirectoryConfig.DEFAULT_DESTINATION_ID,
                    displayName = LibraryDirectoryConfig.DEFAULT_DESTINATION_NAME,
                    treeUri = effectiveLegacyConv,
                    isDefault = true,
                    defaultKind = DefaultDirectoryKind.DESTINATION,
                ),
            )
            return LibraryDirectoryConfig(entries = defaults, initialized = true)
        }

        // Keep initialized entries, only syncing legacy URIs onto existing default entries if blank or updated externally
        val updated = config.entries.map { entry ->
            when (entry.defaultKind) {
                DefaultDirectoryKind.MANGA_LIBRARY -> {
                    if (cleanLibUri.isNotEmpty() && entry.treeUri != cleanLibUri && entry.treeUri.isBlank()) {
                        entry.copy(treeUri = cleanLibUri)
                    } else {
                        entry
                    }
                }

                DefaultDirectoryKind.DESTINATION -> {
                    if (effectiveLegacyConv.isNotEmpty() && entry.treeUri != effectiveLegacyConv && entry.treeUri.isBlank()) {
                        entry.copy(treeUri = effectiveLegacyConv)
                    } else {
                        entry
                    }
                }

                null -> entry
            }
        }
        return config.copy(entries = updated, initialized = true)
    }

    fun defaultEntryIdOnOpen(config: LibraryDirectoryConfig): String? {
        val entries = config.entries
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
        if (config.entries.isEmpty()) return null
        if (!selectedId.isNullOrBlank()) {
            config.entries.firstOrNull { it.id == selectedId }?.let { return it }
        }
        val defaultId = defaultEntryIdOnOpen(config)
        return config.entries.firstOrNull { it.id == defaultId } ?: config.entries.firstOrNull()
    }

    fun effectiveTreeUri(
        config: LibraryDirectoryConfig,
        entryId: String?,
    ): String {
        val entry = resolveSelectedEntry(config, entryId) ?: return ""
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
    ): DirectoryMutationResult {
        val existing = config.entries.firstOrNull { it.id == entryId }
            ?: return DirectoryMutationResult.NotFound
        val cleanName = newDisplayName.trim()
        if (cleanName.isEmpty()) return DirectoryMutationResult.InvalidName

        val resolvedUri = newTreeUri?.trim() ?: existing.treeUri
        if (newTreeUri != null && resolvedUri.isEmpty()) {
            return DirectoryMutationResult.InvalidUri
        }
        if (resolvedUri.isNotEmpty() && hasDuplicateUri(config, resolvedUri, excludeEntryId = entryId)) {
            return DirectoryMutationResult.DuplicateUri
        }

        val updatedEntry = existing.copy(
            displayName = cleanName,
            treeUri = resolvedUri,
        )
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
        val updatedEntry = existing.copy(treeUri = cleanUri)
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
                if (entry.id == existing.id) entry.copy(treeUri = cleanUri) else entry
            },
            initialized = true,
        )
    }

    /**
     * Removes ONLY the directory reference entry from configuration.
     * Underlying folders and files on device storage are NEVER modified or deleted.
     */
    fun removeDirectory(
        config: LibraryDirectoryConfig,
        entryId: String,
    ): Pair<LibraryDirectoryConfig, String?> {
        val remaining = config.entries.filterNot { it.id == entryId }
        val nextConfig = config.copy(entries = remaining, initialized = true)
        val fallbackId = defaultEntryIdOnOpen(nextConfig)
        return nextConfig to fallbackId
    }
}
