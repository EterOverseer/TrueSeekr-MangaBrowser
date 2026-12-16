package com.example.manga

import java.math.BigDecimal
import java.util.Locale

data class QuickConverterParsedName(
    val seriesName: String,
    val chapterNumber: String?,
    val paddedNumber: String?,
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

object MangaMetadataUtils {

    private val EXPLICIT_CHAPTER_REGEX = Regex(
        "(?:ตอนที่|ตอน|chapter|chap\\.?|ch\\.?|episode|ep\\.?|#)\\s*(\\d+(?:\\.\\d+)?)",
        RegexOption.IGNORE_CASE,
    )

    private val FALLBACK_NUMBER_REGEX = Regex(
        "(?:^|[\\s\\-_/\\[\\(])(\\d{1,4}(?:\\.\\d+)?)(?:$|[\\s\\-_/\\]\\)])",
    )

    private val NUMERIC_CHAPTER_REGEX = Regex("^(\\d+)(\\.\\d+)?$")

    private val QUICK_CONVERTER_CHAPTER_REGEX = Regex("^(.+?)[ _]+(\\d+)$")

    private val CBZ_FORMATTED_NUMBER_REGEX = Regex("^.+\\s-\\s(\\d+(?:\\.\\d+)?)(?:\\s\\(\\d+\\))?$")

    private val DISALLOWED_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")

    fun normalizeSeriesDisplay(raw: String): String {
        return raw.trim().replace(Regex("\\s+"), " ")
    }

    fun normalizeSeriesKey(raw: String): String {
        return normalizeSeriesDisplay(raw).lowercase(Locale.ROOT)
    }

    fun parseQuickConverterZipName(fileName: String): QuickConverterParsedName {
        val cleanName = fileName.trim()
        val withoutExt = if (cleanName.lowercase(Locale.US).endsWith(".zip")) {
            cleanName.dropLast(4)
        } else {
            cleanName
        }

        val match = QUICK_CONVERTER_CHAPTER_REGEX.matchEntire(withoutExt)
        if (match != null) {
            val series = normalizeSeriesDisplay(match.groupValues[1])
            val digits = match.groupValues[2]
            if (series.isNotEmpty()) {
                val displayNum = digits.trimStart('0').ifEmpty { "0" }
                return QuickConverterParsedName(
                    seriesName = series,
                    chapterNumber = displayNum,
                    paddedNumber = padChapterNumber(digits),
                )
            }
        }

        return QuickConverterParsedName(
            seriesName = normalizeSeriesDisplay(withoutExt).ifEmpty { "Manga" },
            chapterNumber = null,
            paddedNumber = null,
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
        )
    }

    fun extractChapterNumberFromCbzFileName(fileName: String): String? {
        val base = if (fileName.lowercase(Locale.US).endsWith(".cbz")) {
            fileName.dropLast(4)
        } else {
            fileName
        }
        CBZ_FORMATTED_NUMBER_REGEX.matchEntire(base)?.let { match ->
            return stripLeadingZerosForDisplay(match.groupValues[1])
        }
        QUICK_CONVERTER_CHAPTER_REGEX.matchEntire(base)?.let { match ->
            return stripLeadingZerosForDisplay(match.groupValues[2])
        }
        return null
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
}
