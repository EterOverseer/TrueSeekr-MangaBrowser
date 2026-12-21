package com.example.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MoveDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.db.ReadingProgressEntity
import com.example.manga.CbzChapterItem
import com.example.manga.CbzReformatUiState
import com.example.manga.DefaultDirectoryKind
import com.example.manga.LibraryDirectoryEntry
import com.example.manga.LibraryFileStatus
import com.example.manga.LibrarySeriesGroup
import com.example.manga.MangaLibraryUiState
import com.example.manga.QuickConverterUiState
import com.example.manga.ReFixUiState
import com.example.manga.SeriesEditUiState
import com.example.manga.formatBytes
import com.example.ui.LibraryDirectoryDialogState
import com.example.ui.theme.SeriesYellowBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.io.File

private object CoverBitmapCache {
    private val cache = LruCache<String, ImageBitmap>(72)

    fun get(key: String): ImageBitmap? = synchronized(cache) { cache.get(key) }

    fun put(key: String, bitmap: ImageBitmap) {
        synchronized(cache) {
            cache.put(key, bitmap)
        }
    }

    fun decodeSampled(file: File, targetSizePx: Int): ImageBitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) return null

            var sampleSize = 1
            while ((width / sampleSize) > targetSizePx * 2 && (height / sampleSize) > targetSizePx * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize.coerceAtLeast(1)
            }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)?.asImageBitmap()
        } catch (_: Throwable) {
            null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MangaLibraryScreen(
    state: MangaLibraryUiState,
    isGridView: Boolean,
    onToggleViewMode: (Boolean) -> Unit,
    quickConverterState: QuickConverterUiState,
    seriesEditState: SeriesEditUiState,
    cbzReformatState: CbzReformatUiState,
    reFixState: ReFixUiState = ReFixUiState(),
    directoryDialogState: LibraryDirectoryDialogState? = null,
    isBackEnabled: Boolean = true,
    onClose: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleSeriesExpanded: (String) -> Unit = {},
    onUpdateListScrollPosition: (Int, Int) -> Unit = { _, _ -> },
    onUpdateGridScrollPosition: (Int, Int) -> Unit = { _, _ -> },
    onSelectGridSeries: (String?) -> Unit = {},
    onSelectDirectory: (String) -> Unit = {},
    onAddDirectoryClick: () -> Unit = {},
    onEditDirectoryClick: (LibraryDirectoryEntry) -> Unit = {},
    onRemoveDirectoryClick: (LibraryDirectoryEntry) -> Unit = {},
    onUpdateAddDirectoryName: (String) -> Unit = {},
    onConfirmAddDirectory: () -> Unit = {},
    onUpdateEditDirectoryName: (String) -> Unit = {},
    onToggleEditDirectoryLocked: (Boolean) -> Unit = {},
    onPickEditDirectoryFolder: (String) -> Unit = {},
    onSaveEditedDirectory: () -> Unit = {},
    onConfirmRemoveDirectory: (String) -> Unit = {},
    onDismissDirectoryDialog: () -> Unit = {},
    onChooseFolder: () -> Unit,
    onRefresh: () -> Unit,
    onImportZipClick: () -> Unit,
    onQuickConverterClick: () -> Unit,
    onCbzReformatClick: () -> Unit,
    onReFixClick: () -> Unit = {},
    onExcluderViewerClick: () -> Unit = {},
    onCompareAndDeleteClick: () -> Unit = {},
    onDuplicateScannerClick: () -> Unit = {},
    onQuickMoveFailedClick: () -> Unit = {},
    onToggleSelectionMode: () -> Unit = {},
    onExitSelectionMode: () -> Unit = {},
    onToggleChapterSelection: (CbzChapterItem) -> Unit = {},
    onToggleSelectAllCbz: () -> Unit = {},
    onMoveSelectedClick: () -> Unit = {},
    onCasSelectedClick: () -> Unit = {},
    onEnhanceSelectedClick: () -> Unit = {},
    compareAndDeleteActiveInBackground: Boolean = false,
    onReopenCompareAndDelete: () -> Unit = {},
    quickMoveFailedActiveInBackground: Boolean = false,
    onReopenQuickMoveFailed: () -> Unit = {},
    enhancerActiveInBackground: Boolean = false,
    enhancerStatusText: String = "",
    enhancerAwaitingApprovalCount: Int = 0,
    onOpenEnhancementCenter: () -> Unit = {},
    onReopenSeriesEdit: () -> Unit,
    onEditSeries: (LibrarySeriesGroup) -> Unit,
    onOpenChapter: (CbzChapterItem, List<CbzChapterItem>) -> Unit,
    onEditChapterInfo: (CbzChapterItem) -> Unit,
) {
    BackHandler(enabled = isBackEnabled) {
        if (state.isSelectionMode) {
            onExitSelectionMode()
        } else {
            onClose()
        }
    }

    var overflowMenuExpanded by remember { mutableStateOf(false) }
    var directoryDropdownExpanded by remember { mutableStateOf(false) }
    val selectedDirectory = remember(state.directories, state.selectedDirectoryId) {
        state.directories.firstOrNull { it.id == state.selectedDirectoryId }
            ?: state.directories.firstOrNull()
    }
    val selectedNeedsReconnection = selectedDirectory != null &&
        selectedDirectory.id in state.reconnectionNeededDirectoryIds

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = state.listScrollIndex,
        initialFirstVisibleItemScrollOffset = state.listScrollOffset,
    )
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = state.gridScrollIndex,
        initialFirstVisibleItemScrollOffset = state.gridScrollOffset,
    )

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                onUpdateListScrollPosition(index, offset)
            }
    }

    LaunchedEffect(gridState) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                onUpdateGridScrollPosition(index, offset)
            }
    }
    val filteredGroups = remember(state.seriesGroups, state.searchQuery) {
        val q = state.searchQuery.trim()
        if (q.isEmpty()) {
            state.seriesGroups
        } else {
            state.seriesGroups.mapNotNull { group ->
                if (group.displayTitle.contains(q, ignoreCase = true)) {
                    group
                } else {
                    val matchingChapters = group.chapters.filter { ch ->
                        ch.displayTitle.contains(q, ignoreCase = true) ||
                            ch.fileName.contains(q, ignoreCase = true) ||
                            ch.comicInfo?.tags?.contains(q, ignoreCase = true) == true
                    }
                    if (matchingChapters.isEmpty()) null else group.copy(chapters = matchingChapters)
                }
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .testTag("manga_library_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header toolbar
            val isDestinationDirectory = selectedDirectory?.defaultKind == DefaultDirectoryKind.DESTINATION
            val isExcluderDirectory = selectedDirectory?.defaultKind == DefaultDirectoryKind.EXCLUDER_MANGA
            val quickMoveEnabled = state.hasValidPermission && !isExcluderDirectory
            val selectedCbzCount = state.selectedChapterKeys.size

            if (state.isSelectionMode) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("library_selection_toolbar"),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = onExitSelectionMode,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("library_selection_cancel_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.library_multiselect_cancel),
                                )
                            }
                            Text(
                                text = stringResource(R.string.library_multiselect_count, selectedCbzCount),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 4.dp),
                            )
                            TextButton(
                                onClick = onToggleSelectAllCbz,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("library_selection_select_all_button"),
                            ) {
                                Text(
                                    text = stringResource(R.string.library_multiselect_select_all),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TextButton(
                                onClick = onMoveSelectedClick,
                                enabled = selectedCbzCount > 0,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("library_selection_move_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DriveFileMove,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.library_multiselect_move), maxLines = 1)
                            }
                            TextButton(
                                onClick = onCasSelectedClick,
                                enabled = selectedCbzCount > 0,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("library_selection_cas_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CreateNewFolder,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.library_multiselect_cas), maxLines = 1)
                            }
                            TextButton(
                                onClick = onEnhanceSelectedClick,
                                enabled = selectedCbzCount > 0,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("library_selection_enhance_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = if (selectedCbzCount > 0) {
                                        com.example.ui.theme.EnhancerPurpleLight
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    },
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.library_multiselect_enhance),
                                    maxLines = 1,
                                    color = if (selectedCbzCount > 0) {
                                        com.example.ui.theme.EnhancerPurpleLight
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    },
                                )
                            }
                        }
                        Text(
                            text = "เลือกได้เฉพาะไฟล์ CBZ เท่านั้น",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                            modifier = Modifier.padding(start = 16.dp, bottom = 6.dp),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }

                    Text(
                        text = stringResource(R.string.library_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                    )

                    IconButton(
                        onClick = { onToggleViewMode(!isGridView) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_view_toggle_button"),
                    ) {
                        Icon(
                            imageVector = if (isGridView) {
                                Icons.Rounded.ViewAgenda
                            } else {
                                Icons.Rounded.GridView
                            },
                            contentDescription = stringResource(
                                if (isGridView) {
                                    R.string.library_view_list
                                } else {
                                    R.string.library_view_grid
                                },
                            ),
                        )
                    }

                    IconButton(
                        onClick = onRefresh,
                        enabled = !state.isScanning,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.library_refresh),
                        )
                    }

                    // Multi-select icon placed strictly between Refresh and MoreVert
                    IconButton(
                        onClick = onToggleSelectionMode,
                        enabled = state.hasValidPermission && !state.isScanning,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_multiselect_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Checklist,
                            contentDescription = stringResource(R.string.library_multiselect_cd),
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { overflowMenuExpanded = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("library_overflow_menu_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.cd_library_more_actions),
                            )
                        }

                        DropdownMenu(
                            expanded = overflowMenuExpanded,
                            onDismissRequest = { overflowMenuExpanded = false },
                            modifier = Modifier.testTag("library_overflow_menu"),
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.cbz_reformat_button),
                                        color = if (state.isConverterPathReady) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                        },
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.CleaningServices,
                                        contentDescription = null,
                                        tint = if (state.isConverterPathReady) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                        },
                                    )
                                },
                                enabled = state.isConverterPathReady,
                                onClick = {
                                    overflowMenuExpanded = false
                                    onCbzReformatClick()
                                },
                                modifier = Modifier.testTag("library_overflow_reformatted"),
                            )
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(stringResource(R.string.quick_converter_button))
                                        if (!state.isExcluderReady) {
                                            Text(
                                                text = stringResource(R.string.excluder_manga_required_notice),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesomeMotion,
                                        contentDescription = null,
                                    )
                                },
                                enabled = state.isExcluderReady && state.isConverterPathReady,
                                onClick = {
                                    overflowMenuExpanded = false
                                    onQuickConverterClick()
                                },
                                modifier = Modifier.testTag("library_overflow_quick_converter"),
                            )
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(stringResource(R.string.refix_button))
                                        if (!state.isExcluderReady) {
                                            Text(
                                                text = stringResource(R.string.excluder_manga_required_notice),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoFixHigh,
                                        contentDescription = null,
                                    )
                                },
                                enabled = state.isExcluderReady && state.isConverterPathReady,
                                onClick = {
                                    overflowMenuExpanded = false
                                    onReFixClick()
                                },
                                modifier = Modifier.testTag("library_overflow_refix"),
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.excluder_viewer_menu_item))
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Visibility,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    overflowMenuExpanded = false
                                    onExcluderViewerClick()
                                },
                                modifier = Modifier.testTag("library_overflow_excluder_viewer"),
                            )
                            // Compare & Delete & Duplicate Scanner: HIDDEN entirely outside CBZ Converter Path (DESTINATION)
                            if (isDestinationDirectory) {
                                DropdownMenuItem(
                                    text = {
                                        Text(stringResource(R.string.compare_delete_menu_item))
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.CompareArrows,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        onCompareAndDeleteClick()
                                    },
                                    modifier = Modifier.testTag("library_overflow_compare_delete"),
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(stringResource(R.string.dup_scanner_button))
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.FindInPage,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        onDuplicateScannerClick()
                                    },
                                    modifier = Modifier.testTag("library_overflow_duplicate_scanner"),
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(stringResource(R.string.quick_move_failed_menu_item))
                                        if (isExcluderDirectory) {
                                            Text(
                                                text = stringResource(R.string.quick_move_failed_disabled_excluder),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        } else if (!state.hasValidPermission) {
                                            Text(
                                                text = stringResource(R.string.quick_move_failed_disabled_inaccessible),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.MoveDown,
                                        contentDescription = null,
                                    )
                                },
                                enabled = quickMoveEnabled,
                                onClick = {
                                    overflowMenuExpanded = false
                                    onQuickMoveFailedClick()
                                },
                                modifier = Modifier.testTag("library_overflow_quick_move_failed"),
                            )
                        }
                    }
                }
            }

            if (quickConverterState.isJobActiveInBackground) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onQuickConverterClick)
                        .testTag("library_quick_converter_active_banner"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.quick_converter_progress,
                                quickConverterState.processedCount,
                                quickConverterState.totalSelectedCount,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        val total = quickConverterState.totalSelectedCount.coerceAtLeast(1)
                        LinearProgressIndicator(
                            progress = {
                                (quickConverterState.processedCount.toFloat() / total.toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (cbzReformatState.isJobActiveInBackground) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onCbzReformatClick)
                        .testTag("library_cbz_reformat_active_banner"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.cbz_reformat_progress,
                                cbzReformatState.processedCount,
                                cbzReformatState.totalSelectedCount,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        val total = cbzReformatState.totalSelectedCount.coerceAtLeast(1)
                        LinearProgressIndicator(
                            progress = {
                                (cbzReformatState.processedCount.toFloat() / total.toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (seriesEditState.isJobActiveInBackground) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onReopenSeriesEdit)
                        .testTag("library_series_edit_active_banner"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.series_edit_progress,
                                seriesEditState.processedCount,
                                seriesEditState.totalCount,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        val total = seriesEditState.totalCount.coerceAtLeast(1)
                        LinearProgressIndicator(
                            progress = {
                                (seriesEditState.processedCount.toFloat() / total.toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (reFixState.isJobActiveInBackground) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onReFixClick)
                        .testTag("library_refix_active_banner"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.refix_progress,
                                reFixState.processedFoldersCount,
                                reFixState.totalFoldersToProcess,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        val total = reFixState.totalFoldersToProcess.coerceAtLeast(1)
                        LinearProgressIndicator(
                            progress = {
                                (reFixState.processedFoldersCount.toFloat() / total.toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (compareAndDeleteActiveInBackground) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onReopenCompareAndDelete)
                        .testTag("library_compare_active_banner"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Compare & Delete running in background — tap to view",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            if (quickMoveFailedActiveInBackground) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onReopenQuickMoveFailed)
                        .testTag("library_quick_move_active_banner"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Quick Move Failed File running in background — tap to view",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        LinearProgressIndicator(
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (enhancerActiveInBackground || enhancerAwaitingApprovalCount > 0) {
                Surface(
                    color = com.example.ui.theme.EnhancerPurpleContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenEnhancementCenter)
                        .testTag("library_enhancer_active_banner"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val label = when {
                            enhancerActiveInBackground -> enhancerStatusText.ifBlank { "Enhancing CBZ in background…" }
                            else -> "$enhancerAwaitingApprovalCount enhanced CBZ ready — tap to preview & approve"
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = com.example.ui.theme.EnhancerPurpleLight,
                        )
                        if (enhancerActiveInBackground) {
                            LinearProgressIndicator(
                                color = com.example.ui.theme.EnhancerPurple,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            if (state.isScanning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            }

            // Directory Selector Dropdown (+ Add / Edit / - Remove) + Search & Counts
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable(enabled = state.directories.isNotEmpty()) {
                                    directoryDropdownExpanded = !directoryDropdownExpanded
                                }
                                .testTag("library_directory_dropdown"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = stringResource(R.string.library_dir_selector_label),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = selectedDirectory?.displayName
                                        ?: stringResource(R.string.library_dir_none_selected),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (selectedDirectory?.effectiveLocked == true) {
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = stringResource(R.string.library_dir_locked_badge),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                Icon(
                                    imageVector = if (directoryDropdownExpanded) {
                                        Icons.Rounded.ExpandLess
                                    } else {
                                        Icons.Rounded.ExpandMore
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = directoryDropdownExpanded,
                            onDismissRequest = { directoryDropdownExpanded = false },
                        ) {
                            state.directories.forEach { entry ->
                                val isSelected = entry.id == selectedDirectory?.id
                                val needsReconnect = entry.id in state.reconnectionNeededDirectoryIds
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = entry.displayName,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (entry.effectiveLocked) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Icon(
                                                    imageVector = Icons.Rounded.Lock,
                                                    contentDescription = stringResource(
                                                        if (entry.isSystemProtected) {
                                                            R.string.library_dir_system_protected_badge
                                                        } else {
                                                            R.string.library_dir_locked_badge
                                                        },
                                                    ),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                            }
                                            if (needsReconnect) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = stringResource(R.string.library_directory_reconnect_badge),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            }
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (needsReconnect) {
                                                Icons.Rounded.WarningAmber
                                            } else {
                                                Icons.Rounded.FolderOpen
                                            },
                                            contentDescription = null,
                                            tint = when {
                                                needsReconnect -> MaterialTheme.colorScheme.error
                                                isSelected -> MaterialTheme.colorScheme.primary
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    },
                                    onClick = {
                                        directoryDropdownExpanded = false
                                        onSelectDirectory(entry.id)
                                    },
                                    modifier = Modifier.testTag("library_directory_option_${entry.id}"),
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onAddDirectoryClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_directory_add_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.library_dir_add),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }

                    IconButton(
                        onClick = {
                            selectedDirectory?.let(onEditDirectoryClick)
                        },
                        enabled = selectedDirectory != null,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_directory_edit_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.library_dir_edit),
                        )
                    }

                    val canRemoveSelected = selectedDirectory != null && !selectedDirectory.effectiveLocked
                    IconButton(
                        onClick = {
                            selectedDirectory?.let(onRemoveDirectoryClick)
                        },
                        enabled = canRemoveSelected,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_directory_remove_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = stringResource(R.string.library_dir_remove),
                            tint = if (canRemoveSelected) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            },
                        )
                    }
                }

                if (state.hasValidPermission) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                    ) {
                        val totalChapters = state.seriesGroups.sumOf { it.chapters.size }
                        Text(
                            text = stringResource(
                                R.string.library_counts,
                                state.seriesGroups.size,
                                totalChapters,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    if (state.seriesGroups.isNotEmpty()) {
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = onSearchQueryChange,
                            placeholder = { Text(stringResource(R.string.library_search_hint)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null)
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("library_search_input"),
                        )
                    }
                }
                if (selectedNeedsReconnection && state.hasValidPermission && selectedDirectory != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("library_directory_reconnect_card"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(
                                        R.string.library_directory_reconnect_title,
                                        selectedDirectory.displayName,
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    text = stringResource(R.string.library_directory_reconnect_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = onChooseFolder,
                                modifier = Modifier.testTag("library_reconnect_folder_button"),
                            ) {
                                Text(stringResource(R.string.library_directory_reconnect_action))
                            }
                        }
                    }
                }
            }

            when {
                state.directories.isEmpty() && !state.isScanning -> {
                    LibraryEmptyStateCard(
                        icon = Icons.Rounded.FolderOpen,
                        title = stringResource(R.string.library_dir_none_selected),
                        subtitle = stringResource(R.string.library_no_folder_desc),
                        primaryButtonText = stringResource(R.string.library_dir_add),
                        onPrimaryClick = onAddDirectoryClick,
                        secondaryButtonText = stringResource(R.string.library_import_zip_full),
                        onSecondaryClick = onImportZipClick,
                        modifier = Modifier.weight(1f),
                    )
                }

                !state.hasValidPermission && !state.isScanning -> {
                    val reconnectTitle = if (selectedNeedsReconnection && selectedDirectory != null) {
                        stringResource(
                            R.string.library_directory_reconnect_title,
                            selectedDirectory.displayName,
                        )
                    } else {
                        state.directoryErrorMessage ?: stringResource(R.string.library_no_folder_title)
                    }
                    val reconnectDesc = if (selectedNeedsReconnection) {
                        stringResource(R.string.library_directory_reconnect_desc)
                    } else {
                        stringResource(R.string.library_no_folder_desc)
                    }
                    val reconnectBtn = if (selectedNeedsReconnection) {
                        stringResource(R.string.library_directory_reconnect_action)
                    } else {
                        stringResource(R.string.settings_manga_folder_choose)
                    }
                    LibraryEmptyStateCard(
                        icon = if (selectedNeedsReconnection) {
                            Icons.Rounded.WarningAmber
                        } else {
                            Icons.Rounded.FolderOpen
                        },
                        title = reconnectTitle,
                        subtitle = reconnectDesc,
                        primaryButtonText = reconnectBtn,
                        onPrimaryClick = onChooseFolder,
                        secondaryButtonText = stringResource(R.string.library_import_zip_full),
                        onSecondaryClick = onImportZipClick,
                        modifier = Modifier.weight(1f),
                    )
                }

                filteredGroups.isEmpty() && !state.isScanning -> {
                    LibraryEmptyStateCard(
                        icon = Icons.Rounded.LibraryBooks,
                        title = if (state.searchQuery.isNotBlank()) {
                            stringResource(R.string.library_search_empty)
                        } else {
                            stringResource(R.string.library_empty_title)
                        },
                        subtitle = if (state.searchQuery.isNotBlank()) {
                            ""
                        } else {
                            stringResource(R.string.library_empty_desc)
                        },
                        primaryButtonText = stringResource(R.string.library_import_zip_full),
                        onPrimaryClick = onImportZipClick,
                        secondaryButtonText = stringResource(R.string.library_refresh),
                        onSecondaryClick = onRefresh,
                        modifier = Modifier.weight(1f),
                    )
                }

                isGridView -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = 148.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("library_series_grid"),
                    ) {
                        gridItems(
                            items = filteredGroups,
                            key = { it.seriesFolder.ifEmpty { "__root__" } },
                        ) { group ->
                            SeriesGridCard(
                                group = group,
                                onClick = { onSelectGridSeries(group.seriesFolder) },
                            )
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("library_series_list"),
                    ) {
                        items(
                            items = filteredGroups,
                            key = { it.seriesFolder.ifEmpty { "__root__" } },
                        ) { group ->
                            val isExpanded = group.seriesFolder in state.expandedSeriesFolders
                            SeriesGroupCard(
                                group = group,
                                expanded = isExpanded,
                                progressMap = state.progressMap,
                                isSelectionMode = state.isSelectionMode,
                                selectedChapterKeys = state.selectedChapterKeys,
                                onToggleExpand = {
                                    onToggleSeriesExpanded(group.seriesFolder)
                                },
                                onEditSeries = { onEditSeries(group) },
                                onOpenChapter = { chapter ->
                                    onOpenChapter(chapter, group.chapters)
                                },
                                onToggleChapterSelection = onToggleChapterSelection,
                                onEditChapterInfo = onEditChapterInfo,
                            )
                        }
                    }
                }
            }
        }
    }

    val selectedGridGroup = remember(state.selectedGridSeriesFolder, filteredGroups, state.seriesGroups) {
        val key = state.selectedGridSeriesFolder ?: return@remember null
        filteredGroups.firstOrNull { it.seriesFolder == key }
            ?: state.seriesGroups.firstOrNull { it.seriesFolder == key }
    }
    if (selectedGridGroup != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { onSelectGridSeries(null) },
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
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverThumbnailBox(
                        coverFile = selectedGridGroup.coverFile,
                        targetSizePx = 220,
                        modifier = Modifier
                            .width(58.dp)
                            .aspectRatio(0.72f),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedGridGroup.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(
                                R.string.library_chapter_count,
                                selectedGridGroup.chapters.size,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onEditSeries(selectedGridGroup)
                        },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.library_edit_series))
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = selectedGridGroup.chapters,
                        key = { it.chapterKey },
                    ) { chapter ->
                        ChapterRowCard(
                            chapter = chapter,
                            progress = state.progressMap[chapter.chapterKey],
                            isSelectionMode = state.isSelectionMode,
                            isSelected = chapter.chapterKey in state.selectedChapterKeys,
                            onReadClick = {
                                onOpenChapter(chapter, selectedGridGroup.chapters)
                            },
                            onToggleSelect = { onToggleChapterSelection(chapter) },
                            onEditClick = { onEditChapterInfo(chapter) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

}

@Composable
fun LibraryDirectoryDialogs(
    directoryDialogState: LibraryDirectoryDialogState?,
    onUpdateAddDirectoryName: (String) -> Unit,
    onConfirmAddDirectory: () -> Unit,
    onUpdateEditDirectoryName: (String) -> Unit,
    onToggleEditDirectoryLocked: (Boolean) -> Unit,
    onPickEditDirectoryFolder: (String) -> Unit,
    onSaveEditedDirectory: () -> Unit,
    onConfirmRemoveDirectory: (String) -> Unit,
    onDismissDirectoryDialog: () -> Unit,
) {
    when (directoryDialogState) {
        is LibraryDirectoryDialogState.AddName -> {
            AlertDialog(
                onDismissRequest = onDismissDirectoryDialog,
                title = { Text(stringResource(R.string.library_dir_add_dialog_title)) },
                text = {
                    OutlinedTextField(
                        value = directoryDialogState.displayName,
                        onValueChange = onUpdateAddDirectoryName,
                        label = { Text(stringResource(R.string.library_dir_name_label)) },
                        placeholder = { Text(stringResource(R.string.library_dir_name_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("library_dir_add_name_input"),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = onConfirmAddDirectory,
                        enabled = directoryDialogState.displayName.isNotBlank(),
                        modifier = Modifier.testTag("library_dir_add_confirm_button"),
                    ) {
                        Text(stringResource(R.string.library_dir_save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissDirectoryDialog) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }

        is LibraryDirectoryDialogState.Edit -> {
            AlertDialog(
                onDismissRequest = onDismissDirectoryDialog,
                title = { Text(stringResource(R.string.library_dir_edit_dialog_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = directoryDialogState.displayName,
                            onValueChange = onUpdateEditDirectoryName,
                            label = { Text(stringResource(R.string.library_dir_name_label)) },
                            placeholder = { Text(stringResource(R.string.library_dir_name_hint)) },
                            readOnly = directoryDialogState.isSystemProtected,
                            enabled = !directoryDialogState.isSystemProtected,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("library_dir_edit_name_input"),
                        )

                        if (directoryDialogState.isSystemProtected) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.library_dir_system_protected_note),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.library_dir_lock_unlock_title),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = stringResource(R.string.library_dir_lock_unlock_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Switch(
                                        checked = directoryDialogState.isLocked,
                                        onCheckedChange = onToggleEditDirectoryLocked,
                                        modifier = Modifier.testTag("library_dir_lock_switch"),
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { onPickEditDirectoryFolder(directoryDialogState.entryId) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("library_dir_edit_location_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.library_dir_change_location))
                        }
                        if (directoryDialogState.hasChangedLocation) {
                            Text(
                                text = stringResource(R.string.library_dir_location_updated),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = onSaveEditedDirectory,
                        enabled = directoryDialogState.displayName.isNotBlank(),
                        modifier = Modifier.testTag("library_dir_edit_save_button"),
                    ) {
                        Text(stringResource(R.string.library_dir_save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissDirectoryDialog) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }

        is LibraryDirectoryDialogState.RemoveConfirm -> {
            AlertDialog(
                onDismissRequest = onDismissDirectoryDialog,
                title = { Text(stringResource(R.string.library_dir_remove_confirm_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.library_dir_remove_confirm_msg,
                            directoryDialogState.entry.displayName,
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { onConfirmRemoveDirectory(directoryDialogState.entry.id) },
                        modifier = Modifier.testTag("library_dir_remove_confirm_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.library_dir_remove_action),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissDirectoryDialog) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }

        null -> Unit
    }
}

@Composable
private fun SeriesGridCard(
    group: LibrarySeriesGroup,
    onClick: () -> Unit,
) {
    val cardBorder = if (group.hasNumberedChapters) {
        BorderStroke(2.dp, SeriesYellowBorder)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = cardBorder,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("library_grid_card_${group.displayTitle}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            CoverThumbnailBox(
                coverFile = group.coverFile,
                targetSizePx = 380,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = group.displayTitle,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.library_chapter_count, group.chapters.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SeriesGroupCard(
    group: LibrarySeriesGroup,
    expanded: Boolean,
    progressMap: Map<String, ReadingProgressEntity>,
    isSelectionMode: Boolean = false,
    selectedChapterKeys: Set<String> = emptySet(),
    onToggleExpand: () -> Unit,
    onEditSeries: () -> Unit,
    onOpenChapter: (CbzChapterItem) -> Unit,
    onToggleChapterSelection: (CbzChapterItem) -> Unit = {},
    onEditChapterInfo: (CbzChapterItem) -> Unit,
) {
    val firstMeta = group.chapters.firstNotNullOfOrNull { it.comicInfo }
    val cardBorder = if (group.hasNumberedChapters) {
        BorderStroke(2.dp, SeriesYellowBorder)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = cardBorder,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("library_series_card_${group.displayTitle}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Series header with cover
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleExpand() }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverThumbnailBox(
                    coverFile = group.coverFile,
                    modifier = Modifier
                        .width(68.dp)
                        .aspectRatio(0.72f),
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.library_chapter_count, group.chapters.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    val extraInfo = listOfNotNull(
                        firstMeta?.genre?.takeIf { it.isNotBlank() },
                        firstMeta?.tags?.takeIf { it.isNotBlank() },
                    ).joinToString(" • ")
                    if (extraInfo.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = extraInfo,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = onEditSeries,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_edit_series_${group.displayTitle}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.library_edit_series),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    Spacer(modifier = Modifier.height(2.dp))

                    group.chapters.forEach { chapter ->
                        ChapterRowCard(
                            chapter = chapter,
                            progress = progressMap[chapter.chapterKey],
                            isSelectionMode = isSelectionMode,
                            isSelected = chapter.chapterKey in selectedChapterKeys,
                            onReadClick = { onOpenChapter(chapter) },
                            onToggleSelect = { onToggleChapterSelection(chapter) },
                            onEditClick = { onEditChapterInfo(chapter) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChapterRowCard(
    chapter: CbzChapterItem,
    progress: ReadingProgressEntity?,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onReadClick: () -> Unit,
    onToggleSelect: () -> Unit = {},
    onEditClick: () -> Unit,
) {
    val isSelectableCbz = isSelectionMode && chapter.isCbz
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        border = if (isSelected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isSelectionMode || chapter.isCbz) {
                if (isSelectionMode) {
                    if (chapter.isCbz) onToggleSelect()
                } else {
                    onReadClick()
                }
            }
            .testTag("library_chapter_${chapter.fileName}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelectableCbz) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("library_chapter_checkbox_${chapter.fileName}"),
                )
            }
            CoverThumbnailBox(
                coverFile = chapter.coverCacheFile,
                modifier = Modifier
                    .width(42.dp)
                    .aspectRatio(0.72f),
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = chapter.displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (chapter.isCbz) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f)
                        },
                    ) {
                        Text(
                            text = chapter.fileType.extension.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (chapter.isCbz) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    val (statusText, statusColor) = when (chapter.fileStatus) {
                        LibraryFileStatus.READY_TO_READ ->
                            stringResource(R.string.library_status_ready_to_read) to MaterialTheme.colorScheme.secondary
                        LibraryFileStatus.VALID_CBZ ->
                            stringResource(R.string.library_status_valid_cbz) to MaterialTheme.colorScheme.secondary
                        LibraryFileStatus.AWAITING_CONVERSION ->
                            stringResource(R.string.library_status_awaiting_conversion) to MaterialTheme.colorScheme.tertiary
                        LibraryFileStatus.NEEDS_VALIDATION ->
                            stringResource(R.string.library_status_needs_validation) to SeriesYellowBorder
                        LibraryFileStatus.FAILED ->
                            stringResource(R.string.library_status_failed) to MaterialTheme.colorScheme.error
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = statusColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f)),
                    ) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                val metaDetails = buildString {
                    if (chapter.pageCount > 0) {
                        append(stringResource(R.string.library_pages_count, chapter.pageCount))
                    }
                    if (chapter.sizeBytes > 0L) {
                        if (isNotEmpty()) append(" • ")
                        append(formatBytes(chapter.sizeBytes))
                    }
                }
                if (metaDetails.isNotBlank()) {
                    Text(
                        text = metaDetails,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (progress != null && progress.totalPages > 0) {
                    val lastPage = progress.lastPageIndex + 1
                    val progressLabel = if (lastPage >= progress.totalPages) {
                        stringResource(R.string.library_progress_finished)
                    } else {
                        stringResource(
                            R.string.library_progress_page,
                            lastPage,
                            progress.totalPages,
                        )
                    }
                    Text(
                        text = progressLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }

            if (chapter.isCbz) {
                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("library_edit_${chapter.fileName}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.library_edit_info),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun CoverThumbnailBox(
    coverFile: File?,
    modifier: Modifier = Modifier,
    targetSizePx: Int = 320,
) {
    val cacheKey = remember(coverFile?.absolutePath, coverFile?.lastModified(), targetSizePx) {
        if (coverFile == null) "" else "${coverFile.absolutePath}:${coverFile.lastModified()}:$targetSizePx"
    }
    val cachedImmediately = remember(cacheKey) {
        if (cacheKey.isEmpty()) null else CoverBitmapCache.get(cacheKey)
    }

    val coverBitmap by produceState<ImageBitmap?>(
        initialValue = cachedImmediately,
        key1 = cacheKey,
    ) {
        if (cacheKey.isEmpty() || coverFile == null) {
            value = null
            return@produceState
        }
        val hit = CoverBitmapCache.get(cacheKey)
        if (hit != null) {
            value = hit
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            if (!coverFile.exists()) {
                null
            } else {
                CoverBitmapCache.decodeSampled(coverFile, targetSizePx)?.also { decoded ->
                    CoverBitmapCache.put(cacheKey, decoded)
                }
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        if (coverBitmap != null) {
            Image(
                bitmap = coverBitmap!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp)),
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun LibraryEmptyStateCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    primaryButtonText: String,
    onPrimaryClick: () -> Unit,
    secondaryButtonText: String,
    onSecondaryClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(52.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onPrimaryClick,
                modifier = Modifier.height(48.dp),
            ) {
                Text(primaryButtonText)
            }
            OutlinedButton(
                onClick = onSecondaryClick,
                modifier = Modifier.height(48.dp),
            ) {
                Text(secondaryButtonText)
            }
        }
    }
}
