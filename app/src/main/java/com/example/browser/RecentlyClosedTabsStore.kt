package com.example.browser

import android.content.Context
import java.io.File

/**
 * Lightweight metadata snapshot of a recently closed tab.
 * Deliberately excludes cookies, form inputs, passwords, auth tokens, and WebView session blobs.
 */
data class RecentlyClosedTab(
    val url: String,
    val title: String,
    val isDesktopMode: Boolean = false,
    val previousGroupId: Long? = null,
    val previousPosition: Int = 0,
    val closedAtMs: Long = 0L,
)

/**
 * Pure-Kotlin, JVM-test-safe LIFO history buffer for recently closed tabs.
 */
class RecentlyClosedTabsHistory(
    maxSize: Int = DEFAULT_MAX_SIZE,
) {
    var maxSize: Int = maxSize.coerceIn(MIN_SIZE, MAX_SIZE)
        set(value) {
            field = value.coerceIn(MIN_SIZE, MAX_SIZE)
            trim()
        }

    private val entries = ArrayDeque<RecentlyClosedTab>()

    fun record(
        url: String,
        title: String,
        isDesktopMode: Boolean = false,
        previousGroupId: Long? = null,
        previousPosition: Int = 0,
        closedAtMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val sanitizedUrl = sanitizeUrl(url) ?: return false
        val cleanTitle = title.trim().take(MAX_TITLE_LENGTH)
            .ifBlank { UrlUtils.displayHostOrUrl(sanitizedUrl) }
        entries.addFirst(
            RecentlyClosedTab(
                url = sanitizedUrl,
                title = cleanTitle,
                isDesktopMode = isDesktopMode,
                previousGroupId = previousGroupId,
                previousPosition = previousPosition.coerceAtLeast(0),
                closedAtMs = closedAtMs,
            ),
        )
        trim()
        return true
    }

    fun popMostRecent(): RecentlyClosedTab? = entries.removeFirstOrNull()

    fun peekMostRecent(): RecentlyClosedTab? = entries.firstOrNull()

    fun snapshot(): List<RecentlyClosedTab> = entries.toList()

    fun size(): Int = entries.size

    fun isEmpty(): Boolean = entries.isEmpty()

    fun clear() {
        entries.clear()
    }

    fun encode(): String {
        if (entries.isEmpty()) return ""
        return entries.joinToString(RECORD_SEP) { item ->
            listOf(
                escape(item.url),
                escape(item.title),
                if (item.isDesktopMode) "1" else "0",
                item.previousGroupId?.toString().orEmpty(),
                item.previousPosition.toString(),
                item.closedAtMs.toString(),
            ).joinToString(FIELD_SEP)
        }
    }

    fun restoreFromEncoded(raw: String?) {
        entries.clear()
        if (raw.isNullOrBlank()) return
        raw.split(RECORD_SEP).forEach { record ->
            if (record.isBlank()) return@forEach
            val parts = record.split(FIELD_SEP)
            if (parts.size < 6) return@forEach
            val url = sanitizeUrl(unescape(parts[0])) ?: return@forEach
            val title = unescape(parts[1]).trim().take(MAX_TITLE_LENGTH)
            val desktop = parts[2] == "1"
            val groupId = parts[3].toLongOrNull()
            val pos = parts[4].toIntOrNull()?.coerceAtLeast(0) ?: 0
            val closedAt = parts[5].toLongOrNull() ?: 0L
            entries.addLast(
                RecentlyClosedTab(
                    url = url,
                    title = title.ifBlank { UrlUtils.displayHostOrUrl(url) },
                    isDesktopMode = desktop,
                    previousGroupId = groupId,
                    previousPosition = pos,
                    closedAtMs = closedAt,
                ),
            )
        }
        trim()
    }

    private fun trim() {
        while (entries.size > maxSize) {
            entries.removeLastOrNull()
        }
    }

    companion object {
        const val DEFAULT_MAX_SIZE = 25
        const val MIN_SIZE = 5
        const val MAX_SIZE = 50
        private const val MAX_TITLE_LENGTH = 200
        private const val RECORD_SEP = "\n"
        private const val FIELD_SEP = "\t"

        fun sanitizeUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return null
            if (UrlUtils.isHomeUrl(trimmed)) return null
            if (trimmed.equals("about:blank", ignoreCase = true)) return null
            if (!UrlUtils.isHttpOrHttps(trimmed)) return null
            return trimmed
        }

        private fun escape(raw: String): String = raw
            .replace("%", "%25")
            .replace("\t", "%09")
            .replace("\n", "%0A")
            .replace("\r", "%0D")

        private fun unescape(raw: String): String = raw
            .replace("%0D", "\r")
            .replace("%0A", "\n")
            .replace("%09", "\t")
            .replace("%25", "%")
    }
}

/**
 * Persistent file-backed store for recently closed tab metadata in app-private storage.
 */
class RecentlyClosedTabsStore(
    context: Context,
    maxSize: Int = RecentlyClosedTabsHistory.DEFAULT_MAX_SIZE,
) {
    private val file = File(context.applicationContext.filesDir, "recently_closed_tabs.tsv")
    private val lock = Any()
    private val history = RecentlyClosedTabsHistory(maxSize)

    init {
        loadFromDisk()
    }

    fun record(
        url: String,
        title: String,
        isDesktopMode: Boolean,
        previousGroupId: Long?,
        previousPosition: Int,
        closedAtMs: Long = System.currentTimeMillis(),
    ): Boolean = synchronized(lock) {
        val added = history.record(
            url = url,
            title = title,
            isDesktopMode = isDesktopMode,
            previousGroupId = previousGroupId,
            previousPosition = previousPosition,
            closedAtMs = closedAtMs,
        )
        if (added) persistToDisk()
        added
    }

    fun popMostRecent(): RecentlyClosedTab? = synchronized(lock) {
        val popped = history.popMostRecent()
        if (popped != null) persistToDisk()
        popped
    }

    fun snapshot(): List<RecentlyClosedTab> = synchronized(lock) {
        history.snapshot()
    }

    fun clear() = synchronized(lock) {
        history.clear()
        persistToDisk()
    }

    fun setMaxSize(limit: Int) = synchronized(lock) {
        history.maxSize = limit
        persistToDisk()
    }

    private fun loadFromDisk() = synchronized(lock) {
        try {
            if (file.exists()) {
                history.restoreFromEncoded(file.readText(Charsets.UTF_8))
            }
        } catch (_: Exception) {
        }
    }

    private fun persistToDisk() {
        try {
            val encoded = history.encode()
            if (encoded.isEmpty()) {
                if (file.exists()) file.delete()
            } else {
                val tmp = File(file.parentFile, "${file.name}.tmp")
                tmp.writeText(encoded, Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    file.writeText(encoded, Charsets.UTF_8)
                    tmp.delete()
                }
            }
        } catch (_: Exception) {
        }
    }
}
