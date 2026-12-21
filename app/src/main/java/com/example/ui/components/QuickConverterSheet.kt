package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.manga.ConverterSourceKind
import com.example.manga.DeleteConfirmStage
import com.example.manga.LibraryDirectoryEntry
import com.example.manga.QuickConverterPreviewItem
import com.example.manga.QuickConverterStage
import com.example.manga.QuickConverterUiState
import com.example.manga.formatBytes
import com.example.ui.theme.SeriesYellowBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun QuickConverterDialog(
    state: QuickConverterUiState,
    onDismiss: () -> Unit,
    onAddSourceFolder: () -> Unit,
    onEditSourceFolder: (LibraryDirectoryEntry) -> Unit,
    onRemoveSourceFolder: (LibraryDirectoryEntry) -> Unit,
    onToggleSourceFolderSelect: (String) -> Unit,
    onAddFolderToQueue: (String) -> Unit,
    onAddSelectedFoldersToQueue: () -> Unit,
    onRemoveFolderFromQueue: (String) -> Unit,
    onMoveQueuedFolder: (String, Int) -> Unit,
    onScanQueue: () -> Unit,
    onBackToQueue: () -> Unit,
    onToggleItem: (String) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onToggleDeleteAfterConverted: (Boolean) -> Unit,
    onRequestApproveDelete: () -> Unit,
    onAdvanceDeleteConfirm: () -> Unit,
    onCancelDeleteConfirm: () -> Unit,
    onStartConvert: () -> Unit,
    onCancelConvert: () -> Unit,
    onCancelScan: () -> Unit = onBackToQueue,
) {
    BackHandler {
        if (state.stage == QuickConverterStage.PREVIEW) {
            onBackToQueue()
        } else {
            onDismiss()
        }
    }

    when (state.deleteConfirmStage) {
        DeleteConfirmStage.STAGE_1 -> {
            AlertDialog(
                onDismissRequest = onCancelDeleteConfirm,
                title = { Text(stringResource(R.string.qc_delete_stage1_title)) },
                text = { Text(stringResource(R.string.qc_delete_stage1_msg)) },
                confirmButton = {
                    TextButton(
                        onClick = onAdvanceDeleteConfirm,
                        modifier = Modifier.testTag("qc_delete_confirm_stage1"),
                    ) {
                        Text(stringResource(R.string.qc_delete_proceed_button))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onCancelDeleteConfirm) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }

        DeleteConfirmStage.STAGE_2 -> {
            AlertDialog(
                onDismissRequest = onCancelDeleteConfirm,
                title = { Text(stringResource(R.string.qc_delete_stage2_title)) },
                text = { Text(stringResource(R.string.qc_delete_stage2_msg)) },
                confirmButton = {
                    TextButton(
                        onClick = onAdvanceDeleteConfirm,
                        modifier = Modifier.testTag("qc_delete_confirm_stage2"),
                    ) {
                        Text(stringResource(R.string.qc_delete_proceed_button))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onCancelDeleteConfirm) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }

        DeleteConfirmStage.STAGE_3 -> {
            AlertDialog(
                onDismissRequest = onCancelDeleteConfirm,
                title = { Text(stringResource(R.string.qc_delete_stage3_title)) },
                text = { Text(stringResource(R.string.qc_delete_stage3_msg)) },
                confirmButton = {
                    Button(
                        onClick = onAdvanceDeleteConfirm,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier.testTag("qc_delete_confirm_stage3"),
                    ) {
                        Text(stringResource(R.string.qc_delete_final_approve_button))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onCancelDeleteConfirm) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }

        DeleteConfirmStage.NONE -> Unit
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Main).changes.forEach { it.consume() }
                    }
                }
            }
            .testTag("quick_converter_dialog"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding(),
        ) {
            // Header toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.quick_converter_title),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("quick_converter_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            when (state.stage) {
                QuickConverterStage.QUEUE_SETUP -> {
                    QuickConverterQueueSetupContent(
                        state = state,
                        onAddSourceFolder = onAddSourceFolder,
                        onEditSourceFolder = onEditSourceFolder,
                        onRemoveSourceFolder = onRemoveSourceFolder,
                        onToggleSourceFolderSelect = onToggleSourceFolderSelect,
                        onAddFolderToQueue = onAddFolderToQueue,
                        onAddSelectedFoldersToQueue = onAddSelectedFoldersToQueue,
                        onRemoveFolderFromQueue = onRemoveFolderFromQueue,
                        onMoveQueuedFolder = onMoveQueuedFolder,
                        onScanQueue = onScanQueue,
                        modifier = Modifier.weight(1f),
                    )
                }

                QuickConverterStage.SCANNING_SOURCE -> {
                    QuickConverterScanningContent(
                        sourceFolderDisplay = state.currentScanningFolderName,
                        visitedCount = state.scanVisitedCount,
                        currentFile = state.currentFileLabel,
                        onRunInBackground = onDismiss,
                        onCancelScan = onCancelScan,
                        modifier = Modifier.weight(1f),
                    )
                }

                QuickConverterStage.PREVIEW -> {
                    QuickConverterPreviewContent(
                        state = state,
                        onBackToQueue = onBackToQueue,
                        onToggleItem = onToggleItem,
                        onSelectAll = onSelectAll,
                        onToggleDeleteAfterConverted = onToggleDeleteAfterConverted,
                        onRequestApproveDelete = onRequestApproveDelete,
                        onStartConvert = onStartConvert,
                        modifier = Modifier.weight(1f),
                    )
                }

                QuickConverterStage.CONVERTING -> {
                    QuickConverterProgressContent(
                        state = state,
                        onCancelConvert = onCancelConvert,
                        onMinimize = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                }

                QuickConverterStage.REPORT -> {
                    QuickConverterReportContent(
                        state = state,
                        onBackToQueue = onBackToQueue,
                        onDone = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickConverterQueueSetupContent(
    state: QuickConverterUiState,
    onAddSourceFolder: () -> Unit,
    onEditSourceFolder: (LibraryDirectoryEntry) -> Unit,
    onRemoveSourceFolder: (LibraryDirectoryEntry) -> Unit,
    onToggleSourceFolderSelect: (String) -> Unit,
    onAddFolderToQueue: (String) -> Unit,
    onAddSelectedFoldersToQueue: () -> Unit,
    onRemoveFolderFromQueue: (String) -> Unit,
    onMoveQueuedFolder: (String, Int) -> Unit,
    onScanQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var draggingFolderId by remember { mutableStateOf<String?>(null) }
    var dragWindowPos by remember { mutableStateOf(Offset.Zero) }
    var queueDropBounds by remember { mutableStateOf<Rect?>(null) }
    val cardBoundsById = remember { mutableStateMapOf<String, Rect>() }
    val isDragHoveringQueue = draggingFolderId != null &&
        queueDropBounds?.contains(dragWindowPos) == true

    Column(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("qc_queue_setup_list"),
        ) {
            // Fixed Destination Banner
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    R.string.quick_converter_output_label,
                                    state.outputFolderDisplay.ifBlank {
                                        stringResource(R.string.settings_manga_folder_none)
                                    },
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.settings_converter_output_folder),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = stringResource(R.string.library_dir_system_protected_badge),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Registered Source Folders Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                R.string.qc_source_folders_section,
                                state.registeredSourceFolders.size,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = stringResource(R.string.qc_source_folders_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = onAddSourceFolder,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("qc_add_source_folder_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.library_dir_add))
                    }
                }
            }

            if (state.selectedSourceFolderIds.isNotEmpty()) {
                item {
                    OutlinedButton(
                        onClick = onAddSelectedFoldersToQueue,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("qc_add_selected_to_queue_button"),
                    ) {
                        Icon(Icons.Rounded.PlaylistAdd, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("${stringResource(R.string.qc_add_to_queue)} (${state.selectedSourceFolderIds.size})")
                    }
                }
            }

            if (state.registeredSourceFolders.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = stringResource(R.string.library_dir_none_selected),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.qc_source_folders_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(state.registeredSourceFolders, key = { "src_${it.id}" }) { entry ->
                    val isChecked = entry.id in state.selectedSourceFolderIds
                    val isInQueue = state.queuedSourceFolders.any { it.id == entry.id }
                    val isDraggingThis = draggingFolderId == entry.id

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isDraggingThis) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            width = if (isDraggingThis) 2.dp else 1.dp,
                            color = if (isDraggingThis) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coords ->
                                cardBoundsById[entry.id] = coords.boundsInWindow()
                            }
                            .pointerInput(entry.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { localOffset ->
                                        draggingFolderId = entry.id
                                        val bounds = cardBoundsById[entry.id]
                                        dragWindowPos = if (bounds != null) {
                                            Offset(
                                                bounds.left + localOffset.x,
                                                bounds.top + localOffset.y,
                                            )
                                        } else {
                                            localOffset
                                        }
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragWindowPos = Offset(
                                            dragWindowPos.x + dragAmount.x,
                                            dragWindowPos.y + dragAmount.y,
                                        )
                                    },
                                    onDragEnd = {
                                        val droppedId = draggingFolderId
                                        val overQueue = queueDropBounds?.contains(dragWindowPos) == true
                                        draggingFolderId = null
                                        if (droppedId != null && overQueue) {
                                            onAddFolderToQueue(droppedId)
                                        }
                                    },
                                    onDragCancel = {
                                        draggingFolderId = null
                                    },
                                )
                            }
                            .testTag("qc_source_folder_card_${entry.id}"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { onToggleSourceFolderSelect(entry.id) },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            )
                            Icon(
                                imageVector = Icons.Rounded.DragIndicator,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = entry.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (entry.effectiveLocked) {
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.Rounded.Lock,
                                            contentDescription = stringResource(R.string.library_dir_locked_badge),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = { onEditSourceFolder(entry) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("qc_edit_source_${entry.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = stringResource(R.string.library_dir_edit),
                                )
                            }
                            IconButton(
                                onClick = { onRemoveSourceFolder(entry) },
                                enabled = !entry.effectiveLocked,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("qc_remove_source_${entry.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Remove,
                                    contentDescription = stringResource(R.string.library_dir_remove),
                                    tint = if (!entry.effectiveLocked) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    },
                                )
                            }
                            IconButton(
                                onClick = { onAddFolderToQueue(entry.id) },
                                enabled = !isInQueue,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("qc_enqueue_source_${entry.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlaylistAdd,
                                    contentDescription = stringResource(R.string.qc_add_to_queue),
                                    tint = if (!isInQueue) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Conversion Queue Drop Zone
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isDragHoveringQueue) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    border = BorderStroke(
                        width = if (isDragHoveringQueue) 2.dp else 1.dp,
                        color = if (isDragHoveringQueue) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            queueDropBounds = coords.boundsInWindow()
                        }
                        .testTag("qc_conversion_queue_drop_zone"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.qc_queue_section,
                                state.queuedSourceFolders.size,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (state.queuedSourceFolders.isEmpty()) {
                            Text(
                                text = stringResource(R.string.qc_queue_drop_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        } else {
                            state.queuedSourceFolders.forEachIndexed { idx, qEntry ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("qc_queued_item_${qEntry.id}"),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${idx + 1}. ${qEntry.displayName}",
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(
                                            onClick = { onMoveQueuedFolder(qEntry.id, -1) },
                                            enabled = idx > 0,
                                            modifier = Modifier.minimumInteractiveComponentSize(),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowUpward,
                                                contentDescription = null,
                                            )
                                        }
                                        IconButton(
                                            onClick = { onMoveQueuedFolder(qEntry.id, +1) },
                                            enabled = idx < state.queuedSourceFolders.lastIndex,
                                            modifier = Modifier.minimumInteractiveComponentSize(),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowDownward,
                                                contentDescription = null,
                                            )
                                        }
                                        IconButton(
                                            onClick = { onRemoveFolderFromQueue(qEntry.id) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("qc_dequeue_${qEntry.id}"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = stringResource(R.string.qc_remove_from_queue),
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Button(
                onClick = onScanQueue,
                enabled = state.queuedSourceFolders.isNotEmpty() && state.isConverterPathReady && state.isExcluderReady,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
                    .heightIn(min = 48.dp)
                    .testTag("qc_scan_queue_button"),
            ) {
                Text(
                    text = stringResource(R.string.qc_scan_queue_button, state.queuedSourceFolders.size),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QuickConverterScanningContent(
    sourceFolderDisplay: String,
    visitedCount: Int,
    currentFile: String,
    onRunInBackground: () -> Unit,
    onCancelScan: () -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator()
            Text(
                text = stringResource(R.string.quick_converter_scanning, visitedCount),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (sourceFolderDisplay.isNotBlank()) {
                Text(
                    text = sourceFolderDisplay,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (currentFile.isNotBlank()) {
                Text(
                    text = currentFile,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onRunInBackground,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("qc_scan_run_background_button"),
                ) {
                    Text(stringResource(R.string.bg_work_run_in_background))
                }
                TextButton(
                    onClick = onCancelScan,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("qc_scan_cancel_button"),
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickConverterPreviewContent(
    state: QuickConverterUiState,
    onBackToQueue: () -> Unit,
    onToggleItem: (String) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onToggleDeleteAfterConverted: (Boolean) -> Unit,
    onRequestApproveDelete: () -> Unit,
    onStartConvert: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            R.string.quick_converter_output_label,
                            state.outputFolderDisplay.ifBlank {
                                stringResource(R.string.settings_manga_folder_none)
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = onBackToQueue,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("qc_back_to_queue_button"),
                ) {
                    Text(stringResource(R.string.qc_rescan_queue))
                }
            }

            if (state.ignoredNonZipCount > 0) {
                Text(
                    text = stringResource(R.string.qc_ignored_files_note, state.ignoredNonZipCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (state.previewItems.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            R.string.quick_converter_preview_count,
                            state.selectedCount,
                            state.previewItems.size,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { onSelectAll(true) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("quick_converter_select_all"),
                    ) {
                        Text(stringResource(R.string.manga_select_all))
                    }
                    TextButton(
                        onClick = { onSelectAll(false) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("quick_converter_select_none"),
                    ) {
                        Text(stringResource(R.string.manga_deselect_all))
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

        if (state.previewItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp),
                    )
                    Text(
                        text = state.scanError ?: stringResource(R.string.quick_converter_no_zips),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    OutlinedButton(
                        onClick = onBackToQueue,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text(stringResource(R.string.qc_rescan_queue))
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("quick_converter_preview_list"),
            ) {
                items(state.previewItems, key = { it.id }) { item ->
                    QuickConverterPreviewRow(
                        item = item,
                        onToggle = { onToggleItem(item.id) },
                    )
                }

                // 3-Stage Delete After Converted Safeguard Card
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (state.deleteAfterConvertedChecked) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        border = BorderStroke(
                            1.dp,
                            if (state.deleteAfterConvertedChecked) {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("qc_delete_after_converted_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onToggleDeleteAfterConverted(!state.deleteAfterConvertedChecked)
                                    },
                            ) {
                                Checkbox(
                                    checked = state.deleteAfterConvertedChecked,
                                    onCheckedChange = onToggleDeleteAfterConverted,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("qc_delete_after_converted_checkbox"),
                                )
                                Icon(
                                    imageVector = Icons.Rounded.DeleteForever,
                                    contentDescription = null,
                                    tint = if (state.deleteAfterConvertedChecked) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.qc_delete_after_converted_label),
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Text(
                                text = stringResource(R.string.qc_delete_after_converted_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            if (state.deleteAfterConvertedChecked) {
                                if (state.deleteAfterConvertedApprovedForJob) {
                                    Text(
                                        text = stringResource(R.string.qc_delete_approved_badge),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.testTag("qc_delete_approved_badge"),
                                    )
                                } else {
                                    Button(
                                        onClick = onRequestApproveDelete,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.error,
                                            contentColor = MaterialTheme.colorScheme.onError,
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("qc_delete_approve_button"),
                                    ) {
                                        Text(stringResource(R.string.qc_delete_approve_button))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = onStartConvert,
                    enabled = state.canStartConversion,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                        .heightIn(min = 48.dp)
                        .testTag("quick_converter_start_button"),
                ) {
                    Text(
                        text = stringResource(R.string.quick_converter_start_button, state.selectedCount),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickConverterPreviewRow(
    item: QuickConverterPreviewItem,
    onToggle: () -> Unit,
) {
    val border = if (item.isChapter) {
        BorderStroke(2.dp, SeriesYellowBorder)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .testTag("quick_converter_item_${item.zipFileName}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QuickConverterCoverThumb(
                coverFile = item.coverCacheFile,
                modifier = Modifier
                    .width(52.dp)
                    .aspectRatio(0.72f),
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.seriesName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val (kindLabel, kindColor) = when (item.sourceFileKind) {
                        ConverterSourceKind.CBZ ->
                            stringResource(R.string.qc_kind_cbz_relocate) to MaterialTheme.colorScheme.secondary
                        ConverterSourceKind.PDF ->
                            stringResource(R.string.qc_kind_pdf_rasterize) to MaterialTheme.colorScheme.tertiary
                        ConverterSourceKind.ZIP ->
                            stringResource(R.string.qc_kind_zip_convert) to MaterialTheme.colorScheme.primary
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = kindColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, kindColor.copy(alpha = 0.55f)),
                    ) {
                        Text(
                            text = kindLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = kindColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (item.chapterNumber != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = SeriesYellowBorder.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, SeriesYellowBorder.copy(alpha = 0.7f)),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.quick_converter_chapter_badge,
                                    item.chapterNumber,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = SeriesYellowBorder,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.quick_converter_standalone_badge),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (item.sizeBytes > 0L) {
                        Text(
                            text = formatBytes(item.sizeBytes),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = "${item.sourceFolderName}/${item.relativeSourcePath}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!item.scanWarning.isNullOrBlank()) {
                    Text(
                        text = item.scanWarning,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Checkbox(
                checked = item.selected,
                onCheckedChange = { onToggle() },
                modifier = Modifier.minimumInteractiveComponentSize(),
            )
        }
    }
}

@Composable
private fun QuickConverterProgressContent(
    state: QuickConverterUiState,
    onCancelConvert: () -> Unit,
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val total = state.totalSelectedCount.coerceAtLeast(1)
    val fraction = (state.processedCount.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val currentFp = state.folderProgressList.getOrNull(
        (state.currentFolderIndex - 1).coerceAtLeast(0),
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (currentFp != null) {
                    Text(
                        text = stringResource(
                            R.string.qc_folder_progress_label,
                            state.currentFolderIndex,
                            state.totalFoldersCount.coerceAtLeast(1),
                            currentFp.folderName,
                            currentFp.processedItems,
                            currentFp.totalItems,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = stringResource(
                        R.string.quick_converter_progress,
                        state.processedCount,
                        state.totalSelectedCount,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.qc_remaining_count, state.remainingCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(
                            R.string.quick_converter_report_counts,
                            state.convertedEntries.size,
                            state.skippedEntries.size,
                            state.failedEntries.size,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (state.currentFileLabel.isNotBlank()) {
                    Text(
                        text = state.currentFileLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(R.string.manga_job_background_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (state.folderProgressList.size > 1) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(state.folderProgressList, key = { it.folderId }) { fp ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = fp.folderName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${fp.processedItems}/${fp.totalItems}",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            LinearProgressIndicator(
                                progress = {
                                    (fp.processedItems.toFloat() / fp.totalItems.coerceAtLeast(1))
                                        .coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onCancelConvert,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("quick_converter_cancel_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Cancel,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.action_cancel))
            }

            Button(
                onClick = onMinimize,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Text(stringResource(R.string.quick_converter_run_background))
            }
        }
    }
}

@Composable
private fun QuickConverterReportContent(
    state: QuickConverterUiState,
    onBackToQueue: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (state.wasCancelled) {
                        stringResource(R.string.quick_converter_cancelled_title)
                    } else {
                        stringResource(R.string.quick_converter_done_title)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(
                        R.string.quick_converter_report_counts,
                        state.convertedEntries.size,
                        state.skippedEntries.size,
                        state.failedEntries.size,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (state.deletedSourcesCount > 0) {
                    Text(
                        text = stringResource(
                            R.string.qc_deleted_sources_count,
                            state.deletedSourcesCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("quick_converter_report_list"),
        ) {
            if (state.convertedEntries.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(
                            R.string.quick_converter_section_converted,
                            state.convertedEntries.size,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                items(state.convertedEntries) { entry ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.outputPath,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${entry.sourcePath} • ${
                                        stringResource(R.string.library_pages_count, entry.pageCount)
                                    } • ${formatBytes(entry.sizeBytes)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (state.skippedEntries.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            R.string.quick_converter_section_skipped,
                            state.skippedEntries.size,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = SeriesYellowBorder,
                    )
                }
                items(state.skippedEntries) { entry ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = null,
                                tint = SeriesYellowBorder,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.sourcePath,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${entry.targetPath} — ${entry.reason}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (state.failedEntries.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            R.string.quick_converter_section_failed,
                            state.failedEntries.size,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                items(state.failedEntries) { entry ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.sourcePath,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = entry.reason,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                if (!entry.excluderFolderName.isNullOrBlank()) {
                                    Text(
                                        text = stringResource(
                                            R.string.qc_excluder_saved_note,
                                            entry.excluderFolderName,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onBackToQueue,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("qc_report_back_to_queue_button"),
                ) {
                    Text(
                        text = stringResource(R.string.qc_rescan_queue),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = onDone,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("quick_converter_done_button"),
                ) {
                    Text(
                        text = stringResource(R.string.manga_job_done_close),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickConverterCoverThumb(
    coverFile: File?,
    modifier: Modifier = Modifier,
) {
    val coverBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = coverFile?.absolutePath,
        key2 = coverFile?.lastModified(),
    ) {
        value = if (coverFile != null && coverFile.exists()) {
            withContext(Dispatchers.IO) {
                try {
                    BitmapFactory.decodeFile(coverFile.absolutePath)?.asImageBitmap()
                } catch (_: Throwable) {
                    null
                }
            }
        } else {
            null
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
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
