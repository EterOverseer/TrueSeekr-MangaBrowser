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
) {
    val context = LocalContext.current
    var homepageText by remember(settings.homepageUrl) { mutableStateOf(settings.homepageUrl) }
    var customFilterUrl by remember { mutableStateOf("") }
    var filterRulesSectionState by remember { mutableStateOf(FilterRulesSectionState(isExpanded = false)) }
    var confirmClearAll by remember { mutableStateOf(false) }
    val filterDateFormatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text(stringResource(R.string.confirm_clear_title)) },
            text = { Text(stringResource(R.string.confirm_clear_all_msg)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearAll = false
                        onClearAllData()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) {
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge,
            )

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.settings_section_general),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = homepageText,
                onValueChange = { homepageText = it },
                label = { Text(stringResource(R.string.settings_homepage_label)) },
                placeholder = { Text(stringResource(R.string.settings_homepage_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_homepage_input"),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = { onSaveHomepage(homepageText) },
                modifier = Modifier.testTag("settings_homepage_save"),
            ) {
                Text(stringResource(R.string.settings_homepage_save))
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.settings_search_engine),
                style = MaterialTheme.typography.bodyLarge,
            )
            SearchEngine.entries.forEach { engine ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { onSelectSearchEngine(engine) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = settings.searchEngine == engine,
                        onClick = { onSelectSearchEngine(engine) },
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = engine.label,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }

            SettingsSwitchItem(
                title = stringResource(R.string.settings_dark_theme),
                subtitle = null,
                checked = settings.darkThemeEnabled,
                onCheckedChange = onToggleDarkTheme,
                testTag = "settings_dark_theme_switch",
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

            Text(
                text = stringResource(R.string.settings_section_layout),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.settings_menu_style),
                style = MaterialTheme.typography.bodyLarge,
            )
            MenuStyle.entries.forEach { style ->
                val styleLabel = if (style == MenuStyle.CARD) {
                    stringResource(R.string.settings_menu_style_card)
                } else {
                    stringResource(R.string.settings_menu_style_list)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { onSelectMenuStyle(style) }
                        .padding(vertical = 2.dp)
                        .testTag("settings_menu_style_${style.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = settings.menuStyle == style,
                        onClick = { onSelectMenuStyle(style) },
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = styleLabel,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            SettingsSwitchItem(
                title = stringResource(R.string.settings_menu_animation_enable),
                subtitle = stringResource(R.string.settings_menu_animation_enable_desc),
                checked = settings.menuAnimationEnabled,
                onCheckedChange = onToggleMenuAnimation,
                testTag = "settings_menu_animation_switch",
            )

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.settings_menu_animation_speed),
                style = MaterialTheme.typography.bodyLarge,
                color = if (settings.menuAnimationEnabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            MenuAnimationSpeed.entries.forEach { speed ->
                val speedLabel = when (speed) {
                    MenuAnimationSpeed.SLOW -> stringResource(R.string.settings_menu_animation_slow)
                    MenuAnimationSpeed.NORMAL -> stringResource(R.string.settings_menu_animation_normal)
                    MenuAnimationSpeed.FAST -> stringResource(R.string.settings_menu_animation_fast)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable(enabled = settings.menuAnimationEnabled) {
                            onSelectMenuAnimationSpeed(speed)
                        }
                        .padding(vertical = 2.dp)
                        .testTag("settings_menu_animation_speed_${speed.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = settings.menuAnimationSpeed == speed,
                        onClick = { onSelectMenuAnimationSpeed(speed) },
                        enabled = settings.menuAnimationEnabled,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = speedLabel,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (settings.menuAnimationEnabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            SettingsSwitchItem(
                title = stringResource(R.string.settings_confirm_exit_group),
                subtitle = stringResource(R.string.settings_confirm_exit_group_desc),
                checked = settings.confirmBeforeExitingGroup,
                onCheckedChange = onToggleConfirmBeforeExitingGroup,
                testTag = "settings_confirm_exit_group_switch",
            )

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenCustomLayout,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_custom_layout_button"),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.settings_custom_layout))
                    Text(
                        text = stringResource(R.string.settings_custom_layout_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenCustomDesign,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_custom_design_button"),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.settings_custom_design))
                    Text(
                        text = stringResource(R.string.settings_custom_design_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

            Text(
                text = stringResource(R.string.settings_section_privacy),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(6.dp))

            SettingsSwitchItem(
                title = stringResource(R.string.settings_adblock_global),
                subtitle = stringResource(R.string.settings_adblock_global_desc),
                checked = settings.globalAdBlockEnabled,
                onCheckedChange = onToggleGlobalAdBlock,
                testTag = "settings_adblock_switch",
            )

            SettingsSwitchItem(
                title = stringResource(R.string.settings_popup_block),
                subtitle = stringResource(R.string.settings_popup_block_desc),
                checked = settings.popupBlockerEnabled,
                onCheckedChange = onTogglePopupBlocker,
                testTag = "settings_popup_switch",
            )

            Spacer(modifier = Modifier.height(12.dp))

            val enabledFilterCount = remember(adFilterState.filters) {
                adFilterState.filters.count { it.isEnabled }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clickable { filterRulesSectionState = filterRulesSectionState.toggled() }
                    .testTag("settings_adblock_filter_rules_header"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_adblock_section),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (adFilterState.filters.isNotEmpty()) {
                            Text(
                                text = stringResource(
                                    R.string.settings_adblock_filter_summary,
                                    enabledFilterCount,
                                    adFilterState.filters.size,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Icon(
                        imageVector = if (filterRulesSectionState.isExpanded) {
                            Icons.Rounded.ExpandLess
                        } else {
                            Icons.Rounded.ExpandMore
                        },
                        contentDescription = stringResource(R.string.settings_adblock_expand_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            AnimatedVisibility(visible = filterRulesSectionState.isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = onUpdateAllFilters,
                            enabled = adFilterState.isLibraryInitialized && !adFilterState.isUpdatingAny,
                            modifier = Modifier.testTag("settings_adblock_update_all"),
                        ) {
                            if (adFilterState.isUpdatingAny) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.settings_adblock_updating))
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.settings_adblock_update_all))
                            }
                        }
                    }

                    if (adFilterState.isLibraryInitialized &&
                        !adFilterState.hasDownloadedOnce &&
                        settings.globalAdBlockEnabled
                    ) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_adblock_fallback_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }

                    if (adFilterState.filters.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            adFilterState.filters.forEach { filterItem ->
                                FilterListSettingsCard(
                                    item = filterItem,
                                    dateFormatter = filterDateFormatter,
                                    onToggle = { enabled -> onToggleFilterList(filterItem.id, enabled) },
                                    onDownload = { onDownloadFilterList(filterItem.id) },
                                    onRemove = { onRemoveFilterList(filterItem.id) },
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = customFilterUrl,
                        onValueChange = { customFilterUrl = it },
                        label = { Text(stringResource(R.string.settings_adblock_add_url_label)) },
                        placeholder = { Text(stringResource(R.string.settings_adblock_add_url_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_adblock_url_input"),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            if (onAddFilterUrl(customFilterUrl)) {
                                customFilterUrl = ""
                            }
                        },
                        enabled = customFilterUrl.isNotBlank() && adFilterState.isLibraryInitialized,
                        modifier = Modifier.testTag("settings_adblock_add_button"),
                    ) {
                        Text(stringResource(R.string.settings_adblock_add_button))
                    }
                }
            }

            if (customBlockRules.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.settings_adblock_custom_rules_title, customBlockRules.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    customBlockRules.forEach { rule ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_block_rule_${rule.id}"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (rule.isHostRule) {
                                            stringResource(
                                                R.string.settings_adblock_custom_rule_host,
                                                rule.pattern,
                                            )
                                        } else {
                                            rule.pattern
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.settings_adblock_custom_rule_site,
                                            rule.siteHost,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveCustomBlockRule(rule.id) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("custom_block_rule_delete_${rule.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.settings_adblock_remove),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

            Text(
                text = stringResource(R.string.settings_section_manga),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            val mangaFolderLabel = remember(settings.mangaLibraryUri) {
                SafLibrarySaver.formatTreeDisplayName(context, settings.mangaLibraryUri)
            }
            SettingsSystemDirectoryRow(
                title = stringResource(R.string.settings_manga_folder),
                description = stringResource(R.string.settings_manga_folder_desc),
                folderLabel = mangaFolderLabel,
                roleStatus = directoryHealth?.mangaFolder,
                onChooseClick = onChooseMangaLibraryFolder,
                buttonTestTag = "settings_choose_manga_folder_button",
            )

            Spacer(modifier = Modifier.height(14.dp))

            val converterFolderLabel = remember(settings.converterOutputUri) {
                SafLibrarySaver.formatTreeDisplayName(context, settings.converterOutputUri)
            }
            SettingsSystemDirectoryRow(
                title = stringResource(R.string.settings_converter_output_folder),
                description = stringResource(R.string.settings_converter_output_desc),
                folderLabel = converterFolderLabel,
                roleStatus = directoryHealth?.cbzConverterPath,
                onChooseClick = onChooseConverterOutputFolder,
                buttonTestTag = "settings_choose_converter_output_button",
            )

            Spacer(modifier = Modifier.height(14.dp))

            val excluderFolderLabel = remember(settings.excluderMangaUri) {
                SafLibrarySaver.formatTreeDisplayName(context, settings.excluderMangaUri)
            }
            SettingsSystemDirectoryRow(
                title = stringResource(R.string.settings_excluder_manga_folder),
                description = stringResource(R.string.settings_excluder_manga_desc),
                folderLabel = excluderFolderLabel,
                roleStatus = directoryHealth?.excluderManga,
                onChooseClick = onChooseExcluderMangaFolder,
                buttonTestTag = "settings_choose_excluder_manga_button",
            )

            if (directoryHealth != null && !directoryHealth.isExcluderReady) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_excluder_required_notice"),
                ) {
                    Text(
                        text = stringResource(R.string.excluder_manga_required_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenInitialSetup,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("settings_open_permission_setup_button"),
            ) {
                Text(stringResource(R.string.setup_title))
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

            Text(
                text = stringResource(R.string.settings_section_data),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.settings_backup_section),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.settings_backup_section_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = onExportBackup,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_export_data_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.settings_export_data),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onImportBackup,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_import_data_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.settings_import_data),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedButton(
                onClick = onClearHistory,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_clear_history_button"),
            ) {
                Text(stringResource(R.string.settings_clear_history))
            }
            Spacer(modifier = Modifier.height(8.dp))

            OutlinedButton(
                onClick = onClearCache,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_clear_cache_button"),
            ) {
                Text(stringResource(R.string.settings_clear_cache))
            }
            Spacer(modifier = Modifier.height(8.dp))

            OutlinedButton(
                onClick = onClearCookies,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_clear_cookies_button"),
            ) {
                Text(stringResource(R.string.settings_clear_cookies))
            }
            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = { confirmClearAll = true },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_clear_all_button"),
            ) {
                Text(stringResource(R.string.settings_clear_all))
            }
            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
fun ImportBackupConfirmDialog(
    pending: PendingImportConfirmation,
    onConfirmMerge: () -> Unit,
    onConfirmReplace: () -> Unit,
    onDismiss: () -> Unit,
) {
    val s = pending.summary
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_import_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                if (pending.directoriesNeedingReconnectionCount > 0) {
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
                        .testTag("backup_import_merge_button"),
                ) {
                    Text(stringResource(R.string.backup_import_merge))
                }
                OutlinedButton(
                    onClick = onConfirmReplace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_import_replace_button"),
                ) {
                    Text(
                        text = stringResource(R.string.backup_import_replace),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("backup_import_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun SettingsSwitchItem(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun FilterListSettingsCard(
    item: AdFilterListUi,
    dateFormatter: SimpleDateFormat,
    onToggle: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
) {
    val statusText = when (item.downloadState) {
        DownloadState.ENQUEUED -> stringResource(R.string.settings_adblock_status_enqueued)
        DownloadState.DOWNLOADING -> stringResource(R.string.settings_adblock_status_downloading)
        DownloadState.INSTALLING -> stringResource(R.string.settings_adblock_status_installing)
        DownloadState.FAILED -> stringResource(R.string.settings_adblock_status_failed)
        DownloadState.CANCELLED -> stringResource(R.string.settings_adblock_status_cancelled)
        DownloadState.SUCCESS -> {
            if (item.filtersCount > 0) {
                stringResource(R.string.settings_adblock_status_ready, item.filtersCount)
            } else {
                stringResource(R.string.settings_adblock_status_ready_plain)
            }
        }

        DownloadState.NONE -> {
            if (item.hasDownloaded) {
                if (item.filtersCount > 0) {
                    stringResource(R.string.settings_adblock_status_ready, item.filtersCount)
                } else {
                    stringResource(R.string.settings_adblock_status_ready_plain)
                }
            } else {
                stringResource(R.string.settings_adblock_status_none)
            }
        }
    }

    val statusColor = when {
        item.downloadState.isRunning -> MaterialTheme.colorScheme.primary
        item.downloadState == DownloadState.FAILED -> MaterialTheme.colorScheme.error
        item.downloadState == DownloadState.SUCCESS || item.hasDownloaded -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val updatedText = if (item.updateTimeMs > 0L) {
        stringResource(
            R.string.settings_adblock_last_update,
            dateFormatter.format(Date(item.updateTimeMs)),
        )
    } else {
        stringResource(R.string.settings_adblock_never_updated)
    }

    val showRetry = !item.downloadState.isRunning &&
        (item.downloadState == DownloadState.FAILED ||
            item.downloadState == DownloadState.CANCELLED ||
            !item.hasDownloaded)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("filter_card_${item.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "$statusText • $updatedText",
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = item.isEnabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier.testTag("filter_switch_${item.id}"),
                )
            }

            if (item.downloadState.isRunning) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (showRetry || !item.isDefault) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showRetry) {
                        TextButton(
                            onClick = onDownload,
                            modifier = Modifier.testTag("filter_retry_${item.id}"),
                        ) {
                            Text(stringResource(R.string.settings_adblock_retry))
                        }
                    }
                    if (!item.isDefault) {
                        TextButton(
                            onClick = onRemove,
                            modifier = Modifier.testTag("filter_remove_${item.id}"),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_adblock_remove),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSystemDirectoryRow(
    title: String,
    description: String,
    folderLabel: String,
    roleStatus: SystemDirectoryRoleStatus?,
    onChooseClick: () -> Unit,
    buttonTestTag: String,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = stringResource(R.string.library_dir_system_protected_badge),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                val statusLabel = when (roleStatus?.accessStatus) {
                    DirectoryAccessStatus.ACCESS_GRANTED ->
                        stringResource(R.string.dir_status_access_granted)
                    DirectoryAccessStatus.NEEDS_RECONNECTION ->
                        stringResource(R.string.dir_status_needs_reconnection)
                    DirectoryAccessStatus.ACCESS_MISSING,
                    null -> if (folderLabel.isNotBlank()) {
                        stringResource(R.string.dir_status_configured)
                    } else {
                        stringResource(R.string.dir_status_access_missing)
                    }
                }
                val statusContainerColor = when (roleStatus?.accessStatus) {
                    DirectoryAccessStatus.ACCESS_GRANTED -> MaterialTheme.colorScheme.secondaryContainer
                    DirectoryAccessStatus.NEEDS_RECONNECTION,
                    DirectoryAccessStatus.ACCESS_MISSING,
                    null -> MaterialTheme.colorScheme.errorContainer
                }
                val statusTextColor = when (roleStatus?.accessStatus) {
                    DirectoryAccessStatus.ACCESS_GRANTED -> MaterialTheme.colorScheme.onSecondaryContainer
                    DirectoryAccessStatus.NEEDS_RECONNECTION,
                    DirectoryAccessStatus.ACCESS_MISSING,
                    null -> MaterialTheme.colorScheme.onErrorContainer
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = statusContainerColor,
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusTextColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = folderLabel.ifBlank { stringResource(R.string.settings_manga_folder_none) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onChooseClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(buttonTestTag),
                ) {
                    Text(
                        text = if (roleStatus?.accessStatus == DirectoryAccessStatus.NEEDS_RECONNECTION) {
                            stringResource(R.string.setup_reconnect_folder_button)
                        } else {
                            stringResource(R.string.settings_manga_folder_choose)
                        },
                    )
                }
            }
        }
    }
}

