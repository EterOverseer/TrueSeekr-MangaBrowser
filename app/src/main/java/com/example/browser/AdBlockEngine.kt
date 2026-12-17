package com.example.browser

import android.content.Context
import com.example.data.db.CustomBlockRuleEntity
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class AdBlockEngine private constructor(
    private val blockedHosts: Set<String>,
) {
    @Volatile
    var globalEnabled: Boolean = true

    private val siteOverrides = ConcurrentHashMap<String, Boolean>()

    @Volatile
    private var customRulesBySite: Map<String, List<CustomBlockRuleEntity>> = emptyMap()

    fun updateSiteOverrides(overrides: Map<String, Boolean>) {
        siteOverrides.clear()
        overrides.forEach { (host, enabled) ->
            val normalized = normalizeSiteKey(host)
            if (normalized.isNotEmpty()) {
                siteOverrides[normalized] = enabled
            }
        }
    }

    fun updateCustomBlockRules(rules: List<CustomBlockRuleEntity>) {
        customRulesBySite = rules
            .filter { it.siteHost.isNotBlank() && it.pattern.isNotBlank() }
            .groupBy { normalizeSiteKey(it.siteHost) }
            .filterKeys { it.isNotEmpty() }
    }

    fun getCustomRulesForSite(pageUrl: String?): List<CustomBlockRuleEntity> {
        val siteKey = normalizeSiteKey(pageUrl)
        if (siteKey.isEmpty()) return emptyList()
        return customRulesBySite[siteKey].orEmpty()
    }

    fun isBlockedByCustomRule(pageUrl: String?, requestUrl: String?): Boolean {
        if (requestUrl.isNullOrBlank()) return false
        if (!isEnabledForSite(pageUrl)) return false
        val siteRules = getCustomRulesForSite(pageUrl)
        if (siteRules.isEmpty()) return false

        val normalizedRequestUrl = normalizeExactUrl(requestUrl)
        val rawRequestHost = UrlUtils.extractHost(requestUrl).lowercase(Locale.ROOT).trimEnd('.')
        val normRequestHost = normalizeSiteKey(requestUrl)

        return siteRules.any { rule ->
            if (rule.isHostRule) {
                val rawPatternHost = rule.pattern.lowercase(Locale.ROOT).trimEnd('.')
                val normPatternHost = normalizeSiteKey(rawPatternHost)
                val matchRaw = rawPatternHost.isNotEmpty() &&
                    (rawRequestHost == rawPatternHost || rawRequestHost.endsWith(".$rawPatternHost"))
                val matchNorm = normPatternHost.isNotEmpty() &&
                    (normRequestHost == normPatternHost || normRequestHost.endsWith(".$normPatternHost"))
                matchRaw || matchNorm
            } else {
                val normalizedRuleUrl = normalizeExactUrl(rule.pattern)
                normalizedRuleUrl.isNotEmpty() && normalizedRequestUrl == normalizedRuleUrl
            }
        }
    }

    fun setSiteOverride(host: String, enabled: Boolean) {
        val normalized = normalizeSiteKey(host)
        if (normalized.isNotEmpty()) {
            siteOverrides[normalized] = enabled
        }
    }

    fun isEnabledForSite(hostOrUrl: String?): Boolean {
        if (!globalEnabled) return false
        val key = normalizeSiteKey(hostOrUrl)
        if (key.isEmpty()) return globalEnabled
        return siteOverrides[key] ?: globalEnabled
    }

    fun hasSiteOverride(hostOrUrl: String?): Boolean {
        val key = normalizeSiteKey(hostOrUrl)
        return key.isNotEmpty() && siteOverrides.containsKey(key)
    }

    fun isAdHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        var current = host.lowercase(Locale.ROOT).trimEnd('.')
        while (current.isNotEmpty()) {
            if (current in blockedHosts) return true
            val dotIndex = current.indexOf('.')
            if (dotIndex < 0) break
            current = current.substring(dotIndex + 1)
        }
        return false
    }

    fun shouldBlockRequest(
        pageUrl: String?,
        requestUrl: String?,
        isForMainFrame: Boolean,
    ): Boolean {
        if (isForMainFrame) return false
        if (!isEnabledForSite(pageUrl)) return false
        if (isBlockedByCustomRule(pageUrl, requestUrl)) return true
        if (!UrlUtils.isHttpOrHttps(requestUrl)) return false

        val requestHost = UrlUtils.extractHost(requestUrl)
        if (requestHost.isEmpty()) return false
        return isAdHost(requestHost)
    }

    fun hostCount(): Int = blockedHosts.size

    companion object {
        fun normalizeSiteKey(hostOrUrl: String?): String {
            if (hostOrUrl.isNullOrBlank()) return ""
            val host = if (hostOrUrl.contains("://")) {
                UrlUtils.extractHost(hostOrUrl)
            } else {
                hostOrUrl.lowercase(Locale.ROOT).trimEnd('.')
            }
            return host.removePrefix("www.")
        }

        fun normalizeExactUrl(url: String?): String {
            if (url.isNullOrBlank()) return ""
            return url.trim().substringBefore('#')
        }

        fun fromLines(lines: Sequence<String>): AdBlockEngine {
            val hosts = HashSet<String>(512)
            lines.forEach { raw ->
                val line = raw.substringBefore('#').trim().lowercase(Locale.ROOT)
                if (line.isNotEmpty()) {
                    // Support plain host or "0.0.0.0 host" format
                    val token = line.split(Regex("\\s+")).lastOrNull()?.trimEnd('.')
                    if (!token.isNullOrEmpty() && token != "0.0.0.0" && token != "127.0.0.1") {
                        hosts.add(token)
                    }
                }
            }
            return AdBlockEngine(hosts)
        }

        fun fromAssets(context: Context, assetName: String = "ad_hosts.txt"): AdBlockEngine {
            return try {
                context.assets.open(assetName).bufferedReader().useLines { lines ->
                    fromLines(lines)
                }
            } catch (_: Exception) {
                AdBlockEngine(emptySet())
            }
        }
    }
}
