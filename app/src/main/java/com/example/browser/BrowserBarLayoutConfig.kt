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

object HighThicknessBarSpec {
    const val MIN_HEIGHT_DP = 8
    const val DEFAULT_HEIGHT_DP = 24
    const val MAX_HEIGHT_DP = 64
    const val STEP_DP = 1

    fun clamp(heightDp: Int): Int = heightDp.coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP)
}

data class BrowserBarDesignConfig(
    val topBars: List<BrowserBarBlock>,
    val bottomBars: List<BrowserBarBlock>,
    val highThicknessBarHeightDp: Int = HighThicknessBarSpec.DEFAULT_HEIGHT_DP,
) {
    val hasBottomAddressBar: Boolean
        get() = BrowserBarBlock.ADDRESS_BAR in bottomBars

    fun zoneOf(block: BrowserBarBlock): BarZone =
        if (block in topBars) BarZone.TOP else BarZone.BOTTOM

    fun encode(): String =
        "v1|t=${topBars.joinToString(",") { it.id }}|b=${bottomBars.joinToString(",") { it.id }}|ht=${HighThicknessBarSpec.clamp(highThicknessBarHeightDp)}"

    companion object {
        fun defaultConfig(): BrowserBarDesignConfig = BrowserBarDesignConfig(
            topBars = listOf(BrowserBarBlock.TAB_STRIP, BrowserBarBlock.ADDRESS_BAR),
            bottomBars = listOf(BrowserBarBlock.BUTTON_BAR),
            highThicknessBarHeightDp = HighThicknessBarSpec.DEFAULT_HEIGHT_DP,
        )

        fun decode(raw: String?): BrowserBarDesignConfig {
            if (raw.isNullOrBlank()) return defaultConfig()
            var parsedTop: List<BrowserBarBlock>? = null
            var parsedBottom: List<BrowserBarBlock>? = null
            var parsedHighThickness: Int? = null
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

                    part.startsWith("ht=") -> {
                        parsedHighThickness = part.removePrefix("ht=").toIntOrNull()
                    }
                }
            }
            val defaults = defaultConfig()
            return sanitize(
                BrowserBarDesignConfig(
                    topBars = parsedTop ?: defaults.topBars,
                    bottomBars = parsedBottom ?: defaults.bottomBars,
                    highThicknessBarHeightDp = parsedHighThickness ?: defaults.highThicknessBarHeightDp,
                ),
            )
        }

        /**
         * Ensures:
         * - Every BrowserBarBlock exists exactly once across topBars + bottomBars.
         * - BUTTON_BAR always remains in the bottom zone (cannot be moved to top zone).
         * - TAB_STRIP and ADDRESS_BAR may be in either zone, in any order (including TAB_STRIP below BUTTON_BAR).
         * - highThicknessBarHeightDp is clamped within [8, 64] dp.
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
                highThicknessBarHeightDp = HighThicknessBarSpec.clamp(config.highThicknessBarHeightDp),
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
                    highThicknessBarHeightDp = config.highThicknessBarHeightDp,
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
