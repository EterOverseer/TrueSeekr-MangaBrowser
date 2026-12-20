package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.prefs.BrowserSettingsState
import com.example.process.GlobalProcessCenter
import com.example.process.ProcessCenterUiState
import com.example.process.ProcessJobRecord
import com.example.process.ProcessJobStatus
import com.example.process.ProcessJobType
import com.example.process.ProcessPanelTab
import com.example.process.ProcessTimestampFormatter

/**
 * Dedicated full-screen Process Center destination integrated into Browser Bottom Navigation.
 * Reuses the existing GlobalProcessCenter engine, Room tables, logs, history, and foreground service.
 *
 * CRITICAL GUARANTEE:
 * Navigating back or closing this screen NEVER cancels or pauses any background job.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcessCenterScreen(
    processCenter: GlobalProcessCenter,
    state: ProcessCenterUiState,
    settings: BrowserSettingsState,
    onClose: () -> Unit,
    onRequestExportLogs: () -> Unit,
    onClearFinishedLogs: () -> Unit,
    onClearFinishedHistory: () -> Unit,
) {
    BackHandler(onBack = onClose)

    var pendingCancelJob by remember { mutableStateOf<ProcessJobRecord?>(null) }
    val compactRows = settings.processCenterCompactRows

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .testTag("process_center_screen"),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
            ) {
                // Header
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
                            .testTag("pc_screen_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.pc_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val runningCount = state.runningJobs.size
                        val queuedCount = state.queuedJobs.size
                        val subtitle = buildString {
                            if (runningCount > 0) {
                                append(stringResource(R.string.pc_subtitle_active, runningCount))
                            } else {
                                append(stringResource(R.string.pc_subtitle_idle))
                            }
                            if (queuedCount > 0) {
                                append(" • ")
                                append(stringResource(R.string.pc_tab_queue))
                                append(": ")
                                append(queuedCount)
                            }
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // 4 Tabs: Active, Queue, Logs, History
                val tabs = listOf(
                    ProcessPanelTab.ACTIVE to "${stringResource(R.string.pc_tab_active)} (${state.runningJobs.size})",
                    ProcessPanelTab.QUEUE to "${stringResource(R.string.pc_tab_queue)} (${state.queuedJobs.size})",
                    ProcessPanelTab.LOGS to stringResource(R.string.pc_tab_logs),
                    ProcessPanelTab.HISTORY to "${stringResource(R.string.pc_tab_history)} (${state.historyJobs.size})",
                )
                val selectedIndex = tabs.indexOfFirst { it.first == state.selectedTab }.coerceAtLeast(0)
                PrimaryScrollableTabRow(
                    selectedTabIndex = selectedIndex,
                    containerColor = MaterialTheme.colorScheme.background,
                    edgePadding = 8.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    tabs.forEach { (tab, label) ->
                        Tab(
                            selected = state.selectedTab == tab,
                            onClick = { processCenter.selectTab(tab) },
                            text = {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                )
                            },
                            modifier = Modifier.testTag("pc_tab_${tab.name.lowercase()}"),
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    when (state.selectedTab) {
                        ProcessPanelTab.ACTIVE -> ProcessJobsListSection(
                            jobs = state.runningJobs,
                            emptyIcon = Icons.Rounded.Terminal,
                            emptyText = stringResource(R.string.pc_active_empty),
                            expandedJobId = state.expandedJobId,
                            compactRows = compactRows,
                            listTestTag = "pc_active_jobs_list",
                            onToggleExpand = { processCenter.toggleExpandedJob(it) },
                            onPauseJob = { processCenter.requestPause(it) },
                            onResumeJob = { processCenter.requestResume(it) },
                            onRequestCancelJob = { job ->
                                if (job.isDestructive || job.totalItems > 1) {
                                    pendingCancelJob = job
                                } else {
                                    processCenter.requestCancel(job.jobId)
                                }
                            },
                            onOpenLogsForJob = { processCenter.openLogsForJob(it) },
                        )

                        ProcessPanelTab.QUEUE -> ProcessJobsListSection(
                            jobs = state.queuedJobs,
                            emptyIcon = Icons.Rounded.HourglassTop,
                            emptyText = stringResource(R.string.pc_queue_empty),
                            expandedJobId = state.expandedJobId,
                            compactRows = compactRows,
                            listTestTag = "pc_queue_jobs_list",
                            onToggleExpand = { processCenter.toggleExpandedJob(it) },
                            onPauseJob = { processCenter.requestPause(it) },
                            onResumeJob = { processCenter.requestResume(it) },
                            onRequestCancelJob = { job ->
                                if (job.isDestructive || job.totalItems > 1) {
                                    pendingCancelJob = job
                                } else {
                                    processCenter.requestCancel(job.jobId)
                                }
                            },
                            onOpenLogsForJob = { processCenter.openLogsForJob(it) },
                        )

                        ProcessPanelTab.LOGS -> ProcessLogsTabContent(
                            state = state,
                            compactRows = compactRows,
                            onSelectFilter = { processCenter.updateLogFilter(it) },
                            onSearchChange = { processCenter.updateLogSearch(it) },
                            onClearJobFilter = { processCenter.clearJobLogFilter() },
                            onToggleDebug = { processCenter.toggleShowDebugLogs() },
                            onSelectLogDetail = { processCenter.showLogDetail(it) },
                            onExportLogs = onRequestExportLogs,
                            onClearFinishedLogs = onClearFinishedLogs,
                        )

                        ProcessPanelTab.HISTORY -> ProcessHistoryTabContent(
                            state = state,
                            compactRows = compactRows,
                            onOpenLogsForJob = { processCenter.openLogsForJob(it) },
                            onSelectHistoryDetail = { processCenter.showHistoryJobDetail(it) },
                            onClearHistory = onClearFinishedHistory,
                        )
                    }
                }
            }
        }
    }

    pendingCancelJob?.let { targetJob ->
        AlertDialog(
            onDismissRequest = { pendingCancelJob = null },
            title = { Text(stringResource(R.string.pc_cancel_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.pc_cancel_confirm_body,
                        targetJob.displayName,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingCancelJob = null
                        processCenter.requestCancel(targetJob.jobId)
                    },
                    modifier = Modifier.testTag("pc_cancel_confirm_ok"),
                ) {
                    Text(
                        text = stringResource(R.string.pc_action_cancel_job),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCancelJob = null }) {
                    Text(stringResource(R.string.pc_action_keep_running))
                }
            },
        )
    }

    state.selectedLogDetail?.let { log ->
        ProcessLogDetailDialog(
            log = log,
            onDismiss = { processCenter.showLogDetail(null) },
        )
    }

    state.selectedHistoryJobId?.let { jobId ->
        val job = state.jobs.firstOrNull { it.jobId == jobId }
        if (job != null) {
            ProcessJobReportDialog(
                job = job,
                onViewLogs = {
                    processCenter.showHistoryJobDetail(null)
                    processCenter.openLogsForJob(job.jobId)
                },
                onDismiss = { processCenter.showHistoryJobDetail(null) },
            )
        }
    }
}

@Composable
private fun ProcessJobsListSection(
    jobs: List<ProcessJobRecord>,
    emptyIcon: ImageVector,
    emptyText: String,
    expandedJobId: String?,
    compactRows: Boolean,
    listTestTag: String,
    onToggleExpand: (String) -> Unit,
    onPauseJob: (String) -> Unit,
    onResumeJob: (String) -> Unit,
    onRequestCancelJob: (ProcessJobRecord) -> Unit,
    onOpenLogsForJob: (String) -> Unit,
) {
    if (jobs.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag(listTestTag),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = emptyIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.size(40.dp),
                )
                Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag(listTestTag),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(if (compactRows) 8.dp else 12.dp),
    ) {
        items(jobs, key = { it.jobId }) { job ->
            val isExpanded = expandedJobId == job.jobId
            ProcessJobCard(
                job = job,
                isExpanded = isExpanded,
                compact = compactRows,
                onToggleExpand = { onToggleExpand(job.jobId) },
                onPause = { onPauseJob(job.jobId) },
                onResume = { onResumeJob(job.jobId) },
                onCancel = { onRequestCancelJob(job) },
                onViewLogs = { onOpenLogsForJob(job.jobId) },
            )
        }
    }
}

@Composable
private fun ProcessJobCard(
    job: ProcessJobRecord,
    isExpanded: Boolean,
    compact: Boolean,
    onToggleExpand: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onViewLogs: () -> Unit,
) {
    val statusColor = jobStatusColor(job.status)
    val fraction = job.effectiveProgressFraction
    val pad = if (compact) 10.dp else 14.dp

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pc_job_card_${job.jobId}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(pad),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = statusColor.copy(alpha = 0.16f),
                ) {
                    Box(
                        modifier = Modifier.padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = jobTypeIcon(job.type),
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = job.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(job.status.label)
                            if (job.currentStage.isNotBlank()) {
                                append(" • ")
                                append(job.currentStage)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (fraction != null) {
                    Text(
                        text = "${(fraction * 100f).toInt()}%",
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (job.status.isActive && job.status != ProcessJobStatus.QUEUED) {
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = statusColor,
                        trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                } else {
                    LinearProgressIndicator(
                        color = statusColor,
                        trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                }
            }

            if (job.totalItems > 0 || job.currentFile.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = job.currentFile.ifBlank { job.type.label },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (job.totalItems > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${job.processedCount}/${job.totalItems}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    if (job.sourceLocation.isNotBlank()) {
                        Text(
                            text = "Source: ${job.sourceLocation}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (job.destinationLocation.isNotBlank()) {
                        Text(
                            text = "Target: ${job.destinationLocation}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "OK: ${job.completedItems} • Skip: ${job.skippedItems} • Fail: ${job.failedItems}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = ProcessTimestampFormatter.formatDuration(job.durationMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (job.errorMessage.isNotBlank()) {
                        Text(
                            text = job.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFF8A93),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(
                            onClick = onViewLogs,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.pc_tab_logs))
                        }
                        if (job.supportsPause && job.status == ProcessJobStatus.RUNNING) {
                            OutlinedButton(
                                onClick = onPause,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.pc_action_pause))
                            }
                        }
                        if (job.supportsPause && job.status == ProcessJobStatus.PAUSED) {
                            OutlinedButton(
                                onClick = onResume,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.pc_action_resume))
                            }
                        }
                        if (job.status.isActive && job.status != ProcessJobStatus.CANCEL_REQUESTED && job.status != ProcessJobStatus.CANCELLING) {
                            OutlinedButton(
                                onClick = onCancel,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Cancel,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.pc_action_cancel_job),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun jobTypeIcon(type: ProcessJobType): ImageVector = when (type) {
    ProcessJobType.SCAN -> Icons.Rounded.Search
    ProcessJobType.COMPARE -> Icons.AutoMirrored.Rounded.CompareArrows
    ProcessJobType.DELETE -> Icons.Rounded.DeleteOutline
    ProcessJobType.MOVE, ProcessJobType.MOVE_FAILED_FILES -> Icons.AutoMirrored.Rounded.DriveFileMove
    ProcessJobType.CAS -> Icons.Rounded.CreateNewFolder
    ProcessJobType.CBZ_CONVERSION -> Icons.Rounded.FolderCopy
    ProcessJobType.RE_FORMATTED -> Icons.Rounded.AutoFixHigh
    ProcessJobType.RE_FIX -> Icons.Rounded.Build
    ProcessJobType.EXPORT -> Icons.Rounded.SaveAlt
    ProcessJobType.IMPORT -> Icons.Rounded.UploadFile
    ProcessJobType.VALIDATION -> Icons.Rounded.Search
    ProcessJobType.MANGA_IMAGE_ENHANCEMENT -> Icons.Rounded.AutoAwesome
}
