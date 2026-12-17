package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.db.MangaTagEntity
import com.example.data.db.SeriesPresetEntity
import com.example.manga.ConflictResolution
import com.example.manga.EditCbzTarget
import com.example.manga.MangaCaptureMode
import com.example.manga.MangaCaptureUiState
import com.example.manga.MangaFormState
import com.example.manga.MangaJobPhase
import com.example.manga.MangaMetadataUtils
import com.example.manga.PageDownloadTask
import com.example.manga.PageTaskStatus
import com.example.manga.SafLibrarySaver
import com.example.manga.formatBytes

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MangaMetadataFormContent(
    mode: MangaCaptureMode,
    form: MangaFormState,
    selectedPageCount: Int,
    seriesPresets: List<SeriesPresetEntity>,
    suggestedTags: List<MangaTagEntity>,
    libraryUriString: String,
    formErrorMessage: String? = null,
    editTarget: EditCbzTarget? = null,
    onUpdateForm: ((MangaFormState) -> MangaFormState) -> Unit,
    onApplySeriesPreset: (SeriesPresetEntity) -> Unit,
    onToggleSuggestedTag: (String) -> Unit,
    onChooseLibraryFolder: () -> Unit,
    onStartDownloadAndSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showOptional by remember { mutableStateOf(false) }

    val folderDisplay = remember(libraryUriString) {
        SafLibrarySaver.formatTreeDisplayName(context, libraryUriString)
    }

    val previewFileName = remember(form.series, form.number, form.title, mode, editTarget) {
        if (mode == MangaCaptureMode.EDIT_CBZ_INFO && editTarget != null) {
            val titleChanged = form.title.trim() != editTarget.initialFormTitle
            val seriesChanged = form.series.trim() != editTarget.initialSeries.trim()
            val folder = if (titleChanged && !seriesChanged) {
                editTarget.seriesFolder
            } else if (!seriesChanged && editTarget.seriesFolder.isEmpty()) {
                ""
            } else if (form.series.isBlank()) {
                "Series"
            } else {
                MangaMetadataUtils.sanitizeFilename(form.series, "Manga")
            }
            val file = when {
                titleChanged -> "${MangaMetadataUtils.sanitizeFilename(form.title.trim(), "Untitled")}.cbz"
                MangaMetadataUtils.doesFileNameEqualTitle(editTarget.fileName, editTarget.initialComicTitle) ->
                    editTarget.fileName
                else -> MangaMetadataUtils.buildOptionalChapterFileName(
                    form.series.ifBlank { "Series" },
                    form.number,
                )
            }
            if (folder.isBlank()) file else "$folder/$file"
        } else {
            val buildFn: (String, String) -> String = { s, n ->
                if (mode == MangaCaptureMode.EDIT_CBZ_INFO) {
                    MangaMetadataUtils.buildOptionalChapterFileName(s, n)
                } else {
                    MangaMetadataUtils.buildChapterFileName(s, n)
                }
            }
            if (form.series.isBlank()) {
                buildFn("Series", form.number)
            } else {
                val seriesClean = MangaMetadataUtils.sanitizeFilename(form.series, "Manga")
                val file = buildFn(form.series, form.number)
                "$seriesClean/$file"
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!formErrorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manga_form_error_banner"),
                ) {
                    Text(
                        text = formErrorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (seriesPresets.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.manga_form_saved_series),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    seriesPresets.forEach { preset ->
                        AssistChip(
                            onClick = { onApplySeriesPreset(preset) },
                            label = { Text(preset.seriesName) },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = form.series,
                onValueChange = { v -> onUpdateForm { it.copy(series = v) } },
                label = { Text(stringResource(R.string.manga_form_series)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("manga_form_series_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = form.number,
                    onValueChange = { v -> onUpdateForm { it.copy(number = v) } },
                    label = { Text(stringResource(R.string.manga_form_number)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("manga_form_number_input"),
                )
                OutlinedTextField(
                    value = form.languageIso,
                    onValueChange = { v -> onUpdateForm { it.copy(languageIso = v) } },
                    label = { Text(stringResource(R.string.manga_form_language)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
            }

            OutlinedTextField(
                value = form.title,
                onValueChange = { v -> onUpdateForm { it.copy(title = v) } },
                label = { Text(stringResource(R.string.manga_form_chapter_title)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = form.tags,
                onValueChange = { v -> onUpdateForm { it.copy(tags = v) } },
                label = { Text(stringResource(R.string.manga_form_tags)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            if (suggestedTags.isNotEmpty()) {
                val activeTags = remember(form.tags) {
                    MangaMetadataUtils.parseTagsList(form.tags).map { it.lowercase() }.toSet()
                }
                Text(
                    text = stringResource(R.string.manga_form_suggested_tags),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    suggestedTags.take(20).forEach { tagEntity ->
                        val selected = tagEntity.tag.lowercase() in activeTags
                        FilterChip(
                            selected = selected,
                            onClick = { onToggleSuggestedTag(tagEntity.tag) },
                            label = { Text(tagEntity.tag) },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = form.genre,
                onValueChange = { v -> onUpdateForm { it.copy(genre = v) } },
                label = { Text(stringResource(R.string.manga_form_genre)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = form.seriesGroup,
                onValueChange = { v -> onUpdateForm { it.copy(seriesGroup = v) } },
                label = { Text(stringResource(R.string.manga_form_series_group)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onUpdateForm { it.copy(rightToLeft = !it.rightToLeft) } }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.manga_form_rtl),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = form.rightToLeft,
                    onCheckedChange = { rtl -> onUpdateForm { it.copy(rightToLeft = rtl) } },
                )
            }

            OutlinedTextField(
                value = form.web,
                onValueChange = { v -> onUpdateForm { it.copy(web = v) } },
                label = { Text(stringResource(R.string.manga_form_web)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showOptional = !showOptional },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.manga_form_optional_section),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (showOptional) {
                            Icons.Rounded.ExpandLess
                        } else {
                            Icons.Rounded.ExpandMore
                        },
                        contentDescription = null,
                    )
                }
            }

            AnimatedVisibility(visible = showOptional) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = form.volume,
                        onValueChange = { v -> onUpdateForm { it.copy(volume = v) } },
                        label = { Text(stringResource(R.string.manga_form_volume)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = form.writer,
                        onValueChange = { v -> onUpdateForm { it.copy(writer = v) } },
                        label = { Text(stringResource(R.string.manga_form_writer)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = form.summary,
                        onValueChange = { v -> onUpdateForm { it.copy(summary = v) } },
                        label = { Text(stringResource(R.string.manga_form_summary)) },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Library folder card & output filename preview
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = stringResource(R.string.manga_form_filename_preview, previewFileName),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.manga_form_library_folder,
                                folderDisplay.ifBlank {
                                    stringResource(R.string.settings_manga_folder_none)
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onChooseLibraryFolder) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.manga_form_choose_folder))
                        }
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val canSubmit = form.series.isNotBlank() &&
                (mode == MangaCaptureMode.EDIT_CBZ_INFO || selectedPageCount > 0)
            val buttonLabel = when (mode) {
                MangaCaptureMode.WEB_CAPTURE -> stringResource(R.string.manga_form_start_save)
                MangaCaptureMode.ZIP_IMPORT -> stringResource(R.string.zip_import_save_cbz)
                MangaCaptureMode.EDIT_CBZ_INFO -> stringResource(R.string.cbz_edit_save_button)
            }
            Button(
                onClick = onStartDownloadAndSave,
                enabled = canSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
                    .height(48.dp)
                    .testTag("manga_start_download_button"),
            ) {
                Text(buttonLabel)
            }
        }
    }
}

@Composable
fun MangaJobProgressContent(
    state: MangaCaptureUiState,
    onRetryFailed: () -> Unit,
    onRetrySingle: (String) -> Unit,
    onResolveConflict: (ConflictResolution) -> Unit,
    onBackToForm: () -> Unit,
    onFinishAndClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.jobPhase == MangaJobPhase.CONFLICT_PROMPT) {
        AlertDialog(
            onDismissRequest = { onResolveConflict(ConflictResolution.CANCEL) },
            title = { Text(stringResource(R.string.manga_conflict_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.manga_conflict_message,
                        state.conflictFileName.orEmpty(),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = { onResolveConflict(ConflictResolution.REPLACE) }) {
                    Text(
                        text = stringResource(R.string.manga_conflict_replace),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { onResolveConflict(ConflictResolution.CANCEL) }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    TextButton(onClick = { onResolveConflict(ConflictResolution.KEEP_BOTH) }) {
                        Text(stringResource(R.string.manga_conflict_keep_both))
                    }
                }
            },
        )
    }

    val total = state.pageTasks.size
    val succeeded = state.pageTasks.count { it.status == PageTaskStatus.SUCCEEDED }
    val failed = state.pageTasks.count { it.status == PageTaskStatus.FAILED }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(14.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                val statusHeader = when (state.jobPhase) {
                    MangaJobPhase.IDLE -> ""
                    MangaJobPhase.DOWNLOADING ->
                        stringResource(R.string.manga_job_downloading, succeeded, total)

                    MangaJobPhase.BUILDING_CBZ ->
                        stringResource(R.string.manga_job_building_cbz)

                    MangaJobPhase.SAVING_TO_SAF,
                    MangaJobPhase.CONFLICT_PROMPT ->
                        stringResource(R.string.manga_job_saving_saf)

                    MangaJobPhase.SUCCESS ->
                        stringResource(
                            R.string.manga_job_success,
                            state.savedDisplayPath.orEmpty(),
                            formatBytes(state.savedFileSizeBytes),
                        )

                    MangaJobPhase.FAILED_ITEMS ->
                        stringResource(R.string.manga_job_failed_some, failed)

                    MangaJobPhase.ERROR ->
                        stringResource(
                            R.string.manga_job_error,
                            state.jobErrorMessage.orEmpty(),
                        )
                }

                Text(
                    text = statusHeader,
                    style = MaterialTheme.typography.titleMedium,
                    color = when (state.jobPhase) {
                        MangaJobPhase.SUCCESS -> MaterialTheme.colorScheme.secondary
                        MangaJobPhase.FAILED_ITEMS, MangaJobPhase.ERROR -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )

                if (state.isJobActiveInBackground) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.manga_job_background_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (state.jobPhase == MangaJobPhase.DOWNLOADING && total > 0) {
                        LinearProgressIndicator(
                            progress = { succeeded.toFloat() / total.toFloat() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (state.jobPhase == MangaJobPhase.FAILED_ITEMS && failed > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onRetryFailed,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.manga_job_retry_failed))
                }
                OutlinedButton(
                    onClick = onBackToForm,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.manga_job_back_to_form))
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(state.pageTasks, key = { it.id }) { task ->
                PageTaskRow(
                    task = task,
                    onRetrySingle = { onRetrySingle(task.id) },
                )
            }
        }

        if (state.jobPhase == MangaJobPhase.SUCCESS || state.jobPhase == MangaJobPhase.ERROR) {
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onFinishAndClose,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("manga_job_done_button"),
            ) {
                Text(stringResource(R.string.manga_job_done_close))
            }
        }
    }
}

@Composable
private fun PageTaskRow(
    task: PageDownloadTask,
    onRetrySingle: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = String.format("#%03d", task.pageNumber),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = when (task.status) {
                        PageTaskStatus.PENDING -> stringResource(R.string.manga_page_status_pending)
                        PageTaskStatus.DOWNLOADING -> {
                            if (task.totalBytes > 0L) {
                                val pct = ((task.bytesRead * 100L) / task.totalBytes)
                                    .toInt().coerceIn(0, 100)
                                stringResource(R.string.manga_page_status_downloading, pct)
                            } else {
                                stringResource(
                                    R.string.manga_page_status_downloading_bytes,
                                    formatBytes(task.bytesRead),
                                )
                            }
                        }

                        PageTaskStatus.SUCCEEDED -> {
                            val typeLabel = task.detectedType?.label.orEmpty()
                            val dims = if (task.width != null && task.height != null) {
                                " ${task.width}×${task.height}"
                            } else {
                                ""
                            }
                            stringResource(R.string.manga_page_status_done, "$typeLabel$dims")
                        }

                        PageTaskStatus.FAILED -> stringResource(
                            R.string.manga_page_status_failed,
                            task.errorMessage.orEmpty(),
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = when (task.status) {
                        PageTaskStatus.SUCCEEDED -> MaterialTheme.colorScheme.secondary
                        PageTaskStatus.FAILED -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                when (task.status) {
                    PageTaskStatus.SUCCEEDED -> Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp),
                    )

                    PageTaskStatus.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        TextButton(onClick = onRetrySingle) {
                            Text(stringResource(R.string.manga_job_retry_one))
                        }
                    }

                    else -> Unit
                }
            }

            if (task.status == PageTaskStatus.DOWNLOADING) {
                Spacer(modifier = Modifier.height(6.dp))
                if (task.totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = { (task.bytesRead.toFloat() / task.totalBytes.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
