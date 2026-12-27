package com.luminaread.app.ui.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V3214FixesAndOpticsContractTest {

    @Test
    fun agslGlintShader_satisfiesSkiaAndArmGpuSafetyRules() {
        val shader = LIQUID_GLINT_AGSL_SHADER
        val requiredUniforms = listOf(
            "uResolution",
            "uCornerRadius",
            "uDensity",
            "uLightDir",
            "uIntensity",
            "uPrism",
            "uCaustic",
            "uIsDark",
            "uSweepCenter",
            "uSweepWidth",
            "uSweepBoost",
            "uCoolColor",
            "uMidColor",
            "uWarmColor",
            "uSecondaryColor",
            "uCausticOppColor"
        )
        assertTrue("Sweep shader must include tri-band uMidColor", LIQUID_SWEEP_AGSL_SHADER.contains("uMidColor"))
        assertTrue(
            "Sweep shader must implement classic straight diagonal crystalline beam sweep with tri-band prism sheen",
            LIQUID_SWEEP_AGSL_SHADER.contains("beamCore") &&
                LIQUID_SWEEP_AGSL_SHADER.contains("beamWing") &&
                LIQUID_SWEEP_AGSL_SHADER.contains("shadeBand") &&
                LIQUID_SWEEP_AGSL_SHADER.contains("prismRim") &&
                !LIQUID_SWEEP_AGSL_SHADER.contains("arch")
        )
        listOf(LIQUID_GLINT_AGSL_SHADER, LIQUID_SWEEP_AGSL_SHADER).forEach { src ->
            assertFalse("AGSL forbids discard", src.contains("discard"))
            assertFalse("AGSL forbids dFdx/dFdy", src.contains("dFdx") || src.contains("dFdy"))
            val smoothstepRegex = Regex("""smoothstep\(\s*([+-]?\d*\.?\d+)\s*,\s*([+-]?\d*\.?\d+)\s*,""")
            val matches = smoothstepRegex.findAll(src).toList()
            assertTrue("Expected smoothstep calls in shader", matches.isNotEmpty())
            matches.forEach { m ->
                val e0 = m.groupValues[1].toFloat()
                val e1 = m.groupValues[2].toFloat()
                assertTrue("smoothstep requires edge0 < edge1, found ($e0, $e1)", e0 < e1)
            }
            assertFalse("Gaussian band must use t*t instead of pow()", src.contains("pow((dp"))
            assertTrue("Shader should output premultiplied alpha via compositeOver", src.contains("compositeOver"))
        }
        requiredUniforms.forEach { name ->
            assertTrue("Missing uniform $name", shader.contains(name))
        }
        // 因果联动纯函数边界断言
        val center = computeCausalSweepCenter(angleDeg = 45f)
        assertEquals(0.50f, center, 0.001f)
        assertTrue(computeCausalSweepCenter(angleDeg = -90f, swipeShift = -1f) >= 0.06f)
        assertTrue(computeCausalSweepCenter(angleDeg = 180f, swipeShift = 1f) <= 0.94f)
    }

    @Test
    fun computeEllipseSweepScale_normalizesAspectRatio() {
        val (sxWide, syWide) = computeEllipseSweepScale(1000f, 200f)
        assertEquals(5.0f, sxWide, 0.001f)
        assertEquals(1.0f, syWide, 0.001f)

        val (sxTall, syTall) = computeEllipseSweepScale(200f, 800f)
        assertEquals(1.0f, sxTall, 0.001f)
        assertEquals(4.0f, syTall, 0.001f)

        val (sxSquare, sySquare) = computeEllipseSweepScale(320f, 320f)
        assertEquals(1.0f, sxSquare, 0.001f)
        assertEquals(1.0f, sySquare, 0.001f)
    }

    @Test
    fun luminaGlass_usesMutableBitmapForPaperGrainAndToroidalWrap() {
        val file = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt")
        val src = file.readText()
        assertFalse(
            "Immutable Bitmap.createBitmap(pixels, ...) must never be passed to Canvas",
            src.contains("Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)")
        )
        assertTrue(
            "Paper grain bitmap must allocate mutable Bitmap and fill via setPixels",
            src.contains("val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)") &&
                src.contains("bmp.setPixels(pixels, 0, size, 0, 0, size, size)")
        )
        assertTrue(
            "Paper grain fibers must wrap toroidally across 3x3 tile neighbors",
            src.contains("for (ox in -1..1)") && src.contains("for (oy in -1..1)")
        )
    }

    @Test
    fun quotePosterDialog_doesNotSynchronouslyRecycleDisplayedBitmap() {
        val file = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/QuotePosterDialog.kt")
        val src = file.readText()
        assertFalse("QuotePosterDialog must not synchronously recycle bitmaps on RenderThread", src.contains(".recycle()"))
    }

    @Test
    fun v3216_navAuthorityBreathIsolationAndPageTurnContractsHold() {
        val mainSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/MainActivity.kt").readText()
        assertTrue(
            "MainActivity must guard settledPage feedback with scrolling & pendingProgrammaticTarget",
            mainSrc.contains("pendingProgrammaticTarget") && mainSrc.contains("if (scrolling || currentPendingTarget != null) return@collect")
        )
        assertTrue(
            "MainActivity must check currentPageOffsetFraction when moving HorizontalPager",
            mainSrc.contains("currentPageOffsetFraction") && mainSrc.contains("needsMove")
        )
        assertTrue(
            "MainActivity must isolate breathShift from mainBackdrop content subtree",
            mainSrc.contains("LocalGlassBreathShift provides staticZeroBreathProvider")
        )
        assertTrue(
            "MainActivity must freeze highlight updates while scrolling tabs",
            mainSrc.contains("LocalGlassHighlightFrozen provides isPagerScrollingProvider")
        )
        assertTrue(
            "Bottom nav thumb must hold responsive ownership across release settle",
            mainSrc.contains("navHoldingThumb") && mainSrc.contains("navSettlingTarget")
        )

        val turnSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/reader/PageTurnCanvas.kt").readText()
        assertFalse("PageTurnCanvas must not keep hardcoded 110ms neighbor preload delay", turnSrc.contains("delay(110L)"))
        assertTrue("PageTurnCanvas must accept externalTurnRequest for volume/auto-read animations", turnSrc.contains("externalTurnRequest"))

        val readerSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/ReaderScreen.kt").readText()
        assertTrue("ReaderScreen must route volume and auto-read turns through requestAnimatedTurn", readerSrc.contains("requestAnimatedTurn"))

        val glassSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt").readText()
        assertFalse(
            "GlassSurface effects must keep constant RenderEffect topology during tab scrolls",
            glassSrc.contains("opticalPlan.enableLens && !isFastScrolling")
        )
        assertTrue(
            "MainActivity must short-circuit multi-tab jumps with cancel-safe decoupled micro-reveal, keep all tabs warm, and avoid alpha(0f) ghost droplet backdrop",
            mainSrc.contains("if (distance > 1.25f)") &&
                mainSrc.contains("jumpRevealAnim") &&
                mainSrc.contains("jumpRevealNonce") &&
                mainSrc.contains("withContext(NonCancellable)") &&
                mainSrc.contains("liveHighlightIdx") &&
                mainSrc.contains("computeSafePagerScrollTarget") &&
                mainSrc.contains("pagerKeepAliveCount") &&
                !mainSrc.contains("rememberCombinedBackdrop(mainBackdrop, tabsBackdrop)") &&
                !mainSrc.contains("rail_nav_slide_y")
        )
        val shelfSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/shelf/BookshelfScreen.kt").readText()
        assertTrue(
            "BookshelfScreen must re-anchor top scroll position when shelfHeroStyle switches",
            shelfSrc.contains("LaunchedEffect(showHero, config.shelfHeroStyle,")
        )
        val colorPickerSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/components/LuminaColorPicker.kt").readText()
        assertTrue("LuminaColorPicker expand animations must use LuminaMotion.intSizeSpring", colorPickerSrc.contains("LuminaMotion.intSizeSpring(config)"))
        val statsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/stats/ReadingStatsScreen.kt").readText()
        assertTrue("ReadingStatsScreen must defer bodyRevealAlphaState read to graphicsLayer Draw phase", statsSrc.contains("bodyRevealAlphaState.value"))
        val ttsSecSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/TtsSettingsSections.kt").readText()
        assertFalse("TtsSettingsSections must not hardcode RoundedCornerShape", ttsSecSrc.contains("RoundedCornerShape("))
        assertFalse(
            "Card fallback must disable solid radial ambient dot spot",
            glassSrc.contains("includeAmbientCurvatureSheen = true")
        )
        assertTrue(
            "Card fallback must freeze spatial parallax updates during tab scroll and cache sheen brush",
            glassSrc.contains("useCardSpatialGlint && !fallbackHighlightFrozenProvider()") &&
                glassSrc.contains("cardGlintCache.updateAmbientOnly(")
        )

        // 穷举验证底栏水滴拖拽进度映射严格满足 Compose PagerState.scrollToPage 的 [-0.5f, 0.5f] 契约（根治拖过半格闪退）
        var sample = -0.2f
        while (sample <= 3.3f) {
            val (page, frac) = com.luminaread.app.computeSafePagerScrollTarget(sample, maxPage = 3)
            assertTrue("page $page out of bounds for sample=$sample", page in 0..3)
            assertTrue("frac $frac violates PagerState [-0.5f, 0.5f] for sample=$sample", frac in -0.5f..0.5f)
            sample += 0.05f
        }
    }

    private fun resolveRepoFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.isFile) return direct
        val fromApp = File("..", relativePath)
        if (fromApp.isFile) return fromApp
        error("Cannot locate $relativePath from ${File(".").absolutePath}")
    }
}
