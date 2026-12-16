package com.example

import com.example.browser.AdBlockEngine
import com.example.browser.BlockReason
import com.example.browser.NavigationDecision
import com.example.browser.PopupRedirectGuard
import com.example.browser.SearchEngine
import com.example.browser.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserCoreUnitTest {

    @Test
    fun `resolveInputToUrl handles domains, schemes, and search queries`() {
        assertEquals(
            "https://example.com/path",
            UrlUtils.resolveInputToUrl("example.com/path", SearchEngine.GOOGLE),
        )
        assertEquals(
            "http://localhost:8080/test",
            UrlUtils.resolveInputToUrl("localhost:8080/test", SearchEngine.GOOGLE),
        )
        assertEquals(
            "http://192.168.1.1",
            UrlUtils.resolveInputToUrl("192.168.1.1", SearchEngine.GOOGLE),
        )
        assertEquals(
            "https://www.google.com/search?q=manga+reader",
            UrlUtils.resolveInputToUrl("manga reader", SearchEngine.GOOGLE),
        )
        assertEquals(
            "https://duckduckgo.com/?q=kotlin",
            UrlUtils.resolveInputToUrl("kotlin", SearchEngine.DUCKDUCKGO),
        )
    }

    @Test
    fun `isSameSite matches subdomains and multi-level ccTLDs correctly`() {
        assertTrue(UrlUtils.isSameSite("https://example.com", "https://sub.example.com/page"))
        assertTrue(UrlUtils.isSameSite("https://www.google.co.th", "https://accounts.google.co.th"))
        assertFalse(UrlUtils.isSameSite("https://example.com", "https://spam-ads.net"))
        assertFalse(UrlUtils.isSameSite("https://a.co.th", "https://b.co.th"))
    }

    @Test
    fun `adBlockEngine blocks subdomains and respects per-site toggle`() {
        val engine = AdBlockEngine.fromLines(
            sequenceOf(
                "# comment",
                "doubleclick.net",
                "0.0.0.0 popads.net",
            ),
        )
        assertTrue(
            engine.shouldBlockRequest(
                pageUrl = "https://news.example.com/post",
                requestUrl = "https://stats.g.doubleclick.net/r/collect",
                isForMainFrame = false,
            ),
        )
        assertFalse(
            engine.shouldBlockRequest(
                pageUrl = "https://news.example.com/post",
                requestUrl = "https://doubleclick.net/",
                isForMainFrame = true,
            ),
        )

        engine.setSiteOverride("news.example.com", enabled = false)
        assertFalse(
            engine.shouldBlockRequest(
                pageUrl = "https://news.example.com/post",
                requestUrl = "https://stats.g.doubleclick.net/r/collect",
                isForMainFrame = false,
            ),
        )
        assertTrue(
            engine.shouldBlockRequest(
                pageUrl = "https://other.example.com/post",
                requestUrl = "https://c1.popads.net/pop.js",
                isForMainFrame = false,
            ),
        )
    }

    @Test
    fun `popupRedirectGuard blocks new windows and unprompted cross-domain redirects with allow once`() {
        val guard = PopupRedirectGuard(touchWindowMs = 1500L)

        val popupDecision = guard.evaluateNewWindow("https://ad-popup.example/offer")
        assertTrue(popupDecision is NavigationDecision.Block)
        assertEquals(BlockReason.NEW_WINDOW, (popupDecision as NavigationDecision.Block).reason)

        // Cross-domain redirect without user tap or gesture is blocked
        val redirectBlocked = guard.evaluateMainFrameNavigation(
            currentPageUrl = "https://reader.example.com/chapter/1",
            targetUrl = "https://evil-redirect.net/landing",
            hasUserGesture = false,
            lastUserTouchElapsedMs = 0L,
            nowElapsedMs = 5000L,
            isExplicitAppNavigation = false,
        )
        assertTrue(redirectBlocked is NavigationDecision.Block)
        assertEquals(
            BlockReason.CROSS_DOMAIN_REDIRECT,
            (redirectBlocked as NavigationDecision.Block).reason,
        )

        // Allow once lets the exact target load once, then blocks again if triggered unprompted later
        guard.grantAllowOnce("https://evil-redirect.net/landing")
        assertEquals(
            NavigationDecision.Allow,
            guard.evaluateMainFrameNavigation(
                currentPageUrl = "https://reader.example.com/chapter/1",
                targetUrl = "https://evil-redirect.net/landing",
                hasUserGesture = false,
                lastUserTouchElapsedMs = 0L,
                nowElapsedMs = 5100L,
                isExplicitAppNavigation = false,
            ),
        )
        assertTrue(
            guard.evaluateMainFrameNavigation(
                currentPageUrl = "https://reader.example.com/chapter/1",
                targetUrl = "https://evil-redirect.net/landing",
                hasUserGesture = false,
                lastUserTouchElapsedMs = 0L,
                nowElapsedMs = 8000L,
                isExplicitAppNavigation = false,
            ) is NavigationDecision.Block,
        )

        // Recent user tap allows cross-domain navigation
        assertEquals(
            NavigationDecision.Allow,
            guard.evaluateMainFrameNavigation(
                currentPageUrl = "https://reader.example.com/chapter/1",
                targetUrl = "https://external.example.org/info",
                hasUserGesture = false,
                lastUserTouchElapsedMs = 9500L,
                nowElapsedMs = 10000L,
                isExplicitAppNavigation = false,
            ),
        )
    }
}
