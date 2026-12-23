package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.manga.AutoSelectConfidence
import com.example.manga.CbzDuplicateEngine
import com.example.manga.CompareAndDeleteUiState
import com.example.manga.CompareFilter
import com.example.manga.CompareMatchItem
import com.example.manga.DuplicateCategory
import com.example.manga.DuplicateGroup
import com.example.manga.DuplicateManagerTab
import com.example.manga.DuplicateScannerUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DuplicateScannerDialog(
    state: DuplicateScannerUiState,
    compareState: CompareAndDeleteUiState = CompareAndDeleteUiState(),
    onDismiss: () -> Unit,
    onRescan: () -> Unit,
    onCancelScan: () -> Unit = {},
    onSelectTab: (DuplicateManagerTab) -> Unit = {},
    onSelectCategoryFilter: (DuplicateCategory?) -> Unit = {},
    onAutoSelect: () -> Unit = {},
    onClearSelection: () -> Unit = {},
    onKeepItem: (String, DuplicateGroup) -> Unit = { _, _ -> },
    onToggleDeleteSelection: (String, DuplicateGroup) -> Unit,
    onOpenPreview: (DuplicateGroup) -> Unit = {},
    onDismissPreview: () -> Unit = {},
    onConfirmDeleteSelected: () -> Unit,
    onDismissDeleteSummary: () -> Unit,
    // Embedded Compare & Delete callbacks (consolidated inside Duplicate Manager)
    onCompareStartOrRescan: () -> Unit = {},
    onCompareSelectFilter: (CompareFilter) -> Unit = {},
    onCompareToggleSelect: (CompareMatchItem) -> Unit = {},
    onCompareToggleSelectAllExact: () -> Unit = {},
    onComparePreviewItem: (CompareMatchItem) -> Unit = {},
    onCompareDismissPreview: () -> Unit = {},
    onCompareRequestDelete: () -> Unit = {},
    onCompareConfirmDelete: () -> Unit = {},
    onCompareDismissDeleteConfirm: () -> Unit = {},
    onCompareDismissDeleteSummary: () -> Unit = {},
    onCompareCancelActive: () -> Unit = {},
) {
    BackHandler { onDismiss() }
    var showConfirmDelete by remember { mutableStateOf(false) }

    if (showConfirmDelete) {
        AlertDialog(
            onDismissRequest = { showConfirmDelete = false },
            title = { Text("Delete ${state.selectedForDeletionIds.size} Selected File(s)?") },
            text = {
                Text(
                    "Each selected file will be revalidated against its scanned SHA-256 and size before deletion. " +
                        "Only files inside CBZ Converter Path can be deleted, and at least one copy per group is preserved.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDelete = false
                        onConfirmDeleteSelected()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("dup_manager_confirm_delete_button"),
                ) {
                    Text("Delete Selected")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmDelete = false },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    state.deleteSummary?.let { summary ->
        AlertDialog(
            onDismissRequest = onDismissDeleteSummary,
            title = { Text("Duplicate Manager Summary") },
            text = {
                Text(
                    "Deleted ${summary.deletedCount} file(s), reclaimed ${CbzDuplicateEngine.formatBytes(summary.reclaimedBytes)}, failed ${summary.failedCount}.",
                )
            },
            confirmButton = {
                TextButton(onClick = onDismissDeleteSummary) {
                    Text("Close")
                }
            },
        )
    }

    state.previewGroup?.let { group ->
        val rec = state.recommendations[group.id]
        AlertDialog(
            onDismissRequest = onDismissPreview,
            title = { Text("Compare Group • ${group.category.label}") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(group.reason, style = MaterialTheme.typography.bodySmall)
                    if (group.editionDifferenceSummary.isNotBlank()) {
                        Text(
                            "Differences: ${group.editionDifferenceSummary}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    if (rec != null) {
                        Text(
                            "${rec.confidence.label}: ${rec.reason}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (rec.requiresManualReview) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                    }
                    HorizontalDivider()
                    group.items.forEach { item ->
                        val score = rec?.scores?.get(item.id)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    item.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    item.displayLocation,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "${item.fileFormat} • ${CbzDuplicateEngine.formatBytes(item.sizeBytes)} • " +
                                        "${item.pageCount} pages" +
                                        (if (item.dimensionsLabel.isNotBlank()) " • ${item.dimensionsLabel}" else "") +
                                        (if (item.hasComicInfo) " • ComicInfo" else ""),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                if (score != null) {
                                    Text(
                                        "Score: ${score.totalScore}/105 (Integrity ${score.integrityScore}, Pages ${score.completenessScore}, Res ${score.resolutionScore}, Read ${score.readabilityScore}, Meta ${score.metadataScore}, Size ${score.sizeScore})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    "SHA-256: ${item.sha256.take(16)}…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissPreview) {
                    Text("Close")
                }
            },
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .testTag("duplicate_scanner_dialog"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding(),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.FindInPage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 6.dp).size(22.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                ) {
                    Text(
                        text = "Duplicate Manager",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.rootDisplayName.ifBlank { "CBZ Converter Path" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (state.activeTab == DuplicateManagerTab.DUPLICATES_IN_PATH) {
                    IconButton(
                        onClick = onRescan,
                        enabled = !state.isScanning && !state.isDeleting,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dup_manager_rescan_button"),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Rescan")
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("dup_manager_close_button"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close / Run in Background")
                }
            }

            // Consolidated tabs: Duplicates inside CBZ Converter Path + Source↔CBZ Compare & Delete
            TabRow(selectedTabIndex = state.activeTab.ordinal) {
                Tab(
                    selected = state.activeTab == DuplicateManagerTab.DUPLICATES_IN_PATH,
                    onClick = { onSelectTab(DuplicateManagerTab.DUPLICATES_IN_PATH) },
                    text = { Text("Duplicates (${state.groups.size})") },
                    modifier = Modifier.testTag("dup_manager_tab_duplicates"),
                )
                Tab(
                    selected = state.activeTab == DuplicateManagerTab.COMPARE_WITH_LIBRARY,
                    onClick = { onSelectTab(DuplicateManagerTab.COMPARE_WITH_LIBRARY) },
                    text = { Text("Compare & Delete") },
                    modifier = Modifier.testTag("dup_manager_tab_compare"),
                )
            }

            if (state.activeTab == DuplicateManagerTab.COMPARE_WITH_LIBRARY) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    CompareAndDeleteScreen(
                        state = compareState,
                        isBackEnabled = false,
                        onClose = { onSelectTab(DuplicateManagerTab.DUPLICATES_IN_PATH) },
                        onRescan = onCompareStartOrRescan,
                        onSelectFilter = onCompareSelectFilter,
                        onToggleSelectItem = onCompareToggleSelect,
                        onToggleSelectAllExact = onCompareToggleSelectAllExact,
                        onPreviewItem = onComparePreviewItem,
                        onDismissPreview = onCompareDismissPreview,
                        onRequestDelete = onCompareRequestDelete,
                        onConfirmDelete = onCompareConfirmDelete,
                        onDismissDeleteConfirm = onCompareDismissDeleteConfirm,
                        onDismissDeleteSummary = onCompareDismissDeleteSummary,
                        onCancelActive = onCompareCancelActive,
                    )
                }
                return@Column
            }

            // Category filter chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(
                        selected = state.activeCategoryFilter == null,
                        onClick = { onSelectCategoryFilter(null) },
                        label = { Text("All (${state.groups.size})") },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
                item {
                    FilterChip(
                        selected = state.activeCategoryFilter == DuplicateCategory.CONFIRMED_DUPLICATE,
                        onClick = { onSelectCategoryFilter(DuplicateCategory.CONFIRMED_DUPLICATE) },
                        label = { Text("Confirmed (${state.confirmedGroupsCount})") },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
                item {
                    FilterChip(
                        selected = state.activeCategoryFilter == DuplicateCategory.PROBABLE_DUPLICATE,
                        onClick = { onSelectCategoryFilter(DuplicateCategory.PROBABLE_DUPLICATE) },
                        label = { Text("Probable (${state.probableGroupsCount})") },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
                item {
                    FilterChip(
                        selected = state.activeCategoryFilter == DuplicateCategory.DIFFERENT_EDITION,
                        onClick = { onSelectCategoryFilter(DuplicateCategory.DIFFERENT_EDITION) },
                        label = { Text("Editions (${state.differentEditionCount})") },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
                item {
                    FilterChip(
                        selected = state.activeCategoryFilter == DuplicateCategory.SIMILAR_FILENAME_ONLY,
                        onClick = { onSelectCategoryFilter(DuplicateCategory.SIMILAR_FILENAME_ONLY) },
                        label = { Text("Name Only (${state.similarNameOnlyCount})") },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
            }

            // Auto Select & Clear controls
            if (!state.isScanning && state.groups.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = onAutoSelect,
                        enabled = !state.isDeleting,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("dup_manager_auto_select_button"),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Auto Select")
                    }
                    OutlinedButton(
                        onClick = onClearSelection,
                        enabled = state.selectedForDeletionIds.isNotEmpty() || state.manualKeepIds.isNotEmpty(),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("dup_manager_clear_selection_button"),
                    ) {
                        Icon(Icons.Rounded.ClearAll, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Clear")
                    }
                }
                if (state.autoSelectStatusText.isNotBlank()) {
                    Text(
                        text = state.autoSelectStatusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                    )
                }
            }

            when {
                state.isScanning -> {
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
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val progress = if (state.totalToScan > 0) {
                                (state.scannedCount.toFloat() / state.totalToScan.toFloat()).coerceIn(0f, 1f)
                            } else {
                                null
                            }
                            if (progress != null) {
                                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Text(
                                text = state.currentStage.ifBlank { "Scanning CBZ Converter Path…" },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (state.currentFolder.isNotBlank()) {
                                Text(
                                    text = "Folder: ${state.currentFolder}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (state.currentFileName.isNotBlank()) {
                                Text(
                                    text = state.currentFileName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "Scanning runs in Process Center — you can close this screen and return anytime.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = onCancelScan,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Cancel Scan")
                                }
                                Button(
                                    onClick = onDismiss,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Run in Background")
                                }
                            }
                        }
                    }
                }

                state.errorMessage != null -> {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = state.errorMessage,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }

                state.filteredGroups.isEmpty() -> {
                    val awaitingActivation = state.scannedCount == 0 &&
                        state.totalToScan == 0 && state.currentStage.isBlank() &&
                        state.errorMessage == null
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (awaitingActivation) {
                                    "Duplicate scan is inactive. Activate it when you are ready."
                                } else {
                                    "No matching duplicate groups found."
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (state.reusedFromCacheCount > 0) {
                                Text(
                                    text = "Scanned ${state.scannedCount} files (${state.reusedFromCacheCount} reused from cache).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Button(
                                onClick = onRescan,
                                enabled = !state.isScanning && !state.isDeleting,
                                modifier = Modifier.testTag("dup_manager_activate_button"),
                            ) {
                                Text(if (awaitingActivation) "Activate Duplicate Scan" else "Scan Again")
                            }
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        items(state.filteredGroups, key = { it.id }) { group ->
                            val rec = state.recommendations[group.id]
                            val isConfirmed = group.category == DuplicateCategory.CONFIRMED_DUPLICATE
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (isConfirmed) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                    } else {
                                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
                                    },
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = if (isConfirmed) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = if (isConfirmed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = group.category.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (rec != null) {
                                            Text(
                                                text = rec.confidence.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (rec.confidence == AutoSelectConfidence.MANUAL_REVIEW) {
                                                    MaterialTheme.colorScheme.tertiary
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                },
                                            )
                                        }
                                    }
                                    Text(
                                        text = group.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (rec != null && rec.reason.isNotBlank()) {
                                        Text(
                                            text = rec.reason,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    group.items.forEach { item ->
                                        val checkedDelete = item.id in state.selectedForDeletionIds
                                        val isRecommendedKeep = rec?.recommendedKeepId == item.id
                                        val isManualKeep = item.id in state.manualKeepIds
                                        val itemScore = rec?.scores?.get(item.id)
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = when {
                                                checkedDelete -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                                                isRecommendedKeep || isManualKeep -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                                else -> MaterialTheme.colorScheme.surface
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onToggleDeleteSelection(item.id, group) },
                                        ) {
                                            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Checkbox(
                                                        checked = checkedDelete,
                                                        onCheckedChange = { onToggleDeleteSelection(item.id, group) },
                                                        modifier = Modifier.minimumInteractiveComponentSize(),
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = item.displayName,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.Medium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        Text(
                                                            text = "${item.fileFormat} • ${CbzDuplicateEngine.formatBytes(item.sizeBytes)} • ${item.pageCount} pages" +
                                                                (if (item.dimensionsLabel.isNotBlank()) " • ${item.dimensionsLabel}" else "") +
                                                                (if (itemScore != null) " • ${itemScore.totalScore} pts" else ""),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.FolderOpen,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(13.dp),
                                                            )
                                                            Spacer(modifier = Modifier.width(4.dp))
                                                            Text(
                                                                text = item.displayLocation,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.primary,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        }
                                                    }
                                                    TextButton(
                                                        onClick = { onKeepItem(item.id, group) },
                                                        modifier = Modifier.minimumInteractiveComponentSize(),
                                                    ) {
                                                        Text(
                                                            text = when {
                                                                checkedDelete -> "DELETE"
                                                                isRecommendedKeep || isManualKeep -> "KEEP"
                                                                else -> "Keep"
                                                            },
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (checkedDelete) {
                                                                MaterialTheme.colorScheme.error
                                                            } else {
                                                                MaterialTheme.colorScheme.primary
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        TextButton(
                                            onClick = { onOpenPreview(group) },
                                            modifier = Modifier.minimumInteractiveComponentSize(),
                                        ) {
                                            Icon(Icons.Rounded.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Preview / Compare")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.selectedForDeletionIds.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onClearSelection,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text("Clear")
                        }
                        Button(
                            onClick = { showConfirmDelete = true },
                            enabled = !state.isDeleting,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            modifier = Modifier
                                .weight(1.6f)
                                .heightIn(min = 48.dp)
                                .testTag("dup_manager_delete_selected_button"),
                        ) {
                            Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Delete Selected (${state.selectedForDeletionIds.size})")
                        }
                    }
                }
            }
        }
    }
}
