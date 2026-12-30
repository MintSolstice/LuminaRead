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
        // 因果联动纯函数边界断言（v3.2.23 校准：45° 静息黄金角对应 0.53f 居中略右平衡位，避开左侧标题/图标区）
        assertEquals(45f, GOLDEN_STATIC_LIGHT_ANGLE, 0.001f)
        val center = computeCausalSweepCenter(angleDeg = GOLDEN_STATIC_LIGHT_ANGLE)
        assertEquals(0.53f, center, 0.001f)
        val topBarCenter = computeCausalSweepCenter(
            angleDeg = computeSpatialGlassLightAngle(45f, 540f, 120f, 1080f, 2400f),
            spatialPhaseShift = computeSpatialPhaseShift(540f, 120f, 1080f, 2400f)
        )
        assertTrue("Top bar sweep center $topBarCenter should sit balanced near center [0.47..0.54]", topBarCenter in 0.47f..0.54f)
        assertTrue(computeCausalSweepCenter(angleDeg = -90f, swipeShift = -1f) >= 0.08f)
        assertTrue(computeCausalSweepCenter(angleDeg = 180f, swipeShift = 1f) <= 0.92f)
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
            "MainActivity must coordinate programmatic tab transitions cleanly without feedback race",
            mainSrc.contains("launchDirectSlideSync") && mainSrc.contains("pendingStartProgress") && mainSrc.contains("LuminaDirectSlideTabHost")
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
            "Bottom nav thumb must hold single-clock scrub authority without dual-spring fight",
            mainSrc.contains("navHoldingThumb") && mainSrc.contains("navScrubbingThumb")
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
            "MainActivity must run Plan-A zero-intermediate direct 1-slot slide for all tab distances (1/2/3 slots) with 4-slot pre-mounted headers",
            mainSrc.contains("computeDirectTabTransitionVisual") &&
                mainSrc.contains("directSlideAnim") &&
                mainSrc.contains("LuminaMotion.fluidPageSpring") &&
                !mainSrc.contains("updateValue(hitSlot.toFloat())") &&
                mainSrc.contains("liveHighlightIdx") &&
                mainSrc.contains("computeSafePagerScrollTarget") &&
                !mainSrc.contains("rememberCombinedBackdrop(mainBackdrop, tabsBackdrop)") &&
                !mainSrc.contains("rail_nav_slide_y")
        )
        assertTrue(
            "GlassSurface highlight must use 8-degree coarse quantization to cut offscreen RenderTarget churn while keeping AGSL continuous",
            glassSrc.contains("quantizeLightAngleBucket(spatialDeg, stepDeg = 8)")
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
            "Card fallback must isolate tab-scroll parallax via tab-root baseline or highlight freeze and use zero-alloc GPU sweep",
            (glassSrc.contains("cardTabRootHolder") && glassSrc.contains("!fallbackHighlightFrozenProvider()")) &&
                glassSrc.contains("drawLiquidTiltSpecularSweep(")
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

    @Test
    fun v3223_prebundledTier1AndOpenCcAssets_areValidAndPhraseAccurate() {
        // 1. Baseline & Startup Profiles
        val baselineProf = resolveRepoFile("app/src/main/baseline-prof.txt").readText()
        val startupProf = resolveRepoFile("app/src/main/startup-prof.txt").readText()
        assertTrue("baseline-prof must cover PageTurnCanvas hot path", baselineProf.contains("PageTurnCanvasKt"))
        assertTrue("baseline-prof must cover LuminaGlass hot path", baselineProf.contains("ui/glass/**"))
        assertTrue("startup-prof must cover MainActivity", startupProf.contains("MainActivity"))

        // 2. Baked WebP paper/wood textures + PNG optical thin-film LUT
        val webpFiles = listOf(
            "app/src/main/assets/textures/paper_rice_paper_light.webp",
            "app/src/main/assets/textures/paper_rice_paper_dark.webp",
            "app/src/main/assets/textures/paper_cotton_light.webp",
            "app/src/main/assets/textures/paper_cotton_dark.webp",
            "app/src/main/assets/textures/paper_newsprint_light.webp",
            "app/src/main/assets/textures/paper_newsprint_dark.webp",
            "app/src/main/assets/textures/paper_linen_light.webp",
            "app/src/main/assets/textures/paper_linen_dark.webp",
            "app/src/main/assets/textures/wood_plank_light.webp",
            "app/src/main/assets/textures/wood_plank_dark.webp"
        )
        webpFiles.forEach { rel ->
            val bytes = resolveRepoFile(rel).readBytes()
            assertTrue("$rel must be valid RIFF WEBP", bytes.size > 1024 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WEBP")
        }
        val lutBytes = resolveRepoFile("app/src/main/assets/textures/optical_thin_film_lut.png").readBytes()
        assertTrue("LUT must be valid PNG", lutBytes.size > 64 && lutBytes[0] == 0x89.toByte() && lutBytes[1] == 0x50.toByte())

        // 3. Field-recorded OGG ambient loops
        val oggFiles = listOf(
            "app/src/main/assets/ambient/rain.ogg",
            "app/src/main/assets/ambient/fireplace.ogg",
            "app/src/main/assets/ambient/wind.ogg",
            "app/src/main/assets/ambient/waves.ogg"
        )
        oggFiles.forEach { rel ->
            val bytes = resolveRepoFile(rel).readBytes()
            assertTrue("$rel must be valid OggS stream", bytes.size > 100_000 && String(bytes, 0, 4) == "OggS")
        }

        // 4. OpenCC phrase-level S<->T disambiguation accuracy (v3.9.0 仅保留零解压预编译 .bin，移除冗余 .tsv.gz)
        val stBin = resolveRepoFile("app/src/main/assets/opencc/st_phrases.bin")
        val tsBin = resolveRepoFile("app/src/main/assets/opencc/ts_phrases.bin")
        assertTrue("st_phrases.bin must exist and be non-empty", stBin.isFile && stBin.length() > 100_000L)
        assertTrue("ts_phrases.bin must exist and be non-empty", tsBin.isFile && tsBin.length() > 10_000L)
        stBin.inputStream().use { stIn ->
            tsBin.inputStream().use { tsIn ->
                com.luminaread.app.core.reader.ChineseConverter.loadBinaryDictionariesFromStreams(stIn, tsIn)
            }
        }
        val trad = com.luminaread.app.core.reader.ChineseConverter.convert(
            "皇后在以后洗头发，为了发展事业干杯后感觉皮肤很干燥，家里走了五里路",
            com.luminaread.app.data.prefs.ChineseConvertMode.TO_TRADITIONAL
        )
        assertTrue("Expected 皇后 preserved, got: $trad", trad.contains("皇后"))
        assertTrue("Expected 以後 converted, got: $trad", trad.contains("以後"))
        assertTrue("Expected 頭髮 converted, got: $trad", trad.contains("頭髮"))
        assertTrue("Expected 發展 converted, got: $trad", trad.contains("發展"))
        assertTrue("Expected 乾燥 converted, got: $trad", trad.contains("乾燥"))
        assertTrue("Expected 乾杯 converted, got: $trad", trad.contains("乾杯"))

        val simp = com.luminaread.app.core.reader.ChineseConverter.convert(
            "臺灣臺北的裡外風景與為人處世",
            com.luminaread.app.data.prefs.ChineseConvertMode.TO_SIMPLIFIED
        )
        assertEquals("台湾台北的里外风景与为人处世", simp)
    }

    @Test
    fun v3224_balancedOpticalHierarchyStaggerSmooth120HzAndBundledFontsContractsHold() {
        // 1. 四级适中光学权重：主次单调递减且绝不极简砍成 0
        assertTrue(GlassOpticalRole.CHROME.sweepScale > GlassOpticalRole.HERO.sweepScale)
        assertTrue(GlassOpticalRole.HERO.sweepScale > GlassOpticalRole.CARD.sweepScale)
        assertTrue(GlassOpticalRole.CARD.sweepScale > GlassOpticalRole.TILE.sweepScale)
        assertTrue(GlassOpticalRole.TILE.sweepScale >= 0.30f && GlassOpticalRole.TILE.rimScale >= 0.50f)
        assertEquals(GlassOpticalRole.CHROME, resolveDefaultOpticalRole(GlassTier.CHROME))
        assertEquals(GlassOpticalRole.CARD, resolveDefaultOpticalRole(GlassTier.CARD))

        // 2. 单列纵向卡片呈自然错落（相邻卡片不再对齐成一条垂直线）
        val s1 = computeCardOpticalStaggerShift(540f, 560f, 1080f, 2712f)
        val s2 = computeCardOpticalStaggerShift(540f, 920f, 1080f, 2712f)
        val s3 = computeCardOpticalStaggerShift(540f, 1230f, 1080f, 2712f)
        assertTrue("Adjacent vertical cards should stagger noticeably: s1=$s1 s2=$s2 s3=$s3", kotlin.math.abs(s1 - s2) >= 0.15f && kotlin.math.abs(s2 - s3) >= 0.15f)
        assertEquals(0f, computeCardOpticalStaggerShift(540f, 920f, 1080f, 2712f, parallaxStrength = 0f), 0.0001f)

        // 3. 双列 2x2 宫格左右对角错落
        val tl = computeCardOpticalStaggerShift(270f, 1150f, 1080f, 2712f)
        val tr = computeCardOpticalStaggerShift(810f, 1150f, 1080f, 2712f)
        assertTrue("2x2 left and right tiles should be offset: tl=$tl tr=$tr", kotlin.math.abs(tl - tr) >= 0.12f)

        // 4. 120Hz VSync 顺滑流动与离屏 RT 暴涨根治契约
        val physicsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LiquidGlassPhysics.kt").readText()
        assertTrue("Tilt and breath must use Choreographer withFrameNanos", physicsSrc.contains("withFrameNanos"))
        assertTrue("Sensor should sample at SENSOR_DELAY_GAME for smooth motion", physicsSrc.contains("SENSOR_DELAY_GAME"))
        assertFalse("20fps delay(48L) breath polling must be removed", physicsSrc.contains("kotlinx.coroutines.delay(48L)") || Regex("""(?m)^\s*delay\(48L\)""").containsMatchIn(physicsSrc))

        val glassSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt").readText()
        val mainSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/MainActivity.kt").readText()
        assertTrue("Sweep shader must support uWhiteScale", LIQUID_SWEEP_AGSL_SHADER.contains("uWhiteScale"))
        assertFalse("Segmented control must not animate Shadow radius per frame", glassSrc.contains("radius = 2.5.dp * p"))
        assertFalse("Bottom bar droplet must not animate Shadow radius per frame", mainSrc.contains("radius = 8.dp * p"))
        assertTrue("Scroll blur must be quantized to prevent RT thrashing", glassSrc.contains("quantizedExtraBlur"))

        // 5. v3.9.0 瘦身契约：随包内置典型核心字体 lxgw_wenkai.ttf，其余精选字体通过云端 font-assets-v1 按需免梯下载
        val bundledCoreFont = resolveRepoFile("app/src/main/assets/fonts/lxgw_wenkai.ttf")
        val bytes = bundledCoreFont.readBytes()
        assertTrue("lxgw_wenkai.ttf must be > 500KB valid font", bytes.size > 500_000)
        val isTtf = bytes[0] == 0x00.toByte() && bytes[1] == 0x01.toByte() && bytes[2] == 0x00.toByte() && bytes[3] == 0x00.toByte()
        assertTrue("lxgw_wenkai.ttf must have valid TTF header", isTtf)
        val manifest = resolveRepoFile("app/src/main/assets/fonts/fonts_manifest.json").readText()
        assertTrue(manifest.contains("lxgw_wenkai"))
        assertTrue(manifest.contains("zhuque_fangsong"))
        assertTrue(manifest.contains("lxgw_neozhisong"))
        assertTrue(manifest.contains("noto_serif_sc"))
        assertTrue(manifest.contains("\"bundled\": false"))
    }

    @Test
    fun v3225_worldSkylightBeamsDirectTabSlideAndFluidMotionContractsHold() {
        // 1. 方案 C：天窗 2~3 道全局空间错落光束（宽距留白 + 倾角同步平移 + 边缘流光物理因果耦合）
        assertTrue("Sweep shader must support uWorldMode skylight beams", LIQUID_SWEEP_AGSL_SHADER.contains("uWorldMode"))
        assertTrue("Sweep shader must accept uCardOrigin and uViewportSize", LIQUID_SWEEP_AGSL_SHADER.contains("uCardOrigin") && LIQUID_SWEEP_AGSL_SHADER.contains("uViewportSize"))
        assertTrue("Sweep shader must pack 3 world beam centers", LIQUID_SWEEP_AGSL_SHADER.contains("uBeamCenters"))

        val staticBeams = computeWorldBeamField(globalAngleDeg = GOLDEN_STATIC_LIGHT_ANGLE)
        val spacing12 = staticBeams.beam2 - staticBeams.beam1
        val spacing31 = staticBeams.beam1 - staticBeams.beam3
        assertTrue("Main skylight beams must leave clean breathing space (~0.44 viewport width): $spacing12", spacing12 in 0.36f..0.52f)
        assertTrue("Companion beam must stay symmetrically spaced (~0.44 viewport width): $spacing31", spacing31 in 0.36f..0.52f)

        val tiltedRight = computeWorldBeamField(globalAngleDeg = GOLDEN_STATIC_LIGHT_ANGLE + 45f)
        val tiltedLeft = computeWorldBeamField(globalAngleDeg = GOLDEN_STATIC_LIGHT_ANGLE - 45f)
        assertTrue("Tilting right must shift all world beams coherently right", tiltedRight.beam1 > staticBeams.beam1 + 0.15f && tiltedRight.beam2 > staticBeams.beam2 + 0.15f)
        assertTrue("Tilting left must shift all world beams coherently left", tiltedLeft.beam1 < staticBeams.beam1 - 0.15f && tiltedLeft.beam2 < staticBeams.beam2 - 0.15f)

        val (nearCenter, nearBoost) = computeCardWorldBeamCoupling(
            originX = 120f,
            centerY = 1200f,
            cardWidthPx = 840f,
            viewportWidthPx = 1080f,
            viewportHeightPx = 2400f,
            field = staticBeams
        )
        assertTrue("Coupled local sweep center $nearCenter must stay bounded", nearCenter in -0.45f..1.45f)
        assertTrue("Coupled boost $nearBoost must stay bounded", nearBoost in 0.28f..1.08f)

        // 2. 方案 A：跨 1/2/3 格全部直连 1 格同款滑动状态机校验
        val directJump0To3 = com.luminaread.app.computeDirectTabTransitionVisual(
            scrubPos = -1f,
            isFingerDragging = false,
            fingerBaseIdx = 0,
            fingerDragFraction = 0f,
            slideFromIdx = 0,
            slideToIdx = 3,
            slideProgress = 0.45f,
            slideDir = 1,
            maxPage = 3
        )
        assertTrue("0->3 must directly pair page 0 and page 3 without intermediate tabs", directJump0To3.isTransitioning)
        assertEquals(0, directJump0To3.fromIdx)
        assertEquals(3, directJump0To3.toIdx)
        assertEquals(1, directJump0To3.direction)

        val scrubPreview = com.luminaread.app.computeDirectTabTransitionVisual(
            scrubPos = 1.6f,
            isFingerDragging = false,
            fingerBaseIdx = 0,
            fingerDragFraction = 0f,
            slideFromIdx = 0,
            slideToIdx = 0,
            slideProgress = 1f,
            slideDir = 1,
            maxPage = 3
        )
        assertEquals(1, scrubPreview.fromIdx)
        assertEquals(2, scrubPreview.toIdx)
        assertEquals(0.6f, scrubPreview.progress, 0.001f)

        val edgeBounce = com.luminaread.app.computeDirectTabTransitionVisual(
            scrubPos = -1f,
            isFingerDragging = true,
            fingerBaseIdx = 0,
            fingerDragFraction = 0.12f,
            slideFromIdx = 0,
            slideToIdx = 0,
            slideProgress = 1f,
            slideDir = 1,
            maxPage = 3
        )
        assertEquals(0, edgeBounce.fromIdx)
        assertEquals(0, edgeBounce.toIdx)
        assertTrue("Edge overscroll must stay active for rubber-band feedback", edgeBounce.isTransitioning && edgeBounce.edgeOverscrollFraction > 0f)

        // 3. 手感 A 全仓动效深度优化与离屏层/双层尺寸动画治理契约
        val motionSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaMotion.kt").readText()
        assertTrue("LuminaMotion must provide fluidPageSpring and fluidSheetSpring", motionSrc.contains("fun fluidPageSpring") && motionSrc.contains("fun <T> fluidSheetSpring"))
        assertTrue("SelectionPopNode must skip placeWithLayer at idle scale=1", motionSrc.contains("kotlin.math.abs(s - 1f) <= 0.001f"))

        val settingsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/SettingsScreen.kt").readText()
        assertTrue("CollapsibleSettingsCard must release RenderLayer when fully expanded", settingsSrc.contains("if (p >= 0.999f)"))

        val shelfSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/shelf/BookshelfScreen.kt").readText()
        assertFalse("BookshelfScreen header must not double-stack animateContentSize with AnimatedContent", shelfSrc.contains("Modifier.animateContentSize("))

        val sourceSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/source/BookSourceScreen.kt").readText()
        assertFalse("BookSourceScreen header must not double-stack animateContentSize with AnimatedContent", sourceSrc.contains("Modifier.animateContentSize("))

        val switchSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/components/LuminaSwitch.kt").readText()
        assertFalse("LuminaSwitch must defer thumbWidthState read from composition .size() to layout phase", switchSrc.contains(".size(width = thumbWidthState.value"))

        val statsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/stats/ReadingStatsScreen.kt").readText()
        assertTrue("ReadingStatsScreen ring must defer animatedRatioState read into Canvas draw scope", statsSrc.contains("val animatedRatio = animatedRatioState.value"))
    }

    @Test
    fun v330_zeroFlashTabSlideSharpCardTextOfflineCachesPurify20AndBackupContractsHold() {
        // 1. 零闪屏数学契约：点击底栏第 0 帧 (progress == 0f) 必须保持 isTransitioning == true，绝不闪现目标页
        val zeroFrameJump = com.luminaread.app.computeDirectTabTransitionVisual(
            scrubPos = -1f,
            isFingerDragging = false,
            fingerBaseIdx = 0,
            fingerDragFraction = 0f,
            slideFromIdx = 0,
            slideToIdx = 3,
            slideProgress = 0f,
            slideDir = 1,
            maxPage = 3
        )
        assertTrue("Frame 0 (progress=0f) of tab switch must be transitioning to prevent target flash", zeroFrameJump.isTransitioning)
        assertEquals(0, zeroFrameJump.fromIdx)
        assertEquals(3, zeroFrameJump.toIdx)
        assertEquals(0f, zeroFrameJump.progress, 0.0001f)

        val settledFrame = com.luminaread.app.computeDirectTabTransitionVisual(
            scrubPos = -1f,
            isFingerDragging = false,
            fingerBaseIdx = 0,
            fingerDragFraction = 0f,
            slideFromIdx = 0,
            slideToIdx = 3,
            slideProgress = 1f,
            slideDir = 1,
            maxPage = 3
        )
        assertFalse("Completed slide (progress=1f) must settle cleanly", settledFrame.isTransitioning)
        assertEquals(3, settledFrame.toIdx)

        // 2. 光效去糊字契约：GlassTier.CARD 的斜光束、边缘流光与触控反光必须在 drawContent() 之前绘制
        val glassSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt").readText()
        val cardSweepIdx = glassSrc.indexOf("cache = cardSweepCache")
        assertTrue("GlassTier.CARD must reuse SpatialSweepDrawCache", cardSweepIdx > 0)
        val afterCardSweep = glassSrc.substring(cardSweepIdx, (cardSweepIdx + 2200).coerceAtMost(glassSrc.length))
        assertTrue("GlassTier.CARD drawContent() must occur AFTER card optical sweep/glint so text stays razor sharp", afterCardSweep.contains("drawContent()"))

        // 3. 离线预打包天光纸纹 WebP 与 OpenCC 预编译二进制 .bin 全真校验
        val skyLight = resolveRepoFile("app/src/main/assets/textures/backdrop_sky_grain_light.webp")
        val skyDark = resolveRepoFile("app/src/main/assets/textures/backdrop_sky_grain_dark.webp")
        assertTrue("Baked light sky grain WebP must exist and be non-trivial", skyLight.length() > 30_000L)
        assertTrue("Baked dark sky grain WebP must exist and be non-trivial", skyDark.length() > 30_000L)

        val stBin = resolveRepoFile("app/src/main/assets/opencc/st_phrases.bin")
        val tsBin = resolveRepoFile("app/src/main/assets/opencc/ts_phrases.bin")
        assertTrue("Pre-compiled OpenCC st_phrases.bin must exist", stBin.length() > 200_000L)
        assertTrue("Pre-compiled OpenCC ts_phrases.bin must exist", tsBin.length() > 10_000L)
        val stDict = stBin.inputStream().use { com.luminaread.app.core.reader.ChineseConverter.parseBinaryDict(it) }
        val tsDict = tsBin.inputStream().use { com.luminaread.app.core.reader.ChineseConverter.parseBinaryDict(it) }
        assertTrue("Parsed binary ST dict must preserve 皇后 and convert 以后->以後", stDict != null && stDict.convert("皇后以后发展头发") == "皇后以後發展頭髮")
        assertTrue("Parsed binary TS dict must convert 發展頭髮->发展头发", tsDict != null && tsDict.convert("發展頭髮") == "发展头发")

        // 4. Baseline Profile 精准热路径修复校验
        val baselineProf = resolveRepoFile("app/src/main/baseline-prof.txt").readText()
        assertTrue("Baseline profile must include real PageLayoutEngine", baselineProf.contains("PageLayoutEngine"))
        assertTrue("Baseline profile must include ChineseTypesetter", baselineProf.contains("ChineseTypesetter"))
        assertFalse("Baseline profile must not contain obsolete PaginationEngine class name", baselineProf.contains("PaginationEngine"))

        // 5. 出版级净化 2.0：规则扩容至 45+ 条 + 直引号转弯引号 + 破折号规整 + 广告过滤
        val builtIn = com.luminaread.app.core.reader.TextPurifierAndFormatter.builtInRules()
        assertTrue("Built-in purify rules must expand to >= 45 high-precision rules, got ${builtIn.size}", builtIn.size >= 45)
        val purified = com.luminaread.app.core.reader.TextPurifierAndFormatter.purifyAndFormat(
            rawTitle = "第100章 决战（求月票）",
            rawText = "他说道：\"剑来--快点!\"\n加入书友群12345678一起讨论\n点个催更送免费小礼物",
            bookId = "b1",
            bookTitle = "测试书",
            rules = builtIn,
            purifyEnabled = true,
            smartTypesettingEnabled = true,
            preset = com.luminaread.app.data.prefs.TextLayoutPreset.WEB_NOVEL,
            isOnline = true
        )
        assertEquals("第100章 决战", purified.title)
        assertTrue("Straight quotes and double-dash should normalize cleanly: ${purified.text}", purified.text.contains("“剑来——快点!”"))
        assertFalse("QQ group spam line should be stripped", purified.text.contains("12345678"))
        assertFalse("Urge-update spam line should be stripped", purified.text.contains("免费小礼物"))

        // 6. 单手全屏下页热区（TapZoneScheme.ALL_NEXT）校验
        val allNextCfg = com.luminaread.app.data.prefs.ReaderConfig(tapZoneScheme = com.luminaread.app.data.prefs.TapZoneScheme.ALL_NEXT, useCustomTapGrid = false)
        assertEquals(com.luminaread.app.data.prefs.TapZoneAction.NEXT_PAGE, com.luminaread.app.ui.reader.TapZoneGridCodec.resolveAction(0.10f, 0.50f, allNextCfg))
        assertEquals(com.luminaread.app.data.prefs.TapZoneAction.NEXT_PAGE, com.luminaread.app.ui.reader.TapZoneGridCodec.resolveAction(0.90f, 0.50f, allNextCfg))
        assertEquals(com.luminaread.app.data.prefs.TapZoneAction.TOGGLE_MENU, com.luminaread.app.ui.reader.TapZoneGridCodec.resolveAction(0.50f, 0.50f, allNextCfg))

        // 7. 全量离线 .zip 备份无损往返校验（含液态玻璃光场参数与净化规则）
        val richConfig = com.luminaread.app.data.prefs.ReaderConfig(
            glassLightFieldTier = com.luminaread.app.data.prefs.GlassLightFieldTier.VIVID,
            glassLightIntensity = 1.28f,
            glassPrismDispersion = 1.15f,
            glassInnerCausticStrength = 0.92f,
            glassAccentRimTintStrength = 0.64f,
            showRemainingChapterPages = true,
            showOverallBookProgress = true,
            tapZoneScheme = com.luminaread.app.data.prefs.TapZoneScheme.ALL_NEXT
        )
        val archive = com.luminaread.app.core.sync.LocalBackupArchive(
            manifest = com.luminaread.app.core.sync.SyncManifest(appVersion = "3.3.0"),
            appearance = com.luminaread.app.core.sync.SyncedAppearance.fromConfig(richConfig, 1234L),
            replaceRules = com.luminaread.app.core.sync.ReplaceRulesBundle(
                updatedAt = 1234L,
                rules = listOf(
                    com.luminaread.app.core.sync.SyncedReplaceRule(
                        name = "自定义屏蔽测试",
                        pattern = "广告词",
                        replacement = "",
                        isRegex = false
                    )
                )
            )
        )
        val encoded = com.luminaread.app.core.sync.LocalBackupZipCodec.encode(archive)
        val decoded = com.luminaread.app.core.sync.LocalBackupZipCodec.decode(encoded)
        val restored = decoded.appearance?.applyTo(com.luminaread.app.data.prefs.ReaderConfig())
        assertTrue("Restored appearance must preserve vivid light field & custom footer toggles", restored != null &&
            restored.glassLightFieldTier == com.luminaread.app.data.prefs.GlassLightFieldTier.VIVID &&
            kotlin.math.abs(restored.glassLightIntensity - 1.28f) < 0.001f &&
            restored.showRemainingChapterPages &&
            restored.showOverallBookProgress &&
            restored.tapZoneScheme == com.luminaread.app.data.prefs.TapZoneScheme.ALL_NEXT
        )
        assertEquals(1, decoded.replaceRules?.rules?.size)
        assertEquals("广告词", decoded.replaceRules?.rules?.first()?.pattern)
    }

    @Test
    fun v331_zeroWhiteFlashChrome_clearAccentOptics_andMemoryGovernanceContracts() {
        val glassSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt").readText()
        // 1. 顶栏零闪白铁律：绝不再在滑屏期加白蒙层或硬关顶栏斜光束/模糊跳变
        assertFalse("LuminaGlass must not apply fastSlideBoost white flash overlay on CHROME", glassSrc.contains("fastSlideBoost"))
        assertFalse("LuminaGlass must not toggle off chrome tilt specular during slide", glassSrc.contains("!isTopChromeFastSlide"))

        // 2. 全背景质感联动强调色天光微染 + 离线备份往返校验
        assertTrue("LuminaBackdrop must render accentBackdropTintStrength across all backdrop textures", glassSrc.contains("config.accentBackdropTintStrength"))
        val defaultCfg = com.luminaread.app.data.prefs.ReaderConfig()
        assertTrue("Default accentBackdropTintStrength should be gentle (~0.45f)", defaultCfg.accentBackdropTintStrength in 0.35f..0.55f)
        val customTintCfg = defaultCfg.copy(accentBackdropTintStrength = 0.75f)
        val restored = com.luminaread.app.core.sync.SyncedAppearance.fromConfig(customTintCfg, 999L)
            .applyTo(com.luminaread.app.data.prefs.ReaderConfig(accentBackdropTintStrength = 0.1f))
        assertEquals(0.75f, restored.accentBackdropTintStrength, 0.001f)

        // 3. 去荧光光学釉色提纯校验（高饱和荧光输入被柔化限幅）
        val brightened = opticallyBrightenGemAccent(androidx.compose.ui.graphics.Color(0xFF4F46E5), isDark = false)
        val maxC = maxOf(brightened.red, brightened.green, brightened.blue)
        val minC = minOf(brightened.red, brightened.green, brightened.blue)
        val l = (maxC + minC) * 0.5f
        val sat = if (maxC - minC <= 0.0001f) 0f else (maxC - minC) / (1f - kotlin.math.abs(2f * l - 1f)).coerceAtLeast(0.0001f)
        assertTrue("Daytime brightened gem accent saturation must stay <= 0.74f to avoid neon plastic look, got $sat", sat <= 0.74f)

        // 4. 设置页减法美学与真机显存/封面内存治理校验
        val settingsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/SettingsScreen.kt").readText()
        assertTrue("SettingsHubEntryCard summary must use calm textSecondary instead of neon accent", settingsSrc.contains("v3.3.1 焦点减法美学"))
        val appSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/LuminaApp.kt").readText()
        assertTrue("LuminaApp Coil memory cache must be capped at 28MB", appSrc.contains("28L * 1024 * 1024"))
        val coverSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/components/BookCoverCard.kt").readText()
        assertTrue("BookCoverView default decode size must be 320x448", coverSrc.contains("decodeWidthPx: Int = 320") && coverSrc.contains("decodeHeightPx: Int = 448"))
    }

    private fun resolveRepoFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.isFile) return direct
        val fromApp = File("..", relativePath)
        if (fromApp.isFile) return fromApp
        error("Cannot locate $relativePath from ${File(".").absolutePath}")
    }
}
