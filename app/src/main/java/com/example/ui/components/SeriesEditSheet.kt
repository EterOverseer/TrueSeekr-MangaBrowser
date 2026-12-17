package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.db.MangaTagEntity
import com.example.manga.MangaMetadataUtils
import com.example.manga.SeriesEditStage
import com.example.manga.SeriesEditTextFieldState
import com.example.manga.SeriesEditUiState
import com.example.manga.SeriesEditableField
import com.example.manga.formatBytes
import com.example.ui.theme.SeriesYellowBorder

@Composable
fun SeriesEditDialog(
    state: SeriesEditUiState,
    suggestedTags: List<MangaTagEntity>,
    onDismiss: () -> Unit,
    onUpdateField: (SeriesEditableField, String) -> Unit,
    onResetField: (SeriesEditableField) -> Unit,
    onToggleSuggestedTag: (String) -> Unit,
    onSelectRtl: (Boolean?) -> Unit,
    onRequestApply: () -> Unit,
    onConfirmApply: () -> Unit,
    onDismissConfirm: () -> Unit,
) {
    BackHandler {
        onDismiss()
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Main).changes.forEach { it.consume() }
                    }
                }
            }
            .testTag("series_edit_dialog"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding(),
        ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.series_edit_title),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val seriesTitle = state.sourceGroup?.displayTitle.orEmpty()
                        if (seriesTitle.isNotBlank()) {
                            Text(
                                text = "$seriesTitle • ${
                                    stringResource(R.string.series_edit_subtitle, state.chapters.size)
                                }",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("series_edit_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close),
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                when (state.stage) {
                    SeriesEditStage.EDIT_FORM -> {
                        SeriesEditFormContent(
                            state = state,
                            suggestedTags = suggestedTags,
                            onUpdateField = onUpdateField,
                            onResetField = onResetField,
                            onToggleSuggestedTag = onToggleSuggestedTag,
                            onSelectRtl = onSelectRtl,
                            onRequestApply = onRequestApply,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    SeriesEditStage.PROGRESS -> {
                        SeriesEditProgressContent(
                            state = state,
                            onMinimize = onDismiss,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    SeriesEditStage.REPORT -> {
                        SeriesEditReportContent(
                            state = state,
                            onDone = onDismiss,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        if (state.showConfirmDialog) {
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                title = { Text(stringResource(R.string.series_edit_confirm_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(
                                R.string.series_edit_confirm_message,
                                state.chapters.size,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (state.seriesField.isDirty) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = SeriesYellowBorder.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, SeriesYellowBorder.copy(alpha = 0.7f)),
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.series_edit_confirm_rename_note,
                                        MangaMetadataUtils.sanitizeFilename(
                                            state.seriesField.value,
                                            fallback = "Manga",
                                        ),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SeriesYellowBorder,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = onConfirmApply,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("series_edit_confirm_button"),
                    ) {
                        Text(stringResource(R.string.action_confirm))
                    }
                },
                dismissButton = {
                    OutlinedButton(
                        onClick = onDismissConfirm,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("series_edit_confirm_cancel"),
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }
}

@Composable
private fun SeriesEditFormContent(
    state: SeriesEditUiState,
    suggestedTags: List<MangaTagEntity>,
    onUpdateField: (SeriesEditableField, String) -> Unit,
    onResetField: (SeriesEditableField) -> Unit,
    onToggleSuggestedTag: (String) -> Unit,
    onSelectRtl: (Boolean?) -> Unit,
    onRequestApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.series_edit_keep_per_chapter_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.series_edit_mixed_unchanged_note),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            SeriesEditableTextBox(
                label = stringResource(R.string.manga_form_series),
                fieldState = state.seriesField,
                testTag = "series_edit_series_input",
                onValueChange = { onUpdateField(SeriesEditableField.SERIES, it) },
                onReset = { onResetField(SeriesEditableField.SERIES) },
            )

            SeriesEditableTextBox(
                label = stringResource(R.string.manga_form_tags),
                fieldState = state.tagsField,
                testTag = "series_edit_tags_input",
                onValueChange = { onUpdateField(SeriesEditableField.TAGS, it) },
                onReset = { onResetField(SeriesEditableField.TAGS) },
            )

            if (suggestedTags.isNotEmpty()) {
                val activeTags = MangaMetadataUtils.parseTagsList(state.tagsField.value)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.manga_form_suggested_tags),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        suggestedTags.take(20).forEach { tagEntity ->
                            val selected = activeTags.any {
                                it.equals(tagEntity.tag, ignoreCase = true)
                            }
                            FilterChip(
                                selected = selected,
                                onClick = { onToggleSuggestedTag(tagEntity.tag) },
                                label = { Text(tagEntity.tag) },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            )
                        }
                    }
                }
            }

            SeriesEditableTextBox(
                label = stringResource(R.string.manga_form_genre),
                fieldState = state.genreField,
                testTag = "series_edit_genre_input",
                onValueChange = { onUpdateField(SeriesEditableField.GENRE, it) },
                onReset = { onResetField(SeriesEditableField.GENRE) },
            )

            SeriesEditableTextBox(
                label = stringResource(R.string.manga_form_series_group),
                fieldState = state.seriesGroupField,
                testTag = "series_edit_group_input",
                onValueChange = { onUpdateField(SeriesEditableField.SERIES_GROUP, it) },
                onReset = { onResetField(SeriesEditableField.SERIES_GROUP) },
            )

            SeriesEditableTextBox(
                label = stringResource(R.string.manga_form_language),
                fieldState = state.languageIsoField,
                testTag = "series_edit_language_input",
                onValueChange = { onUpdateField(SeriesEditableField.LANGUAGE_ISO, it) },
                onReset = { onResetField(SeriesEditableField.LANGUAGE_ISO) },
            )

            // Reading direction field
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.manga_form_rtl),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.rtlField.initialShared == null && !state.rtlField.isDirty) {
                        FieldStatusBadge(
                            text = stringResource(R.string.series_edit_mixed_value),
                            isEdited = false,
                        )
                    } else if (state.rtlField.isDirty) {
                        FieldStatusBadge(
                            text = stringResource(R.string.series_edit_edited_badge),
                            isEdited = true,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.rtlField.initialShared == null) {
                        FilterChip(
                            selected = state.rtlField.selectedRtl == null,
                            onClick = { onSelectRtl(null) },
                            label = { Text(stringResource(R.string.series_edit_rtl_mixed_keep)) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("series_edit_rtl_keep"),
                        )
                    }
                    FilterChip(
                        selected = state.rtlField.selectedRtl == true,
                        onClick = { onSelectRtl(true) },
                        label = { Text(stringResource(R.string.reader_dir_rtl)) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("series_edit_rtl_true"),
                    )
                    FilterChip(
                        selected = state.rtlField.selectedRtl == false,
                        onClick = { onSelectRtl(false) },
                        label = { Text(stringResource(R.string.reader_dir_ltr)) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("series_edit_rtl_false"),
                    )
                }
            }

            SeriesEditableTextBox(
                label = stringResource(R.string.manga_form_writer),
                fieldState = state.writerField,
                testTag = "series_edit_writer_input",
                onValueChange = { onUpdateField(SeriesEditableField.WRITER, it) },
                onReset = { onResetField(SeriesEditableField.WRITER) },
            )

            SeriesEditableTextBox(
                label = stringResource(R.string.manga_form_summary),
                fieldState = state.summaryField,
                testTag = "series_edit_summary_input",
                singleLine = false,
                minLines = 3,
                maxLines = 5,
                onValueChange = { onUpdateField(SeriesEditableField.SUMMARY, it) },
                onReset = { onResetField(SeriesEditableField.SUMMARY) },
            )

            Spacer(modifier = Modifier.height(8.dp))
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Button(
                onClick = onRequestApply,
                enabled = state.canSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
                    .height(48.dp)
                    .testTag("series_edit_apply_button"),
            ) {
                Text(stringResource(R.string.series_edit_save_button, state.chapters.size))
            }
        }
    }
}

@Composable
private fun SeriesEditableTextBox(
    label: String,
    fieldState: SeriesEditTextFieldState,
    testTag: String,
    onValueChange: (String) -> Unit,
    onReset: () -> Unit,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = 1,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (fieldState.isMixed && !fieldState.isDirty) {
                FieldStatusBadge(
                    text = stringResource(R.string.series_edit_mixed_value),
                    isEdited = false,
                )
            } else if (fieldState.isDirty) {
                FieldStatusBadge(
                    text = stringResource(R.string.series_edit_edited_badge),
                    isEdited = true,
                )
                TextButton(
                    onClick = onReset,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Undo,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.series_edit_reset_field))
                }
            }
        }

        OutlinedTextField(
            value = fieldState.value,
            onValueChange = onValueChange,
            placeholder = if (fieldState.isMixed && !fieldState.isDirty) {
                { Text(stringResource(R.string.series_edit_mixed_hint)) }
            } else {
                null
            },
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag),
        )
    }
}

@Composable
private fun FieldStatusBadge(
    text: String,
    isEdited: Boolean,
) {
    val bgColor = if (isEdited) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        SeriesYellowBorder.copy(alpha = 0.2f)
    }
    val fgColor = if (isEdited) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        SeriesYellowBorder
    }
    val border = if (isEdited) {
        null
    } else {
        BorderStroke(1.dp, SeriesYellowBorder.copy(alpha = 0.7f))
    }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bgColor,
        border = border,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fgColor,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun SeriesEditProgressContent(
    state: SeriesEditUiState,
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val total = state.totalCount.coerceAtLeast(1)
    val fraction = (state.processedCount.toFloat() / total.toFloat()).coerceIn(0f, 1f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.series_edit_progress,
                        state.processedCount,
                        state.totalCount,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.currentFileLabel.isNotBlank()) {
                    Text(
                        text = state.currentFileLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(R.string.manga_job_background_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(
                        R.string.series_edit_report_counts,
                        state.updatedEntries.size,
                        state.conflictEntries.size,
                        state.failedEntries.size,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Button(
            onClick = onMinimize,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(stringResource(R.string.quick_converter_run_background))
        }
    }
}

@Composable
private fun SeriesEditReportContent(
    state: SeriesEditUiState,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.series_edit_done_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(
                        R.string.series_edit_report_counts,
                        state.updatedEntries.size,
                        state.conflictEntries.size,
                        state.failedEntries.size,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("series_edit_report_list"),
        ) {
            if (state.conflictEntries.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(
                            R.string.series_edit_section_conflicts,
                            state.conflictEntries.size,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = SeriesYellowBorder,
                    )
                }
                items(state.conflictEntries) { entry ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = null,
                                tint = SeriesYellowBorder,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.sourcePath,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${entry.targetPath} — ${entry.reason}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (state.failedEntries.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            R.string.series_edit_section_failed,
                            state.failedEntries.size,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                items(state.failedEntries) { entry ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.sourcePath,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = entry.reason,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            if (state.updatedEntries.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            R.string.series_edit_section_updated,
                            state.updatedEntries.size,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                items(state.updatedEntries) { entry ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.outputPath,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (entry.sourcePath != entry.outputPath) {
                                    Text(
                                        text = "${entry.sourcePath} • ${formatBytes(entry.sizeBytes)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Text(
                                        text = formatBytes(entry.sizeBytes),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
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
            Button(
                onClick = onDone,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
                    .heightIn(min = 48.dp)
                    .testTag("series_edit_done_button"),
            ) {
                Text(
                    text = stringResource(R.string.manga_job_done_close),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
