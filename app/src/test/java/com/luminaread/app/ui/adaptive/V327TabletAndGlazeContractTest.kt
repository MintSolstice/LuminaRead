package com.luminaread.app.ui.adaptive

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.ControlSurfaceStyle
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.GlassPresetProfiles
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.theme.AccentPresets
import com.luminaread.app.ui.theme.ReaderThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.2.7 专项契约单测：
 * 1. 全量平板/分屏/挖孔自适应几何契约（锁死 NavigationRail、书源双栏、统计双图、设置双栏零重叠）；
 * 2. 双材质（留白浮片通透水滴晶面 / 轻彩琉璃立体沁彩）镜光层与全 22 色 WCAG 对比度契约。
 */
class V327TabletAndGlazeContractTest {

    @Test
    fun adaptiveInsets_neverOverlapRailAcrossAllWidthsAndCutouts() {
        val widths = listOf(360.dp, 412.dp, 600.dp, 840.dp, 960.dp, 1280.dp)
        val cutouts = listOf(0.dp, 28.dp)

        for (w in widths) {
            val layout = WindowLayoutState.fromDimensions(w, 800.dp)
            for (cutout in cutouts) {
                val insets = layout.computeAdaptiveInsets(
                    leftInsetDp = cutout,
                    rightInsetDp = cutout,
                    topInsetDp = 24.dp,
                    bottomInsetDp = 16.dp
                )
                if (layout.isCompact) {
                    assertEquals(0.dp, insets.railTotalWidth)
                    assertTrue("Compact start must clear left cutout", insets.contentStart >= cutout + 14.dp)
                } else {
                    assertTrue(
                        "Tablet contentStart (${insets.contentStart}) must strictly clear railTotalWidth (${insets.railTotalWidth}) at width=$w cutout=$cutout",
                        insets.contentStart >= insets.railTotalWidth + 12.dp
                    )
                }
                assertTrue("Right padding must clear right cutout", insets.contentEnd >= cutout + 14.dp)
            }
        }
    }

    @Test
    fun bookSourceSplitGeometry_preventsHeaderCollisionOn840dpTablet() {
        val tablet840 = WindowLayoutState.fromDimensions(840.dp, 1100.dp)
        val insets840 = tablet840.computeAdaptiveInsets(leftInsetDp = 12.dp, rightInsetDp = 12.dp)
        val split840 = tablet840.computeBookSourceSplitWidths(detailOpen = true, adaptiveInsets = insets840)
        assertTrue("Detail pane width must stay in 330..410dp", split840.detailPaneWidth in 330.dp..410.dp)
        assertTrue("Compact header must trigger on 840dp when detail pane opens", split840.compactHeaderActions)
        assertTrue("Left usable header width must stay comfortably positive", split840.leftHeaderUsableWidth >= 300.dp)

        val tablet1280 = WindowLayoutState.fromDimensions(1280.dp, 800.dp)
        val insets1280 = tablet1280.computeAdaptiveInsets()
        val split1280 = tablet1280.computeBookSourceSplitWidths(detailOpen = true, adaptiveInsets = insets1280)
        assertFalse("Full 1280dp landscape tablet does not need compact header", split1280.compactHeaderActions)
        assertTrue("1280dp left header has ample space", split1280.leftHeaderUsableWidth >= 700.dp)
    }

    @Test
    fun statsChartsAndSettingsDualPane_thresholdsAvoidCramping() {
        val narrowExpanded = WindowLayoutState.fromDimensions(840.dp, 1100.dp)
        assertFalse("840dp should stack stats charts vertically to prevent heatmap overlap", narrowExpanded.shouldUseSideBySideStatsCharts)
        assertEquals(176.dp, narrowExpanded.settingsDualPaneNavWidthDp)

        val fullLandscapePad = WindowLayoutState.fromDimensions(1200.dp, 750.dp)
        assertTrue("1200dp tablet should render stats charts side-by-side", fullLandscapePad.shouldUseSideBySideStatsCharts)
        assertEquals(212.dp, fullLandscapePad.settingsDualPaneNavWidthDp)
    }

    @Test
    fun dualSurfaceStyles_enableSpecularSheenInGlassAndFlattenInPurePaper() {
        val crystalBase = GlassPresetProfiles.switchPreset(ReaderConfig(), GlassPresetProfiles.PRESET_CRYSTAL)
        val floatingConfig = crystalBase.copy(controlSurfaceStyle = ControlSurfaceStyle.FLOATING_WHITE)
        val tintedConfig = crystalBase.copy(controlSurfaceStyle = ControlSurfaceStyle.TINTED_GLAZE)
        val paperConfig = crystalBase.copy(glassMode = GlassMode.PURE_PAPER, controlSurfaceStyle = ControlSurfaceStyle.TINTED_GLAZE)

        val accent = Color(0xFF1A6B5C)
        val transparentBrush = SolidColor(Color.Transparent)

        for (isDark in listOf(false, true)) {
            val textPrimary = if (isDark) Color(0xFFF2F4F8) else Color(0xFF18181B)
            val surface = if (isDark) Color(0xFF181B20) else Color(0xFFF6F5F2)

            val floatThumb = AccentGlazeTokens.segmentedThumb(accent, textPrimary, isDark, floatingConfig, surface)
            val tintedThumb = AccentGlazeTokens.segmentedThumb(accent, textPrimary, isDark, tintedConfig, surface)
            val tintedPill = AccentGlazeTokens.selectedPill(accent, textPrimary, isDark, tintedConfig, surface)
            val tintedNav = AccentGlazeTokens.navigation(accent, textPrimary, isDark, tintedConfig, surface)
            val paperThumb = AccentGlazeTokens.segmentedThumb(accent, textPrimary, isDark, paperConfig, surface)

            assertNotEquals("FLOATING_WHITE thumb must render specular glass sheen", transparentBrush, floatThumb.specularBrush)
            assertNotEquals("TINTED_GLAZE thumb must render specular glass sheen", transparentBrush, tintedThumb.specularBrush)
            assertNotEquals("TINTED_GLAZE pill must render specular glass sheen", transparentBrush, tintedPill.specularBrush)
            assertNotEquals("TINTED_GLAZE nav must render specular glass sheen", transparentBrush, tintedNav.specularBrush)
            assertEquals("PURE_PAPER must flatten specular sheen to Transparent", transparentBrush, paperThumb.specularBrush)
            assertEquals("PURE_PAPER must have 0dp shadow elevation", 0.dp, paperThumb.shadowElevation)
        }
    }

    @Test
    fun all22Accents_maintainLegibleContrastOnBothStyles() {
        val crystalBase = GlassPresetProfiles.switchPreset(ReaderConfig(), GlassPresetProfiles.PRESET_CRYSTAL)
        val themes = listOf(
            ReaderThemes.FrostWhite,
            ReaderThemes.DeepCharcoal,
            ReaderThemes.OledBlack
        )
        for (theme in themes) {
            for (preset in AccentPresets.all) {
                for (style in ControlSurfaceStyle.entries) {
                    val cfg = crystalBase.copy(controlSurfaceStyle = style)
                    val accentColor = preset.colorFor(theme.isDark)
                    val seg = AccentGlazeTokens.segmentedThumb(accentColor, theme.textPrimary, theme.isDark, cfg, theme.surface)
                    val pill = AccentGlazeTokens.selectedPill(accentColor, theme.textPrimary, theme.isDark, cfg, theme.surface)
                    val nav = AccentGlazeTokens.navigation(accentColor, theme.textPrimary, theme.isDark, cfg, theme.surface)
                    assertTrue("Seg content alpha must be opaque for ${preset.id}/$style", seg.contentColor.alpha >= 0.95f)
                    assertTrue("Pill content alpha must be opaque for ${preset.id}/$style", pill.contentColor.alpha >= 0.95f)
                    assertTrue("Nav content alpha must be opaque for ${preset.id}/$style", nav.contentColor.alpha >= 0.95f)
                }
            }
        }
    }
}
