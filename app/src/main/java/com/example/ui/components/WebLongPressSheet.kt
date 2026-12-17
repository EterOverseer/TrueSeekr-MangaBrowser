package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TabUnselected
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.browser.WebLongPressMenuSpec
import com.example.browser.WebLongPressTarget

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebLongPressSheet(
    target: WebLongPressTarget,
    onDismiss: () -> Unit,
    onOpenInNewTab: (String) -> Unit,
    onOpenInBackgroundTab: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onShareUrl: (String) -> Unit,
    onBookmarkUrl: (String, String?) -> Unit,
    onDownloadImage: (imageUrl: String, pageUrl: String) -> Unit,
    onCaptureManga: () -> Unit,
    onBlockImage: (imageUrl: String, pageUrl: String, blockEntireHost: Boolean) -> Unit,
) {
    val menuModel = remember(target) { WebLongPressMenuSpec.buildMenuModel(target) }
    var showBlockDialog by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val imageOptions = menuModel.imageOptions
    if (showBlockDialog && imageOptions != null) {
        AlertDialog(
            onDismissRequest = { showBlockDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text(stringResource(R.string.long_press_block_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.long_press_block_host_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            showBlockDialog = false
                            onBlockImage(imageOptions.url, target.pageUrl, false)
                            onDismiss()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("long_press_block_exact_button"),
                    ) {
                        Text(stringResource(R.string.long_press_block_exact_image))
                    }
                    if (imageOptions.canBlockEntireHost && imageOptions.imageHost.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                showBlockDialog = false
                                onBlockImage(imageOptions.url, target.pageUrl, true)
                                onDismiss()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("long_press_block_host_button"),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.long_press_block_entire_host,
                                    imageOptions.imageHost,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showBlockDialog = false },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("web_long_press_sheet"),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(
                        text = target.primaryDisplayUrl,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("long_press_target_url"),
                    )
                    if (menuModel.showSectionHeadings && !imageOptions?.url.isNullOrBlank() &&
                        imageOptions?.url != target.primaryDisplayUrl
                    ) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(
                                R.string.long_press_image_url_subline,
                                imageOptions?.url.orEmpty(),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val linkOptions = menuModel.linkOptions
            if (linkOptions != null) {
                if (menuModel.showSectionHeadings) {
                    Text(
                        text = stringResource(R.string.long_press_section_link),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }

                if (linkOptions.canOpenInNewTab) {
                    LongPressMenuItem(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        label = stringResource(R.string.long_press_open_new_tab),
                        testTag = "long_press_link_new_tab",
                        onClick = {
                            onOpenInNewTab(linkOptions.url)
                            onDismiss()
                        },
                    )
                }

                if (linkOptions.canOpenInBackgroundTab) {
                    LongPressMenuItem(
                        icon = Icons.Rounded.TabUnselected,
                        label = stringResource(R.string.long_press_open_bg_tab),
                        testTag = "long_press_link_bg_tab",
                        onClick = {
                            onOpenInBackgroundTab(linkOptions.url)
                            onDismiss()
                        },
                    )
                }

                if (linkOptions.canCopyLink) {
                    LongPressMenuItem(
                        icon = Icons.Rounded.ContentCopy,
                        label = stringResource(R.string.long_press_copy_link),
                        testTag = "long_press_link_copy",
                        onClick = {
                            onCopyUrl(linkOptions.url)
                            onDismiss()
                        },
                    )
                }

                if (linkOptions.canShareLink) {
                    LongPressMenuItem(
                        icon = Icons.Rounded.Share,
                        label = stringResource(R.string.long_press_share_link),
                        testTag = "long_press_link_share",
                        onClick = {
                            onShareUrl(linkOptions.url)
                            onDismiss()
                        },
                    )
                }

                if (linkOptions.canBookmark) {
                    LongPressMenuItem(
                        icon = Icons.Rounded.BookmarkAdd,
                        label = stringResource(R.string.long_press_save_bookmark),
                        testTag = "long_press_link_bookmark",
                        onClick = {
                            onBookmarkUrl(linkOptions.url, target.linkTitle)
                            onDismiss()
                        },
                    )
                }

                if (!linkOptions.limitationNote.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    ) {
                        Text(
                            text = linkOptions.limitationNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            if (linkOptions != null && imageOptions != null) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            }

            if (imageOptions != null) {
                if (menuModel.showSectionHeadings) {
                    Text(
                        text = stringResource(R.string.long_press_section_image),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }

                if (imageOptions.canOpenImageInNewTab) {
                    LongPressMenuItem(
                        icon = Icons.Rounded.Image,
                        label = stringResource(R.string.long_press_open_image_new_tab),
                        testTag = "long_press_image_new_tab",
                        onClick = {
                            onOpenInNewTab(imageOptions.url)
                            onDismiss()
                        },
                    )
                }

                if (imageOptions.canDownloadImage) {
                    LongPressMenuItem(
                        icon = Icons.Rounded.Download,
                        label = stringResource(R.string.long_press_download_image),
                        testTag = "long_press_image_download",
                        onClick = {
                            onDownloadImage(imageOptions.url, target.pageUrl)
                            onDismiss()
                        },
                    )
                }

                if (imageOptions.canCopyImageUrl) {
                    LongPressMenuItem(
                        icon = Icons.Rounded.ContentCopy,
                        label = stringResource(R.string.long_press_copy_image_link),
                        testTag = "long_press_image_copy",
                        onClick = {
                            onCopyUrl(imageOptions.url)
                            onDismiss()
                        },
                    )
                }

                if (imageOptions.canCaptureManga) {
                    LongPressMenuItem(
                        icon = Icons.Rounded.CollectionsBookmark,
                        label = stringResource(R.string.long_press_capture_manga),
                        testTag = "long_press_image_capture_manga",
                        onClick = {
                            onDismiss()
                            onCaptureManga()
                        },
                    )
                }

                if (imageOptions.canBlockImage) {
                    LongPressMenuItem(
                        icon = Icons.Rounded.Block,
                        label = stringResource(R.string.long_press_block_this_image),
                        tint = MaterialTheme.colorScheme.error,
                        testTag = "long_press_image_block",
                        onClick = { showBlockDialog = true },
                    )
                }

                if (!imageOptions.limitationNote.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    ) {
                        Text(
                            text = imageOptions.limitationNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun LongPressMenuItem(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (tint == MaterialTheme.colorScheme.onSurface) {
                MaterialTheme.colorScheme.primary
            } else {
                tint
            },
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = tint,
        )
    }
}
