package com.example.manga

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.prefs.BrowserSettingsState

enum class DirectoryAccessStatus {
    ACCESS_GRANTED,
    NEEDS_RECONNECTION,
    ACCESS_MISSING,
}

data class SystemDirectoryRoleStatus(
    val kind: DefaultDirectoryKind,
    val title: String,
    val treeUri: String,
    val isConfigured: Boolean,
    val accessStatus: DirectoryAccessStatus,
    val folderDisplayHint: String,
)

data class DirectoryHealthSnapshot(
    val mangaFolder: SystemDirectoryRoleStatus,
    val cbzConverterPath: SystemDirectoryRoleStatus,
    val excluderManga: SystemDirectoryRoleStatus,
    val notificationPermissionGranted: Boolean,
) {
    val coreLibraryReady: Boolean
        get() = mangaFolder.accessStatus == DirectoryAccessStatus.ACCESS_GRANTED &&
            cbzConverterPath.accessStatus == DirectoryAccessStatus.ACCESS_GRANTED

    val isExcluderReady: Boolean
        get() = excluderManga.accessStatus == DirectoryAccessStatus.ACCESS_GRANTED

    val isConverterPathReady: Boolean
        get() = cbzConverterPath.accessStatus == DirectoryAccessStatus.ACCESS_GRANTED

    val allRequiredReady: Boolean
        get() = coreLibraryReady && isExcluderReady

    val anyConfiguredNeedsReconnection: Boolean
        get() = listOf(mangaFolder, cbzConverterPath, excluderManga).any {
            it.accessStatus == DirectoryAccessStatus.NEEDS_RECONNECTION
        }
}

object DirectoryHealthChecker {

    fun isNotificationPermissionGranted(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun evaluate(context: Context, settings: BrowserSettingsState): DirectoryHealthSnapshot {
        val synced = LibraryDirectoryManager.initializeOrSync(
            config = settings.libraryDirectoriesConfig,
            legacyMangaLibraryUri = settings.mangaLibraryUri,
            legacyConverterOutputUri = settings.converterOutputUri,
            legacyExcluderMangaUri = settings.excluderMangaUri,
        )

        val mangaUri = settings.mangaLibraryUri.trim().ifBlank {
            LibraryDirectoryManager.systemEntry(synced, DefaultDirectoryKind.MANGA_LIBRARY)?.treeUri.orEmpty()
        }
        val converterUri = settings.converterOutputUri.trim().ifBlank {
            LibraryDirectoryManager.systemEntry(synced, DefaultDirectoryKind.DESTINATION)?.treeUri.orEmpty()
        }
        val excluderUri = settings.excluderMangaUri.trim().ifBlank {
            LibraryDirectoryManager.systemEntry(synced, DefaultDirectoryKind.EXCLUDER_MANGA)?.treeUri.orEmpty()
        }

        return DirectoryHealthSnapshot(
            mangaFolder = evaluateRole(
                context = context,
                kind = DefaultDirectoryKind.MANGA_LIBRARY,
                title = LibraryDirectoryConfig.DEFAULT_MANGA_LIBRARY_NAME,
                treeUri = mangaUri,
            ),
            cbzConverterPath = evaluateRole(
                context = context,
                kind = DefaultDirectoryKind.DESTINATION,
                title = LibraryDirectoryConfig.DEFAULT_DESTINATION_NAME,
                treeUri = converterUri,
            ),
            excluderManga = evaluateRole(
                context = context,
                kind = DefaultDirectoryKind.EXCLUDER_MANGA,
                title = LibraryDirectoryConfig.DEFAULT_EXCLUDER_MANGA_NAME,
                treeUri = excluderUri,
            ),
            notificationPermissionGranted = isNotificationPermissionGranted(context),
        )
    }

    fun evaluateRole(
        context: Context,
        kind: DefaultDirectoryKind,
        title: String,
        treeUri: String,
    ): SystemDirectoryRoleStatus {
        val clean = treeUri.trim()
        if (clean.isEmpty()) {
            return SystemDirectoryRoleStatus(
                kind = kind,
                title = title,
                treeUri = "",
                isConfigured = false,
                accessStatus = DirectoryAccessStatus.ACCESS_MISSING,
                folderDisplayHint = "",
            )
        }
        val hasAccess = SafLibrarySaver.hasValidTreePermission(context, clean)
        val status = if (hasAccess) {
            DirectoryAccessStatus.ACCESS_GRANTED
        } else {
            DirectoryAccessStatus.NEEDS_RECONNECTION
        }
        val hint = SafLibrarySaver.formatTreeDisplayName(context, clean)
        return SystemDirectoryRoleStatus(
            kind = kind,
            title = title,
            treeUri = clean,
            isConfigured = true,
            accessStatus = status,
            folderDisplayHint = hint,
        )
    }

    fun countDirectoriesNeedingReconnection(
        context: Context,
        entries: List<LibraryDirectoryEntry>,
    ): Int = entries.count { entry ->
        entry.treeUri.isNotBlank() && !SafLibrarySaver.hasReadTreePermission(context, entry.treeUri)
    }
}
