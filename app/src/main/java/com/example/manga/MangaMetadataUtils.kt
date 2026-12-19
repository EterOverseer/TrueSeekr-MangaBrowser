package com.example.manga

import java.math.BigDecimal
import java.util.Locale

data class ChapterNameParseResult(
    val seriesName: String,
    val chapterNumber: String?,
    val paddedNumber: String?,
    val titleFromTrailingText: String?,
    val usedParentFolderFallback: Boolean,
) {
    val isChapter: Boolean
        get() = chapterNumber != null
}

data class QuickConverterParsedName(
    val seriesName: String,
    val chapterNumber: String?,
    val paddedNumber: String?,
    val titleFromTrailingText: String? = null,
) {
    val isChapter: Boolean
        get() = chapterNumber != null
}

data class SeriesMetadataPatch(
    val series: String? = null,
    val tags: String? = null,
    val genre: String? = null,
    val seriesGroup: String? = null,
    val languageIso: String? = null,
    val rightToLeft: Boolean? = null,
    val writer: String? = null,
    val summary: String? = null,
)

data class CbzReformatPlanInput(
    val id: String,
    val relativePath: String,
    val fileName: String,
    val parentFolderName: String,
    val comicInfo: ComicInfoMetadata?,
    val pageCount: Int,
)

data class CbzReformatPlanItem(
    val input: CbzReformatPlanInput,
    val targetSeriesFolder: String,
    val targetFileName: String,
    val targetRelativePath: String,
    val isMoveToOtherUnmodified: Boolean,
    val updatedMetadata: ComicInfoMetadata?,
    val sortChapterNumber: String?,
)

object MangaMetadataUtils {

    private val EXPLICIT_CHAPTER_REGEX = Regex(
        "(?:ตอนที่|ตอน|chapter|chap\\.?|ch\\.?|episode|ep\\.?|#)\\s*(\\d+(?:\\.\\d+)?)",
        RegexOption.IGNORE_CASE,
    )

    private val MARKER_WORD_NUMBER_REGEX = Regex(
        "(?:ตอนที่|(?<![A-Za-z])(?:chapter|ch|part))[.\\s_]*(\\d+(?:\\.\\d+)?)",
        RegexOption.IGNORE_CASE,
    )

    private val END_NUMBER_REGEX = Regex("[ _]+(\\d+(?:\\.\\d+)?)\\s*$")

    private val FALLBACK_NUMBER_REGEX = Regex(
        "(?:^|[\\s\\-_/\\[\\(])(\\d{1,4}(?:\\.\\d+)?)(?:$|[\\s\\-_/\\]\\)])",
    )

    private val NUMERIC_CHAPTER_REGEX = Regex("^(\\d+)(\\.\\d+)?$")

    private val CBZ_FORMATTED_NUMBER_REGEX = Regex("^.+\\s-\\s(\\d+(?:\\.\\d+)?)(?:\\s\\(\\d+\\))?$")

    private val DISALLOWED_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")

    fun normalizeSeriesDisplay(raw: String): String {
        return raw.trim().replace(Regex("\\s+"), " ")
    }

    fun normalizeSeriesKey(raw: String): String {
        return normalizeSeriesDisplay(raw).lowercase(Locale.ROOT)
    }

    fun stripArchiveExtension(fileName: String): String {
        val clean = fileName.trim()
        val lower = clean.lowercase(Locale.US)
        return when {
            lower.endsWith(".zip") || lower.endsWith(".cbz") -> clean.dropLast(4)
            else -> clean
        }
    }

    fun trimSeriesBoundaryChars(raw: String): String {
        return raw.trim(' ', '_', '-', '.', '\t', '\r', '\n')
            .replace(Regex("\\s+"), " ")
    }

    fun parseChapterName(
        rawName: String,
        parentFolderName: String = "",
        stripExtension: Boolean = true,
    ): ChapterNameParseResult {
        val base = if (stripExtension) stripArchiveExtension(rawName) else rawName.trim()
        if (base.isEmpty()) {
            val fallback = trimSeriesBoundaryChars(parentFolderName).ifEmpty { "Manga" }
            return ChapterNameParseResult(
                seriesName = fallback,
                chapterNumber = null,
                paddedNumber = null,
                titleFromTrailingText = null,
                usedParentFolderFallback = true,
            )
        }

        data class MarkerCandidate(
            val markerStart: Int,
            val markerEnd: Int,
            val numberStart: Int,
            val rawNumber: String,
            val isWordMarker: Boolean,
        )

        val candidates = mutableListOf<MarkerCandidate>()
        MARKER_WORD_NUMBER_REGEX.findAll(base).forEach { m ->
            val numGroup = m.groups[1] ?: return@forEach
            candidates.add(
                MarkerCandidate(
                    markerStart = m.range.first,
                    markerEnd = m.range.last + 1,
                    numberStart = numGroup.range.first,
                    rawNumber = numGroup.value,
                    isWordMarker = true,
                ),
            )
        }
        END_NUMBER_REGEX.find(base)?.let { m ->
            val numGroup = m.groups[1]
            if (numGroup != null) {
                candidates.add(
                    MarkerCandidate(
                        markerStart = m.range.first,
                        markerEnd = m.range.last + 1,
                        numberStart = numGroup.range.first,
                        rawNumber = numGroup.value,
                        isWordMarker = false,
                    ),
                )
            }
        }

        val winner = candidates.maxWithOrNull(
            compareBy<MarkerCandidate> { it.numberStart }
                .thenBy { if (it.isWordMarker) 1 else 0 },
        )

        if (winner == null) {
            return ChapterNameParseResult(
                seriesName = normalizeSeriesDisplay(base).ifEmpty {
                    trimSeriesBoundaryChars(parentFolderName).ifEmpty { "Manga" }
                },
                chapterNumber = null,
                paddedNumber = null,
                titleFromTrailingText = null,
                usedParentFolderFallback = false,
            )
        }

        val beforeMarker = trimSeriesBoundaryChars(base.substring(0, winner.markerStart))
        val usedParent = beforeMarker.isEmpty()
        val series = if (usedParent) {
            trimSeriesBoundaryChars(parentFolderName).ifEmpty { "Manga" }
        } else {
            beforeMarker
        }

        val trailing = trimSeriesBoundaryChars(base.substring(winner.markerEnd))
        val titleFromTrailing = if (trailing.isNotEmpty()) base else null
        val displayNum = stripLeadingZerosForDisplay(winner.rawNumber)
        val padded = padChapterNumber(winner.rawNumber)

        return ChapterNameParseResult(
            seriesName = series,
            chapterNumber = displayNum,
            paddedNumber = padded,
            titleFromTrailingText = titleFromTrailing,
            usedParentFolderFallback = usedParent,
        )
    }

    fun parseQuickConverterZipName(
        fileName: String,
        parentFolderName: String = "",
    ): QuickConverterParsedName {
        val parsed = parseChapterName(
            rawName = fileName,
            parentFolderName = parentFolderName,
            stripExtension = true,
        )
        return QuickConverterParsedName(
            seriesName = parsed.seriesName,
            chapterNumber = parsed.chapterNumber,
            paddedNumber = parsed.paddedNumber,
            titleFromTrailingText = parsed.titleFromTrailingText,
        )
    }

    fun doesFileNameEqualTitle(fileName: String, title: String?): Boolean {
        val cleanTitle = title?.trim().orEmpty()
        if (cleanTitle.isEmpty()) return false
        val stem = stripArchiveExtension(fileName)
        if (stem.isEmpty()) return false
        if (stem.equals(cleanTitle, ignoreCase = true)) return true
        val sanitizedTitle = sanitizeFilename(cleanTitle, fallback = "")
        return sanitizedTitle.isNotEmpty() && stem.equals(sanitizedTitle, ignoreCase = true)
    }

    fun planCbzReformat(
        inputs: List<CbzReformatPlanInput>,
        existingRootSubfoldersByKey: Map<String, String> = emptyMap(),
    ): List<CbzReformatPlanItem> {
        val canonicalSeriesByKey = HashMap<String, String>(existingRootSubfoldersByKey)

        data class RawPlan(
            val input: CbzReformatPlanInput,
            val rawSeriesForKey: String?,
            val numberForFile: String?,
            val updatedMeta: ComicInfoMetadata?,
            val isOther: Boolean,
        )

        val rawPlans = inputs.map { item ->
            val meta = item.comicInfo
            val existingSeries = meta?.series?.trim().orEmpty()
            if (meta == null || existingSeries.isEmpty()) {
                RawPlan(
                    input = item,
                    rawSeriesForKey = null,
                    numberForFile = null,
                    updatedMeta = null,
                    isOther = true,
                )
            } else {
                val existingNum = meta.number.trim()
                val resolvedSeries: String
                val resolvedNumber: String?
                val resolvedTitle: String

                if (existingNum.isEmpty()) {
                    val parsed = parseChapterName(
                        rawName = existingSeries,
                        parentFolderName = item.parentFolderName.ifBlank { "Other" },
                        stripExtension = false,
                    )
                    if (parsed.isChapter) {
                        resolvedSeries = parsed.seriesName
                        resolvedNumber = parsed.paddedNumber
                        resolvedTitle = meta.title.trim().ifEmpty {
                            parsed.titleFromTrailingText.orEmpty()
                        }
                    } else {
                        resolvedSeries = normalizeSeriesDisplay(existingSeries)
                        resolvedNumber = null
                        resolvedTitle = meta.title.trim()
                    }
                } else {
                    // Number already set: leave Series untouched
                    resolvedSeries = normalizeSeriesDisplay(existingSeries)
                    resolvedNumber = padChapterNumber(existingNum)
                    resolvedTitle = meta.title.trim()
                }

                val seriesKey = normalizeSeriesKey(resolvedSeries)
                canonicalSeriesByKey.putIfAbsent(
                    seriesKey,
                    sanitizeFilename(resolvedSeries, fallback = "Manga"),
                )

                val newMeta = meta.copy(
                    series = resolvedSeries,
                    number = resolvedNumber.orEmpty(),
                    title = resolvedTitle,
                    pageCount = if (item.pageCount > 0) item.pageCount else meta.pageCount,
                )

                RawPlan(
                    input = item,
                    rawSeriesForKey = resolvedSeries,
                    numberForFile = resolvedNumber,
                    updatedMeta = newMeta,
                    isOther = false,
                )
            }
        }

        val planned = rawPlans.mapNotNull { raw ->
            val input = raw.input
            if (raw.isOther) {
                val targetFolder = "Other"
                val targetFileName = input.fileName
                val targetRel = "$targetFolder/$targetFileName"
                if (targetRel == input.relativePath) {
                    null
                } else {
                    CbzReformatPlanItem(
                        input = input,
                        targetSeriesFolder = targetFolder,
                        targetFileName = targetFileName,
                        targetRelativePath = targetRel,
                        isMoveToOtherUnmodified = true,
                        updatedMetadata = null,
                        sortChapterNumber = extractChapterNumberFromCbzFileName(input.fileName),
                    )
                }
            } else {
                val rawSeries = raw.rawSeriesForKey ?: "Manga"
                val key = normalizeSeriesKey(rawSeries)
                val targetFolder = canonicalSeriesByKey[key]
                    ?: sanitizeFilename(rawSeries, fallback = "Manga")
                val meta = raw.updatedMeta!!
                val keepTitleFileName = doesFileNameEqualTitle(input.fileName, meta.title)
                val targetFileName = if (keepTitleFileName || raw.numberForFile.isNullOrBlank()) {
                    input.fileName
                } else {
                    buildChapterFileName(targetFolder, raw.numberForFile)
                }
                val targetRel = "$targetFolder/$targetFileName"
                val oldMeta = input.comicInfo
                val metaChanged = oldMeta == null ||
                    oldMeta.series.trim() != meta.series.trim() ||
                    oldMeta.number.trim() != meta.number.trim() ||
                    oldMeta.title.trim() != meta.title.trim()

                if (targetRel == input.relativePath && !metaChanged) {
                    null
                } else {
                    CbzReformatPlanItem(
                        input = input,
                        targetSeriesFolder = targetFolder,
                        targetFileName = targetFileName,
                        targetRelativePath = targetRel,
                        isMoveToOtherUnmodified = false,
                        updatedMetadata = meta,
                        sortChapterNumber = raw.numberForFile?.let { stripLeadingZerosForDisplay(it) }
                            ?: extractChapterNumberFromCbzFileName(input.fileName),
                    )
                }
            }
        }

        return planned.sortedWith(
            compareBy<CbzReformatPlanItem, String>(NaturalSortComparator) { it.targetSeriesFolder }
                .thenComparator { a, b -> compareChapterNumbers(a.sortChapterNumber, b.sortChapterNumber) }
                .thenBy(NaturalSortComparator) { it.input.relativePath },
        )
    }

    fun mergeSeriesEditMetadata(
        existing: ComicInfoMetadata?,
        fallbackSeries: String,
        pageCount: Int,
        patch: SeriesMetadataPatch,
    ): ComicInfoMetadata {
        val baseSeries = existing?.series?.takeIf { it.isNotBlank() } ?: fallbackSeries
        return ComicInfoMetadata(
            series = patch.series?.trim()?.takeIf { it.isNotEmpty() } ?: baseSeries,
            number = existing?.number.orEmpty(),
            title = existing?.title.orEmpty(),
            tags = patch.tags ?: existing?.tags.orEmpty(),
            genre = patch.genre ?: existing?.genre.orEmpty(),
            seriesGroup = patch.seriesGroup ?: existing?.seriesGroup.orEmpty(),
            rightToLeft = patch.rightToLeft ?: (existing?.rightToLeft ?: true),
            languageIso = patch.languageIso?.trim() ?: (existing?.languageIso ?: "th"),
            web = existing?.web.orEmpty(),
            volume = existing?.volume.orEmpty(),
            writer = patch.writer?.trim() ?: existing?.writer.orEmpty(),
            summary = patch.summary?.trim() ?: existing?.summary.orEmpty(),
            pageCount = pageCount,
            extraRawFields = existing?.extraRawFields.orEmpty(),
        )
    }

    fun extractChapterNumberFromCbzFileName(fileName: String): String? {
        val base = stripArchiveExtension(fileName)
        CBZ_FORMATTED_NUMBER_REGEX.matchEntire(base)?.let { match ->
            return stripLeadingZerosForDisplay(match.groupValues[1])
        }
        val parsed = parseChapterName(base, parentFolderName = "", stripExtension = false)
        return parsed.chapterNumber
    }

    fun compareChapterNumbers(numA: String?, numB: String?): Int {
        val cleanA = numA?.trim().orEmpty()
        val cleanB = numB?.trim().orEmpty()
        if (cleanA.isEmpty() && cleanB.isEmpty()) return 0
        if (cleanA.isEmpty()) return 1
        if (cleanB.isEmpty()) return -1

        val decA = cleanA.toBigDecimalOrNull()
        val decB = cleanB.toBigDecimalOrNull()
        if (decA != null && decB != null) {
            return decA.compareTo(decB)
        }
        return NaturalSortComparator.compare(cleanA, cleanB)
    }

    fun guessChapterNumber(pageTitle: String): String {
        val cleaned = pageTitle.trim()
        if (cleaned.isEmpty()) return ""

        EXPLICIT_CHAPTER_REGEX.find(cleaned)?.let { match ->
            return stripLeadingZerosForDisplay(match.groupValues[1])
        }

        val candidates = FALLBACK_NUMBER_REGEX.findAll(cleaned)
            .map { it.groupValues[1] }
            .filter { candidate ->
                val intPart = candidate.substringBefore('.').toIntOrNull() ?: return@filter false
                // Avoid common years (Gregorian 1950..2100 or Thai BE 2500..2600) as fallback
                intPart !in 1950..2100 && intPart !in 2500..2600
            }
            .toList()

        return candidates.lastOrNull()?.let { stripLeadingZerosForDisplay(it) }.orEmpty()
    }

    private fun stripLeadingZerosForDisplay(raw: String): String {
        val dotIdx = raw.indexOf('.')
        return if (dotIdx >= 0) {
            val intPart = raw.substring(0, dotIdx).toIntOrNull()?.toString() ?: raw.substring(0, dotIdx)
            "$intPart${raw.substring(dotIdx)}"
        } else {
            raw.toIntOrNull()?.toString() ?: raw
        }
    }

    fun padChapterNumber(rawNumber: String): String {
        val trimmed = rawNumber.trim()
        if (trimmed.isEmpty()) return "001"
        val match = NUMERIC_CHAPTER_REGEX.matchEntire(trimmed)
        if (match != null) {
            val intVal = match.groupValues[1].toBigIntegerOrNull()
            val paddedInt = if (intVal != null) {
                intVal.toString().padStart(3, '0')
            } else {
                match.groupValues[1].padStart(3, '0')
            }
            val frac = match.groupValues[2]
            return "$paddedInt$frac"
        }
        return trimmed
    }

    fun sanitizeFilename(raw: String, fallback: String = "Untitled"): String {
        val cleaned = DISALLOWED_FILENAME_CHARS
            .replace(raw, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd('.')
            .trim()
        return cleaned.ifEmpty { fallback }
    }

    fun buildChapterFileName(
        series: String,
        number: String,
        duplicateIndex: Int? = null,
    ): String {
        val cleanSeries = sanitizeFilename(series, fallback = "Manga")
        val paddedNumber = sanitizeFilename(padChapterNumber(number), fallback = "001")
        val suffix = if (duplicateIndex != null && duplicateIndex >= 2) " ($duplicateIndex)" else ""
        return "$cleanSeries - $paddedNumber$suffix.cbz"
    }

    fun buildOptionalChapterFileName(
        series: String,
        number: String?,
        duplicateIndex: Int? = null,
    ): String {
        val cleanSeries = sanitizeFilename(series, fallback = "Manga")
        val trimmedNum = number?.trim().orEmpty()
        val suffix = if (duplicateIndex != null && duplicateIndex >= 2) " ($duplicateIndex)" else ""
        if (trimmedNum.isEmpty()) {
            return "$cleanSeries$suffix.cbz"
        }
        val paddedNumber = sanitizeFilename(padChapterNumber(trimmedNum), fallback = "001")
        return "$cleanSeries - $paddedNumber$suffix.cbz"
    }

    fun normalizeCommaSeparated(raw: String): String {
        return raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(", ")
    }

    fun parseTagsList(raw: String): List<String> {
        return raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun formatPageEntryName(indexZeroBased: Int, totalPages: Int, extension: String): String {
        val digits = maxOf(3, totalPages.toString().length)
        val num = (indexZeroBased + 1).toString().padStart(digits, '0')
        val ext = extension.lowercase(Locale.US).trimStart('.')
        return "$num.$ext"
    }

    private val EXCLUDER_TIMESTAMP_SUFFIX_REGEX = Regex("_[0-9]{8}_[0-9]{6}(?:_[0-9]+)?$")

    fun stripTimestampSuffixForRecovery(folderName: String): String {
        val trimmed = folderName.trim()
        val stripped = EXCLUDER_TIMESTAMP_SUFFIX_REGEX.replace(trimmed, "").trim('_', ' ')
        return sanitizeFilename(stripped.ifEmpty { trimmed }, fallback = "Recovered")
    }
}
