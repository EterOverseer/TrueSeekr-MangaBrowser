package com.example.browser

import java.net.URI
import java.net.URLEncoder
import java.util.Locale

enum class SearchEngine(val id: String, val label: String) {
    GOOGLE("google", "Google"),
    DUCKDUCKGO("duckduckgo", "DuckDuckGo"),
    BING("bing", "Bing");

    fun buildSearchUrl(query: String): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return when (this) {
            GOOGLE -> "https://www.google.com/search?q=$encoded"
            DUCKDUCKGO -> "https://duckduckgo.com/?q=$encoded"
            BING -> "https://www.bing.com/search?q=$encoded"
        }
    }

    companion object {
        fun fromId(id: String?): SearchEngine =
            entries.firstOrNull { it.id == id } ?: GOOGLE
    }
}

object UrlUtils {
    const val HOME_URL = "trueseekr://home"

    private val TWO_LEVEL_PUBLIC_SUFFIXES = setOf(
        "co.th", "ac.th", "or.th", "in.th", "go.th", "mi.th", "net.th",
        "co.uk", "org.uk", "ac.uk", "gov.uk",
        "co.jp", "ne.jp", "or.jp", "ac.jp",
        "com.au", "net.au", "org.au", "edu.au",
        "co.kr", "com.tw", "com.hk", "com.sg", "com.my", "co.id",
        "com.br", "com.mx", "com.cn",
    )

    private val SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")
    private val IPV4_REGEX = Regex("^(\\d{1,3}\\.){3}\\d{1,3}(:\\d+)?(/.*)?$")
    private val HOST_PORT_REGEX = Regex("^[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)+(:\\d+)?(/.*)?$")
    private val LOCALHOST_REGEX = Regex("^localhost(:\\d+)?(/.*)?$", RegexOption.IGNORE_CASE)

    fun isHomeUrl(url: String?): Boolean = url == HOME_URL || url.isNullOrBlank()

    fun isHttpOrHttps(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.trim().lowercase(Locale.ROOT)
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    fun isHttps(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return url.trim().lowercase(Locale.ROOT).startsWith("https://")
    }

    fun resolveInputToUrl(rawInput: String, searchEngine: SearchEngine): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return HOME_URL
        if (trimmed.equals(HOME_URL, ignoreCase = true)) return HOME_URL
        if (trimmed.equals("about:blank", ignoreCase = true)) return HOME_URL

        if (SCHEME_REGEX.matches(trimmed)) {
            val lowerScheme = trimmed.substringBefore("://").lowercase(Locale.ROOT)
            if (lowerScheme == "http" || lowerScheme == "https") {
                return trimmed
            }
            // Non-web schemes entered manually fall back to search for safety
            return searchEngine.buildSearchUrl(trimmed)
        }

        if (!trimmed.contains(' ')) {
            if (LOCALHOST_REGEX.matches(trimmed)) {
                return "http://$trimmed"
            }
            if (IPV4_REGEX.matches(trimmed)) {
                return "http://$trimmed"
            }
            if (HOST_PORT_REGEX.matches(trimmed)) {
                return "https://$trimmed"
            }
        }

        return searchEngine.buildSearchUrl(trimmed)
    }

    fun extractHost(url: String?): String {
        if (url.isNullOrBlank()) return ""
        return try {
            val uri = URI(url.trim())
            (uri.host ?: "").lowercase(Locale.ROOT).trimEnd('.')
        } catch (_: Exception) {
            // Fallback manual host extraction for malformed query chars
            val withoutScheme = url.trim().substringAfter("://", "")
            val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            authority.substringAfterLast('@').substringBefore(':').lowercase(Locale.ROOT).trimEnd('.')
        }
    }

    fun extractRegistrableDomain(hostOrUrl: String?): String {
        if (hostOrUrl.isNullOrBlank()) return ""
        val host = if (hostOrUrl.contains("://")) extractHost(hostOrUrl) else hostOrUrl.lowercase(Locale.ROOT).trimEnd('.')
        if (host.isEmpty()) return ""
        val cleanHost = host.removePrefix("www.")
        val parts = cleanHost.split('.').filter { it.isNotEmpty() }
        if (parts.size <= 2) return cleanHost

        val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        return if (lastTwo in TWO_LEVEL_PUBLIC_SUFFIXES && parts.size >= 3) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    fun isSameSite(urlA: String?, urlB: String?): Boolean {
        val domainA = extractRegistrableDomain(urlA)
        val domainB = extractRegistrableDomain(urlB)
        if (domainA.isEmpty() || domainB.isEmpty()) return false
        return domainA == domainB
    }

    fun displayHostOrUrl(url: String?): String {
        if (isHomeUrl(url)) return ""
        val host = extractHost(url)
        return host.removePrefix("www.").ifEmpty { url.orEmpty() }
    }
}
