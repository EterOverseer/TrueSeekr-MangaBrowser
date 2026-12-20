package com.example.browser

import androidx.annotation.StringRes
import com.example.R
import com.example.process.ProcessCenterUiState
import com.example.process.ProcessJobStatus

/**
 * Stable identifier for built-in and customizable Navigation Profiles.
 * Note: Media Layout is intentionally omitted until Media Player/Library features exist.
 */
enum class NavigationProfileId(
    val id: String,
    @StringRes val labelRes: Int,
) {
    DEFAULT("default", R.string.nav_profile_default),
    READING("reading", R.string.nav_profile_reading),
    CUSTOM("custom", R.string.nav_profile_custom),
    ;

    companion object {
        fun fromId(raw: String?): NavigationProfileId =
            entries.firstOrNull { it.id == raw?.trim()?.lowercase() } ?: DEFAULT
    }
}

/**
 * Single Navigation Profile storing independent layout order, button visibility,
 * short/long press action mappings, and smart-press interaction preferences.
 */
data class NavigationProfile(
    val id: NavigationProfileId,
    val layoutConfig: BrowserCustomLayoutConfig,
    val hapticsEnabled: Boolean = true,
    val showHoldProgressIndicator: Boolean = true,
) {
    fun encode(): String {
        val encodedLayout = SmartNavCodec.escape(layoutConfig.encode())
        return "${id.id}~$encodedLayout~${if (hapticsEnabled) 1 else 0}~${if (showHoldProgressIndicator) 1 else 0}"
    }

    companion object {
        fun decode(
            raw: String,
            actions: List<BrowserActionSpec> = BrowserActionRegistry.allActions,
        ): NavigationProfile? {
            val parts = raw.split("~")
            if (parts.size < 2) return null
            val profileId = NavigationProfileId.entries.firstOrNull { it.id == parts[0] } ?: return null
            val layoutRaw = SmartNavCodec.unescape(parts[1])
            val decodedLayout = BrowserCustomLayoutConfig.decode(layoutRaw, actions)
            val haptics = parts.getOrNull(2)?.let { it != "0" } ?: true
            val holdIndicator = parts.getOrNull(3)?.let { it != "0" } ?: true
            return NavigationProfile(
                id = profileId,
                layoutConfig = decodedLayout,
                hapticsEnabled = haptics,
                showHoldProgressIndicator = holdIndicator,
            )
        }
    }
}

/**
 * Stores all Navigation Profiles independently so switching profiles never
 * overwrites the user's Custom profile.
 */
data class NavigationProfilesConfig(
    val profiles: Map<NavigationProfileId, NavigationProfile>,
) {
    fun profileFor(id: NavigationProfileId): NavigationProfile =
        profiles[id] ?: NavigationProfileDefaults.builtIn(id)

    fun withUpdatedProfile(profile: NavigationProfile): NavigationProfilesConfig =
        copy(profiles = profiles + (profile.id to profile))

    fun restoreDefault(id: NavigationProfileId): NavigationProfilesConfig =
        copy(profiles = profiles + (id to NavigationProfileDefaults.builtIn(id)))

    fun encode(): String = NavigationProfileId.entries.joinToString(";") { id ->
        profileFor(id).encode()
    }

    companion object {
        fun defaultConfig(
            actions: List<BrowserActionSpec> = BrowserActionRegistry.allActions,
        ): NavigationProfilesConfig = NavigationProfilesConfig(
            profiles = NavigationProfileId.entries.associateWith { id ->
                NavigationProfileDefaults.builtIn(id, actions)
            },
        )

        fun decode(
            raw: String?,
            actions: List<BrowserActionSpec> = BrowserActionRegistry.allActions,
        ): NavigationProfilesConfig {
            val base = defaultConfig(actions)
            if (raw.isNullOrBlank()) return base
            val parsed = LinkedHashMap<NavigationProfileId, NavigationProfile>(base.profiles)
            raw.split(";").forEach { segment ->
                if (segment.isNotBlank()) {
                    val decoded = NavigationProfile.decode(segment, actions)
                    if (decoded != null) {
                        parsed[decoded.id] = decoded
                    }
                }
            }
            return NavigationProfilesConfig(profiles = parsed)
        }
    }
}

object NavigationProfileDefaults {
    fun builtIn(
        id: NavigationProfileId,
        actions: List<BrowserActionSpec> = BrowserActionRegistry.allActions,
    ): NavigationProfile {
        val manager = BrowserCustomLayoutManager(actions)
        val layout = when (id) {
            NavigationProfileId.DEFAULT -> manager.resetToDefaults()
            NavigationProfileId.READING -> manager.sanitize(
                BrowserCustomLayoutConfig(
                    bottomBarIds = listOf(
                        BrowserActionId.BACK.id,
                        BrowserActionId.HOME.id,
                        BrowserActionId.LIBRARY.id,
                        BrowserActionId.SAVE_MANGA.id,
                        BrowserActionId.TABS.id,
                    ),
                    menuIds = manager.resetToDefaults().menuIds,
                    shortPressActions = mapOf(
                        BrowserActionId.BACK.id to BrowserActionId.BACK.id,
                        BrowserActionId.HOME.id to BrowserActionId.HOME.id,
                        BrowserActionId.LIBRARY.id to BrowserActionId.LIBRARY.id,
                        BrowserActionId.SAVE_MANGA.id to BrowserActionId.SAVE_MANGA.id,
                        BrowserActionId.TABS.id to BrowserActionId.TABS.id,
                    ),
                    longPressActions = mapOf(
                        BrowserActionId.BACK.id to BrowserActionId.HISTORY.id,
                        BrowserActionId.HOME.id to BrowserActionId.PROCESS_CENTER.id,
                        BrowserActionId.LIBRARY.id to BrowserActionId.PROCESS_LOGS.id,
                        BrowserActionId.SAVE_MANGA.id to BrowserActionId.BOOKMARKS.id,
                        BrowserActionId.TABS.id to BrowserActionId.TAB_GROUPS.id,
                    ),
                ),
            )
            NavigationProfileId.CUSTOM -> manager.resetToDefaults()
        }
        return NavigationProfile(
            id = id,
            layoutConfig = layout,
            hapticsEnabled = true,
            showHoldProgressIndicator = true,
        )
    }
}

data class SmartNavDecodeResult(
    val config: BrowserCustomLayoutConfig,
    val warnings: List<String> = emptyList(),
    val migratedFromLegacy: Boolean = false,
)

/**
 * Pure-Kotlin delimiter escaping for encoded Navigation Profile strings (API 24+ and JVM-safe).
 */
object SmartNavCodec {
    fun escape(raw: String): String = raw
        .replace("%", "%25")
        .replace(";", "%3B")
        .replace("~", "%7E")

    fun unescape(encoded: String): String = encoded
        .replace("%7E", "~")
        .replace("%3B", ";")
        .replace("%25", "%")
}

/**
 * Subtle, non-flashing badge state for the integrated Process Center bottom-bar button.
 */
sealed interface ProcessButtonIndicator {
    data object Idle : ProcessButtonIndicator
    data object SingleActive : ProcessButtonIndicator
    data class MultiActive(val count: Int) : ProcessButtonIndicator
    data object Warning : ProcessButtonIndicator
    data object Error : ProcessButtonIndicator
}

fun computeProcessButtonIndicator(state: ProcessCenterUiState): ProcessButtonIndicator {
    val activeCount = state.runningOrQueuedCount
    return when {
        activeCount > 1 -> ProcessButtonIndicator.MultiActive(activeCount)
        activeCount == 1 -> ProcessButtonIndicator.SingleActive
        state.unreadErrorCount > 0 -> ProcessButtonIndicator.Error
        state.needsAttentionCount > 0 || state.unreadWarningCount > 0 -> ProcessButtonIndicator.Warning
        else -> ProcessButtonIndicator.Idle
    }
}
