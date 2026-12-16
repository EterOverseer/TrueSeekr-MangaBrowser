package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.browser.AdBlockEngine
import com.example.browser.UrlUtils
import com.example.data.db.TabEntity
import com.example.ui.BrowserSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabsBottomSheet(
    tabs: List<TabEntity>,
    activeTabId: Long,
    onSelectTab: (Long) -> Unit,
    onCloseTab: (Long) -> Unit,
    onNewTab: () -> Unit,
    onDismiss: () -> Unit,
) {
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

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tabs, key = { it.id }) { tab ->
                    val isActive = tab.id == activeTabId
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
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMenuSheet(
    currentUrl: String,
    isBookmarked: Boolean,
    isDesktopMode: Boolean,
    isGlobalAdBlockEnabled: Boolean,
    isSiteAdBlockEnabled: Boolean,
    mangaJobActive: Boolean,
    onSaveMangaClick: () -> Unit,
    onOpenLibraryClick: () -> Unit,
    onImportZipClick: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenSheet: (BrowserSheet) -> Unit,
    onToggleDesktopMode: () -> Unit,
    onToggleSiteAdBlock: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val isWebPage = UrlUtils.isHttpOrHttps(currentUrl)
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.menu_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (isWebPage || mangaJobActive) {
                MenuActionRow(
                    icon = Icons.Rounded.CollectionsBookmark,
                    label = stringResource(R.string.manga_save_button),
                    onClick = {
                        onDismiss()
                        onSaveMangaClick()
                    },
                    testTag = "menu_save_manga",
                )
            }

            MenuActionRow(
                icon = Icons.Rounded.LibraryBooks,
                label = stringResource(R.string.menu_library),
                onClick = {
                    onDismiss()
                    onOpenLibraryClick()
                },
                testTag = "menu_library",
            )

            MenuActionRow(
                icon = Icons.Rounded.FolderZip,
                label = stringResource(R.string.library_import_zip_full),
                onClick = {
                    onDismiss()
                    onImportZipClick()
                },
                testTag = "menu_import_zip",
            )

            if (isWebPage) {
                MenuActionRow(
                    icon = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                    label = stringResource(
                        if (isBookmarked) R.string.menu_bookmark_remove else R.string.menu_bookmark_add,
                    ),
                    onClick = {
                        onToggleBookmark()
                        onDismiss()
                    },
                    testTag = "menu_bookmark_toggle",
                )
            }

            MenuActionRow(
                icon = Icons.Rounded.Bookmarks,
                label = stringResource(R.string.menu_bookmarks),
                onClick = { onOpenSheet(BrowserSheet.BOOKMARKS) },
                testTag = "menu_bookmarks",
            )
            MenuActionRow(
                icon = Icons.Rounded.History,
                label = stringResource(R.string.menu_history),
                onClick = { onOpenSheet(BrowserSheet.HISTORY) },
                testTag = "menu_history",
            )
            MenuActionRow(
                icon = Icons.Rounded.Download,
                label = stringResource(R.string.menu_downloads),
                onClick = { onOpenSheet(BrowserSheet.DOWNLOADS) },
                testTag = "menu_downloads",
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
            )

            MenuSwitchRow(
                icon = Icons.Rounded.DesktopWindows,
                label = stringResource(R.string.menu_desktop_mode),
                checked = isDesktopMode,
                enabled = true,
                onCheckedChange = {
                    onToggleDesktopMode()
                    onDismiss()
                },
                testTag = "menu_desktop_switch",
            )

            if (isWebPage) {
                MenuSwitchRow(
                    icon = Icons.Rounded.Shield,
                    label = stringResource(R.string.menu_adblock_site),
                    checked = isSiteAdBlockEnabled,
                    enabled = isGlobalAdBlockEnabled,
                    onCheckedChange = { enabled ->
                        onToggleSiteAdBlock(enabled)
                    },
                    testTag = "menu_site_adblock_switch",
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
            )

            MenuActionRow(
                icon = Icons.Rounded.Settings,
                label = stringResource(R.string.menu_settings),
                onClick = { onOpenSheet(BrowserSheet.SETTINGS) },
                testTag = "menu_settings",
            )
            Spacer(modifier = Modifier.height(12.dp))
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
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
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
