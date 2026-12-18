package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.browser.AdBlockEngine
import com.example.browser.BrowserActionId
import com.example.browser.BrowserActionRegistry
import com.example.browser.BrowserActionSpec
import com.example.browser.BrowserCustomLayoutConfig
import com.example.browser.BrowserCustomLayoutManager
import com.example.browser.GroupManagementExitAction
import com.example.browser.GroupOrganizerDraft
import com.example.browser.MenuAnimationConfig
import com.example.browser.MenuAnimationSpeed
import com.example.browser.MenuStyle
import com.example.browser.TabGroupManager
import com.example.browser.TabSheetEntry
import com.example.browser.TabWorkspaceState
import com.example.browser.UrlUtils
import com.example.data.db.TabEntity
import com.example.data.db.TabGroupEntity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabsBottomSheet(
    tabs: List<TabEntity>,
    tabGroups: List<TabGroupEntity> = emptyList(),
    tabSheetEntries: List<TabSheetEntry>,
    activeTabId: Long,
    initialOrganizeMode: Boolean = false,
    confirmBeforeExitingGroup: Boolean = true,
    onSelectTab: (Long) -> Unit,
    onCloseTab: (Long) -> Unit,
    onNewTab: () -> Unit,
    onToggleGroupExpanded: (Long) -> Unit,
    onRenameGroup: (Long, String) -> Unit,
    onUngroup: (Long) -> Unit,
    onCloseGroup: (Long) -> Unit,
    onSaveOrganizedWorkspace: (TabWorkspaceState) -> Unit = {},
    onConsumedInitialOrganizeMode: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var renameTarget by remember { mutableStateOf<TabGroupEntity?>(null) }
    var renameDraft by remember { mutableStateOf("") }

    var isOrganizingGroups by remember { mutableStateOf(initialOrganizeMode) }
    var organizerDraft by remember {
        mutableStateOf(
            if (initialOrganizeMode) {
                TabGroupManager.startOrganizerDraft(TabWorkspaceState(tabs, tabGroups))
            } else {
                null
            },
        )
    }
    var openedDirectlyToOrganizer by remember { mutableStateOf(initialOrganizeMode) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var newGroupTitleDraft by remember { mutableStateOf("") }
    var showExitConfirmDialog by remember { mutableStateOf(false) }

    LaunchedEffect(initialOrganizeMode) {
        if (initialOrganizeMode) {
            organizerDraft = TabGroupManager.startOrganizerDraft(TabWorkspaceState(tabs, tabGroups))
            isOrganizingGroups = true
            openedDirectlyToOrganizer = true
            onConsumedInitialOrganizeMode()
        }
    }

    fun exitGroupOrganizer() {
        showExitConfirmDialog = false
        showCreateGroupDialog = false
        organizerDraft = null
        isOrganizingGroups = false
        if (openedDirectlyToOrganizer) {
            openedDirectlyToOrganizer = false
            onDismiss()
        }
    }

    fun requestExitGroupOrganizer() {
        when (TabGroupManager.resolveExitRequest(confirmBeforeExitingGroup)) {
            GroupManagementExitAction.SHOW_CONFIRMATION -> {
                showExitConfirmDialog = true
            }

            GroupManagementExitAction.EXIT_IMMEDIATELY -> {
                exitGroupOrganizer()
            }
        }
    }

    BackHandler(enabled = isOrganizingGroups) {
        requestExitGroupOrganizer()
    }

    if (renameTarget != null) {
        val group = renameTarget!!
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.tab_group_rename)) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = { Text(stringResource(R.string.tab_group_rename_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (isOrganizingGroups) {
                            organizerDraft = organizerDraft?.renameGroup(group.id, renameDraft)
                        } else {
                            onRenameGroup(group.id, renameDraft)
                        }
                        renameTarget = null
                    },
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showCreateGroupDialog) {
        AlertDialog(
            onDismissRequest = { showCreateGroupDialog = false },
            title = { Text(stringResource(R.string.group_management_create_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = newGroupTitleDraft,
                    onValueChange = { newGroupTitleDraft = it },
                    label = { Text(stringResource(R.string.group_management_create_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_create_name_input"),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        organizerDraft = organizerDraft?.createGroup(newGroupTitleDraft)
                        newGroupTitleDraft = ""
                        showCreateGroupDialog = false
                    },
                    enabled = newGroupTitleDraft.isNotBlank(),
                    modifier = Modifier.testTag("group_create_confirm_button"),
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateGroupDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showExitConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showExitConfirmDialog = false },
            title = { Text(stringResource(R.string.group_exit_confirm_title)) },
            text = { Text(stringResource(R.string.group_exit_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = { exitGroupOrganizer() },
                    modifier = Modifier.testTag("group_exit_confirm_button"),
                ) {
                    Text(
                        text = stringResource(R.string.group_exit_confirm_leave),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showExitConfirmDialog = false },
                    modifier = Modifier.testTag("group_exit_stay_button"),
                ) {
                    Text(stringResource(R.string.group_exit_confirm_stay))
                }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (isOrganizingGroups) {
                requestExitGroupOrganizer()
            } else {
                onDismiss()
            }
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        if (isOrganizingGroups && organizerDraft != null) {
            val draft = organizerDraft!!
            GroupOrganizerSheetContent(
                draft = draft,
                activeTabId = activeTabId,
                onCreateGroupClick = {
                    val suggested = context.getString(
                        R.string.tab_group_default_name,
                        draft.groups.size + 1,
                    )
                    newGroupTitleDraft = suggested
                    showCreateGroupDialog = true
                },
                onRenameGroupClick = { group ->
                    renameDraft = group.title
                    renameTarget = group
                },
                onUngroupClick = { groupId ->
                    organizerDraft = organizerDraft?.ungroup(groupId)
                },
                onAssignTabToGroup = { tabId, groupId ->
                    organizerDraft = organizerDraft?.assignTabToGroup(tabId, groupId)
                },
                onSave = {
                    onSaveOrganizedWorkspace(draft.buildCommitState())
                    exitGroupOrganizer()
                },
                onCloseX = { requestExitGroupOrganizer() },
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.tabs_title, tabs.size),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = {
                                organizerDraft = TabGroupManager.startOrganizerDraft(
                                    TabWorkspaceState(tabs, tabGroups),
                                )
                                openedDirectlyToOrganizer = false
                                isOrganizingGroups = true
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("tabs_open_group_management_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Workspaces,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.group_management_open))
                        }
                        Button(
                            onClick = onNewTab,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("new_tab_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.tabs_new))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(tabSheetEntries, key = { it.stableKey }) { entry ->
                        when (entry) {
                            is TabSheetEntry.StandaloneTab -> {
                                TabSheetRowCard(
                                    tab = entry.tab,
                                    isActive = entry.tab.id == activeTabId,
                                    onSelectTab = onSelectTab,
                                    onCloseTab = onCloseTab,
                                )
                            }

                            is TabSheetEntry.GroupSection -> {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (entry.containsActiveTab) {
                                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                    },
                                    border = BorderStroke(
                                        width = if (entry.containsActiveTab) 1.5.dp else 1.dp,
                                        color = if (entry.containsActiveTab) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                                        },
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("tabs_sheet_group_${entry.group.id}"),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .clickable { onToggleGroupExpanded(entry.group.id) },
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.FolderCopy,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(
                                                    R.string.tab_group_chip_label,
                                                    entry.group.title,
                                                    entry.tabs.size,
                                                ),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(
                                                onClick = {
                                                    renameDraft = entry.group.title
                                                    renameTarget = entry.group
                                                },
                                                modifier = Modifier.minimumInteractiveComponentSize(),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DriveFileRenameOutline,
                                                    contentDescription = stringResource(R.string.tab_group_rename),
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                            IconButton(
                                                onClick = { onUngroup(entry.group.id) },
                                                modifier = Modifier.minimumInteractiveComponentSize(),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.LinkOff,
                                                    contentDescription = stringResource(R.string.tab_group_ungroup),
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                            IconButton(
                                                onClick = { onCloseGroup(entry.group.id) },
                                                modifier = Modifier.minimumInteractiveComponentSize(),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = stringResource(R.string.tab_group_close),
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                            Icon(
                                                imageVector = if (entry.group.isExpanded) {
                                                    Icons.Rounded.ExpandLess
                                                } else {
                                                    Icons.Rounded.ExpandMore
                                                },
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }

                                        AnimatedVisibility(visible = entry.group.isExpanded) {
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                entry.tabs.forEach { member ->
                                                    TabSheetRowCard(
                                                        tab = member,
                                                        isActive = member.id == activeTabId,
                                                        onSelectTab = onSelectTab,
                                                        onCloseTab = onCloseTab,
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
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun GroupOrganizerSheetContent(
    draft: GroupOrganizerDraft,
    activeTabId: Long,
    onCreateGroupClick: () -> Unit,
    onRenameGroupClick: (TabGroupEntity) -> Unit,
    onUngroupClick: (Long) -> Unit,
    onAssignTabToGroup: (tabId: Long, targetGroupId: Long?) -> Unit,
    onSave: () -> Unit,
    onCloseX: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onCloseX,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("group_management_close_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.group_management_close_cd),
                )
            }
            Text(
                text = stringResource(R.string.group_management_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Button(
                onClick = onSave,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("group_management_save_button"),
            ) {
                Text(stringResource(R.string.group_management_save))
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.group_management_tab_move_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = onCreateGroupClick,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("group_management_create_button"),
            ) {
                Text(stringResource(R.string.group_management_create_new))
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 440.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(draft.groups, key = { "org_group_${it.id}" }) { group ->
                val members = draft.tabs.filter { it.groupId == group.id }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.38f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("organizer_group_${group.id}"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderCopy,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    R.string.tab_group_chip_label,
                                    group.title,
                                    members.size,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { onRenameGroupClick(group) },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DriveFileRenameOutline,
                                    contentDescription = stringResource(R.string.tab_group_rename),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = { onUngroupClick(group.id) },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LinkOff,
                                    contentDescription = stringResource(R.string.tab_group_ungroup),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        if (members.isEmpty()) {
                            Text(
                                text = stringResource(R.string.group_management_empty_group_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        } else {
                            members.forEach { member ->
                                OrganizerTabRow(
                                    tab = member,
                                    isActive = member.id == activeTabId,
                                    groups = draft.groups,
                                    onAssignToGroup = { targetGroupId ->
                                        onAssignTabToGroup(member.id, targetGroupId)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            val ungrouped = draft.tabs.filter { tab ->
                tab.groupId == null || draft.groups.none { it.id == tab.groupId }
            }
            if (ungrouped.isNotEmpty()) {
                item(key = "org_ungrouped_header") {
                    Text(
                        text = stringResource(R.string.group_management_no_group),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
                items(ungrouped, key = { "org_tab_${it.id}" }) { tab ->
                    OrganizerTabRow(
                        tab = tab,
                        isActive = tab.id == activeTabId,
                        groups = draft.groups,
                        onAssignToGroup = { targetGroupId ->
                            onAssignTabToGroup(tab.id, targetGroupId)
                        },
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun OrganizerTabRow(
    tab: TabEntity,
    isActive: Boolean,
    groups: List<TabGroupEntity>,
    onAssignToGroup: (Long?) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isHome = UrlUtils.isHomeUrl(tab.url)
    val title = when {
        isHome -> stringResource(R.string.tabs_home_title)
        tab.title.isNotBlank() -> tab.title
        else -> stringResource(R.string.tabs_untitled)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("organizer_tab_${tab.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (tab.isDesktopMode) {
                    Icons.Rounded.DesktopWindows
                } else {
                    Icons.Rounded.Public
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("organizer_move_tab_${tab.id}"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.DriveFileMove,
                        contentDescription = stringResource(R.string.group_management_assign_title),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    if (tab.groupId != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.group_management_no_group)) },
                            onClick = {
                                menuExpanded = false
                                onAssignToGroup(null)
                            },
                        )
                    }
                    groups.forEach { targetGroup ->
                        if (targetGroup.id != tab.groupId) {
                            DropdownMenuItem(
                                text = { Text(targetGroup.title) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.FolderCopy, contentDescription = null)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onAssignToGroup(targetGroup.id)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabSheetRowCard(
    tab: TabEntity,
    isActive: Boolean,
    onSelectTab: (Long) -> Unit,
    onCloseTab: (Long) -> Unit,
) {
    val isHome = UrlUtils.isHomeUrl(tab.url)
    val title = when {
        isHome -> stringResource(R.string.tabs_home_title)
        tab.title.isNotBlank() -> tab.title
        else -> stringResource(R.string.tabs_untitled)
    }
    val subtitle = if (isHome) {
        stringResource(R.string.app_name)
    } else {
        UrlUtils.displayHostOrUrl(tab.url)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 0.5.dp,
            color = if (isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelectTab(tab.id) }
            .testTag("tab_item_${tab.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (tab.isDesktopMode) {
                    Icons.Rounded.DesktopWindows
                } else {
                    Icons.Rounded.Public
                },
                contentDescription = null,
                tint = if (isActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = { onCloseTab(tab.id) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("close_tab_${tab.id}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close_tab, title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMenuSheet(
    visible: Boolean = true,
    menuStyle: MenuStyle,
    menuAnimationEnabled: Boolean = true,
    menuAnimationSpeed: MenuAnimationSpeed = MenuAnimationSpeed.NORMAL,
    menuActionIds: List<String>,
    currentUrl: String,
    isBookmarked: Boolean,
    isDesktopMode: Boolean,
    isGlobalAdBlockEnabled: Boolean,
    isSiteAdBlockEnabled: Boolean,
    blockedAdsCount: Int,
    blockedPopupsCount: Int,
    mangaJobActive: Boolean,
    onExecuteAction: (String) -> Unit,
    onAddCurrentBookmark: () -> Unit,
    onToggleGlobalAdBlock: (Boolean) -> Unit,
    onToggleSiteAdBlock: (Boolean) -> Unit,
    onOpenShieldDetails: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isWebPage = UrlUtils.isHttpOrHttps(currentUrl)
    val hostKey = AdBlockEngine.normalizeSiteKey(currentUrl)
    var adblockExpanded by remember { mutableStateOf(false) }

    val animDurationMillis = MenuAnimationConfig(
        enabled = menuAnimationEnabled,
        speed = menuAnimationSpeed,
    ).effectiveDurationMillis

    val transitionState = remember { MutableTransitionState(visible) }
    LaunchedEffect(visible, menuAnimationEnabled) {
        if (visible) {
            adblockExpanded = false
        }
        transitionState.targetState = visible
    }

    val shouldRender = if (menuAnimationEnabled) {
        visible || transitionState.currentState || transitionState.targetState
    } else {
        visible
    }
    if (!shouldRender) return

    BackHandler(enabled = visible) {
        onDismiss()
    }

    val orderedSpecs = remember(menuActionIds) {
        BrowserCustomLayoutManager()
            .sanitize(
                BrowserCustomLayoutConfig(
                    bottomBarIds = emptyList(),
                    menuIds = menuActionIds,
                ),
            )
            .menuIds
            .mapNotNull { BrowserActionRegistry.find(it) }
    }

    val sheetContent: @Composable () -> Unit = {
        Surface(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .heightIn(max = 620.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {}
                .testTag("browser_menu_sheet"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    BottomSheetDefaults.DragHandle()
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.menu_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    if (menuStyle == MenuStyle.CARD) {
                        val rows = orderedSpecs.chunked(2)
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            rows.forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    pair.forEach { spec ->
                                        Box(modifier = Modifier.weight(1f)) {
                                            MenuCardTile(
                                                spec = spec,
                                                isWebPage = isWebPage,
                                                isBookmarked = isBookmarked,
                                                isDesktopMode = isDesktopMode,
                                                isGlobalAdBlockEnabled = isGlobalAdBlockEnabled,
                                                isSiteAdBlockEnabled = isSiteAdBlockEnabled,
                                                adblockExpanded = adblockExpanded,
                                                mangaJobActive = mangaJobActive,
                                                onToggleAdBlockExpand = {
                                                    adblockExpanded = !adblockExpanded
                                                },
                                                onAddBookmark = {
                                                    onAddCurrentBookmark()
                                                },
                                                onTrigger = { onExecuteAction(spec.id) },
                                            )
                                        }
                                    }
                                    if (pair.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }

                                if (pair.any { it.id == BrowserActionId.ADBLOCK.id }) {
                                    AnimatedVisibility(visible = adblockExpanded) {
                                        AdBlockExpandedPanel(
                                            isWebPage = isWebPage,
                                            hostKey = hostKey,
                                            isGlobalAdBlockEnabled = isGlobalAdBlockEnabled,
                                            isSiteAdBlockEnabled = isSiteAdBlockEnabled,
                                            blockedAdsCount = blockedAdsCount,
                                            blockedPopupsCount = blockedPopupsCount,
                                            onToggleGlobalAdBlock = onToggleGlobalAdBlock,
                                            onToggleSiteAdBlock = onToggleSiteAdBlock,
                                            onOpenShieldDetails = onOpenShieldDetails,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    orderedSpecs.forEach { spec ->
                        when (BrowserActionId.fromId(spec.id)) {
                            BrowserActionId.SAVE_MANGA -> {
                                val enabled = isWebPage || mangaJobActive
                                MenuActionRow(
                                    icon = spec.icon,
                                    label = stringResource(spec.labelRes),
                                    enabled = enabled,
                                    onClick = { onExecuteAction(spec.id) },
                                    testTag = "menu_save_manga",
                                )
                            }

                            BrowserActionId.BOOKMARKS -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .clickable { onExecuteAction(spec.id) }
                                        .padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 6.dp)
                                        .testTag("menu_bookmarks"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = spec.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Text(
                                        text = stringResource(spec.labelRes),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (isWebPage) {
                                        IconButton(
                                            onClick = onAddCurrentBookmark,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("menu_bookmark_quick_add"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Add,
                                                contentDescription = stringResource(R.string.menu_bookmark_add),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }

                            BrowserActionId.DESKTOP_MODE -> {
                                MenuSwitchRow(
                                    icon = spec.icon,
                                    label = stringResource(spec.labelRes),
                                    checked = isDesktopMode,
                                    enabled = true,
                                    onCheckedChange = { onExecuteAction(spec.id) },
                                    testTag = "menu_desktop_switch",
                                )
                            }

                            BrowserActionId.ADBLOCK -> {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .clickable { adblockExpanded = !adblockExpanded }
                                            .padding(horizontal = 8.dp, vertical = 10.dp)
                                            .testTag("menu_adblock_collapsed"),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = spec.icon,
                                            contentDescription = null,
                                            tint = if (isGlobalAdBlockEnabled && (!isWebPage || isSiteAdBlockEnabled)) {
                                                MaterialTheme.colorScheme.secondary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.size(22.dp),
                                        )
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Text(
                                            text = stringResource(spec.labelRes),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = stringResource(
                                                if (isGlobalAdBlockEnabled && (!isWebPage || isSiteAdBlockEnabled)) {
                                                    R.string.menu_adblock_expanded_on
                                                } else {
                                                    R.string.menu_adblock_expanded_off
                                                },
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isGlobalAdBlockEnabled && (!isWebPage || isSiteAdBlockEnabled)) {
                                                MaterialTheme.colorScheme.secondary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            imageVector = if (adblockExpanded) {
                                                Icons.Rounded.ExpandLess
                                            } else {
                                                Icons.Rounded.ExpandMore
                                            },
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }

                                    AnimatedVisibility(visible = adblockExpanded) {
                                        AdBlockExpandedPanel(
                                            isWebPage = isWebPage,
                                            hostKey = hostKey,
                                            isGlobalAdBlockEnabled = isGlobalAdBlockEnabled,
                                            isSiteAdBlockEnabled = isSiteAdBlockEnabled,
                                            blockedAdsCount = blockedAdsCount,
                                            blockedPopupsCount = blockedPopupsCount,
                                            onToggleGlobalAdBlock = onToggleGlobalAdBlock,
                                            onToggleSiteAdBlock = onToggleSiteAdBlock,
                                            onOpenShieldDetails = onOpenShieldDetails,
                                        )
                                    }
                                }
                            }

                            else -> {
                                MenuActionRow(
                                    icon = spec.icon,
                                    label = stringResource(spec.labelRes),
                                    enabled = true,
                                    onClick = { onExecuteAction(spec.id) },
                                    testTag = "menu_${spec.id}",
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (menuAnimationEnabled) {
            AnimatedVisibility(
                visibleState = transitionState,
                enter = fadeIn(animationSpec = tween(durationMillis = animDurationMillis)),
                exit = fadeOut(animationSpec = tween(durationMillis = animDurationMillis)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.52f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onDismiss() }
                        .testTag("browser_menu_scrim"),
                )
            }

            AnimatedVisibility(
                visibleState = transitionState,
                enter = slideInVertically(
                    animationSpec = tween(
                        durationMillis = animDurationMillis,
                        easing = FastOutSlowInEasing,
                    ),
                ) { fullHeight -> fullHeight } + fadeIn(
                    animationSpec = tween(durationMillis = animDurationMillis),
                ),
                exit = slideOutVertically(
                    animationSpec = tween(
                        durationMillis = animDurationMillis,
                        easing = FastOutSlowInEasing,
                    ),
                ) { fullHeight -> fullHeight } + fadeOut(
                    animationSpec = tween(durationMillis = animDurationMillis),
                ),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                sheetContent()
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.52f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onDismiss() }
                    .testTag("browser_menu_scrim"),
            )
            Box(modifier = Modifier.align(Alignment.BottomCenter)) {
                sheetContent()
            }
        }
    }
}

@Composable
private fun MenuCardTile(
    spec: BrowserActionSpec,
    isWebPage: Boolean,
    isBookmarked: Boolean,
    isDesktopMode: Boolean,
    isGlobalAdBlockEnabled: Boolean,
    isSiteAdBlockEnabled: Boolean,
    adblockExpanded: Boolean,
    mangaJobActive: Boolean,
    onToggleAdBlockExpand: () -> Unit,
    onAddBookmark: () -> Unit,
    onTrigger: () -> Unit,
) {
    val actionId = BrowserActionId.fromId(spec.id)
    val enabled = when (actionId) {
        BrowserActionId.SAVE_MANGA -> isWebPage || mangaJobActive
        else -> true
    }
    val activeAccent = when (actionId) {
        BrowserActionId.DESKTOP_MODE -> isDesktopMode
        BrowserActionId.ADBLOCK -> isGlobalAdBlockEnabled && (!isWebPage || isSiteAdBlockEnabled)
        BrowserActionId.BOOKMARKS -> isBookmarked
        else -> false
    }

    val containerColor = when {
        actionId == BrowserActionId.ADBLOCK && adblockExpanded ->
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
        activeAccent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        enabled -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(
            width = 1.dp,
            color = if (activeAccent || (actionId == BrowserActionId.ADBLOCK && adblockExpanded)) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 82.dp)
            .clickable(enabled = enabled) {
                if (actionId == BrowserActionId.ADBLOCK) {
                    onToggleAdBlockExpand()
                } else {
                    onTrigger()
                }
            }
            .testTag("menu_card_${spec.id}"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = null,
                    tint = when {
                        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        actionId == BrowserActionId.ADBLOCK && activeAccent -> MaterialTheme.colorScheme.secondary
                        activeAccent -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(spec.labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            if (actionId == BrowserActionId.ADBLOCK) {
                Icon(
                    imageVector = if (adblockExpanded) {
                        Icons.Rounded.ExpandLess
                    } else {
                        Icons.Rounded.ExpandMore
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(18.dp),
                )
            }

            if (actionId == BrowserActionId.BOOKMARKS && isWebPage) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .minimumInteractiveComponentSize()
                        .clickable { onAddBookmark() }
                        .testTag("menu_bookmark_quick_add"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.menu_bookmark_add),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(4.dp)
                            .size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AdBlockExpandedPanel(
    isWebPage: Boolean,
    hostKey: String,
    isGlobalAdBlockEnabled: Boolean,
    isSiteAdBlockEnabled: Boolean,
    blockedAdsCount: Int,
    blockedPopupsCount: Int,
    onToggleGlobalAdBlock: (Boolean) -> Unit,
    onToggleSiteAdBlock: (Boolean) -> Unit,
    onOpenShieldDetails: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .testTag("menu_adblock_expanded_panel"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.menu_adblock_global_label),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = isGlobalAdBlockEnabled,
                    onCheckedChange = onToggleGlobalAdBlock,
                    modifier = Modifier.testTag("menu_adblock_global_switch"),
                )
            }

            if (isWebPage && hostKey.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.shield_adblock_site_label, hostKey),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = isSiteAdBlockEnabled,
                        enabled = isGlobalAdBlockEnabled,
                        onCheckedChange = onToggleSiteAdBlock,
                        modifier = Modifier.testTag("menu_site_adblock_switch"),
                    )
                }
                Text(
                    text = "${
                        stringResource(R.string.shield_ads_blocked_count, blockedAdsCount)
                    } • ${
                        stringResource(R.string.shield_popups_blocked_count, blockedPopupsCount)
                    }",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedButton(
                onClick = onOpenShieldDetails,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.menu_adblock_open_shield))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShieldDetailsSheet(
    currentUrl: String,
    isGlobalAdBlockEnabled: Boolean,
    isSiteAdBlockEnabled: Boolean,
    blockedAdsCount: Int,
    blockedPopupsCount: Int,
    onToggleSiteAdBlock: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val isWebPage = UrlUtils.isHttpOrHttps(currentUrl)
    val isHttps = UrlUtils.isHttps(currentUrl)
    val hostKey = AdBlockEngine.normalizeSiteKey(currentUrl)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Text(
                text = stringResource(R.string.shield_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(modifier = Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when {
                        !isWebPage -> Icons.Rounded.Security
                        isHttps -> Icons.Rounded.Lock
                        else -> Icons.Rounded.WarningAmber
                    },
                    contentDescription = null,
                    tint = when {
                        !isWebPage -> MaterialTheme.colorScheme.primary
                        isHttps -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.tertiary
                    },
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = when {
                        !isWebPage -> stringResource(R.string.shield_local_page)
                        isHttps -> stringResource(R.string.shield_https_secure)
                        else -> stringResource(R.string.shield_http_insecure)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            if (isWebPage && hostKey.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.shield_adblock_site_label, hostKey),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                if (!isGlobalAdBlockEnabled) {
                                    Text(
                                        text = stringResource(R.string.shield_adblock_global_off),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.tertiary,
                                    )
                                }
                            }
                            Switch(
                                checked = isSiteAdBlockEnabled,
                                enabled = isGlobalAdBlockEnabled,
                                onCheckedChange = onToggleSiteAdBlock,
                                modifier = Modifier.testTag("shield_site_adblock_switch"),
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.shield_ads_blocked_count, blockedAdsCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.shield_popups_blocked_count, blockedPopupsCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun MenuActionRow(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
            },
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
            },
        )
    }
}

@Composable
private fun MenuSwitchRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            },
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            },
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}
