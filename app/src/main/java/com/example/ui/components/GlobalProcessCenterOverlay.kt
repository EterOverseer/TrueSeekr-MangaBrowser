package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
 * Floating Global Process Center overlay anchored at the bottom-right corner.
 *
 * CRITICAL GUARANTEE:
 * Hide, Minimize, Close, Back button, screen navigation, and app switching
 * NEVER cancel running background jobs. Only explicit Cancel Job may request cancellation.
 */
@Composable
fun GlobalProcessCenterOverlay(
    processCenter: GlobalProcessCenter,
    state: ProcessCenterUiState,
    settings: BrowserSettingsState,
    suppressCapsuleInReader: Boolean,
    onRequestExportLogs: () -> Unit,
    onClearFinishedLogs: () -> Unit,
    onClearFinishedHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!settings.processCenterEnabled) return

    val hasActiveOrAttention = state.runningOrQueuedCount > 0 || state.needsAttentionCount > 0
    val shouldShowCapsule = !state.isExpanded &&
        !state.isHidden &&
        (!suppressCapsuleInReader || hasActiveOrAttention) &&
        (hasActiveOrAttention || state.hasUnreadIssues || settings.processCenterShowCapsuleWhenIdle)

    val useAnimations = settings.processCenterAnimationsEnabled && settings.menuAnimationEnabled
    val glassStyle = settings.processCenterGlassStyle

    var pendingCancelJob by remember { mutableStateOf<ProcessJobRecord?>(null) }

    // Back button closes/minimizes the expanded panel WITHOUT cancelling any running job.
    BackHandler(enabled = state.isExpanded) {
        processCenter.minimizePanel()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        val maxPanelWidth = (maxWidth - 4.dp).coerceIn(280.dp, 420.dp)
        val maxPanelHeight = (maxHeight * 0.72f).coerceIn(260.dp, 580.dp)

        // Expanded Glass-style Floating Process Panel
        AnimatedVisibility(
            visible = state.isExpanded,
            enter = if (useAnimations) {
                slideInVertically(
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
                    initialOffsetY = { it / 3 },
                ) + fadeIn()
            } else {
                fadeIn()
            },
            exit = if (useAnimations) {
                slideOutVertically(targetOffsetY = { it / 3 }) + fadeOut()
            } else {
                fadeOut()
            },
            modifier = Modifier.align(Alignment.BottomEnd),
        ) {
            ExpandedProcessPanel(
                state = state,
                glassStyle = glassStyle,
                compactRows = settings.processCenterCompactRows,
                maxPanelWidth = maxPanelWidth,
                maxPanelHeight = maxPanelHeight,
                onSelectTab = { processCenter.selectTab(it) },
                onMinimize = { processCenter.minimizePanel() },
                onHide = { processCenter.hideOverlay() },
                onClose = { processCenter.closePanel() },
                onToggleJobExpand = { processCenter.toggleExpandedJob(it) },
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
                onSelectLogFilter = { processCenter.updateLogFilter(it) },
                onLogSearchChange = { processCenter.updateLogSearch(it) },
                onClearJobFilter = { processCenter.clearJobLogFilter() },
                onToggleDebug = { processCenter.toggleShowDebugLogs() },
                onSelectLogDetail = { processCenter.showLogDetail(it) },
                onSelectHistoryDetail = { processCenter.showHistoryJobDetail(it) },
                onExportLogs = onRequestExportLogs,
                onClearFinishedLogs = onClearFinishedLogs,
                onClearFinishedHistory = onClearFinishedHistory,
            )
        }

        // Minimal Floating Capsule (collapsed)
        AnimatedVisibility(
            visible = shouldShowCapsule,
            enter = if (useAnimations) scaleIn(initialScale = 0.88f) + fadeIn() else fadeIn(),
            exit = if (useAnimations) scaleOut(targetScale = 0.88f) + fadeOut() else fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd),
        ) {
            FloatingProcessCapsule(
                state = state,
                glassStyle = glassStyle,
                showCompletedCount = settings.processCenterShowCompletedInCapsule,
                onClick = {
                    val targetTab = when {
                        state.runningOrQueuedCount > 0 || state.needsAttentionCount > 0 -> ProcessPanelTab.ACTIVE
                        state.hasUnreadIssues -> ProcessPanelTab.LOGS
                        else -> ProcessPanelTab.ACTIVE
                    }
                    processCenter.expandPanel(targetTab)
                },
            )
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
private fun FloatingProcessCapsule(
    state: ProcessCenterUiState,
    glassStyle: Boolean,
    showCompletedCount: Boolean,
    onClick: () -> Unit,
) {
    val activeCount = state.runningOrQueuedCount
    val primary = state.primaryActiveJob
    val overallProgress = state.overallProgressFraction
    val containerColor = if (glassStyle) {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val borderColor = when {
        state.needsAttentionCount > 0 || state.unreadErrorCount > 0 -> Color(0xFFFF8A93).copy(alpha = 0.65f)
        state.unreadWarningCount > 0 -> Color(0xFFFFCA61).copy(alpha = 0.6f)
        activeCount > 0 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        tonalElevation = 8.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .widthIn(min = 128.dp, max = 260.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag("process_center_capsule"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(24.dp),
            ) {
                when {
                    activeCount > 0 && overallProgress != null -> {
                        CircularProgressIndicator(
                            progress = { overallProgress },
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    activeCount > 0 -> {
                        CircularProgressIndicator(
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    state.hasUnreadIssues -> {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = if (state.unreadErrorCount > 0 || state.needsAttentionCount > 0) {
                                Color(0xFFFF8A93)
                            } else {
                                Color(0xFFFFCA61)
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                val titleText = when {
                    activeCount > 1 -> stringResource(R.string.pc_capsule_active_multi, activeCount)
                    activeCount == 1 -> primary?.displayName ?: stringResource(R.string.pc_title)
                    state.needsAttentionCount > 0 -> stringResource(R.string.pc_status_needs_attention)
                    state.hasUnreadIssues -> stringResource(R.string.pc_capsule_attention)
                    showCompletedCount && state.completedCount > 0 ->
                        stringResource(R.string.pc_capsule_completed, state.completedCount)
                    else -> stringResource(R.string.pc_capsule_idle)
                }
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (activeCount > 0) {
                    val subtitleText = when {
                        overallProgress != null -> "${(overallProgress * 100f).toInt()}% • ${primary?.currentStage.orEmpty()}"
                        primary != null && primary.currentStage.isNotBlank() -> primary.currentStage
                        else -> stringResource(R.string.pc_capsule_running)
                    }
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (state.hasUnreadIssues && activeCount > 0) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            color = if (state.unreadErrorCount > 0) Color(0xFFFF8A93) else Color(0xFFFFCA61),
                            shape = CircleShape,
                        ),
                )
            }

            Icon(
                imageVector = Icons.Rounded.ExpandLess,
                contentDescription = stringResource(R.string.pc_action_expand),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ExpandedProcessPanel(
    state: ProcessCenterUiState,
    glassStyle: Boolean,
    compactRows: Boolean,
    maxPanelWidth: androidx.compose.ui.unit.Dp,
    maxPanelHeight: androidx.compose.ui.unit.Dp,
    onSelectTab: (ProcessPanelTab) -> Unit,
    onMinimize: () -> Unit,
    onHide: () -> Unit,
    onClose: () -> Unit,
    onToggleJobExpand: (String) -> Unit,
    onPauseJob: (String) -> Unit,
    onResumeJob: (String) -> Unit,
    onRequestCancelJob: (ProcessJobRecord) -> Unit,
    onOpenLogsForJob: (String) -> Unit,
    onSelectLogFilter: (com.example.process.ProcessLogFilter) -> Unit,
    onLogSearchChange: (String) -> Unit,
    onClearJobFilter: () -> Unit,
    onToggleDebug: () -> Unit,
    onSelectLogDetail: (com.example.process.ProcessActivityLogRecord) -> Unit,
    onSelectHistoryDetail: (String) -> Unit,
    onExportLogs: () -> Unit,
    onClearFinishedLogs: () -> Unit,
    onClearFinishedHistory: () -> Unit,
) {
    val bgBrush = if (glassStyle) {
        Brush.verticalGradient(
            listOf(
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
            ),
        )
    } else {
        Brush.verticalGradient(
            listOf(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                MaterialTheme.colorScheme.surfaceContainer,
            ),
        )
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        shadowElevation = 14.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        modifier = Modifier
            .width(maxPanelWidth)
            .heightIn(max = maxPanelHeight)
            .clip(RoundedCornerShape(22.dp))
            .background(bgBrush)
            .testTag("process_center_panel"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.pc_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (state.runningOrQueuedCount > 0) {
                            stringResource(R.string.pc_subtitle_active, state.runningOrQueuedCount)
                        } else {
                            stringResource(R.string.pc_subtitle_idle)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onHide,
                    modifier = Modifier.testTag("pc_panel_hide_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VisibilityOff,
                        contentDescription = stringResource(R.string.pc_action_hide),
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onMinimize,
                    modifier = Modifier.testTag("pc_panel_minimize_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = stringResource(R.string.pc_action_minimize),
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("pc_panel_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Segmented Tabs
            val tabs = listOf(
                ProcessPanelTab.ACTIVE to "${stringResource(R.string.pc_tab_active)} (${state.activeJobs.size})",
                ProcessPanelTab.LOGS to stringResource(R.string.pc_tab_logs),
                ProcessPanelTab.HISTORY to stringResource(R.string.pc_tab_history),
            )
            TabRow(
                selectedTabIndex = state.selectedTab.ordinal,
                containerColor = Color.Transparent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                tabs.forEach { (tab, label) ->
                    Tab(
                        selected = state.selectedTab == tab,
                        onClick = { onSelectTab(tab) },
                        text = {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier.testTag("pc_tab_${tab.name.lowercase()}"),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                when (state.selectedTab) {
                    ProcessPanelTab.ACTIVE -> ActiveJobsTabContent(
                        jobs = state.activeJobs,
                        expandedJobId = state.expandedJobId,
                        compactRows = compactRows,
                        onToggleExpand = onToggleJobExpand,
                        onPauseJob = onPauseJob,
                        onResumeJob = onResumeJob,
                        onRequestCancelJob = onRequestCancelJob,
                        onOpenLogsForJob = onOpenLogsForJob,
                    )

                    ProcessPanelTab.LOGS -> ProcessLogsTabContent(
                        state = state,
                        compactRows = compactRows,
                        onSelectFilter = onSelectLogFilter,
                        onSearchChange = onLogSearchChange,
                        onClearJobFilter = onClearJobFilter,
                        onToggleDebug = onToggleDebug,
                        onSelectLogDetail = onSelectLogDetail,
                        onExportLogs = onExportLogs,
                        onClearFinishedLogs = onClearFinishedLogs,
                    )

                    ProcessPanelTab.HISTORY -> ProcessHistoryTabContent(
                        state = state,
                        compactRows = compactRows,
                        onOpenLogsForJob = onOpenLogsForJob,
                        onSelectHistoryDetail = onSelectHistoryDetail,
                        onClearHistory = onClearFinishedHistory,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveJobsTabContent(
    jobs: List<ProcessJobRecord>,
    expandedJobId: String?,
    compactRows: Boolean,
    onToggleExpand: (String) -> Unit,
    onPauseJob: (String) -> Unit,
    onResumeJob: (String) -> Unit,
    onRequestCancelJob: (ProcessJobRecord) -> Unit,
    onOpenLogsForJob: (String) -> Unit,
) {
    if (jobs.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Terminal,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(30.dp),
            )
            Text(
                text = stringResource(R.string.pc_active_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.pc_hide_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            )
        }
    } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 340.dp)
                .testTag("pc_active_jobs_list"),
            verticalArrangement = Arrangement.spacedBy(if (compactRows) 6.dp else 8.dp),
        ) {
            items(jobs, key = { it.jobId }) { job ->
                ActiveJobCard(
                    job = job,
                    isExpanded = expandedJobId == job.jobId,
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
}

@Composable
private fun ActiveJobCard(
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
    val etaMs = remember(job.processedCount, job.totalItems, job.updatedAtUtcMs, job.status) {
        job.estimatedRemainingMs()
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.75f),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpand)
            .testTag("pc_job_card_${job.jobId}"),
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
                    imageVector = jobTypeIcon(job.type),
                    contentDescription = job.type.label,
                    tint = statusColor,
                    modifier = Modifier.size(20.dp),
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
                        text = job.currentFile.ifBlank { job.currentStage.ifBlank { job.status.label } },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = statusColor.copy(alpha = 0.16f),
                ) {
                    Text(
                        text = job.status.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = statusColor,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }

            // Honest progress bar (indeterminate if total is unknown — never fake %)
            if (job.status.isActive) {
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = statusColor,
                        trackColor = statusColor.copy(alpha = 0.18f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                } else {
                    LinearProgressIndicator(
                        color = statusColor,
                        trackColor = statusColor.copy(alpha = 0.18f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val countSummary = if (job.totalItems > 0) {
                    val pctText = fraction?.let { "${(it * 100f).toInt()}% • " }.orEmpty()
                    "$pctText${job.processedCount}/${job.totalItems}"
                } else {
                    job.currentStage.ifBlank { job.status.label }
                }
                Text(
                    text = countSummary,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (etaMs != null) {
                    Text(
                        text = "ETA ~${ProcessTimestampFormatter.formatDuration(etaMs)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Text(
                        text = "ID: ${job.jobId}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (job.sourceLocation.isNotBlank()) {
                        Text(
                            text = "Src: ${job.sourceLocation}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (job.destinationLocation.isNotBlank()) {
                        Text(
                            text = "Dst: ${job.destinationLocation}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "OK:${job.completedItems}  Fail:${job.failedItems}  Skip:${job.skippedItems}  Rem:${job.remainingItems}  •  ${ProcessTimestampFormatter.formatLocalTime(job.startedAtUtcMs)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (job.errorMessage.isNotBlank()) {
                        Text(
                            text = job.errorMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFF8A93),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (job.supportsPause && job.status.isActive) {
                            val isPaused = job.status == ProcessJobStatus.PAUSED ||
                                job.status == ProcessJobStatus.PAUSE_REQUESTED
                            OutlinedButton(
                                onClick = { if (isPaused) onResume() else onPause() },
                                modifier = Modifier.testTag(if (isPaused) "pc_resume_job" else "pc_pause_job"),
                            ) {
                                Icon(
                                    imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (isPaused) {
                                        stringResource(R.string.pc_action_resume)
                                    } else {
                                        stringResource(R.string.pc_action_pause)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }

                        if (job.status.isActive && !job.cancelRequested) {
                            OutlinedButton(
                                onClick = onCancel,
                                modifier = Modifier.testTag("pc_cancel_job"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Cancel,
                                    contentDescription = null,
                                    tint = Color(0xFFFF8A93),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.pc_action_cancel_job),
                                    color = Color(0xFFFF8A93),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = onViewLogs,
                            modifier = Modifier.testTag("pc_job_view_logs"),
                        ) {
                            Text(
                                text = stringResource(R.string.pc_action_view_logs),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun jobTypeIcon(type: ProcessJobType): ImageVector = when (type) {
    ProcessJobType.SCAN, ProcessJobType.VALIDATION -> Icons.Rounded.Search
    ProcessJobType.COMPARE -> Icons.Rounded.CompareArrows
    ProcessJobType.DELETE -> Icons.Rounded.DeleteOutline
    ProcessJobType.MOVE, ProcessJobType.MOVE_FAILED_FILES -> Icons.Rounded.DriveFileMove
    ProcessJobType.CAS -> Icons.Rounded.CreateNewFolder
    ProcessJobType.CBZ_CONVERSION -> Icons.Rounded.FolderCopy
    ProcessJobType.RE_FORMATTED -> Icons.Rounded.AutoFixHigh
    ProcessJobType.RE_FIX -> Icons.Rounded.Build
    ProcessJobType.EXPORT -> Icons.Rounded.SaveAlt
    ProcessJobType.IMPORT -> Icons.Rounded.UploadFile
}
