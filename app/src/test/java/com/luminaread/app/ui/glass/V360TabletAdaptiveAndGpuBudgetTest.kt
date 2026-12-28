package com.luminaread.app.ui.glass

import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.StatusBarMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V360TabletAdaptiveAndGpuBudgetTest {

    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath)
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Unable to locate $relativePath from ${File(".").absolutePath}")
    }

    @Test
    fun adaptiveGlassBudget_keepsPhoneFullFidelityAndScalesDownLargeTabletSurfaces() {
        // 常规手机顶栏/底栏（~1080x210 = 226k px）：100% 满血原生参数零衰减
        val phoneChrome = resolveAdaptiveGlassBudget(
            surfaceAreaPx = 1080f * 210f,
            viewportAreaPx = 1080f * 2400f,
            tier = GlassTier.CHROME
        )
        assertEquals(34f, phoneChrome.blurCapDp, 0.01f)
        assertTrue(phoneChrome.allowDepthEffect)
        assertEquals(0.15f, phoneChrome.cardTiltQuantizeDeg, 0.01f)
        assertEquals(0L, phoneChrome.breathMinStepIntervalNs)

        // 改分辨率 2.5K 平板超宽顶栏（~2100x220 = 462k px，视口 2304x1440 = 3.32M px）
        val tabletHeader = resolveAdaptiveGlassBudget(
            surfaceAreaPx = 2100f * 220f,
            viewportAreaPx = 2304f * 1440f,
            tier = GlassTier.CHROME
        )
        assertTrue("Wide tablet header blur cap should tighten smoothly", tabletHeader.blurCapDp in 20f..25f)
        assertFalse("High-res 3.3M viewport wide bar should skip costly 3D depthEffect", tabletHeader.allowDepthEffect)
        assertEquals(0.5f, tabletHeader.cardTiltQuantizeDeg, 0.01f)
        assertEquals(33_000_000L, tabletHeader.breathMinStepIntervalNs)

        // 平板整高悬浮侧卡（~760x1360 = 1.03M px）
        val tabletSheet = resolveAdaptiveGlassBudget(
            surfaceAreaPx = 760f * 1360f,
            viewportAreaPx = 2304f * 1440f,
            tier = GlassTier.SHEET
        )
        assertEquals(17f, tabletSheet.blurCapDp, 0.01f)
        assertFalse(tabletSheet.allowDepthEffect)
    }

    @Test
    fun statusBarSingleSourceOfTruth_neverForceShowsInAlwaysHideAndAlwaysPadsWhenVisible() {
        // ALWAYS_HIDE：无论主界面还是阅读器浮层，彻底保持隐藏，零强行唤出
        assertTrue(shouldHideSystemStatusBar(StatusBarMode.ALWAYS_HIDE, isInReader = false, showReaderOverlay = false))
        assertTrue(shouldHideSystemStatusBar(StatusBarMode.ALWAYS_HIDE, isInReader = true, showReaderOverlay = false))
        assertTrue(shouldHideSystemStatusBar(StatusBarMode.ALWAYS_HIDE, isInReader = true, showReaderOverlay = true))

        assertEquals(
            0.dp,
            resolveReaderOverlayTopInsetDp(
                statusBarMode = StatusBarMode.ALWAYS_HIDE,
                extendIntoCutout = true,
                statusBarTopDp = 32.dp,
                cutoutTopDp = 24.dp
            )
        )
        assertEquals(
            24.dp,
            resolveReaderOverlayTopInsetDp(
                statusBarMode = StatusBarMode.ALWAYS_HIDE,
                extendIntoCutout = false,
                statusBarTopDp = 32.dp,
                cutoutTopDp = 24.dp
            )
        )

        // HIDE_IN_READER：阅读正文隐藏、唤出浮层显示，且浮层严格避让 statusBarTopDp
        assertTrue(shouldHideSystemStatusBar(StatusBarMode.HIDE_IN_READER, isInReader = true, showReaderOverlay = false))
        assertFalse(shouldHideSystemStatusBar(StatusBarMode.HIDE_IN_READER, isInReader = true, showReaderOverlay = true))
        assertEquals(
            32.dp,
            resolveReaderOverlayTopInsetDp(
                statusBarMode = StatusBarMode.HIDE_IN_READER,
                extendIntoCutout = true,
                statusBarTopDp = 32.dp,
                cutoutTopDp = 24.dp
            )
        )

        // ALWAYS_SHOW：全程显示且全程避让
        assertFalse(shouldHideSystemStatusBar(StatusBarMode.ALWAYS_SHOW, isInReader = true, showReaderOverlay = false))
        assertEquals(
            36.dp,
            resolveReaderOverlayTopInsetDp(
                statusBarMode = StatusBarMode.ALWAYS_SHOW,
                extendIntoCutout = true,
                statusBarTopDp = 28.dp,
                cutoutTopDp = 36.dp
            )
        )
    }

    @Test
    fun sourceContracts_decoupledBackdropAndTabletFloatingCardsAreEnforced() {
        val mainActivity = resolveRepoFile("app/src/main/java/com/luminaread/app/MainActivity.kt").readText()
        assertTrue("MainActivity must use verticalAxis = !layout.isCompact", mainActivity.contains("verticalAxis = !layout.isCompact"))
        assertTrue("MainActivity must disable horizontal body swipe on tablet", mainActivity.contains("val userSwipeEnabled = layout.isCompact && !hideBottomBar && openingBookId == null"))
        assertTrue("MainActivity must delegate status bar visibility to single source of truth", mainActivity.contains("shouldHideSystemStatusBar("))

        val rankSheet = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/source/MainstreamRankComponents.kt").readText()
        assertTrue("Tablet side sheet in RankBookSourceMatcherSheet must hide mobile drag handle", rankSheet.contains("if (!useSideSheet)"))

        val glassSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt").readText()
        assertTrue("LuminaGlass must apply resolveAdaptiveGlassBudget", glassSrc.contains("resolveAdaptiveGlassBudget("))
        assertTrue("LuminaGlass must isolate specular layer as sibling node", glassSrc.contains("Layer 2：独立流光/呼吸/触控反光叠加层"))
    }
}
