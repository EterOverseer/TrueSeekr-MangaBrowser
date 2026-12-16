package com.example.browser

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

sealed interface NavigationDecision {
    data object Allow : NavigationDecision
    data class Block(val reason: BlockReason, val targetUrl: String, val host: String) : NavigationDecision
}

class PopupRedirectGuard(
    private val touchWindowMs: Long = 1800L,
) {
    @Volatile
    var enabled: Boolean = true

    private val allowOnceUrls = mutableSetOf<String>()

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

    fun clearAllowOnce() {
        synchronized(allowOnceUrls) {
            allowOnceUrls.clear()
        }
    }

    fun evaluateNewWindow(targetUrl: String?): NavigationDecision {
        if (!enabled) return NavigationDecision.Allow
        val url = targetUrl.orEmpty()
        val host = UrlUtils.displayHostOrUrl(url)
        return NavigationDecision.Block(
            reason = BlockReason.NEW_WINDOW,
            targetUrl = url,
            host = host,
        )
    }

    fun evaluateMainFrameNavigation(
        currentPageUrl: String?,
        targetUrl: String,
        hasUserGesture: Boolean,
        lastUserTouchElapsedMs: Long,
        nowElapsedMs: Long,
        isExplicitAppNavigation: Boolean,
    ): NavigationDecision {
        if (UrlUtils.isHomeUrl(targetUrl)) return NavigationDecision.Allow
        if (consumeAllowOnce(targetUrl)) return NavigationDecision.Allow
        if (!enabled) return NavigationDecision.Allow

        val hasRecentTouch = lastUserTouchElapsedMs > 0L &&
            (nowElapsedMs - lastUserTouchElapsedMs) in 0L..touchWindowMs
        val userInitiated = hasUserGesture || hasRecentTouch || isExplicitAppNavigation

        if (!UrlUtils.isHttpOrHttps(targetUrl)) {
            if (!userInitiated) {
                return NavigationDecision.Block(
                    reason = BlockReason.EXTERNAL_SCHEME_REDIRECT,
                    targetUrl = targetUrl,
                    host = targetUrl.substringBefore(':'),
                )
            }
            return NavigationDecision.Allow
        }

        if (UrlUtils.isHttpOrHttps(currentPageUrl) &&
            !UrlUtils.isSameSite(currentPageUrl, targetUrl) &&
            !userInitiated
        ) {
            return NavigationDecision.Block(
                reason = BlockReason.CROSS_DOMAIN_REDIRECT,
                targetUrl = targetUrl,
                host = UrlUtils.displayHostOrUrl(targetUrl),
            )
        }

        return NavigationDecision.Allow
    }
}
