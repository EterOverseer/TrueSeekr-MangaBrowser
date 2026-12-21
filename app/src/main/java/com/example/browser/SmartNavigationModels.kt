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
 * Display density modes for the integrated Mini Process Widget in Bottom Navigation.
 */
enum class ProcessWidgetDisplayMode(
    val id: String,
    @StringRes val labelRes: Int,
) {
    COMPACT("compact", R.string.pc_widget_mode_compact),
    STANDARD("standard", R.string.pc_widget_mode_standard),
    EXPANDED("expanded", R.string.pc_widget_mode_expanded),
    ;

    companion object {
        fun fromId(raw: String?): ProcessWidgetDisplayMode =
            entries.firstOrNull { it.id == raw?.trim()?.lowercase() } ?: STANDARD
    }
}

/**
 * Presentation mode decoupled from Short Tap / Long Press interaction bindings.
 * Every slot can independently choose Icon Only, Mini Widget, Process Bar, or Combined Widget.
 */
enum class NavItemDisplayMode(
    val id: String,
    @StringRes val labelRes: Int,
) {
    ICON_ONLY("icon_only", R.string.nav_display_mode_icon_only),
    MINI_WIDGET("mini_widget", R.string.nav_display_mode_mini_widget),
    PROCESS_BAR("process_bar", R.string.nav_display_mode_process_bar),
    COMBINED_WIDGET("combined_widget", R.string.nav_display_mode_combined),
    ;

    companion object {
        fun fromId(raw: String?): NavItemDisplayMode =
            entries.firstOrNull { it.id == raw?.trim()?.lowercase() } ?: ICON_ONLY
    }
}

/**
 * Single Navigation Profile storing independent layout order, button visibility,
 * short/long press action mappings, widget display mode, and smart-press preferences.
 */
data class NavigationProfile(
    val id: NavigationProfileId,
    val layoutConfig: BrowserCustomLayoutConfig,
    val hapticsEnabled: Boolean = true,
    val showHoldProgressIndicator: Boolean = true,
    val processWidgetDisplayMode: ProcessWidgetDisplayMode = ProcessWidgetDisplayMode.STANDARD,
) {
    fun encode(): String {
        val encodedLayout = SmartNavCodec.escape(layoutConfig.encode())
        return "${id.id}~$encodedLayout~${if (hapticsEnabled) 1 else 0}~${if (showHoldProgressIndicator) 1 else 0}~${processWidgetDisplayMode.id}"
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
            val widgetMode = ProcessWidgetDisplayMode.fromId(parts.getOrNull(4))
            return NavigationProfile(
                id = profileId,
                layoutConfig = decodedLayout,
                hapticsEnabled = haptics,
                showHoldProgressIndicator = holdIndicator,
                processWidgetDisplayMode = widgetMode,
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
                        BrowserActionId.TABS.id,
                        BrowserActionId.PROCESS_CENTER.id,
                        BrowserActionId.MENU.id,
                    ),
                    menuIds = manager.resetToDefaults().menuIds,
                    shortPressActions = mapOf(
                        BrowserActionId.BACK.id to BrowserActionId.BACK.id,
                        BrowserActionId.HOME.id to BrowserActionId.HOME.id,
                        BrowserActionId.LIBRARY.id to BrowserActionId.LIBRARY.id,
                        BrowserActionId.TABS.id to BrowserActionId.TABS.id,
                        BrowserActionId.PROCESS_CENTER.id to BrowserActionId.PROCESS_CENTER.id,
                        BrowserActionId.MENU.id to BrowserActionId.MENU.id,
                    ),
                    longPressActions = mapOf(
                        BrowserActionId.BACK.id to BrowserActionId.NONE.id,
                        BrowserActionId.HOME.id to BrowserActionId.NONE.id,
                        BrowserActionId.LIBRARY.id to BrowserActionId.NONE.id,
                        BrowserActionId.TABS.id to BrowserActionId.NONE.id,
                        BrowserActionId.PROCESS_CENTER.id to BrowserActionId.NONE.id,
                        BrowserActionId.MENU.id to BrowserActionId.NONE.id,
                    ),
                ),
            )
            NavigationProfileId.CUSTOM -> manager.resetToDefaults()
        }
        val widgetMode = when (id) {
            NavigationProfileId.READING -> ProcessWidgetDisplayMode.COMPACT
            NavigationProfileId.DEFAULT,
            NavigationProfileId.CUSTOM,
            -> ProcessWidgetDisplayMode.STANDARD
        }
        return NavigationProfile(
            id = id,
            layoutConfig = layout,
            hapticsEnabled = true,
            showHoldProgressIndicator = true,
            processWidgetDisplayMode = widgetMode,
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
 * Integrated Mini Process Widget UI states synchronized directly from GlobalProcessCenter.
 * Never merges unrelated job progress into a misleading percentage.
 */
sealed interface MiniProcessWidgetState {
    data object Idle : MiniProcessWidgetState

    data class Running(
        val jobName: String,
        val progressPercent: Int?,
        val completedItems: Int,
        val totalItems: Int,
        val activeCount: Int,
    ) : MiniProcessWidgetState {
        val isIndeterminate: Boolean get() = progressPercent == null
    }

    data class Completed(
        val jobName: String,
    ) : MiniProcessWidgetState

    data class Warning(
        val activeCount: Int,
        val isError: Boolean,
    ) : MiniProcessWidgetState
}

fun computeMiniProcessWidgetState(
    state: ProcessCenterUiState,
    showCompletedFeedback: Boolean = false,
): MiniProcessWidgetState {
    val activeCount = state.runningOrQueuedCount
    if (activeCount > 0) {
        val primary = state.jobs
            .filter { it.status == ProcessJobStatus.RUNNING }
            .maxByOrNull { it.createdAtUtcMs }
            ?: state.jobs
                .filter { it.status.isActive }
                .minByOrNull { it.createdAtUtcMs }
        if (primary != null) {
            val pct = when {
                primary.progressPercent != null -> primary.progressPercent.coerceIn(0, 100)
                primary.totalItems > 0 ->
                    ((primary.processedCount.toFloat() / primary.totalItems.toFloat()) * 100f)
                        .toInt()
                        .coerceIn(0, 100)
                else -> null
            }
            return MiniProcessWidgetState.Running(
                jobName = primary.displayName.ifBlank { primary.type.label },
                progressPercent = pct,
                completedItems = primary.processedCount,
                totalItems = primary.totalItems,
                activeCount = activeCount,
            )
        }
    }
    if (state.unreadErrorCount > 0) {
        return MiniProcessWidgetState.Warning(
            activeCount = state.needsAttentionCount.coerceAtLeast(state.unreadErrorCount),
            isError = true,
        )
    }
    if (state.needsAttentionCount > 0 || state.unreadWarningCount > 0) {
        return MiniProcessWidgetState.Warning(
            activeCount = (state.needsAttentionCount + state.unreadWarningCount).coerceAtLeast(1),
            isError = false,
        )
    }
    if (showCompletedFeedback && state.lastCompletedBannerJobName.isNotBlank()) {
        return MiniProcessWidgetState.Completed(jobName = state.lastCompletedBannerJobName)
    }
    return MiniProcessWidgetState.Idle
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

fun miniProcessStateToIndicator(state: MiniProcessWidgetState): ProcessButtonIndicator = when (state) {
    MiniProcessWidgetState.Idle,
    is MiniProcessWidgetState.Completed,
    -> ProcessButtonIndicator.Idle
    is MiniProcessWidgetState.Running -> if (state.activeCount > 1) {
        ProcessButtonIndicator.MultiActive(state.activeCount)
    } else {
        ProcessButtonIndicator.SingleActive
    }
    is MiniProcessWidgetState.Warning -> if (state.isError) {
        ProcessButtonIndicator.Error
    } else {
        ProcessButtonIndicator.Warning
    }
}
