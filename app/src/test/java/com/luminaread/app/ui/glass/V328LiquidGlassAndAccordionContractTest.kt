package com.luminaread.app.ui.glass

import android.view.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import com.luminaread.app.core.reader.PageTurnRenderer
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.GlassPresetProfiles
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ReaderPreferences
import com.luminaread.app.ui.settings.SettingsAccordionGroupMeta
import com.luminaread.app.ui.settings.computeAccordionCollapseStartCushionPx
import com.luminaread.app.ui.settings.computeAccordionHeaderLazyIndex
import com.luminaread.app.ui.settings.computeExactAccordionCushionPx
import com.luminaread.app.ui.theme.CoverPaletteExtractor
import com.luminaread.app.ui.theme.ReaderThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V328LiquidGlassAndAccordionContractTest {

    @Test
    fun resolveFloatingHeaderOptics_strictlyRespectsUserPresetAtRestAndSmoothlyScalesOnScroll() {
        val crystal = ReaderConfig() // 原生清透水晶 (5dp / 8%)
        val balanced = GlassPresetProfiles.switchPreset(crystal, GlassPresetProfiles.PRESET_BALANCED)
        val lite = GlassPresetProfiles.switchPreset(crystal, GlassPresetProfiles.PRESET_LITE)
        val paper = GlassPresetProfiles.switchPreset(crystal, GlassPresetProfiles.PRESET_PAPER)
        val eInk = crystal.copy(eInkFastMode = true)

        // 1. 顶部静息态 (scrollOverlap = 0f)：全预设零强行加白加糊
        for (cfg in listOf(crystal, balanced, lite, paper, eInk)) {
            for (isDark in listOf(false, true)) {
                val rest = resolveFloatingHeaderOptics(cfg, isDark = isDark, scrollOverlap = 0f)
                assertEquals(0f, rest.extraBlurDp, 0.0001f)
                assertEquals(0f, rest.extraTintAlpha, 0.0001f)
            }
        }

        // 2. 清透水晶滚动满幅：柔和轻抬 +4dp / +16%，绝不洗白到 36%
        val crystalMid = resolveFloatingHeaderOptics(crystal, isDark = false, scrollOverlap = 0.5f)
        val crystalFull = resolveFloatingHeaderOptics(crystal, isDark = false, scrollOverlap = 1f)
        assertEquals(2.0f, crystalMid.extraBlurDp, 0.0001f)
        assertEquals(0.08f, crystalMid.extraTintAlpha, 0.0001f)
        assertEquals(4.0f, crystalFull.extraBlurDp, 0.0001f)
        assertEquals(0.16f, crystalFull.extraTintAlpha, 0.0001f)
        val totalCrystalLightAlpha = resolveAgslTintAlpha(
            tier = GlassTier.CHROME,
            isDark = false,
            pureFrostOnText = false,
            config = crystal
        ) + crystalFull.extraTintAlpha
        assertTrue(
            "Scrolled crystal header alpha=$totalCrystalLightAlpha should stay translucent (<0.28f)",
            totalCrystalLightAlpha < 0.28f
        )

        // 3. 均衡磨砂滚动满幅：保持温润磨砂微抬 (+2dp / +6%)
        val balancedFull = resolveFloatingHeaderOptics(balanced, isDark = false, scrollOverlap = 1f)
        assertEquals(2.0f, balancedFull.extraBlurDp, 0.0001f)
        assertEquals(0.06f, balancedFull.extraTintAlpha, 0.0001f)

        // 4. 轻磨砂仅微抬透明度，不追加实时模糊
        val liteFull = resolveFloatingHeaderOptics(lite, isDark = false, scrollOverlap = 1f)
        assertEquals(0f, liteFull.extraBlurDp, 0.0001f)
        assertEquals(0.08f, liteFull.extraTintAlpha, 0.0001f)

        // 5. 纯纸面 / 墨水屏恒为 0
        for (cfg in listOf(paper, eInk)) {
            val scrolled = resolveFloatingHeaderOptics(cfg, isDark = false, scrollOverlap = 1f)
            assertEquals(0f, scrolled.extraBlurDp, 0.0001f)
            assertEquals(0f, scrolled.extraTintAlpha, 0.0001f)
        }
    }

    @Test
    fun headerScrollOverlapState_tracksNestedScrollAndResetsCleanlyAtTopBoundary() {
        val state = HeaderScrollOverlapState(rampDistancePx = 100f)
        assertEquals(0f, state.fraction, 0.0001f)

        // 向上滑动浏览下方内容：consumed.y < 0 -> fraction 上升至 0.5f
        state.nestedScrollConnection.onPostScroll(
            consumed = Offset(0f, -50f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput
        )
        assertEquals(0.5f, state.fraction, 0.0001f)

        // 继续上滑满幅 -> 封顶 1f
        state.nestedScrollConnection.onPostScroll(
            consumed = Offset(0f, -120f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput
        )
        assertEquals(1f, state.fraction, 0.0001f)

        // 触达顶部边界且继续下拉（consumed=0, available.y > 0）-> 立刻归零不残留雾度
        state.nestedScrollConnection.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(0f, 18f),
            source = NestedScrollSource.UserInput
        )
        assertEquals(0f, state.fraction, 0.0001f)

        // 显式 updateFromScroll 与 reset
        state.updateFromScroll(firstVisibleIndex = 2, firstVisibleOffsetPx = 0)
        assertEquals(1f, state.fraction, 0.0001f)
        state.reset()
        assertEquals(0f, state.fraction, 0.0001f)
    }

    @Test
    fun computeAccordionHeaderLazyIndex_accountsForFlattenedIndependentChildCards() {
        val appearanceGroups = listOf(
            SettingsAccordionGroupMeta("appearance_theme", childCardCount = 4),
            SettingsAccordionGroupMeta("appearance_glass", childCardCount = 4),
            SettingsAccordionGroupMeta("appearance_motion_shelf", childCardCount = 2)
        )

        // 视觉主题展开(idx 0 + 4卡) 时，液态玻璃 Header 位于 idx = 5
        assertEquals(
            5,
            computeAccordionHeaderLazyIndex(
                groups = appearanceGroups,
                targetGroupKey = "appearance_glass",
                expandedKeys = setOf("appearance_theme", "appearance_glass")
            )
        )
        // 视觉主题离屏静默收起后，液态玻璃 Header 精准位于 idx = 1
        assertEquals(
            1,
            computeAccordionHeaderLazyIndex(
                groups = appearanceGroups,
                targetGroupKey = "appearance_glass",
                expandedKeys = setOf("appearance_glass")
            )
        )
        // 液态玻璃展开时点击最底下的「动效与书架」：先滚到 idx = 1(theme hdr) + 1(glass hdr) + 4(glass cards) = 6
        assertEquals(
            6,
            computeAccordionHeaderLazyIndex(
                groups = appearanceGroups,
                targetGroupKey = "appearance_motion_shelf",
                expandedKeys = setOf("appearance_glass", "appearance_motion_shelf")
            )
        )
        // 液态玻璃离屏收起后，「动效与书架」精准锁顶在 idx = 2
        assertEquals(
            2,
            computeAccordionHeaderLazyIndex(
                groups = appearanceGroups,
                targetGroupKey = "appearance_motion_shelf",
                expandedKeys = setOf("appearance_motion_shelf")
            )
        )
    }

    @Test
    fun dualColumnCurl_stripClipBounds_strictlyIsolatesEachStripWithinHalfPage() {
        val midX = 1200f
        val width = 2400f
        // 右半页第 0 条带即使带轻微重叠也不得越界到左半页 (< midX)
        val (rLeft, rRight) = PageTurnRenderer.computeDualCurveStripClipBounds(
            x0 = midX - 5f,
            padX1 = midX + 150f,
            clipLeft = midX,
            clipRight = width
        )
        assertEquals(midX, rLeft, 0.001f)
        assertEquals(midX + 150f, rRight, 0.001f)

        // 左半页条带顺序反转（x0 > padX1）时仍有序且严格锁在 [0..midX]
        val (lLeft, lRight) = PageTurnRenderer.computeDualCurveStripClipBounds(
            x0 = midX + 8f,
            padX1 = midX - 180f,
            clipLeft = 0f,
            clipRight = midX
        )
        assertEquals(midX - 180f, lLeft, 0.001f)
        assertEquals(midX, lRight, 0.001f)
    }

    @Test
    fun dualColumnCurl_midpointShadowWeights_zeroOutAt90Degrees() {
        val (startHalf, startSpine) = PageTurnRenderer.computeDualFlipShadowWeights(0f)
        assertEquals(0f, startHalf, 0.0001f)
        assertEquals(0f, startSpine, 0.0001f)

        val (quarterHalf, quarterSpine) = PageTurnRenderer.computeDualFlipShadowWeights(0.25f)
        assertEquals(1f, quarterHalf, 0.0001f)
        assertTrue(quarterSpine > 0.65f)

        // 跨越 90° 中线瞬间：单侧半屏阴影精确归零，中缝对称脊影平滑接力至峰值 1.0，彻底零闪烁
        val (midHalf, midSpine) = PageTurnRenderer.computeDualFlipShadowWeights(0.5f)
        assertEquals(0f, midHalf, 0.0001f)
        assertEquals(1f, midSpine, 0.0001f)

        // 过中线后对称性校验（0.49 与 0.51 保持极低对称权重，绝无阶跃跳变）
        val (justBefore, _) = PageTurnRenderer.computeDualFlipShadowWeights(0.49f)
        val (justAfter, _) = PageTurnRenderer.computeDualFlipShadowWeights(0.51f)
        assertEquals(justBefore, justAfter, 0.0001f)
        assertTrue("Near 90° midpoint half-page shadow must be nearly zero, got $justBefore", justBefore < 0.07f)

        // 90° 中线极窄半页自适应降段，杜绝 8 条亚像素梯形打架闪烁
        assertEquals(1, PageTurnRenderer.computeDualCurveStripCount(6f))
        assertEquals(2, PageTurnRenderer.computeDualCurveStripCount(18f))
        assertEquals(4, PageTurnRenderer.computeDualCurveStripCount(40f))
        assertEquals(8, PageTurnRenderer.computeDualCurveStripCount(120f))
    }

    @Test
    fun resolveAmbientSkyGlow_isPureZeroColorCastAndV329MigrationClearsLegacyTint() {
        // 无论无彩色还是任意彩色强调色，均严守零蓝/黄撞色偏色
        for (accent in listOf(Color(0xFF1F2328), Color(0xFF2F6658), Color(0xFF4B5E73), Color(0xFFB33F34))) {
            val (lightPrimary, lightSecondary) = ReaderThemes.resolveAmbientSkyGlow(accent, isDark = false)
            assertEquals(lightPrimary.red, lightPrimary.green, 0.0001f)
            assertEquals(lightPrimary.green, lightPrimary.blue, 0.0001f)
            assertEquals(lightSecondary.red, lightSecondary.green, 0.0001f)
            assertEquals(lightSecondary.green, lightSecondary.blue, 0.0001f)
        }

        // 默认所有玻璃预设均关闭彩色染色光晕
        val def = ReaderConfig()
        assertEquals(false, def.ambientGlowEnabled)
        assertEquals(0f, def.ambientGlowStrength, 0.0001f)
        for (pid in listOf(
            GlassPresetProfiles.PRESET_CRYSTAL,
            GlassPresetProfiles.PRESET_BALANCED,
            GlassPresetProfiles.PRESET_LITE,
            GlassPresetProfiles.PRESET_PAPER
        )) {
            assertEquals(false, GlassPresetProfiles.defaultParamsFor(pid).ambientGlowEnabled)
        }

        // 老用户带旧 ambientGlowEnabled=true 升级后一次性收敛为纯净本色；迁移后再主动开启则永久保留
        val legacy = ReaderConfig(ambientGlowEnabled = true, ambientGlowStrength = 0.88f, pureBackgroundMigratedV329 = false)
        val migrated = ReaderPreferences.normalizeV329PureBackground(legacy)
        assertEquals(false, migrated.ambientGlowEnabled)
        assertEquals(true, migrated.pureBackgroundMigratedV329)

        val userReEnabled = migrated.copy(ambientGlowEnabled = true, ambientGlowStrength = 0.65f)
        val preserved = ReaderPreferences.normalizeV329PureBackground(userReEnabled)
        assertEquals(true, preserved.ambientGlowEnabled)
        assertEquals(0.65f, preserved.ambientGlowStrength, 0.0001f)
    }

    @Test
    fun computeTiltLightAngle_centersAtGoldenAngleAndHandlesFlatTabletAndRotation() {
        // 正常自然手持（ay=5.6f）：精准锚定 45° 黄金摄影天光角
        val upright = computeTiltLightAngle(ax = 0f, ay = 5.6f, az = 7.4f)
        assertEquals(GOLDEN_STATIC_LIGHT_ANGLE, upright, 0.001f)

        // 平板 / 手机完全平放桌面（ax=0, ay=0, az=9.8）：平滑回正 42° 黄金定格角，不再偏斜到 17°
        val flatOnDesk = computeTiltLightAngle(ax = 0f, ay = 0f, az = 9.8f)
        assertEquals(GOLDEN_STATIC_LIGHT_ANGLE, flatOnDesk, 0.001f)

        val tiltLeft = computeTiltLightAngle(ax = -5f, ay = 6.5f, az = 5.5f)
        val tiltRight = computeTiltLightAngle(ax = 5f, ay = 6.5f, az = 5.5f)
        assertTrue("Tilting left should shift highlight angle lower", tiltLeft < GOLDEN_STATIC_LIGHT_ANGLE)
        assertTrue("Tilting right should shift highlight angle higher", tiltRight > GOLDEN_STATIC_LIGHT_ANGLE)

        // 极端重力加速度也不越界 [-40..130]
        assertEquals(-40f, computeTiltLightAngle(ax = -20f, ay = -10f, az = 0f), 0.001f)
        assertEquals(130f, computeTiltLightAngle(ax = 20f, ay = 20f, az = 0f), 0.001f)

        // 4 方向屏幕旋转重力坐标重映射校验（平板横屏不反向）
        assertEquals(2f to 6f, remapGravityToDisplay(2f, 6f, Surface.ROTATION_0))
        assertEquals(-6f to 2f, remapGravityToDisplay(2f, 6f, Surface.ROTATION_90))
        assertEquals(-2f to -6f, remapGravityToDisplay(2f, 6f, Surface.ROTATION_180))
        assertEquals(6f to -2f, remapGravityToDisplay(2f, 6f, Surface.ROTATION_270))
    }

    @Test
    fun computeExactAccordionCushionPx_eliminatesInfiniteOverscrollOnTallOrLastGroup() {
        // 2712px 屏幕，顶栏 480px，底栏 420px -> 可视净高 1812px
        // 1. 最后一个矮大类展开后仅 700px -> 只补齐刚好贴顶的 1112px，绝不多出整屏空白
        assertEquals(
            1112,
            computeExactAccordionCushionPx(
                viewportHeightPx = 2712,
                beforePaddingPx = 480,
                afterPaddingPx = 420,
                targetAndBelowHeightPx = 700
            )
        )
        // 2. 最后一个大类展开后已满屏（2000px >= 1812px）-> 严格返回 0px，杜绝无限下滑！
        assertEquals(
            0,
            computeExactAccordionCushionPx(
                viewportHeightPx = 2712,
                beforePaddingPx = 480,
                afterPaddingPx = 420,
                targetAndBelowHeightPx = 2000
            )
        )
    }

    @Test
    fun coverBleedMood_preservesVibrantChromaOnLightAndDarkHeroCards() {
        // 鲜艳海洋蓝封面 -> 浅色溢彩色不再洗白到 0.96，保留充足彩度与鲜活感
        val lightMood = CoverPaletteExtractor.toMorandiMood(0xFF2B6CB0.toInt(), isDark = false)
        val (_, lightSat, lightVal) = CoverPaletteExtractor.rgbToHsvPure(
            lightMood.bleedPrimary.red,
            lightMood.bleedPrimary.green,
            lightMood.bleedPrimary.blue
        )
        assertTrue("Light hero bleed saturation should stay vibrant (>=0.36), got $lightSat", lightSat >= 0.36f)
        assertTrue("Light hero bleed value should stay airy without washing out white (<=0.88), got $lightVal", lightVal <= 0.88f)

        val darkMood = CoverPaletteExtractor.toMorandiMood(0xFF2B6CB0.toInt(), isDark = true)
        val (_, darkSat, _) = CoverPaletteExtractor.rgbToHsvPure(
            darkMood.bleedPrimary.red,
            darkMood.bleedPrimary.green,
            darkMood.bleedPrimary.blue
        )
        assertTrue("Dark hero bleed saturation should stay jewel-rich (>=0.45), got $darkSat", darkSat >= 0.45f)
    }

    @Test
    fun computeAccordionCollapseStartCushionPx_preventsTopSnapBackOnScrolledCollapse() {
        // 1. 列表未滚离顶部（首页第 1 组收起）：严格 0 托底
        assertEquals(
            0,
            computeAccordionCollapseStartCushionPx(
                viewportHeightPx = 2712,
                beforePaddingPx = 480,
                afterPaddingPx = 420,
                firstVisibleScrollOffsetPx = 0,
                keptFromFirstVisibleHeightPx = 900,
                existingSettledCushionPx = 0,
                scrolledPastTop = false
            )
        )

        // 2. 列表已滚离顶部，剪枝离屏重卡后剩余可见高度 1600px < 净高 1812px：补足 212px 确保剪枝帧 0px 跳变
        assertEquals(
            212,
            computeAccordionCollapseStartCushionPx(
                viewportHeightPx = 2712,
                beforePaddingPx = 480,
                afterPaddingPx = 420,
                firstVisibleScrollOffsetPx = 0,
                keptFromFirstVisibleHeightPx = 1600,
                existingSettledCushionPx = 0,
                scrolledPastTop = true
            )
        )

        // 3. 最后一个矮大类已有 settledCushionPx = 680px：不小于现有托底，确保从 1→0 连续平滑归零
        assertEquals(
            680,
            computeAccordionCollapseStartCushionPx(
                viewportHeightPx = 2712,
                beforePaddingPx = 480,
                afterPaddingPx = 420,
                firstVisibleScrollOffsetPx = 0,
                keptFromFirstVisibleHeightPx = 1700,
                existingSettledCushionPx = 680,
                scrolledPastTop = true
            )
        )
    }

    @Test
    fun spatialLightFieldAndCardGlint_differentiateByScreenPositionAndPresetTier() {
        val topAngle = computeSpatialGlassLightAngle(42f, centerX = 540f, centerY = 180f, viewportWidthPx = 1080f, viewportHeightPx = 2400f)
        val midAngle = computeSpatialGlassLightAngle(42f, centerX = 540f, centerY = 1200f, viewportWidthPx = 1080f, viewportHeightPx = 2400f)
        val botAngle = computeSpatialGlassLightAngle(42f, centerX = 540f, centerY = 2220f, viewportWidthPx = 1080f, viewportHeightPx = 2400f)
        assertTrue("Top/mid/bottom glass must have progressive spatial light angles", topAngle < midAngle && midAngle < botAngle)

        val leftCardAngle = computeSpatialGlassLightAngle(42f, centerX = 270f, centerY = 1200f, viewportWidthPx = 1080f, viewportHeightPx = 2400f)
        val rightCardAngle = computeSpatialGlassLightAngle(42f, centerX = 810f, centerY = 1200f, viewportWidthPx = 1080f, viewportHeightPx = 2400f)
        assertTrue("Left and right cards must differ in spatial angle", leftCardAngle != rightCardAngle)

        val topPhase = computeSpatialPhaseShift(540f, 180f, 1080f, 2400f)
        val botPhase = computeSpatialPhaseShift(540f, 2220f, 1080f, 2400f)
        assertTrue("Top and bottom chrome bars should have opposite spatial sweep phase", topPhase < 0f && botPhase > 0f)

        // 三档玻璃预设均享有梯度分明的内容卡转角聚光（均衡磨砂不再被误杀为 0）
        val crystal = ReaderConfig()
        val balanced = GlassPresetProfiles.switchPreset(crystal, GlassPresetProfiles.PRESET_BALANCED)
        val lite = GlassPresetProfiles.switchPreset(crystal, GlassPresetProfiles.PRESET_LITE)
        val paper = GlassPresetProfiles.switchPreset(crystal, GlassPresetProfiles.PRESET_PAPER)
        val eInk = crystal.copy(eInkFastMode = true)
        assertEquals(1.00f, resolveCardOpticalGlintIntensity(crystal), 0.001f)
        assertEquals(0.78f, resolveCardOpticalGlintIntensity(balanced), 0.001f)
        assertEquals(0.56f, resolveCardOpticalGlintIntensity(lite), 0.001f)
        assertEquals(0.00f, resolveCardOpticalGlintIntensity(paper), 0.001f)
        assertEquals(0.00f, resolveCardOpticalGlintIntensity(eInk), 0.001f)

        // 四重物理空间光场档位（柔和 / 标准 / 璀璨）与滚动视差强度严格单调响应
        val soft = crystal.copy(glassLightFieldTier = com.luminaread.app.data.prefs.GlassLightFieldTier.SOFT)
        val vivid = crystal.copy(glassLightFieldTier = com.luminaread.app.data.prefs.GlassLightFieldTier.VIVID)
        assertTrue(resolveCardOpticalGlintIntensity(soft) < resolveCardOpticalGlintIntensity(crystal))
        assertTrue(resolveCardOpticalGlintIntensity(crystal) < resolveCardOpticalGlintIntensity(vivid))

        val zeroParallax = computeSpatialGlassLightAngle(42f, 540f, 180f, 1080f, 2400f, parallaxStrength = 0f)
        assertEquals(42f, zeroParallax, 0.001f)
    }

    @Test
    fun settingsSubPages_coverAllFiveCategoriesWithoutOrphans() {
        val pages = com.luminaread.app.ui.settings.SettingsSubPage.entries
        assertEquals(14, pages.size)
        val categories = pages.map { it.categoryName }.toSet()
        assertEquals(setOf("APPEARANCE", "READING", "TTS", "AI_COMPANION", "SYSTEM"), categories)
    }
}
