package com.luminaread.app.ui.glass

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousCapsule
import com.kyant.capsule.ContinuousRoundedRectangle
import com.luminaread.app.data.prefs.CornerRadiusStyle
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.theme.ReaderThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassOpticalContractTest {

    @Test
    fun resolveGlassOpticalPlan_pureFrostOnText_enforcesZeroJitterRedlineAcrossAllModes() {
        val blurSamples = listOf(0f, 4f, 6f, 8f, 16f, 32f, 48f)
        for (mode in GlassMode.entries) {
            for (lensEnabled in listOf(true, false)) {
                for (blurDp in blurSamples) {
                    val config = ReaderConfig(
                        glassMode = mode,
                        glassLensEnabled = lensEnabled,
                        glassBlurDp = blurDp
                    )
                    val plan = resolveGlassOpticalPlan(config = config, pureFrostOnText = true)

                    assertFalse(
                        "vibrancy must be disabled over reader text (mode=$mode, lens=$lensEnabled)",
                        plan.enableVibrancy
                    )
                    assertFalse(
                        "lens refraction must be disabled over reader text to guarantee zero text jitter (mode=$mode, lens=$lensEnabled)",
                        plan.enableLens
                    )
                    assertTrue(
                        "highlight rim must stay enabled over reader text for crystal clarity (mode=$mode, lens=$lensEnabled)",
                        plan.enableHighlight
                    )
                    val expectedBlur = maxOf(blurDp, 8f).coerceIn(4f, 32f)
                    assertEquals(expectedBlur, plan.effectiveBlurDp, 0.0001f)
                }
            }
        }
    }

    @Test
    fun resolveGlassOpticalPlan_nonPureFrost_respectsLensSettingAndClampsBlur() {
        val blurSamples = listOf(1f, 4f, 12f, 32f, 60f)
        for (mode in GlassMode.entries) {
            for (lensEnabled in listOf(true, false)) {
                for (blurDp in blurSamples) {
                    val config = ReaderConfig(
                        glassMode = mode,
                        glassLensEnabled = lensEnabled,
                        glassBlurDp = blurDp
                    )
                    val plan = resolveGlassOpticalPlan(config = config, pureFrostOnText = false)

                    assertTrue(plan.enableVibrancy)
                    assertEquals(lensEnabled, plan.enableLens)
                    assertEquals(lensEnabled, plan.enableHighlight)
                    assertEquals(blurDp.coerceIn(4f, 32f), plan.effectiveBlurDp, 0.0001f)
                }
            }
        }
    }

    @Test
    fun saturatedContentColor_handlesPureWhitePureBlackAndAllAccentPresetsWithHighContrast() {
        // 极端纯白与墨黑校验
        val onPureWhite = AccentGlazeTokens.saturatedContentColor(Color.White)
        assertEquals(Color(0xFF18181B), onPureWhite)
        assertTrue(ReaderThemes.contrastRatio(onPureWhite, Color.White) >= 15.0f)

        val onPureBlack = AccentGlazeTokens.saturatedContentColor(Color.Black)
        assertEquals(Color(0xFFFDFDFD), onPureBlack)
        assertTrue(ReaderThemes.contrastRatio(onPureBlack, Color.Black) >= 15.0f)

        val namedAccents = ReaderThemes.AccentPresets.map { preset ->
            preset to preset.color
        }
        assertTrue("Expected at least 12 named accent presets", namedAccents.size >= 12)

        for ((preset, accentColor) in namedAccents) {
            val fg = AccentGlazeTokens.saturatedContentColor(accentColor)
            val ratio = ReaderThemes.contrastRatio(fg, accentColor)
            assertTrue(
                "Accent ${preset.id}(${preset.hex}) contrast=$ratio is below WCAG AA UI threshold 3.5:1",
                ratio >= 3.5f
            )
            if (preset.id == "pure_white") {
                assertEquals(Color(0xFF18181B), fg)
                assertTrue("pure_white contrast=$ratio should exceed 14:1", ratio >= 14.0f)
            }
            if (preset.id == "pure_black") {
                assertEquals(Color(0xFFFDFDFD), fg)
                assertTrue("pure_black contrast=$ratio should exceed 14:1", ratio >= 14.0f)
            }
        }
    }

    @Test
    fun accentGlazeTokens_respectsPurePaperAndEInkDegradation() {
        val purePaperConfig = ReaderConfig(glassMode = GlassMode.PURE_PAPER, eInkFastMode = false)
        val eInkConfig = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR, eInkFastMode = true)
        val liquidConfig = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR, eInkFastMode = false)

        val sampleAccent = Color(0xFF3E6B5E)

        val pureSat = AccentGlazeTokens.saturated(sampleAccent, isDark = false, config = purePaperConfig)
        assertEquals(0.dp, pureSat.shadowElevation)
        assertTrue(pureSat.fillBrush is SolidColor)
        assertTrue(pureSat.specularBrush is SolidColor)

        val eInkSat = AccentGlazeTokens.saturated(sampleAccent, isDark = false, config = eInkConfig)
        assertEquals(0.dp, eInkSat.shadowElevation)
        assertTrue(eInkSat.fillBrush is SolidColor)
        assertTrue(eInkSat.specularBrush is SolidColor)

        val liquidSat = AccentGlazeTokens.saturated(sampleAccent, isDark = false, config = liquidConfig)
        assertTrue(liquidSat.shadowElevation > 0.dp)

        val eInkNav = AccentGlazeTokens.navigation(
            accent = sampleAccent,
            textPrimary = Color(0xFF1F2328),
            isDark = false,
            config = eInkConfig
        )
        assertEquals(0.dp, eInkNav.shadowElevation)
        assertTrue(eInkNav.fillBrush is SolidColor)
    }

    @Test
    fun navigationStyle_protectsContrastOnLightAndDarkSurfacesForAllAccents() {
        val config = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR)
        val namedAccents = ReaderThemes.AccentPresets.map { it.color }

        for (accent in namedAccents) {
            val lightNav = AccentGlazeTokens.navigation(
                accent = accent,
                textPrimary = Color(0xFF1F2328),
                isDark = false,
                config = config
            )
            assertTrue(lightNav.contentColor.alpha >= 0.99f)

            val darkNav = AccentGlazeTokens.navigation(
                accent = accent,
                textPrimary = Color(0xFFD3DCE6),
                isDark = true,
                config = config
            )
            assertTrue(darkNav.contentColor.alpha >= 0.99f)
        }
    }

    @Test
    fun resolveGlassOpticalPlan_tierMatrixSeparatesPillChromeSheetAndEnforcesPureFrostAcrossAllTiers() {
        val config = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR, glassLensEnabled = true, glassBlurDp = 22f)

        val pillPlan = resolveGlassOpticalPlan(config, pureFrostOnText = false, tier = GlassTier.PILL)
        val chromePlan = resolveGlassOpticalPlan(config, pureFrostOnText = false, tier = GlassTier.CHROME)
        val sheetPlan = resolveGlassOpticalPlan(config, pureFrostOnText = false, tier = GlassTier.SHEET)

        assertEquals(22f * 0.65f, pillPlan.effectiveBlurDp, 0.01f)
        assertEquals(22f, chromePlan.effectiveBlurDp, 0.01f)
        assertEquals(22f * 1.25f, sheetPlan.effectiveBlurDp, 0.01f)
        assertTrue(pillPlan.effectiveBlurDp < chromePlan.effectiveBlurDp)
        assertTrue(chromePlan.effectiveBlurDp < sheetPlan.effectiveBlurDp)

        for (tier in GlassTier.entries) {
            val purePlan = resolveGlassOpticalPlan(config, pureFrostOnText = true, tier = tier)
            assertFalse("PureFrost must forbid vibrancy for tier=$tier", purePlan.enableVibrancy)
            assertFalse("PureFrost must forbid lens for tier=$tier", purePlan.enableLens)
            assertTrue("PureFrost must retain highlight for tier=$tier", purePlan.enableHighlight)
        }
    }

    @Test
    fun resolveAgslTintAlpha_defaultConfigMatchesCrystalRangesForNonReaderTiers() {
        val defaultConfig = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR)
        for (isDark in listOf(false, true)) {
            val chromeAlpha = resolveAgslTintAlpha(GlassTier.CHROME, isDark, pureFrostOnText = false, config = defaultConfig)
            val sheetAlpha = resolveAgslTintAlpha(GlassTier.SHEET, isDark, pureFrostOnText = false, config = defaultConfig)
            val pillAlpha = resolveAgslTintAlpha(GlassTier.PILL, isDark, pureFrostOnText = false, config = defaultConfig)

            assertTrue("CHROME tint alpha=$chromeAlpha out of 0.28..0.34 (isDark=$isDark)", chromeAlpha in 0.28f..0.34f)
            assertTrue("SHEET tint alpha=$sheetAlpha out of 0.36..0.44 (isDark=$isDark)", sheetAlpha in 0.36f..0.44f)
            assertTrue("PILL tint alpha=$pillAlpha out of 0.22..0.30 (isDark=$isDark)", pillAlpha in 0.22f..0.30f)
        }
    }

    @Test
    fun resolveGlassHighlight_customizesByDarkModeAndPureFrost() {
        val lightChrome = resolveGlassHighlight(GlassTier.CHROME, isDark = false, pureFrostOnText = false)
        val darkChrome = resolveGlassHighlight(GlassTier.CHROME, isDark = true, pureFrostOnText = false)
        val lightPureFrost = resolveGlassHighlight(GlassTier.CHROME, isDark = false, pureFrostOnText = true)
        val darkPureFrost = resolveGlassHighlight(GlassTier.CHROME, isDark = true, pureFrostOnText = true)

        assertNotEquals(lightChrome, darkChrome)
        assertNotEquals(lightPureFrost, darkPureFrost)
        assertEquals(0.75.dp, lightPureFrost.width)
    }

    @Test
    fun resolveOverlayGlassAlpha_boundsGlassAndFallsBackToOpaqueOnPaperOrEInk() {
        val liquidMin = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR, glassOpacity = 0.18f)
        val liquidMax = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR, glassOpacity = 0.90f)
        for (isDark in listOf(false, true)) {
            val low = resolveOverlayGlassAlpha(liquidMin, isDark)
            val high = resolveOverlayGlassAlpha(liquidMax, isDark)
            assertTrue("low=$low should be in 0.78..0.86", low in 0.78f..0.86f)
            assertTrue("high=$high should be in 0.78..0.86", high in 0.78f..0.86f)
            assertTrue("higher glassOpacity should yield >= alpha", high >= low)
        }
        assertEquals(1f, resolveOverlayGlassAlpha(ReaderConfig(glassMode = GlassMode.PURE_PAPER), isDark = false), 0.0001f)
        assertEquals(1f, resolveOverlayGlassAlpha(ReaderConfig(eInkFastMode = true), isDark = true), 0.0001f)
    }

    @Test
    fun luminaShapeContract_returnsContinuousSuperellipseAndCapsuleShapes() {
        assertTrue(luminaCapsuleShape() == ContinuousCapsule)
        assertTrue(luminaShape(999.dp) == ContinuousCapsule)
        assertTrue(luminaShape(16.dp) is ContinuousRoundedRectangle)
        assertTrue(luminaShape(12.dp, 12.dp, 0.dp, 0.dp) is ContinuousRoundedRectangle)
        assertEquals(ContinuousCapsule, luminaTierShape(GlassTier.PILL, CornerRadiusStyle.SOFT))
        assertEquals(ContinuousCapsule, luminaTierShape(GlassTier.PILL, CornerRadiusStyle.STANDARD))
        assertNotEquals(ContinuousCapsule, luminaTierShape(GlassTier.PILL, CornerRadiusStyle.SHARP))
    }

    @Test
    fun navigationStyle_handlesSamePolarityExtremeAccentsWithSurfaceColor() {
        val config = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR)

        // 浅底 + 雪白强调色：必须高对比深墨文字，绝不白字撞白底
        val lightOnLight = AccentGlazeTokens.navigation(
            accent = Color(0xFFF5F5F7),
            textPrimary = Color(0xFF1F2328),
            isDark = false,
            config = config,
            surfaceColor = Color(0xFFFFFFFF)
        )
        assertTrue(
            "Light surface + pure white accent must use dark legible content color",
            ReaderThemes.contrastRatio(lightOnLight.contentColor, Color(0xFFFFFFFF)) >= 4.5f
        )

        // 深底 + 墨黑强调色：必须高对比亮白文字，绝不黑字撞黑底
        val darkOnDark = AccentGlazeTokens.navigation(
            accent = Color(0xFF1C1C1E),
            textPrimary = Color(0xFFBFBDBA),
            isDark = true,
            config = config,
            surfaceColor = Color(0xFF0E0F11)
        )
        assertTrue(
            "Dark surface + pure black accent must use bright legible content color",
            ReaderThemes.contrastRatio(darkOnDark.contentColor, Color(0xFF0E0F11)) >= 4.5f
        )
    }
}
