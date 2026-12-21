package com.example.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.lifecycle.Observer
import io.github.edsuns.adblockclient.ResourceType
import io.github.edsuns.adfilter.AdFilter
import io.github.edsuns.adfilter.DownloadState
import io.github.edsuns.adfilter.Filter
import io.github.edsuns.adfilter.util.None
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean

data class DefaultFilterSpec(
    val name: String,
    val url: String,
)

data class AdFilterListUi(
    val id: String,
    val name: String,
    val url: String,
    val isEnabled: Boolean,
    val downloadState: DownloadState,
    val updateTimeMs: Long,
    val filtersCount: Int,
    val hasDownloaded: Boolean,
    val isDefault: Boolean,
)

data class AdFilterUiState(
    val isLibraryInitialized: Boolean = false,
    val hasDownloadedOnce: Boolean = false,
    val filters: List<AdFilterListUi> = emptyList(),
) {
    val isUpdatingAny: Boolean
        get() = filters.any { it.downloadState.isRunning }
}

sealed interface AddFilterResult {
    data object AddedAndDownloading : AddFilterResult
    data object AlreadyExistsRefreshed : AddFilterResult
    data object InvalidUrl : AddFilterResult
    data object EngineUnavailable : AddFilterResult
}

class AdFilterController private constructor(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var adFilter: AdFilter? = null

    private val hasAnyDownloadedFilter = AtomicBoolean(false)

    private val _uiState = MutableStateFlow(AdFilterUiState())
    val uiState: StateFlow<AdFilterUiState> = _uiState.asStateFlow()

    private val _dirtyCount = MutableStateFlow(0L)
    val dirtyCount: StateFlow<Long> = _dirtyCount.asStateFlow()

    val blockingLog = BlockingLogBuffer(maxEntries = 150)

    @Volatile
    var protectionMode: AdBlockProtectionMode = AdBlockProtectionMode.AGGRESSIVE

    @Volatile
    var cosmeticFilteringEnabled: Boolean = true

    @Volatile
    var trackingProtectionEnabled: Boolean = true

    @Volatile
    var lastAutoUpdateCheckMs: Long = 0L

    private val filtersObserver = Observer<LinkedHashMap<String, Filter>> { map ->
        publishFilterMap(map)
    }

    private val dirtyObserver = Observer<None> {
        _dirtyCount.value = _dirtyCount.value + 1L
    }

    init {
        initializeEngine()
    }

    private fun initializeEngine() {
        val created = try {
            AdFilter.create(appContext)
        } catch (_: Throwable) {
            null
        }
        adFilter = created
        if (created == null) {
            _uiState.value = AdFilterUiState(isLibraryInitialized = false)
            return
        }

        val viewModel = created.viewModel
        val isFirstInstall = !created.hasInstallation
        if (isFirstInstall) {
            DEFAULT_FILTERS.forEach { spec ->
                val added = viewModel.addFilter(spec.name, spec.url)
                viewModel.download(added.id)
            }
        } else {
            val currentMap = viewModel.filters.value
            currentMap?.values?.forEach { filter ->
                if (filter.isEnabled && !filter.hasDownloaded() && !filter.downloadState.isRunning) {
                    viewModel.download(filter.id)
                }
            }
        }

        publishFilterMap(viewModel.filters.value)
        runOnMain {
            viewModel.filters.observeForever(filtersObserver)
            viewModel.onDirty.observeForever(dirtyObserver)
        }
    }

    private fun publishFilterMap(map: LinkedHashMap<String, Filter>?) {
        val values = map?.values?.toList().orEmpty()
        val anyDownloaded = values.any { it.hasDownloaded() }
        hasAnyDownloadedFilter.set(anyDownloaded)

        val items = values.map { filter ->
            AdFilterListUi(
                id = filter.id,
                name = filter.name.ifBlank { deriveDisplayName(filter.url) },
                url = filter.url,
                isEnabled = filter.isEnabled,
                downloadState = filter.downloadState,
                updateTimeMs = filter.updateTime,
                filtersCount = filter.filtersCount,
                hasDownloaded = filter.hasDownloaded(),
                isDefault = filter.url in DEFAULT_FILTER_URLS,
            )
        }

        _uiState.value = AdFilterUiState(
            isLibraryInitialized = adFilter != null,
            hasDownloadedOnce = anyDownloaded,
            filters = items,
        )
    }

    fun setGlobalEnabled(enabled: Boolean) {
        val filter = adFilter ?: return
        runOnMain {
            if (filter.viewModel.isEnabled.value != enabled) {
                filter.viewModel.isEnabled.value = enabled
            }
        }
    }

    fun setupWebView(webView: WebView) {
        adFilter?.setupWebView(webView)
    }

    fun hasDownloadedFilters(): Boolean = adFilter != null && hasAnyDownloadedFilter.get()

    fun shouldBlockRequest(
        view: WebView?,
        request: WebResourceRequest,
        pageUrl: String?,
        fallbackEngine: AdBlockEngine,
    ): WebResourceResponse? {
        if (request.isForMainFrame) return null
        val requestUrl = request.url?.toString() ?: return null
        if (!UrlUtils.isHttpOrHttps(requestUrl)) return null
        if (!fallbackEngine.isEnabledForSite(pageUrl)) return null

        if (fallbackEngine.isBlockedByCustomRule(pageUrl, requestUrl)) {
            blockingLog.record(
                rawUrl = requestUrl,
                category = "Custom Rule",
                reason = "Blocked by per-site rule",
                mode = protectionMode,
            )
            return WebResourceResponse(
                "text/plain",
                "utf-8",
                ByteArrayInputStream(EMPTY_BYTES),
            )
        }

        val filter = adFilter
        if (filter != null && hasAnyDownloadedFilter.get()) {
            val result = if (view != null) {
                filter.shouldIntercept(view, request)
            } else {
                filter.shouldIntercept(requestUrl, pageUrl.orEmpty(), ResourceType.UNKNOWN)
            }
            if (result.shouldBlock) {
                blockingLog.record(
                    rawUrl = requestUrl,
                    category = "Filter List",
                    reason = "Matched active filter list",
                    mode = protectionMode,
                )
                return result.resourceResponse ?: WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    ByteArrayInputStream(EMPTY_BYTES),
                )
            }
            return null
        }

        if (trackingProtectionEnabled && fallbackEngine.shouldBlockRequest(pageUrl, requestUrl, request.isForMainFrame)) {
            blockingLog.record(
                rawUrl = requestUrl,
                category = "Hosts/Tracker",
                reason = "Matched built-in blocklist",
                mode = protectionMode,
            )
            return WebResourceResponse(
                "text/plain",
                "utf-8",
                ByteArrayInputStream(EMPTY_BYTES),
            )
        }
        return null
    }

    fun isRequestBlockedForScan(
        requestUrl: String,
        pageUrl: String?,
        fallbackEngine: AdBlockEngine,
    ): Boolean {
        if (!UrlUtils.isHttpOrHttps(requestUrl)) return false
        if (!fallbackEngine.isEnabledForSite(pageUrl)) return false
        if (fallbackEngine.isBlockedByCustomRule(pageUrl, requestUrl)) return true

        val filter = adFilter
        if (filter != null && hasAnyDownloadedFilter.get()) {
            return filter.shouldIntercept(
                requestUrl,
                pageUrl.orEmpty(),
                ResourceType.IMAGE,
            ).shouldBlock
        }

        val host = UrlUtils.extractHost(requestUrl)
        return host.isNotEmpty() && fallbackEngine.isAdHost(host)
    }

    fun performScript(view: WebView?, pageUrl: String?, fallbackEngine: AdBlockEngine) {
        if (!cosmeticFilteringEnabled) return
        if (view == null || pageUrl.isNullOrBlank()) return
        if (!UrlUtils.isHttpOrHttps(pageUrl)) return
        if (!fallbackEngine.isEnabledForSite(pageUrl)) return
        val filter = adFilter ?: return
        if (!hasAnyDownloadedFilter.get()) return
        filter.performScript(view, pageUrl)
    }

    fun setFilterEnabled(filterId: String, enabled: Boolean) {
        val filter = adFilter ?: return
        runOnMain {
            val item = filter.viewModel.filters.value?.get(filterId) ?: return@runOnMain
            if (enabled && !item.hasDownloaded()) {
                if (!item.downloadState.isRunning) {
                    filter.viewModel.download(filterId)
                }
            } else {
                filter.viewModel.setFilterEnabled(filterId, enabled, true)
            }
        }
    }

    fun updateAllFilters() {
        val filter = adFilter ?: return
        runOnMain {
            val current = filter.viewModel.filters.value ?: return@runOnMain
            current.values.forEach { item ->
                if (!item.downloadState.isRunning) {
                    filter.viewModel.download(item.id)
                }
            }
        }
    }

    /**
     * Triggers a filter update tracked inside GlobalProcessCenter while keeping last-known-good
     * downloaded filters intact if offline or download fails.
     */
    suspend fun updateAllFiltersWithProcessCenter(
        processCenter: com.example.process.GlobalProcessCenter?,
        reasonLabel: String = "Manual filter update",
    ) {
        val count = uiState.value.filters.size.coerceAtLeast(DEFAULT_FILTERS.size)
        val pcJob = processCenter?.startJobOrNull(
            com.example.process.JobSubmissionRequest(
                type = com.example.process.ProcessJobType.FILTER_UPDATE,
                displayName = reasonLabel,
                sourceLocation = "Filter Lists",
                destinationLocation = "Local Filter Cache",
                totalItems = count,
                supportsPause = false,
                isDestructive = false,
                dedupeKey = "adfilter_update_all",
                resourceKeys = setOf("adfilter_cache"),
                lockMode = com.example.process.JobLockMode.WRITE,
                priority = com.example.process.JobPriority.LOW,
            ),
        )
        updateAllFilters()
        lastAutoUpdateCheckMs = System.currentTimeMillis()
        pcJob?.let {
            processCenter.completeJob(
                jobId = it.jobId,
                finalStatus = com.example.process.ProcessJobStatus.COMPLETED,
                completedItems = count,
                totalItems = count,
                summaryMessage = "Triggered update for $count filter list(s) (keeps last-known-good on error)",
            )
        }
    }

    fun isAutoUpdateDue(frequency: FilterUpdateFrequency, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (frequency == FilterUpdateFrequency.MANUAL) return false
        val latestListUpdate = uiState.value.filters.maxOfOrNull { it.updateTimeMs } ?: 0L
        val baseline = maxOf(latestListUpdate, lastAutoUpdateCheckMs)
        if (baseline <= 0L) return true
        return (nowMs - baseline) >= frequency.intervalMs
    }

    fun downloadFilter(filterId: String) {
        val filter = adFilter ?: return
        runOnMain {
            val item = filter.viewModel.filters.value?.get(filterId)
            if (item == null || !item.downloadState.isRunning) {
                filter.viewModel.download(filterId)
            }
        }
    }

    fun addFilterByUrl(rawUrl: String): AddFilterResult {
        val filter = adFilter ?: return AddFilterResult.EngineUnavailable
        val trimmed = rawUrl.trim()
        if (!UrlUtils.isHttpOrHttps(trimmed)) return AddFilterResult.InvalidUrl

        val existing = filter.viewModel.filters.value?.values?.firstOrNull {
            it.url.equals(trimmed, ignoreCase = false)
        }
        return if (existing != null) {
            runOnMain {
                if (!existing.downloadState.isRunning) {
                    filter.viewModel.download(existing.id)
                }
            }
            AddFilterResult.AlreadyExistsRefreshed
        } else {
            runOnMain {
                val added = filter.viewModel.addFilter("", trimmed)
                filter.viewModel.download(added.id)
            }
            AddFilterResult.AddedAndDownloading
        }
    }

    fun removeFilter(filterId: String) {
        val filter = adFilter ?: return
        runOnMain {
            filter.viewModel.removeFilter(filterId)
        }
    }

    data class FilterListPreferenceSpec(
        val name: String,
        val url: String,
        val isEnabled: Boolean,
    )

    fun exportFilterPreferences(): List<FilterListPreferenceSpec> {
        return uiState.value.filters.map { item ->
            FilterListPreferenceSpec(
                name = item.name,
                url = item.url,
                isEnabled = item.isEnabled,
            )
        }
    }

    fun applyFilterPreferences(
        items: List<FilterListPreferenceSpec>,
        replaceExisting: Boolean,
    ) {
        if (items.isEmpty()) return
        val filter = adFilter ?: return
        runOnMain {
            val vm = filter.viewModel
            val currentMap = vm.filters.value ?: linkedMapOf()
            val byUrl = currentMap.values.associateBy { it.url.trim() }
            val importedUrls = items.map { it.url.trim() }.filter { UrlUtils.isHttpOrHttps(it) }.toSet()

            if (replaceExisting) {
                currentMap.values
                    .filter { it.url !in DEFAULT_FILTER_URLS && it.url.trim() !in importedUrls }
                    .forEach { vm.removeFilter(it.id) }
            }

            items.forEach { spec ->
                val cleanUrl = spec.url.trim()
                if (!UrlUtils.isHttpOrHttps(cleanUrl)) return@forEach
                val existing = byUrl[cleanUrl]
                if (existing != null) {
                    if (spec.isEnabled && !existing.hasDownloaded()) {
                        if (!existing.downloadState.isRunning) {
                            vm.download(existing.id)
                        }
                    } else if (existing.isEnabled != spec.isEnabled) {
                        vm.setFilterEnabled(existing.id, spec.isEnabled, true)
                    }
                } else {
                    val added = vm.addFilter(spec.name.trim(), cleanUrl)
                    if (spec.isEnabled) {
                        vm.download(added.id)
                    } else {
                        vm.setFilterEnabled(added.id, false, true)
                    }
                }
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private val EMPTY_BYTES = ByteArray(0)

        val DEFAULT_FILTERS = listOf(
            DefaultFilterSpec(
                name = "AdGuard Base",
                url = "https://filters.adtidy.org/extension/chromium/filters/2.txt",
            ),
            DefaultFilterSpec(
                name = "AdGuard Tracking Protection",
                url = "https://filters.adtidy.org/extension/chromium/filters/3.txt",
            ),
            DefaultFilterSpec(
                name = "AdGuard Annoyances",
                url = "https://filters.adtidy.org/extension/chromium/filters/14.txt",
            ),
            DefaultFilterSpec(
                name = "EasyList Thailand",
                url = "https://raw.githubusercontent.com/easylist-thailand/easylist-thailand/master/subscription/easylist-thailand.txt",
            ),
        )

        private val DEFAULT_FILTER_URLS = DEFAULT_FILTERS.map { it.url }.toSet()

        @Volatile
        private var instance: AdFilterController? = null

        fun getInstance(context: Context): AdFilterController {
            return instance ?: synchronized(this) {
                instance ?: AdFilterController(context).also { instance = it }
            }
        }

        private fun deriveDisplayName(url: String): String {
            val pathPart = url.substringBefore('?').substringBefore('#')
                .trimEnd('/')
                .substringAfterLast('/', "")
            val host = UrlUtils.displayHostOrUrl(url)
            return when {
                pathPart.isNotBlank() && host.isNotBlank() -> "$host / $pathPart"
                host.isNotBlank() -> host
                else -> url
            }
        }
    }
}
