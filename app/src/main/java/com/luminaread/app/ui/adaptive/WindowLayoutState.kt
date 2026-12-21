package com.luminaread.app.ui.adaptive

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.ColumnMode
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ShelfDensity

/**
 * 实时窗口宽度分档（专门针对 HyperOS 分屏 / 窄窗 / 悬浮小窗 / 12.1 寸横屏全屏）。
 * 全程基于 BoxWithConstraints 实时容器宽高计算，绝不硬编码设备方向。
 */
enum class WindowWidthClass {
    /** 窄分屏（1/3 屏）或悬浮小窗：< 560dp */
    COMPACT,

    /** 对半分屏（1:1）或竖屏全屏：560dp..839dp */
    MEDIUM,

    /** 宽屏全屏或 2/3 宽分屏：>= 840dp */
    EXPANDED
}

@Immutable
data class WindowLayoutState(
    val widthDp: Dp,
    val heightDp: Dp,
    val widthClass: WindowWidthClass
) {
    val isCompact: Boolean get() = widthClass == WindowWidthClass.COMPACT
    val isMedium: Boolean get() = widthClass == WindowWidthClass.MEDIUM
    val isExpanded: Boolean get() = widthClass == WindowWidthClass.EXPANDED

    /** 书架封面墙自适应列数 */
    val shelfColumns: Int
        get() = shelfColumnsFor(ShelfDensity.COMFORTABLE)

    fun shelfColumnsFor(density: ShelfDensity): Int {
        val base = when {
            widthDp < 380.dp -> 2
            widthDp < 560.dp -> 3
            widthDp < 720.dp -> 3
            widthDp < 840.dp -> 4
            widthDp < 1080.dp -> 5
            else -> 6
        }
        return when (density) {
            ShelfDensity.COMPACT -> (base + 1).coerceAtMost(8)
            ShelfDensity.COMFORTABLE -> base
            ShelfDensity.SPACIOUS -> (base - 1).coerceAtLeast(2)
        }
    }

    fun shelfHorizontalGapDp(density: ShelfDensity): Dp {
        return when (density) {
            ShelfDensity.COMPACT -> if (isCompact) 8.dp else 10.dp
            ShelfDensity.COMFORTABLE -> if (isCompact) 10.dp else 14.dp
            ShelfDensity.SPACIOUS -> if (isCompact) 14.dp else 18.dp
        }
    }

    /** 书架 Adaptive 小巧书封最小宽度（默认均衡档收紧，手机竖屏整齐排 3 列） */
    fun shelfMinCoverDp(density: ShelfDensity): Dp {
        return when (density) {
            ShelfDensity.COMPACT -> 88.dp
            ShelfDensity.COMFORTABLE -> 104.dp
            ShelfDensity.SPACIOUS -> 130.dp
        }
    }

    /** 实际水平页边距：窄窗自动收窄保障舒适字宽 */
    fun effectiveHorizontalMarginDp(config: ReaderConfig): Float {
        val raw = config.marginHorizontalDp
        return when {
            widthDp < 360.dp -> raw.coerceAtMost(18f).coerceAtLeast(12f)
            widthDp < 560.dp -> raw.coerceAtMost(26f).coerceAtLeast(14f)
            widthDp < 840.dp -> raw.coerceAtMost(42f).coerceAtLeast(20f)
            else -> raw.coerceIn(24f, 96f)
        }
    }

    /**
     * 安全双栏判定：
     * - COMPACT（< 560dp）强制单栏；
     * - 单栏净宽 < 240dp 自动安全回退单栏；
     * - AUTO 模式下仅 EXPANDED（>= 840dp）自动双栏；
     * - MEDIUM 允许用户手动切双栏，前提是单栏净宽 >= 240dp。
     */
    fun shouldUseDoubleColumn(config: ReaderConfig): Boolean {
        if (isCompact) return false
        val desiredDouble = when (config.columnMode) {
            ColumnMode.SINGLE -> false
            ColumnMode.DOUBLE -> true
            ColumnMode.AUTO -> isExpanded
        }
        if (!desiredDouble) return false
        val margin = effectiveHorizontalMarginDp(config)
        val gap = config.columnGapDp.coerceIn(16f, 96f)
        val singleColumnNetWidth = (widthDp.value - margin * 2f - gap) / 2f
        return singleColumnNetWidth >= 240f
    }

    companion object {
        fun fromDimensions(widthDp: Dp, heightDp: Dp): WindowLayoutState {
            val widthClass = when {
                widthDp < 560.dp -> WindowWidthClass.COMPACT
                widthDp < 840.dp -> WindowWidthClass.MEDIUM
                else -> WindowWidthClass.EXPANDED
            }
            return WindowLayoutState(widthDp = widthDp, heightDp = heightDp, widthClass = widthClass)
        }
    }
}

val LocalWindowLayoutState = staticCompositionLocalOf {
    WindowLayoutState(widthDp = 412.dp, heightDp = 915.dp, widthClass = WindowWidthClass.COMPACT)
}

@Composable
fun ProvideWindowLayoutState(
    modifier: Modifier = Modifier,
    content: @Composable (WindowLayoutState) -> Unit
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val state = WindowLayoutState.fromDimensions(maxWidth, maxHeight)
        CompositionLocalProvider(LocalWindowLayoutState provides state) {
            content(state)
        }
    }
}
