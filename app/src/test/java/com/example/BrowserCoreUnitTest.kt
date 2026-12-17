package com.example

import com.example.browser.AdBlockEngine
import com.example.browser.BlockReason
import com.example.browser.NavigationDecision
import com.example.browser.PopupRedirectGuard
import com.example.browser.SearchEngine
import com.example.browser.UrlUtils
import com.example.browser.WebLongPressMenuSpec
import com.example.browser.WebLongPressTarget
import com.example.data.db.CustomBlockRuleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun `custom block rules apply strictly to target site and support exact image or host rules`() {
        val engine = AdBlockEngine.fromLines(emptySequence())
        engine.updateCustomBlockRules(
            listOf(
                CustomBlockRuleEntity(
                    id = 1L,
                    siteHost = "manga-site.com",
                    pattern = "https://cdn.other.net/banner.jpg",
                    isHostRule = false,
                ),
                CustomBlockRuleEntity(
                    id = 2L,
                    siteHost = "manga-site.com",
                    pattern = "ads-cdn.example.net",
                    isHostRule = true,
                ),
            ),
        )

        // Exact image blocked only on manga-site.com
        assertTrue(
            engine.isBlockedByCustomRule(
                pageUrl = "https://www.manga-site.com/chapter/1",
                requestUrl = "https://cdn.other.net/banner.jpg",
            ),
        )
        assertFalse(
            engine.isBlockedByCustomRule(
                pageUrl = "https://www.manga-site.com/chapter/1",
                requestUrl = "https://cdn.other.net/page_001.jpg",
            ),
        )
        assertFalse(
            engine.isBlockedByCustomRule(
                pageUrl = "https://another-site.org/read",
                requestUrl = "https://cdn.other.net/banner.jpg",
            ),
        )

        // Host rule blocks subdomains on manga-site.com only
        assertTrue(
            engine.isBlockedByCustomRule(
                pageUrl = "https://manga-site.com/home",
                requestUrl = "https://img2.ads-cdn.example.net/promo.png",
            ),
        )
        assertFalse(
            engine.isBlockedByCustomRule(
                pageUrl = "https://other-site.com/home",
                requestUrl = "https://img2.ads-cdn.example.net/promo.png",
            ),
        )

        // Turning off adblock for manga-site.com disables custom rules there too
        engine.setSiteOverride("manga-site.com", enabled = false)
        assertFalse(
            engine.isBlockedByCustomRule(
                pageUrl = "https://manga-site.com/home",
                requestUrl = "https://img2.ads-cdn.example.net/promo.png",
            ),
        )
    }

    @Test
    fun `WebLongPressMenuSpec builds accurate options for link, image, image link, data, blob, and javascript`() {
        val imageAndLink = WebLongPressMenuSpec.buildMenuModel(
            WebLongPressTarget(
                pageUrl = "https://manga.example/list",
                linkUrl = "https://manga.example/ch/1",
                imageUrl = "https://cdn.example/thumb.jpg",
            ),
        )
        assertTrue(imageAndLink.showSectionHeadings)
        assertNotNull(imageAndLink.linkOptions)
        assertNotNull(imageAndLink.imageOptions)
        assertTrue(imageAndLink.linkOptions!!.canOpenInNewTab)
        assertTrue(imageAndLink.linkOptions!!.canOpenInBackgroundTab)
        assertTrue(imageAndLink.imageOptions!!.canDownloadImage)
        assertTrue(imageAndLink.imageOptions!!.canBlockEntireHost)
        assertEquals("cdn.example", imageAndLink.imageOptions!!.imageHost)

        val jsLink = WebLongPressMenuSpec.buildMenuModel(
            WebLongPressTarget(
                pageUrl = "https://manga.example/list",
                linkUrl = "javascript:openNext()",
            ),
        )
        assertFalse(jsLink.showSectionHeadings)
        assertNull(jsLink.imageOptions)
        assertFalse(jsLink.linkOptions!!.canOpenInNewTab)
        assertFalse(jsLink.linkOptions!!.canOpenInBackgroundTab)
        assertFalse(jsLink.linkOptions!!.canBookmark)
        assertTrue(jsLink.linkOptions!!.canCopyLink)

        val blobImg = WebLongPressMenuSpec.buildMenuModel(
            WebLongPressTarget(
                pageUrl = "https://manga.example/view",
                imageUrl = "blob:https://manga.example/abc-123",
            ),
        )
        assertFalse(blobImg.imageOptions!!.canOpenImageInNewTab)
        assertFalse(blobImg.imageOptions!!.canDownloadImage)
        assertFalse(blobImg.imageOptions!!.canBlockEntireHost)
        assertTrue(blobImg.imageOptions!!.canBlockImage)
        assertTrue(blobImg.imageOptions!!.canCaptureManga)
        assertNotNull(blobImg.imageOptions!!.limitationNote)

        val dataImg = WebLongPressMenuSpec.buildMenuModel(
            WebLongPressTarget(
                pageUrl = "https://manga.example/view",
                imageUrl = "data:image/png;base64,iVBORw0KGgo=",
            ),
        )
        assertFalse(dataImg.imageOptions!!.canOpenImageInNewTab)
        assertTrue(dataImg.imageOptions!!.canDownloadImage)
        assertFalse(dataImg.imageOptions!!.canBlockEntireHost)
        assertTrue(dataImg.imageOptions!!.canBlockImage)
        assertNotNull(dataImg.imageOptions!!.limitationNote)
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
