package com.example.manga

/**
 * Keeps the recovery provenance in the actual CBZ ComicInfo.xml, not only in app-local UI state.
 */
object MangaRepairTagger {
    const val RE_FIX_TAG = "RE-Fix"

    fun addTag(existingTags: String, tag: String = RE_FIX_TAG): String {
        val normalizedTag = tag.trim()
        if (normalizedTag.isEmpty()) return existingTags.trim()
        val existing = existingTags
            .split(',', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (existing.any { it.equals(normalizedTag, ignoreCase = true) }) {
            return existing.map { if (it.equals(normalizedTag, ignoreCase = true)) normalizedTag else it }
                .joinToString(", ")
        }
        return (existing + normalizedTag).joinToString(", ")
    }
}
