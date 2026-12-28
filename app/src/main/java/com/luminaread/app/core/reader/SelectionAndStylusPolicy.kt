package com.luminaread.app.core.reader

import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min

/**
 * 选区在屏幕坐标系下的真实外接框与首/末行水平中心点，
 * 供操作浮条执行严格的「不压选中文字、不撞上下水滴手柄、双栏归属所在栏」逻辑定位。
 */
data class SelectionBoundsBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val firstLineCenterX: Float,
    val lastLineCenterX: Float,
    val spansMultipleColumns: Boolean = false
)

data class ActionBarPlacement(
    val xPx: Float,
    val yPx: Float,
    val isPlacedAbove: Boolean
)

enum class StylusPointerIntent {
    NORMAL_TOUCH,
    DIRECT_HIGHLIGHT,
    ERASE_HIGHLIGHT
}

/**
 * 阅读器选字浮条智能定位 + 平板触控笔双通道分流 & 手掌防误触策略（纯函数，100% JVM 可单元测试）。
 */
object SelectionAndStylusPolicy {

    /**
     * 笔尖离开屏幕后仍保持手掌防误触保护的静默窗口（ms）。
     */
    const val PALM_REJECTION_COOLDOWN_MS = 420L

    /**
     * 将选区各行矩形聚合为真实外接边界框（自动识别横屏双栏跨栏情况）。
     */
    fun aggregateSelectionBounds(rects: List<RectF>, singleColumnWidthThresholdPx: Float = 0f): SelectionBoundsBox? {
        if (rects.isEmpty()) return null
        var minL = Float.MAX_VALUE
        var minT = Float.MAX_VALUE
        var maxR = -Float.MAX_VALUE
        var maxB = -Float.MAX_VALUE
        for (r in rects) {
            if (r.left < minL) minL = r.left
            if (r.top < minT) minT = r.top
            if (r.right > maxR) maxR = r.right
            if (r.bottom > maxB) maxB = r.bottom
        }
        val first = rects.first()
        val last = rects.last()
        val spansMultiCol = singleColumnWidthThresholdPx > 1f && (maxR - minL) > singleColumnWidthThresholdPx * 1.18f
        return SelectionBoundsBox(
            left = minL,
            top = minT,
            right = maxR,
            bottom = maxB,
            firstLineCenterX = (first.left + first.right) * 0.5f,
            lastLineCenterX = (last.left + last.right) * 0.5f,
            spansMultipleColumns = spansMultiCol
        )
    }

    /**
     * 计算选字/高亮编辑操作浮条的最合理屏幕坐标：
     * 1. 首选贴在选区首行正上方（让出左上起始水滴手柄 + 呼吸间距），绝不挡选中文字；
     * 2. 上方空间不足时，自动贴在选区末行正下方（让出右下结束水滴手柄 + 呼吸间距）；
     * 3. 若选区铺满整页上下都塞不下，比较顶部与底部余量停靠在余量更大的一端安全区，绝不压在选区正中。
     */
    fun computeActionBarPlacement(
        bounds: SelectionBoundsBox?,
        fallbackAnchorX: Float,
        fallbackAnchorY: Float,
        barWidthPx: Float,
        barHeightPx: Float,
        containerWidthPx: Float,
        containerHeightPx: Float,
        topSafeInsetPx: Float,
        bottomSafeInsetPx: Float,
        density: Float
    ): ActionBarPlacement {
        val marginPx = 10f * density
        val maxX = (containerWidthPx - barWidthPx - marginPx).coerceAtLeast(marginPx)
        val minY = topSafeInsetPx + marginPx
        val maxY = (containerHeightPx - bottomSafeInsetPx - barHeightPx - marginPx).coerceAtLeast(minY)

        if (bounds == null) {
            val x = (fallbackAnchorX - barWidthPx * 0.5f).coerceIn(marginPx, maxX)
            val aboveY = fallbackAnchorY - barHeightPx - 30f * density
            val placeAbove = aboveY >= minY
            val y = if (placeAbove) {
                aboveY.coerceIn(minY, maxY)
            } else {
                (fallbackAnchorY + 34f * density).coerceIn(minY, maxY)
            }
            return ActionBarPlacement(x, y, placeAbove)
        }

        // 左起上水滴与右止下水滴各自向外突出约 22dp，预留 30dp 安全间隙彻底防遮挡
        val topHandleClearance = 30f * density
        val bottomHandleClearance = 30f * density
        val aboveCandidateY = bounds.top - topHandleClearance - barHeightPx
        val belowCandidateY = bounds.bottom + bottomHandleClearance

        val canPlaceAbove = aboveCandidateY >= minY
        val canPlaceBelow = belowCandidateY <= maxY

        val placeAbove: Boolean
        val targetY: Float
        when {
            canPlaceAbove -> {
                placeAbove = true
                targetY = aboveCandidateY.coerceIn(minY, maxY)
            }
            canPlaceBelow -> {
                placeAbove = false
                targetY = belowCandidateY.coerceIn(minY, maxY)
            }
            else -> {
                // 选区极高（如整段铺满大半页）：挑上下可用余量更大的一侧紧贴安全边，绝不盖住中间核心行
                val spaceAbove = bounds.top - minY
                val spaceBelow = (containerHeightPx - bottomSafeInsetPx - marginPx) - bounds.bottom
                placeAbove = spaceAbove >= spaceBelow
                targetY = if (placeAbove) minY else maxY
            }
        }

        val anchorCenterX = when {
            bounds.spansMultipleColumns -> if (placeAbove) bounds.firstLineCenterX else bounds.lastLineCenterX
            else -> {
                val boxCenter = (bounds.left + bounds.right) * 0.5f
                val edgeLineCenter = if (placeAbove) bounds.firstLineCenterX else bounds.lastLineCenterX
                // 单行或短选区对齐行中心，多行选区对齐外接框中心与边界行中心的加权均值
                if (bounds.bottom - bounds.top <= 46f * density) edgeLineCenter else (boxCenter * 0.7f + edgeLineCenter * 0.3f)
            }
        }
        val targetX = (anchorCenterX - barWidthPx * 0.5f).coerceIn(marginPx, maxX)
        return ActionBarPlacement(targetX, targetY, placeAbove)
    }

    /**
     * 判定触控笔指针意图（双通道分流核心）：
     * - 笔尾橡皮擦 或 笔尖同时按住侧键 -> 擦除已有高亮；
     * - 笔尖且开启「笔尖直划即高亮」 -> 0 延迟直接划线；
     * - 其余 -> 常规触控。
     */
    fun resolveStylusIntent(
        isStylus: Boolean,
        isEraser: Boolean,
        isStylusButtonPressed: Boolean,
        stylusDirectHighlightEnabled: Boolean
    ): StylusPointerIntent = when {
        isEraser -> StylusPointerIntent.ERASE_HIGHLIGHT
        isStylus && isStylusButtonPressed -> StylusPointerIntent.ERASE_HIGHLIGHT
        isStylus && stylusDirectHighlightEnabled -> StylusPointerIntent.DIRECT_HIGHLIGHT
        else -> StylusPointerIntent.NORMAL_TOUCH
    }

    /**
     * 手掌防误触判定（Palm Rejection）：
     * 当笔尖正在屏幕上悬停、或刚刚抬笔不久（420ms 内）时，拒绝手掌/腕部触发的普通 `PointerType.Touch` 事件。
     */
    fun shouldRejectTouchForPalm(
        isTouchPointer: Boolean,
        stylusDirectHighlightEnabled: Boolean,
        isStylusHovering: Boolean,
        isStylusActivelyDown: Boolean,
        lastStylusEventUptimeMs: Long,
        nowUptimeMs: Long
    ): Boolean {
        if (!isTouchPointer || !stylusDirectHighlightEnabled) return false
        if (isStylusActivelyDown || isStylusHovering) return true
        if (lastStylusEventUptimeMs > 0L && nowUptimeMs >= lastStylusEventUptimeMs) {
            return (nowUptimeMs - lastStylusEventUptimeMs) <= PALM_REJECTION_COOLDOWN_MS
        }
        return false
    }

    /**
     * 命中指定字符偏移对应的已有高亮（多条重叠时优先命中最短最精准的那条）。
     */
    fun <T> findHighlightAtOffset(
        highlights: List<T>,
        charOffset: Int,
        startOf: (T) -> Int,
        endOf: (T) -> Int
    ): T? {
        if (charOffset < 0 || highlights.isEmpty()) return null
        return highlights
            .filter { charOffset in startOf(it) until endOf(it) }
            .minByOrNull { max(1, endOf(it) - startOf(it)) }
    }
}
