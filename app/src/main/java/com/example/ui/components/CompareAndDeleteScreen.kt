package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.manga.CompareAndDeleteUiState
import com.example.manga.CompareFilter
import com.example.manga.CompareMatchItem
import com.example.manga.MatchClassification
import com.example.manga.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun CompareAndDeleteScreen(
    state: CompareAndDeleteUiState,
    isBackEnabled: Boolean = true,
    onClose: () -> Unit,
    onRescan: () -> Unit,
    onSelectFilter: (CompareFilter) -> Unit,
    onToggleSelectItem: (CompareMatchItem) -> Unit,
    onToggleSelectAllExact: () -> Unit,
    onPreviewItem: (CompareMatchItem) -> Unit,
    onDismissPreview: () -> Unit,
    onRequestDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissDeleteConfirm: () -> Unit,
    onDismissDeleteSummary: () -> Unit,
    onCancelActive: (() -> Unit)? = null,
) {
    BackHandler(enabled = isBackEnabled) {
        onClose()
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .testTag("compare_delete_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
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
                        .testTag("compare_delete_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                    )
                }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(
                        text = stringResource(R.string.compare_delete_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (state.sourceFolderName.isNotBlank() && state.destFolderName.isNotBlank()) {
                        Text(
                            text = "${state.sourceFolderName} ↔ ${state.destFolderName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(
                    onClick = onRescan,
                    enabled = !state.isScanning && !state.isDeleting,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("compare_delete_rescan_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.compare_rescan_action),
                    )
                }
            }

            // Safety header banner
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "เปรียบเทียบด้วยพิกเซลภาพและลำดับหน้า (ไม่ใช้ชื่อไฟล์/ขนาด/metadata) • ลบได้เฉพาะไฟล์ต้นฉบับใน MangaFolder ที่ตรงกัน 100%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state.isScanning || state.isDeleting) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val progress = if (state.scanTotal > 0 && state.isScanning) {
                        (state.scanCompleted.toFloat() / state.scanTotal.toFloat()).coerceIn(0f, 1f)
                    } else {
                        null
                    }
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (state.isDeleting) "กำลังตรวจสอบซ้ำและลบไฟล์ต้นฉบับที่เลือก…" else state.scanStatusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onClose,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("compare_run_background_button"),
                        ) {
                            Text(stringResource(R.string.bg_work_run_in_background))
                        }
                        if (onCancelActive != null) {
                            TextButton(
                                onClick = onCancelActive,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("compare_cancel_job_button"),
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

            if (state.errorMessage != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            // Filter chips row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.selectedFilter == CompareFilter.EXACT_MATCHES,
                    onClick = { onSelectFilter(CompareFilter.EXACT_MATCHES) },
                    label = { Text(stringResource(R.string.compare_filter_exact, state.exactCount)) },
                    modifier = Modifier.testTag("compare_filter_exact"),
                )
                FilterChip(
                    selected = state.selectedFilter == CompareFilter.PROBABLE_MATCHES,
                    onClick = { onSelectFilter(CompareFilter.PROBABLE_MATCHES) },
                    label = { Text(stringResource(R.string.compare_filter_probable, state.probableCount)) },
                    modifier = Modifier.testTag("compare_filter_probable"),
                )
                FilterChip(
                    selected = state.selectedFilter == CompareFilter.INSPECTION_REQUIRED,
                    onClick = { onSelectFilter(CompareFilter.INSPECTION_REQUIRED) },
                    label = { Text(stringResource(R.string.compare_filter_inspection, state.inspectionCount)) },
                    modifier = Modifier.testTag("compare_filter_inspection"),
                )
                FilterChip(
                    selected = state.selectedFilter == CompareFilter.NO_MATCH,
                    onClick = { onSelectFilter(CompareFilter.NO_MATCH) },
                    label = { Text(stringResource(R.string.compare_filter_no_match, state.noMatchCount)) },
                    modifier = Modifier.testTag("compare_filter_no_match"),
                )
            }

            // Exact selection toolbar row
            if (state.selectedFilter == CompareFilter.EXACT_MATCHES && state.selectableExactItems.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        onClick = onToggleSelectAllExact,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("compare_select_all_exact_button"),
                    ) {
                        Text(stringResource(R.string.compare_select_all_exact))
                    }
                    Button(
                        onClick = onRequestDelete,
                        enabled = state.selectedSourceIds.isNotEmpty() && !state.isDeleting && !state.isScanning,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("compare_delete_selected_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.compare_delete_selected_button, state.selectedSourceIds.size))
                    }
                }
            } else if (state.selectedFilter == CompareFilter.PROBABLE_MATCHES ||
                state.selectedFilter == CompareFilter.INSPECTION_REQUIRED
            ) {
                Text(
                    text = stringResource(R.string.compare_probable_safety_note),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }

            // List
            val listItems = state.filteredResults
            if (listItems.isEmpty() && !state.isScanning) {
                val awaitingActivation = state.scanTotal == 0 && state.scanCompleted == 0 &&
                    state.results.isEmpty() && state.scanStatusText.isBlank() && state.errorMessage == null
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CompareArrows,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = if (awaitingActivation) {
                                "Compare & Delete is inactive. Activate it to compare MangaFolder with CBZ Converter Path."
                            } else {
                                stringResource(R.string.compare_empty_filter)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = onRescan,
                            enabled = !state.isDeleting && !state.isScanning,
                            modifier = Modifier.testTag("compare_activate_button"),
                        ) {
                            Text(if (awaitingActivation) "Activate Compare & Delete" else "Scan Again")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(items = listItems, key = { it.id }) { item ->
                        CompareMatchCard(
                            item = item,
                            isSelected = item.id in state.selectedSourceIds,
                            onToggleSelect = { onToggleSelectItem(item) },
                            onPreview = { onPreviewItem(item) },
                        )
                    }
                }
            }
        }
    }

    // Delete confirmation dialog
    if (state.showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = onDismissDeleteConfirm,
            title = { Text(stringResource(R.string.compare_delete_confirm_title)) },
            text = {
                Text(stringResource(R.string.compare_delete_confirm_msg, state.selectedSourceIds.size))
            },
            confirmButton = {
                Button(
                    onClick = onConfirmDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("compare_confirm_delete_dialog_button"),
                ) {
                    Text(stringResource(R.string.compare_delete_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeleteConfirm) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // Summary dialog
    state.lastDeleteSummary?.let { summary ->
        AlertDialog(
            onDismissRequest = onDismissDeleteSummary,
            title = { Text(stringResource(R.string.compare_delete_summary_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.compare_delete_summary_counts,
                            summary.deletedCount,
                            summary.failedCount,
                        ),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (summary.failureDetails.isNotEmpty()) {
                        HorizontalDivider()
                        summary.failureDetails.forEach { err ->
                            Text(
                                text = "• $err",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissDeleteSummary) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    // Preview side-by-side dialog
    state.previewState?.let { preview ->
        AlertDialog(
            onDismissRequest = onDismissPreview,
            title = { Text(stringResource(R.string.compare_preview_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (preview.isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    } else if (preview.errorMessage != null) {
                        Text(preview.errorMessage, color = MaterialTheme.colorScheme.error)
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PreviewCoverColumn(
                                label = stringResource(R.string.compare_preview_source_label),
                                fileName = preview.item.sourceFileName,
                                file = preview.sourceCoverFile,
                                modifier = Modifier.weight(1f),
                            )
                            PreviewCoverColumn(
                                label = stringResource(R.string.compare_preview_dest_label),
                                fileName = preview.item.matchedDestFileName.ifBlank { "-" },
                                file = preview.destCoverFile,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissPreview) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
}

@Composable
private fun CompareMatchCard(
    item: CompareMatchItem,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onPreview: () -> Unit,
) {
    val (badgeText, badgeColor, badgeIcon) = when (item.classification) {
        MatchClassification.EXACT_MATCH ->
            Triple(
                stringResource(R.string.compare_status_exact),
                MaterialTheme.colorScheme.secondary,
                Icons.Rounded.CheckCircle,
            )
        MatchClassification.PROBABLE_MATCH ->
            Triple(
                stringResource(R.string.compare_status_probable),
                MaterialTheme.colorScheme.tertiary,
                Icons.Rounded.Info,
            )
        MatchClassification.INSPECTION_REQUIRED ->
            Triple(
                stringResource(R.string.compare_status_inspection),
                MaterialTheme.colorScheme.error,
                Icons.Rounded.WarningAmber,
            )
        MatchClassification.NO_MATCH ->
            Triple(
                stringResource(R.string.compare_status_no_match),
                MaterialTheme.colorScheme.onSurfaceVariant,
                Icons.Rounded.Info,
            )
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = if (isSelected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.error)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        },
        modifier = Modifier
            .fillMaxWidth()
            .let { mod ->
                if (item.canSelectForDelete) mod.clickable(onClick = onToggleSelect) else mod
            }
            .testTag("compare_item_${item.sourceFileName}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (item.canSelectForDelete) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelect() },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = badgeColor.copy(alpha = 0.16f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = badgeIcon,
                                contentDescription = null,
                                tint = badgeColor,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "$badgeText • ${item.similarityPercent}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = item.sourceFileName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${item.sourceRelativePath} • ${item.sourceFileType.extension.uppercase()} • ${item.sourcePageCount} หน้า • ${formatBytes(item.sourceSizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (item.matchedDestRelativePath.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(
                            text = "จับคู่กับ CBZ: ${item.matchedDestRelativePath}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${item.matchedDestPageCount} หน้า • Exact ${item.exactPageRatioPercent}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Text(
                text = item.detailReason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                OutlinedButton(
                    onClick = onPreview,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("compare_preview_${item.sourceFileName}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.compare_preview_button))
                }
            }
        }
    }
}

@Composable
private fun PreviewCoverColumn(
    label: String,
    fileName: String,
    file: File?,
    modifier: Modifier = Modifier,
) {
    val imageBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = file?.absolutePath) {
        value = if (file != null && file.exists()) {
            withContext(Dispatchers.IO) {
                try {
                    BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                } catch (_: Throwable) {
                    null
                }
            }
        } else {
            null
        }
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (imageBitmap != null) {
                Image(
                    bitmap = imageBitmap!!,
                    contentDescription = fileName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Image,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
            }
        }
        Text(
            text = fileName,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
