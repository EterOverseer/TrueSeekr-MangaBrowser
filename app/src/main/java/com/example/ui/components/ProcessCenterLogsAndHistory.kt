package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.process.ProcessActivityLogRecord
import com.example.process.ProcessCenterUiState
import com.example.process.ProcessJobRecord
import com.example.process.ProcessJobStatus
import com.example.process.ProcessLogFilter
import com.example.process.ProcessLogSeverity
import com.example.process.ProcessTimestampFormatter

@Composable
internal fun ProcessLogsTabContent(
    state: ProcessCenterUiState,
    compactRows: Boolean,
    onSelectFilter: (ProcessLogFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onClearJobFilter: () -> Unit,
    onToggleDebug: () -> Unit,
    onSelectLogDetail: (ProcessActivityLogRecord) -> Unit,
    onExportLogs: () -> Unit,
    onClearFinishedLogs: () -> Unit,
) {
    val filteredLogs = remember(
        state.logs,
        state.logFilter,
        state.logSearchQuery,
        state.filterByJobId,
        state.showDebugLogs,
        state.jobs,
    ) { state.filteredLogs() }

    var showClearConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = state.logSearchQuery,
            onValueChange = onSearchChange,
            singleLine = true,
            placeholder = {
                Text(
                    text = stringResource(R.string.pc_logs_search_hint),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            trailingIcon = {
                if (state.logSearchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onSearchChange("") },
                        modifier = Modifier.testTag("pc_logs_search_clear"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Clear,
                            contentDescription = stringResource(R.string.pc_action_clear_search),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("pc_logs_search_input"),
        )

        // Active job filter banner
        if (!state.filterByJobId.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Job: ${state.filterByJobId}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onClearJobFilter,
                        modifier = Modifier.testTag("pc_logs_clear_job_filter"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.pc_action_clear_job_filter),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // Scrollable filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ProcessLogFilter.entries.forEach { filter ->
                val selected = state.logFilter == filter
                FilterChip(
                    selected = selected,
                    onClick = { onSelectFilter(filter) },
                    label = {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.testTag("pc_log_filter_${filter.id.lowercase()}"),
                )
            }
        }

        // Utility actions row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = state.showDebugLogs,
                onClick = onToggleDebug,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.BugReport,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        text = stringResource(R.string.pc_logs_debug_toggle),
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
                modifier = Modifier.testTag("pc_logs_debug_toggle"),
            )
            Spacer(modifier = Modifier.weight(1f))
            IconButton(
                onClick = onExportLogs,
                modifier = Modifier.testTag("pc_logs_export_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.FileDownload,
                    contentDescription = stringResource(R.string.pc_logs_export),
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = { showClearConfirm = true },
                modifier = Modifier.testTag("pc_logs_clear_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = stringResource(R.string.pc_logs_clear_finished),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Terminal-inspired log viewer container
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp, max = 300.dp),
        ) {
            if (filteredLogs.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = stringResource(R.string.pc_logs_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(8.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compactRows) 4.dp else 6.dp),
                    modifier = Modifier.testTag("pc_logs_list"),
                ) {
                    items(
                        items = filteredLogs,
                        key = { "${it.id}_${it.timestampUtcMs}_${it.jobId}" },
                    ) { log ->
                        TerminalLogRow(
                            log = log,
                            compact = compactRows,
                            onClick = { onSelectLogDetail(log) },
                        )
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.pc_logs_clear_confirm_title)) },
            text = { Text(stringResource(R.string.pc_logs_clear_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearFinishedLogs()
                    },
                    modifier = Modifier.testTag("pc_logs_clear_confirm_ok"),
                ) {
                    Text(
                        text = stringResource(R.string.pc_action_clear),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun TerminalLogRow(
    log: ProcessActivityLogRecord,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val accentColor = severityColor(log.severity)
    val timeLabel = remember(log.timestampUtcMs) {
        ProcessTimestampFormatter.formatLocalTime(log.timestampUtcMs)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f),
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = if (compact) 5.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = timeLabel,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "[${log.severity.shortLabel}]",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = accentColor,
            )
            Text(
                text = log.operationType.label,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = log.description,
            fontFamily = FontFamily.Monospace,
            fontSize = if (compact) 11.sp else 12.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!compact && (log.fileName.isNotBlank() || log.result.isNotBlank())) {
            Text(
                text = buildString {
                    if (log.fileName.isNotBlank()) append(log.fileName)
                    if (log.fileName.isNotBlank() && log.result.isNotBlank()) append("  →  ")
                    if (log.result.isNotBlank()) append(log.result)
                },
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun ProcessHistoryTabContent(
    state: ProcessCenterUiState,
    compactRows: Boolean,
    onOpenLogsForJob: (String) -> Unit,
    onSelectHistoryDetail: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    val history = state.historyJobs
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.pc_history_count, history.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (history.isNotEmpty()) {
                TextButton(
                    onClick = { showClearConfirm = true },
                    modifier = Modifier.testTag("pc_history_clear_button"),
                ) {
                    Text(stringResource(R.string.pc_history_clear_finished))
                }
            }
        }

        if (history.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(30.dp),
                )
                Text(
                    text = stringResource(R.string.pc_history_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .testTag("pc_history_list"),
                verticalArrangement = Arrangement.spacedBy(if (compactRows) 6.dp else 8.dp),
            ) {
                items(history, key = { it.jobId }) { job ->
                    HistoryJobCard(
                        job = job,
                        compact = compactRows,
                        onOpenLogs = { onOpenLogsForJob(job.jobId) },
                        onOpenReport = { onSelectHistoryDetail(job.jobId) },
                    )
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.pc_history_clear_confirm_title)) },
            text = { Text(stringResource(R.string.pc_history_clear_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearHistory()
                    },
                    modifier = Modifier.testTag("pc_history_clear_confirm_ok"),
                ) {
                    Text(
                        text = stringResource(R.string.pc_action_clear),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun HistoryJobCard(
    job: ProcessJobRecord,
    compact: Boolean,
    onOpenLogs: () -> Unit,
    onOpenReport: () -> Unit,
) {
    val statusColor = jobStatusColor(job.status)
    val finishTime = remember(job.completedAtUtcMs, job.updatedAtUtcMs) {
        ProcessTimestampFormatter.formatLocalFull(
            if (job.completedAtUtcMs > 0L) job.completedAtUtcMs else job.updatedAtUtcMs,
        )
    }
    val durationText = remember(job.durationMs) {
        ProcessTimestampFormatter.formatDuration(job.durationMs)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.28f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenReport),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compact) 10.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = when (job.status) {
                        ProcessJobStatus.COMPLETED -> Icons.Rounded.CheckCircle
                        ProcessJobStatus.COMPLETED_WITH_WARNINGS,
                        ProcessJobStatus.CANCELLED,
                        -> Icons.Rounded.WarningAmber
                        else -> Icons.Rounded.ErrorOutline
                    },
                    contentDescription = job.status.label,
                    tint = statusColor,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = job.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "$finishTime • $durationText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${job.status.label} • OK:${job.completedItems} Fail:${job.failedItems} Skip:${job.skippedItems}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onOpenLogs,
                        modifier = Modifier.testTag("pc_history_logs_${job.jobId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = stringResource(R.string.pc_action_view_logs),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onOpenReport,
                        modifier = Modifier.testTag("pc_history_report_${job.jobId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = stringResource(R.string.pc_action_view_report),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProcessLogDetailDialog(
    log: ProcessActivityLogRecord,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = severityColor(log.severity),
                )
                Text(
                    text = "${log.severity.shortLabel} • ${log.operationType.label}",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DetailField("Timestamp (Local)", ProcessTimestampFormatter.formatLocalFull(log.timestampUtcMs))
                DetailField("Job ID", log.jobId.ifBlank { "—" }, mono = true)
                DetailField("Category", log.category.label)
                DetailField("Description", log.description)
                if (log.fileName.isNotBlank()) DetailField("File / Folder", log.fileName, mono = true)
                if (log.sourceRef.isNotBlank()) DetailField("Source", log.sourceRef, mono = true)
                if (log.destinationRef.isNotBlank()) DetailField("Destination", log.destinationRef, mono = true)
                if (log.result.isNotBlank()) DetailField("Result", log.result)
                if (log.technicalDetails.isNotBlank()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    DetailField("Technical Details", log.technicalDetails, mono = true)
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
internal fun ProcessJobReportDialog(
    job: ProcessJobRecord,
    onViewLogs: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(job.displayName) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DetailField("Job ID", job.jobId, mono = true)
                DetailField("Type", job.type.label)
                DetailField("Status", job.status.label)
                DetailField("Started", ProcessTimestampFormatter.formatLocalFull(job.startedAtUtcMs))
                if (job.completedAtUtcMs > 0L) {
                    DetailField("Finished", ProcessTimestampFormatter.formatLocalFull(job.completedAtUtcMs))
                }
                DetailField("Duration", ProcessTimestampFormatter.formatDuration(job.durationMs))
                if (job.sourceLocation.isNotBlank()) DetailField("Source", job.sourceLocation, mono = true)
                if (job.destinationLocation.isNotBlank()) DetailField("Destination", job.destinationLocation, mono = true)
                DetailField(
                    "Counts",
                    "Completed: ${job.completedItems}  •  Failed: ${job.failedItems}  •  Skipped: ${job.skippedItems}  •  Warnings: ${job.warningItems}",
                )
                if (job.errorMessage.isNotBlank()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    DetailField("Message / Warning", job.errorMessage)
                }
            }
        },
        confirmButton = {
            OutlinedButton(onClick = onViewLogs) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.pc_action_view_logs))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

@Composable
private fun DetailField(
    label: String,
    value: String,
    mono: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = if (mono) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
internal fun severityColor(severity: ProcessLogSeverity): Color = when (severity) {
    ProcessLogSeverity.SUCCESS -> Color(0xFF7EE2A8)
    ProcessLogSeverity.WARNING -> Color(0xFFFFCA61)
    ProcessLogSeverity.ERROR -> Color(0xFFFF8A93)
    ProcessLogSeverity.DEBUG -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
    ProcessLogSeverity.INFO -> MaterialTheme.colorScheme.primary
}

@Composable
internal fun jobStatusColor(status: ProcessJobStatus): Color = when (status) {
    ProcessJobStatus.COMPLETED -> Color(0xFF7EE2A8)
    ProcessJobStatus.COMPLETED_WITH_WARNINGS,
    ProcessJobStatus.PAUSE_REQUESTED,
    ProcessJobStatus.PAUSED,
    ProcessJobStatus.CANCELLED,
    ProcessJobStatus.WAITING_FOR_RESOURCE,
    ProcessJobStatus.WAITING_FOR_USER,
    ProcessJobStatus.INTERRUPTED,
    -> Color(0xFFFFCA61)
    ProcessJobStatus.FAILED,
    ProcessJobStatus.NEEDS_ATTENTION,
    ProcessJobStatus.CANCEL_REQUESTED,
    ProcessJobStatus.CANCELLING,
    -> Color(0xFFFF8A93)
    ProcessJobStatus.PENDING,
    ProcessJobStatus.RUNNING,
    ProcessJobStatus.VERIFYING,
    ProcessJobStatus.QUEUED,
    -> MaterialTheme.colorScheme.primary
}
