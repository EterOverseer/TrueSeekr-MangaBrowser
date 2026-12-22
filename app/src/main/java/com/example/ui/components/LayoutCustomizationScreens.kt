package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material.icons.rounded.Web
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.browser.BarHeightRegistry
import com.example.browser.BarZone
import com.example.browser.BrowserActionRegistry
import com.example.browser.BrowserActionSpec
import com.example.browser.BrowserBarBlock
import com.example.browser.BrowserBarDesignConfig
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.BrowserCustomLayoutManager
import androidx.compose.foundation.clickable
import com.example.browser.BrowserActionId
import com.example.browser.NavigationProfileId
import com.example.browser.NavigationProfilesConfig
import com.example.browser.ProcessWidgetDisplayMode
import androidx.compose.ui.draw.clipToBounds
import kotlin.math.roundToInt

@Composable
fun CustomLayoutScreen(
    config: BrowserCustomLayoutConfig,
    onUpdateConfig: (BrowserCustomLayoutConfig) -> Unit,
    onResetDefault: () -> Unit,
    onBack: () -> Unit,
    activeProfileId: NavigationProfileId = NavigationProfileId.DEFAULT,
    profilesConfig: NavigationProfilesConfig = NavigationProfilesConfig.defaultConfig(),
    hapticsEnabled: Boolean = true,
    showHoldProgressIndicator: Boolean = true,
    processWidgetDisplayMode: ProcessWidgetDisplayMode = ProcessWidgetDisplayMode.STANDARD,
    onSelectProfile: (NavigationProfileId) -> Unit = {},
    onRestoreProfileDefault: (NavigationProfileId) -> Unit = {},
    onToggleHaptics: (Boolean) -> Unit = {},
    onToggleHoldIndicator: (Boolean) -> Unit = {},
    onSelectProcessWidgetMode: (ProcessWidgetDisplayMode) -> Unit = {},
) {
    BackHandler(onBack = onBack)

    val manager = remember { BrowserCustomLayoutManager() }
    val sanitized = remember(config) { manager.sanitize(config) }
    var selectedButtonId by remember { mutableStateOf(sanitized.bottomBarIds.firstOrNull()) }
    val effectiveSelectedId = selectedButtonId?.takeIf { it in sanitized.bottomBarIds }
        ?: sanitized.bottomBarIds.firstOrNull()
    val shortPressCandidates = remember(manager) { manager.availableShortPressActions() }
    val longPressCandidates = remember(manager) { manager.availableLongPressActions() }
    val bottomActiveSpecs = remember(sanitized) {
        sanitized.bottomBarIds.mapNotNull { BrowserActionRegistry.find(it) }
    }
    val bottomAvailableSpecs = remember(sanitized) {
        manager.availableForBottomBar(sanitized)
    }
    val menuActiveSpecs = remember(sanitized) {
        sanitized.menuIds.mapNotNull { BrowserActionRegistry.find(it) }
    }
    val menuAvailableSpecs = remember(sanitized) {
        manager.availableForMenu(sanitized)
    }
    val bottomAtLimit =
        sanitized.bottomBarIds.size >= BrowserActionRegistry.MAX_BOTTOM_BAR_BUTTONS

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .testTag("custom_layout_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("custom_layout_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                    )
                }
                Text(
                    text = stringResource(R.string.custom_layout_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp),
                )
                TextButton(
                    onClick = onResetDefault,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("custom_layout_reset_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.custom_layout_reset_default))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                NavigationProfilesCard(
                    activeProfileId = activeProfileId,
                    onSelectProfile = onSelectProfile,
                    onRestoreProfileDefault = onRestoreProfileDefault,
                )

                SmartNavigationLivePreviewBar(
                    config = sanitized,
                    selectedButtonId = effectiveSelectedId,
                    processWidgetDisplayMode = processWidgetDisplayMode,
                    onSelectButton = { selectedButtonId = it },
                )

                if (effectiveSelectedId != null) {
                    val selectedIndex = sanitized.bottomBarIds.indexOf(effectiveSelectedId)
                    SelectedButtonConfigCard(
                        buttonId = effectiveSelectedId,
                        config = sanitized,
                        shortPressCandidates = shortPressCandidates,
                        longPressCandidates = longPressCandidates,
                        hapticsEnabled = hapticsEnabled,
                        showHoldProgressIndicator = showHoldProgressIndicator,
                        processWidgetDisplayMode = processWidgetDisplayMode,
                        onMoveLeft = {
                            if (selectedIndex > 0) {
                                onUpdateConfig(
                                    manager.reorderBottomBar(
                                        sanitized,
                                        selectedIndex,
                                        selectedIndex - 1,
                                    ),
                                )
                            }
                        },
                        onMoveRight = {
                            if (selectedIndex in 0 until sanitized.bottomBarIds.lastIndex) {
                                onUpdateConfig(
                                    manager.reorderBottomBar(
                                        sanitized,
                                        selectedIndex,
                                        selectedIndex + 1,
                                    ),
                                )
                            }
                        },
                        onSelectShortPress = { actionId ->
                            onUpdateConfig(
                                manager.setShortPressAction(sanitized, effectiveSelectedId, actionId),
                            )
                        },
                        onSelectLongPress = { actionId ->
                            onUpdateConfig(
                                manager.setLongPressAction(sanitized, effectiveSelectedId, actionId),
                            )
                        },
                        onToggleHaptics = onToggleHaptics,
                        onToggleHoldIndicator = onToggleHoldIndicator,
                        onSelectProcessWidgetMode = onSelectProcessWidgetMode,
                        onSelectDisplayMode = { mode ->
                            onUpdateConfig(
                                manager.setDisplayMode(sanitized, effectiveSelectedId, mode),
                            )
                        },
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                // Bottom Bar section
                Text(
                    text = stringResource(
                        R.string.custom_layout_bottom_bar_section,
                        bottomActiveSpecs.size,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (bottomAtLimit) {
                    Text(
                        text = stringResource(R.string.custom_layout_max_bottom_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }

                DraggableActionList(
                    specs = bottomActiveSpecs,
                    isLockedPredicate = { it.lockedInBottomBar },
                    onReorder = { fromIdx, toIdx ->
                        onUpdateConfig(manager.reorderBottomBar(sanitized, fromIdx, toIdx))
                    },
                    onRemove = { spec ->
                        onUpdateConfig(manager.removeFromBottomBar(sanitized, spec.id))
                    },
                    sectionPrefix = "bottom",
                    selectedId = effectiveSelectedId,
                    onSelect = { spec -> selectedButtonId = spec.id },
                )

                if (bottomAvailableSpecs.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.custom_layout_bottom_bar_available),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        bottomAvailableSpecs.forEach { spec ->
                            AvailableActionRow(
                                spec = spec,
                                canAdd = !bottomAtLimit,
                                onAdd = {
                                    onUpdateConfig(manager.addToBottomBar(sanitized, spec.id))
                                },
                                testTag = "layout_add_bottom_${spec.id}",
                            )
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                // Menu section
                Text(
                    text = stringResource(
                        R.string.custom_layout_menu_section,
                        menuActiveSpecs.size,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )

                DraggableActionList(
                    specs = menuActiveSpecs,
                    isLockedPredicate = { it.lockedInMenu },
                    onReorder = { fromIdx, toIdx ->
                        onUpdateConfig(manager.reorderMenu(sanitized, fromIdx, toIdx))
                    },
                    onRemove = { spec ->
                        onUpdateConfig(manager.removeFromMenu(sanitized, spec.id))
                    },
                    sectionPrefix = "menu",
                )

                if (menuAvailableSpecs.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.custom_layout_menu_available),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        menuAvailableSpecs.forEach { spec ->
                            AvailableActionRow(
                                spec = spec,
                                canAdd = true,
                                onAdd = {
                                    onUpdateConfig(manager.addToMenu(sanitized, spec.id))
                                },
                                testTag = "layout_add_menu_${spec.id}",
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun DraggableActionList(
    specs: List<BrowserActionSpec>,
    isLockedPredicate: (BrowserActionSpec) -> Boolean,
    onReorder: (fromIdx: Int, toIdx: Int) -> Unit,
    onRemove: (BrowserActionSpec) -> Unit,
    sectionPrefix: String,
    selectedId: String? = null,
    onSelect: ((BrowserActionSpec) -> Unit)? = null,
) {
    var draggedId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableFloatStateOf(140f) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        specs.forEachIndexed { index, spec ->
            val isDragging = draggedId == spec.id
            val isSelected = selectedId != null && spec.id == selectedId
            val locked = isLockedPredicate(spec)

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = when {
                    isDragging -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                    isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    else -> MaterialTheme.colorScheme.surfaceVariant
                },
                border = when {
                    isDragging -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                    isSelected -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.8f))
                    else -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(if (isDragging) 10f else 0f)
                    .graphicsLayer {
                        translationY = if (isDragging) dragOffsetY else 0f
                    }
                    .onSizeChanged { size ->
                        if (size.height > 0) {
                            rowHeightPx = size.height.toFloat() + 14f
                        }
                    }
                    .then(
                        if (onSelect != null) {
                            Modifier.clickable { onSelect(spec) }
                        } else {
                            Modifier
                        },
                    )
                    .testTag("layout_active_${sectionPrefix}_${spec.id}"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .pointerInput(spec.id, specs.size) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggedId = spec.id
                                        dragOffsetY = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragOffsetY += dragAmount.y
                                        val curIdx = specs.indexOfFirst { it.id == spec.id }
                                        if (curIdx >= 0) {
                                            val threshold = (rowHeightPx * 0.65f).coerceAtLeast(48f)
                                            if (dragOffsetY > threshold && curIdx < specs.lastIndex) {
                                                onReorder(curIdx, curIdx + 1)
                                                dragOffsetY -= rowHeightPx
                                            } else if (dragOffsetY < -threshold && curIdx > 0) {
                                                onReorder(curIdx, curIdx - 1)
                                                dragOffsetY += rowHeightPx
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        draggedId = null
                                        dragOffsetY = 0f
                                    },
                                    onDragCancel = {
                                        draggedId = null
                                        dragOffsetY = 0f
                                    },
                                )
                            }
                            .testTag("layout_drag_${sectionPrefix}_${spec.id}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragIndicator,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    if (spec.id == BrowserActionId.MENU.id) {
                        TrueSeekrAppIconNavBadge(size = 20.dp)
                    } else {
                        Icon(
                            imageVector = spec.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(spec.labelRes),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    if (locked) {
                        Row(
                            modifier = Modifier.padding(end = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = stringResource(R.string.custom_layout_locked_badge),
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.custom_layout_locked_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    } else {
                        IconButton(
                            onClick = { onRemove(spec) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("layout_remove_${sectionPrefix}_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Remove,
                                contentDescription = stringResource(R.string.action_cancel),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AvailableActionRow(
    spec: BrowserActionSpec,
    canAdd: Boolean,
    onAdd: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = stringResource(spec.labelRes),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onAdd,
                enabled = canAdd,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag(testTag),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = if (canAdd) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    },
                )
            }
        }
    }
}

@Composable
fun CustomDesignScreen(
    initialConfig: BrowserBarDesignConfig,
    onSave: (BrowserBarDesignConfig) -> Unit,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel)

    var draft by remember(initialConfig) {
        mutableStateOf(BrowserBarDesignConfig.sanitize(initialConfig))
    }
    var draggedBlock by remember { mutableStateOf<BrowserBarBlock?>(null) }
    var dragPointerInWindow by remember { mutableStateOf<Offset?>(null) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }
    var hoveredZone by remember { mutableStateOf<BarZone?>(null) }
    var invalidTopAttempt by remember { mutableStateOf(false) }

    val zoneBounds = remember { mutableStateMapOf<BarZone, Rect>() }
    val blockBounds = remember { mutableStateMapOf<BrowserBarBlock, Rect>() }

    fun determineTargetZone(pointerY: Float): BarZone {
        val topRect = zoneBounds[BarZone.TOP]
        val bottomRect = zoneBounds[BarZone.BOTTOM]
        if (topRect != null && pointerY <= topRect.bottom + 24f) return BarZone.TOP
        if (bottomRect != null && pointerY >= bottomRect.top - 24f) return BarZone.BOTTOM
        return if (topRect != null && bottomRect != null) {
            val mid = (topRect.bottom + bottomRect.top) / 2f
            if (pointerY < mid) BarZone.TOP else BarZone.BOTTOM
        } else {
            BarZone.BOTTOM
        }
    }

    fun computeDropIndex(zone: BarZone, pointerY: Float, movingBlock: BrowserBarBlock): Int {
        val blocksInZone = (if (zone == BarZone.TOP) draft.topBars else draft.bottomBars)
            .filterNot { it == movingBlock }
        if (blocksInZone.isEmpty()) return 0
        var insertAt = blocksInZone.size
        blocksInZone.forEachIndexed { idx, block ->
            val rect = blockBounds[block]
            if (rect != null && pointerY < rect.center.y && insertAt == blocksInZone.size) {
                insertAt = idx
            }
        }
        return insertAt
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .testTag("custom_design_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header with Cancel/Back, Title, Reset (↺), Save (✓)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("custom_design_cancel_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_cancel),
                    )
                }

                Text(
                    text = stringResource(R.string.custom_design_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                )

                IconButton(
                    onClick = {
                        invalidTopAttempt = false
                        draft = BrowserBarDesignConfig.defaultConfig()
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("custom_design_reset_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = stringResource(R.string.custom_design_reset),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }

                IconButton(
                    onClick = { onSave(BrowserBarDesignConfig.sanitize(draft)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("custom_design_save_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.custom_design_save),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            Text(
                text = if (invalidTopAttempt) {
                    stringResource(R.string.custom_design_button_bar_locked)
                } else {
                    stringResource(R.string.custom_design_hint)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (invalidTopAttempt) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )

            // Interactive phone-like preview frame + Registered Bar Height controls
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 340.dp)
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // TOP ZONE
                        DesignZoneContainer(
                            title = stringResource(R.string.custom_design_top_zone),
                            blocks = draft.topBars,
                            zone = BarZone.TOP,
                            heightProvider = { block -> draft.heightFor(block) },
                            isHighlighted = hoveredZone == BarZone.TOP && draggedBlock?.canPlaceInTopZone == true,
                            isErrorHighlight = hoveredZone == BarZone.TOP && draggedBlock?.canPlaceInTopZone == false,
                            draggedBlock = draggedBlock,
                            dragDeltaY = dragDeltaY,
                            onZoneBounds = { zoneBounds[BarZone.TOP] = it },
                            onBlockBounds = { block, rect -> blockBounds[block] = rect },
                            onDragStart = { block, localOffset ->
                                val rect = blockBounds[block] ?: Rect.Zero
                                draggedBlock = block
                                dragDeltaY = 0f
                                invalidTopAttempt = false
                                dragPointerInWindow = Offset(rect.left + localOffset.x, rect.top + localOffset.y)
                            },
                            onDragMove = { block, dragAmount ->
                                val next = (dragPointerInWindow ?: Offset.Zero) + dragAmount
                                dragPointerInWindow = next
                                dragDeltaY += dragAmount.y
                                val zone = determineTargetZone(next.y)
                                hoveredZone = zone
                                invalidTopAttempt = (zone == BarZone.TOP && !block.canPlaceInTopZone)
                            },
                            onDragFinish = { block ->
                                val ptr = dragPointerInWindow
                                if (ptr != null) {
                                    val targetZone = determineTargetZone(ptr.y)
                                    if (targetZone == BarZone.TOP && !block.canPlaceInTopZone) {
                                        invalidTopAttempt = true
                                    } else {
                                        val idx = computeDropIndex(targetZone, ptr.y, block)
                                        draft = BrowserBarDesignConfig.moveBlock(
                                            config = draft,
                                            block = block,
                                            targetZone = targetZone,
                                            targetIndex = idx,
                                        )
                                    }
                                }
                                draggedBlock = null
                                dragPointerInWindow = null
                                dragDeltaY = 0f
                                hoveredZone = null
                            },
                        )

                        // WEBVIEW MIDDLE MOCK AREA
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 96.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.background,
                                    shape = RoundedCornerShape(14.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(vertical = 18.dp, horizontal = 12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Web,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                    modifier = Modifier.size(30.dp),
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.custom_design_webview_preview),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }

                        // BOTTOM ZONE
                        DesignZoneContainer(
                            title = stringResource(R.string.custom_design_bottom_zone),
                            blocks = draft.bottomBars,
                            zone = BarZone.BOTTOM,
                            heightProvider = { block -> draft.heightFor(block) },
                            isHighlighted = hoveredZone == BarZone.BOTTOM,
                            isErrorHighlight = false,
                            draggedBlock = draggedBlock,
                            dragDeltaY = dragDeltaY,
                            onZoneBounds = { zoneBounds[BarZone.BOTTOM] = it },
                            onBlockBounds = { block, rect -> blockBounds[block] = rect },
                            onDragStart = { block, localOffset ->
                                val rect = blockBounds[block] ?: Rect.Zero
                                draggedBlock = block
                                dragDeltaY = 0f
                                invalidTopAttempt = false
                                dragPointerInWindow = Offset(rect.left + localOffset.x, rect.top + localOffset.y)
                            },
                            onDragMove = { block, dragAmount ->
                                val next = (dragPointerInWindow ?: Offset.Zero) + dragAmount
                                dragPointerInWindow = next
                                dragDeltaY += dragAmount.y
                                val zone = determineTargetZone(next.y)
                                hoveredZone = zone
                                invalidTopAttempt = (zone == BarZone.TOP && !block.canPlaceInTopZone)
                            },
                            onDragFinish = { block ->
                                val ptr = dragPointerInWindow
                                if (ptr != null) {
                                    val targetZone = determineTargetZone(ptr.y)
                                    if (targetZone == BarZone.TOP && !block.canPlaceInTopZone) {
                                        invalidTopAttempt = true
                                    } else {
                                        val idx = computeDropIndex(targetZone, ptr.y, block)
                                        draft = BrowserBarDesignConfig.moveBlock(
                                            config = draft,
                                            block = block,
                                            targetZone = targetZone,
                                            targetIndex = idx,
                                        )
                                    }
                                }
                                draggedBlock = null
                                dragPointerInWindow = null
                                dragDeltaY = 0f
                                hoveredZone = null
                            },
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.custom_design_bar_heights_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )

                // Independent Height Slider Card for every registered Bar in BarHeightRegistry
                BarHeightRegistry.specs.forEach { spec ->
                    val currentDp = draft.heightFor(spec.block)
                    val stepsCount = ((spec.maxHeightDp - spec.minHeightDp) / spec.stepDp - 1)
                        .coerceAtLeast(0)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                            .testTag("bar_height_card_${spec.block.id}"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.custom_design_bar_height_title,
                                        stringResource(spec.block.labelRes),
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.custom_design_bar_height_value,
                                            currentDp,
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                            .testTag("bar_height_value_${spec.block.id}"),
                                    )
                                }
                            }

                            Slider(
                                value = currentDp.toFloat(),
                                onValueChange = { raw ->
                                    draft = draft.withHeight(spec.block, raw.roundToInt())
                                },
                                valueRange = spec.minHeightDp.toFloat()..spec.maxHeightDp.toFloat(),
                                steps = stepsCount,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("bar_height_slider_${spec.block.id}"),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.custom_design_bar_height_dp,
                                        spec.minHeightDp,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                TextButton(
                                    onClick = { draft = draft.resetHeight(spec.block) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("bar_height_reset_${spec.block.id}"),
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.custom_design_bar_height_reset,
                                            spec.defaultHeightDp,
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        R.string.custom_design_bar_height_dp,
                                        spec.maxHeightDp,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun DesignZoneContainer(
    title: String,
    blocks: List<BrowserBarBlock>,
    zone: BarZone,
    heightProvider: (BrowserBarBlock) -> Int,
    isHighlighted: Boolean,
    isErrorHighlight: Boolean,
    draggedBlock: BrowserBarBlock?,
    dragDeltaY: Float,
    onZoneBounds: (Rect) -> Unit,
    onBlockBounds: (BrowserBarBlock, Rect) -> Unit,
    onDragStart: (BrowserBarBlock, Offset) -> Unit,
    onDragMove: (BrowserBarBlock, Offset) -> Unit,
    onDragFinish: (BrowserBarBlock) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = when {
            isErrorHighlight -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
            isHighlighted -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
        border = BorderStroke(
            width = if (isHighlighted || isErrorHighlight) 2.dp else 1.dp,
            color = when {
                isErrorHighlight -> MaterialTheme.colorScheme.error
                isHighlighted -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords -> onZoneBounds(coords.boundsInWindow()) }
            .testTag("custom_design_zone_${zone.name.lowercase()}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (blocks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.custom_design_empty_zone),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                blocks.forEach { block ->
                    val isDragging = draggedBlock == block
                    val blockHeightDp = heightProvider(block)
                    val blockIcon = when (block) {
                        BrowserBarBlock.TAB_STRIP -> Icons.Rounded.Tab
                        BrowserBarBlock.ADDRESS_BAR -> Icons.Rounded.Http
                        BrowserBarBlock.BUTTON_BAR -> Icons.Rounded.ViewWeek
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isDragging) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            width = if (isDragging) 1.5.dp else 1.dp,
                            color = if (isDragging) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(blockHeightDp.dp)
                            .clipToBounds()
                            .zIndex(if (isDragging) 10f else 1f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragDeltaY else 0f
                                scaleX = if (isDragging) 1.02f else 1f
                                scaleY = if (isDragging) 1.02f else 1f
                            }
                            .onGloballyPositioned { coords ->
                                onBlockBounds(block, coords.boundsInWindow())
                            }
                            .pointerInput(block, blocks) {
                                detectDragGestures(
                                    onDragStart = { offset -> onDragStart(block, offset) },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        onDragMove(block, dragAmount)
                                    },
                                    onDragEnd = { onDragFinish(block) },
                                    onDragCancel = { onDragFinish(block) },
                                )
                            }
                            .testTag("design_block_${block.id}"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(blockHeightDp.dp)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DragIndicator,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = blockIcon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(block.labelRes),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = stringResource(R.string.custom_design_bar_height_value, blockHeightDp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = if (!block.canPlaceInTopZone) 6.dp else 0.dp),
                            )
                            if (!block.canPlaceInTopZone) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = stringResource(R.string.custom_design_button_bar_locked),
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
