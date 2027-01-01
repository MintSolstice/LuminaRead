package com.luminaread.app

import com.luminaread.app.core.reader.PageTurnRenderer
import com.luminaread.app.data.prefs.PaperTextureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class V3101WeReadCurlPhysicsTest {

    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.firstOrNull { it.isFile }
            ?: error("Repo file not found: $relativePath (cwd=${File(".").absolutePath})")
    }

    @Test
    fun singleColumnCurl_isGracefulLowArch_supports2DDragAndCenterBandSoftRoll() {
        val w = 1080f
        val h = 2400f

        // 1. 中段横拉应比贴角掀弧更平缓舒展（符合真书与微信读书物理直觉，告别怪异尖角）
        val cornerMid = PageTurnRenderer.computeBezierCurlSnapshot(0.50f, w, h, rawTouchY = h * 0.90f, dragBlend = 0f)
        val centerMid = PageTurnRenderer.computeBezierCurlSnapshot(0.50f, w, h, rawTouchY = h * 0.54f, dragBlend = 0f)
        val cornerLift = h - cornerMid.ay
        val centerLift = h - centerMid.ay
        assertTrue("Center horizontal swipe ($centerLift) should be gentler than corner lift ($cornerLift)", centerLift < cornerLift)
        assertTrue("Peak lift should stay graceful (< 18% screen height), actual=$cornerLift", cornerLift < h * 0.18f)

        // 2. 主动拖拽 2D 跟手：拖高书角时 ay 同步上升，中段横拉自动柔化不翘尖，左装订边在 p < 0.72 不撕页
        val dragLow = PageTurnRenderer.computeBezierCurlSnapshot(0.45f, w, h, rawTouchY = h * 0.90f, dragBlend = 1f)
        val dragHigh = PageTurnRenderer.computeBezierCurlSnapshot(0.45f, w, h, rawTouchY = h * 0.70f, dragBlend = 1f)
        assertTrue("Dragging higher should lift corner ay higher (low=${dragLow.ay}, high=${dragHigh.ay})", dragHigh.ay < dragLow.ay)
        assertTrue("Active drag at mid-turn must keep left binding intact (cx >= -1f), actual=${dragHigh.cx}", dragHigh.cx >= -1f)

        // 3. 全进度采点零 NaN / Infinity
        for (step in 1..99) {
            val t = step / 100f
            val s = PageTurnRenderer.computeBezierCurlSnapshot(t, w, h, rawTouchY = h * 0.78f, dragBlend = 1f)
            val all = listOf(s.ax, s.ay, s.ex, s.ey, s.hx, s.hy, s.cx, s.cy, s.jx, s.jy, s.bx, s.by, s.kx, s.ky, s.dx, s.dy, s.ix, s.iy)
            assertTrue("All points finite at t=$t", all.all { it.isFinite() })
        }
    }

    @Test
    fun dualColumnCrossSpineCurl_isContinuousAcrossSpineAndConvergesToMidlineAtEnd() {
        // 测试标准横屏平板 (2560x1600) 与窄分屏双栏 (1200x2000) 两种极端比例
        val sizes = listOf(2560f to 1600f, 1200f to 2000f)
        for ((w, h) in sizes) {
            val midX = w * 0.5f
            var prevAx = w + 1f
            for (step in 1..99) {
                val p = step / 100f
                val s = PageTurnRenderer.computeDualSpreadCurlSnapshot(p, w, h, rawTouchY = h * 0.78f)
                val all = listOf(s.ax, s.ay, s.ex, s.ey, s.hx, s.hy, s.cx, s.cy, s.jx, s.jy, s.bx, s.by, s.kx, s.ky, s.dx, s.dy, s.ix, s.iy)
                assertTrue("Dual spread points must be finite for ${w}x${h} at p=$p", all.all { it.isFinite() })
                assertTrue("Free corner ax must decrease monotonically across spine (${s.ax} < $prevAx)", s.ax < prevAx)
                prevAx = s.ax
                assertTrue("Fold base ex=${s.ex} must never cross spine midX=$midX", s.ex > midX)
                assertTrue("Curl outer base cx=${s.cx} must stay anchored at or right of spine midX=$midX", s.cx >= midX - 0.5f)
            }

            // 起步紧贴右角，中段精准跨过中缝，落地精确收敛至左外角 & 折线收敛为中缝垂线
            val onset = PageTurnRenderer.computeDualSpreadCurlSnapshot(0.01f, w, h, rawTouchY = h * 0.78f)
            assertTrue("Dual onset ex=${onset.ex} near right edge", onset.ex > w * 0.96f)
            val mid = PageTurnRenderer.computeDualSpreadCurlSnapshot(0.50f, w, h, rawTouchY = h * 0.78f)
            assertEquals("Dual mid ax should cross spine midX", midX, mid.ax, 0.5f)
            val landing = PageTurnRenderer.computeDualSpreadCurlSnapshot(0.995f, w, h, rawTouchY = h * 0.78f)
            assertTrue("Dual landing ax=${landing.ax} should settle near left edge 0", landing.ax < w * 0.01f)
            assertTrue("Dual landing ex=${landing.ex} should converge to spine midX=$midX", abs(landing.ex - midX) < w * 0.01f)
        }
    }

    @Test
    fun curlBackTextAlphaAndSourceContracts_alignWithWeReadQuality() {
        // 全纸感均启用柔和背面镜像文字，新闻纸略强、深色模式更克制
        for (texture in PaperTextureType.entries) {
            val lightAlpha = PageTurnRenderer.resolveCurlBackTextAlpha(texture, isDark = false)
            val darkAlpha = PageTurnRenderer.resolveCurlBackTextAlpha(texture, isDark = true)
            assertTrue("Light back text alpha should be visible and tasteful ($lightAlpha)", lightAlpha in 40..80)
            assertTrue("Dark back text alpha should be softer than light ($darkAlpha < $lightAlpha)", darkAlpha in 30 until lightAlpha)
        }
        assertTrue(
            PageTurnRenderer.resolveCurlBackTextAlpha(PaperTextureType.NEWSPRINT, isDark = false) >
                PageTurnRenderer.resolveCurlBackTextAlpha(PaperTextureType.RICE_PAPER, isDark = false)
        )

        val rendererSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/reader/PageTurnRenderer.kt").readText()
        assertTrue("Renderer must use seamless 3-region clipOutPath(underAreaPath)", rendererSrc.contains("canvas.clipOutPath(underAreaPath)"))
        assertTrue("Renderer must build clipped curl paths to avoid Skia overflow", rendererSrc.contains("buildSeamlessCurlPaths("))
        assertTrue("Renderer must render desaturated mirrored text via backContentPaint", rendererSrc.contains("backContentPaint"))
        assertFalse("Renderer must not draw cartoon STROKE outline around backPath", rendererSrc.contains("canvas.drawPath(backPath, creasePaint)"))
        assertFalse("Renderer must not discard rawTouchX", rendererSrc.contains("unusedTouchX"))

        val canvasSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/reader/PageTurnCanvas.kt").readText()
        assertTrue("PageTurnCanvas must propagate curlDragBlend for seamless 2D release", canvasSrc.contains("dragBlend = curlDragBlend"))
    }
}
