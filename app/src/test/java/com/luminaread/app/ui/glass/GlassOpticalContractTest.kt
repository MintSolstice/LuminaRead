package com.luminaread.app.ui.glass

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.ControlSurfaceStyle
import com.luminaread.app.data.prefs.CornerRadiusStyle
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.theme.AccentPresets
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
                    assertFalse(
                        "highlight AGSL pass must be disabled over reader text to guarantee zero jitter (mode=$mode, lens=$lensEnabled)",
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
            assertFalse("PureFrost must disable AGSL highlight for tier=$tier to guarantee zero jitter", purePlan.enableHighlight)
        }
    }

    @Test
    fun resolveAgslTintAlpha_defaultConfigMatchesCrystalRangesForNonReaderTiers() {
        val defaultConfig = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR)
        for (isDark in listOf(false, true)) {
            val chromeAlpha = resolveAgslTintAlpha(GlassTier.CHROME, isDark, pureFrostOnText = false, config = defaultConfig)
            val sheetAlpha = resolveAgslTintAlpha(GlassTier.SHEET, isDark, pureFrostOnText = false, config = defaultConfig)
            val pillAlpha = resolveAgslTintAlpha(GlassTier.PILL, isDark, pureFrostOnText = false, config = defaultConfig)

            assertTrue("CHROME tint alpha=$chromeAlpha out of 0.42..0.48 (isDark=$isDark)", chromeAlpha in 0.42f..0.48f)
            assertTrue("SHEET tint alpha=$sheetAlpha out of 0.48..0.56 (isDark=$isDark)", sheetAlpha in 0.48f..0.56f)
            assertTrue("PILL tint alpha=$pillAlpha out of 0.36..0.42 (isDark=$isDark)", pillAlpha in 0.36f..0.42f)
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
        assertEquals(0.5.dp, darkPureFrost.width)
        assertTrue("Dark PureFrost highlight alpha must be softened <= 0.12f", darkPureFrost.alpha <= 0.12f)
        assertEquals(0.dp, lightChrome.blurRadius)
        assertEquals(0.dp, darkChrome.blurRadius)
        assertEquals(0.dp, lightPureFrost.blurRadius)
        assertEquals(0.dp, darkPureFrost.blurRadius)
    }

    @Test
    fun resolveOverlayGlassAlpha_boundsHighOpacityAntiBleedAndFallsBackToOpaqueOnPaperOrEInk() {
        val liquidMin = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR, glassOpacity = 0.18f)
        val liquidMax = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR, glassOpacity = 0.90f)
        val lightLow = resolveOverlayGlassAlpha(liquidMin, isDark = false)
        val lightHigh = resolveOverlayGlassAlpha(liquidMax, isDark = false)
        assertTrue("Light overlay low=$lightLow should be >= 0.97f to prevent bleed-through", lightLow in 0.97f..0.99f)
        assertTrue("Light overlay high=$lightHigh should be >= 0.97f to prevent bleed-through", lightHigh in 0.97f..0.99f)
        assertTrue("higher glassOpacity should yield >= alpha", lightHigh >= lightLow)

        val darkLow = resolveOverlayGlassAlpha(liquidMin, isDark = true)
        val darkHigh = resolveOverlayGlassAlpha(liquidMax, isDark = true)
        assertTrue("Dark overlay low=$darkLow should be >= 0.96f to prevent bleed-through", darkLow in 0.96f..0.99f)
        assertTrue("Dark overlay high=$darkHigh should be >= 0.96f to prevent bleed-through", darkHigh in 0.96f..0.99f)
        assertTrue("higher glassOpacity should yield >= alpha", darkHigh >= darkLow)

        assertEquals(1f, resolveOverlayGlassAlpha(ReaderConfig(glassMode = GlassMode.PURE_PAPER), isDark = false), 0.0001f)
        assertEquals(1f, resolveOverlayGlassAlpha(ReaderConfig(eInkFastMode = true), isDark = true), 0.0001f)
    }

    @Test
    fun luminaShapeContract_returnsHardwareRoundedAndCapsuleShapes() {
        assertEquals(CircleShape, luminaCapsuleShape())
        assertEquals(CircleShape, luminaShape(999.dp))
        assertTrue(luminaShape(16.dp) is RoundedCornerShape)
        assertTrue(luminaShape(12.dp, 12.dp, 0.dp, 0.dp) is RoundedCornerShape)
        assertEquals(CircleShape, luminaTierShape(GlassTier.PILL, CornerRadiusStyle.SOFT))
        assertEquals(CircleShape, luminaTierShape(GlassTier.PILL, CornerRadiusStyle.STANDARD))
        val sharpPill = luminaTierShape(GlassTier.PILL, CornerRadiusStyle.SHARP)
        assertNotEquals(CircleShape, sharpPill)
        assertTrue(sharpPill is RoundedCornerShape)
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

    @Test
    fun readerConfig_defaultsToFloatingWhiteAndSmartCoverFramingFalse() {
        val defaults = ReaderConfig()
        assertEquals(ControlSurfaceStyle.FLOATING_WHITE, defaults.controlSurfaceStyle)
        assertFalse("smartCoverFraming must default to false to avoid shrinking local book covers", defaults.smartCoverFraming)
        assertEquals("留白浮片", ControlSurfaceStyle.FLOATING_WHITE.label)
        assertEquals("轻彩琉璃", ControlSurfaceStyle.TINTED_GLAZE.label)
    }

    @Test
    fun saturatedGlaze_eliminatesPlasticWhiteSpecularAcrossLightAndDarkModes() {
        val config = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR)
        for (preset in AccentPresets.all) {
            for (isDark in listOf(false, true)) {
                val style = AccentGlazeTokens.saturated(preset.colorFor(isDark), isDark = isDark, config = config)
                assertEquals(
                    "Saturated glaze must not use legacy white plastic specular (preset=${preset.id}, isDark=$isDark)",
                    SolidColor(Color.Transparent),
                    style.specularBrush
                )
            }
        }
    }

    @Test
    fun dualControlSurfaceStyle_segmentedThumb_matchesFloatingWhiteAndTintedGlazeContracts() {
        val floatingConfig = ReaderConfig(
            glassMode = GlassMode.LIQUID_BLUR,
            controlSurfaceStyle = ControlSurfaceStyle.FLOATING_WHITE
        )
        val glazedConfig = ReaderConfig(
            glassMode = GlassMode.LIQUID_BLUR,
            controlSurfaceStyle = ControlSurfaceStyle.TINTED_GLAZE
        )

        val lightFloating = AccentGlazeTokens.segmentedThumb(
            accent = Color(0xFF1C1C1E),
            textPrimary = Color(0xFF1F2328),
            isDark = false,
            config = floatingConfig,
            surfaceColor = Color(0xFFF6F5F2)
        )
        assertEquals(SolidColor(Color.White), lightFloating.fillBrush)
        assertEquals(SolidColor(Color.Transparent), lightFloating.specularBrush)
        assertTrue(ReaderThemes.contrastRatio(lightFloating.contentColor, Color.White) >= 12.0f)

        val darkFloating = AccentGlazeTokens.segmentedThumb(
            accent = Color(0xFF6BC7AE),
            textPrimary = Color(0xFFD3DCE6),
            isDark = true,
            config = floatingConfig,
            surfaceColor = Color(0xFF181B20)
        )
        assertEquals(SolidColor(Color(0xFF2C313A)), darkFloating.fillBrush)
        assertEquals(SolidColor(Color.Transparent), darkFloating.specularBrush)
        assertTrue(ReaderThemes.contrastRatio(darkFloating.contentColor, Color(0xFF2C313A)) >= 10.0f)

        for (preset in AccentPresets.all) {
            val lightGlaze = AccentGlazeTokens.segmentedThumb(
                accent = preset.lightColor,
                textPrimary = Color(0xFF1F2328),
                isDark = false,
                config = glazedConfig,
                surfaceColor = Color(0xFFF6F5F2)
            )
            assertEquals(SolidColor(Color.Transparent), lightGlaze.specularBrush)
            val fillLight = (lightGlaze.fillBrush as SolidColor).value
            val bgLight = lerp(Color(0xFFF6F5F2), fillLight.copy(alpha = 1f), fillLight.alpha)
            assertTrue(
                "Tinted glaze light segmented contrast too low for ${preset.id}",
                ReaderThemes.contrastRatio(lightGlaze.contentColor, bgLight) >= 4.5f
            )

            val darkGlaze = AccentGlazeTokens.segmentedThumb(
                accent = preset.darkColor,
                textPrimary = Color(0xFFD3DCE6),
                isDark = true,
                config = glazedConfig,
                surfaceColor = Color(0xFF181B20)
            )
            assertEquals(SolidColor(Color.Transparent), darkGlaze.specularBrush)
            val fillDark = (darkGlaze.fillBrush as SolidColor).value
            val bgDark = lerp(Color(0xFF181B20), fillDark.copy(alpha = 1f), fillDark.alpha)
            assertTrue(
                "Tinted glaze dark segmented contrast too low for ${preset.id}",
                ReaderThemes.contrastRatio(darkGlaze.contentColor, bgDark) >= 4.5f
            )
        }
    }

    @Test
    fun dualControlSurfaceStyle_selectedPillAndNavigation_protectContrastWithoutHarshBorders() {
        val floatingConfig = ReaderConfig(
            glassMode = GlassMode.LIQUID_BLUR,
            controlSurfaceStyle = ControlSurfaceStyle.FLOATING_WHITE
        )
        val glazedConfig = ReaderConfig(
            glassMode = GlassMode.LIQUID_BLUR,
            controlSurfaceStyle = ControlSurfaceStyle.TINTED_GLAZE
        )

        // 浅色留白浮片底部导航水滴：纯白无外圈灰黑粗线，激活色保持高对比
        val lightFloatingNav = AccentGlazeTokens.navigation(
            accent = Color(0xFF2F6658),
            textPrimary = Color(0xFF1F2328),
            isDark = false,
            config = floatingConfig,
            surfaceColor = Color(0xFFF6F5F2)
        )
        assertEquals(SolidColor(Color.Transparent), lightFloatingNav.borderBrush)
        assertTrue(ReaderThemes.contrastRatio(lightFloatingNav.contentColor, Color.White) >= 4.5f)

        // 深色留白浮片底部导航水滴：White 0.11f 微透深炭胶囊
        val darkFloatingNav = AccentGlazeTokens.navigation(
            accent = Color(0xFF6BC7AE),
            textPrimary = Color(0xFFD3DCE6),
            isDark = true,
            config = floatingConfig,
            surfaceColor = Color(0xFF181B20)
        )
        val darkNavFill = (darkFloatingNav.fillBrush as SolidColor).value
        assertEquals(0.11f, darkNavFill.alpha, 0.001f)
        assertTrue(
            ReaderThemes.contrastRatio(
                darkFloatingNav.contentColor,
                lerp(Color(0xFF181B20), Color.White, 0.11f)
            ) >= 4.5f
        )

        // 轻彩琉璃底部导航水滴：14%~18% 透亮强调色水滴 + 清晰对比度
        val lightGlazedNav = AccentGlazeTokens.navigation(
            accent = Color(0xFF2F6658),
            textPrimary = Color(0xFF1F2328),
            isDark = false,
            config = glazedConfig,
            surfaceColor = Color(0xFFF6F5F2)
        )
        val lightGlazeAlpha = (lightGlazedNav.fillBrush as SolidColor).value.alpha
        assertTrue("Light tinted nav alpha=$lightGlazeAlpha out of 0.14..0.18", lightGlazeAlpha in 0.14f..0.18f)

        val darkGlazedNav = AccentGlazeTokens.navigation(
            accent = Color(0xFF6BC7AE),
            textPrimary = Color(0xFFD3DCE6),
            isDark = true,
            config = glazedConfig,
            surfaceColor = Color(0xFF181B20)
        )
        val darkGlazeAlpha = (darkGlazedNav.fillBrush as SolidColor).value.alpha
        assertTrue("Dark tinted nav alpha=$darkGlazeAlpha out of 0.14..0.18", darkGlazeAlpha in 0.14f..0.18f)

        // 选中胶囊双流派均具备高对比与零塑料反光
        for (style in ControlSurfaceStyle.entries) {
            val cfg = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR, controlSurfaceStyle = style)
            for (preset in AccentPresets.all) {
                val lp = AccentGlazeTokens.selectedPill(preset.lightColor, Color(0xFF1F2328), isDark = false, config = cfg, surfaceColor = Color(0xFFF6F5F2))
                val lFill = (lp.fillBrush as SolidColor).value
                val lBg = lerp(Color(0xFFF6F5F2), lFill.copy(alpha = 1f), lFill.alpha)
                assertEquals(SolidColor(Color.Transparent), lp.specularBrush)
                assertTrue("Selected pill light contrast failed for ${preset.id}/$style", ReaderThemes.contrastRatio(lp.contentColor, lBg) >= 4.5f)

                val dp = AccentGlazeTokens.selectedPill(preset.darkColor, Color(0xFFD3DCE6), isDark = true, config = cfg, surfaceColor = Color(0xFF181B20))
                val dFill = (dp.fillBrush as SolidColor).value
                val dBg = lerp(Color(0xFF181B20), dFill.copy(alpha = 1f), dFill.alpha)
                assertEquals(SolidColor(Color.Transparent), dp.specularBrush)
                assertTrue("Selected pill dark contrast failed for ${preset.id}/$style", ReaderThemes.contrastRatio(dp.contentColor, dBg) >= 4.5f)
            }
        }
    }
}
