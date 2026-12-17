package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.db.MangaTagEntity
import com.example.data.db.SeriesPresetEntity
import com.example.manga.ConflictResolution
import com.example.manga.DetectedImageType
import com.example.manga.MangaCaptureMode
import com.example.manga.MangaCaptureUiState
import com.example.manga.MangaFlowStage
import com.example.manga.MangaFormState
import com.example.manga.MangaJobPhase
import com.example.manga.ScannedImageItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun MangaCaptureDialog(
    state: MangaCaptureUiState,
    seriesPresets: List<SeriesPresetEntity>,
    suggestedTags: List<MangaTagEntity>,
    libraryUriString: String,
    onDismiss: () -> Unit,
    onQuickScan: () -> Unit,
    onWholePageScan: () -> Unit,
    onStopWholePageScan: () -> Unit,
    onToggleTypeFilter: (DetectedImageType) -> Unit,
    onToggleOnlyNoExtension: () -> Unit,
    onToggleShowNarrow: () -> Unit,
    onToggleItemSelected: (String) -> Unit,
    onSelectAllVisible: (Boolean) -> Unit,
    onMoveItem: (String, String) -> Unit,
    onRemoveDuplicates: () -> Unit,
    onProceedToForm: () -> Unit,
    onBackToScanGrid: () -> Unit,
    onUpdateForm: ((MangaFormState) -> MangaFormState) -> Unit,
    onApplySeriesPreset: (SeriesPresetEntity) -> Unit,
    onToggleSuggestedTag: (String) -> Unit,
    onChooseLibraryFolder: () -> Unit,
    onStartDownloadAndSave: () -> Unit,
    onRetryFailed: () -> Unit,
    onRetrySingle: (String) -> Unit,
    onResolveConflict: (ConflictResolution) -> Unit,
    onBackToForm: () -> Unit,
    onFinishAndClose: () -> Unit,
) {
    BackHandler {
        when (state.stage) {
            MangaFlowStage.SCAN_AND_PICK -> onDismiss()
            MangaFlowStage.FORM -> onBackToScanGrid()
            MangaFlowStage.DOWNLOAD_AND_SAVE -> {
                if (!state.isJobActiveInBackground &&
                    state.jobPhase != MangaJobPhase.SUCCESS
                ) {
                    onBackToForm()
                } else {
                    onDismiss()
                }
            }
        }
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
            },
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
                    if (state.stage == MangaFlowStage.FORM && state.mode != MangaCaptureMode.EDIT_CBZ_INFO) {
                        IconButton(
                            onClick = onBackToScanGrid,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                            )
                        }
                    } else if (state.stage == MangaFlowStage.DOWNLOAD_AND_SAVE &&
                        !state.isJobActiveInBackground &&
                        state.jobPhase != MangaJobPhase.SUCCESS
                    ) {
                        IconButton(
                            onClick = onBackToForm,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                            )
                        }
                    }

                    Text(
                        text = when (state.stage) {
                            MangaFlowStage.SCAN_AND_PICK -> when (state.mode) {
                                MangaCaptureMode.ZIP_IMPORT -> stringResource(R.string.zip_import_title)
                                else -> stringResource(R.string.manga_scan_title)
                            }
                            MangaFlowStage.FORM -> when (state.mode) {
                                MangaCaptureMode.EDIT_CBZ_INFO -> stringResource(R.string.cbz_edit_form_title)
                                else -> stringResource(R.string.manga_form_title)
                            }
                            MangaFlowStage.DOWNLOAD_AND_SAVE -> when (state.mode) {
                                MangaCaptureMode.EDIT_CBZ_INFO -> stringResource(R.string.cbz_edit_job_title)
                                MangaCaptureMode.ZIP_IMPORT -> stringResource(R.string.zip_import_job_title)
                                MangaCaptureMode.WEB_CAPTURE -> stringResource(R.string.manga_job_title)
                            }
                        },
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
                            .testTag("manga_dialog_close"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close),
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                when (state.stage) {
                    MangaFlowStage.SCAN_AND_PICK -> ScanAndPickContent(
                        state = state,
                        onQuickScan = onQuickScan,
                        onWholePageScan = onWholePageScan,
                        onStopWholePageScan = onStopWholePageScan,
                        onToggleTypeFilter = onToggleTypeFilter,
                        onToggleOnlyNoExtension = onToggleOnlyNoExtension,
                        onToggleShowNarrow = onToggleShowNarrow,
                        onToggleItemSelected = onToggleItemSelected,
                        onSelectAllVisible = onSelectAllVisible,
                        onMoveItem = onMoveItem,
                        onRemoveDuplicates = onRemoveDuplicates,
                        onProceedToForm = onProceedToForm,
                        modifier = Modifier.weight(1f),
                    )

                    MangaFlowStage.FORM -> MangaMetadataFormContent(
                        mode = state.mode,
                        form = state.form,
                        selectedPageCount = state.selectedItemsCount,
                        seriesPresets = seriesPresets,
                        suggestedTags = suggestedTags,
                        libraryUriString = libraryUriString,
                        formErrorMessage = state.formErrorMessage,
                        editTarget = state.editTarget,
                        onUpdateForm = onUpdateForm,
                        onApplySeriesPreset = onApplySeriesPreset,
                        onToggleSuggestedTag = onToggleSuggestedTag,
                        onChooseLibraryFolder = onChooseLibraryFolder,
                        onStartDownloadAndSave = onStartDownloadAndSave,
                        modifier = Modifier.weight(1f),
                    )

                    MangaFlowStage.DOWNLOAD_AND_SAVE -> MangaJobProgressContent(
                        state = state,
                        onRetryFailed = onRetryFailed,
                        onRetrySingle = onRetrySingle,
                        onResolveConflict = onResolveConflict,
                        onBackToForm = onBackToForm,
                        onFinishAndClose = onFinishAndClose,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
}

@Composable
private fun ScanAndPickContent(
    state: MangaCaptureUiState,
    onQuickScan: () -> Unit,
    onWholePageScan: () -> Unit,
    onStopWholePageScan: () -> Unit,
    onToggleTypeFilter: (DetectedImageType) -> Unit,
    onToggleOnlyNoExtension: () -> Unit,
    onToggleShowNarrow: () -> Unit,
    onToggleItemSelected: (String) -> Unit,
    onSelectAllVisible: (Boolean) -> Unit,
    onMoveItem: (String, String) -> Unit,
    onRemoveDuplicates: () -> Unit,
    onProceedToForm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleItems = state.visibleGridItems
    val itemBounds = remember { mutableStateMapOf<String, Rect>() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragPointerOffset by remember { mutableStateOf(Offset.Zero) }

    Column(modifier = modifier.fillMaxSize()) {
        if (state.mode == MangaCaptureMode.ZIP_IMPORT) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = stringResource(
                            R.string.zip_import_source_label,
                            state.sourceZipName.ifBlank { "archive.zip" },
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.zip_import_natural_order_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.isImportingZip) {
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        } else {
            // Scan buttons row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onQuickScan,
                    enabled = !state.isScrollingScan,
                    modifier = Modifier.testTag("manga_quick_scan_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.manga_scan_quick))
                }

                if (state.isScrollingScan) {
                    Button(
                        onClick = onStopWholePageScan,
                        modifier = Modifier.testTag("manga_stop_scan_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.manga_scan_stop))
                    }
                } else {
                    Button(
                        onClick = onWholePageScan,
                        modifier = Modifier.testTag("manga_whole_scan_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.UnfoldMore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.manga_scan_whole_page))
                    }
                }
            }

            if (state.isScrollingScan) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = stringResource(R.string.manga_scan_scrolling, state.scrollStep),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            } else if (state.isProbing) {
                val fraction = if (state.totalProbeCount > 0) {
                    state.probedCount.toFloat() / state.totalProbeCount.toFloat()
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(
                        R.string.manga_scan_probing,
                        state.probedCount,
                        state.totalProbeCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }

            // Plain explanation if page uses canvas / blob URLs / scrambled tiles
            if (state.diagnostics.hasUncapturableSignals) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                R.string.manga_scan_uncapturable_canvas_blob,
                                state.diagnostics.largeCanvasCount + state.diagnostics.tileCanvasCount,
                                state.diagnostics.blobUrlCount,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            // Byte-type filter chips + separate "URL has no file extension" toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.FilterList,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                DetectedImageType.entries.forEach { type ->
                    val count = state.scannedItems.count { it.probeDone && it.detectedType == type }
                    val label = if (type == DetectedImageType.OTHER) {
                        "${stringResource(R.string.manga_filter_other)} ($count)"
                    } else {
                        "${type.label} ($count)"
                    }
                    FilterChip(
                        selected = type in state.selectedTypes,
                        onClick = { onToggleTypeFilter(type) },
                        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
                        modifier = Modifier.testTag("filter_chip_${type.name.lowercase()}"),
                    )
                }
                FilterChip(
                    selected = state.onlyNoExtension,
                    onClick = onToggleOnlyNoExtension,
                    label = {
                        Text(
                            stringResource(R.string.manga_filter_no_ext),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    },
                    modifier = Modifier.testTag("filter_chip_no_ext"),
                )
            }
        }

        // Narrow image (<400px) banner + selection & SHA-256 dedupe toolbar
        if (state.mode == MangaCaptureMode.WEB_CAPTURE && state.hiddenNarrowCount > 0) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .clickable { onToggleShowNarrow() }
                    .testTag("narrow_toggle_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (state.showNarrowImages) {
                            Icons.Rounded.VisibilityOff
                        } else {
                            Icons.Rounded.Visibility
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (state.showNarrowImages) {
                            stringResource(R.string.manga_showing_narrow, state.hiddenNarrowCount)
                        } else {
                            stringResource(R.string.manga_hidden_narrow, state.hiddenNarrowCount)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val allVisibleSelected = visibleItems.isNotEmpty() && visibleItems.all { it.selected }
            TextButton(
                onClick = { onSelectAllVisible(!allVisibleSelected) },
                enabled = visibleItems.isNotEmpty(),
                modifier = Modifier.testTag("manga_select_all_button"),
            ) {
                Text(
                    stringResource(
                        if (allVisibleSelected) R.string.manga_deselect_all else R.string.manga_select_all,
                    ),
                )
            }

            TextButton(
                onClick = onRemoveDuplicates,
                enabled = state.scannedItems.any { it.sha256 != null },
                modifier = Modifier.testTag("manga_dedupe_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.manga_dedupe_sha256))
            }
        }

        if (visibleItems.isEmpty() &&
            !state.isScrollingScan &&
            !state.isProbing &&
            !state.isImportingZip
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (state.diagnostics.hasUncapturableSignals) {
                            stringResource(R.string.manga_scan_uncapturable_generic)
                        } else {
                            stringResource(R.string.manga_scan_empty)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("manga_thumbnail_grid"),
            ) {
                itemsIndexed(visibleItems, key = { _, item -> item.id }) { index, item ->
                    val isDragging = draggingId == item.id
                    ScannedImageGridCard(
                        index = index,
                        item = item,
                        isDragging = isDragging,
                        onToggleSelect = { onToggleItemSelected(item.id) },
                        modifier = Modifier
                            .graphicsLayer {
                                if (isDragging) {
                                    scaleX = 1.04f
                                    scaleY = 1.04f
                                    alpha = 0.85f
                                }
                            }
                            .onGloballyPositioned { coords ->
                                itemBounds[item.id] = coords.boundsInRoot()
                            }
                            .pointerInput(item.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { localOffset ->
                                        draggingId = item.id
                                        val topLeft = itemBounds[item.id]?.topLeft ?: Offset.Zero
                                        dragPointerOffset = topLeft + localOffset
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragPointerOffset += dragAmount
                                        val currentDragging = draggingId ?: return@detectDragGesturesAfterLongPress
                                        val targetEntry = itemBounds.entries.firstOrNull { (id, rect) ->
                                            id != currentDragging && rect.contains(dragPointerOffset)
                                        }
                                        if (targetEntry != null) {
                                            onMoveItem(currentDragging, targetEntry.key)
                                        }
                                    },
                                    onDragEnd = { draggingId = null },
                                    onDragCancel = { draggingId = null },
                                )
                            },
                    )
                }
            }
        }

        // Bottom summary & Next button
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = stringResource(
                        R.string.manga_selected_summary,
                        state.selectedItemsCount,
                        state.scannedItems.size,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onProceedToForm,
                    enabled = state.selectedItemsCount > 0 &&
                        !state.isScrollingScan &&
                        !state.isImportingZip,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("manga_next_form_button"),
                ) {
                    Text(stringResource(R.string.manga_next_form, state.selectedItemsCount))
                }
            }
        }
    }
}

@Composable
private fun ScannedImageGridCard(
    index: Int,
    item: ScannedImageItem,
    isDragging: Boolean,
    onToggleSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = when {
        isDragging -> MaterialTheme.colorScheme.tertiary
        item.selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    }

    val thumbnailBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = item.localProbeFile?.absolutePath,
        key2 = item.probeDone,
    ) {
        val file = item.localProbeFile
        if (file != null && file.exists() && item.detectedType.isValidImage) {
            value = withContext(Dispatchers.IO) { decodeSampledThumbnail(file, 260) }
        } else {
            value = null
        }
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(if (item.selected || isDragging) 2.dp else 1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(0.72f)
            .clickable { onToggleSelect() },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (thumbnailBitmap != null) {
                Image(
                    bitmap = thumbnailBitmap!!,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (!item.probeDone) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.BrokenImage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Order badge + drag indicator
            Surface(
                color = Color.Black.copy(alpha = 0.68f),
                shape = RoundedCornerShape(bottomEnd = 8.dp),
                modifier = Modifier.align(Alignment.TopStart),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragIndicator,
                        contentDescription = stringResource(R.string.cd_manga_reorder),
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = "#${index + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }
            }

            // Selection check badge
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (item.selected) {
                        Icons.Rounded.CheckCircle
                    } else {
                        Icons.Rounded.RadioButtonUnchecked
                    },
                    contentDescription = null,
                    tint = if (item.selected) MaterialTheme.colorScheme.primary else Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }

            // Bottom metadata badge (real byte type + width x height)
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                val metaText = buildString {
                    append(
                        if (!item.probeDone) "..."
                        else item.detectedType.label,
                    )
                    val w = item.width
                    val h = item.height
                    if (w != null && h != null) {
                        append(" • ${w}×${h}")
                    } else if (w != null) {
                        append(" • ${w}px")
                    }
                }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        }
    }
}

private fun decodeSampledThumbnail(file: File, targetSizePx: Int): ImageBitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSampleSize = 1
        while (bounds.outWidth / inSampleSize > targetSizePx * 2 ||
            bounds.outHeight / inSampleSize > targetSizePx * 2
        ) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
        }
        BitmapFactory.decodeFile(file.absolutePath, decodeOpts)?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}
