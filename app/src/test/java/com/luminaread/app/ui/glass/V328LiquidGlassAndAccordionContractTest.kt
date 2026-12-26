package com.luminaread.app.ui.glass

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.GlassPresetProfiles
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.settings.SettingsAccordionGroupMeta
import com.luminaread.app.ui.settings.computeAccordionHeaderLazyIndex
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
}
