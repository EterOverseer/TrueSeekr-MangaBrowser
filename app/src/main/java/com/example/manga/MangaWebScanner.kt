package com.example.manga

import android.webkit.WebView
import com.example.browser.AdBlockEngine
import com.example.browser.UrlUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import kotlin.coroutines.resume

data class DomScanDiagnostics(
    val largeCanvasCount: Int = 0,
    val tileCanvasCount: Int = 0,
    val blobUrlCount: Int = 0,
    val scrambledTileHint: Boolean = false,
) {
    val hasUncapturableSignals: Boolean
        get() = largeCanvasCount > 0 || tileCanvasCount >= 4 || blobUrlCount > 0 || scrambledTileHint
}

data class DomImageCandidate(
    val url: String,
    val domWidth: Int?,
    val domHeight: Int?,
)

data class WebScanRawResult(
    val candidates: List<DomImageCandidate>,
    val diagnostics: DomScanDiagnostics,
)

object InterceptedImageRegistry {
    private val perTabRequests = ConcurrentHashMap<Long, ConcurrentLinkedDeque<String>>()
    private val serviceWorkerRequests = ConcurrentLinkedDeque<ServiceWorkerEntry>()

    @Volatile
    private var swInitialized = false

    private val NON_IMAGE_EXTENSIONS = setOf(
        "js", "mjs", "cjs", "css", "scss", "woff", "woff2", "ttf", "otf", "eot",
        "json", "xml", "html", "htm", "php", "asp", "aspx", "jsp",
        "svg", "ico", "mp4", "webm", "m3u8", "ts", "mp3", "ogg", "wav", "txt", "map",
    )

    private val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "avif", "bmp",
    )

    private data class ServiceWorkerEntry(
        val url: String,
        val referer: String,
        val timestampMs: Long,
    )

    fun ensureServiceWorkerHook(
        adFilterController: com.example.browser.AdFilterController,
        adBlockEngine: AdBlockEngine,
    ) {
        if (swInitialized) return
        synchronized(this) {
            if (swInitialized) return
            try {
                val controller = android.webkit.ServiceWorkerController.getInstance()
                controller.setServiceWorkerClient(
                    object : android.webkit.ServiceWorkerClient() {
                        override fun shouldInterceptRequest(
                            request: android.webkit.WebResourceRequest?,
                        ): android.webkit.WebResourceResponse? {
                            val req = request ?: return null
                            val url = req.url?.toString() ?: return null
                            val referer = req.requestHeaders["Referer"].orEmpty()
                            if (!req.isForMainFrame &&
                                adFilterController.isRequestBlockedForScan(
                                    requestUrl = url,
                                    pageUrl = referer,
                                    fallbackEngine = adBlockEngine,
                                )
                            ) {
                                return android.webkit.WebResourceResponse(
                                    "text/plain",
                                    "utf-8",
                                    java.io.ByteArrayInputStream(ByteArray(0)),
                                )
                            }
                            if (isPotentialImageRequest(url, req.requestHeaders)) {
                                recordServiceWorkerRequest(url, referer)
                            }
                            return null
                        }
                    },
                )
                swInitialized = true
            } catch (_: Throwable) {
                // ServiceWorkerController may not exist in Robolectric/older WebView providers
            }
        }
    }

    fun clearTab(tabId: Long) {
        perTabRequests.remove(tabId)
    }

    fun recordTabRequest(
        tabId: Long,
        url: String,
        headers: Map<String, String>?,
    ) {
        if (!UrlUtils.isHttpOrHttps(url)) return
        if (!isPotentialImageRequest(url, headers)) return
        val deque = perTabRequests.getOrPut(tabId) { ConcurrentLinkedDeque() }
        if (deque.contains(url)) return
        deque.addLast(url)
        while (deque.size > 400) {
            deque.pollFirst()
        }
    }

    private fun recordServiceWorkerRequest(url: String, referer: String) {
        if (!UrlUtils.isHttpOrHttps(url)) return
        serviceWorkerRequests.addLast(
            ServiceWorkerEntry(
                url = url,
                referer = referer,
                timestampMs = System.currentTimeMillis(),
            ),
        )
        while (serviceWorkerRequests.size > 300) {
            serviceWorkerRequests.pollFirst()
        }
    }

    fun getCapturedUrls(tabId: Long, pageUrl: String, sinceTimestampMs: Long): List<String> {
        val result = LinkedHashSet<String>()
        perTabRequests[tabId]?.forEach { result.add(it) }
        val pageHost = UrlUtils.extractHost(pageUrl)
        serviceWorkerRequests.forEach { entry ->
            val refererHost = UrlUtils.extractHost(entry.referer)
            val matchesReferer = entry.referer == pageUrl ||
                (pageHost.isNotEmpty() && refererHost == pageHost)
            val isRecent = entry.timestampMs >= sinceTimestampMs - 15_000L
            if (matchesReferer || isRecent) {
                result.add(entry.url)
            }
        }
        return result.toList()
    }

    private fun isPotentialImageRequest(url: String, headers: Map<String, String>?): Boolean {
        val accept = headers?.entries
            ?.firstOrNull { it.key.equals("Accept", ignoreCase = true) }
            ?.value
            ?.lowercase(Locale.ROOT)
            .orEmpty()

        val path = url.substringBefore('?').substringBefore('#')
        val lastSeg = path.substringAfterLast('/', "")
        val ext = if ('.' in lastSeg) lastSeg.substringAfterLast('.', "").lowercase(Locale.ROOT) else ""

        if (ext in NON_IMAGE_EXTENSIONS) return false
        if (ext in IMAGE_EXTENSIONS) return true
        if ("image/" in accept) return true
        // Keep extensionless or dynamic endpoints (e.g. /img?id=1) when Accept isn't explicitly text/script
        if (ext.isEmpty() && !accept.contains("text/html") && !accept.contains("text/css") && !accept.contains("javascript")) {
            return true
        }
        return false
    }
}

object MangaWebScanner {

    private val DOM_SCAN_JS = """
        (function() {
            var seen = Object.create(null);
            var candidates = [];
            function resolveUrl(raw) {
                if (!raw) return "";
                var s = String(raw).trim();
                if (!s || s.indexOf("data:image/svg") === 0 || s === "about:blank") return "";
                try {
                    return new URL(s, document.baseURI).href;
                } catch (e) {
                    return s;
                }
            }
            function addCandidate(raw, w, h) {
                var u = resolveUrl(raw);
                if (!u) return;
                if (u.indexOf("blob:") === 0) {
                    blobCount++;
                    return;
                }
                if (u.indexOf("http://") !== 0 && u.indexOf("https://") !== 0) return;
                if (seen[u]) return;
                seen[u] = true;
                candidates.push({ url: u, w: w || 0, h: h || 0 });
            }
            function pickFromSrcset(srcset, w, h) {
                if (!srcset) return;
                var parts = String(srcset).split(",");
                var bestUrl = "";
                var bestScore = -1;
                for (var i = 0; i < parts.length; i++) {
                    var seg = parts[i].trim();
                    if (!seg) continue;
                    var tokens = seg.split(/\s+/);
                    var u = tokens[0];
                    var score = 1;
                    if (tokens.length > 1) {
                        var desc = tokens[1];
                        if (desc.endsWith("w")) score = parseInt(desc, 10) || 1;
                        else if (desc.endsWith("x")) score = Math.round((parseFloat(desc) || 1) * 1000);
                    }
                    if (score >= bestScore) {
                        bestScore = score;
                        bestUrl = u;
                    }
                }
                if (bestUrl) addCandidate(bestUrl, w, h);
                for (var j = 0; j < parts.length; j++) {
                    var t = parts[j].trim().split(/\s+/)[0];
                    if (t && t !== bestUrl) addCandidate(t, w, h);
                }
            }

            var blobCount = 0;
            var lazyAttrs = [
                "data-src", "data-original", "data-lazy-src", "data-lazy",
                "data-url", "data-echo", "data-img", "data-full-src",
                "data-hi-res-src", "data-cfsrc", "data-pagespeed-lazy-src"
            ];

            var imgs = document.querySelectorAll("img");
            for (var i = 0; i < imgs.length; i++) {
                var img = imgs[i];
                var w = img.naturalWidth || img.clientWidth || 0;
                var h = img.naturalHeight || img.clientHeight || 0;
                if (img.currentSrc) addCandidate(img.currentSrc, w, h);
                if (img.src) addCandidate(img.src, w, h);
                if (img.srcset) pickFromSrcset(img.srcset, w, h);
                var dataSrcset = img.getAttribute("data-srcset");
                if (dataSrcset) pickFromSrcset(dataSrcset, w, h);
                for (var a = 0; a < lazyAttrs.length; a++) {
                    var v = img.getAttribute(lazyAttrs[a]);
                    if (v) addCandidate(v, w, h);
                }
            }

            var sources = document.querySelectorAll("picture source, source");
            for (var s = 0; s < sources.length; s++) {
                var srcEl = sources[s];
                var sw = 0, sh = 0;
                if (srcEl.parentElement && srcEl.parentElement.tagName === "PICTURE") {
                    var pImg = srcEl.parentElement.querySelector("img");
                    if (pImg) { sw = pImg.naturalWidth || 0; sh = pImg.naturalHeight || 0; }
                }
                if (srcEl.srcset) pickFromSrcset(srcEl.srcset, sw, sh);
                if (srcEl.src) addCandidate(srcEl.src, sw, sh);
                var ds = srcEl.getAttribute("data-srcset");
                if (ds) pickFromSrcset(ds, sw, sh);
                var d = srcEl.getAttribute("data-src");
                if (d) addCandidate(d, sw, sh);
            }

            var allEls = document.querySelectorAll("*");
            var limit = Math.min(allEls.length, 2500);
            var urlRegex = /url\((['"]?)(.*?)\1\)/g;
            for (var k = 0; k < limit; k++) {
                var el = allEls[k];
                var bg = "";
                try { bg = window.getComputedStyle(el).backgroundImage || ""; } catch (e) {}
                if (!bg || bg === "none" || bg.indexOf("url(") === -1) continue;
                var m;
                urlRegex.lastIndex = 0;
                while ((m = urlRegex.exec(bg)) !== null) {
                    var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
                    var ew = rect ? Math.round(rect.width) : 0;
                    var eh = rect ? Math.round(rect.height) : 0;
                    addCandidate(m[2], ew, eh);
                }
            }

            var canvases = document.querySelectorAll("canvas");
            var largeCanvas = 0;
            var tileCanvas = 0;
            for (var c = 0; c < canvases.length; c++) {
                var cv = canvases[c];
                var cw = cv.width || cv.clientWidth || 0;
                var ch = cv.height || cv.clientHeight || 0;
                if (cw >= 200 && ch >= 200) largeCanvas++;
                else if (cw >= 20 && ch >= 20) tileCanvas++;
            }

            var scrambledHint = (tileCanvas >= 4) ||
                document.querySelectorAll("[data-scramble], .scrambled-page, .page-tile").length >= 3;

            return JSON.stringify({
                candidates: candidates,
                largeCanvasCount: largeCanvas,
                tileCanvasCount: tileCanvas,
                blobUrlCount: blobCount,
                scrambledTileHint: scrambledHint
            });
        })();
    """.trimIndent()

    suspend fun scanCurrentDom(
        webView: WebView,
        tabId: Long,
        pageUrl: String,
        sinceTimestampMs: Long,
    ): WebScanRawResult = withContext(Dispatchers.Main) {
        val jsonText = evaluateJsString(webView, DOM_SCAN_JS)
        parseDomResultAndMergeIntercepts(jsonText, tabId, pageUrl, sinceTimestampMs)
    }

    suspend fun scanWholePageWithScroll(
        webView: WebView,
        tabId: Long,
        pageUrl: String,
        sinceTimestampMs: Long,
        shouldStop: () -> Boolean,
        onStepProgress: (step: Int, currentScrollY: Int, maxScrollY: Int) -> Unit,
    ): WebScanRawResult = withContext(Dispatchers.Main) {
        val metrics = readScrollMetrics(webView)
        val initialY = metrics.scrollY
        var currentY = 0
        var maxScroll = maxOf(0, metrics.scrollHeight - metrics.viewportHeight)
        val stepPx = maxOf(320, (metrics.viewportHeight * 0.78).toInt())

        try {
            evaluateJsString(webView, "window.scrollTo(0, 0); 'ok';")
            delay(250L)

            var step = 0
            while (!shouldStop() && step < 180) {
                step++
                val latest = readScrollMetrics(webView)
                maxScroll = maxOf(0, latest.scrollHeight - latest.viewportHeight)
                onStepProgress(step, currentY, maxScroll)

                if (currentY >= maxScroll && step > 1) {
                    break
                }

                currentY = minOf(maxScroll, currentY + stepPx)
                evaluateJsString(webView, "window.scrollTo(0, $currentY); 'ok';")
                delay(420L)

                // If scrollHeight grew due to dynamic loading, keep going until stable at bottom
                val after = readScrollMetrics(webView)
                val updatedMax = maxOf(0, after.scrollHeight - after.viewportHeight)
                if (currentY >= updatedMax) {
                    delay(350L)
                    val finalCheck = readScrollMetrics(webView)
                    val finalMax = maxOf(0, finalCheck.scrollHeight - finalCheck.viewportHeight)
                    if (currentY >= finalMax) break
                }
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            // Always restore user's original scroll position
            evaluateJsString(webView, "window.scrollTo(0, $initialY); 'ok';")
        }

        val jsonText = evaluateJsString(webView, DOM_SCAN_JS)
        parseDomResultAndMergeIntercepts(jsonText, tabId, pageUrl, sinceTimestampMs)
    }

    private fun parseDomResultAndMergeIntercepts(
        rawJsonString: String,
        tabId: Long,
        pageUrl: String,
        sinceTimestampMs: Long,
    ): WebScanRawResult {
        val seenUrls = LinkedHashSet<String>()
        val list = mutableListOf<DomImageCandidate>()
        var diagnostics = DomScanDiagnostics()

        if (rawJsonString.isNotBlank() && rawJsonString != "null") {
            try {
                val obj = JSONObject(rawJsonString)
                val arr = obj.optJSONArray("candidates")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val url = item.optString("url").trim()
                        if (url.isNotEmpty() && seenUrls.add(url)) {
                            val w = item.optInt("w", 0).takeIf { it > 0 }
                            val h = item.optInt("h", 0).takeIf { it > 0 }
                            list.add(DomImageCandidate(url = url, domWidth = w, domHeight = h))
                        }
                    }
                }
                diagnostics = DomScanDiagnostics(
                    largeCanvasCount = obj.optInt("largeCanvasCount", 0),
                    tileCanvasCount = obj.optInt("tileCanvasCount", 0),
                    blobUrlCount = obj.optInt("blobUrlCount", 0),
                    scrambledTileHint = obj.optBoolean("scrambledTileHint", false),
                )
            } catch (_: Exception) {
                // Ignore malformed JSON gracefully
            }
        }

        // Merge requests intercepted via shouldInterceptRequest & ServiceWorkerClient
        InterceptedImageRegistry.getCapturedUrls(tabId, pageUrl, sinceTimestampMs).forEach { url ->
            if (seenUrls.add(url)) {
                list.add(DomImageCandidate(url = url, domWidth = null, domHeight = null))
            }
        }

        return WebScanRawResult(candidates = list, diagnostics = diagnostics)
    }

    private data class ScrollMetrics(
        val scrollY: Int,
        val viewportHeight: Int,
        val scrollHeight: Int,
    )

    private suspend fun readScrollMetrics(webView: WebView): ScrollMetrics {
        val raw = evaluateJsString(
            webView,
            "JSON.stringify({y: Math.round(window.scrollY||0), vh: Math.round(window.innerHeight||800), sh: Math.round(Math.max(document.body?document.body.scrollHeight:0, document.documentElement?document.documentElement.scrollHeight:0))});",
        )
        return try {
            val obj = JSONObject(raw)
            ScrollMetrics(
                scrollY = obj.optInt("y", 0),
                viewportHeight = obj.optInt("vh", 800).coerceAtLeast(200),
                scrollHeight = obj.optInt("sh", 800).coerceAtLeast(200),
            )
        } catch (_: Exception) {
            ScrollMetrics(0, 800, 800)
        }
    }

    private suspend fun evaluateJsString(webView: WebView, script: String): String =
        suspendCancellableCoroutine { cont ->
            webView.evaluateJavascript(script) { value ->
                if (!cont.isActive) return@evaluateJavascript
                val decoded = decodeEvaluateJavascriptResult(value)
                cont.resume(decoded)
            }
        }

    private fun decodeEvaluateJavascriptResult(raw: String?): String {
        if (raw == null || raw == "null") return ""
        return try {
            // evaluateJavascript returns a JSON-encoded string literal
            org.json.JSONTokener(raw).nextValue()?.toString().orEmpty()
        } catch (_: Exception) {
            raw.trim('"')
        }
    }
}
