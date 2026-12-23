package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.manga.InterceptedImageRegistry
import java.util.concurrent.atomic.AtomicInteger

enum class SslErrorKind {
    EXPIRED,
    UNTRUSTED,
    ID_MISMATCH,
    INVALID,
}

data class SslFailureInfo(
    val host: String,
    val url: String,
    val kind: SslErrorKind,
)

data class PageErrorInfo(
    val url: String,
    val description: String,
)

class TabRuntime(
    val tabId: Long,
    initialUrl: String,
) {
    @Volatile
    var currentPageUrl: String = initialUrl

    @Volatile
    var lastUserTouchElapsedMs: Long = 0L

    @Volatile
    var explicitNavigationUntilMs: Long = 0L

    val blockedAdCount = AtomicInteger(0)
    var defaultMobileUserAgent: String = ""

    fun markExplicitNavigation() {
        explicitNavigationUntilMs = SystemClock.uptimeMillis() + 2500L
    }

    fun isExplicitNavigationActive(nowElapsedMs: Long): Boolean =
        explicitNavigationUntilMs > 0L && nowElapsedMs <= explicitNavigationUntilMs

    fun clearInteractionSignals() {
        explicitNavigationUntilMs = 0L
        lastUserTouchElapsedMs = 0L
    }
}

interface WebViewCallbacks {
    fun onNavigationStarted(tabId: Long, url: String, canGoBack: Boolean, canGoForward: Boolean)
    fun onNavigationProgress(tabId: Long, progress: Int)
    fun onNavigationFinished(
        tabId: Long,
        url: String,
        title: String,
        canGoBack: Boolean,
        canGoForward: Boolean,
        savedStateBlob: ByteArray?,
    )
    fun onTitleChanged(tabId: Long, title: String)
    fun onVisitedHistoryUpdated(tabId: Long, url: String, canGoBack: Boolean, canGoForward: Boolean)
    fun onAdBlocked(tabId: Long, totalBlockedOnPage: Int)
    fun onPopupOrRedirectBlocked(tabId: Long, decision: NavigationDecision.Block)
    fun onSslErrorBlocked(tabId: Long, info: SslFailureInfo)
    fun onPageError(tabId: Long, info: PageErrorInfo)
    fun onShowFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: WebChromeClient.FileChooserParams,
    )
    fun onDownloadRequested(
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?,
    )
    fun onWebViewTouched()
    fun onWebLongPress(target: WebLongPressTarget)
    fun onApplyPageCustomHideRules(tabId: Long, webView: WebView, pageUrl: String)
}

object BackgroundPlaybackScripts {
    const val FLAG_NAME = "__tsBgPlaybackKeepAlive"
    private const val PATCH_GUARD = "__tsBgVisibilityPatched"

    /**
     * Keeps Page Visibility API reporting "visible" and suppresses visibilitychange/pagehide/freeze
     * events ONLY while [FLAG_NAME] is true on the active background-playback WebView tab.
     * When [enabled] is false, native browser visibility behavior is preserved unchanged.
     */
    fun buildVisibilityKeepAliveScript(enabled: Boolean): String = """
        (function(){
            try {
                window.$FLAG_NAME = $enabled;
                if (window.$PATCH_GUARD) return;
                window.$PATCH_GUARD = true;
                var hiddenDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden');
                var visDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'visibilityState');
                var wkHiddenDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'webkitHidden');
                var wkVisDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'webkitVisibilityState');
                try {
                    Object.defineProperty(document, 'hidden', {
                        configurable: true,
                        get: function(){
                            if (window.$FLAG_NAME) return false;
                            return hiddenDesc && hiddenDesc.get ? hiddenDesc.get.call(this) : false;
                        }
                    });
                } catch(e) {}
                try {
                    Object.defineProperty(document, 'visibilityState', {
                        configurable: true,
                        get: function(){
                            if (window.$FLAG_NAME) return 'visible';
                            return visDesc && visDesc.get ? visDesc.get.call(this) : 'visible';
                        }
                    });
                } catch(e) {}
                try {
                    Object.defineProperty(document, 'webkitHidden', {
                        configurable: true,
                        get: function(){
                            if (window.$FLAG_NAME) return false;
                            return wkHiddenDesc && wkHiddenDesc.get ? wkHiddenDesc.get.call(this) : false;
                        }
                    });
                } catch(e) {}
                try {
                    Object.defineProperty(document, 'webkitVisibilityState', {
                        configurable: true,
                        get: function(){
                            if (window.$FLAG_NAME) return 'visible';
                            return wkVisDesc && wkVisDesc.get ? wkVisDesc.get.call(this) : 'visible';
                        }
                    });
                } catch(e) {}
                var blockEvent = function(ev){
                    if (window.$FLAG_NAME) {
                        try { ev.stopImmediatePropagation(); } catch(e) {}
                        try { ev.stopPropagation(); } catch(e) {}
                    }
                };
                var events = ['visibilitychange', 'webkitvisibilitychange', 'mozvisibilitychange', 'pagehide', 'freeze'];
                for (var i = 0; i < events.length; i++) {
                    document.addEventListener(events[i], blockEvent, true);
                    window.addEventListener(events[i], blockEvent, true);
                }
            } catch(e) {}
        })();
    """.trimIndent()
}

/**
 * WebView subclass that keeps Chromium's media pipeline running when the Activity window is hidden
 * (Home button or screen off) ONLY while [keepAliveInBackground] is active for this tab.
 */
class BackgroundCapableWebView(context: Context) : WebView(context) {
    @Volatile
    private var keepAliveInBackground: Boolean = false

    @Volatile
    private var lastActualWindowVisibility: Int = View.VISIBLE

    @Volatile
    private var isDestroyedFlag: Boolean = false

    fun isKeepAliveInBackground(): Boolean = keepAliveInBackground

    override fun onWindowVisibilityChanged(visibility: Int) {
        lastActualWindowVisibility = visibility
        if (keepAliveInBackground && visibility != View.VISIBLE) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        } else {
            super.onWindowVisibilityChanged(visibility)
        }
    }

    fun setKeepAliveInBackground(enabled: Boolean) {
        if (isDestroyedFlag) return
        val apply = {
            if (!isDestroyedFlag) {
                val changed = keepAliveInBackground != enabled
                keepAliveInBackground = enabled
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching {
                        if (enabled) {
                            setRendererPriorityPolicy(RENDERER_PRIORITY_IMPORTANT, false)
                        } else {
                            setRendererPriorityPolicy(RENDERER_PRIORITY_BOUND, true)
                        }
                    }.onFailure { err ->
                        Log.w(TAG, "Failed to update renderer priority policy", err)
                    }
                }
                if (enabled) {
                    if (lastActualWindowVisibility != View.VISIBLE) {
                        runCatching { super.onWindowVisibilityChanged(View.VISIBLE) }
                    }
                    runCatching { resumeTimers() }
                } else if (changed && lastActualWindowVisibility != View.VISIBLE) {
                    runCatching { super.onWindowVisibilityChanged(lastActualWindowVisibility) }
                }
                injectVisibilityKeepAliveScript(enabled)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            apply()
        } else {
            post { apply() }
        }
    }

    fun ensureActiveForBackgroundPlay() {
        if (isDestroyedFlag) return
        keepAliveInBackground = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { setRendererPriorityPolicy(RENDERER_PRIORITY_IMPORTANT, false) }
        }
        if (lastActualWindowVisibility != View.VISIBLE) {
            runCatching { super.onWindowVisibilityChanged(View.VISIBLE) }
        }
        runCatching { onResume() }
        runCatching { resumeTimers() }
        injectVisibilityKeepAliveScript(true)
    }

    fun injectVisibilityKeepAliveScript(enabled: Boolean = keepAliveInBackground) {
        if (isDestroyedFlag) return
        runCatching {
            evaluateJavascript(BackgroundPlaybackScripts.buildVisibilityKeepAliveScript(enabled), null)
        }.onFailure { err ->
            Log.w(TAG, "Failed to inject visibility keep-alive script", err)
        }
    }

    override fun destroy() {
        isDestroyedFlag = true
        keepAliveInBackground = false
        super.destroy()
    }

    companion object {
        private const val TAG = "BackgroundWebView"
    }
}

object BrowserWebViewFactory {
    private const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun create(
        context: Context,
        runtime: TabRuntime,
        isDesktopMode: Boolean,
        adBlockEngine: AdBlockEngine,
        adFilterController: AdFilterController,
        popupRedirectGuard: PopupRedirectGuard,
        callbacks: WebViewCallbacks,
        allowBackgroundMediaPlayback: Boolean = false,
    ): WebView {
        val mainHandler = Handler(Looper.getMainLooper())

        val webView = BackgroundCapableWebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(0xFF0D1017.toInt())
        }

        val defaultUa = WebSettings.getDefaultUserAgent(context)
        runtime.defaultMobileUserAgent = defaultUa

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)

        with(webView.settings) {
            javaScriptEnabled = true
            // Only relax the user-gesture gate when the user has enabled Background Playback.
            mediaPlaybackRequiresUserGesture = !allowBackgroundMediaPlayback
            domStorageEnabled = true
            databaseEnabled = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            allowFileAccess = false
            allowContentAccess = true
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
            userAgentString = if (isDesktopMode) DESKTOP_USER_AGENT else defaultUa
        }

        webView.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                runtime.lastUserTouchElapsedMs = SystemClock.uptimeMillis()
                callbacks.onWebViewTouched()
            } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                runtime.lastUserTouchElapsedMs = SystemClock.uptimeMillis()
            }
            false
        }

        webView.setOnLongClickListener { view ->
            val targetView = (view as? WebView) ?: webView
            val hitResult = targetView.hitTestResult
            val hitType = hitResult.type
            val hitExtra = hitResult.extra
            val isSupportedTarget = hitType == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE ||
                hitType == WebView.HitTestResult.IMAGE_TYPE ||
                hitType == WebView.HitTestResult.ANCHOR_TYPE
            if (!isSupportedTarget) {
                // Return false so WebView plain-text selection & copy handles continue working normally
                return@setOnLongClickListener false
            }

            val pageUrl = targetView.url?.takeIf { it.isNotBlank() && it != "about:blank" }
                ?: runtime.currentPageUrl
            var dispatched = false
            val hrefHandler = Handler(Looper.getMainLooper()) { msg ->
                if (dispatched) return@Handler true
                dispatched = true
                val bundle = msg.data
                val nodeUrl = bundle?.getString("url")?.trim()?.takeIf { it.isNotEmpty() }
                val nodeSrc = bundle?.getString("src")?.trim()?.takeIf { it.isNotEmpty() }
                val nodeTitle = bundle?.getString("title")?.trim()?.takeIf { it.isNotEmpty() }

                val (resolvedLink, resolvedImage) = when (hitType) {
                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                        nodeUrl to (nodeSrc ?: hitExtra)
                    }

                    WebView.HitTestResult.IMAGE_TYPE -> {
                        nodeUrl to (nodeSrc ?: hitExtra)
                    }

                    WebView.HitTestResult.SRC_ANCHOR_TYPE,
                    WebView.HitTestResult.ANCHOR_TYPE -> {
                        (nodeUrl ?: hitExtra) to nodeSrc
                    }

                    else -> null to null
                }

                if (!resolvedLink.isNullOrBlank() || !resolvedImage.isNullOrBlank()) {
                    callbacks.onWebLongPress(
                        WebLongPressTarget(
                            pageUrl = pageUrl,
                            linkUrl = resolvedLink,
                            imageUrl = resolvedImage,
                            linkTitle = nodeTitle,
                        ),
                    )
                }
                true
            }

            val focusMsg = Message.obtain(hrefHandler)
            targetView.requestFocusNodeHref(focusMsg)
            true
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            callbacks.onDownloadRequested(url, userAgent, contentDisposition, mimetype)
        }

        adFilterController.setupWebView(webView)
        InterceptedImageRegistry.ensureServiceWorkerHook(adFilterController, adBlockEngine)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                val req = request ?: return null
                val requestUrl = req.url?.toString() ?: return null
                val blockedResponse = adFilterController.shouldBlockRequest(
                    view = view,
                    request = req,
                    pageUrl = runtime.currentPageUrl,
                    fallbackEngine = adBlockEngine,
                )
                if (blockedResponse != null) {
                    val count = runtime.blockedAdCount.incrementAndGet()
                    mainHandler.post { callbacks.onAdBlocked(runtime.tabId, count) }
                    return blockedResponse
                }
                if (!req.isForMainFrame) {
                    InterceptedImageRegistry.recordTabRequest(
                        tabId = runtime.tabId,
                        url = requestUrl,
                        headers = req.requestHeaders,
                    )
                }
                return null
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val req = request ?: return false
                if (!req.isForMainFrame) return false
                val targetUrl = req.url?.toString() ?: return false
                val now = SystemClock.uptimeMillis()

                val decision = popupRedirectGuard.evaluateMainFrameNavigation(
                    currentPageUrl = runtime.currentPageUrl,
                    targetUrl = targetUrl,
                    hasUserGesture = req.hasGesture(),
                    lastUserTouchElapsedMs = runtime.lastUserTouchElapsedMs,
                    nowElapsedMs = now,
                    isExplicitAppNavigation = runtime.isExplicitNavigationActive(now),
                    isSiteEnabled = adBlockEngine.isEnabledForSite(runtime.currentPageUrl),
                )

                if (decision is NavigationDecision.Block) {
                    adFilterController.blockingLog.record(
                        rawUrl = decision.targetUrl,
                        category = decision.reason.name,
                        reason = "Blocked main-frame navigation",
                        mode = popupRedirectGuard.protectionMode,
                    )
                    callbacks.onPopupOrRedirectBlocked(runtime.tabId, decision)
                    return true
                }

                if (!UrlUtils.isHttpOrHttps(targetUrl) && !UrlUtils.isHomeUrl(targetUrl)) {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        // Ignore unresolvable custom schemes safely
                    }
                    return true
                }

                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val resolvedUrl = url.orEmpty()
                if (resolvedUrl.isNotEmpty() && resolvedUrl != runtime.currentPageUrl) {
                    runtime.blockedAdCount.set(0)
                    callbacks.onAdBlocked(runtime.tabId, 0)
                    InterceptedImageRegistry.clearTab(runtime.tabId)
                }
                runtime.currentPageUrl = resolvedUrl
                adFilterController.performScript(view, resolvedUrl, adBlockEngine)
                (view as? BackgroundCapableWebView)?.let { bgView ->
                    if (allowBackgroundMediaPlayback || bgView.isKeepAliveInBackground()) {
                        bgView.injectVisibilityKeepAliveScript(bgView.isKeepAliveInBackground())
                    }
                }
                callbacks.onNavigationStarted(
                    tabId = runtime.tabId,
                    url = resolvedUrl,
                    canGoBack = view?.canGoBack() ?: false,
                    canGoForward = view?.canGoForward() ?: false,
                )
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                val resolvedUrl = url.orEmpty()
                if (resolvedUrl.isNotEmpty()) {
                    runtime.currentPageUrl = resolvedUrl
                }
                callbacks.onVisitedHistoryUpdated(
                    tabId = runtime.tabId,
                    url = resolvedUrl,
                    canGoBack = view?.canGoBack() ?: false,
                    canGoForward = view?.canGoForward() ?: false,
                )
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                runtime.clearInteractionSignals()
                val resolvedUrl = url.orEmpty()
                runtime.currentPageUrl = resolvedUrl
                val title = view?.title?.trim().orEmpty()
                val stateBlob = view?.let { WebViewStateCodec.saveToBytes(it) }
                if (view != null && resolvedUrl.isNotBlank() && resolvedUrl != "about:blank") {
                    (view as? BackgroundCapableWebView)?.let { bgView ->
                        if (allowBackgroundMediaPlayback || bgView.isKeepAliveInBackground()) {
                            bgView.injectVisibilityKeepAliveScript(bgView.isKeepAliveInBackground())
                        }
                    }
                    callbacks.onApplyPageCustomHideRules(runtime.tabId, view, resolvedUrl)
                }
                callbacks.onNavigationFinished(
                    tabId = runtime.tabId,
                    url = resolvedUrl,
                    title = title,
                    canGoBack = view?.canGoBack() ?: false,
                    canGoForward = view?.canGoForward() ?: false,
                    savedStateBlob = stateBlob,
                )
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?,
            ) {
                // Never bypass SSL errors
                handler?.cancel()
                val failedUrl = error?.url ?: view?.url ?: runtime.currentPageUrl
                val host = UrlUtils.displayHostOrUrl(failedUrl)
                val kind = when (error?.primaryError) {
                    SslError.SSL_EXPIRED -> SslErrorKind.EXPIRED
                    SslError.SSL_UNTRUSTED -> SslErrorKind.UNTRUSTED
                    SslError.SSL_IDMISMATCH -> SslErrorKind.ID_MISMATCH
                    else -> SslErrorKind.INVALID
                }
                callbacks.onSslErrorBlocked(
                    tabId = runtime.tabId,
                    info = SslFailureInfo(host = host, url = failedUrl, kind = kind),
                )
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (request?.isForMainFrame != true) return
                val code = error?.errorCode ?: return
                // Ignore user-cancelled / redirect-aborted errors
                if (code == ERROR_UNKNOWN || code == ERROR_FAILED_SSL_HANDSHAKE) return
                val failedUrl = request.url?.toString().orEmpty()
                if (UrlUtils.isHomeUrl(failedUrl)) return
                callbacks.onPageError(
                    tabId = runtime.tabId,
                    info = PageErrorInfo(
                        url = failedUrl,
                        description = error.description?.toString().orEmpty(),
                    ),
                )
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                callbacks.onNavigationProgress(runtime.tabId, newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                val cleanTitle = title?.trim().orEmpty()
                if (cleanTitle.isNotEmpty()) {
                    callbacks.onTitleChanged(runtime.tabId, cleanTitle)
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?,
            ): Boolean {
                if (filePathCallback == null || fileChooserParams == null) return false
                callbacks.onShowFileChooser(filePathCallback, fileChooserParams)
                return true
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                val hitExtra = view?.hitTestResult?.extra
                val nowElapsed = SystemClock.uptimeMillis()
                val isSiteEnabled = adBlockEngine.isEnabledForSite(runtime.currentPageUrl)
                val initialDecision = popupRedirectGuard.evaluateNewWindow(
                    targetUrl = hitExtra,
                    isUserGesture = isUserGesture,
                    currentPageUrl = runtime.currentPageUrl,
                    isSiteEnabled = isSiteEnabled,
                    lastUserTouchElapsedMs = runtime.lastUserTouchElapsedMs,
                    nowElapsedMs = nowElapsed,
                )
                if (initialDecision !is NavigationDecision.Block) {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val targetWebView = WebView(context)
                    targetWebView.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            popupView: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val popupUrl = request?.url?.toString()
                            popupView?.stopLoading()
                            popupView?.destroy()
                            if (!popupUrl.isNullOrBlank()) {
                                runtime.markExplicitNavigation()
                                view?.loadUrl(popupUrl)
                            }
                            return true
                        }
                    }
                    transport.webView = targetWebView
                    resultMsg.sendToTarget()
                    return true
                }

                // If we already know the link URL from hitTestResult, block immediately
                if (!hitExtra.isNullOrBlank() && UrlUtils.isHttpOrHttps(hitExtra)) {
                    adFilterController.blockingLog.record(
                        rawUrl = initialDecision.targetUrl,
                        category = "Popup",
                        reason = "Blocked new window",
                        mode = popupRedirectGuard.protectionMode,
                    )
                    callbacks.onPopupOrRedirectBlocked(runtime.tabId, initialDecision)
                    return false
                }

                // For JS window.open(url), capture destination URL off-screen and destroy immediately
                val transport = resultMsg?.obj as? WebView.WebViewTransport
                if (transport == null) {
                    callbacks.onPopupOrRedirectBlocked(runtime.tabId, initialDecision)
                    return false
                }

                var handled = false
                val trapWebView = WebView(context)
                val cleanupRunnable = Runnable {
                    if (!handled) {
                        handled = true
                        trapWebView.stopLoading()
                        trapWebView.destroy()
                        callbacks.onPopupOrRedirectBlocked(runtime.tabId, initialDecision)
                    }
                }
                trapWebView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        popupView: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        if (!handled) {
                            handled = true
                            mainHandler.removeCallbacks(cleanupRunnable)
                            val capturedUrl = request?.url?.toString().orEmpty()
                            val decision = popupRedirectGuard.evaluateNewWindow(capturedUrl)
                            if (decision is NavigationDecision.Block) {
                                callbacks.onPopupOrRedirectBlocked(runtime.tabId, decision)
                            }
                            popupView?.stopLoading()
                            popupView?.destroy()
                        }
                        return true
                    }

                    override fun onPageStarted(
                        popupView: WebView?,
                        url: String?,
                        favicon: Bitmap?,
                    ) {
                        if (!handled) {
                            handled = true
                            mainHandler.removeCallbacks(cleanupRunnable)
                            val decision = popupRedirectGuard.evaluateNewWindow(url)
                            if (decision is NavigationDecision.Block) {
                                callbacks.onPopupOrRedirectBlocked(runtime.tabId, decision)
                            }
                            popupView?.stopLoading()
                            popupView?.destroy()
                        }
                    }
                }
                mainHandler.postDelayed(cleanupRunnable, 1200L)
                transport.webView = trapWebView
                resultMsg.sendToTarget()
                return true
            }
        }

        return webView
    }

    fun applyDesktopMode(webView: WebView, runtime: TabRuntime, enabled: Boolean) {
        val defaultUa = runtime.defaultMobileUserAgent.ifEmpty {
            WebSettings.getDefaultUserAgent(webView.context)
        }
        webView.settings.userAgentString = if (enabled) DESKTOP_USER_AGENT else defaultUa
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = true
    }
}
