package com.example.browser

import androidx.annotation.StringRes
import com.example.R

enum class BrowserBarBlock(
    val id: String,
    @StringRes val labelRes: Int,
) {
    TAB_STRIP("tab_strip", R.string.layout_block_tab_strip),
    ADDRESS_BAR("address_bar", R.string.layout_block_address_bar),
    BUTTON_BAR("button_bar", R.string.layout_block_button_bar),
    ;

    val canPlaceInTopZone: Boolean
        get() = this != BUTTON_BAR

    companion object {
        fun fromId(id: String?): BrowserBarBlock? =
            entries.firstOrNull { it.id == id }
    }
}

enum class BarZone {
    TOP,
    BOTTOM,
}

data class BarHeightSpec(
    val block: BrowserBarBlock,
    val prefKeyName: String,
    val backupKey: String,
    val defaultHeightDp: Int,
    val minHeightDp: Int = BarHeightRegistry.MIN_HEIGHT_DP,
    val maxHeightDp: Int = BarHeightRegistry.MAX_HEIGHT_DP,
    val stepDp: Int = BarHeightRegistry.STEP_DP,
) {
    fun clamp(heightDp: Int): Int = heightDp.coerceIn(minHeightDp, maxHeightDp)
}

/**
 * Centralized registry for adjustable browser Bar heights.
 * Any future bar registered here automatically receives:
 * - Custom Design height slider + live preview + Reset to Default
 * - Persistent DataStore key (see BrowserPreferences)
 * - Automatic Backup/Restore integration (see BackupSettingsRegistry)
 */
object BarHeightRegistry {
    const val MIN_HEIGHT_DP = 8
    const val MAX_HEIGHT_DP = 80
    const val STEP_DP = 1

    val specs: List<BarHeightSpec> = listOf(
        BarHeightSpec(
            block = BrowserBarBlock.TAB_STRIP,
            prefKeyName = "bar_height_tab_strip_dp",
            backupKey = "barHeightTabStripDp",
            defaultHeightDp = 48,
        ),
        BarHeightSpec(
            block = BrowserBarBlock.ADDRESS_BAR,
            prefKeyName = "bar_height_address_bar_dp",
            backupKey = "barHeightAddressBarDp",
            defaultHeightDp = 54,
        ),
        BarHeightSpec(
            block = BrowserBarBlock.BUTTON_BAR,
            prefKeyName = "bar_height_button_bar_dp",
            backupKey = "barHeightButtonBarDp",
            defaultHeightDp = 52,
        ),
    )

    fun specFor(block: BrowserBarBlock): BarHeightSpec =
        specs.firstOrNull { it.block == block }
            ?: BarHeightSpec(
                block = block,
                prefKeyName = "bar_height_${block.id}_dp",
                backupKey = "barHeight_${block.id}_Dp",
                defaultHeightDp = 48,
            )

    fun clamp(block: BrowserBarBlock, heightDp: Int): Int = specFor(block).clamp(heightDp)

    fun defaultHeightsMap(): Map<BrowserBarBlock, Int> =
        BrowserBarBlock.entries.associateWith { specFor(it).defaultHeightDp }

    fun sanitizeHeights(raw: Map<BrowserBarBlock, Int>): Map<BrowserBarBlock, Int> =
        BrowserBarBlock.entries.associateWith { block ->
            val spec = specFor(block)
            spec.clamp(raw[block] ?: spec.defaultHeightDp)
        }
}

data class BrowserBarDesignConfig(
    val topBars: List<BrowserBarBlock>,
    val bottomBars: List<BrowserBarBlock>,
    val barHeights: Map<BrowserBarBlock, Int> = BarHeightRegistry.defaultHeightsMap(),
) {
    val hasBottomAddressBar: Boolean
        get() = BrowserBarBlock.ADDRESS_BAR in bottomBars

    fun zoneOf(block: BrowserBarBlock): BarZone =
        if (block in topBars) BarZone.TOP else BarZone.BOTTOM

    fun heightFor(block: BrowserBarBlock): Int =
        BarHeightRegistry.clamp(
            block,
            barHeights[block] ?: BarHeightRegistry.specFor(block).defaultHeightDp,
        )

    fun withHeight(block: BrowserBarBlock, heightDp: Int): BrowserBarDesignConfig =
        sanitize(
            copy(
                barHeights = barHeights + (block to BarHeightRegistry.clamp(block, heightDp)),
            ),
        )

    fun resetHeight(block: BrowserBarBlock): BrowserBarDesignConfig =
        withHeight(block, BarHeightRegistry.specFor(block).defaultHeightDp)

    fun encode(): String {
        val clean = sanitize(this)
        val heightsStr = BrowserBarBlock.entries.joinToString(",") { block ->
            "${block.id}:${clean.heightFor(block)}"
        }
        return "v2|t=${clean.topBars.joinToString(",") { it.id }}|b=${clean.bottomBars.joinToString(",") { it.id }}|h=$heightsStr"
    }

    companion object {
        fun defaultConfig(): BrowserBarDesignConfig = BrowserBarDesignConfig(
            topBars = listOf(BrowserBarBlock.TAB_STRIP, BrowserBarBlock.ADDRESS_BAR),
            bottomBars = listOf(BrowserBarBlock.BUTTON_BAR),
            barHeights = BarHeightRegistry.defaultHeightsMap(),
        )

        fun decode(raw: String?): BrowserBarDesignConfig {
            if (raw.isNullOrBlank()) return defaultConfig()
            var parsedTop: List<BrowserBarBlock>? = null
            var parsedBottom: List<BrowserBarBlock>? = null
            val parsedHeights = LinkedHashMap<BrowserBarBlock, Int>()

            raw.split("|").forEach { part ->
                when {
                    part.startsWith("t=") -> {
                        val content = part.removePrefix("t=")
                        parsedTop = if (content.isBlank()) {
                            emptyList()
                        } else {
                            content.split(",").mapNotNull { BrowserBarBlock.fromId(it) }
                        }
                    }

                    part.startsWith("b=") -> {
                        val content = part.removePrefix("b=")
                        parsedBottom = if (content.isBlank()) {
                            emptyList()
                        } else {
                            content.split(",").mapNotNull { BrowserBarBlock.fromId(it) }
                        }
                    }

                    part.startsWith("h=") -> {
                        val content = part.removePrefix("h=")
                        if (content.isNotBlank()) {
                            content.split(",").forEach { entry ->
                                val idx = entry.indexOf(':')
                                if (idx > 0) {
                                    val block = BrowserBarBlock.fromId(entry.substring(0, idx))
                                    val dp = entry.substring(idx + 1).toIntOrNull()
                                    if (block != null && dp != null) {
                                        parsedHeights[block] = dp
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val defaults = defaultConfig()
            return sanitize(
                BrowserBarDesignConfig(
                    topBars = parsedTop ?: defaults.topBars,
                    bottomBars = parsedBottom ?: defaults.bottomBars,
                    barHeights = BarHeightRegistry.sanitizeHeights(
                        defaults.barHeights + parsedHeights,
                    ),
                ),
            )
        }

        /**
         * Ensures:
         * - Every BrowserBarBlock exists exactly once across topBars + bottomBars.
         * - BUTTON_BAR always remains in the bottom zone (cannot be moved to top zone).
         * - TAB_STRIP and ADDRESS_BAR may be in either zone, in any order (including TAB_STRIP below BUTTON_BAR).
         * - Every registered Bar height is clamped within [BarHeightSpec.minHeightDp, BarHeightSpec.maxHeightDp].
         */
        fun sanitize(config: BrowserBarDesignConfig): BrowserBarDesignConfig {
            val seen = mutableSetOf<BrowserBarBlock>()
            val cleanTop = mutableListOf<BrowserBarBlock>()
            val cleanBottom = mutableListOf<BrowserBarBlock>()

            config.topBars.forEach { block ->
                if (seen.add(block)) {
                    if (block.canPlaceInTopZone) {
                        cleanTop.add(block)
                    } else {
                        cleanBottom.add(block)
                    }
                }
            }

            config.bottomBars.forEach { block ->
                if (seen.add(block)) {
                    cleanBottom.add(block)
                }
            }

            val defaults = defaultConfig()
            BrowserBarBlock.entries.forEach { block ->
                if (block !in seen) {
                    if (block in defaults.topBars && block.canPlaceInTopZone) {
                        cleanTop.add(block)
                    } else {
                        cleanBottom.add(block)
                    }
                    seen.add(block)
                }
            }

            return BrowserBarDesignConfig(
                topBars = cleanTop,
                bottomBars = cleanBottom,
                barHeights = BarHeightRegistry.sanitizeHeights(config.barHeights),
            )
        }

        fun moveBlock(
            config: BrowserBarDesignConfig,
            block: BrowserBarBlock,
            targetZone: BarZone,
            targetIndex: Int? = null,
        ): BrowserBarDesignConfig {
            if (targetZone == BarZone.TOP && !block.canPlaceInTopZone) {
                return sanitize(config)
            }
            val nextTop = config.topBars.filterNot { it == block }.toMutableList()
            val nextBottom = config.bottomBars.filterNot { it == block }.toMutableList()
            val destination = if (targetZone == BarZone.TOP) nextTop else nextBottom
            val idx = (targetIndex ?: destination.size).coerceIn(0, destination.size)
            destination.add(idx, block)
            return sanitize(
                BrowserBarDesignConfig(
                    topBars = nextTop,
                    bottomBars = nextBottom,
                    barHeights = config.barHeights,
                ),
            )
        }

        fun reorderWithinZone(
            config: BrowserBarDesignConfig,
            zone: BarZone,
            fromIndex: Int,
            toIndex: Int,
        ): BrowserBarDesignConfig {
            val source = if (zone == BarZone.TOP) config.topBars else config.bottomBars
            val mutable = source.toMutableList()
            if (fromIndex !in mutable.indices || toIndex !in mutable.indices || fromIndex == toIndex) {
                return sanitize(config)
            }
            val moved = mutable.removeAt(fromIndex)
            mutable.add(toIndex, moved)
            return sanitize(
                if (zone == BarZone.TOP) {
                    config.copy(topBars = mutable)
                } else {
                    config.copy(bottomBars = mutable)
                },
            )
        }
    }
}
