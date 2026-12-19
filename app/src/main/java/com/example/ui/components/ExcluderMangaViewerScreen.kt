package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.manga.ExcluderEntryItem
import com.example.manga.ExcluderItemStatus
import com.example.manga.ExcluderStatusFilter
import com.example.manga.ExcluderViewerUiState
import com.example.manga.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ExcluderMangaViewerScreen(
    state: ExcluderViewerUiState,
    onCloseOrBack: () -> Unit,
    onRefresh: () -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onOpenSubfolder: (ExcluderEntryItem) -> Unit,
    onSelectFilter: (ExcluderStatusFilter) -> Unit,
    onShowDetails: (ExcluderEntryItem) -> Unit,
    onDismissDetails: () -> Unit,
    onPreviewImage: (ExcluderEntryItem) -> Unit,
    onDismissImagePreview: () -> Unit,
    onOpenReadableFile: (ExcluderEntryItem) -> Unit,
    onRunReFix: () -> Unit,
    onRequestDelete: (ExcluderEntryItem) -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    isBackEnabled: Boolean = true,
) {
    BackHandler(enabled = isBackEnabled) {
        onCloseOrBack()
    }

    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .testTag("excluder_viewer_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onCloseOrBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("excluder_viewer_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.excluder_viewer_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.excluderDisplayName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = onRunReFix,
                    enabled = state.isExcluderConfigured && !state.isLoading,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("excluder_viewer_refix_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoFixHigh,
                        contentDescription = stringResource(R.string.refix_button),
                        tint = if (state.isExcluderConfigured) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        },
                    )
                }

                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isLoading,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("excluder_viewer_refresh_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.library_refresh),
                    )
                }
            }

            if (state.isLoading || state.isLoadingPreview || state.isDeleting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            // Breadcrumbs
            if (state.breadcrumbs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.breadcrumbs.forEachIndexed { index, crumb ->
                        val isLast = index == state.breadcrumbs.lastIndex
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isLast) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clickable(enabled = !isLast) { onNavigateBreadcrumb(index) }
                                .testTag("excluder_breadcrumb_$index"),
                        ) {
                            Text(
                                text = crumb.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isLast) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                        if (!isLast) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Status filter chips
            if (state.isExcluderConfigured) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExcluderStatusFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = state.selectedFilter == filter,
                            onClick = { onSelectFilter(filter) },
                            label = { Text(excluderFilterLabel(filter)) },
                            modifier = Modifier.testTag("excluder_filter_${filter.name.lowercase(Locale.US)}"),
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            when {
                !state.isExcluderConfigured && !state.isLoading -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(48.dp),
                            )
                            Text(
                                text = state.errorMessage ?: stringResource(R.string.excluder_viewer_not_configured),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            OutlinedButton(
                                onClick = onRefresh,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.library_refresh))
                            }
                        }
                    }
                }

                state.errorMessage != null && state.allEntriesInFolder.isEmpty() && !state.isLoading -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(48.dp),
                            )
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            OutlinedButton(
                                onClick = onRefresh,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.library_refresh))
                            }
                        }
                    }
                }

                state.filteredEntries.isEmpty() && !state.isLoading -> {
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
                                imageVector = Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(48.dp),
                            )
                            Text(
                                text = stringResource(R.string.excluder_viewer_empty),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = stringResource(R.string.excluder_viewer_empty_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("excluder_viewer_list"),
                    ) {
                        items(state.filteredEntries, key = { it.id }) { item ->
                            ExcluderEntryCard(
                                item = item,
                                dateFormatter = dateFormatter,
                                onPrimaryClick = {
                                    when {
                                        item.isDirectory -> onOpenSubfolder(item)
                                        item.isImageFile -> onPreviewImage(item)
                                        item.readableType != null -> onOpenReadableFile(item)
                                        else -> onShowDetails(item)
                                    }
                                },
                                onDetailsClick = { onShowDetails(item) },
                                onDeleteClick = { onRequestDelete(item) },
                            )
                        }
                    }
                }
            }
        }
    }

    state.selectedItemForDetails?.let { detailItem ->
        ExcluderDetailsDialog(
            item = detailItem,
            dateFormatter = dateFormatter,
            onDismiss = onDismissDetails,
            onOpenFolder = {
                onDismissDetails()
                onOpenSubfolder(detailItem)
            },
            onPreviewImage = {
                onDismissDetails()
                onPreviewImage(detailItem)
            },
            onOpenReadable = {
                onDismissDetails()
                onOpenReadableFile(detailItem)
            },
            onRunReFix = {
                onDismissDetails()
                onRunReFix()
            },
            onDelete = {
                onRequestDelete(detailItem)
            },
        )
    }

    state.pendingDeleteItem?.let { deleteItem ->
        AlertDialog(
            onDismissRequest = onDismissDelete,
            title = { Text(stringResource(R.string.excluder_viewer_delete_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.excluder_viewer_delete_confirm_msg,
                        deleteItem.name,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("excluder_delete_confirm_button"),
                ) {
                    Text(stringResource(R.string.excluder_viewer_delete_action))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDelete) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    state.imagePreview?.let { preview ->
        ExcluderImagePreviewDialog(
            fileName = preview.fileName,
            imageFile = preview.imageFile,
            sizeBytes = preview.sizeBytes,
            onDismiss = onDismissImagePreview,
        )
    }
}

@Composable
private fun ExcluderEntryCard(
    item: ExcluderEntryItem,
    dateFormatter: SimpleDateFormat,
    onPrimaryClick: () -> Unit,
    onDetailsClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val (statusLabel, statusColor) = excluderStatusLabelAndColor(item.status)
    val icon = when {
        item.isDirectory -> Icons.Rounded.Folder
        item.isImageFile -> Icons.Rounded.Image
        item.extension == "pdf" -> Icons.Rounded.PictureAsPdf
        item.extension == "cbz" || item.extension == "zip" -> Icons.AutoMirrored.Rounded.MenuBook
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPrimaryClick)
            .testTag("excluder_item_${item.name}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (item.isDirectory) {
                    MaterialTheme.colorScheme.primary
                } else {
                    statusColor
                },
                modifier = Modifier.size(32.dp),
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = statusColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f)),
                    ) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (!item.isDirectory && item.extension.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = item.extension.uppercase(Locale.US),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                val metaText = buildString {
                    if (item.sizeBytes > 0L) append(formatBytes(item.sizeBytes))
                    if (item.isDirectory && item.childFileCount > 0) {
                        if (isNotEmpty()) append(" • ")
                        append(stringResource(R.string.excluder_viewer_file_count, item.childFileCount))
                    }
                    if (item.recoverableImageCount > 0) {
                        if (isNotEmpty()) append(" • ")
                        append(stringResource(R.string.excluder_viewer_image_count, item.recoverableImageCount))
                    }
                    if (item.lastModifiedMs > 0L) {
                        if (isNotEmpty()) append(" • ")
                        append(dateFormatter.format(Date(item.lastModifiedMs)))
                    }
                }
                if (metaText.isNotBlank()) {
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                item.failureMetadata?.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            IconButton(
                onClick = onDetailsClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("excluder_details_${item.name}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = stringResource(R.string.excluder_viewer_details_title),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }

            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("excluder_delete_${item.name}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.excluder_viewer_delete_action),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ExcluderDetailsDialog(
    item: ExcluderEntryItem,
    dateFormatter: SimpleDateFormat,
    onDismiss: () -> Unit,
    onOpenFolder: () -> Unit,
    onPreviewImage: () -> Unit,
    onOpenReadable: () -> Unit,
    onRunReFix: () -> Unit,
    onDelete: () -> Unit,
) {
    val (statusLabel, statusColor) = excluderStatusLabelAndColor(item.status)
    val meta = item.failureMetadata

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = item.name,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = statusColor,
                )
                if (item.sizeBytes > 0L) {
                    DetailLine(stringResource(R.string.excluder_meta_size), formatBytes(item.sizeBytes))
                }
                if (item.extension.isNotBlank()) {
                    DetailLine(stringResource(R.string.excluder_meta_extension), ".${item.extension}")
                }
                if (item.lastModifiedMs > 0L) {
                    DetailLine(
                        stringResource(R.string.excluder_meta_modified),
                        dateFormatter.format(Date(item.lastModifiedMs)),
                    )
                }
                if (item.recoverableImageCount > 0) {
                    DetailLine(
                        stringResource(R.string.excluder_meta_recoverable_images),
                        item.recoverableImageCount.toString(),
                    )
                }
                if (meta != null) {
                    if (meta.originalSourceFolder.isNotBlank()) {
                        DetailLine(stringResource(R.string.excluder_meta_source_folder), meta.originalSourceFolder)
                    }
                    if (meta.originalRelativePath.isNotBlank()) {
                        DetailLine(stringResource(R.string.excluder_meta_source_path), meta.originalRelativePath)
                    }
                    if (meta.originalFileName.isNotBlank()) {
                        DetailLine(stringResource(R.string.excluder_meta_original_file), meta.originalFileName)
                    }
                    if (meta.fileTypeLabel.isNotBlank()) {
                        DetailLine(stringResource(R.string.excluder_meta_file_type), meta.fileTypeLabel)
                    }
                    if (meta.reason.isNotBlank()) {
                        DetailLine(stringResource(R.string.excluder_meta_failure_reason), meta.reason)
                    }
                    if (meta.timestamp.isNotBlank()) {
                        DetailLine(stringResource(R.string.excluder_meta_timestamp), meta.timestamp)
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                if (item.isDirectory) {
                    Button(
                        onClick = onOpenFolder,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.excluder_action_open_folder))
                    }
                    OutlinedButton(
                        onClick = onRunReFix,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.refix_button))
                    }
                } else if (item.isImageFile) {
                    Button(
                        onClick = onPreviewImage,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.excluder_action_preview_image))
                    }
                } else if (item.readableType != null) {
                    Button(
                        onClick = onOpenReadable,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.excluder_action_open_file))
                    }
                }
                OutlinedButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.excluder_viewer_delete_action))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ExcluderImagePreviewDialog(
    fileName: String,
    imageFile: File,
    sizeBytes: Long,
    onDismiss: () -> Unit,
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = imageFile.absolutePath) {
        value = withContext(Dispatchers.IO) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    imageFile.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) },
                )?.asImageBitmap()
            } catch (_: Throwable) {
                null
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = Color.Black,
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(
                            text = fileName,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (sizeBytes > 0L) {
                            Text(
                                text = formatBytes(sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.7f),
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = Color.White,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = bitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = fileName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.excluder_viewer_preview_loading),
                            color = Color.White.copy(alpha = 0.75f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun excluderFilterLabel(filter: ExcluderStatusFilter): String = when (filter) {
    ExcluderStatusFilter.ALL -> stringResource(R.string.excluder_filter_all)
    ExcluderStatusFilter.RECOVERABLE -> stringResource(R.string.excluder_filter_recoverable)
    ExcluderStatusFilter.FAILED -> stringResource(R.string.excluder_filter_failed)
    ExcluderStatusFilter.PARTIAL_RECOVERY -> stringResource(R.string.excluder_filter_partial_recovery)
    ExcluderStatusFilter.READY_FOR_REFIX -> stringResource(R.string.excluder_filter_ready_for_refix)
}

@Composable
private fun excluderStatusLabelAndColor(status: ExcluderItemStatus): Pair<String, Color> = when (status) {
    ExcluderItemStatus.RECOVERABLE ->
        stringResource(R.string.excluder_status_recoverable) to MaterialTheme.colorScheme.secondary
    ExcluderItemStatus.FAILED ->
        stringResource(R.string.excluder_status_failed) to MaterialTheme.colorScheme.error
    ExcluderItemStatus.PARTIAL_RECOVERY ->
        stringResource(R.string.excluder_status_partial_recovery) to MaterialTheme.colorScheme.tertiary
    ExcluderItemStatus.READY_FOR_REFIX ->
        stringResource(R.string.excluder_status_ready_for_refix) to MaterialTheme.colorScheme.primary
}
