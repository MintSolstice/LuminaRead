package com.luminaread.app.core.reader

import androidx.compose.ui.graphics.Color
import com.luminaread.app.data.prefs.PageTurnEffect
import com.luminaread.app.ui.stats.aggregateReadingRhythmBuckets
import com.luminaread.app.ui.stats.computeSquareHeatmapGeometry
import com.luminaread.app.ui.stats.resolveHeatmapAccentBase
import com.luminaread.app.ui.stats.resolveHeatmapCellColor
import com.luminaread.app.ui.theme.ReaderThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 包 C 出版排版美学、金句海报 2.0、阅读统计可视化与节律聚合契约单测。
 */
class EditorialVisualContractTest {

    @Test
    fun wavyQuadSegments_generatesAlternatingPeaksAndTerminatesExactlyAtRightEdge() {
        val left = 24f
        val right = 264f
        val baseline = 120f
        val segments = EditorialOverlayGeometry.buildWavyQuadSegments(left, right, baseline, density = 2f)

        assertTrue("Expected multiple wave segments for a 240px span", segments.size >= 10)
        assertEquals(right, segments.last().endX, 0.01f)

        var prevEnd = left
        for (i in segments.indices) {
            val seg = segments[i]
            assertTrue("Segment endX must strictly advance", seg.endX > prevEnd)
            assertTrue("Control X must lie inside segment", seg.ctrlX in prevEnd..seg.endX)
            assertEquals("End Y must return to baseline", baseline, seg.endY, 0.001f)
            if (i % 2 == 0) {
                assertTrue("Even segment should crest below baseline", seg.ctrlY > baseline)
            } else {
                assertTrue("Odd segment should trough above baseline", seg.ctrlY < baseline)
            }
            prevEnd = seg.endX
        }

        // 极窄或非法区间安全退化
        assertTrue(EditorialOverlayGeometry.buildWavyQuadSegments(10f, 10f, baseline, density = 2f).isEmpty())
        assertTrue(EditorialOverlayGeometry.buildWavyQuadSegments(50f, 10f, baseline, density = 2f).isEmpty())
    }

    @Test
    fun watercolorBounds_coversAround72PercentOfLineHeightWithoutBleedingAcrossLines() {
        val lineTop = 100f
        val lineBottom = 160f
        val (barTop, barBottom) = EditorialOverlayGeometry.computeWatercolorBounds(lineTop, lineBottom, density = 2f)
        val ratio = (barBottom - barTop) / (lineBottom - lineTop)

        assertTrue("Watercolor top must stay strictly inside line bounds", barTop > lineTop)
        assertTrue("Watercolor bottom must stay strictly inside line bounds", barBottom < lineBottom)
        assertEquals(0.72f, ratio, 0.03f)
    }

    @Test
    fun dualColumnForeEdgeLines_onlyEnabledForDualColumnCurlRedline() {
        for (effect in PageTurnEffect.entries) {
            assertFalse(
                "Single column must never draw fore-edge lines (effect=$effect)",
                PageTurnRenderer.shouldDrawDualColumnForeEdgeLines(isDualColumn = false, effect = effect)
            )
            val expectedDual = effect == PageTurnEffect.CURL
            assertEquals(
                "Dual column fore-edge lines must strictly require CURL (effect=$effect)",
                expectedDual,
                PageTurnRenderer.shouldDrawDualColumnForeEdgeLines(isDualColumn = true, effect = effect)
            )
        }
    }

    @Test
    fun quotePosterWorkshop_exposesSixTemplatesFontScalesAndExactAspectDimensions() {
        val styleNames = QuotePosterStyle.entries.map { it.name }.toSet()
        assertEquals(6, QuotePosterStyle.entries.size)
        assertTrue(styleNames.contains("EDITORIAL"))
        assertTrue(styleNames.contains("XUAN_PAPER"))
        assertTrue(styleNames.contains("MAGAZINE_FOLD"))
        assertTrue(styleNames.contains("POLAROID_CARD"))
        assertTrue(styleNames.contains("MORANDI_ATMOSPHERE"))
        assertTrue(styleNames.contains("MIDNIGHT_GOLD"))

        assertTrue(QuotePosterFontScale.SMALL.multiplier < QuotePosterFontScale.MEDIUM.multiplier)
        assertTrue(QuotePosterFontScale.MEDIUM.multiplier < QuotePosterFontScale.LARGE.multiplier)

        // 短金句在 3:4 / 9:16 比例下严格对齐目标画幅高度
        val (w34, h34) = QuotePosterGenerator.resolvePosterDimensions(1080, 1180, QuotePosterAspectRatio.CARD_3_4)
        assertEquals(1080, w34)
        assertEquals(1440, h34)

        val (w916, h916) = QuotePosterGenerator.resolvePosterDimensions(1080, 1180, QuotePosterAspectRatio.STORY_9_16)
        assertEquals(1080, w916)
        assertEquals(1920, h916)

        // 超长文本自动扩展高度，避免文字截断且受安全上限保护
        val (_, longH34) = QuotePosterGenerator.resolvePosterDimensions(1080, 2150, QuotePosterAspectRatio.CARD_3_4)
        assertEquals(2150, longH34)
        val (_, cappedH) = QuotePosterGenerator.resolvePosterDimensions(1080, 4200, QuotePosterAspectRatio.STORY_9_16)
        assertEquals(2800, cappedH)
    }

    @Test
    fun heatmapGeometry_forcesExactSquareCellsOnPhoneAndWideTabletCanvases() {
        val canvases = listOf(
            320f to 172f,   // 窄屏手机
            420f to 172f,   // 常规手机
            920f to 172f,   // 横屏平板
            1280f to 190f   // 宽屏展开态
        )
        val cols = 16
        val rows = 7
        val gap = 6f
        val leftAxis = 36f
        val topAxis = 36f

        for ((cw, ch) in canvases) {
            val geom = computeSquareHeatmapGeometry(
                canvasWidth = cw,
                canvasHeight = ch,
                cols = cols,
                rows = rows,
                gapPx = gap,
                leftAxisPx = leftAxis,
                topAxisPx = topAxis
            )
            assertTrue("Cell size must be positive on ${cw}x${ch}", geom.cellSizePx > 0f)
            val gridRight = geom.leftOffsetPx + cols * geom.cellSizePx + (cols - 1) * gap
            val gridBottom = geom.topOffsetPx + rows * geom.cellSizePx + (rows - 1) * gap
            assertTrue("Grid left must respect axis padding", geom.leftOffsetPx >= leftAxis - 0.1f)
            assertTrue("Grid top must respect month axis padding", geom.topOffsetPx >= topAxis - 0.1f)
            assertTrue("Grid right ($gridRight) must stay inside canvas ($cw)", gridRight <= cw + 0.5f)
            assertTrue("Grid bottom ($gridBottom) must stay inside canvas ($ch)", gridBottom <= ch + 0.5f)
        }
    }

    @Test
    fun heatmapColorScale_keepsLowLevelsDistinctEvenUnderExtremeWhiteOrBlackAccents() {
        // 极端场景 1：浅色纸面 + 纯白强调色
        val lightSurface = Color(0xFFFFFFFF)
        val lightVariant = Color(0xFFF1EFEA)
        val resolvedOnLight = resolveHeatmapAccentBase(Color.White, lightSurface, isDark = false)
        assertTrue(
            "Pure white accent on white surface must fall back to high-contrast base",
            ReaderThemes.contrastRatio(resolvedOnLight, lightSurface) >= 4.5
        )
        val emptyLight = resolveHeatmapCellColor(0, Color.White, lightSurface, lightVariant, isDark = false)
        val level1Light = resolveHeatmapCellColor(10, Color.White, lightSurface, lightVariant, isDark = false)
        val level4Light = resolveHeatmapCellColor(90, Color.White, lightSurface, lightVariant, isDark = false)
        assertTrue(
            "Level 1 must visibly diverge from empty cell on light surface",
            ReaderThemes.contrastRatio(level1Light, emptyLight) >= 1.25
        )
        assertTrue(
            "Level 4 must be markedly darker/stronger than Level 1 on light surface",
            ReaderThemes.contrastRatio(level4Light, lightSurface) > ReaderThemes.contrastRatio(level1Light, lightSurface)
        )

        // 极端场景 2：深色 OLED + 纯黑强调色
        val darkSurface = Color(0xFF0E0F11)
        val darkVariant = Color(0xFF191B1F)
        val resolvedOnDark = resolveHeatmapAccentBase(Color.Black, darkSurface, isDark = true)
        assertTrue(
            "Pure black accent on OLED surface must fall back to high-contrast base",
            ReaderThemes.contrastRatio(resolvedOnDark, darkSurface) >= 4.5
        )
        val emptyDark = resolveHeatmapCellColor(0, Color.Black, darkSurface, darkVariant, isDark = true)
        val level1Dark = resolveHeatmapCellColor(10, Color.Black, darkSurface, darkVariant, isDark = true)
        val level4Dark = resolveHeatmapCellColor(90, Color.Black, darkSurface, darkVariant, isDark = true)
        assertTrue(
            "Level 1 must visibly diverge from empty cell on dark surface",
            ReaderThemes.contrastRatio(level1Dark, emptyDark) >= 1.4
        )
        assertTrue(
            "Level 4 must exceed Level 1 contrast on dark surface",
            ReaderThemes.contrastRatio(level4Dark, darkSurface) > ReaderThemes.contrastRatio(level1Dark, darkSurface)
        )
    }

    @Test
    fun readingRhythmAggregation_bucketsFourPeriodsAccuratelyAndHandlesEmptyInput() {
        val empty = aggregateReadingRhythmBuckets(emptyList())
        assertEquals(4, empty.size)
        assertTrue(empty.all { it.totalSeconds == 0 && it.share == 0f })

        val sessions = listOf(
            7 to 600,   // 清晨 10分
            14 to 1200, // 午后 20分
            20 to 1800, // 傍晚 30分
            23 to 1800, // 深夜 30分
            1 to 600    // 深夜 +10分 = 40分
        )
        val buckets = aggregateReadingRhythmBuckets(sessions)
        assertEquals(600, buckets[0].totalSeconds)
        assertEquals(1200, buckets[1].totalSeconds)
        assertEquals(1800, buckets[2].totalSeconds)
        assertEquals(2400, buckets[3].totalSeconds)
        assertEquals(1.0f, buckets.sumOf { it.share.toDouble() }.toFloat(), 0.0001f)
        assertEquals(0.4f, buckets[3].share, 0.0001f)
    }
}
