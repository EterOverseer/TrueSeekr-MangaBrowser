package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.manga.BatchConflictAction
import com.example.manga.ExistingSeriesFolderOption
import com.example.manga.SeriesMoveCasUiState

@Composable
fun SeriesMoveCasDialogs(
    state: SeriesMoveCasUiState,
    onConfirmMoveFolder: (ExistingSeriesFolderOption) -> Unit,
    onSelectCasRoot: (String) -> Unit,
    onUpdateCasSeriesName: (String) -> Unit,
    onConfirmCas: (allowMergeExisting: Boolean) -> Unit,
    onResolveConflict: (BatchConflictAction, applyToAll: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onDismissSummary: () -> Unit,
    onOpenSafFolderPicker: () -> Unit = {},
    onConfirmCasWithDuplicates: () -> Unit = {},
    onDismissCasDuplicateWarning: () -> Unit = {},
    onDismissPostCasPrompt: () -> Unit = {},
    onOpenDuplicateScanner: () -> Unit = {},
    onDeleteSourceAfterCasChange: (Boolean) -> Unit = {},
) {
    // 1. Move to existing physical Series folder picker
    if (state.isMovePickerOpen) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.library_move_dialog_title)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.library_move_dialog_subtitle,
                            state.selectedChapters.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.isLoadingDestinations) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else if (state.existingSeriesFolders.isEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.library_move_no_folders),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = {
                                    onDismiss()
                                    onOpenSafFolderPicker()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.library_open_saf_folder))
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 300.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(items = state.existingSeriesFolders, key = { it.id }) { folder ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onConfirmMoveFolder(folder) }
                                        .testTag("move_target_folder_${folder.folderName}"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = folder.folderName,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (state.availableRoots.size > 1) {
                                                Text(
                                                    text = folder.rootDisplayName,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // 2. Create As Series (CAS) dialog
    if (state.isCasDialogOpen) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.library_cas_dialog_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.library_cas_dialog_subtitle,
                            state.selectedChapters.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (state.isLoadingDestinations) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (state.isPreparing) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = stringResource(R.string.cas_preparing),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (state.availableRoots.size > 1) {
                        Text(
                            text = stringResource(R.string.library_cas_root_label),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.availableRoots.forEach { root ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (root.treeUri == state.selectedRootTreeUri) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                    },
                                    border = if (root.treeUri == state.selectedRootTreeUri) {
                                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                    } else {
                                        null
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectCasRoot(root.treeUri) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = root.treeUri == state.selectedRootTreeUri,
                                            onClick = { onSelectCasRoot(root.treeUri) },
                                        )
                                        Text(
                                            text = root.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!state.isLoadingDestinations && state.availableRoots.isEmpty()) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onOpenSafFolderPicker()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.library_open_saf_folder))
                        }
                    }

                    OutlinedTextField(
                        value = state.casSeriesNameInput,
                        onValueChange = onUpdateCasSeriesName,
                        label = { Text(stringResource(R.string.library_cas_name_label)) },
                        placeholder = { Text(stringResource(R.string.library_cas_name_hint)) },
                        singleLine = true,
                        isError = state.casValidationError != null,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cas_series_name_input"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = state.deleteSourceAfterCas,
                            onCheckedChange = onDeleteSourceAfterCasChange,
                            enabled = !state.isPreparing,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.cas_delete_source_after_title),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = stringResource(R.string.cas_delete_source_after_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    state.casValidationError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    if (state.casDuplicateFolderWarning != null) {
                        OutlinedButton(
                            onClick = { onConfirmCas(true) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cas_merge_existing_button"),
                            enabled = !state.isPreparing,
                        ) {
                            Text(stringResource(R.string.library_cas_merge_existing))
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onConfirmCas(false) },
                    enabled = !state.isLoadingDestinations &&
                        !state.isPreparing &&
                        state.selectedRootTreeUri.isNotBlank() &&
                        state.casSeriesNameInput.isNotBlank(),
                    modifier = Modifier.testTag("cas_confirm_create_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.library_cas_confirm_create))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, enabled = !state.isPreparing) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // 3. Batch processing progress dialog
    if (state.isProcessing && state.activeConflict == null) {
        AlertDialog(
            onDismissRequest = {},
            title = {
                Text(
                    stringResource(
                        R.string.library_batch_processing_title,
                        state.progressCurrent,
                        state.progressTotal,
                    ),
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val progress = if (state.progressTotal > 0) {
                        (state.progressCurrent.toFloat() / state.progressTotal.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text(
                        text = state.progressText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {},
        )
    }

    // 4. Filename conflict dialog (never silent overwrite!)
    state.activeConflict?.let { conflict ->
        var applyToAll by remember(conflict.fileName) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { onResolveConflict(BatchConflictAction.CANCEL, false) },
            title = { Text(stringResource(R.string.library_conflict_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(
                            R.string.library_conflict_msg,
                            conflict.destinationSeriesName,
                            conflict.fileName,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { applyToAll = !applyToAll },
                    ) {
                        Checkbox(
                            checked = applyToAll,
                            onCheckedChange = { applyToAll = it },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        )
                        Text(
                            text = stringResource(R.string.library_conflict_apply_all),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Button(
                        onClick = { onResolveConflict(BatchConflictAction.RENAME, applyToAll) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("conflict_rename_button"),
                    ) {
                        Text(stringResource(R.string.library_conflict_rename, conflict.suggestedRename))
                    }
                    OutlinedButton(
                        onClick = { onResolveConflict(BatchConflictAction.SKIP, applyToAll) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("conflict_skip_button"),
                    ) {
                        Text(stringResource(R.string.library_conflict_skip))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { onResolveConflict(BatchConflictAction.CANCEL, false) },
                    modifier = Modifier.testTag("conflict_cancel_button"),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // 5. Batch result summary dialog
    state.summary?.let { summary ->
        AlertDialog(
            onDismissRequest = onDismissSummary,
            title = { Text(stringResource(R.string.library_batch_summary_title, summary.operationLabel)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.library_batch_summary_dest, summary.destinationSeriesName),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(
                            R.string.library_batch_summary_counts,
                            summary.succeededCount,
                            summary.failedCount,
                            summary.skippedCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (summary.failureDetails.isNotEmpty()) {
                        HorizontalDivider()
                        summary.failureDetails.forEach { reason ->
                            Text(
                                text = "• $reason",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onDismissSummary,
                    modifier = Modifier.testTag("batch_summary_close_button"),
                ) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    // 6. Pre-CAS duplicate warning dialog (never discards or deletes originals)
    if (state.casSelectionDuplicates.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onDismissCasDuplicateWarning,
            title = { Text(stringResource(R.string.cas_dup_warning_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.cas_dup_warning_body,
                            state.casSelectionDuplicates.size,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    HorizontalDivider()
                    state.casSelectionDuplicates.take(12).forEach { hit ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val badge = if (hit.isConfirmedContentMatch) "[Confirmed SHA-256]" else "[Potential Match]"
                            Text(
                                text = "• $badge ${hit.fileName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hit.isConfirmedContentMatch) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Text(
                                text = "  ${hit.reason}" +
                                    (hit.existingMatch?.let { " — matches $it" } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (hit.existingLocation.isNotBlank()) {
                                Text(
                                    text = "  Location: ${hit.existingLocation}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = onConfirmCasWithDuplicates,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("cas_dup_proceed_button"),
                ) {
                    Text(stringResource(R.string.cas_dup_continue))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissCasDuplicateWarning,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // 7. Post-CAS optional Duplicate Scanner prompt (shown after summary closes)
    if (state.showPostCasScannerPrompt && state.summary == null && !state.isProcessing) {
        AlertDialog(
            onDismissRequest = onDismissPostCasPrompt,
            title = { Text(stringResource(R.string.cas_post_prompt_title)) },
            text = { Text(stringResource(R.string.cas_post_prompt_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        onDismissPostCasPrompt()
                        onOpenDuplicateScanner()
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("cas_post_open_scanner_button"),
                ) {
                    Text(stringResource(R.string.cas_post_prompt_scan))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissPostCasPrompt,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Text(stringResource(R.string.cas_post_prompt_later))
                }
            },
        )
    }
}
