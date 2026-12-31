package com.luminaread.app.ui.glass

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import com.luminaread.app.core.reader.PageTurnRenderer
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.GlassPresetProfiles
import com.luminaread.app.data.prefs.ReaderConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V393VisualRefinementAndThemeParityTest {

    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.firstOrNull { it.isFile }
            ?: error("Repo file not found: $relativePath (cwd=${File(".").absolutePath})")
    }

    @Test
    fun singleColumnBookFlipMetrics_areSmoothMonotonicAndSymmetric() {
        val width = 1080f
        val height = 2400f

        val start = PageTurnRenderer.computeSingleBookFlipMetrics(0f, isForward = true, width = width, height = height)
        assertEquals(1f, start.openFraction, 0.0001f)
        assertEquals(width, start.pageSpanPx, 0.01f)
        assertEquals(0f, start.bellWeight, 0.0001f)
        assertEquals(0f, start.maxArchLiftPx, 0.0001f)
        assertEquals(10, start.stripCount)

        val mid = PageTurnRenderer.computeSingleBookFlipMetrics(0.5f, isForward = true, width = width, height = height)
        assertTrue("Mid openFraction should be around cos(pi/4)≈0.707", mid.openFraction in 0.69f..0.72f)
        assertTrue("Mid bellWeight should peak near 1.0", mid.bellWeight > 0.99f)
        assertTrue("Mid maxArchLiftPx should be restrained <= 3.5% height", mid.maxArchLiftPx in 10f..(height * 0.035f))

        val end = PageTurnRenderer.computeSingleBookFlipMetrics(1f, isForward = true, width = width, height = height)
        assertEquals(0f, end.openFraction, 0.0001f)
        assertEquals(0f, end.pageSpanPx, 0.01f)
        assertEquals(0f, end.bellWeight, 0.0001f)
        assertEquals(1, end.stripCount)

        // 反向翻页进度对称性：backward(p) == forward(1 - p)
        val backQuarter = PageTurnRenderer.computeSingleBookFlipMetrics(0.25f, isForward = false, width = width, height = height)
        val fwdThreeQuarters = PageTurnRenderer.computeSingleBookFlipMetrics(0.75f, isForward = true, width = width, height = height)
        assertEquals(fwdThreeQuarters.openFraction, backQuarter.openFraction, 0.0001f)
        assertEquals(fwdThreeQuarters.pageSpanPx, backQuarter.pageSpanPx, 0.01f)
        assertEquals(fwdThreeQuarters.bellWeight, backQuarter.bellWeight, 0.0001f)
    }

    @Test
    fun purePaperAndFrostedLite_navigationTokensAndCardAlphasStayDistinctAndCohesive() {
        val base = ReaderConfig()
        val lite = GlassPresetProfiles.switchPreset(base, GlassPresetProfiles.PRESET_LITE)
        val paper = GlassPresetProfiles.switchPreset(base, GlassPresetProfiles.PRESET_PAPER)

        assertEquals(GlassMode.FROSTED_LITE, lite.glassMode)
        assertEquals(GlassMode.PURE_PAPER, paper.glassMode)

        // 轻磨砂保持空气感半透、纯纸面为 100% 实底出版纸感
        val liteLightCardAlpha = resolveCardSurfaceAlpha(lite, isDark = false)
        val paperLightCardAlpha = resolveCardSurfaceAlpha(paper, isDark = false)
        assertTrue("FROSTED_LITE light card alpha=$liteLightCardAlpha should be airy (< 0.74)", liteLightCardAlpha < 0.74f)
        assertEquals(1f, paperLightCardAlpha, 0.0001f)

        // 纯纸面导航滑块无镜面玻璃高光（SolidColor Transparent specular）且具备高对比度
        val paperNav = AccentGlazeTokens.navigation(
            accent = Color(0xFF476F5C),
            textPrimary = Color(0xFF1E2228),
            isDark = false,
            config = paper,
            surfaceColor = Color(0xFFF6F5F2)
        )
        assertTrue(paperNav.fillBrush is SolidColor)
        assertEquals(SolidColor(Color.Transparent), paperNav.specularBrush)
    }

    @Test
    fun sourceContracts_v393VisualRefinementsTouchSpotlightRemovalAnd120HzGuardrails() {
        val coverSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/components/BookCoverCard.kt").readText()
        assertFalse("BookCoverView must not render protruding white page edge strip", coverSrc.contains("showPageEdgeThickness"))

        val physicsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LiquidGlassPhysics.kt").readText()
        assertFalse("TouchSpecularHighlightState module must be completely removed", physicsSrc.contains("TouchSpecularHighlightState"))
        assertFalse("glassTouchSpecular modifier must be completely removed", physicsSrc.contains("glassTouchSpecular"))

        val settingsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/AppearanceAndGlassSettings.kt").readText()
        assertFalse("Settings must not show removed touch specular switch", settingsSrc.contains("指尖触控聚光反光"))
        assertTrue("Preview stage must adapt title to PURE_PAPER", settingsSrc.contains("纯纸面 · 实时效果"))

        val readerSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/ReaderScreen.kt").readText()
        assertTrue("Selection action bar must restore LuminaMotion.pillEnter", readerSrc.contains("enter = LuminaMotion.pillEnter(config)"))
        assertTrue("Selection action bar must restore LuminaMotion.pillExit", readerSrc.contains("exit = LuminaMotion.pillExit(config)"))

        val dictSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/DictPopupCard.kt").readText()
        assertFalse("Selection action bar and dict card must not hard-clamp minTintAlpha", dictSrc.contains("minTintAlpha ="))

        val glassSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt").readText()
        assertTrue("LuminaBackdrop must isolate PURE_PAPER from glass diffused mist", glassSrc.contains("val isPurePaperBackdrop = config.glassMode == GlassMode.PURE_PAPER"))
        assertTrue("120Hz prebaked outer shadow cache must remain intact", glassSrc.contains("CachedGlassOuterShadow"))

        val mainSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/MainActivity.kt").readText()
        assertTrue("120Hz stable AGSL host guardrail must remain intact", mainSrc.contains("keepStableAgslHost"))
        assertTrue("120Hz static zero breath isolation guardrail must remain intact", mainSrc.contains("staticZeroBreathProvider"))
    }
}
