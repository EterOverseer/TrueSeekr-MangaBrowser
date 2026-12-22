package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.manga.ReFixFolderResult
import com.example.manga.RecursiveScanLimits
import com.example.manga.ReFixFolderStatus
import com.example.manga.ReFixStage
import com.example.manga.ReFixUiState

@Composable
fun ReFixDialog(
    state: ReFixUiState,
    onDismiss: () -> Unit,
    onToggleDeleteSucceededSources: (Boolean) -> Unit,
    onStartReFix: () -> Unit,
    onCancelProcessing: () -> Unit,
    onDeleteSucceededNow: () -> Unit,
    onArchiveSizeLimitSelected: (RecursiveScanLimits) -> Unit,
) {
    BackHandler {
        onDismiss()
    }

    var showDeleteNowConfirm by remember { mutableStateOf(false) }

    if (showDeleteNowConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteNowConfirm = false },
            title = { Text(stringResource(R.string.refix_delete_verified_confirm_title)) },
            text = { Text(stringResource(R.string.refix_delete_verified_confirm_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteNowConfirm = false
                        onDeleteSucceededNow()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("refix_delete_verified_confirm_button"),
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showDeleteNowConfirm = false },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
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
            .testTag("refix_dialog"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .size(22.dp),
                )
                Text(
                    text = stringResource(R.string.refix_title),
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
                        .testTag("refix_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            when (state.stage) {
                ReFixStage.SCANNING -> {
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
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = stringResource(
                                    R.string.refix_scanning,
                                    state.totalFoldersScanned,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }

                ReFixStage.READY -> {
                    ReFixReadyContent(
                        state = state,
                        onToggleDeleteSucceededSources = onToggleDeleteSucceededSources,
                        onStartReFix = onStartReFix,
                        onClose = onDismiss,
                        onArchiveSizeLimitSelected = onArchiveSizeLimitSelected,
                        modifier = Modifier.weight(1f),
                    )
                }

                ReFixStage.PROCESSING -> {
                    ReFixProcessingContent(
                        state = state,
                        onCancelProcessing = onCancelProcessing,
                        onMinimize = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                }

                ReFixStage.REPORT -> {
                    ReFixReportContent(
                        state = state,
                        onRequestDeleteSucceeded = { showDeleteNowConfirm = true },
                        onDone = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReFixReadyContent(
    state: ReFixUiState,
    onToggleDeleteSucceededSources: (Boolean) -> Unit,
    onStartReFix: () -> Unit,
    onClose: () -> Unit,
    onArchiveSizeLimitSelected: (RecursiveScanLimits) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.refix_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                R.string.refix_excluder_source_label,
                                state.excluderDisplay.ifBlank { "-" },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                R.string.quick_converter_fixed_destination_label,
                                state.outputDisplay.ifBlank { "-" },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        if (state.discoveredFolders.isEmpty()) {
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
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        text = stringResource(R.string.refix_empty_excluder),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onClose,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.manga_job_done_close))
                    }
                }
            }
            return
        }

        Text(
            text = stringResource(R.string.refix_discover_count, state.discoveredFolders.size),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )

        ArchiveSizeLimitSelector(
            limits = state.scanLimits,
            onSelected = onArchiveSizeLimitSelected,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("refix_discovered_list"),
        ) {
            items(state.discoveredFolders, key = { it.id }) { folder ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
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
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = folder.folderName,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(
                                    R.string.refix_folder_file_count,
                                    folder.descendantFileCount,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onToggleDeleteSucceededSources(!state.deleteSucceededSourcesChecked)
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = state.deleteSucceededSourcesChecked,
                            onCheckedChange = onToggleDeleteSucceededSources,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("refix_cleanup_checkbox"),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.refix_cleanup_option),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.refix_cleanup_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Button(
                    onClick = onStartReFix,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("refix_start_button"),
                ) {
                    Text(
                        stringResource(
                            R.string.refix_start_button,
                            state.discoveredFolders.size,
                        ),
                    )
                }
            }
        }
    }
}


@Composable
private fun ArchiveSizeLimitSelector(
    limits: RecursiveScanLimits,
    onSelected: (RecursiveScanLimits) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val currentLimitMb = (limits.maxNestedArchiveBytes / (1024L * 1024L)).coerceAtLeast(1L)
    val currentLabel = if (currentLimitMb == 1_024L) {
        stringResource(R.string.refix_archive_size_limit_1gb)
    } else {
        stringResource(R.string.refix_archive_size_limit_mb, currentLimitMb.toInt())
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = stringResource(R.string.refix_archive_size_limit_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.refix_archive_size_limit_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                OutlinedButton(
                    onClick = { expanded = true },
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .testTag("refix_archive_size_limit_button"),
                ) {
                    Text(currentLabel)
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                ) {
                    RecursiveScanLimits.ARCHIVE_SIZE_OPTIONS_MB.forEach { optionMb ->
                        val optionLabel = if (optionMb == 1_024L) {
                            stringResource(R.string.refix_archive_size_limit_1gb)
                        } else {
                            stringResource(R.string.refix_archive_size_limit_mb, optionMb.toInt())
                        }
                        DropdownMenuItem(
                            text = { Text(optionLabel) },
                            onClick = {
                                expanded = false
                                onSelected(
                                    limits.copy(
                                        maxNestedArchiveBytes = optionMb * 1024L * 1024L,
                                    ).sanitized(),
                                )
                            },
                            modifier = Modifier.testTag("refix_archive_size_limit_option_$optionMb"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReFixProcessingContent(
    state: ReFixUiState,
    onCancelProcessing: () -> Unit,
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val total = state.totalFoldersToProcess.coerceAtLeast(1)
    val fraction = (state.processedFoldersCount.toFloat() / total.toFloat()).coerceIn(0f, 1f)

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
                Text(
                    text = stringResource(
                        R.string.refix_progress,
                        state.processedFoldersCount,
                        state.totalFoldersToProcess,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.currentFolderName.isNotBlank()) {
                    Text(
                        text = state.currentFolderName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(
                        R.string.refix_stat_folders,
                        state.totalFoldersToProcess,
                        state.succeededCount,
                        state.failedCount,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = stringResource(
                        R.string.refix_stat_media,
                        state.imagesRecoveredCount,
                        state.pdfPagesConvertedCount,
                        state.unreadableFilesCount,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.manga_job_background_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onCancelProcessing,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("refix_cancel_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Cancel,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = onMinimize,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.quick_converter_run_background),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ReFixReportContent(
    state: ReFixUiState,
    onRequestDeleteSucceeded: () -> Unit,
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
                    text = stringResource(
                        if (state.wasCancelled) {
                            R.string.refix_cancelled_title
                        } else {
                            R.string.refix_done_title
                        },
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(
                        R.string.refix_stat_folders,
                        state.totalFoldersScanned,
                        state.succeededCount,
                        state.failedCount,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(
                        R.string.refix_stat_media,
                        state.imagesRecoveredCount,
                        state.pdfPagesConvertedCount,
                        state.unreadableFilesCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(
                        R.string.refix_summary_breakdown,
                        state.supportedFilesCount,
                        state.unsupportedFilesCount,
                        state.corruptedFilesCount,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.deletedSourceFoldersCount > 0) {
                    Text(
                        text = stringResource(
                            R.string.refix_stat_deleted,
                            state.deletedSourceFoldersCount,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary,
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
                .testTag("refix_report_list"),
        ) {
            items(state.results, key = { it.folderId }) { res ->
                ReFixResultRow(res = res)
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!state.deleteSucceededSourcesChecked && state.hasDeletableSucceededSources) {
                    OutlinedButton(
                        onClick = onRequestDeleteSucceeded,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("refix_delete_verified_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteForever,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.refix_delete_verified_now_button),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                Button(
                    onClick = onDone,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("refix_done_button"),
                ) {
                    Text(stringResource(R.string.manga_job_done_close))
                }
            }
        }
    }
}

@Composable
private fun ReFixResultRow(res: ReFixFolderResult) {
    val isSuccess = res.status == ReFixFolderStatus.SUCCEEDED_VERIFIED
    val surfaceColor = when {
        res.hasZeroReadableMedia -> MaterialTheme.colorScheme.errorContainer
        !isSuccess -> MaterialTheme.colorScheme.surface
        else -> MaterialTheme.colorScheme.surface
    }
    val border = when {
        res.hasZeroReadableMedia -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.error)
        !isSuccess -> BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f))
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = surfaceColor,
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("refix_result_${res.folderName}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when {
                        res.hasZeroReadableMedia -> Icons.Rounded.WarningAmber
                        isSuccess -> Icons.Rounded.CheckCircle
                        else -> Icons.Rounded.ErrorOutline
                    },
                    contentDescription = null,
                    tint = if (isSuccess) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isSuccess) {
                        stringResource(R.string.refix_status_verified, res.folderName)
                    } else {
                        stringResource(R.string.refix_status_failed, res.folderName, res.failureReason)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = when {
                        res.hasZeroReadableMedia -> MaterialTheme.colorScheme.onErrorContainer
                        isSuccess -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            if (res.outputPath.isNotBlank()) {
                Text(
                    text = res.outputPath,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Text(
                text = stringResource(
                    R.string.refix_folder_media_breakdown,
                    res.imagesRecoveredCount,
                    res.pdfPagesConvertedCount,
                    res.unreadableFilesCount,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (res.hasZeroReadableMedia) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                text = stringResource(
                    R.string.refix_summary_breakdown,
                    res.supportedFilesCount,
                    res.unsupportedFilesCount,
                    res.corruptedFilesCount,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = if (res.hasZeroReadableMedia) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (res.diagnosticsSummary.isNotBlank()) {
                Text(
                    text = res.diagnosticsSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (res.hasZeroReadableMedia) {
                        MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }

            if (res.hasZeroReadableMedia) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("refix_zero_images_warning_${res.folderName}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = res.failureReason.ifBlank { stringResource(R.string.refix_zero_images_warning) },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onError,
                        )
                    }
                }
            }

            if (res.sourceDeleted) {
                Text(
                    text = stringResource(R.string.refix_folder_source_deleted_badge),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
}
