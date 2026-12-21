package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.browser.BrowserActionId
import com.example.browser.BrowserActionRegistry
import com.example.browser.BrowserActionSpec
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.MiniProcessWidgetState
import com.example.browser.NavItemDisplayMode
import com.example.browser.NavigationProfileId
import com.example.browser.ProcessWidgetDisplayMode

/**
 * Navigation Profiles selector (Default, Reading, Custom) with restore-profile-default action.
 * Switching profiles never overwrites the user's Custom profile.
 */
@Composable
fun NavigationProfilesCard(
    activeProfileId: NavigationProfileId,
    onSelectProfile: (NavigationProfileId) -> Unit,
    onRestoreProfileDefault: (NavigationProfileId) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("nav_profiles_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.nav_profile_section),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                TextButton(
                    onClick = { onRestoreProfileDefault(activeProfileId) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("nav_profile_restore_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.nav_profile_restore_default),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NavigationProfileId.entries.forEach { profileId ->
                    val selected = profileId == activeProfileId
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectProfile(profileId) },
                        label = {
                            Text(
                                text = stringResource(profileId.labelRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("nav_profile_chip_${profileId.id}"),
                    )
                }
            }

            Text(
                text = stringResource(R.string.nav_profile_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Interactive Edit-Mode Bottom Bar Preview.
 * Long Press execution is intentionally DISABLED in Edit Mode; tapping selects a button to configure.
 */
@Composable
fun SmartNavigationLivePreviewBar(
    config: BrowserCustomLayoutConfig,
    selectedButtonId: String?,
    processWidgetDisplayMode: ProcessWidgetDisplayMode = ProcessWidgetDisplayMode.STANDARD,
    onSelectButton: (String) -> Unit,
) {
    val sampleJobName = stringResource(R.string.pc_widget_sample_job)
    val previewWidgetState = remember(sampleJobName) {
        MiniProcessWidgetState.Running(
            jobName = sampleJobName,
            progressPercent = 64,
            completedItems = 16,
            totalItems = 25,
            activeCount = 1,
        )
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("nav_live_preview_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.nav_preview_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.nav_preview_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    config.bottomBarIds.forEach { buttonId ->
                        val spec = BrowserActionRegistry.find(buttonId) ?: return@forEach
                        val actionEnum = BrowserActionId.fromId(buttonId)
                        val isSelected = buttonId == selectedButtonId
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.background
                            },
                            border = if (isSelected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                null
                            },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clickable { onSelectButton(buttonId) }
                                .testTag("nav_preview_btn_$buttonId"),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 8.dp),
                            ) {
                                when (actionEnum) {
                                    BrowserActionId.PROCESS_CENTER -> MiniProcessWidget(
                                        state = previewWidgetState,
                                        displayMode = processWidgetDisplayMode,
                                        animationsEnabled = false,
                                    )
                                    BrowserActionId.MENU -> TrueSeekrAppIconNavBadge(size = 22.dp)
                                    else -> Icon(
                                        imageVector = spec.icon,
                                        contentDescription = stringResource(spec.labelRes),
                                        tint = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Configuration card for the selected Bottom Navigation button:
 * - Position (Move Left / Move Right)
 * - Short Press Action picker
 * - Long Press Action picker (supports None to disable)
 * - Haptic Feedback toggle & Hold Progress Indicator toggle
 * - Live summary ("Tap = ... • Hold = ...")
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SelectedButtonConfigCard(
    buttonId: String,
    config: BrowserCustomLayoutConfig,
    shortPressCandidates: List<BrowserActionSpec>,
    longPressCandidates: List<BrowserActionSpec>,
    hapticsEnabled: Boolean,
    showHoldProgressIndicator: Boolean,
    processWidgetDisplayMode: ProcessWidgetDisplayMode = ProcessWidgetDisplayMode.STANDARD,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onSelectShortPress: (String) -> Unit,
    onSelectLongPress: (String) -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onToggleHoldIndicator: (Boolean) -> Unit,
    onSelectProcessWidgetMode: (ProcessWidgetDisplayMode) -> Unit = {},
    onSelectDisplayMode: (NavItemDisplayMode) -> Unit = {},
) {
    val spec = BrowserActionRegistry.find(buttonId) ?: return
    val index = config.bottomBarIds.indexOf(buttonId)
    if (index < 0) return

    val shortId = config.shortPressActionFor(buttonId)
    val longId = config.longPressActionFor(buttonId)
    val shortSpec = BrowserActionRegistry.find(shortId) ?: spec
    val longSpec = BrowserActionRegistry.find(longId)

    val shortLabel = stringResource(shortSpec.labelRes)
    val longLabel = longSpec?.let { stringResource(it.labelRes) }
        ?: stringResource(R.string.nav_action_none)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("nav_button_config_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Box(modifier = Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
                        if (buttonId == BrowserActionId.MENU.id) {
                            TrueSeekrAppIconNavBadge(size = 24.dp)
                        } else {
                            Icon(
                                imageVector = spec.icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            R.string.nav_editor_selected,
                            stringResource(spec.labelRes).uppercase(),
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(
                            R.string.nav_editor_position,
                            index + 1,
                            config.bottomBarIds.size,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onMoveLeft,
                    enabled = index > 0,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("nav_config_move_left"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.nav_editor_move_left),
                    )
                }
                IconButton(
                    onClick = onMoveRight,
                    enabled = index < config.bottomBarIds.lastIndex,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("nav_config_move_right"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.nav_editor_move_right),
                    )
                }
            }

            ActionDropdownSelector(
                label = stringResource(R.string.nav_editor_short_press),
                selectedActionId = shortId,
                candidates = shortPressCandidates,
                testTag = "nav_short_press_dropdown",
                optionTagPrefix = "nav_short_opt_",
                onSelect = onSelectShortPress,
            )

            ActionDropdownSelector(
                label = stringResource(R.string.nav_editor_long_press),
                selectedActionId = longId,
                candidates = longPressCandidates,
                testTag = "nav_long_press_dropdown",
                optionTagPrefix = "nav_long_opt_",
                onSelect = onSelectLongPress,
            )

            if (buttonId == BrowserActionId.PROCESS_CENTER.id) {
                val sampleJobName = stringResource(R.string.pc_widget_sample_job)
                val previewState = remember(sampleJobName) {
                    MiniProcessWidgetState.Running(
                        jobName = sampleJobName,
                        progressPercent = 64,
                        completedItems = 16,
                        totalItems = 25,
                        activeCount = 2,
                    )
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.testTag("pc_widget_mode_section"),
                ) {
                    Text(
                        text = stringResource(R.string.pc_widget_mode_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.pc_widget_mode_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ProcessWidgetDisplayMode.entries.forEach { mode ->
                            val selected = mode == processWidgetDisplayMode
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectProcessWidgetMode(mode) },
                                label = {
                                    Text(
                                        text = stringResource(mode.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("pc_widget_mode_chip_${mode.id}"),
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProcessWidgetDisplayMode.entries.forEach { mode ->
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 4.dp),
                                ) {
                                    MiniProcessWidget(
                                        state = previewState,
                                        displayMode = mode,
                                        animationsEnabled = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (buttonId == BrowserActionId.PROCESS_CENTER.id || buttonId == BrowserActionId.MEDIA_PLAYER.id) {
                val activeDisplayMode = config.displayModeFor(buttonId)
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.testTag("nav_item_display_mode_section"),
                ) {
                    Text(
                        text = stringResource(R.string.nav_display_mode_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    androidx.compose.foundation.layout.FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val modeLabels = listOf(
                            NavItemDisplayMode.ICON_ONLY to R.string.nav_display_mode_icon_only,
                            NavItemDisplayMode.MINI_WIDGET to R.string.nav_display_mode_mini_widget,
                            NavItemDisplayMode.PROCESS_BAR to R.string.nav_display_mode_process_bar,
                            NavItemDisplayMode.COMBINED_WIDGET to R.string.nav_display_mode_combined,
                        )
                        modeLabels.forEach { (mode, labelRes) ->
                            FilterChip(
                                selected = activeDisplayMode == mode,
                                onClick = { onSelectDisplayMode(mode) },
                                label = { Text(stringResource(labelRes), maxLines = 1) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("nav_display_mode_chip_${mode.id}"),
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TouchApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.nav_editor_preview_tap, shortLabel),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("nav_preview_tap_summary"),
                        )
                        Text(
                            text = stringResource(R.string.nav_editor_preview_hold, longLabel),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("nav_preview_hold_summary"),
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.nav_editor_haptics),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.nav_editor_haptics_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = hapticsEnabled,
                    onCheckedChange = onToggleHaptics,
                    modifier = Modifier.testTag("nav_haptics_switch"),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.nav_editor_hold_indicator),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.nav_editor_hold_indicator_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = showHoldProgressIndicator,
                    onCheckedChange = onToggleHoldIndicator,
                    modifier = Modifier.testTag("nav_hold_indicator_switch"),
                )
            }
        }
    }
}

@Composable
private fun ActionDropdownSelector(
    label: String,
    selectedActionId: String,
    candidates: List<BrowserActionSpec>,
    testTag: String,
    optionTagPrefix: String,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedSpec = remember(selectedActionId, candidates) {
        candidates.firstOrNull { it.id == selectedActionId }
            ?: BrowserActionRegistry.find(selectedActionId)
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(testTag),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selectedSpec != null) {
                        Icon(
                            imageVector = selectedSpec.icon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = selectedSpec?.let { stringResource(it.labelRes) }
                            ?: stringResource(R.string.nav_action_none),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = null,
                    )
                }
            }

            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                candidates.forEach { candidate ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(candidate.labelRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = candidate.icon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            expanded = false
                            onSelect(candidate.id)
                        },
                        modifier = Modifier.testTag("$optionTagPrefix${candidate.id}"),
                    )
                }
            }
        }
    }
}
