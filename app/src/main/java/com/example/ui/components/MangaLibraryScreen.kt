package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.db.ReadingProgressEntity
import com.example.manga.CbzChapterItem
import com.example.manga.CbzReformatUiState
import com.example.manga.LibrarySeriesGroup
import com.example.manga.MangaLibraryUiState
import com.example.manga.QuickConverterUiState
import com.example.manga.SeriesEditUiState
import com.example.manga.formatBytes
import com.example.ui.theme.SeriesYellowBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun MangaLibraryScreen(
    state: MangaLibraryUiState,
    quickConverterState: QuickConverterUiState,
    seriesEditState: SeriesEditUiState,
    cbzReformatState: CbzReformatUiState,
    onClose: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onChooseFolder: () -> Unit,
    onRefresh: () -> Unit,
    onImportZipClick: () -> Unit,
    onQuickConverterClick: () -> Unit,
    onCbzReformatClick: () -> Unit,
    onReopenSeriesEdit: () -> Unit,
    onEditSeries: (LibrarySeriesGroup) -> Unit,
    onOpenChapter: (CbzChapterItem, List<CbzChapterItem>) -> Unit,
    onEditChapterInfo: (CbzChapterItem) -> Unit,
) {
    BackHandler {
        onClose()
    }

    val expandedSeries = remember { mutableStateMapOf<String, Boolean>() }
    val filteredGroups = remember(state.seriesGroups, state.searchQuery) {
        val q = state.searchQuery.trim()
        if (q.isEmpty()) {
            state.seriesGroups
        } else {
            state.seriesGroups.mapNotNull { group ->
                if (group.displayTitle.contains(q, ignoreCase = true)) {
                    group
                } else {
                    val matchingChapters = group.chapters.filter { ch ->
                        ch.displayTitle.contains(q, ignoreCase = true) ||
                            ch.fileName.contains(q, ignoreCase = true) ||
                            ch.comicInfo?.tags?.contains(q, ignoreCase = true) == true
                    }
                    if (matchingChapters.isEmpty()) null else group.copy(chapters = matchingChapters)
                }
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .testTag("manga_library_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header toolbar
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
                        .testTag("library_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                    )
                }

                Text(
                    text = stringResource(R.string.library_title),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                )

                IconButton(
                    onClick = onChooseFolder,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("library_choose_folder_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = stringResource(R.string.settings_manga_folder_choose),
                    )
                }

                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isScanning,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("library_refresh_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.library_refresh),
                    )
                }
            }

            // Action row: Import ZIP & Quick Converter side-by-side
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onImportZipClick,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("library_import_zip_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderZip,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.library_import_zip),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onQuickConverterClick,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("library_quick_converter_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesomeMotion,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.quick_converter_button),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Button(
                onClick = onCbzReformatClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .height(48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("library_cbz_reformat_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CleaningServices,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.cbz_reformat_button),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (quickConverterState.isJobActiveInBackground) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onQuickConverterClick)
                        .testTag("library_quick_converter_active_banner"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.quick_converter_progress,
                                quickConverterState.processedCount,
                                quickConverterState.totalSelectedCount,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        val total = quickConverterState.totalSelectedCount.coerceAtLeast(1)
                        LinearProgressIndicator(
                            progress = {
                                (quickConverterState.processedCount.toFloat() / total.toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (cbzReformatState.isJobActiveInBackground) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onCbzReformatClick)
                        .testTag("library_cbz_reformat_active_banner"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.cbz_reformat_progress,
                                cbzReformatState.processedCount,
                                cbzReformatState.totalSelectedCount,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        val total = cbzReformatState.totalSelectedCount.coerceAtLeast(1)
                        LinearProgressIndicator(
                            progress = {
                                (cbzReformatState.processedCount.toFloat() / total.toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (seriesEditState.isJobActiveInBackground) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onReopenSeriesEdit)
                        .testTag("library_series_edit_active_banner"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.series_edit_progress,
                                seriesEditState.processedCount,
                                seriesEditState.totalCount,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        val total = seriesEditState.totalCount.coerceAtLeast(1)
                        LinearProgressIndicator(
                            progress = {
                                (seriesEditState.processedCount.toFloat() / total.toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (state.isScanning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            }

            // Library folder info pill + search bar
            if (state.hasValidPermission) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val folderLabel = when {
                        state.isConverterDistinct &&
                            state.libraryFolderDisplay.isNotBlank() &&
                            state.converterFolderDisplay.isNotBlank() ->
                            "${state.libraryFolderDisplay} + ${state.converterFolderDisplay}"

                        state.libraryFolderDisplay.isNotBlank() -> state.libraryFolderDisplay
                        state.converterFolderDisplay.isNotBlank() -> state.converterFolderDisplay
                        else -> stringResource(R.string.settings_manga_folder)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = folderLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        val totalChapters = state.seriesGroups.sumOf { it.chapters.size }
                        Text(
                            text = stringResource(
                                R.string.library_counts,
                                state.seriesGroups.size,
                                totalChapters,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    if (state.seriesGroups.isNotEmpty()) {
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = onSearchQueryChange,
                            placeholder = { Text(stringResource(R.string.library_search_hint)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null)
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("library_search_input"),
                        )
                    }
                }
            }

            when {
                !state.hasValidPermission && !state.isScanning -> {
                    LibraryEmptyStateCard(
                        icon = Icons.Rounded.FolderOpen,
                        title = stringResource(R.string.library_no_folder_title),
                        subtitle = stringResource(R.string.library_no_folder_desc),
                        primaryButtonText = stringResource(R.string.settings_manga_folder_choose),
                        onPrimaryClick = onChooseFolder,
                        secondaryButtonText = stringResource(R.string.library_import_zip_full),
                        onSecondaryClick = onImportZipClick,
                        modifier = Modifier.weight(1f),
                    )
                }

                filteredGroups.isEmpty() && !state.isScanning -> {
                    LibraryEmptyStateCard(
                        icon = Icons.Rounded.LibraryBooks,
                        title = if (state.searchQuery.isNotBlank()) {
                            stringResource(R.string.library_search_empty)
                        } else {
                            stringResource(R.string.library_empty_title)
                        },
                        subtitle = if (state.searchQuery.isNotBlank()) {
                            ""
                        } else {
                            stringResource(R.string.library_empty_desc)
                        },
                        primaryButtonText = stringResource(R.string.library_import_zip_full),
                        onPrimaryClick = onImportZipClick,
                        secondaryButtonText = stringResource(R.string.library_refresh),
                        onSecondaryClick = onRefresh,
                        modifier = Modifier.weight(1f),
                    )
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("library_series_list"),
                    ) {
                        items(
                            items = filteredGroups,
                            key = { it.seriesFolder.ifEmpty { "__root__" } },
                        ) { group ->
                            val isExpanded = expandedSeries[group.seriesFolder] ?: true
                            SeriesGroupCard(
                                group = group,
                                expanded = isExpanded,
                                progressMap = state.progressMap,
                                onToggleExpand = {
                                    expandedSeries[group.seriesFolder] = !isExpanded
                                },
                                onEditSeries = { onEditSeries(group) },
                                onOpenChapter = { chapter ->
                                    onOpenChapter(chapter, group.chapters)
                                },
                                onEditChapterInfo = onEditChapterInfo,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesGroupCard(
    group: LibrarySeriesGroup,
    expanded: Boolean,
    progressMap: Map<String, ReadingProgressEntity>,
    onToggleExpand: () -> Unit,
    onEditSeries: () -> Unit,
    onOpenChapter: (CbzChapterItem) -> Unit,
    onEditChapterInfo: (CbzChapterItem) -> Unit,
) {
    val firstMeta = group.chapters.firstNotNullOfOrNull { it.comicInfo }
    val cardBorder = if (group.hasNumberedChapters) {
        BorderStroke(2.dp, SeriesYellowBorder)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = cardBorder,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("library_series_card_${group.displayTitle}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Series header with cover
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleExpand() }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverThumbnailBox(
                    coverFile = group.coverFile,
                    modifier = Modifier
                        .width(68.dp)
                        .aspectRatio(0.72f),
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.library_chapter_count, group.chapters.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    val extraInfo = listOfNotNull(
                        firstMeta?.genre?.takeIf { it.isNotBlank() },
                        firstMeta?.tags?.takeIf { it.isNotBlank() },
                    ).joinToString(" • ")
                    if (extraInfo.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = extraInfo,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = onEditSeries,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_edit_series_${group.displayTitle}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.library_edit_series),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    Spacer(modifier = Modifier.height(2.dp))

                    group.chapters.forEach { chapter ->
                        ChapterRowCard(
                            chapter = chapter,
                            progress = progressMap[chapter.chapterKey],
                            onReadClick = { onOpenChapter(chapter) },
                            onEditClick = { onEditChapterInfo(chapter) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChapterRowCard(
    chapter: CbzChapterItem,
    progress: ReadingProgressEntity?,
    onReadClick: () -> Unit,
    onEditClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onReadClick)
            .testTag("library_chapter_${chapter.fileName}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverThumbnailBox(
                coverFile = chapter.coverCacheFile,
                modifier = Modifier
                    .width(42.dp)
                    .aspectRatio(0.72f),
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = chapter.displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val metaDetails = buildString {
                    if (chapter.pageCount > 0) {
                        append(stringResource(R.string.library_pages_count, chapter.pageCount))
                    }
                    if (chapter.sizeBytes > 0L) {
                        if (isNotEmpty()) append(" • ")
                        append(formatBytes(chapter.sizeBytes))
                    }
                }
                if (metaDetails.isNotBlank()) {
                    Text(
                        text = metaDetails,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (progress != null && progress.totalPages > 0) {
                    val lastPage = progress.lastPageIndex + 1
                    val progressLabel = if (lastPage >= progress.totalPages) {
                        stringResource(R.string.library_progress_finished)
                    } else {
                        stringResource(
                            R.string.library_progress_page,
                            lastPage,
                            progress.totalPages,
                        )
                    }
                    Text(
                        text = progressLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }

            IconButton(
                onClick = onEditClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("library_edit_${chapter.fileName}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.library_edit_info),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun CoverThumbnailBox(
    coverFile: File?,
    modifier: Modifier = Modifier,
) {
    val coverBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = coverFile?.absolutePath,
        key2 = coverFile?.lastModified(),
    ) {
        value = if (coverFile != null && coverFile.exists()) {
            withContext(Dispatchers.IO) {
                try {
                    BitmapFactory.decodeFile(coverFile.absolutePath)?.asImageBitmap()
                } catch (_: Throwable) {
                    null
                }
            }
        } else {
            null
        }
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        if (coverBitmap != null) {
            Image(
                bitmap = coverBitmap!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp)),
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun LibraryEmptyStateCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    primaryButtonText: String,
    onPrimaryClick: () -> Unit,
    secondaryButtonText: String,
    onSecondaryClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(52.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onPrimaryClick,
                modifier = Modifier.height(48.dp),
            ) {
                Text(primaryButtonText)
            }
            OutlinedButton(
                onClick = onSecondaryClick,
                modifier = Modifier.height(48.dp),
            ) {
                Text(secondaryButtonText)
            }
        }
    }
}
