package com.example.manga

import java.util.Locale

object MangaMetadataUtils {

    private val EXPLICIT_CHAPTER_REGEX = Regex(
        "(?:ตอนที่|ตอน|chapter|chap\\.?|ch\\.?|episode|ep\\.?|#)\\s*(\\d+(?:\\.\\d+)?)",
        RegexOption.IGNORE_CASE,
    )

    private val FALLBACK_NUMBER_REGEX = Regex(
        "(?:^|[\\s\\-_/\\[\\(])(\\d{1,4}(?:\\.\\d+)?)(?:$|[\\s\\-_/\\]\\)])",
    )

    private val NUMERIC_CHAPTER_REGEX = Regex("^(\\d+)(\\.\\d+)?$")

    private val DISALLOWED_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")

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
            val intVal = match.groupValues[1].toIntOrNull()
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
