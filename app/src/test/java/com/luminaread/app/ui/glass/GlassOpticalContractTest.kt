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
        // 默认配置即原生清透水晶（8% / 5dp）：非阅读器悬浮底栏真实清透，阅读器 PureFrost 严格守住 >= 0.32f 防透字红线
        val defaultConfig = ReaderConfig()
        assertEquals(GlassMode.LIQUID_BLUR, defaultConfig.glassMode)
        assertEquals(0.08f, defaultConfig.glassOpacity, 0.0001f)
        assertEquals(5f, defaultConfig.glassBlurDp, 0.0001f)
        assertTrue(resolveAgslTintAlpha(GlassTier.CHROME, isDark = false, pureFrostOnText = false, config = defaultConfig) in 0.06f..0.12f)
        assertTrue(resolveAgslTintAlpha(GlassTier.CHROME, isDark = true, pureFrostOnText = false, config = defaultConfig) in 0.08f..0.14f)
        assertTrue(resolveAgslTintAlpha(GlassTier.CHROME, isDark = false, pureFrostOnText = true, config = defaultConfig) >= 0.32f)
        assertTrue(resolveAgslTintAlpha(GlassTier.CHROME, isDark = true, pureFrostOnText = true, config = defaultConfig) >= 0.34f)

        // 均衡磨砂原厂默认（42% / 12dp）：温润磨砂区间
        val balancedConfig = com.luminaread.app.data.prefs.GlassPresetProfiles.switchPreset(
            defaultConfig,
            com.luminaread.app.data.prefs.GlassPresetProfiles.PRESET_BALANCED
        )
        for (isDark in listOf(false, true)) {
            val chromeAlpha = resolveAgslTintAlpha(GlassTier.CHROME, isDark, pureFrostOnText = false, config = balancedConfig)
            val sheetAlpha = resolveAgslTintAlpha(GlassTier.SHEET, isDark, pureFrostOnText = false, config = balancedConfig)
            val pillAlpha = resolveAgslTintAlpha(GlassTier.PILL, isDark, pureFrostOnText = false, config = balancedConfig)
            assertTrue("Balanced CHROME tint alpha=$chromeAlpha out of 0.26..0.38 (isDark=$isDark)", chromeAlpha in 0.26f..0.38f)
            assertTrue("Balanced SHEET tint alpha=$sheetAlpha out of 0.46..0.56 (isDark=$isDark)", sheetAlpha in 0.46f..0.56f)
            assertTrue("Balanced PILL tint alpha=$pillAlpha out of 0.34..0.44 (isDark=$isDark)", pillAlpha in 0.34f..0.44f)
        }

        // 全站卡片四档通透度单调递进：清透水晶 < 均衡磨砂 < 纯纸面(1.0)
        val paperConfig = com.luminaread.app.data.prefs.GlassPresetProfiles.switchPreset(
            defaultConfig,
            com.luminaread.app.data.prefs.GlassPresetProfiles.PRESET_PAPER
        )
        for (isDark in listOf(false, true)) {
            val crystalCard = resolveCardSurfaceAlpha(defaultConfig, isDark)
            val balancedCard = resolveCardSurfaceAlpha(balancedConfig, isDark)
            val paperCard = resolveCardSurfaceAlpha(paperConfig, isDark)
            assertTrue("Card alpha crystal=$crystalCard should be < balanced=$balancedCard (isDark=$isDark)", crystalCard < balancedCard)
            assertTrue("Card alpha balanced=$balancedCard should be < paper=$paperCard (isDark=$isDark)", balancedCard < paperCard)
            assertEquals(1f, paperCard, 0.0001f)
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
        val purePaperFloatingConfig = ReaderConfig(
            glassMode = GlassMode.PURE_PAPER,
            controlSurfaceStyle = ControlSurfaceStyle.FLOATING_WHITE
        )
        val glazedConfig = ReaderConfig(
            glassMode = GlassMode.LIQUID_BLUR,
            controlSurfaceStyle = ControlSurfaceStyle.TINTED_GLAZE
        )

        // v3.2.7 玻璃态留白浮片：苹果液态水滴晶面渐变 + 顶部镜光弧面（非 Transparent）+ 立体光学棱边 + 高对比字色
        val lightFloating = AccentGlazeTokens.segmentedThumb(
            accent = Color(0xFF1C1C1E),
            textPrimary = Color(0xFF1F2328),
            isDark = false,
            config = floatingConfig,
            surfaceColor = Color(0xFFF6F5F2)
        )
        assertFalse("Glass mode floating thumb should use luminous gradient instead of flat SolidColor", lightFloating.fillBrush is SolidColor)
        assertFalse("Glass mode floating thumb should use optical rim gradient", lightFloating.borderBrush is SolidColor)
        assertFalse("Glass mode floating thumb should render specular sheen", lightFloating.specularBrush == SolidColor(Color.Transparent))
        assertTrue(ReaderThemes.contrastRatio(lightFloating.contentColor, Color(0xFFF6F5F2)) >= 12.0f)

        val darkFloating = AccentGlazeTokens.segmentedThumb(
            accent = Color(0xFF6BC7AE),
            textPrimary = Color(0xFFD3DCE6),
            isDark = true,
            config = floatingConfig,
            surfaceColor = Color(0xFF181B20)
        )
        assertFalse("Dark glass floating thumb should use obsidian crystal gradient", darkFloating.fillBrush is SolidColor)
        assertFalse("Dark glass floating thumb should render specular sheen", darkFloating.specularBrush == SolidColor(Color.Transparent))
        assertTrue(ReaderThemes.contrastRatio(darkFloating.contentColor, Color(0xFF2B313B)) >= 10.0f)

        // 纯纸面退化为 SolidColor + 0dp 阴影 + 零镜光
        val paperFloating = AccentGlazeTokens.segmentedThumb(
            accent = Color(0xFF2F6658),
            textPrimary = Color(0xFF1F2328),
            isDark = false,
            config = purePaperFloatingConfig,
            surfaceColor = Color(0xFFF6F5F2)
        )
        assertTrue(paperFloating.fillBrush is SolidColor)
        assertEquals(SolidColor(Color.Transparent), paperFloating.specularBrush)
        assertEquals(0.dp, paperFloating.shadowElevation)

        for (preset in AccentPresets.all) {
            val lightGlaze = AccentGlazeTokens.segmentedThumb(
                accent = preset.lightColor,
                textPrimary = Color(0xFF1F2328),
                isDark = false,
                config = glazedConfig,
                surfaceColor = Color(0xFFF6F5F2)
            )
            assertFalse("Tinted glaze light segmented should use volumetric gradient", lightGlaze.fillBrush is SolidColor)
            assertFalse("Tinted glaze light segmented should render specular sheen", lightGlaze.specularBrush == SolidColor(Color.Transparent))
            val bgLight = lerp(Color(0xFFF6F5F2), preset.lightColor, 0.25f)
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
            assertFalse("Tinted glaze dark segmented should use volumetric gradient", darkGlaze.fillBrush is SolidColor)
            assertFalse("Tinted glaze dark segmented should render specular sheen", darkGlaze.specularBrush == SolidColor(Color.Transparent))
            val bgDark = lerp(Color(0xFF181B20), preset.darkColor, 0.28f)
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

        // 浅色留白浮片底部导航水滴：苹果液态晶瓷水滴（垂直透感渐变 + 顶白底柔立体棱边）
        val lightFloatingNav = AccentGlazeTokens.navigation(
            accent = Color(0xFF2F6658),
            textPrimary = Color(0xFF1F2328),
            isDark = false,
            config = floatingConfig,
            surfaceColor = Color(0xFFF6F5F2)
        )
        assertFalse("Light glass nav thumb should use luminous droplet gradient", lightFloatingNav.fillBrush is SolidColor)
        assertFalse("Light glass nav thumb should use vertical rim highlight", lightFloatingNav.borderBrush is SolidColor)
        assertTrue(ReaderThemes.contrastRatio(lightFloatingNav.contentColor, lerp(Color(0xFFF6F5F2), Color.White, 0.68f)) >= 4.5f)

        // 深色留白浮片底部导航水滴：深邃黑曜晶面渐变 + 顶部冷光棱线
        val darkFloatingNav = AccentGlazeTokens.navigation(
            accent = Color(0xFF6BC7AE),
            textPrimary = Color(0xFFD3DCE6),
            isDark = true,
            config = floatingConfig,
            surfaceColor = Color(0xFF181B20)
        )
        assertFalse("Dark glass nav thumb should use obsidian gradient", darkFloatingNav.fillBrush is SolidColor)
        assertTrue(
            ReaderThemes.contrastRatio(
                darkFloatingNav.contentColor,
                lerp(Color(0xFF181B20), Color.White, 0.145f)
            ) >= 4.5f
        )

        // 轻彩琉璃底部导航水滴：立体沁彩三段渐变 + 镜光弧面 + 柔化菲涅尔边
        val lightGlazedNav = AccentGlazeTokens.navigation(
            accent = Color(0xFF2F6658),
            textPrimary = Color(0xFF1F2328),
            isDark = false,
            config = glazedConfig,
            surfaceColor = Color(0xFFF6F5F2)
        )
        assertFalse("Light tinted nav should use volumetric gradient", lightGlazedNav.fillBrush is SolidColor)
        assertFalse("Light tinted nav should render specular sheen", lightGlazedNav.specularBrush == SolidColor(Color.Transparent))
        assertFalse("Light tinted nav should use Fresnel gradient rim", lightGlazedNav.borderBrush is SolidColor)

        val darkGlazedNav = AccentGlazeTokens.navigation(
            accent = Color(0xFF6BC7AE),
            textPrimary = Color(0xFFD3DCE6),
            isDark = true,
            config = glazedConfig,
            surfaceColor = Color(0xFF181B20)
        )
        assertFalse("Dark tinted nav should use volumetric gradient", darkGlazedNav.fillBrush is SolidColor)
        assertFalse("Dark tinted nav should render specular sheen", darkGlazedNav.specularBrush == SolidColor(Color.Transparent))

        // 选中胶囊双流派均具备立体弧面镜光与 WCAG >= 4.5:1 高对比度
        for (style in ControlSurfaceStyle.entries) {
            val cfg = ReaderConfig(glassMode = GlassMode.LIQUID_BLUR, controlSurfaceStyle = style)
            for (preset in AccentPresets.all) {
                val lp = AccentGlazeTokens.selectedPill(preset.lightColor, Color(0xFF1F2328), isDark = false, config = cfg, surfaceColor = Color(0xFFF6F5F2))
                val lBg = if (style == ControlSurfaceStyle.TINTED_GLAZE) {
                    lerp(Color(0xFFF6F5F2), preset.lightColor, 0.25f)
                } else {
                    lerp(Color(0xFFF6F5F2), Color.White, 0.48f)
                }
                assertFalse("Selected pill light should render specular sheen for ${preset.id}/$style", lp.specularBrush == SolidColor(Color.Transparent))
                assertTrue("Selected pill light contrast failed for ${preset.id}/$style", ReaderThemes.contrastRatio(lp.contentColor, lBg) >= 4.5f)

                val dp = AccentGlazeTokens.selectedPill(preset.darkColor, Color(0xFFD3DCE6), isDark = true, config = cfg, surfaceColor = Color(0xFF181B20))
                val dBg = if (style == ControlSurfaceStyle.TINTED_GLAZE) {
                    lerp(Color(0xFF181B20), preset.darkColor, 0.28f)
                } else {
                    lerp(Color(0xFF181B20), Color.White, 0.145f)
                }
                assertFalse("Selected pill dark should render specular sheen for ${preset.id}/$style", dp.specularBrush == SolidColor(Color.Transparent))
                assertTrue("Selected pill dark contrast failed for ${preset.id}/$style", ReaderThemes.contrastRatio(dp.contentColor, dBg) >= 4.5f)
            }
        }
    }

    @Test
    fun resolveControlTrackStyle_differentiatesCrystalBalancedLiteAndPurePaper() {
        val crystal = ReaderConfig()
        val balanced = com.luminaread.app.data.prefs.GlassPresetProfiles.switchPreset(
            crystal,
            com.luminaread.app.data.prefs.GlassPresetProfiles.PRESET_BALANCED
        )
        val lite = com.luminaread.app.data.prefs.GlassPresetProfiles.switchPreset(
            crystal,
            com.luminaread.app.data.prefs.GlassPresetProfiles.PRESET_LITE
        )
        val paper = com.luminaread.app.data.prefs.GlassPresetProfiles.switchPreset(
            crystal,
            com.luminaread.app.data.prefs.GlassPresetProfiles.PRESET_PAPER
        )

        val crystalTrack = resolveControlTrackStyle(crystal, false, Color(0xFFF6F5F2), Color(0xFFECEAE4), Color(0xFFDCD9D0))
        val balancedTrack = resolveControlTrackStyle(balanced, false, Color(0xFFF6F5F2), Color(0xFFECEAE4), Color(0xFFDCD9D0))
        val liteTrack = resolveControlTrackStyle(lite, false, Color(0xFFF6F5F2), Color(0xFFECEAE4), Color(0xFFDCD9D0))
        val paperTrack = resolveControlTrackStyle(paper, false, Color(0xFFF6F5F2), Color(0xFFECEAE4), Color(0xFFDCD9D0))

        assertFalse("Crystal track should use translucent gradient", crystalTrack.containerBrush is SolidColor)
        assertFalse("Balanced track should use frosted gradient", balancedTrack.containerBrush is SolidColor)
        assertTrue("Lite track should use lightweight SolidColor", liteTrack.containerBrush is SolidColor)
        assertTrue("Paper track should use flat SolidColor", paperTrack.containerBrush is SolidColor)
        assertTrue(crystalTrack.borderWidth >= balancedTrack.borderWidth)
    }
}
