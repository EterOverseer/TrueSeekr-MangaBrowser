package com.example.browser

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class AdBlockProtectionMode(val id: String) {
    BALANCED("balanced"),
    AGGRESSIVE("aggressive"),
    MAXIMUM("maximum"),
    ;

    companion object {
        fun fromId(raw: String?): AdBlockProtectionMode =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: AGGRESSIVE
    }
}

enum class FilterUpdateFrequency(val id: String, val intervalMs: Long) {
    DAILY("daily", 24L * 60L * 60L * 1000L),
    WEEKLY("weekly", 7L * 24L * 60L * 60L * 1000L),
    MANUAL("manual", Long.MAX_VALUE),
    ;

    companion object {
        fun fromId(raw: String?): FilterUpdateFrequency =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: WEEKLY
    }
}

enum class BlockReason {
    NEW_WINDOW,
    CROSS_DOMAIN_REDIRECT,
    EXTERNAL_SCHEME_REDIRECT,
}

data class BlockedEvent(
    val id: Long,
    val url: String?,
    val host: String,
    val reason: BlockReason,
)

/**
 * Privacy-safe blocking log record. Stores only the sanitized host/scheme (never query strings,
 * paths, auth tokens, cookies, or credentials).
 */
data class SanitizedBlockLogEntry(
    val id: Long,
    val timestampMs: Long,
    val host: String,
    val category: String,
    val reason: String,
    val mode: AdBlockProtectionMode,
)

class BlockingLogBuffer(
    private val maxEntries: Int = 150,
) {
    private val lock = Any()
    private val buffer = ArrayDeque<SanitizedBlockLogEntry>()
    private var nextId = 1L

    private val _entries = MutableStateFlow<List<SanitizedBlockLogEntry>>(emptyList())
    val entries: StateFlow<List<SanitizedBlockLogEntry>> = _entries.asStateFlow()

    fun record(
        rawUrl: String?,
        category: String,
        reason: String,
        mode: AdBlockProtectionMode,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        val sanitizedHost = sanitizeHostForLog(rawUrl)
        val entry = synchronized(lock) {
            val item = SanitizedBlockLogEntry(
                id = nextId++,
                timestampMs = timestampMs,
                host = sanitizedHost,
                category = category.take(32),
                reason = reason.take(64),
                mode = mode,
            )
            buffer.addFirst(item)
            while (buffer.size > maxEntries) {
                buffer.removeLastOrNull()
            }
            _entries.value = buffer.toList()
            item
        }
        entry
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    fun snapshot(): List<SanitizedBlockLogEntry> = synchronized(lock) { buffer.toList() }

    companion object {
        fun sanitizeHostForLog(rawUrl: String?): String {
            if (rawUrl.isNullOrBlank()) return "unknown"
            val trimmed = rawUrl.trim()
            if (!UrlUtils.isHttpOrHttps(trimmed)) {
                val scheme = trimmed.substringBefore(':', "scheme").lowercase(Locale.ROOT)
                return "$scheme://"
            }
            val host = UrlUtils.extractHost(trimmed)
                .substringBefore('?')
                .substringBefore('#')
                .substringBefore('/')
                .lowercase(Locale.ROOT)
            return host.ifBlank { "unknown" }
        }
    }
}

sealed interface NavigationDecision {
    data object Allow : NavigationDecision
    data class Block(val reason: BlockReason, val targetUrl: String, val host: String) : NavigationDecision
}

/**
 * Centralized Popup & Redirect Controller implementing mode-aware heuristics:
 * - Balanced: blocks unrequested popups/redirects while allowing user-gesture same-site windows
 * - Aggressive (default): blocks unrequested popups, cross-domain windows/redirects & auto external schemes
 * - Maximum: blocks all new windows, redirects, and automatic external schemes unless explicitly allowed once
 */
class PopupRedirectGuard(
    private val touchWindowMs: Long = 1800L,
) {
    @Volatile
    var enabled: Boolean = true

    @Volatile
    var protectionMode: AdBlockProtectionMode = AdBlockProtectionMode.AGGRESSIVE

    @Volatile
    var redirectBlockingEnabled: Boolean = true

    @Volatile
    var externalAppBlockingEnabled: Boolean = true

    private val allowOnceUrls = mutableSetOf<String>()
    private val siteTempAllowUntilMs = mutableMapOf<String, Long>()
    private val redirectChainTimestamps = ArrayDeque<Long>()

    fun grantAllowOnce(url: String) {
        synchronized(allowOnceUrls) {
            allowOnceUrls.add(url)
        }
    }

    fun consumeAllowOnce(url: String): Boolean {
        synchronized(allowOnceUrls) {
            return allowOnceUrls.remove(url)
        }
    }

    fun grantSiteTempAllow(hostOrUrl: String, durationMs: Long = 60_000L, nowMs: Long = System.currentTimeMillis()) {
        val key = AdBlockEngine.normalizeSiteKey(hostOrUrl)
        if (key.isEmpty()) return
        synchronized(siteTempAllowUntilMs) {
            siteTempAllowUntilMs[key] = nowMs + durationMs.coerceAtLeast(1_000L)
        }
    }

    fun isSiteTempAllowed(hostOrUrl: String?, nowMs: Long = System.currentTimeMillis()): Boolean {
        val key = AdBlockEngine.normalizeSiteKey(hostOrUrl)
        if (key.isEmpty()) return false
        synchronized(siteTempAllowUntilMs) {
            val until = siteTempAllowUntilMs[key] ?: return false
            if (nowMs <= until) return true
            siteTempAllowUntilMs.remove(key)
            return false
        }
    }

    fun clearAllowOnce() {
        synchronized(allowOnceUrls) {
            allowOnceUrls.clear()
        }
        synchronized(siteTempAllowUntilMs) {
            siteTempAllowUntilMs.clear()
        }
    }

    fun evaluateNewWindow(
        targetUrl: String?,
        isUserGesture: Boolean = false,
        currentPageUrl: String? = null,
        isSiteEnabled: Boolean = true,
        lastUserTouchElapsedMs: Long = 0L,
        nowElapsedMs: Long = 0L,
        nowWallMs: Long = System.currentTimeMillis(),
    ): NavigationDecision {
        val url = targetUrl.orEmpty()
        if (!enabled || !isSiteEnabled) return NavigationDecision.Allow
        if (url.isNotEmpty() && consumeAllowOnce(url)) return NavigationDecision.Allow
        if (isSiteTempAllowed(currentPageUrl, nowWallMs)) return NavigationDecision.Allow

        val host = UrlUtils.displayHostOrUrl(url)
        val hasRecentTouch = lastUserTouchElapsedMs > 0L && nowElapsedMs > 0L &&
            (nowElapsedMs - lastUserTouchElapsedMs) in 0L..touchWindowMs
        val userInitiated = isUserGesture || hasRecentTouch
        val sameSite = !currentPageUrl.isNullOrBlank() &&
            UrlUtils.isHttpOrHttps(url) &&
            UrlUtils.isSameSite(currentPageUrl, url)

        return when (protectionMode) {
            AdBlockProtectionMode.MAXIMUM -> NavigationDecision.Block(
                reason = BlockReason.NEW_WINDOW,
                targetUrl = url,
                host = host,
            )

            AdBlockProtectionMode.AGGRESSIVE -> {
                if (userInitiated && sameSite) {
                    NavigationDecision.Allow
                } else {
                    NavigationDecision.Block(
                        reason = BlockReason.NEW_WINDOW,
                        targetUrl = url,
                        host = host,
                    )
                }
            }

            AdBlockProtectionMode.BALANCED -> {
                if (userInitiated && (sameSite || url.isBlank())) {
                    NavigationDecision.Allow
                } else if (userInitiated && !sameSite && !isKnownSuspiciousHost(host)) {
                    NavigationDecision.Allow
                } else {
                    NavigationDecision.Block(
                        reason = BlockReason.NEW_WINDOW,
                        targetUrl = url,
                        host = host,
                    )
                }
            }
        }
    }

    fun evaluateMainFrameNavigation(
        currentPageUrl: String?,
        targetUrl: String,
        hasUserGesture: Boolean,
        lastUserTouchElapsedMs: Long,
        nowElapsedMs: Long,
        isExplicitAppNavigation: Boolean,
        isSiteEnabled: Boolean = true,
        nowWallMs: Long = System.currentTimeMillis(),
    ): NavigationDecision {
        if (UrlUtils.isHomeUrl(targetUrl)) return NavigationDecision.Allow
        if (consumeAllowOnce(targetUrl)) return NavigationDecision.Allow
        if (!enabled || !isSiteEnabled) return NavigationDecision.Allow
        if (isSiteTempAllowed(currentPageUrl, nowWallMs)) return NavigationDecision.Allow

        val hasRecentTouch = lastUserTouchElapsedMs > 0L &&
            (nowElapsedMs - lastUserTouchElapsedMs) in 0L..touchWindowMs
        val userInitiated = hasUserGesture || hasRecentTouch || isExplicitAppNavigation

        if (!UrlUtils.isHttpOrHttps(targetUrl)) {
            if (!externalAppBlockingEnabled) return NavigationDecision.Allow
            val blockExternal = when (protectionMode) {
                AdBlockProtectionMode.MAXIMUM -> !isExplicitAppNavigation
                AdBlockProtectionMode.AGGRESSIVE,
                AdBlockProtectionMode.BALANCED,
                -> !userInitiated
            }
            if (blockExternal) {
                return NavigationDecision.Block(
                    reason = BlockReason.EXTERNAL_SCHEME_REDIRECT,
                    targetUrl = targetUrl,
                    host = targetUrl.substringBefore(':'),
                )
            }
            return NavigationDecision.Allow
        }

        if (!redirectBlockingEnabled) return NavigationDecision.Allow

        val isCrossDomain = UrlUtils.isHttpOrHttps(currentPageUrl) &&
            !UrlUtils.isSameSite(currentPageUrl, targetUrl)

        if (isCrossDomain) {
            val rapidChainDetected = trackRedirectHop(nowElapsedMs, isExplicitAppNavigation)
            val shouldBlock = when (protectionMode) {
                AdBlockProtectionMode.MAXIMUM -> !isExplicitAppNavigation && (!hasUserGesture || rapidChainDetected)
                AdBlockProtectionMode.AGGRESSIVE -> !userInitiated || rapidChainDetected
                AdBlockProtectionMode.BALANCED -> !userInitiated && isKnownSuspiciousHost(UrlUtils.extractHost(targetUrl))
            }
            if (shouldBlock) {
                return NavigationDecision.Block(
                    reason = BlockReason.CROSS_DOMAIN_REDIRECT,
                    targetUrl = targetUrl,
                    host = UrlUtils.displayHostOrUrl(targetUrl),
                )
            }
        } else if (isExplicitAppNavigation) {
            synchronized(redirectChainTimestamps) {
                redirectChainTimestamps.clear()
            }
        }

        return NavigationDecision.Allow
    }

    private fun trackRedirectHop(nowElapsedMs: Long, isExplicitAppNavigation: Boolean): Boolean {
        if (nowElapsedMs <= 0L) return false
        synchronized(redirectChainTimestamps) {
            if (isExplicitAppNavigation) {
                redirectChainTimestamps.clear()
                return false
            }
            while (redirectChainTimestamps.isNotEmpty() && nowElapsedMs - redirectChainTimestamps.first() > 3_000L) {
                redirectChainTimestamps.removeFirst()
            }
            redirectChainTimestamps.addLast(nowElapsedMs)
            return redirectChainTimestamps.size >= 3
        }
    }

    companion object {
        private val suspiciousTokens = listOf(
            "doubleclick", "popads", "popcash", "propeller", "adsterra",
            "exoclick", "clickadu", "juicyads", "trafficjunky", "hilltopads",
        )

        fun isKnownSuspiciousHost(host: String): Boolean {
            val lower = host.lowercase(Locale.ROOT)
            return suspiciousTokens.any { lower.contains(it) }
        }
    }
}
