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

    /**
     * 精准双端列数计算：
     * - 360dp 常规手机在默认均衡档稳保 3 列，绝不掉回 2 列；
     * - 12.1 寸横屏平板（~1080..1280dp）默认 6 列、紧凑最高 7 列，舒朗不过密。
     */
    fun shelfColumnsFor(density: ShelfDensity): Int {
        val base = when {
            widthDp < 320.dp -> 2
            widthDp < 560.dp -> 3
            widthDp < 720.dp -> 3
            widthDp < 840.dp -> 4
            widthDp < 1080.dp -> 5
            else -> 6
        }
        return when (density) {
            ShelfDensity.COMPACT -> (base + 1).coerceAtMost(7)
            ShelfDensity.COMFORTABLE -> base
            ShelfDensity.SPACIOUS -> (base - 1).coerceAtLeast(2)
        }
    }

    /** 书架编辑列表列数：手机单列，MEDIUM/EXPANDED 平板自动双列卡片流 */
    val shelfEditorialListColumns: Int
        get() = if (isCompact) 1 else 2

    /** 书架内容区左/右安全边距：MEDIUM 分屏收紧侧边留白（侧栏宽 78dp）避免挤压主区 */
    val shelfContentStartPaddingDp: Dp
        get() = when (widthClass) {
            WindowWidthClass.COMPACT -> 14.dp
            WindowWidthClass.MEDIUM -> 88.dp
            WindowWidthClass.EXPANDED -> 94.dp
        }

    val shelfContentEndPaddingDp: Dp
        get() = when (widthClass) {
            WindowWidthClass.COMPACT -> 14.dp
            WindowWidthClass.MEDIUM -> 16.dp
            WindowWidthClass.EXPANDED -> 24.dp
        }

    /**
     * 统一全站内容区自适应安全边距（融合左侧 NavigationRail + 横屏挖孔/三键导航条安全区）：
     * - COMPACT：左右均为 `inset + 14.dp`；
     * - MEDIUM：左侧避让 NavigationRail (`leftInset + 12dp + 66dp + 12dp = leftInset + 90dp`)，右侧 `rightInset + 16dp`；
     * - EXPANDED：左侧 `leftInset + 94dp`，右侧 `rightInset + 24dp`。
     */
    fun computeAdaptiveInsets(
        leftInsetDp: Dp = 0.dp,
        rightInsetDp: Dp = 0.dp,
        topInsetDp: Dp = 0.dp,
        bottomInsetDp: Dp = 0.dp
    ): AdaptiveContentInsets {
        val safeLeft = leftInsetDp.coerceAtLeast(0.dp)
        val safeRight = rightInsetDp.coerceAtLeast(0.dp)
        val safeTop = topInsetDp.coerceAtLeast(0.dp)
        val safeBottom = bottomInsetDp.coerceAtLeast(0.dp)
        val railOuterWidth = if (isCompact) 0.dp else (safeLeft + 12.dp + 66.dp)
        val contentStart = when (widthClass) {
            WindowWidthClass.COMPACT -> safeLeft + 14.dp
            WindowWidthClass.MEDIUM -> railOuterWidth + 12.dp
            WindowWidthClass.EXPANDED -> railOuterWidth + 16.dp
        }
        val contentEnd = when (widthClass) {
            WindowWidthClass.COMPACT -> safeRight + 14.dp
            WindowWidthClass.MEDIUM -> safeRight + 16.dp
            WindowWidthClass.EXPANDED -> safeRight + 24.dp
        }
        return AdaptiveContentInsets(
            contentStart = contentStart,
            contentEnd = contentEnd,
            leftInset = safeLeft,
            rightInset = safeRight,
            topInset = safeTop,
            bottomInset = safeBottom,
            railTotalWidth = railOuterWidth
        )
    }

    /** 书源宽屏双栏详情宽度与左栏净宽纯几何计算（保证 840dp+ 下顶栏按钮绝不挤压重叠） */
    fun computeBookSourceSplitWidths(
        detailOpen: Boolean,
        adaptiveInsets: AdaptiveContentInsets = computeAdaptiveInsets()
    ): BookSourceSplitGeometry {
        val detailWidth = if (isExpanded && detailOpen) {
            (widthDp * 0.36f).coerceIn(330.dp, 410.dp)
        } else {
            0.dp
        }
        val effectiveEnd = if (isExpanded && detailOpen && widthDp < 1040.dp) {
            12.dp
        } else {
            adaptiveInsets.contentEnd
        }
        val leftColumnWidth = (widthDp - detailWidth).coerceAtLeast(280.dp)
        val leftHeaderUsableWidth = (leftColumnWidth - adaptiveInsets.contentStart - effectiveEnd).coerceAtLeast(180.dp)
        return BookSourceSplitGeometry(
            detailPaneWidth = detailWidth,
            leftHeaderStart = adaptiveInsets.contentStart,
            leftHeaderEnd = effectiveEnd,
            leftHeaderUsableWidth = leftHeaderUsableWidth,
            compactHeaderActions = detailOpen && leftHeaderUsableWidth < 430.dp
        )
    }

    /** 统计页双图并排门槛（>= 960dp 才并排展示柱状图与 16 周热力图，840~959dp 窄宽屏改用通栏上下排布零挤压） */
    val shouldUseSideBySideStatsCharts: Boolean
        get() = widthDp >= 960.dp

    /** 设置页宽屏左侧 iPadOS 分级目录树自适应宽度 */
    val settingsDualPaneNavWidthDp: Dp
        get() = if (widthDp >= 1080.dp) 268.dp else 236.dp

    fun shelfHorizontalGapDp(density: ShelfDensity): Dp {
        return when (density) {
            ShelfDensity.COMPACT -> if (isCompact) 8.dp else 10.dp
            ShelfDensity.COMFORTABLE -> if (isCompact) 11.dp else 14.dp
            ShelfDensity.SPACIOUS -> if (isCompact) 14.dp else 18.dp
        }
    }

    /** 书架纵间距联动密度：紧凑 12dp / 均衡 18dp / 宽松 24dp */
    fun shelfVerticalGapDp(density: ShelfDensity): Dp {
        return when (density) {
            ShelfDensity.COMPACT -> 12.dp
            ShelfDensity.COMFORTABLE -> 18.dp
            ShelfDensity.SPACIOUS -> 24.dp
        }
    }

    /** 书架 Adaptive 小巧书封最小宽度（保留供外部兼容参考） */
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

@Immutable
data class AdaptiveContentInsets(
    val contentStart: Dp,
    val contentEnd: Dp,
    val leftInset: Dp = 0.dp,
    val rightInset: Dp = 0.dp,
    val topInset: Dp = 0.dp,
    val bottomInset: Dp = 0.dp,
    val railTotalWidth: Dp = 0.dp
)

@Immutable
data class BookSourceSplitGeometry(
    val detailPaneWidth: Dp,
    val leftHeaderStart: Dp,
    val leftHeaderEnd: Dp,
    val leftHeaderUsableWidth: Dp,
    val compactHeaderActions: Boolean
)

val LocalAdaptiveContentInsets = staticCompositionLocalOf {
    AdaptiveContentInsets(contentStart = 14.dp, contentEnd = 14.dp)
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
