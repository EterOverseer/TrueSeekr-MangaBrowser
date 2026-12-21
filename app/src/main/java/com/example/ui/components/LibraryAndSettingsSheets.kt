package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.browser.AdFilterListUi
import com.example.browser.AdFilterUiState
import com.example.browser.DownloadItemUi
import com.example.browser.DownloadStatus
import com.example.browser.FilterRulesSectionState
import com.example.browser.MenuAnimationSpeed
import com.example.browser.MenuStyle
import com.example.browser.SearchEngine
import com.example.browser.UrlUtils
import com.example.data.db.BookmarkEntity
import com.example.data.db.CustomBlockRuleEntity
import com.example.data.db.HistoryEntity
import com.example.data.prefs.BrowserSettingsState
import com.example.manga.DirectoryAccessStatus
import com.example.manga.DirectoryHealthSnapshot
import com.example.manga.SafLibrarySaver
import com.example.manga.SystemDirectoryRoleStatus
import com.example.ui.PendingImportConfirmation
import io.github.edsuns.adfilter.DownloadState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksBottomSheet(
    bookmarks: List<BookmarkEntity>,
    onOpenInCurrentTab: (String) -> Unit,
    onOpenInNewTab: (String) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(bookmarks, query) {
        val q = query.trim()
        if (q.isEmpty()) bookmarks
        else bookmarks.filter {
            it.title.contains(q, ignoreCase = true) || it.url.contains(q, ignoreCase = true)
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.bookmarks_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (bookmarks.isNotEmpty()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.bookmarks_search_hint)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (filtered.isEmpty()) {
                Text(
                    text = stringResource(R.string.bookmarks_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filtered, key = { it.id }) { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onOpenInCurrentTab(item.url)
                                    onDismiss()
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bookmark,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title.ifBlank { UrlUtils.displayHostOrUrl(item.url) },
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.url,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        onOpenInNewTab(item.url)
                                        onDismiss()
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = stringResource(R.string.cd_open_in_new_tab),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteBookmark(item.id) },
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.cd_delete_bookmark),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryBottomSheet(
    history: List<HistoryEntity>,
    onOpenUrl: (String) -> Unit,
    onDeleteEntry: (Long) -> Unit,
    onClearAllHistory: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val timeFormatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    val filtered = remember(history, query) {
        val q = query.trim()
        if (q.isEmpty()) history
        else history.filter {
            it.title.contains(q, ignoreCase = true) || it.url.contains(q, ignoreCase = true)
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.confirm_clear_title)) },
            text = { Text(stringResource(R.string.confirm_clear_history_msg)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        onClearAllHistory()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.history_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                if (history.isNotEmpty()) {
                    TextButton(
                        onClick = { confirmClear = true },
                        modifier = Modifier.testTag("history_clear_all_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.history_clear_all),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            if (history.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.history_search_hint)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (filtered.isEmpty()) {
                Text(
                    text = stringResource(R.string.history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filtered, key = { it.id }) { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onOpenUrl(item.url)
                                    onDismiss()
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title.ifBlank { UrlUtils.displayHostOrUrl(item.url) },
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${UrlUtils.displayHostOrUrl(item.url)} • ${
                                            timeFormatter.format(Date(item.visitedAt))
                                        }",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteEntry(item.id) },
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.cd_delete_history),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsBottomSheet(
    downloads: List<DownloadItemUi>,
    onOpenDownload: (DownloadItemUi) -> Unit,
    onRemoveRecord: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.downloads_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(modifier = Modifier.height(12.dp))

            if (downloads.isEmpty()) {
                Text(
                    text = stringResource(R.string.downloads_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(downloads, key = { it.id }) { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = item.fileName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = { onRemoveRecord(item.id) },
                                        modifier = Modifier.minimumInteractiveComponentSize(),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.cd_remove_download),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }

                                val statusText = when (item.status) {
                                    DownloadStatus.PENDING -> stringResource(R.string.downloads_status_pending)
                                    DownloadStatus.RUNNING -> {
                                        val pct = item.progressPercent
                                        if (pct != null) {
                                            stringResource(R.string.downloads_status_running, pct)
                                        } else {
                                            stringResource(R.string.downloads_status_running_unknown)
                                        }
                                    }

                                    DownloadStatus.PAUSED -> stringResource(R.string.downloads_status_paused)
                                    DownloadStatus.SUCCESSFUL -> stringResource(R.string.downloads_status_success)
                                    DownloadStatus.FAILED -> stringResource(R.string.downloads_status_failed)
                                }

                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = when (item.status) {
                                        DownloadStatus.SUCCESSFUL -> MaterialTheme.colorScheme.secondary
                                        DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )

                                if (item.status == DownloadStatus.RUNNING) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    val pct = item.progressPercent
                                    if (pct != null) {
                                        LinearProgressIndicator(
                                            progress = { pct / 100f },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    } else {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    }
                                }

                                if (item.status == DownloadStatus.SUCCESSFUL) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    OutlinedButton(onClick = { onOpenDownload(item) }) {
                                        Text(stringResource(R.string.downloads_open))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    settings: BrowserSettingsState,
    adFilterState: AdFilterUiState = AdFilterUiState(),
    customBlockRules: List<CustomBlockRuleEntity> = emptyList(),
    onSaveHomepage: (String) -> Unit,
    onSelectSearchEngine: (SearchEngine) -> Unit,
    onToggleGlobalAdBlock: (Boolean) -> Unit,
    onToggleFilterList: (String, Boolean) -> Unit = { _, _ -> },
    onUpdateAllFilters: () -> Unit = {},
    onDownloadFilterList: (String) -> Unit = {},
    onAddFilterUrl: (String) -> Boolean = { false },
    onRemoveFilterList: (String) -> Unit = {},
    onRemoveCustomBlockRule: (Long) -> Unit = {},
    onTogglePopupBlocker: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onSelectMenuStyle: (MenuStyle) -> Unit = {},
    onToggleMenuAnimation: (Boolean) -> Unit = {},
    onSelectMenuAnimationSpeed: (MenuAnimationSpeed) -> Unit = {},
    onToggleConfirmBeforeExitingGroup: (Boolean) -> Unit = {},
    onOpenCustomLayout: () -> Unit = {},
    onOpenCustomDesign: () -> Unit = {},
    directoryHealth: DirectoryHealthSnapshot? = null,
    onChooseMangaLibraryFolder: () -> Unit,
    onChooseConverterOutputFolder: () -> Unit,
    onChooseExcluderMangaFolder: () -> Unit = {},
    onResetConverterOutputFolder: () -> Unit = {},
    onOpenInitialSetup: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    onClearHistory: () -> Unit,
    onClearCache: () -> Unit,
    onClearCookies: () -> Unit,
    onClearAllData: () -> Unit,
    onDismiss: () -> Unit,
    onOpenProcessCenter: () -> Unit = {},
    onToggleProcessCenterEnabled: (Boolean) -> Unit = {},
    onToggleProcessCenterIdleCapsule: (Boolean) -> Unit = {},
    onToggleProcessCenterGlassStyle: (Boolean) -> Unit = {},
    onToggleProcessCenterCompactRows: (Boolean) -> Unit = {},
    onToggleProcessCenterAutoCollapse: (Boolean) -> Unit = {},
    onToggleProcessCenterCompletedCount: (Boolean) -> Unit = {},
    onToggleProcessCenterAnimations: (Boolean) -> Unit = {},
    onSetProcessCenterRetentionDays: (Int) -> Unit = {},
    onOpenEnhancementCenter: () -> Unit = {},
    blockingLogEntries: List<com.example.browser.SanitizedBlockLogEntry> = emptyList(),
    onSelectProtectionMode: (com.example.browser.AdBlockProtectionMode) -> Unit = {},
    onSelectFilterUpdateFrequency: (com.example.browser.FilterUpdateFrequency) -> Unit = {},
    onToggleCosmeticFiltering: (Boolean) -> Unit = {},
    onToggleTrackingProtection: (Boolean) -> Unit = {},
    onToggleRedirectBlocking: (Boolean) -> Unit = {},
    onToggleExternalAppBlocking: (Boolean) -> Unit = {},
    onClearBlockingLog: () -> Unit = {},
    onToggleMediaAutoDetect: (Boolean) -> Unit = {},
    onToggleMediaBackgroundPlay: (Boolean) -> Unit = {},
    onToggleMediaMiniControls: (Boolean) -> Unit = {},
) {
    RedesignedSettingsScreen(
        settings = settings,
        adFilterState = adFilterState,
        customBlockRules = customBlockRules,
        onSaveHomepage = onSaveHomepage,
        onSelectSearchEngine = onSelectSearchEngine,
        onToggleGlobalAdBlock = onToggleGlobalAdBlock,
        onToggleFilterList = onToggleFilterList,
        onUpdateAllFilters = onUpdateAllFilters,
        onDownloadFilterList = onDownloadFilterList,
        onAddFilterUrl = onAddFilterUrl,
        onRemoveFilterList = onRemoveFilterList,
        onRemoveCustomBlockRule = onRemoveCustomBlockRule,
        onTogglePopupBlocker = onTogglePopupBlocker,
        onToggleDarkTheme = onToggleDarkTheme,
        onSelectMenuStyle = onSelectMenuStyle,
        onToggleMenuAnimation = onToggleMenuAnimation,
        onSelectMenuAnimationSpeed = onSelectMenuAnimationSpeed,
        onToggleConfirmBeforeExitingGroup = onToggleConfirmBeforeExitingGroup,
        onOpenCustomLayout = onOpenCustomLayout,
        onOpenCustomDesign = onOpenCustomDesign,
        directoryHealth = directoryHealth,
        onChooseMangaLibraryFolder = onChooseMangaLibraryFolder,
        onChooseConverterOutputFolder = onChooseConverterOutputFolder,
        onChooseExcluderMangaFolder = onChooseExcluderMangaFolder,
        onOpenInitialSetup = onOpenInitialSetup,
        onExportBackup = onExportBackup,
        onImportBackup = onImportBackup,
        onClearHistory = onClearHistory,
        onClearCache = onClearCache,
        onClearCookies = onClearCookies,
        onClearAllData = onClearAllData,
        onDismiss = onDismiss,
        onOpenProcessCenter = onOpenProcessCenter,
        onToggleProcessCenterEnabled = onToggleProcessCenterEnabled,
        onToggleProcessCenterIdleCapsule = onToggleProcessCenterIdleCapsule,
        onToggleProcessCenterGlassStyle = onToggleProcessCenterGlassStyle,
        onToggleProcessCenterCompactRows = onToggleProcessCenterCompactRows,
        onToggleProcessCenterAutoCollapse = onToggleProcessCenterAutoCollapse,
        onToggleProcessCenterCompletedCount = onToggleProcessCenterCompletedCount,
        onToggleProcessCenterAnimations = onToggleProcessCenterAnimations,
        onSetProcessCenterRetentionDays = onSetProcessCenterRetentionDays,
        onOpenEnhancementCenter = onOpenEnhancementCenter,
        blockingLogEntries = blockingLogEntries,
        onSelectProtectionMode = onSelectProtectionMode,
        onSelectFilterUpdateFrequency = onSelectFilterUpdateFrequency,
        onToggleCosmeticFiltering = onToggleCosmeticFiltering,
        onToggleTrackingProtection = onToggleTrackingProtection,
        onToggleRedirectBlocking = onToggleRedirectBlocking,
        onToggleExternalAppBlocking = onToggleExternalAppBlocking,
        onClearBlockingLog = onClearBlockingLog,
        onToggleMediaAutoDetect = onToggleMediaAutoDetect,
        onToggleMediaBackgroundPlay = onToggleMediaBackgroundPlay,
        onToggleMediaMiniControls = onToggleMediaMiniControls,
    )
}

@Composable
fun ImportBackupConfirmDialog(
    pending: PendingImportConfirmation,
    onConfirmMerge: () -> Unit,
    onConfirmReplace: () -> Unit,
    onRemapPath: (String) -> Unit = {},
    onRemapRoot: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val s = pending.summary
    val plan = pending.smartPathPlan
    var showPathDetails by remember {
        mutableStateOf(plan?.hasProblemPaths == true)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_import_confirm_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.backup_import_confirm_file, pending.fileName),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(
                        R.string.backup_import_summary_bookmarks,
                        s.bookmarksCount,
                        s.historyCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(
                        R.string.backup_import_summary_tabs_groups,
                        s.tabsCount,
                        s.tabGroupsCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(
                        R.string.backup_import_summary_manga,
                        s.seriesPresetsCount,
                        s.mangaTagsCount,
                        s.readingProgressCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(
                        R.string.backup_import_summary_directories_filters,
                        s.directoriesCount,
                        s.adFilterListsCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(
                        R.string.backup_import_summary_rules_settings,
                        s.siteSettingsCount + s.customBlockRulesCount,
                        s.settingsCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )

                if (plan != null && plan.hasAnySavedPaths) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Surface(
                        color = if (plan.hasProblemPaths) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("smart_path_restore_card"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Smart Path Restore",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${plan.validCount}/${plan.items.size} ready",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (plan.hasProblemPaths) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                )
                            }
                            Text(
                                text = if (plan.canOneTapRestore) {
                                    "All saved folder paths verified and accessible. Use Confirm & Restore All Paths below."
                                } else {
                                    "${plan.problemCount} path(s) need attention. Existing valid paths are preserved automatically."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            plan.warnings.forEach { warn ->
                                Text(
                                    text = "• $warn",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                TextButton(
                                    onClick = { showPathDetails = !showPathDetails },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("smart_path_toggle_review_button"),
                                ) {
                                    Text(if (showPathDetails) "Hide Paths" else "Review / Edit Paths")
                                }
                                if (plan.hasProblemPaths) {
                                    TextButton(
                                        onClick = onRemapRoot,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("smart_path_match_root_button"),
                                    ) {
                                        Text("Match Root Folder")
                                    }
                                }
                            }
                            AnimatedVisibility(visible = showPathDetails) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    plan.items.forEach { item ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = item.displayName,
                                                        style = MaterialTheme.typography.labelLarge,
                                                    )
                                                    val statusLabel = if (item.remappedUri.isNotBlank()) {
                                                        "Remapped & Verified"
                                                    } else {
                                                        item.status.label
                                                    }
                                                    Text(
                                                        text = "$statusLabel • ${item.savedPathHint.ifBlank { item.detailMessage }}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (item.isReadyToRestore) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            MaterialTheme.colorScheme.error
                                                        },
                                                    )
                                                }
                                                TextButton(
                                                    onClick = { onRemapPath(item.id) },
                                                    modifier = Modifier
                                                        .minimumInteractiveComponentSize()
                                                        .testTag("smart_path_remap_${item.id}"),
                                                ) {
                                                    Text(if (item.isReadyToRestore) "Change" else "Remap")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (pending.directoriesNeedingReconnectionCount > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backup_import_reconnect_warning"),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.backup_import_directory_reconnect_warning,
                                pending.directoriesNeedingReconnectionCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.backup_import_mode_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onConfirmMerge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("backup_import_merge_button"),
                ) {
                    Text(
                        if (plan?.canOneTapRestore == true) {
                            "Confirm & Restore All Paths (Merge)"
                        } else {
                            stringResource(R.string.backup_import_merge)
                        },
                    )
                }
                OutlinedButton(
                    onClick = onConfirmReplace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("backup_import_replace_button"),
                ) {
                    Text(
                        text = if (plan?.canOneTapRestore == true) {
                            "Confirm & Restore All Paths (Replace)"
                        } else {
                            stringResource(R.string.backup_import_replace)
                        },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("backup_import_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

