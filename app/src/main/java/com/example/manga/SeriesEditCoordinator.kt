package com.example.manga

import android.content.Context
import android.net.Uri
import com.example.R
import com.example.data.db.SeriesPresetEntity
import com.example.data.repository.BrowserRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class SeriesEditStage {
    EDIT_FORM,
    PROGRESS,
    REPORT,
}

data class SeriesEditTextFieldState(
    val initialSharedValue: String = "",
    val isMixed: Boolean = false,
    val value: String = "",
    val isDirty: Boolean = false,
)

data class SeriesEditRtlFieldState(
    val initialShared: Boolean? = true,
    val selectedRtl: Boolean? = true,
    val isDirty: Boolean = false,
)

data class SeriesEditUpdatedEntry(
    val sourcePath: String,
    val outputPath: String,
    val sizeBytes: Long,
)

data class SeriesEditUiState(
    val isSheetOpen: Boolean = false,
    val stage: SeriesEditStage = SeriesEditStage.EDIT_FORM,
    val showConfirmDialog: Boolean = false,
    val sourceGroup: LibrarySeriesGroup? = null,
    val chapters: List<CbzChapterItem> = emptyList(),
    val seriesField: SeriesEditTextFieldState = SeriesEditTextFieldState(),
    val tagsField: SeriesEditTextFieldState = SeriesEditTextFieldState(),
    val genreField: SeriesEditTextFieldState = SeriesEditTextFieldState(),
    val seriesGroupField: SeriesEditTextFieldState = SeriesEditTextFieldState(),
    val languageIsoField: SeriesEditTextFieldState = SeriesEditTextFieldState(),
    val rtlField: SeriesEditRtlFieldState = SeriesEditRtlFieldState(),
    val writerField: SeriesEditTextFieldState = SeriesEditTextFieldState(),
    val summaryField: SeriesEditTextFieldState = SeriesEditTextFieldState(),
    val processedCount: Int = 0,
    val totalCount: Int = 0,
    val currentFileLabel: String = "",
    val updatedEntries: List<SeriesEditUpdatedEntry> = emptyList(),
    val conflictEntries: List<QuickConverterOutcomeEntry> = emptyList(),
    val failedEntries: List<QuickConverterOutcomeEntry> = emptyList(),
    val errorMessage: String? = null,
) {
    val isJobActiveInBackground: Boolean
        get() = stage == SeriesEditStage.PROGRESS

    val hasDirtyFields: Boolean
        get() = seriesField.isDirty ||
            tagsField.isDirty ||
            genreField.isDirty ||
            seriesGroupField.isDirty ||
            languageIsoField.isDirty ||
            rtlField.isDirty ||
            writerField.isDirty ||
            summaryField.isDirty

    val canSubmit: Boolean
        get() = hasDirtyFields && (!seriesField.isDirty || seriesField.value.trim().isNotEmpty())
}

enum class SeriesEditableField {
    SERIES,
    TAGS,
    GENRE,
    SERIES_GROUP,
    LANGUAGE_ISO,
    WRITER,
    SUMMARY,
}

class SeriesEditCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: BrowserRepository,
    private val onNotify: (String) -> Unit,
    private val onSeriesEditCompleted: () -> Unit,
    private val processCenter: com.example.process.GlobalProcessCenter? = null,
) {
    private val _state = MutableStateFlow(SeriesEditUiState())
    val state: StateFlow<SeriesEditUiState> = _state.asStateFlow()

    private var editJob: Job? = null

    fun reopenSheet() {
        _state.update { it.copy(isSheetOpen = true) }
    }

    fun closeOrMinimizeSheet() {
        val current = _state.value
        if (current.isJobActiveInBackground) {
            _state.update { it.copy(isSheetOpen = false, showConfirmDialog = false) }
        } else {
            _state.value = SeriesEditUiState(isSheetOpen = false)
        }
    }

    fun openForSeries(group: LibrarySeriesGroup) {
        val current = _state.value
        if (current.isJobActiveInBackground) {
            reopenSheet()
            return
        }
        val chapters = group.chapters
        if (chapters.isEmpty()) return

        val fallbackSeries = group.displayTitle.ifBlank { group.seriesFolder }

        val seriesField = buildTextFieldState(chapters) { ch ->
            ch.comicInfo?.series?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackSeries
        }
        val tagsField = buildTextFieldState(chapters) { ch ->
            ch.comicInfo?.tags?.trim().orEmpty()
        }
        val genreField = buildTextFieldState(chapters) { ch ->
            ch.comicInfo?.genre?.trim().orEmpty()
        }
        val seriesGroupField = buildTextFieldState(chapters) { ch ->
            ch.comicInfo?.seriesGroup?.trim().orEmpty()
        }
        val languageIsoField = buildTextFieldState(chapters) { ch ->
            ch.comicInfo?.languageIso?.trim().orEmpty()
        }
        val writerField = buildTextFieldState(chapters) { ch ->
            ch.comicInfo?.writer?.trim().orEmpty()
        }
        val summaryField = buildTextFieldState(chapters) { ch ->
            ch.comicInfo?.summary?.trim().orEmpty()
        }

        val rtlValues = chapters.map { it.comicInfo?.rightToLeft ?: true }.distinct()
        val rtlField = if (rtlValues.size <= 1) {
            val shared = rtlValues.firstOrNull() ?: true
            SeriesEditRtlFieldState(initialShared = shared, selectedRtl = shared, isDirty = false)
        } else {
            SeriesEditRtlFieldState(initialShared = null, selectedRtl = null, isDirty = false)
        }

        _state.value = SeriesEditUiState(
            isSheetOpen = true,
            stage = SeriesEditStage.EDIT_FORM,
            showConfirmDialog = false,
            sourceGroup = group,
            chapters = chapters,
            seriesField = seriesField,
            tagsField = tagsField,
            genreField = genreField,
            seriesGroupField = seriesGroupField,
            languageIsoField = languageIsoField,
            rtlField = rtlField,
            writerField = writerField,
            summaryField = summaryField,
            totalCount = chapters.size,
        )
    }

    fun updateTextField(field: SeriesEditableField, newValue: String) {
        _state.update { cur ->
            fun updated(f: SeriesEditTextFieldState): SeriesEditTextFieldState {
                val dirty = if (f.isMixed) true else (newValue != f.initialSharedValue)
                return f.copy(value = newValue, isDirty = dirty)
            }
            when (field) {
                SeriesEditableField.SERIES -> cur.copy(seriesField = updated(cur.seriesField), errorMessage = null)
                SeriesEditableField.TAGS -> cur.copy(tagsField = updated(cur.tagsField), errorMessage = null)
                SeriesEditableField.GENRE -> cur.copy(genreField = updated(cur.genreField), errorMessage = null)
                SeriesEditableField.SERIES_GROUP -> cur.copy(
                    seriesGroupField = updated(cur.seriesGroupField),
                    errorMessage = null,
                )
                SeriesEditableField.LANGUAGE_ISO -> cur.copy(
                    languageIsoField = updated(cur.languageIsoField),
                    errorMessage = null,
                )
                SeriesEditableField.WRITER -> cur.copy(writerField = updated(cur.writerField), errorMessage = null)
                SeriesEditableField.SUMMARY -> cur.copy(summaryField = updated(cur.summaryField), errorMessage = null)
            }
        }
    }

    fun resetField(field: SeriesEditableField) {
        _state.update { cur ->
            fun reset(f: SeriesEditTextFieldState): SeriesEditTextFieldState {
                return if (f.isMixed) {
                    f.copy(value = "", isDirty = false)
                } else {
                    f.copy(value = f.initialSharedValue, isDirty = false)
                }
            }
            when (field) {
                SeriesEditableField.SERIES -> cur.copy(seriesField = reset(cur.seriesField), errorMessage = null)
                SeriesEditableField.TAGS -> cur.copy(tagsField = reset(cur.tagsField), errorMessage = null)
                SeriesEditableField.GENRE -> cur.copy(genreField = reset(cur.genreField), errorMessage = null)
                SeriesEditableField.SERIES_GROUP -> cur.copy(
                    seriesGroupField = reset(cur.seriesGroupField),
                    errorMessage = null,
                )
                SeriesEditableField.LANGUAGE_ISO -> cur.copy(
                    languageIsoField = reset(cur.languageIsoField),
                    errorMessage = null,
                )
                SeriesEditableField.WRITER -> cur.copy(writerField = reset(cur.writerField), errorMessage = null)
                SeriesEditableField.SUMMARY -> cur.copy(summaryField = reset(cur.summaryField), errorMessage = null)
            }
        }
    }

    fun toggleSuggestedTag(tag: String) {
        val currentTags = MangaMetadataUtils.parseTagsList(_state.value.tagsField.value)
        val next = if (currentTags.any { it.equals(tag, ignoreCase = true) }) {
            currentTags.filterNot { it.equals(tag, ignoreCase = true) }
        } else {
            currentTags + tag
        }
        updateTextField(SeriesEditableField.TAGS, next.joinToString(", "))
    }

    fun setRtlSelection(rtl: Boolean?) {
        _state.update { cur ->
            val f = cur.rtlField
            val updated = if (f.initialShared == null) {
                // Mixed initially: null restores unchanged state; true/false applies edit
                f.copy(selectedRtl = rtl, isDirty = (rtl != null))
            } else {
                val chosen = rtl ?: f.initialShared
                f.copy(selectedRtl = chosen, isDirty = (chosen != f.initialShared))
            }
            cur.copy(rtlField = updated, errorMessage = null)
        }
    }

    fun requestConfirmApply() {
        val cur = _state.value
        if (!cur.hasDirtyFields) {
            _state.update { it.copy(errorMessage = context.getString(R.string.series_edit_no_changes)) }
            return
        }
        if (cur.seriesField.isDirty && cur.seriesField.value.trim().isEmpty()) {
            _state.update { it.copy(errorMessage = context.getString(R.string.manga_form_series_required)) }
            return
        }
        _state.update { it.copy(showConfirmDialog = true, errorMessage = null) }
    }

    fun dismissConfirmDialog() {
        _state.update { it.copy(showConfirmDialog = false) }
    }

    fun confirmAndApply() {
        val snapshot = _state.value
        if (snapshot.isJobActiveInBackground) return
        if (!snapshot.canSubmit || snapshot.chapters.isEmpty()) return

        val patch = SeriesMetadataPatch(
            series = if (snapshot.seriesField.isDirty) snapshot.seriesField.value.trim() else null,
            tags = if (snapshot.tagsField.isDirty) {
                MangaMetadataUtils.normalizeCommaSeparated(snapshot.tagsField.value)
            } else {
                null
            },
            genre = if (snapshot.genreField.isDirty) {
                MangaMetadataUtils.normalizeCommaSeparated(snapshot.genreField.value)
            } else {
                null
            },
            seriesGroup = if (snapshot.seriesGroupField.isDirty) {
                MangaMetadataUtils.normalizeCommaSeparated(snapshot.seriesGroupField.value)
            } else {
                null
            },
            languageIso = if (snapshot.languageIsoField.isDirty) {
                snapshot.languageIsoField.value.trim().ifEmpty { "th" }
            } else {
                null
            },
            rightToLeft = if (snapshot.rtlField.isDirty) snapshot.rtlField.selectedRtl else null,
            writer = if (snapshot.writerField.isDirty) snapshot.writerField.value.trim() else null,
            summary = if (snapshot.summaryField.isDirty) snapshot.summaryField.value.trim() else null,
        )

        val chapters = snapshot.chapters
        val groupFallbackSeries = snapshot.sourceGroup?.displayTitle.orEmpty().ifBlank { "Manga" }
        val renameAndMove = patch.series != null

        _state.update {
            it.copy(
                showConfirmDialog = false,
                stage = SeriesEditStage.PROGRESS,
                processedCount = 0,
                totalCount = chapters.size,
                currentFileLabel = chapters.firstOrNull()?.chapterKey.orEmpty(),
                updatedEntries = emptyList(),
                conflictEntries = emptyList(),
                failedEntries = emptyList(),
            )
        }

        editJob?.cancel()
        editJob = scope.launch(Dispatchers.IO) {
            val jobRootDir = File(
                context.cacheDir,
                "series_edit_work/${System.currentTimeMillis()}",
            ).apply { mkdirs() }

            val updated = mutableListOf<SeriesEditUpdatedEntry>()
            val conflicts = mutableListOf<QuickConverterOutcomeEntry>()
            val failed = mutableListOf<QuickConverterOutcomeEntry>()
            val movedSourceFolders = linkedSetOf<Pair<String, String>>()
            val pcJob = processCenter?.startJobOrNull(
                com.example.process.JobSubmissionRequest(
                    type = com.example.process.ProcessJobType.COMICINFO_EDIT,
                    displayName = "Edit ComicInfo (${chapters.size})",
                    sourceLocation = groupFallbackSeries,
                    destinationLocation = patch.series ?: groupFallbackSeries,
                    totalItems = chapters.size,
                    supportsPause = false,
                    isDestructive = renameAndMove,
                    dedupeKey = "comicinfo_edit_${groupFallbackSeries.lowercase()}",
                    resourceKeys = chapters.map { it.documentUri.toString() }.toSet(),
                    lockMode = com.example.process.JobLockMode.WRITE,
                    priority = com.example.process.JobPriority.NORMAL,
                    onCancelRequested = { editJob?.cancel() },
                ),
            )

            try {
                for ((index, ch) in chapters.withIndex()) {
                    coroutineContext.ensureActive()
                    _state.update {
                        it.copy(
                            processedCount = index,
                            currentFileLabel = ch.chapterKey,
                        )
                    }
                    pcJob?.let {
                        processCenter?.updateProgress(
                            jobId = it.jobId,
                            completedItems = updated.size,
                            failedItems = failed.size,
                            skippedItems = conflicts.size,
                            totalItems = chapters.size,
                            currentStage = "Updating ComicInfo.xml",
                            currentFile = ch.fileName,
                        )
                    }

                    val itemWorkDir = File(jobRootDir, "ch_$index")
                    val chapterNumForFile = ch.resolvedChapterNumber
                    val cleanTargetSeries = patch.series?.let {
                        MangaMetadataUtils.sanitizeFilename(it, fallback = "Manga")
                    }
                    val keepTitleFileName = MangaMetadataUtils.doesFileNameEqualTitle(
                        ch.fileName,
                        ch.comicInfo?.title,
                    )
                    val targetRelativePreview = if (renameAndMove && cleanTargetSeries != null) {
                        val fileName = if (keepTitleFileName) {
                            ch.fileName
                        } else {
                            MangaMetadataUtils.buildOptionalChapterFileName(
                                patch.series!!,
                                chapterNumForFile,
                            )
                        }
                        "$cleanTargetSeries/$fileName"
                    } else {
                        ch.chapterKey
                    }

                    try {
                        val extracted = withContext(Dispatchers.IO) {
                            CbzLibraryScanner.extractCbzForEdit(
                                context = context,
                                chapterUri = ch.documentUri,
                                workDir = itemWorkDir,
                            )
                        }

                        val oldMeta = extracted.comicInfo ?: ch.comicInfo
                        val actualKeepTitleFileName = MangaMetadataUtils.doesFileNameEqualTitle(
                            ch.fileName,
                            oldMeta?.title,
                        )
                        val fallbackForChapter = ch.seriesFolder.ifBlank { groupFallbackSeries }
                        val updatedMeta = MangaMetadataUtils.mergeSeriesEditMetadata(
                            existing = oldMeta,
                            fallbackSeries = fallbackForChapter,
                            pageCount = extracted.pages.size,
                            patch = patch,
                        )

                        val tempCbz = File(itemWorkDir, "rebuilt.cbz")
                        val built = withContext(Dispatchers.IO) {
                            CbzBuilder.buildAndVerify(
                                pages = extracted.pages,
                                metadata = updatedMeta,
                                tempFile = tempCbz,
                                minimalQuickConverterXml = false,
                            )
                        }

                        val saveResult = SafLibrarySaver.moveOrReplaceCbzNoOverwrite(
                            context = context,
                            tempCbzFile = built.tempFile,
                            backupOldFile = extracted.backupCbzFile,
                            oldDocumentUri = ch.documentUri,
                            oldRelativePath = ch.chapterKey,
                            oldSeriesFolder = ch.seriesFolder,
                            libraryTreeUriString = ch.sourceTreeUri,
                            newSeriesName = updatedMeta.series,
                            chapterNumber = chapterNumForFile,
                            renameAndMove = renameAndMove,
                            expectedPageCount = extracted.pages.size,
                            overrideFileName = if (actualKeepTitleFileName) ch.fileName else null,
                        )

                        when (saveResult) {
                            is SafSaveResult.Success -> {
                                CbzLibraryScanner.invalidateChapterCache(context, ch.documentUri)
                                CbzLibraryScanner.invalidateChapterCache(context, saveResult.documentUri)
                                if (saveResult.displayName != ch.chapterKey) {
                                    repository.migrateReadingProgress(ch.chapterKey, saveResult.displayName)
                                }
                                if (renameAndMove &&
                                    ch.seriesFolder.isNotBlank() &&
                                    cleanTargetSeries != null &&
                                    !ch.seriesFolder.equals(cleanTargetSeries, ignoreCase = false)
                                ) {
                                    movedSourceFolders.add(ch.sourceTreeUri to ch.seriesFolder)
                                }
                                updated.add(
                                    SeriesEditUpdatedEntry(
                                        sourcePath = ch.chapterKey,
                                        outputPath = saveResult.displayName,
                                        sizeBytes = saveResult.verifiedSizeBytes,
                                    ),
                                )
                            }

                            is SafSaveResult.AlreadyExists -> {
                                conflicts.add(
                                    QuickConverterOutcomeEntry(
                                        sourcePath = ch.chapterKey,
                                        targetPath = saveResult.relativePath,
                                        reason = context.getString(R.string.series_edit_reason_conflict),
                                    ),
                                )
                            }

                            SafSaveResult.MissingPermission -> {
                                failed.add(
                                    QuickConverterOutcomeEntry(
                                        sourcePath = ch.chapterKey,
                                        targetPath = targetRelativePreview,
                                        reason = context.getString(R.string.quick_converter_reason_permission),
                                    ),
                                )
                            }

                            is SafSaveResult.Conflict -> {
                                conflicts.add(
                                    QuickConverterOutcomeEntry(
                                        sourcePath = ch.chapterKey,
                                        targetPath = saveResult.proposedFileName,
                                        reason = context.getString(R.string.series_edit_reason_conflict),
                                    ),
                                )
                            }

                            is SafSaveResult.Error -> {
                                failed.add(
                                    QuickConverterOutcomeEntry(
                                        sourcePath = ch.chapterKey,
                                        targetPath = targetRelativePreview,
                                        reason = saveResult.reason,
                                    ),
                                )
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed.add(
                            QuickConverterOutcomeEntry(
                                sourcePath = ch.chapterKey,
                                targetPath = targetRelativePreview,
                                reason = e.message ?: "Error",
                            ),
                        )
                    } finally {
                        itemWorkDir.deleteRecursively()
                    }

                    _state.update {
                        it.copy(
                            processedCount = index + 1,
                            updatedEntries = updated.toList(),
                            conflictEntries = conflicts.toList(),
                            failedEntries = failed.toList(),
                        )
                    }
                }

                // Clean up old series folder(s) ONLY if empty after moving
                withContext(Dispatchers.IO) {
                    movedSourceFolders.forEach { (treeUriStr, oldFolder) ->
                        SafLibrarySaver.deleteSubfolderIfEmpty(
                            context = context,
                            rootTreeUri = Uri.parse(treeUriStr),
                            folderName = oldFolder,
                        )
                    }
                }

                // Save updated preset/tags for autocomplete if user edited series-level fields
                if (updated.isNotEmpty()) {
                    val effectiveSeries = patch.series ?: snapshot.seriesField.initialSharedValue
                    if (effectiveSeries.isNotBlank()) {
                        val effectiveTags = patch.tags ?: snapshot.tagsField.initialSharedValue
                        val effectiveGenre = patch.genre ?: snapshot.genreField.initialSharedValue
                        val effectiveGroup = patch.seriesGroup ?: snapshot.seriesGroupField.initialSharedValue
                        val effectiveLang = patch.languageIso
                            ?: snapshot.languageIsoField.initialSharedValue.ifBlank { "th" }
                        val effectiveRtl = patch.rightToLeft ?: snapshot.rtlField.initialShared ?: true
                        val effectiveWriter = patch.writer ?: snapshot.writerField.initialSharedValue

                        repository.saveSeriesPresetAndTags(
                            preset = SeriesPresetEntity(
                                seriesName = effectiveSeries,
                                tags = effectiveTags,
                                genre = effectiveGenre,
                                seriesGroup = effectiveGroup,
                                rightToLeft = effectiveRtl,
                                languageIso = effectiveLang,
                                writer = effectiveWriter,
                                updatedAt = System.currentTimeMillis(),
                            ),
                            tagsList = MangaMetadataUtils.parseTagsList(effectiveTags),
                        )
                    }
                }
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = when {
                            failed.isNotEmpty() && updated.isEmpty() -> com.example.process.ProcessJobStatus.FAILED
                            failed.isNotEmpty() || conflicts.isNotEmpty() -> com.example.process.ProcessJobStatus.COMPLETED_WITH_WARNINGS
                            else -> com.example.process.ProcessJobStatus.COMPLETED
                        },
                        completedItems = updated.size,
                        totalItems = chapters.size,
                        failedItems = failed.size,
                        skippedItems = conflicts.size,
                        summaryMessage = "ComicInfo edit: ${updated.size} updated, ${conflicts.size} conflicts, ${failed.size} failed",
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                pcJob?.let {
                    processCenter?.completeJob(
                        jobId = it.jobId,
                        finalStatus = com.example.process.ProcessJobStatus.CANCELLED,
                        completedItems = updated.size,
                        totalItems = chapters.size,
                        failedItems = failed.size,
                        skippedItems = conflicts.size,
                        summaryMessage = "ComicInfo edit cancelled",
                    )
                }
                throw e
            } finally {
                jobRootDir.deleteRecursively()
            }

            _state.update {
                it.copy(
                    stage = SeriesEditStage.REPORT,
                    currentFileLabel = "",
                    updatedEntries = updated.toList(),
                    conflictEntries = conflicts.toList(),
                    failedEntries = failed.toList(),
                )
            }

            onSeriesEditCompleted()
            onNotify(
                context.getString(
                    R.string.series_edit_summary_toast,
                    updated.size,
                    conflicts.size,
                    failed.size,
                ),
            )
        }
    }

    fun cleanupAllTemp() {
        editJob?.cancel()
        File(context.cacheDir, "series_edit_work").deleteRecursively()
    }

    private fun buildTextFieldState(
        chapters: List<CbzChapterItem>,
        extractor: (CbzChapterItem) -> String,
    ): SeriesEditTextFieldState {
        val values = chapters.map(extractor).distinct()
        return if (values.size <= 1) {
            val shared = values.firstOrNull().orEmpty()
            SeriesEditTextFieldState(
                initialSharedValue = shared,
                isMixed = false,
                value = shared,
                isDirty = false,
            )
        } else {
            SeriesEditTextFieldState(
                initialSharedValue = "",
                isMixed = true,
                value = "",
                isDirty = false,
            )
        }
    }
}
