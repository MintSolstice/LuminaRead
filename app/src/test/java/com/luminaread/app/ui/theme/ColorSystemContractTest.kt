package com.luminaread.app.ui.theme

import androidx.compose.ui.graphics.Color
import com.luminaread.app.data.prefs.BookReaderOverrides
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ReaderPreferencesState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ColorSystemContractTest {

    @Test
    fun accentPresets_hasFourModernCategoriesAnd12ClearDualTrackPresetsWithStrictContrastRatios() {
        assertEquals(4, AccentCategory.entries.size)
        assertEquals(12, AccentPresets.all.size)
        assertEquals(12, AccentPresets.all.map { it.id }.distinct().size)

        // 每个分类非空，且聚合总数恰好为 12
        val categoryTotal = AccentCategory.entries.sumOf { cat ->
            val items = AccentPresets.byCategory(cat)
            assertTrue("Category ${cat.name} must not be empty", items.isNotEmpty())
            items.size
        }
        assertEquals(12, categoryTotal)

        val frostBg = ReaderThemes.FrostWhite.background
        val charcoalBg = ReaderThemes.DeepCharcoal.background
        val oledBg = ReaderThemes.OledBlack.background

        for (preset in AccentPresets.all) {
            assertEquals(preset.lightColor, preset.color)
            assertEquals(preset.lightColor, preset.colorFor(isDark = false))
            assertEquals(preset.darkColor, preset.colorFor(isDark = true))

            val frostCr = ReaderThemes.contrastRatio(preset.lightColor, frostBg)
            val charcoalCr = ReaderThemes.contrastRatio(preset.darkColor, charcoalBg)
            val oledCr = ReaderThemes.contrastRatio(preset.darkColor, oledBg)

            assertTrue(
                "Accent ${preset.id} lightColor CR on FrostWhite=$frostCr must be >= 4.8",
                frostCr >= 4.8
            )
            assertTrue(
                "Accent ${preset.id} darkColor CR on DeepCharcoal=$charcoalCr must be >= 6.0",
                charcoalCr >= 6.0
            )
            assertTrue(
                "Accent ${preset.id} darkColor CR on OledBlack=$oledCr must be >= 7.6",
                oledCr >= 7.6
            )

            // 验证已达标双轨预设色在 resolve 时 0 变形、所见即所得（跳过 theme_default/cover_dynamic 动态项）
            if (preset.id != AccentPresets.THEME_DEFAULT_ID && preset.id != AccentPresets.COVER_DYNAMIC_ID) {
                val resolvedLight = ReaderThemes.resolve(
                    ReaderConfig(themeId = ReaderThemes.FrostWhite.id, accentPresetId = preset.id)
                )
                assertEquals(
                    "Light preset ${preset.id} must resolve without color distortion",
                    preset.lightColor,
                    resolvedLight.accent
                )
                val resolvedDark = ReaderThemes.resolve(
                    ReaderConfig(themeId = ReaderThemes.DeepCharcoal.id, accentPresetId = preset.id)
                )
                assertEquals(
                    "Dark preset ${preset.id} must resolve without color distortion",
                    preset.darkColor,
                    resolvedDark.accent
                )
            }
        }

        // 专项校验极简黑白 ink_mono 彻底根治黑白变脏灰 Bug
        val monoLight = ReaderThemes.resolve(
            ReaderConfig(themeId = ReaderThemes.FrostWhite.id, accentPresetId = "ink_mono")
        )
        val monoDark = ReaderThemes.resolve(
            ReaderConfig(themeId = ReaderThemes.OledBlack.id, accentPresetId = "ink_mono")
        )
        assertEquals(Color(0xFF1C1C1E), monoLight.accent)
        assertEquals(Color(0xFFF2F2F7), monoDark.accent)
    }

    @Test
    fun legacyAccentIds_migrateSmoothlyWithoutBreakingExistingUsers() {
        val migrations = mapOf(
            "pure_black" to "ink_mono",
            "pure_white" to "ink_mono",
            "ink_black" to "ink_mono",
            "snow_white" to "ink_mono",
            "graphite" to "titanium",
            "warm_stone" to "titanium",
            "mist_slate" to "titanium",
            "mist_blue" to "ocean_sky",
            "moon" to "titanium",
            "moonlight_silver" to "titanium",
            "peach" to "warm_amber",
            "peach_orange" to "warm_amber",
            "terracotta" to "warm_amber",
            "coral_sunset" to "warm_amber",
            "jade_green" to "emerald_teal",
            "emerald" to "emerald_teal",
            "amber" to "warm_amber",
            "amber_tea" to "warm_amber",
            "obsidian_gold" to "warm_amber",
            "oat_mocha" to "warm_amber",
            "sakura" to "mist_wisteria",
            "rose_ash" to "mist_wisteria",
            "berry_rose" to "mist_wisteria",
            "dusk" to "mist_wisteria",
            "wisteria_mist" to "mist_wisteria",
            "amethyst" to "mist_wisteria",
            "arc_violet" to "mist_wisteria",
            "moss" to "forest_mint",
            "moss_green" to "forest_mint",
            "sage_leaf" to "songyan",
            "vermilion" to "warm_amber",
            "cinnabar" to "warm_amber",
            "ruby_berry" to "warm_amber",
            "crimson_sakura" to "warm_amber",
            "aurora" to "ru_celadon",
            "indigo" to "mist_wisteria",
            "linear_indigo" to "mist_wisteria",
            "sapphire" to "ios_blue",
            "wulan" to "ocean_sky",
            "deep_ocean" to "ocean_sky"
        )
        for ((legacyId, expectedId) in migrations) {
            val found = AccentPresets.findById(legacyId)
            assertNotNull("Legacy id $legacyId must migrate to $expectedId", found)
            assertEquals("Legacy id $legacyId target mismatch", expectedId, found!!.id)

            // 通过 ReaderThemes.resolve 直接解析旧配置也必须生效
            val darkPalette = ReaderThemes.resolve(
                ReaderConfig(themeId = ReaderThemes.DeepCharcoal.id, accentPresetId = legacyId)
            )
            assertEquals(found.darkColor, darkPalette.accent)
        }
        assertNull(AccentPresets.findById("non_existent_accent_xyz"))
    }

    @Test
    fun paperThemes_hasFourCategoriesAnd16PalettesWithAllContrastAbove45() {
        assertEquals(4, ThemeCategory.entries.size)
        assertEquals(16, ReaderThemes.Presets.size)
        assertEquals(16, ReaderThemes.Presets.map { it.id }.distinct().size)

        val categoryTotal = ThemeCategory.entries.sumOf { cat ->
            val list = ReaderThemes.byCategory(cat)
            assertTrue("Theme category ${cat.name} must not be empty", list.isNotEmpty())
            list.size
        }
        assertEquals(16, categoryTotal)

        // 秋叶麦黄存在且归属护眼柔光
        val autumnWheat = ReaderThemes.byId("autumn_wheat")
        assertEquals("autumn_wheat", autumnWheat.id)
        assertEquals(Color(0xFFF4EAD5), autumnWheat.background)
        assertEquals(Color(0xFF33281A), autumnWheat.textPrimary)
        assertEquals(ThemeCategory.EYE_CARE, autumnWheat.category)

        // byId 未知主题回退对齐 FrostWhite
        assertEquals(ReaderThemes.FrostWhite.id, ReaderThemes.byId("unknown_theme_id").id)

        // 全部 16 套纸张主题：textPrimary / textSecondary / accent 对各自 background 的 CR 全线 >= 4.5
        for (theme in ReaderThemes.Presets) {
            val primaryCr = ReaderThemes.contrastRatio(theme.textPrimary, theme.background)
            val secondaryCr = ReaderThemes.contrastRatio(theme.textSecondary, theme.background)
            val accentCr = ReaderThemes.contrastRatio(theme.accent, theme.background)

            assertTrue(
                "Theme ${theme.id} textPrimary CR=$primaryCr must be >= 7.0",
                primaryCr >= 7.0
            )
            assertTrue(
                "Theme ${theme.id} textSecondary CR=$secondaryCr must be >= 4.5",
                secondaryCr >= 4.5
            )
            assertTrue(
                "Theme ${theme.id} accent CR=$accentCr must be >= 4.5",
                accentCr >= 4.5
            )
        }

        // 极简黑白主题全部推荐墨水屏
        assertTrue(ReaderThemes.byCategory(ThemeCategory.MONOCHROME).all { it.isEInkRecommended })
    }

    @Test
    fun atelierStylePresets_has5CompletePresetsAndAppliesCleanly() {
        assertEquals(5, AtelierStylePresets.all.size)
        assertEquals(5, AtelierStylePresets.all.map { it.id }.distinct().size)

        val expectedNames = setOf("青瓷微光", "羊皮书房", "暗夜曜石", "极简白玻", "极速墨韵")
        assertEquals(expectedNames, AtelierStylePresets.all.map { it.name }.toSet())

        val dirtyBase = ReaderConfig(
            themeId = ReaderThemes.CUSTOM_THEME_ID,
            customBgColorHex = "#123456",
            customTextColorHex = "#EEEEEE",
            customAccentColorHex = "#FF00AA",
            separateDayNightAccent = true
        )

        for (style in AtelierStylePresets.all) {
            val applied = style.applyTo(dirtyBase)
            assertNull("Style ${style.id} must clear customBgColorHex", applied.customBgColorHex)
            assertNull("Style ${style.id} must clear customTextColorHex", applied.customTextColorHex)
            assertNull("Style ${style.id} must clear customAccentColorHex", applied.customAccentColorHex)

            val resolved = ReaderThemes.resolve(applied)
            assertTrue(
                "Style ${style.id} accent CR must be >= 4.5",
                ReaderThemes.contrastRatio(resolved.accent, resolved.background) >= 4.5
            )
        }

        val eInkStyle = AtelierStylePresets.all.first { it.name == "极速墨韵" }
        val eInkApplied = eInkStyle.applyTo(ReaderConfig())
        assertTrue(eInkApplied.eInkFastMode)
        assertEquals(GlassMode.PURE_PAPER, eInkApplied.glassMode)
    }

    @Test
    fun ensureContrast_preservesHueAndSaturationViaHslLightnessAdjustment() {
        val darkBg = ReaderThemes.DeepCharcoal.background
        // 暗红高饱和色直接用于暗底对比度不足，需要保饱和度沿 L 轴提亮
        val deepCrimson = Color(0xFF8B1A2B)
        val (origH, origS, _) = ReaderThemes.rgbToHsl(deepCrimson)

        val adjustedDark = ReaderThemes.ensureContrast(deepCrimson, darkBg, isDarkBg = true, minRatio = 4.5)
        val (adjH, adjS, _) = ReaderThemes.rgbToHsl(adjustedDark)

        assertTrue(
            "Adjusted color CR must be >= 4.5, was ${ReaderThemes.contrastRatio(adjustedDark, darkBg)}",
            ReaderThemes.contrastRatio(adjustedDark, darkBg) >= 4.5
        )
        assertTrue("Hue must stay close (orig=$origH, adj=$adjH)", hueDistance(origH, adjH) < 3.0f)
        assertTrue(
            "Saturation must be preserved instead of washed out to gray (orig=$origS, adj=$adjS)",
            abs(origS - adjS) < 0.05f
        )

        // 浅亮青色用于霜白底对比度不足，应沿 L 轴压暗并保持饱和度
        val lightCyan = Color(0xFF7CE8E0)
        val (cH, cS, _) = ReaderThemes.rgbToHsl(lightCyan)
        val adjustedLight = ReaderThemes.ensureContrast(lightCyan, ReaderThemes.FrostWhite.background, isDarkBg = false, minRatio = 4.5)
        val (cAdjH, cAdjS, _) = ReaderThemes.rgbToHsl(adjustedLight)

        assertTrue(ReaderThemes.contrastRatio(adjustedLight, ReaderThemes.FrostWhite.background) >= 4.5)
        assertTrue("Hue must stay close (orig=$cH, adj=$cAdjH)", hueDistance(cH, cAdjH) < 3.0f)
        assertTrue("Saturation must be preserved (orig=$cS, adj=$cAdjS)", abs(cS - cAdjS) < 0.05f)
    }

    @Test
    fun customAccentHex_isDecoupledFromPresetPaperTheme() {
        val cfg = ReaderConfig(
            themeId = ReaderThemes.Parchment.id,
            customAccentColorHex = "#1D56C9"
        )
        val resolved = ReaderThemes.resolve(cfg)
        assertEquals(ReaderThemes.Parchment.id, resolved.id)
        assertEquals(ReaderThemes.Parchment.name, resolved.name)
        assertEquals(ReaderThemes.Parchment.background, resolved.background)
        assertEquals(ReaderThemes.Parchment.surface, resolved.surface)
        assertEquals(Color(0xFF1D56C9), resolved.accent)
    }

    @Test
    fun highlightColors_has6SemanticEntriesAndDualTrackAntiSmearDarkMode() {
        assertEquals(6, ReaderThemes.HighlightColors.size)
        for ((name, hex) in ReaderThemes.HighlightColors) {
            val lightFill = ReaderThemes.highlightFillFor(hex, isDark = false)
            val darkFill = ReaderThemes.highlightFillFor(hex, isDark = true)
            val lightStroke = ReaderThemes.highlightStrokeFor(hex, isDark = false)
            val darkStroke = ReaderThemes.highlightStrokeFor(hex, isDark = true)

            assertTrue("Light highlight $name alpha=${lightFill.alpha} should stay translucent", lightFill.alpha in 0.34f..0.44f)
            assertTrue("Dark highlight $name alpha=${darkFill.alpha} must be in 0.26..0.30", darkFill.alpha in 0.26f..0.30f)

            val (_, _, darkLum) = ReaderThemes.rgbToHsl(darkFill)
            assertTrue("Dark highlight $name luminance=$darkLum should be dimmed to prevent OLED smear", darkLum <= 0.48f)

            // 模拟暗夜高亮叠在 OLED 纯黑上，正文浅灰白字必须依然高对比可读
            val compositedBg = ReaderThemes.blendColor(ReaderThemes.OledBlack.background, darkFill.copy(alpha = 1f), darkFill.alpha)
            val textCr = ReaderThemes.contrastRatio(ReaderThemes.OledBlack.textPrimary, compositedBg)
            assertTrue(
                "Text contrast over dark highlight $name on OLED=$textCr must be >= 6.5",
                textCr >= 6.5
            )
            assertTrue(lightStroke.alpha > lightFill.alpha)
            assertTrue(darkStroke.alpha > darkFill.alpha)
        }
    }

    @Test
    fun coverDynamicAccent_modulatesRawColorsAndResolvesDynamically() {
        val neonGreen = Color(0xFF00FF66)
        val tunedLight = CoverPaletteExtractor.adjustCoverAccentForTheme(neonGreen, isDark = false)
        val tunedDark = CoverPaletteExtractor.adjustCoverAccentForTheme(neonGreen, isDark = true)

        assertTrue(ReaderThemes.contrastRatio(tunedLight, ReaderThemes.FrostWhite.background) >= 5.0)
        assertTrue(ReaderThemes.contrastRatio(tunedDark, ReaderThemes.DeepCharcoal.background) >= 5.0)

        val config = ReaderConfig(
            themeId = ReaderThemes.DeepCharcoal.id,
            accentPresetId = AccentPresets.COVER_DYNAMIC_ID
        )
        // 未提供封面色时回退预设占位色
        val fallbackPalette = ReaderThemes.resolve(config, dynamicCoverAccent = null)
        assertEquals(AccentPresets.findById(AccentPresets.COVER_DYNAMIC_ID)!!.darkColor, fallbackPalette.accent)

        // 提供封面动态色时动态生效且高对比
        val vividOrange = Color(0xFFFF6A00)
        val dynamicPalette = ReaderThemes.resolve(config, dynamicCoverAccent = vividOrange)
        assertEquals(
            CoverPaletteExtractor.adjustCoverAccentForTheme(vividOrange, isDark = true),
            dynamicPalette.accent
        )
    }

    @Test
    fun bookOverridesAccentPresetId_andSeparateDayNightAccentSemanticsWorkCorrectly() {
        val global = ReaderConfig(
            themeId = ReaderThemes.FrostWhite.id,
            accentPresetId = "songyan",
            customAccentColorHex = "#B33F34",
            separateDayNightAccent = true,
            lightAccentPresetId = "songyan",
            darkAccentPresetId = "obsidian_gold"
        )

        // 1. 无单书覆盖：日/夜独立强调色分别生效（去掉 customAccentColorHex 验证预设双轨）
        val globalPresetsOnly = global.copy(customAccentColorHex = null)
        val lightResolved = ReaderThemes.resolve(globalPresetsOnly)
        val darkResolved = ReaderThemes.resolve(globalPresetsOnly.copy(themeId = ReaderThemes.DeepCharcoal.id))
        assertEquals(AccentPresets.findById("songyan")!!.lightColor, lightResolved.accent)
        assertEquals(AccentPresets.findById("obsidian_gold")!!.darkColor, darkResolved.accent)

        // 2. 单书覆盖为 theme_default：必须屏蔽全局 customAccentColorHex 与全局预设，恢复主题自带强调色
        val stateWithDefaultOverride = ReaderPreferencesState(
            globalConfig = global,
            bookOverrides = mapOf("book_1" to BookReaderOverrides(accentPresetId = AccentPresets.THEME_DEFAULT_ID))
        )
        val book1Cfg = stateWithDefaultOverride.effectiveConfig("book_1")
        assertEquals(AccentPresets.THEME_DEFAULT_ID, book1Cfg.accentPresetId)
        assertNull(book1Cfg.customAccentColorHex)
        assertEquals(ReaderThemes.FrostWhite.accent, ReaderThemes.resolve(book1Cfg).accent)

        // 3. 单书覆盖为 cover_dynamic：日/夜均以本书 cover_dynamic 为准
        val stateWithDynamicOverride = ReaderPreferencesState(
            globalConfig = global,
            bookOverrides = mapOf("book_2" to BookReaderOverrides(accentPresetId = AccentPresets.COVER_DYNAMIC_ID))
        )
        val book2Cfg = stateWithDynamicOverride.effectiveConfig("book_2")
        assertEquals(AccentPresets.COVER_DYNAMIC_ID, book2Cfg.accentPresetId)
        assertEquals(AccentPresets.COVER_DYNAMIC_ID, book2Cfg.lightAccentPresetId)
        assertEquals(AccentPresets.COVER_DYNAMIC_ID, book2Cfg.darkAccentPresetId)
        assertNull(book2Cfg.customAccentColorHex)

        // 4. 清除单书覆盖后恢复全局配置
        val book3Cfg = stateWithDynamicOverride.effectiveConfig("other_book")
        assertEquals(global.accentPresetId, book3Cfg.accentPresetId)
        assertEquals(global.customAccentColorHex, book3Cfg.customAccentColorHex)
    }

    private fun hueDistance(h1: Float, h2: Float): Float {
        val diff = abs((h1 - h2 + 360f) % 360f)
        return minOf(diff, 360f - diff)
    }
}
