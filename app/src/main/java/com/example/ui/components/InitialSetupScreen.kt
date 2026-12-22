package com.example.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.manga.DirectoryAccessStatus
import com.example.manga.DirectoryHealthSnapshot
import com.example.manga.SystemDirectoryRoleStatus

@Composable
fun InitialSetupScreen(
    health: DirectoryHealthSnapshot,
    canDismissBack: Boolean,
    onChooseRootFolder: () -> Unit,
    onChooseMangaFolder: () -> Unit,
    onChooseConverterPath: () -> Unit,
    onChooseExcluderManga: () -> Unit,
    onNotificationPermissionResult: (Boolean) -> Unit,
    onContinueAllReady: () -> Unit,
    onContinueLimited: () -> Unit,
    onImportBackup: (() -> Unit)? = null,
) {
    BackHandler(enabled = canDismissBack) {
        if (health.allRequiredReady) {
            onContinueAllReady()
        } else {
            onContinueLimited()
        }
    }

    val showSingleRootFolderPicker = !health.mangaFolder.isConfigured &&
        !health.cbzConverterPath.isConfigured && !health.excluderManga.isConfigured

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        onNotificationPermissionResult(granted)
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .testTag("initial_setup_screen"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 600.dp)
                    .align(Alignment.CenterHorizontally)
                    .fillMaxWidth(),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.setup_title),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (health.anyConfiguredNeedsReconnection) {
                                stringResource(R.string.setup_reconnect_subtitle)
                            } else {
                                stringResource(R.string.setup_subtitle)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (onImportBackup != null) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("setup_import_backup_card"),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.UploadFile,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.setup_import_backup_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.setup_import_backup_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(
                                    onClick = onImportBackup,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("setup_import_backup_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.UploadFile,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.setup_import_backup_button))
                                }
                            }
                        }
                    }
                }

                if (showSingleRootFolderPicker) {
                    item {
                        SetupRootFolderCard(onPick = onChooseRootFolder)
                    }
                } else {
                    item {
                        SetupDirectoryRoleCard(
                            role = health.mangaFolder,
                            description = stringResource(R.string.settings_manga_folder_desc),
                            onPick = onChooseMangaFolder,
                            testTagPrefix = "setup_manga_folder",
                        )
                    }

                    item {
                        SetupDirectoryRoleCard(
                            role = health.cbzConverterPath,
                            description = stringResource(R.string.settings_converter_output_desc),
                            onPick = onChooseConverterPath,
                            testTagPrefix = "setup_converter_path",
                        )
                    }

                    item {
                        SetupDirectoryRoleCard(
                            role = health.excluderManga,
                            description = stringResource(R.string.settings_excluder_manga_desc),
                            onPick = onChooseExcluderManga,
                            testTagPrefix = "setup_excluder_manga",
                        )
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (health.notificationPermissionGranted) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("setup_notification_card"),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (health.notificationPermissionGranted) {
                                            Icons.Rounded.CheckCircle
                                        } else {
                                            Icons.Rounded.NotificationsActive
                                        },
                                        contentDescription = null,
                                        tint = if (health.notificationPermissionGranted) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.secondary
                                        },
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.setup_notifications_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.setup_notifications_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (health.notificationPermissionGranted) {
                                    Text(
                                        text = stringResource(R.string.setup_notifications_granted),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.setup_notifications_denied_note),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            notificationLauncher.launch(
                                                Manifest.permission.POST_NOTIFICATIONS,
                                            )
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("setup_grant_notification_button"),
                                    ) {
                                        Text(stringResource(R.string.setup_notifications_grant_button))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .align(Alignment.CenterHorizontally)
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!health.coreLibraryReady) {
                    Text(
                        text = stringResource(R.string.setup_required_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (!health.isExcluderReady) {
                    Text(
                        text = stringResource(R.string.excluder_manga_required_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (health.allRequiredReady) {
                    Button(
                        onClick = onContinueAllReady,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("setup_continue_button"),
                    ) {
                        Text(stringResource(R.string.setup_continue_button))
                    }
                } else {
                    Button(
                        onClick = onContinueLimited,
                        enabled = health.coreLibraryReady,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("setup_continue_limited_button"),
                    ) {
                        Text(stringResource(R.string.setup_continue_limited_button))
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupRootFolderCard(
    onPick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("setup_root_folder_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.setup_root_folder_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                text = stringResource(R.string.setup_root_folder_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onPick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("setup_root_folder_button"),
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.setup_root_folder_button))
            }
        }
    }
}

@Composable
private fun SetupDirectoryRoleCard(
    role: SystemDirectoryRoleStatus,
    description: String,
    onPick: () -> Unit,
    testTagPrefix: String,
) {
    val isGranted = role.accessStatus == DirectoryAccessStatus.ACCESS_GRANTED
    val needsReconnect = role.accessStatus == DirectoryAccessStatus.NEEDS_RECONNECTION

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isGranted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                needsReconnect -> MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when {
                        isGranted -> Icons.Rounded.CheckCircle
                        needsReconnect -> Icons.Rounded.WarningAmber
                        else -> Icons.Rounded.FolderOpen
                    },
                    contentDescription = null,
                    tint = when {
                        isGranted -> MaterialTheme.colorScheme.primary
                        needsReconnect -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = role.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                val badgeText = when (role.accessStatus) {
                    DirectoryAccessStatus.ACCESS_GRANTED ->
                        stringResource(R.string.dir_status_access_granted)
                    DirectoryAccessStatus.NEEDS_RECONNECTION ->
                        stringResource(R.string.dir_status_needs_reconnection)
                    DirectoryAccessStatus.ACCESS_MISSING ->
                        stringResource(R.string.dir_status_access_missing)
                }
                val badgeContainer = when (role.accessStatus) {
                    DirectoryAccessStatus.ACCESS_GRANTED -> MaterialTheme.colorScheme.primaryContainer
                    DirectoryAccessStatus.NEEDS_RECONNECTION -> MaterialTheme.colorScheme.errorContainer
                    DirectoryAccessStatus.ACCESS_MISSING -> MaterialTheme.colorScheme.surface
                }
                val badgeContent = when (role.accessStatus) {
                    DirectoryAccessStatus.ACCESS_GRANTED -> MaterialTheme.colorScheme.onPrimaryContainer
                    DirectoryAccessStatus.NEEDS_RECONNECTION -> MaterialTheme.colorScheme.onErrorContainer
                    DirectoryAccessStatus.ACCESS_MISSING -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeContainer,
                    modifier = Modifier.testTag("${testTagPrefix}_status_badge"),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeContent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (role.isConfigured) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.dir_status_configured),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (role.folderDisplayHint.isNotBlank()) {
                        Text(
                            text = role.folderDisplayHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onPick,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("${testTagPrefix}_choose_button"),
            ) {
                Text(
                    text = stringResource(
                        if (needsReconnect) {
                            R.string.setup_reconnect_folder_button
                        } else {
                            R.string.setup_choose_folder_button
                        },
                    ),
                )
            }
        }
    }
}
