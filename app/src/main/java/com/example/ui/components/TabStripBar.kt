package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.browser.BarHeightRegistry
import com.example.browser.BrowserBarBlock
import com.example.browser.TabStripDropAction
import com.example.browser.TabStripEntry
import com.example.browser.UrlUtils
import com.example.data.db.TabEntity
import com.example.data.db.TabGroupEntity
import kotlinx.coroutines.delay
import kotlin.math.min

private enum class InsertionSide { LEFT, RIGHT }

private data class StripDropCandidate(
    val action: TabStripDropAction,
    val highlightedEntryKey: String?,
    val insertionEntryKey: String? = null,
    val insertionSide: InsertionSide? = null,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TabStripBar(
    entries: List<TabStripEntry>,
    allTabs: List<TabEntity>,
    activeTabId: Long,
    showTopDivider: Boolean,
    showBottomDivider: Boolean,
    onSelectTab: (Long) -> Unit,
    onCloseTab: (Long) -> Unit,
    onNewTab: () -> Unit,
    onToggleGroupExpanded: (Long) -> Unit,
    onRenameGroup: (Long, String) -> Unit,
    onUngroup: (Long) -> Unit,
    onCloseGroup: (Long) -> Unit,
    onApplyDrop: (draggedTabId: Long, action: TabStripDropAction) -> Unit,
    onOpenGroupOrganizer: () -> Unit = {},
    onRestoreClosedTab: () -> Unit = {},
    heightDp: Int = BarHeightRegistry.specFor(BrowserBarBlock.TAB_STRIP).defaultHeightDp,
    modifier: Modifier = Modifier,
) {
    val clampedHeightDp = BarHeightRegistry.clamp(BrowserBarBlock.TAB_STRIP, heightDp)
    val haptics = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val itemBounds = remember { mutableStateMapOf<String, Rect>() }
    var rowBoundsInWindow by remember { mutableStateOf(Rect.Zero) }
    var draggedTabId by remember { mutableStateOf<Long?>(null) }
    var dragPointerInWindow by remember { mutableStateOf<Offset?>(null) }
    var activeDropCandidate by remember { mutableStateOf<StripDropCandidate?>(null) }
    var renameTargetGroup by remember { mutableStateOf<TabGroupEntity?>(null) }
    var renameDraft by remember { mutableStateOf("") }

    val currentEntries by rememberUpdatedState(entries)
    val currentAllTabs by rememberUpdatedState(allTabs)
    val currentOnApplyDrop by rememberUpdatedState(onApplyDrop)

    val flatIndexByTabId = remember(allTabs) {
        allTabs.mapIndexed { index, tab -> tab.id to index }.toMap()
    }
    val currentFlatIndexByTabId by rememberUpdatedState(flatIndexByTabId)

    fun resolveDropCandidate(
        pointerWindowX: Float,
        sourceTabId: Long,
    ): StripDropCandidate {
        val entriesSnapshot = currentEntries
        val tabsSnapshot = currentAllTabs
        val indexMap = currentFlatIndexByTabId
        val rects = entriesSnapshot.mapNotNull { entry ->
            itemBounds[entry.stableKey]?.let { entry to it }
        }.sortedBy { it.second.left }

        if (rects.isEmpty()) {
            return StripDropCandidate(
                action = TabStripDropAction.ReorderBeforeIndex(0, keepGroupId = null),
                highlightedEntryKey = null,
            )
        }

        val hit = rects.firstOrNull { (_, rect) ->
            pointerWindowX >= rect.left && pointerWindowX <= rect.right
        }

        if (hit == null) {
            return if (pointerWindowX < rects.first().second.left) {
                StripDropCandidate(
                    action = TabStripDropAction.ReorderBeforeIndex(0, keepGroupId = null),
                    highlightedEntryKey = null,
                    insertionEntryKey = rects.first().first.stableKey,
                    insertionSide = InsertionSide.LEFT,
                )
            } else {
                StripDropCandidate(
                    action = TabStripDropAction.ReorderBeforeIndex(tabsSnapshot.size, keepGroupId = null),
                    highlightedEntryKey = null,
                    insertionEntryKey = rects.last().first.stableKey,
                    insertionSide = InsertionSide.RIGHT,
                )
            }
        }

        val (entry, rect) = hit
        val edgeZone = min(rect.width * 0.28f, 48f)
        return when (entry) {
            is TabStripEntry.StandaloneTab -> {
                val baseIdx = indexMap[entry.tab.id] ?: 0
                when {
                    entry.tab.id == sourceTabId -> StripDropCandidate(
                        action = TabStripDropAction.ReorderBeforeIndex(baseIdx, keepGroupId = null),
                        highlightedEntryKey = null,
                    )

                    pointerWindowX < rect.left + edgeZone -> StripDropCandidate(
                        action = TabStripDropAction.ReorderBeforeIndex(baseIdx, keepGroupId = null),
                        highlightedEntryKey = null,
                        insertionEntryKey = entry.stableKey,
                        insertionSide = InsertionSide.LEFT,
                    )

                    pointerWindowX > rect.right - edgeZone -> StripDropCandidate(
                        action = TabStripDropAction.ReorderBeforeIndex(baseIdx + 1, keepGroupId = null),
                        highlightedEntryKey = null,
                        insertionEntryKey = entry.stableKey,
                        insertionSide = InsertionSide.RIGHT,
                    )

                    else -> StripDropCandidate(
                        action = TabStripDropAction.DropOntoTab(entry.tab.id),
                        highlightedEntryKey = entry.stableKey,
                    )
                }
            }

            is TabStripEntry.GroupChip -> {
                val firstMemberIdx = entry.tabs.firstOrNull()?.let { indexMap[it.id] } ?: 0
                val afterGroupIdx = (entry.tabs.lastOrNull()?.let { indexMap[it.id] } ?: firstMemberIdx) + 1
                when {
                    pointerWindowX < rect.left + edgeZone -> StripDropCandidate(
                        action = TabStripDropAction.ReorderBeforeIndex(firstMemberIdx, keepGroupId = null),
                        highlightedEntryKey = null,
                        insertionEntryKey = entry.stableKey,
                        insertionSide = InsertionSide.LEFT,
                    )

                    pointerWindowX > rect.right - edgeZone && !entry.group.isExpanded -> StripDropCandidate(
                        action = TabStripDropAction.ReorderBeforeIndex(afterGroupIdx, keepGroupId = null),
                        highlightedEntryKey = null,
                        insertionEntryKey = entry.stableKey,
                        insertionSide = InsertionSide.RIGHT,
                    )

                    else -> StripDropCandidate(
                        action = TabStripDropAction.DropOntoGroup(entry.group.id),
                        highlightedEntryKey = entry.stableKey,
                    )
                }
            }

            is TabStripEntry.GroupedChildTab -> {
                val baseIdx = indexMap[entry.tab.id] ?: 0
                when {
                    entry.tab.id == sourceTabId -> StripDropCandidate(
                        action = TabStripDropAction.ReorderBeforeIndex(baseIdx, keepGroupId = entry.group.id),
                        highlightedEntryKey = null,
                    )

                    pointerWindowX < rect.left + edgeZone -> StripDropCandidate(
                        action = TabStripDropAction.ReorderBeforeIndex(baseIdx, keepGroupId = entry.group.id),
                        highlightedEntryKey = null,
                        insertionEntryKey = entry.stableKey,
                        insertionSide = InsertionSide.LEFT,
                    )

                    pointerWindowX > rect.right - edgeZone -> StripDropCandidate(
                        action = TabStripDropAction.ReorderBeforeIndex(baseIdx + 1, keepGroupId = entry.group.id),
                        highlightedEntryKey = null,
                        insertionEntryKey = entry.stableKey,
                        insertionSide = InsertionSide.RIGHT,
                    )

                    else -> StripDropCandidate(
                        action = TabStripDropAction.DropOntoGroup(entry.group.id),
                        highlightedEntryKey = entry.stableKey,
                    )
                }
            }
        }
    }

    // Smooth horizontal edge auto-scroll while dragging near viewport edges
    LaunchedEffect(draggedTabId) {
        while (draggedTabId != null) {
            val pointer = dragPointerInWindow
            val bounds = rowBoundsInWindow
            val activeDragId = draggedTabId
            if (pointer != null && bounds.width > 0f && activeDragId != null) {
                val edgeThreshold = 72f
                val delta = when {
                    pointer.x < bounds.left + edgeThreshold -> -18f
                    pointer.x > bounds.right - edgeThreshold -> 18f
                    else -> 0f
                }
                if (delta != 0f) {
                    val consumed = listState.scrollBy(delta)
                    if (consumed != 0f) {
                        activeDropCandidate = resolveDropCandidate(pointer.x, activeDragId)
                    }
                }
            }
            delay(16L)
        }
    }

    if (renameTargetGroup != null) {
        val groupToRename = renameTargetGroup!!
        AlertDialog(
            onDismissRequest = { renameTargetGroup = null },
            title = { Text(stringResource(R.string.tab_group_rename)) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = { Text(stringResource(R.string.tab_group_rename_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tab_group_rename_input"),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameGroup(groupToRename.id, renameDraft)
                        renameTargetGroup = null
                    },
                    modifier = Modifier.testTag("tab_group_rename_confirm"),
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetGroup = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    val insertionBarColor = MaterialTheme.colorScheme.primary

    Surface(
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .zIndex(2f)
            .testTag("tab_strip_bar"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (showTopDivider) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(clampedHeightDp.dp)
                    .clipToBounds(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LazyRow(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .height(clampedHeightDp.dp)
                        .onGloballyPositioned { coords ->
                            rowBoundsInWindow = coords.boundsInWindow()
                        },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(entries, key = { it.stableKey }) { entry ->
                        val insertionSide = if (activeDropCandidate?.insertionEntryKey == entry.stableKey) {
                            activeDropCandidate?.insertionSide
                        } else {
                            null
                        }
                        when (entry) {
                            is TabStripEntry.GroupChip -> {
                                var menuOpen by remember(entry.group.id) { mutableStateOf(false) }
                                val isDropHighlighted =
                                    activeDropCandidate?.highlightedEntryKey == entry.stableKey

                                Box(
                                    modifier = Modifier
                                        .onGloballyPositioned { coords ->
                                            itemBounds[entry.stableKey] = coords.boundsInWindow()
                                        }
                                        .drawWithContent {
                                            drawContent()
                                            if (insertionSide != null) {
                                                val barWidth = 3.dp.toPx()
                                                val x = if (insertionSide == InsertionSide.LEFT) {
                                                    0f
                                                } else {
                                                    size.width - barWidth
                                                }
                                                drawRect(
                                                    color = insertionBarColor,
                                                    topLeft = Offset(x, 4.dp.toPx()),
                                                    size = androidx.compose.ui.geometry.Size(
                                                        barWidth,
                                                        (size.height - 8.dp.toPx()).coerceAtLeast(4f),
                                                    ),
                                                )
                                            }
                                        },
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = when {
                                            isDropHighlighted -> MaterialTheme.colorScheme.primaryContainer
                                            entry.containsActiveTab -> MaterialTheme.colorScheme.secondaryContainer
                                            else -> MaterialTheme.colorScheme.surfaceVariant
                                        },
                                        border = BorderStroke(
                                            width = if (isDropHighlighted || entry.containsActiveTab) 1.5.dp else 1.dp,
                                            color = when {
                                                isDropHighlighted -> MaterialTheme.colorScheme.primary
                                                entry.containsActiveTab -> MaterialTheme.colorScheme.secondary
                                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                                            },
                                        ),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clickable { onToggleGroupExpanded(entry.group.id) }
                                            .testTag("tab_group_chip_${entry.group.id}"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 10.dp, end = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.FolderCopy,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(
                                                    R.string.tab_group_chip_label,
                                                    entry.group.title,
                                                    entry.tabs.size,
                                                ),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 128.dp),
                                            )
                                            Icon(
                                                imageVector = if (entry.group.isExpanded) {
                                                    Icons.Rounded.ExpandLess
                                                } else {
                                                    Icons.Rounded.ExpandMore
                                                },
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .clickable { menuOpen = true }
                                                    .testTag("tab_group_menu_${entry.group.id}"),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.MoreHoriz,
                                                    contentDescription = stringResource(R.string.tab_group_options),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }

                                    DropdownMenu(
                                        expanded = menuOpen,
                                        onDismissRequest = { menuOpen = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.group_management_open)) },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.Workspaces, contentDescription = null)
                                            },
                                            onClick = {
                                                menuOpen = false
                                                onOpenGroupOrganizer()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.tab_group_rename)) },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null)
                                            },
                                            onClick = {
                                                menuOpen = false
                                                renameDraft = entry.group.title
                                                renameTargetGroup = entry.group
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.tab_group_ungroup)) },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.LinkOff, contentDescription = null)
                                            },
                                            onClick = {
                                                menuOpen = false
                                                onUngroup(entry.group.id)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = stringResource(R.string.tab_group_close),
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error,
                                                )
                                            },
                                            onClick = {
                                                menuOpen = false
                                                onCloseGroup(entry.group.id)
                                            },
                                        )
                                    }
                                }
                            }

                            is TabStripEntry.StandaloneTab,
                            is TabStripEntry.GroupedChildTab,
                            -> {
                                val tab = when (entry) {
                                    is TabStripEntry.StandaloneTab -> entry.tab
                                    is TabStripEntry.GroupedChildTab -> entry.tab
                                    is TabStripEntry.GroupChip -> error("unreachable")
                                }
                                val isGrouped = entry is TabStripEntry.GroupedChildTab
                                val isActive = tab.id == activeTabId
                                val isDragged = draggedTabId == tab.id
                                val isDropHighlighted =
                                    activeDropCandidate?.highlightedEntryKey == entry.stableKey
                                val displayTitle = when {
                                    UrlUtils.isHomeUrl(tab.url) -> stringResource(R.string.tabs_home_title)
                                    tab.title.isNotBlank() -> tab.title
                                    else -> UrlUtils.displayHostOrUrl(tab.url)
                                }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    shadowElevation = if (isDragged) 6.dp else 0.dp,
                                    color = when {
                                        isDropHighlighted -> MaterialTheme.colorScheme.secondaryContainer
                                        isActive -> MaterialTheme.colorScheme.primaryContainer
                                        isGrouped -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    border = BorderStroke(
                                        width = when {
                                            isDropHighlighted || isActive || isDragged -> 1.5.dp
                                            isGrouped -> 1.dp
                                            else -> 0.5.dp
                                        },
                                        color = when {
                                            isDragged -> MaterialTheme.colorScheme.primary
                                            isDropHighlighted -> MaterialTheme.colorScheme.secondary
                                            isActive -> MaterialTheme.colorScheme.primary
                                            isGrouped -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                                            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                        },
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .zIndex(if (isDragged) 10f else 0f)
                                        .graphicsLayer {
                                            alpha = if (isDragged) 0.78f else 1f
                                            scaleX = if (isDragged) 1.06f else 1f
                                            scaleY = if (isDragged) 1.06f else 1f
                                        }
                                        .onGloballyPositioned { coords ->
                                            itemBounds[entry.stableKey] = coords.boundsInWindow()
                                        }
                                        .drawWithContent {
                                            drawContent()
                                            if (insertionSide != null) {
                                                val barWidth = 3.dp.toPx()
                                                val x = if (insertionSide == InsertionSide.LEFT) {
                                                    0f
                                                } else {
                                                    size.width - barWidth
                                                }
                                                drawRect(
                                                    color = insertionBarColor,
                                                    topLeft = Offset(x, 4.dp.toPx()),
                                                    size = androidx.compose.ui.geometry.Size(
                                                        barWidth,
                                                        (size.height - 8.dp.toPx()).coerceAtLeast(4f),
                                                    ),
                                                )
                                            }
                                        }
                                        .pointerInput(tab.id) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { localOffset ->
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    val selfRect = itemBounds[entry.stableKey] ?: Rect.Zero
                                                    draggedTabId = tab.id
                                                    val startWindow = Offset(
                                                        selfRect.left + localOffset.x,
                                                        selfRect.top + localOffset.y,
                                                    )
                                                    dragPointerInWindow = startWindow
                                                    activeDropCandidate =
                                                        resolveDropCandidate(startWindow.x, tab.id)
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    val next = (dragPointerInWindow ?: Offset.Zero) + dragAmount
                                                    dragPointerInWindow = next
                                                    activeDropCandidate =
                                                        resolveDropCandidate(next.x, tab.id)
                                                },
                                                onDragEnd = {
                                                    val candidate = activeDropCandidate
                                                    val sourceId = draggedTabId
                                                    draggedTabId = null
                                                    dragPointerInWindow = null
                                                    activeDropCandidate = null
                                                    if (sourceId != null && candidate != null) {
                                                        currentOnApplyDrop(sourceId, candidate.action)
                                                    }
                                                },
                                                onDragCancel = {
                                                    draggedTabId = null
                                                    dragPointerInWindow = null
                                                    activeDropCandidate = null
                                                },
                                            )
                                        }
                                        .clickable { onSelectTab(tab.id) }
                                        .testTag("tab_strip_pill_${tab.id}"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 10.dp, end = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = displayTitle,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isActive) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(min = 36.dp, max = 128.dp),
                                        )
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clickable { onCloseTab(tab.id) }
                                                .testTag("tab_strip_close_${tab.id}"),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = stringResource(
                                                    R.string.cd_close_tab,
                                                    displayTitle,
                                                ),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .combinedClickable(
                            onClick = onNewTab,
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onRestoreClosedTab()
                            },
                        )
                        .testTag("tab_strip_new_tab_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.tabs_restore_closed_cd),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (showBottomDivider) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                )
            }
        }
    }
}
