package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.manga.enhancer.DeviceCapabilityReport
import com.example.manga.enhancer.EnhancementCandidate
import com.example.manga.enhancer.EnhancementConfig
import com.example.manga.enhancer.EnhancementEngineId
import com.example.manga.enhancer.EnhancementEngineRegistry
import com.example.manga.enhancer.EnhancementJobPhase
import com.example.manga.enhancer.EnhancementOutputFormat
import com.example.manga.enhancer.EnhancementPreset
import com.example.manga.enhancer.MangaEnhancerUiState
import com.example.manga.enhancer.ModelCompatibilityStatus
import com.example.manga.enhancer.ModelDownloadStatus
import com.example.manga.enhancer.ModelListItemState
import com.example.manga.formatBytes
import com.example.ui.theme.EnhancerPurple
import com.example.ui.theme.EnhancerPurpleContainer
import com.example.ui.theme.EnhancerPurpleLight
import com.example.ui.theme.EnhancerVerificationBlue

/**
 * Full-screen Enhancement Center integrated with TrueSeekr Browser's Global Process Center,
 * persistent workspace, offline model manager, hardware capability detection, and explicit
 * approval-gated CBZ replacement flow.
 *
 * Closing this screen NEVER cancels running background enhancement jobs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnhancementCenterScreen(
    state: MangaEnhancerUiState,
    onClose: () -> Unit,
    onRefreshCapabilities: () -> Unit,
    onSelectPreset: (EnhancementPreset) -> Unit,
    onSelectEngine: (EnhancementEngineId) -> Unit,
    onSelectModel: (String) -> Unit,
    onUpdateConfig: ((EnhancementConfig) -> EnhancementConfig) -> Unit,
    onDownloadModel: (String) -> Unit,
    onPauseModelDownload: (String) -> Unit,
    onCancelModelDownload: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onStartEnhancement: () -> Unit,
    onCancelCandidateJob: (String) -> Unit,
    onOpenPreview: (EnhancementCandidate) -> Unit,
    onDismissPreview: () -> Unit,
    onApproveReplace: (EnhancementCandidate) -> Unit,
    onKeepOriginal: (EnhancementCandidate) -> Unit,
    onDismissCandidate: (String) -> Unit,
    onOpenProcessCenter: () -> Unit,
    onDismissStatusMessage: () -> Unit = {},
) {
    BackHandler(onBack = onClose)
    var pendingReplaceCandidate by remember { mutableStateOf<EnhancementCandidate?>(null) }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .testTag("enhancement_center_screen"),
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp),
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
                            .testTag("enhancer_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = EnhancerPurple,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.enhancer_title),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.enhancer_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(
                        onClick = onOpenProcessCenter,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("enhancer_open_process_center_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.enhancer_open_process_center),
                            color = EnhancerPurpleLight,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Status toast banner
                    state.statusMessage?.let { msg ->
                        item(key = "status_banner") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = EnhancerPurpleContainer,
                                border = BorderStroke(1.dp, EnhancerPurple.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = onDismissStatusMessage,
                                        modifier = Modifier.minimumInteractiveComponentSize(),
                                    ) {
                                        Text("OK", color = EnhancerPurpleLight)
                                    }
                                }
                            }
                        }
                    }

                    // Active Job Progress Banner
                    if (state.isEnhancing) {
                        item(key = "active_job") {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = EnhancerPurpleContainer,
                                border = BorderStroke(1.dp, EnhancerPurple),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("enhancer_active_progress_card"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = EnhancerPurpleLight,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = state.activeStageText.ifBlank { "Enhancing CBZ…" },
                                            style = MaterialTheme.typography.titleSmall,
                                            color = EnhancerPurpleLight,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (state.queuedCount > 0) {
                                            Text(
                                                text = "Queue: ${state.queuedCount}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    if (state.activeJobProgressTotal > 0) {
                                        LinearProgressIndicator(
                                            progress = {
                                                (state.activeJobProgressCompleted.toFloat() /
                                                    state.activeJobProgressTotal.toFloat()).coerceIn(0f, 1f)
                                            },
                                            color = EnhancerPurple,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            color = EnhancerPurple,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    Text(
                                        text = "Runs safely in the background. Closing this screen never cancels active jobs.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    // Selected CBZ Queue Starter & Storage Preflight
                    if (state.selectedChapters.isNotEmpty()) {
                        item(key = "selected_chapters_card") {
                            val totalBytes = state.selectedChapters.sumOf { it.sizeBytes }
                            val preflight = state.storagePreflight
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, EnhancerPurple.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("enhancer_selected_chapters_card"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Selected: ${state.selectedChapters.size} CBZ (${formatBytes(totalBytes)})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    preflight?.let { pf ->
                                        Text(
                                            text = pf.warningMessage ?: pf.breakdownSummary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (pf.sufficient) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            },
                                        )
                                    }
                                    val engineAvail = state.activeEngineAvailability
                                    if (!engineAvail.available) {
                                        Text(
                                            text = engineAvail.reason,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                    Button(
                                        onClick = onStartEnhancement,
                                        enabled = (preflight?.sufficient != false) && engineAvail.available,
                                        colors = ButtonDefaults.buttonColors(containerColor = EnhancerPurple),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("enhancer_start_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.enhancer_start_button, state.selectedChapters.size),
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Device Capabilities Card
                    item(key = "capabilities_card") {
                        CapabilitiesCard(
                            capabilities = state.capabilities,
                            workspaceBytes = state.workspaceStorageBytes,
                            modelBytes = state.modelStorageBytes,
                            onRefresh = onRefreshCapabilities,
                        )
                    }

                    // Presets & Settings Card
                    item(key = "presets_card") {
                        PresetsAndSettingsCard(
                            config = state.config,
                            onSelectPreset = onSelectPreset,
                            onSelectEngine = onSelectEngine,
                            onUpdateConfig = onUpdateConfig,
                        )
                    }

                    // Engines & Model Manager Card
                    item(key = "models_header") {
                        Text(
                            text = stringResource(R.string.enhancer_models_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    items(state.modelItems, key = { it.spec.modelId }) { item ->
                        ModelCard(
                            item = item,
                            onSelect = { onSelectModel(item.spec.modelId) },
                            onDownload = { onDownloadModel(item.spec.modelId) },
                            onPause = { onPauseModelDownload(item.spec.modelId) },
                            onCancel = { onCancelModelDownload(item.spec.modelId) },
                            onDelete = { onDeleteModel(item.spec.modelId) },
                        )
                    }

                    // Queue & Candidates awaiting approval
                    item(key = "candidates_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.enhancer_queue_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            if (state.awaitingApprovalCount > 0) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = EnhancerVerificationBlue.copy(alpha = 0.18f),
                                ) {
                                    Text(
                                        text = "${state.awaitingApprovalCount} awaiting approval",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EnhancerVerificationBlue,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (state.candidates.isEmpty()) {
                        item(key = "candidates_empty") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "No enhancement jobs yet. Select CBZ chapters in Manga Library using Multi-select → Enhance.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                    } else {
                        items(state.candidates, key = { it.candidateId }) { cand ->
                            CandidateCard(
                                candidate = cand,
                                onPreview = { onOpenPreview(cand) },
                                onCancel = { onCancelCandidateJob(cand.candidateId) },
                                onKeepOriginal = { onKeepOriginal(cand) },
                                onRequestReplace = { pendingReplaceCandidate = cand },
                                onDismiss = { onDismissCandidate(cand.candidateId) },
                            )
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    // Real Interactive Before/After Comparison Preview Dialog
    state.previewCandidate?.let { previewTarget ->
        MangaEnhancementPreviewDialog(
            candidate = previewTarget,
            onDismiss = onDismissPreview,
            onRequestReplace = { pendingReplaceCandidate = previewTarget },
            onKeepOriginal = { onKeepOriginal(previewTarget) },
        )
    }

    // Mandatory Explicit User Approval Confirmation Dialog before Replacing Original
    pendingReplaceCandidate?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingReplaceCandidate = null },
            title = { Text(stringResource(R.string.enhancer_replace_confirm_title)) },
            text = {
                Text(stringResource(R.string.enhancer_replace_confirm_body, target.fileName))
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingReplaceCandidate = null
                        onApproveReplace(target)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EnhancerPurple),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("enhancer_replace_confirm_button"),
                ) {
                    Text(stringResource(R.string.enhancer_replace_original), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingReplaceCandidate = null },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun CapabilitiesCard(
    capabilities: DeviceCapabilityReport?,
    workspaceBytes: Long,
    modelBytes: Long,
    onRefresh: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("enhancer_capabilities_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = EnhancerPurple,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.enhancer_capabilities_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("enhancer_refresh_capabilities"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh capabilities")
                }
            }
            if (capabilities == null) {
                Text(
                    text = "Scanning hardware, Vulkan, RAM & thermal state…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "API ${capabilities.androidSdkInt} • ${capabilities.primaryAbi} • ${capabilities.cpuCoreCount} cores • RAM ${capabilities.availableRamMb}/${capabilities.totalRamMb} MB",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Backend: ${capabilities.recommendedBackend.label} • Vulkan: ${if (capabilities.vulkanSupported) capabilities.vulkanApiVersion else "No"} • Thermal: ${capabilities.thermalState.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Storage Free: ${capabilities.availableStorageMb} MB • Workspace: ${formatBytes(workspaceBytes)} • Models: ${formatBytes(modelBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                capabilities.blockingReason?.let { block ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = block,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                capabilities.warnings.forEach { warn ->
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = Color(0xFFFFC107),
                            modifier = Modifier.size(16.dp).padding(top = 2.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = warn,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetsAndSettingsCard(
    config: EnhancementConfig,
    onSelectPreset: (EnhancementPreset) -> Unit,
    onSelectEngine: (EnhancementEngineId) -> Unit,
    onUpdateConfig: ((EnhancementConfig) -> EnhancementConfig) -> Unit,
) {
    val activeAdapter = remember(config.engineId) {
        EnhancementEngineRegistry.adapterFor(config.engineId)
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("enhancer_presets_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.enhancer_presets_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            // Preset selector chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EnhancementPreset.entries.forEach { preset ->
                    val selected = config.preset == preset
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) EnhancerPurpleContainer else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (selected) EnhancerPurple else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectPreset(preset) }
                            .testTag("enhancer_preset_${preset.id}"),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = preset.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) EnhancerPurpleLight else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
            Text(
                text = config.preset.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Engine selector
            Text(
                text = "Engine",
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EnhancementEngineId.entries.forEach { engine ->
                    val selected = config.engineId == engine
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) EnhancerPurpleContainer else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (selected) EnhancerPurple else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectEngine(engine) }
                            .testTag("enhancer_engine_${engine.id}"),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = engine.shortLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) EnhancerPurpleLight else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // Scale factor (only show 4x if supported)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Scale:", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(64.dp))
                listOf(2, 4).forEach { factor ->
                    val supported = if (factor == 4) activeAdapter.capabilities.supports4x else activeAdapter.capabilities.supports2x
                    val selected = config.scale == factor
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) EnhancerPurpleContainer else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, if (selected) EnhancerPurple else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clickable(enabled = supported) {
                                onUpdateConfig { it.copy(preset = EnhancementPreset.CUSTOM, scale = factor) }
                            }
                            .testTag("enhancer_scale_${factor}x"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "${factor}x" + if (!supported) " (N/A)" else "",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (!supported) {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                } else if (selected) {
                                    EnhancerPurpleLight
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
            }

            // Show real supported fine-tuning sliders only
            if (activeAdapter.capabilities.supportsDenoise) {
                Column {
                    Text(
                        text = "Denoise Strength: ${(config.denoiseStrength * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Slider(
                        value = config.denoiseStrength,
                        onValueChange = { v ->
                            onUpdateConfig { it.copy(preset = EnhancementPreset.CUSTOM, denoiseStrength = v) }
                        },
                        colors = SliderDefaults.colors(thumbColor = EnhancerPurple, activeTrackColor = EnhancerPurple),
                    )
                }
            }
            if (activeAdapter.capabilities.supportsSharpen) {
                Column {
                    Text(
                        text = "Detail Recovery (Sharpen): ${(config.sharpenStrength * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Slider(
                        value = config.sharpenStrength,
                        onValueChange = { v ->
                            onUpdateConfig { it.copy(preset = EnhancementPreset.CUSTOM, sharpenStrength = v) }
                        },
                        colors = SliderDefaults.colors(thumbColor = EnhancerPurple, activeTrackColor = EnhancerPurple),
                    )
                }
            }
            if (activeAdapter.capabilities.supportsDeblock) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("JPEG Artifact Reduction (Deblocking)", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = "Softens 8×8 compression blocks before upscaling",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = config.deblockEnabled,
                        onCheckedChange = { checked ->
                            onUpdateConfig { it.copy(preset = EnhancementPreset.CUSTOM, deblockEnabled = checked) }
                        },
                    )
                }
            }

            // Output Format Selector
            Text("Output Format", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EnhancementOutputFormat.entries.forEach { fmt ->
                    val selected = config.outputFormat == fmt
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) EnhancerPurpleContainer else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, if (selected) EnhancerPurple else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 48.dp)
                            .clickable {
                                onUpdateConfig { it.copy(preset = EnhancementPreset.CUSTOM, outputFormat = fmt) }
                            },
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = fmt.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) EnhancerPurpleLight else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // Tile Size indicator
            Text(
                text = "Tile Size: ${config.tileSize}px (overlap ${config.tileOverlap}px, feather blended)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ModelCard(
    item: ModelListItemState,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val borderColor = when {
        item.isSelected -> EnhancerPurple
        item.status == ModelDownloadStatus.CORRUPTED || item.status == ModelDownloadStatus.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = item.compatibility.isUsable) { onSelect() }
            .testTag("enhancer_model_${item.spec.modelId}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.spec.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = when (item.status) {
                        ModelDownloadStatus.BUILTIN_READY, ModelDownloadStatus.INSTALLED -> Color(0xFF1F3B2C)
                        ModelDownloadStatus.CORRUPTED, ModelDownloadStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                ) {
                    Text(
                        text = item.status.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = when (item.status) {
                            ModelDownloadStatus.BUILTIN_READY, ModelDownloadStatus.INSTALLED -> Color(0xFF7EE2A8)
                            ModelDownloadStatus.CORRUPTED, ModelDownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Text(
                text = item.spec.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "v${item.spec.version} • ${item.compatibility.label}" +
                    if (item.spec.expectedSizeBytes > 0L) " • ~${formatBytes(item.spec.expectedSizeBytes)}" else " • Built-in",
                style = MaterialTheme.typography.labelSmall,
                color = if (item.compatibility == ModelCompatibilityStatus.READY) {
                    EnhancerPurpleLight
                } else {
                    Color(0xFFFFC107)
                },
            )
            if (item.errorMessage.isNotBlank()) {
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            item.progressFraction?.let { frac ->
                LinearProgressIndicator(
                    progress = { frac },
                    color = EnhancerPurple,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!item.spec.isBuiltIn) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    when (item.status) {
                        ModelDownloadStatus.DOWNLOADING -> {
                            OutlinedButton(
                                onClick = onPause,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Pause")
                            }
                            TextButton(
                                onClick = onCancel,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Text("Cancel", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        ModelDownloadStatus.INSTALLED -> {
                            OutlinedButton(
                                onClick = onDelete,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Delete")
                            }
                        }
                        else -> {
                            OutlinedButton(
                                onClick = onDownload,
                                enabled = item.compatibility == ModelCompatibilityStatus.READY,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    if (item.status == ModelDownloadStatus.PAUSED) "Resume"
                                    else if (item.status == ModelDownloadStatus.MISSING_AFTER_RESTORE) "Re-download"
                                    else "Download",
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CandidateCard(
    candidate: EnhancementCandidate,
    onPreview: () -> Unit,
    onCancel: () -> Unit,
    onKeepOriginal: () -> Unit,
    onRequestReplace: () -> Unit,
    onDismiss: () -> Unit,
) {
    val badgeColor = when (candidate.phase) {
        EnhancementJobPhase.AWAITING_APPROVAL, EnhancementJobPhase.VERIFYING -> EnhancerVerificationBlue
        EnhancementJobPhase.ENHANCING, EnhancementJobPhase.REBUILDING_CBZ, EnhancementJobPhase.COPYING_SOURCE -> EnhancerPurple
        EnhancementJobPhase.REPLACED -> Color(0xFF7EE2A8)
        EnhancementJobPhase.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("enhancer_candidate_${candidate.candidateId}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = candidate.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeColor.copy(alpha = 0.16f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (candidate.verificationPassed) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = badgeColor,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = candidate.phase.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                        )
                    }
                }
            }
            Text(
                text = "${candidate.engineId.shortLabel} ${candidate.scale}x • ${candidate.processedPages}/${candidate.pageCount} pages" +
                    if (candidate.outputSizeBytes > 0L) " • ${formatBytes(candidate.originalSizeBytes)} → ${formatBytes(candidate.outputSizeBytes)}" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (candidate.verificationSummary.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = EnhancerVerificationBlue,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = candidate.verificationSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = EnhancerVerificationBlue,
                    )
                }
            }
            if (candidate.errorMessage.isNotBlank()) {
                Text(
                    text = candidate.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (candidate.failedPagesSummary.isNotBlank()) {
                Text(
                    text = candidate.failedPagesSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (candidate.phase) {
                    EnhancementJobPhase.QUEUED,
                    EnhancementJobPhase.COPYING_SOURCE,
                    EnhancementJobPhase.ENHANCING,
                    EnhancementJobPhase.REBUILDING_CBZ,
                    EnhancementJobPhase.VERIFYING -> {
                        TextButton(
                            onClick = onCancel,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Text("Cancel", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    EnhancementJobPhase.AWAITING_APPROVAL -> {
                        if (candidate.previewOriginalPath.isNotBlank() && candidate.previewEnhancedPath.isNotBlank()) {
                            OutlinedButton(
                                onClick = onPreview,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(Icons.Rounded.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Preview")
                            }
                        }
                        OutlinedButton(
                            onClick = onKeepOriginal,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Text(stringResource(R.string.enhancer_keep_original))
                        }
                        Button(
                            onClick = onRequestReplace,
                            colors = ButtonDefaults.buttonColors(containerColor = EnhancerPurple),
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Text(stringResource(R.string.enhancer_replace_original), color = Color.White)
                        }
                    }
                    else -> {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Text("Clear")
                        }
                    }
                }
            }
        }
    }
}
